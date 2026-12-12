import {
  DEFAULT_CRON,
  MAX_ADMIN_JSON_BYTES,
  MAX_PER_BUCKET,
  MAX_PROMPT_JSON_BYTES,
  MIN_PER_BUCKET,
  SERVICE_NAME,
  TIME_ZONE,
  readConfig,
} from "./config.ts";
import { HttpError, ValidationError } from "./errors.ts";
import { runGeneration } from "./generation.ts";
import { jsonResponse, methodNotAllowed, notFound, readJsonObject } from "./http.ts";
import {
  PROMPT_PLACEHOLDERS,
  getDefaultPromptConfig,
  validatePromptText,
} from "./prompt.ts";
import {
  assertDateString,
  beijingDate,
  countsFor,
  totalQuotes,
  validateQuoteBuckets,
} from "./quotes.ts";
import { redactSecrets } from "./security.ts";
import {
  deletePromptConfig,
  publishDraft,
  publishQuotes,
  readDraftOrNull,
  readLastRun,
  readLatestOrNull,
  readPromptConfig,
  rollbackQuotes,
  writePromptConfig,
} from "./store.ts";
import type { Env, FlowerQuotes, PromptConfig } from "./types.ts";

function asRecord(value: unknown): Record<string, unknown> | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return null;
  }
  return value as Record<string, unknown>;
}

function parseOptionalInteger(
  value: unknown,
  field: string,
  min: number,
  max: number,
): number | undefined {
  if (value === undefined) return undefined;
  if (
    typeof value !== "number" ||
    !Number.isSafeInteger(value) ||
    value < min ||
    value > max
  ) {
    throw new ValidationError(`${field} 必须是 ${min}–${max} 的整数`);
  }
  return value;
}

function parseOptionalBoolean(
  value: unknown,
  field: string,
): boolean | undefined {
  if (value === undefined) return undefined;
  if (typeof value !== "boolean") {
    throw new ValidationError(`${field} 必须是布尔值`);
  }
  return value;
}

function parseDate(value: unknown): string {
  if (typeof value !== "string") {
    throw new ValidationError("date 必须是 YYYY-MM-DD 字符串");
  }
  return assertDateString(value);
}

function summarize(payload: FlowerQuotes) {
  return {
    version: payload.version,
    date: payload.date,
    updatedAt: payload.updatedAt,
    counts: countsFor(payload.buckets),
    totalQuotes: totalQuotes(payload.buckets),
  };
}

function summarizePrompt(prompt: PromptConfig) {
  return {
    updatedAt: prompt.updatedAt,
    systemPromptLength: prompt.systemPrompt.length,
    userPromptLength: prompt.userPrompt.length,
  };
}

function safeMessage(error: unknown, env: Env): string {
  const config = readConfig(env);
  return redactSecrets(
    error instanceof Error ? error.message : String(error),
    [config.apiKey, config.adminToken],
  ).slice(0, 600);
}

async function tryRead<T>(
  loader: () => Promise<T>,
  env: Env,
): Promise<{ value?: T; error?: string }> {
  try {
    return { value: await loader() };
  } catch (error) {
    return { error: safeMessage(error, env) };
  }
}

function baseUrlHost(env: Env): string {
  try {
    return new URL(readConfig(env).llmBaseUrl).host;
  } catch {
    return "invalid";
  }
}

async function handleState(env: Env): Promise<Response> {
  const config = readConfig(env);
  const latestResult = await tryRead(() => readLatestOrNull(env), env);
  const draftResult = await tryRead(() => readDraftOrNull(env), env);
  const promptResult = await tryRead(() => readPromptConfig(env), env);
  const lastRunResult = await tryRead(() => readLastRun(env), env);

  return jsonResponse({
    ok: true,
    service: SERVICE_NAME,
    now: new Date().toISOString(),
    timezone: TIME_ZONE,
    cron: DEFAULT_CRON,
    latest: latestResult.value ? summarize(latestResult.value.payload) : null,
    latestError: latestResult.error ?? null,
    draft: draftResult.value ? summarize(draftResult.value) : null,
    draftError: draftResult.error ?? null,
    prompt: promptResult.value
      ? {
          ...summarizePrompt(promptResult.value.config),
          isDefault: promptResult.value.isDefault,
          warning: promptResult.value.warning ?? null,
        }
      : null,
    promptError: promptResult.error ?? null,
    lastRun: lastRunResult.value ?? null,
    lastRunError: lastRunResult.error ?? null,
    config: {
      model: config.llmModel,
      baseUrlHost: baseUrlHost(env),
      perBucket: config.perBucket,
      temperature: config.temperature,
      jsonMode: config.jsonMode,
      maxTokens: config.maxTokens,
      timeoutMs: config.timeoutMs,
      secrets: {
        apiKeyConfigured: Boolean(config.apiKey),
        adminTokenConfigured: Boolean(config.adminToken),
      },
    },
  });
}

