import {
  GENERATION_TOTAL_BUDGET_MS,
  MAX_PER_BUCKET,
  MIN_PER_BUCKET,
  PROVIDER_PRESETS,
  readConfig,
} from "./config.ts";
import { buildCalendarContext } from "./context.ts";
import { sampleCorpus } from "./corpus.ts";
import { HttpError, ValidationError } from "./errors.ts";
import { emptyWeatherContext, fetchWeatherContext } from "./weather.ts";
import type { WeatherContext } from "./weather.ts";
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
  resolveProviderApiKey,
  saveDraft,
  saveLastRun,
} from "./store.ts";
import { BUCKET_NAMES, CLASS_BUCKET_NAMES } from "./types.ts";
import type {
  BucketName,
  Env,
  FlowerQuotes,
  GenerationOptions,
  GenerationOutcome,
  LastRun,
  PromptConfig,
  QuoteBuckets,
  QuoteSource,
  RuntimeConfig,
} from "./types.ts";

function safeError(
  error: unknown,
  config: RuntimeConfig,
  extraSecrets: Array<string | undefined> = [],
): string {
  const message = error instanceof Error ? error.message : String(error);
  const code = error instanceof HttpError ? `[${error.code}] ` : "";
  return redactSecrets(`${code}${message}`, [
    config.apiKey,
    config.deepseekApiKey,
    config.geminiApiKey,
    config.geminiProxyKey,
    config.adminToken,
    ...extraSecrets,
  ]).slice(0, 600);
}

function logLine(data: Record<string, unknown>): void {
  // Structured logs only; never include prompts, headers, tokens or raw output.
  console.log(JSON.stringify(data));
}

