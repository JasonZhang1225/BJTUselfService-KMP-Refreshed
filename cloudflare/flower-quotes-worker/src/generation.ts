import { MAX_PER_BUCKET, MIN_PER_BUCKET, readConfig } from "./config.ts";
import { buildCalendarContext } from "./context.ts";
import { sampleCorpus } from "./corpus.ts";
import { HttpError, ValidationError } from "./errors.ts";
import { generateQuoteBuckets } from "./llm.ts";
import {
  activeBucketsForDate,
  assertDateString,
  beijingDate,
  buildFlowerQuotes,
  countsFor,
  inheritedBucketsForDate,
  isStrictValidQuoteForBucket,
  totalQuotes,
} from "./quotes.ts";
import { redactSecrets } from "./security.ts";
import {
  publishQuotes,
  readCorpus,
  readLatestOrNull,
  readPromptConfig,
  saveDraft,
  saveLastRun,
} from "./store.ts";
import { BUCKET_NAMES } from "./types.ts";
import type {
  BucketName,
  Env,
  FlowerQuotes,
  GenerationOptions,
  GenerationOutcome,
  LastRun,
  QuoteBuckets,
  QuoteSource,
  RuntimeConfig,
} from "./types.ts";

function safeError(error: unknown, config: RuntimeConfig): string {
  const message = error instanceof Error ? error.message : String(error);
  const code = error instanceof HttpError ? `[${error.code}] ` : "";
  return redactSecrets(`${code}${message}`, [
    config.apiKey,
    config.adminToken,
  ]).slice(0, 600);
}

function logLine(data: Record<string, unknown>): void {
  // Structured logs only; never include prompts, headers, tokens or raw output.
  console.log(JSON.stringify(data));
}

function effectiveRuntimeConfig(
  env: Env,
  promptBaseUrl: string,
  promptModel: string,
): RuntimeConfig {
  const config = readConfig(env);
  return {
    ...config,
    llmBaseUrl: promptBaseUrl || config.llmBaseUrl,
    llmModel: promptModel || config.llmModel,
  };
}

function strictlyValidInheritedLines(
  previous: FlowerQuotes | null,
  bucket: BucketName,
): string[] {
  const raw = previous?.buckets[bucket];
  if (!raw || raw.length === 0) return [];
  return raw.filter((line) => isStrictValidQuoteForBucket(bucket, line));
}

function generationBucketsFor(
  date: string,
  scope: "today" | "all",
  previous: FlowerQuotes | null,
): { active: BucketName[]; toGenerate: BucketName[] } {
  if (scope === "all") {
    return { active: [...BUCKET_NAMES], toGenerate: [...BUCKET_NAMES] };
  }
  const active = activeBucketsForDate(date);
  const inherited = inheritedBucketsForDate(date);
  // A first run (or a legacy v1 KV row whose inherited bucket has no strict
  // <=18-char quotes) generates the missing buckets too so the published v2
  // payload always satisfies the strict contract across all seven buckets.
  const missing = inherited.filter(
    (bucket) => strictlyValidInheritedLines(previous, bucket).length === 0,
  );
  return {
    active,
    toGenerate:
      missing.length === 0
        ? active
        : BUCKET_NAMES.filter(
            (bucket) => active.includes(bucket) || missing.includes(bucket),
          ),
  };
}