async function handleGetQuotes(env: Env): Promise<Response> {
  const latest = await readLatestOrNull(env);
  if (!latest) {
    throw new HttpError(404, "quotes_not_found", "尚未发布台词池");
  }
  return jsonResponse({ ok: true, latest: latest.payload });
}

async function handlePutQuotes(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, { maxBytes: MAX_ADMIN_JSON_BYTES });
  const wrapped = asRecord(body.quotes);
  const source = wrapped ?? body;
  const expectedUpdatedAt = parseOptionalInteger(
    body.expectedUpdatedAt,
    "expectedUpdatedAt",
    0,
    Number.MAX_SAFE_INTEGER,
  );
  const date =
    body.date !== undefined && body.date !== ""
      ? parseDate(body.date)
      : source.date !== undefined && source.date !== ""
        ? parseDate(source.date)
        : beijingDate();
  const buckets = validateQuoteBuckets(source.buckets ?? source, {
    minPerBucket: 1,
    maxPerBucket: 30,
  });
  const latest = await publishQuotes(env, {
    buckets,
    date,
    expectedUpdatedAt,
  });
  return jsonResponse({ ok: true, latest });
}

async function handleGenerate(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    allowEmpty: true,
    maxBytes: MAX_ADMIN_JSON_BYTES,
  });
  const publish = parseOptionalBoolean(body.publish, "publish") ?? false;
  const date =
    body.date === undefined || body.date === ""
      ? beijingDate()
      : parseDate(body.date);
  const perBucket = parseOptionalInteger(
    body.perBucket,
    "perBucket",
    MIN_PER_BUCKET,
    MAX_PER_BUCKET,
  );
  const expectedUpdatedAt = parseOptionalInteger(
    body.expectedUpdatedAt,
    "expectedUpdatedAt",
    0,
    Number.MAX_SAFE_INTEGER,
  );

  const outcome = await runGeneration(env, {
    trigger: "admin",
    publish,
    date,
    perBucket,
    expectedUpdatedAt,
  });

  return jsonResponse({
    ok: true,
    draft: outcome.draft,
    published: outcome.published ?? null,
    run: outcome.run,
    prompt: {
      updatedAt: outcome.prompt.updatedAt,
      isDefault: outcome.isDefaultPrompt,
    },
    usage: outcome.usage ?? null,
  });
}

async function handlePublish(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    allowEmpty: true,
    maxBytes: MAX_ADMIN_JSON_BYTES,
  });
  if (body.quotes !== undefined && body.draft === true) {
    throw new ValidationError("quotes 与 draft 不能同时使用");
  }
  const expectedUpdatedAt = parseOptionalInteger(
    body.expectedUpdatedAt,
    "expectedUpdatedAt",
    0,
    Number.MAX_SAFE_INTEGER,
  );
  const date =
    body.date === undefined || body.date === ""
      ? undefined
      : parseDate(body.date);

  if (body.quotes !== undefined) {
    const source = asRecord(body.quotes);
    if (!source) {
      throw new ValidationError("quotes 必须是 JSON 对象");
    }
    const sourceDate =
      date ??
      (source.date !== undefined && source.date !== ""
        ? parseDate(source.date)
        : beijingDate());
    const buckets = validateQuoteBuckets(source.buckets ?? source, {
      minPerBucket: 1,
      maxPerBucket: 30,
    });
    const latest = await publishQuotes(env, {
      buckets,
      date: sourceDate,
      expectedUpdatedAt,
    });
    return jsonResponse({ ok: true, latest });
  }

  if (body.draft === false) {
    throw new ValidationError("draft=false 时必须同时提供 quotes");
  }

  const latest = await publishDraft(env, { date, expectedUpdatedAt });
  return jsonResponse({ ok: true, latest });
}