async function effectiveRuntimeConfig(
  env: Env,
  prompt: PromptConfig,
): Promise<{
  config: RuntimeConfig;
  allSecrets: Array<string | undefined>;
}> {
  const base = readConfig(env);
  const provider = prompt.provider;
  const preset =
    provider === "deepseek" || provider === "gemini"
      ? PROVIDER_PRESETS[provider]
      : null;
  const llmBaseUrl = prompt.baseUrl || preset?.baseUrl || base.llmBaseUrl;
  const llmModel = prompt.model || preset?.defaultModel || base.llmModel;
  const resolvedKey = await resolveProviderApiKey(
    env,
    base,
    provider,
    llmBaseUrl,
  );
  const config: RuntimeConfig = {
    ...base,
    apiKey: resolvedKey.apiKey,
    llmProvider: provider,
    llmBaseUrl,
    llmModel,
    thinkingEnabled: prompt.thinkingEnabled,
    reasoningEffort: prompt.reasoningEffort,
    includeThoughts: prompt.includeThoughts,
    maxTokens: prompt.maxTokens > 0 ? prompt.maxTokens : base.maxTokens,
    timeoutMs: prompt.timeoutMs > 0 ? prompt.timeoutMs : base.timeoutMs,
  };
  return { config, allSecrets: resolvedKey.allSecrets };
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
  previousHasClassBuckets: boolean,
): { active: BucketName[]; toGenerate: BucketName[] } {
  if (scope === "all") {
    return { active: [...BUCKET_NAMES], toGenerate: [...BUCKET_NAMES] };
  }
  const active = activeBucketsForDate(date);
  const inherited = inheritedBucketsForDate(date);
  // A first run (or an older stored KV row whose inherited bucket has no
  // strict <=18-char quotes) generates the missing buckets too so the
  // published v2 payload always satisfies the strict 10-bucket contract.
  const missing = inherited.filter((bucket) => {
    if (
      !previousHasClassBuckets &&
      (CLASS_BUCKET_NAMES as readonly string[]).includes(bucket)
    ) {
      return true;
    }
    return strictlyValidInheritedLines(previous, bucket).length === 0;
  });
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
  let config: RuntimeConfig = readConfig(env);
  let allSecrets: Array<string | undefined> = [
    config.apiKey,
    config.deepseekApiKey,
    config.geminiApiKey,
    config.geminiProxyKey,
    config.adminToken,
    env.QWEATHER_API_KEY,
    env.QWEATHER_PRIVATE_KEY,
  ];

  try {
    const promptResult = await readPromptConfig(env);
    const resolved = await effectiveRuntimeConfig(env, promptResult.config);
    config = resolved.config;
    allSecrets = resolved.allSecrets;
    const totalBudgetMs = Math.max(
      GENERATION_TOTAL_BUDGET_MS,
      config.timeoutMs + 30_000,
    );
    const deadlineAt = startedAt + totalBudgetMs;
    const date = options.date ?? beijingDate();
    assertDateString(date);
    options.onStatus?.({
      phase: "preparing",
      attempt: 0,
      message: "正在准备校历、天气与参考语料…",
    });

    const perBucket =
      options.perBucket ??
      promptResult.config.quotesPerBucket ??
      config.perBucket;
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
      previous?.hasClassBuckets ?? false,
    );
    const corpusResult = await readCorpus(env);
    const corpus = sampleCorpus(corpusResult.entries);
    const calendar = buildCalendarContext(date, promptResult.config.campusPhase);
    let weather: WeatherContext = emptyWeatherContext(startedAt);
    if (config.apiKey) {
      try {
        weather = await fetchWeatherContext(env, {
          fetcher: options.weatherFetcher,
          nowMs: startedAt,
        });
      } catch {
        // Weather is optional context; never fail generation because of it.
        weather = emptyWeatherContext(startedAt);
      }
    }
    const promptContextText = [calendar.promptText, weather.promptText]
      .filter((part) => part.length > 0)
      .join("\n\n");

    const generated = await generateQuoteBuckets(
      config,
      promptResult.config,
      date,
      perBucket,
      options.fetcher,
      deadlineAt,
      {
        activeBuckets: toGenerate,
        context: promptContextText,
        corpus: corpus.text,
        corpusUsed: corpus.usedNames,
      },
      allSecrets,
      {
        stream: true,
        retryOnTimeout: options.trigger === "cron",
        retryDelayMs: options.retryDelayMs,
        onStatus: options.onStatus,
        onReasoningDelta: options.onReasoningDelta,
        onContentDelta: options.onContentDelta,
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
      model: generated.model,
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
      provider: config.llmProvider,
      model: generated.model,
      thinkingEnabled: config.thinkingEnabled,
      reasoningEffort: config.reasoningEffort,
      durationMs: Date.now() - startedAt,
      counts: countsFor(merged),
      totalQuotes: totalQuotes(merged),
      usage: generated.usage,
    };
    await saveLastRun(env, run).catch((error) => {
      console.error(
        JSON.stringify({
          event: "flower_quotes_last_run_write_failed",
          error: safeError(error, config, allSecrets),
        }),
      );
    });
    logLine({
      event: "flower_quotes_generated",
      ok: true,
      trigger: options.trigger,
      provider: config.llmProvider,
      thinkingEnabled: config.thinkingEnabled,
      reasoningEffort: config.reasoningEffort,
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
      reasoningContent: generated.reasoningContent,
      corpusUsed: corpus.usedNames,
      activeBuckets: toGenerate,
      weatherSummary: weather.summary || undefined,
    };
  } catch (error) {
    const run: LastRun = {
      attemptedAt,
      finishedAt: new Date().toISOString(),
      trigger: options.trigger,
      ok: false,
      provider: config.llmProvider,
      model: config.llmModel,
      thinkingEnabled: config.thinkingEnabled,
      reasoningEffort: config.reasoningEffort,
      durationMs: Date.now() - startedAt,
      error: safeError(error, config, allSecrets),
    };
    await saveLastRun(env, run).catch((writeError) => {
      console.error(
        JSON.stringify({
          event: "flower_quotes_last_run_write_failed",
          error: safeError(writeError, config, allSecrets),
        }),
      );
    });
    logLine({
      event: "flower_quotes_generation_failed",
      ok: false,
      trigger: options.trigger,
      provider: config.llmProvider,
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
