import {
  DEFAULT_CRON,
  MAX_ADMIN_JSON_BYTES,
  MAX_CORPUS_JSON_BYTES,
  MAX_PER_BUCKET,
  MAX_PROMPT_JSON_BYTES,
  MIN_PER_BUCKET,
  PROVIDER_PRESETS,
  SERVICE_NAME,
  TIME_ZONE,
  defaultReasoningEffortFor,
  defaultThinkingEnabledFor,
  providerForEndpoint,
  isAllowedLlmOrigin,
  readConfig,
} from "./config.ts";
import { buildCalendarContext } from "./context.ts";
import { HttpError, ValidationError } from "./errors.ts";
import { runGeneration } from "./generation.ts";
import { jsonResponse, methodNotAllowed, notFound, readJsonObject } from "./http.ts";
import {
  PROMPT_PLACEHOLDERS,
  getDefaultPromptConfig,
  validateCampusPhase,
  validateIncludeThoughts,
  validateOptionalMaxTokens,
  validateOptionalTimeoutMs,
  validatePromptText,
  validateProviderBaseUrl,
  validateProviderId,
  validateProviderModel,
  validateQuotesPerBucket,
  validateReasoningEffort,
  validateThinkingEnabled,
} from "./prompt.ts";
import {
  PUBLIC_DATA_MAX_JSON_BYTES,
  PUBLIC_DATA_PATH,
  deletePublicData,
  publishPublicData,
  readPublicDataOrNull,
  summarizePublicData,
} from "./publicData.ts";
import {
  activeBucketsForDate,
  assertDateString,
  beijingDate,
  countsFor,
  totalQuotes,
  validateQuoteBuckets,
} from "./quotes.ts";
import { redactSecrets } from "./security.ts";
import {
  deletePromptConfig,
  deleteStoredProviderKey,
  listProviderKeyStatuses,
  publishDraft,
  publishQuotes,
  readCorpus,
  readDraftOrNull,
  readLastRun,
  readLatestOrNull,
  readPromptConfig,
  rollbackQuotes,
  writeCorpus,
  writePromptConfig,
  writeStoredProviderKey,
} from "./store.ts";
import { BUCKET_NAMES } from "./types.ts";
import {
  WEATHER_PROMPT_GUIDANCE,
  buildWeatherSummary,
  fetchWeatherContext,
  readWeatherAlerts,
  readWeatherHistory,
  weatherAdminView,
} from "./weather.ts";
import type {
  CorpusEntry,
  Env,
  FlowerQuotes,
  FlowerQuotesDraft,
  GenerationScope,
  PromptConfig,
  ReasoningEffort,
} from "./types.ts";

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
    revision: payload.revision,
    source: payload.source,
    contextLabel: payload.contextLabel,
    activeBuckets: payload.activeBuckets,
    corpusUsed: payload.corpusUsed,
    model: payload.model ?? null,
    counts: countsFor(payload.buckets),
    totalQuotes: totalQuotes(payload.buckets),
  };
}

function summarizeDraft(payload: FlowerQuotesDraft) {
  return {
    ...summarize(payload),
    draftRevision: payload.draftRevision,
  };
}

function summarizePrompt(prompt: PromptConfig) {
  return {
    updatedAt: prompt.updatedAt,
    systemPromptLength: prompt.systemPrompt.length,
    userPromptLength: prompt.userPrompt.length,
    quotesPerBucket: prompt.quotesPerBucket,
    campusPhase: prompt.campusPhase,
  };
}

function parseScope(value: unknown): GenerationScope {
  if (value === undefined) return "today";
  if (value !== "today" && value !== "all") {
    throw new ValidationError('scope 只能是 "today" 或 "all"');
  }
  return value;
}