async function handleRollback(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    allowEmpty: true,
    maxBytes: MAX_ADMIN_JSON_BYTES,
  });
  const expectedUpdatedAt = parseOptionalInteger(
    body.expectedUpdatedAt,
    "expectedUpdatedAt",
    0,
    Number.MAX_SAFE_INTEGER,
  );
  const date =
    body.date === undefined || body.date === ""
      ? undefined
      : parseDate(body.date);
  const latest = await rollbackQuotes(env, { date, expectedUpdatedAt });
  return jsonResponse({ ok: true, latest });
}

async function handleGetDraft(env: Env): Promise<Response> {
  const draft = await readDraftOrNull(env);
  if (!draft) {
    throw new HttpError(404, "draft_not_found", "还没有预览稿");
  }
  return jsonResponse({ ok: true, draft });
}

async function handleGetPrompt(env: Env): Promise<Response> {
  const prompt = await readPromptConfig(env);
  return jsonResponse({
    ok: true,
    prompt: prompt.config,
    isDefault: prompt.isDefault,
    warning: prompt.warning ?? null,
    defaults: getDefaultPromptConfig(),
    placeholders: PROMPT_PLACEHOLDERS,
  });
}

async function handlePutPrompt(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    maxBytes: MAX_PROMPT_JSON_BYTES,
  });
  if (body.systemPrompt === undefined && body.userPrompt === undefined) {
    throw new ValidationError("至少提供 systemPrompt 或 userPrompt");
  }
  const current = await readPromptConfig(env);
  const systemPrompt =
    body.systemPrompt === undefined
      ? validatePromptText("systemPrompt", current.config.systemPrompt)
      : validatePromptText("systemPrompt", body.systemPrompt);
  const userPrompt =
    body.userPrompt === undefined
      ? validatePromptText("userPrompt", current.config.userPrompt)
      : validatePromptText("userPrompt", body.userPrompt);

  const prompt = await writePromptConfig(env, systemPrompt, userPrompt);
  return jsonResponse({ ok: true, prompt, isDefault: false });
}

async function handleDeletePrompt(env: Env): Promise<Response> {
  await deletePromptConfig(env);
  const prompt = getDefaultPromptConfig();
  return jsonResponse({ ok: true, prompt, isDefault: true });
}

/**
 * Authenticated admin API. The router calls `requireAdmin` before this
 * function, so every branch is protected, including unknown paths.
 */
export async function handleAdminApi(
  request: Request,
  env: Env,
  path: string,
): Promise<Response> {
  const method = request.method.toUpperCase();

  if (path === "/admin/api/state") {
    if (method !== "GET") return methodNotAllowed("GET");
    return handleState(env);
  }
  if (path === "/admin/api/quotes") {
    if (method === "GET") return handleGetQuotes(env);
    if (method === "PUT") return handlePutQuotes(request, env);
    return methodNotAllowed("GET, PUT");
  }
  if (path === "/admin/api/draft") {
    if (method !== "GET") return methodNotAllowed("GET");
    return handleGetDraft(env);
  }
  if (path === "/admin/api/prompt") {
    if (method === "GET") return handleGetPrompt(env);
    if (method === "PUT") return handlePutPrompt(request, env);
    if (method === "DELETE") return handleDeletePrompt(env);
    return methodNotAllowed("GET, PUT, DELETE");
  }
  if (path === "/admin/api/generate") {
    if (method !== "POST") return methodNotAllowed("POST");
    return handleGenerate(request, env);
  }
  if (path === "/admin/api/publish") {
    if (method !== "POST") return methodNotAllowed("POST");
    return handlePublish(request, env);
  }
  if (path === "/admin/api/rollback") {
    if (method !== "POST") return methodNotAllowed("POST");
    return handleRollback(request, env);
  }
  return notFound();
}