export async function runGeneration(
  env: Env,
  options: GenerationOptions,
): Promise<GenerationOutcome> {
  const startedAt = Date.now();
  const attemptedAt = new Date(startedAt).toISOString();
  const totalBudgetMs = options.trigger === "cron" ? 10 * 60 * 1000 : 27_000;
  const deadlineAt = startedAt + totalBudgetMs;
  let config: RuntimeConfig = readConfig(env);

  try {
    const promptResult = await readPromptConfig(env);
    config = effectiveRuntimeConfig(
      env,
      promptResult.config.baseUrl,
      promptResult.config.model,
    );
    const date = options.date ?? beijingDate();
    assertDateString(date);

    const perBucket = options.perBucket ?? config.perBucket;
    if (
      !Number.isInteger(perBucket) ||
      perBucket < MIN_PER_BUCKET ||
      perBucket > MAX_PER_BUCKET
    ) {
      throw new ValidationError(
        `perBucket 必须是 ${MIN_PER_BUCKET}–${MAX_PER_BUCKET} 的整数`,
      );
    }

    const scope = options.scope ?? "today";
    const previous = await readLatestOrNull(env);
    const { toGenerate } = generationBucketsFor(
      date,
      scope,
      previous?.payload ?? null,
    );
    const corpusResult = await readCorpus(env);
    const corpus = sampleCorpus(corpusResult.entries);
    const calendar = buildCalendarContext(date, promptResult.config.campusPhase);

    const generated = await generateQuoteBuckets(
      config,
      promptResult.config,
      date,
      perBucket,
      options.fetcher,
      deadlineAt,
      {
        activeBuckets: toGenerate,
        context: calendar.promptText,
        corpus: corpus.text,
        corpusUsed: corpus.usedNames,
      },
    );

    const merged = {} as QuoteBuckets;
    for (const bucket of BUCKET_NAMES) {
      const fresh = generated.buckets[bucket];
      if (fresh && fresh.length > 0) {
        merged[bucket] = fresh;
        continue;
      }
      const inherited = strictlyValidInheritedLines(
        previous?.payload ?? null,
        bucket,
      );
      if (inherited.length === 0) {
        throw new ValidationError(`分桶 ${bucket} 没有可继承的上一版内容`);
      }
      merged[bucket] = inherited;
    }

    const inheritedCount = BUCKET_NAMES.filter(
      (bucket) => !toGenerate.includes(bucket),
    ).length;
    const source: QuoteSource =
      inheritedCount > 0 ? "mixed_override" : "ai_generated";
    const metadata = {
      source,
      contextLabel: calendar.contextLabel,
      activeBuckets: toGenerate,
      corpusUsed: corpus.usedNames,
    };

    const draftPayload = buildFlowerQuotes(merged, date, Date.now(), metadata);
    const draft = await saveDraft(env, draftPayload);

    let published: FlowerQuotes | undefined;
    if (options.publish) {
      const effectiveExpectedUpdatedAt =
        options.expectedUpdatedAt ??
        (options.trigger === "admin"
          ? (previous?.payload.updatedAt ?? 0)
          : undefined);
      published = await publishQuotes(env, {
        buckets: merged,
        date,
        expectedUpdatedAt: effectiveExpectedUpdatedAt,
        ...metadata,
      });
    }

    const run: LastRun = {
      attemptedAt,
      finishedAt: new Date().toISOString(),
      trigger: options.trigger,
      ok: true,
      model: generated.model,
      durationMs: Date.now() - startedAt,
      counts: countsFor(merged),
      totalQuotes: totalQuotes(merged),
      usage: generated.usage,
    };
    await saveLastRun(env, run).catch((error) => {
      console.error(
        JSON.stringify({
          event: "flower_quotes_last_run_write_failed",
          error: safeError(error, config),
        }),
      );
    });
    logLine({
      event: "flower_quotes_generated",
      ok: true,
      trigger: options.trigger,
      date,
      scope,
      perBucket,
      activeBuckets: toGenerate,
      corpusUsed: corpus.usedNames,
      attempts: generated.attempts,
      totalQuotes: run.totalQuotes,
      durationMs: run.durationMs,
      model: run.model,
    });

    return {
      draft,
      published,
      run,
      prompt: promptResult.config,
      isDefaultPrompt: promptResult.isDefault,
      usage: generated.usage,
      corpusUsed: corpus.usedNames,
      activeBuckets: toGenerate,
    };
  } catch (error) {
    const run: LastRun = {
      attemptedAt,
      finishedAt: new Date().toISOString(),
      trigger: options.trigger,
      ok: false,
      model: config.llmModel,
      durationMs: Date.now() - startedAt,
      error: safeError(error, config),
    };
    await saveLastRun(env, run).catch((writeError) => {
      console.error(
        JSON.stringify({
          event: "flower_quotes_last_run_write_failed",
          error: safeError(writeError, config),
        }),
      );
    });
    logLine({
      event: "flower_quotes_generation_failed",
      ok: false,
      trigger: options.trigger,
      durationMs: run.durationMs,
      error: run.error,
    });
    throw error;
  }
}

/**
 * Cron entry. The scheduled timestamp is used (rather than the current time)
 * so a delayed or retried run still targets the intended Beijing date.
 */
export async function runScheduled(
  env: Env,
  scheduledTime: number = Date.now(),
): Promise<void> {
  try {
    await runGeneration(env, {
      trigger: "cron",
      publish: true,
      scope: "today",
      date: beijingDate(scheduledTime),
    });
  } catch {
    // runGeneration already recorded a sanitized error in meta:last-run.
  }
}