function safeMessage(error: unknown, env: Env): string {
  const config = readConfig(env);
  return redactSecrets(
    error instanceof Error ? error.message : String(error),
    [
      config.apiKey,
      config.deepseekApiKey,
      config.geminiApiKey,
      config.geminiProxyKey,
      config.adminToken,
      env.QWEATHER_API_KEY,
      env.QWEATHER_PRIVATE_KEY,
    ],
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

function baseUrlHost(url: string): string {
  try {
    return new URL(url).host;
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
  const corpusResult = await tryRead(() => readCorpus(env), env);
  const publicDataResult = await tryRead(() => readPublicDataOrNull(env), env);
  const prompt = promptResult.value?.config;
  const effectiveProvider = prompt?.provider ?? config.llmProvider;
  const preset =
    effectiveProvider === "deepseek" || effectiveProvider === "gemini"
      ? PROVIDER_PRESETS[effectiveProvider]
      : null;
  const effectiveBaseUrl =
    prompt?.baseUrl || preset?.baseUrl || config.llmBaseUrl;
  const effectiveModel =
    prompt?.model || preset?.defaultModel || config.llmModel;
  const effectiveMaxTokens =
    prompt && prompt.maxTokens > 0 ? prompt.maxTokens : config.maxTokens;
  const effectiveTimeoutMs =
    prompt && prompt.timeoutMs > 0 ? prompt.timeoutMs : config.timeoutMs;
  const keyStatuses = await listProviderKeyStatuses(
    env,
    config,
    { provider: effectiveProvider, baseUrl: effectiveBaseUrl },
  );
  const activeKeyStatus = keyStatuses.statuses[effectiveProvider];
  const today = beijingDate();
  const calendar = buildCalendarContext(today, prompt?.campusPhase ?? "");
  const weatherHistoryResult = await tryRead(() => readWeatherHistory(env), env);
  const weatherAlertsResult = await tryRead(() => readWeatherAlerts(env, today), env);
  const cachedAlerts = weatherAlertsResult.value ?? [];
  const cachedWeatherSummary =
    (weatherHistoryResult.value && weatherHistoryResult.value.length > 0) ||
    cachedAlerts.length > 0
      ? buildWeatherSummary(
          today,
          [],
          [],
          weatherHistoryResult.value ?? [],
          cachedAlerts,
        )
      : "";
  const cachedWeatherPrompt = cachedWeatherSummary
    ? `天气参考（仅供语境氛围参考，不对外公开）：\n${cachedWeatherSummary}\n${WEATHER_PROMPT_GUIDANCE}`
    : "";
  const contextPromptText = [calendar.promptText, cachedWeatherPrompt]
    .filter((part) => part.length > 0)
    .join("\n\n");

  return jsonResponse({
    ok: true,
    service: SERVICE_NAME,
    now: new Date().toISOString(),
    timezone: TIME_ZONE,
    cron: DEFAULT_CRON,
    latest: latestResult.value ? summarize(latestResult.value.payload) : null,
    latestError: latestResult.error ?? null,
    draft: draftResult.value ? summarizeDraft(draftResult.value) : null,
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
    context: {
      date: today,
      contextLabel: calendar.contextLabel,
      activeBuckets: activeBucketsForDate(today),
      promptText: contextPromptText,
    },
    corpus: corpusResult.value
      ? {
          isDefault: corpusResult.value.isDefault,
          warning: corpusResult.value.warning ?? null,
          total: corpusResult.value.entries.length,
          enabled: corpusResult.value.entries.filter((entry) => entry.enabled)
            .length,
          pinned: corpusResult.value.entries.filter(
            (entry) => entry.enabled && entry.pinned,
          ).length,
        }
      : null,
    corpusError: corpusResult.error ?? null,
    publicData: publicDataResult.value
      ? summarizePublicData(publicDataResult.value)
      : null,
    publicDataError: publicDataResult.error ?? null,
    publicDataPath: PUBLIC_DATA_PATH,
    config: {
      provider: effectiveProvider,
      model: effectiveModel,
      baseUrl: effectiveBaseUrl,
      baseUrlHost: baseUrlHost(effectiveBaseUrl),
      thinkingEnabled: prompt?.thinkingEnabled ?? config.thinkingEnabled,
      reasoningEffort: prompt?.reasoningEffort ?? config.reasoningEffort,
      includeThoughts: prompt?.includeThoughts ?? config.includeThoughts,
      perBucket: prompt?.quotesPerBucket ?? config.perBucket,
      temperature: config.temperature,
      jsonMode: config.jsonMode,
      maxTokens: effectiveMaxTokens,
      timeoutMs: effectiveTimeoutMs,
      allowedLlmOrigins: config.allowedLlmOrigins,
      presets: Object.values(PROVIDER_PRESETS),
      providerKeys: keyStatuses.statuses,
      providerKeysWarning: keyStatuses.warning ?? null,
      secrets: {
        apiKeyConfigured: Boolean(activeKeyStatus?.configured),
        adminTokenConfigured: Boolean(config.adminToken),
      },
    },
  });
}

async function handleGetPublicData(env: Env): Promise<Response> {
  const payload = await readPublicDataOrNull(env);
  return jsonResponse({
    ok: true,
    path: PUBLIC_DATA_PATH,
    payload,
  });
}

async function handlePutPublicData(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    maxBytes: PUBLIC_DATA_MAX_JSON_BYTES,
  });
  const payload = await publishPublicData(env, body);
  return jsonResponse({
    ok: true,
    path: PUBLIC_DATA_PATH,
    payload,
  });
}

async function handleDeletePublicData(env: Env): Promise<Response> {
  await deletePublicData(env);
  return jsonResponse({
    ok: true,
    path: PUBLIC_DATA_PATH,
    payload: null,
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
    source: "manual_override",
    activeBuckets: [...BUCKET_NAMES],
    corpusUsed: [],
  });
  return jsonResponse({ ok: true, latest });
}

function parseGenerateBody(body: Record<string, unknown>) {
  const publish = parseOptionalBoolean(body.publish, "publish") ?? false;
  const scope = parseScope(body.scope);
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
  return { publish, scope, date, perBucket, expectedUpdatedAt };
}

function formatGenerateOutcome(outcome: Awaited<ReturnType<typeof runGeneration>>) {
  return {
    ok: true,
    draft: outcome.draft,
    published: outcome.published ?? null,
    run: outcome.run,
    prompt: {
      updatedAt: outcome.prompt.updatedAt,
      isDefault: outcome.isDefaultPrompt,
    },
    usage: outcome.usage ?? null,
    reasoningContent: outcome.reasoningContent ?? null,
    corpusUsed: outcome.corpusUsed,
    activeBuckets: outcome.activeBuckets,
    weatherSummary: outcome.weatherSummary ?? null,
  };
}

async function handleGenerate(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    allowEmpty: true,
    maxBytes: MAX_ADMIN_JSON_BYTES,
  });
  const params = parseGenerateBody(body);

  const outcome = await runGeneration(env, {
    trigger: "admin",
    ...params,
  });

  return jsonResponse(formatGenerateOutcome(outcome));
}

