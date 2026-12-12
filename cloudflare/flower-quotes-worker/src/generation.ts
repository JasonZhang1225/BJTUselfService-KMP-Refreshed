import { MAX_PER_BUCKET, MIN_PER_BUCKET, readConfig } from "./config.ts";
import { HttpError, ValidationError } from "./errors.ts";
import { generateQuoteBuckets } from "./llm.ts";
import {
  assertDateString,
  beijingDate,
  buildFlowerQuotes,
  countsFor,
  totalQuotes,
} from "./quotes.ts";
import { redactSecrets } from "./security.ts";
import {
  publishQuotes,
  readPromptConfig,
  saveDraft,
  saveLastRun,
} from "./store.ts";
import type {
  Env,
  FlowerQuotes,
  GenerationOptions,
  GenerationOutcome,
  LastRun,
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

export async function runGeneration(
  env: Env,
  options: GenerationOptions,
): Promise<GenerationOutcome> {
  const config = readConfig(env);
  const promptResult = await readPromptConfig(env);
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

  const startedAt = Date.now();
  const attemptedAt = new Date(startedAt).toISOString();
  const totalBudgetMs = options.trigger === "cron" ? 10 * 60 * 1000 : 27_000;
  const deadlineAt = startedAt + totalBudgetMs;

  try {
    const generated = await generateQuoteBuckets(
      config,
      promptResult.config,
      date,
      perBucket,
      options.fetcher,
      deadlineAt,
    );
    const draft = buildFlowerQuotes(generated.buckets, date, Date.now());
    await saveDraft(env, draft);

    let published: FlowerQuotes | undefined;
    if (options.publish) {
      published = await publishQuotes(env, {
        buckets: generated.buckets,
        date,
        expectedUpdatedAt: options.expectedUpdatedAt,
      });
    }

    const run: LastRun = {
      attemptedAt,
      finishedAt: new Date().toISOString(),
      trigger: options.trigger,
      ok: true,
      model: generated.model,
      durationMs: Date.now() - startedAt,
      counts: countsFor(generated.buckets),
      totalQuotes: totalQuotes(generated.buckets),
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
      perBucket,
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
      date: beijingDate(scheduledTime),
    });
  } catch {
    // runGeneration already recorded a sanitized error in meta:last-run.
  }
}