async function handleGenerateStream(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    allowEmpty: true,
    maxBytes: MAX_ADMIN_JSON_BYTES,
  });
  const params = parseGenerateBody(body);

  const encoder = new TextEncoder();
  let closed = false;
  let heartbeatTimer: ReturnType<typeof setInterval> | undefined;

  const stream = new ReadableStream<Uint8Array>({
    async start(controller) {
      const enqueueRaw = (text: string) => {
        if (closed) return;
        try {
          controller.enqueue(encoder.encode(text));
        } catch {
          closed = true;
        }
      };
      const sendEvent = (event: string, data: unknown) => {
        enqueueRaw(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`);
      };

      // Keep Cloudflare's ~100s edge proxy idle timeout reset during long thinking.
      heartbeatTimer = setInterval(() => {
        enqueueRaw(": ping\n\n");
      }, 15_000);

      try {
        const outcome = await runGeneration(env, {
          trigger: "admin",
          ...params,
          onStatus: (statusEvent) => {
            sendEvent("status", statusEvent);
          },
          onReasoningDelta: (delta, attempt) => {
            sendEvent("reasoning", { attempt, delta });
          },
          onContentDelta: (delta, attempt) => {
            sendEvent("content", { attempt, delta });
          },
        });
        sendEvent("done", formatGenerateOutcome(outcome));
      } catch (error) {
        const status = error instanceof HttpError ? error.status : 500;
        const code = error instanceof HttpError ? error.code : "internal_error";
        const details = error instanceof HttpError ? error.details : undefined;
        sendEvent("error", {
          ok: false,
          status,
          error: code,
          message: safeMessage(error, env),
          ...(details !== undefined ? { details } : {}),
        });
      } finally {
        if (heartbeatTimer !== undefined) {
          clearInterval(heartbeatTimer);
          heartbeatTimer = undefined;
        }
        if (!closed) {
          closed = true;
          try {
            controller.close();
          } catch {
            // Ignore already-closed stream.
          }
        }
      }
    },
    cancel() {
      closed = true;
      if (heartbeatTimer !== undefined) {
        clearInterval(heartbeatTimer);
        heartbeatTimer = undefined;
      }
    },
  });

  return new Response(stream, {
    status: 200,
    headers: {
      "Content-Type": "text/event-stream; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      "X-Accel-Buffering": "no",
    },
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
      source: "manual_override",
      activeBuckets: [...BUCKET_NAMES],
      corpusUsed: [],
    });
    return jsonResponse({ ok: true, latest });
  }

  if (body.draft === false) {
    throw new ValidationError("draft=false 时必须同时提供 quotes");
  }

  let expectedDraftRevision: string | undefined;
  if (body.expectedDraftRevision !== undefined) {
    if (
      typeof body.expectedDraftRevision !== "string" ||
      body.expectedDraftRevision.trim().length === 0
    ) {
      throw new ValidationError("expectedDraftRevision 必须是非空字符串");
    }
    expectedDraftRevision = body.expectedDraftRevision.trim();
  } else {
    throw new ValidationError("发布预览稿必须提供 expectedDraftRevision");
  }

  const latest = await publishDraft(env, {
    date,
    expectedUpdatedAt,
    expectedDraftRevision,
  });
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
  const config = readConfig(env);
  const defaults = getDefaultPromptConfig({
    provider: config.llmProvider,
    baseUrl: config.llmBaseUrl,
    model: config.llmModel,
    thinkingEnabled: config.thinkingEnabled,
    reasoningEffort: config.reasoningEffort,
    includeThoughts: config.includeThoughts,
    maxTokens: 0,
    timeoutMs: 0,
    quotesPerBucket: config.perBucket,
  });
  const preset =
    prompt.config.provider === "deepseek" || prompt.config.provider === "gemini"
      ? PROVIDER_PRESETS[prompt.config.provider]
      : null;
  const effectiveBaseUrl =
    prompt.config.baseUrl || preset?.baseUrl || defaults.baseUrl;
  const effectiveModel =
    prompt.config.model || preset?.defaultModel || defaults.model;
  const keyStatuses = await listProviderKeyStatuses(
    env,
    config,
    { provider: prompt.config.provider, baseUrl: effectiveBaseUrl },
  );

  return jsonResponse({
    ok: true,
    prompt: {
      ...prompt.config,
      baseUrl: effectiveBaseUrl,
      model: effectiveModel,
    },
    isDefault: prompt.isDefault,
    warning: prompt.warning ?? null,
    defaults,
    envDefaults: {
      maxTokens: config.maxTokens,
      timeoutMs: config.timeoutMs,
      quotesPerBucket: config.perBucket,
    },
    presets: Object.values(PROVIDER_PRESETS),
    providerKeys: keyStatuses.statuses,
    providerKeysWarning: keyStatuses.warning ?? null,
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
  if (
    body.systemPrompt === undefined &&
    body.userPrompt === undefined &&
    body.provider === undefined &&
    body.baseUrl === undefined &&
    body.model === undefined &&
    body.thinkingEnabled === undefined &&
    body.reasoningEffort === undefined &&
    body.includeThoughts === undefined &&
    body.maxTokens === undefined &&
    body.timeoutMs === undefined &&
    body.quotesPerBucket === undefined &&
    body.campusPhase === undefined
  ) {
    throw new ValidationError("至少提供一项提示词、模型或时点配置");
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
  const baseUrl =
    body.baseUrl === undefined
      ? current.config.baseUrl
      : validateProviderBaseUrl(body.baseUrl);
  const config = readConfig(env);
  const provider =
    body.provider !== undefined
      ? validateProviderId(body.provider)
      : body.baseUrl !== undefined && baseUrl !== ""
        ? providerForEndpoint(config, baseUrl)
        : current.config.provider;
  const effectiveBaseUrl =
    baseUrl ||
    (provider === "deepseek" || provider === "gemini"
      ? PROVIDER_PRESETS[provider].baseUrl
      : config.llmBaseUrl);
  if (!isAllowedLlmOrigin(effectiveBaseUrl, config.allowedLlmOrigins)) {
    throw new ValidationError(
      "baseUrl 不在允许的服务商白名单内（请通过 ALLOWED_LLM_ORIGINS 显式授权）",
    );
  }
  if (providerForEndpoint(config, effectiveBaseUrl) !== provider) {
    throw new ValidationError("服务商与 baseUrl 不匹配，请同时选择正确的服务商和地址");
  }
  const model =
    body.model === undefined
      ? current.config.model
      : validateProviderModel(body.model);
  const providerChanged = provider !== current.config.provider;
  const thinkingEnabled =
    body.thinkingEnabled === undefined
      ? providerChanged
        ? defaultThinkingEnabledFor(provider)
        : current.config.thinkingEnabled
      : validateThinkingEnabled(body.thinkingEnabled);
  let reasoningEffort: ReasoningEffort;
  if (body.reasoningEffort !== undefined) {
    reasoningEffort = validateReasoningEffort(body.reasoningEffort, provider);
  } else if (providerChanged) {
    reasoningEffort = defaultReasoningEffortFor(provider);
  } else {
    reasoningEffort = current.config.reasoningEffort;
  }
  const includeThoughts =
    body.includeThoughts === undefined
      ? providerChanged
        ? provider === "gemini"
          ? PROVIDER_PRESETS.gemini.defaultIncludeThoughts
          : false
        : provider === "gemini"
          ? current.config.includeThoughts
          : false
      : validateIncludeThoughts(body.includeThoughts);
  const maxTokens =
    body.maxTokens === undefined
      ? current.config.maxTokens
      : validateOptionalMaxTokens(body.maxTokens);
  const timeoutMs =
    body.timeoutMs === undefined
      ? current.config.timeoutMs
      : validateOptionalTimeoutMs(body.timeoutMs);
  const quotesPerBucket =
    body.quotesPerBucket === undefined
      ? current.config.quotesPerBucket
      : validateQuotesPerBucket(body.quotesPerBucket);
  const campusPhase =
    body.campusPhase === undefined
      ? current.config.campusPhase
      : validateCampusPhase(body.campusPhase);

  const prompt = await writePromptConfig(env, {
    systemPrompt,
    userPrompt,
    provider,
    baseUrl,
    model,
    thinkingEnabled,
    reasoningEffort,
    includeThoughts: provider === "gemini" ? includeThoughts : false,
    maxTokens,
    timeoutMs,
    quotesPerBucket,
    campusPhase,
  });
  return jsonResponse({ ok: true, prompt, isDefault: false });
}

async function handlePutProviderKey(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    maxBytes: MAX_ADMIN_JSON_BYTES,
  });
  const provider = validateProviderId(body.provider);
  if (typeof body.apiKey !== "string") {
    throw new ValidationError("apiKey 必须是字符串");
  }
  const config = readConfig(env);
  const baseUrl = await writeStoredProviderKey(
    env, provider, body.apiKey,
    body.baseUrl === undefined ? undefined : validateProviderBaseUrl(body.baseUrl),
  );
  const keyStatuses = await listProviderKeyStatuses(env, config, { provider, baseUrl });
  return jsonResponse({
    ok: true,
    provider,
    providerKeys: keyStatuses.statuses,
  });
}

async function handleDeleteProviderKey(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    maxBytes: MAX_ADMIN_JSON_BYTES,
  });
  const provider = validateProviderId(body.provider);
  await deleteStoredProviderKey(
    env, provider,
    body.baseUrl === undefined ? undefined : validateProviderBaseUrl(body.baseUrl),
  );
  const config = readConfig(env);
  const keyStatuses = await listProviderKeyStatuses(env, config, (await readPromptConfig(env)).config);
  return jsonResponse({
    ok: true,
    provider,
    providerKeys: keyStatuses.statuses,
  });
}

async function handleGetCorpus(env: Env): Promise<Response> {
  const corpus = await readCorpus(env);
  return jsonResponse({
    ok: true,
    entries: corpus.entries,
    isDefault: corpus.isDefault,
    warning: corpus.warning ?? null,
  });
}

async function handlePutCorpus(
  request: Request,
  env: Env,
): Promise<Response> {
  const body = await readJsonObject(request, {
    maxBytes: MAX_CORPUS_JSON_BYTES,
  });
  const candidate = Array.isArray(body.entries) ? body.entries : body;
  if (!Array.isArray(candidate)) {
    throw new ValidationError("请求体必须是语料数组，或包含 entries 数组");
  }
  const entries: CorpusEntry[] = await writeCorpus(env, candidate);
  return jsonResponse({ ok: true, entries });
}

async function handleGetContext(
  request: Request,
  env: Env,
): Promise<Response> {
  const url = new URL(request.url);
  const rawDate = url.searchParams.get("date");
  const date =
    rawDate === null || rawDate.trim() === ""
      ? beijingDate()
      : assertDateString(rawDate.trim());
  const prompt = await readPromptConfig(env);
  const calendar = buildCalendarContext(
    date,
    url.searchParams.get("campusPhase") ?? prompt.config.campusPhase,
  );
  const weather = await fetchWeatherContext(env);
  const promptText = [calendar.promptText, weather.promptText]
    .filter((part) => part.length > 0)
    .join("\n\n");
  return jsonResponse({
    ok: true,
    contextLabel: calendar.contextLabel,
    promptText,
    weekday: calendar.weekday,
    season: calendar.season,
    lunar: calendar.lunar,
    solarTerm: calendar.solarTerm,
    festival: calendar.festival,
    activeBuckets: activeBucketsForDate(date),
    weather: weatherAdminView(weather),
  });
}

async function handleDeletePrompt(env: Env): Promise<Response> {
  await deletePromptConfig(env);
  const config = readConfig(env);
  const prompt = getDefaultPromptConfig({
    provider: config.llmProvider,
    baseUrl: config.llmBaseUrl,
    model: config.llmModel,
    thinkingEnabled: config.thinkingEnabled,
    reasoningEffort: config.reasoningEffort,
    includeThoughts: config.includeThoughts,
    maxTokens: 0,
    timeoutMs: 0,
    quotesPerBucket: config.perBucket,
  });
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
  if (path === "/admin/api/public-data") {
    if (method === "GET") return handleGetPublicData(env);
    if (method === "PUT") return handlePutPublicData(request, env);
    if (method === "DELETE") return handleDeletePublicData(env);
    return methodNotAllowed("GET, PUT, DELETE");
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
  if (path === "/admin/api/provider-key") {
    if (method === "PUT") return handlePutProviderKey(request, env);
    if (method === "DELETE") return handleDeleteProviderKey(request, env);
    return methodNotAllowed("PUT, DELETE");
  }
  if (path === "/admin/api/generate" || path === "/admin/api/regenerate") {
    if (method !== "POST") return methodNotAllowed("POST");
    return handleGenerate(request, env);
  }
  if (path === "/admin/api/generate-stream" || path === "/admin/api/regenerate-stream") {
    if (method !== "POST") return methodNotAllowed("POST");
    return handleGenerateStream(request, env);
  }
  if (path === "/admin/api/corpus") {
    if (method === "GET") return handleGetCorpus(env);
    if (method === "PUT") return handlePutCorpus(request, env);
    return methodNotAllowed("GET, PUT");
  }
  if (path === "/admin/api/context") {
    if (method !== "GET") return methodNotAllowed("GET");
    return handleGetContext(request, env);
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
