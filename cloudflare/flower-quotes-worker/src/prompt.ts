import {
  DEFAULT_PER_BUCKET,
  MAX_LLM_MAX_TOKENS,
  MAX_LLM_TIMEOUT_MS,
  MAX_PROMPT_SYSTEM_CHARS,
  MAX_PROMPT_USER_CHARS,
  MAX_QUOTES_PER_BUCKET_CONFIG,
  MIN_LLM_MAX_TOKENS,
  MIN_LLM_TIMEOUT_MS,
  MIN_QUOTES_PER_BUCKET_CONFIG,
  PROVIDER_PRESETS,
  defaultReasoningEffortFor,
  defaultThinkingEnabledFor,
  inferProviderFromBaseUrl,
  minQuotesPerBucket,
} from "./config.ts";
import { ValidationError } from "./errors.ts";
import {
  BUCKET_NAMES,
  LIBRARY_BUCKET_NAMES,
  LLM_PROVIDER_IDS,
  REASONING_EFFORTS,
  type BucketName,
  type ChatMessage,
  type LibraryBucketName,
  type LlmProviderId,
  type PromptConfig,
  type QuoteBucketName,
  type ReasoningEffort,
} from "./types.ts";
import type { ValidationIssue } from "./quotes.ts";

export const PROMPT_PLACEHOLDERS = [
  "{{date}}",
  "{{perBucket}}",
  "{{context}}",
  "{{corpus}}",
] as const;

export const BUCKET_LABELS: Record<BucketName, string> = {
  URGENT_DDL: "48 小时内有紧急 DDL",
  LATE_NIGHT: "23 点后的深夜",
  FRIDAY_FINISHED: "周五课程全部结束",
  FINISHED_HEAVY_DAY: "今天课很多且已全部结束",
  FINISHED_TODAY: "今天课程已结束",
  FREE_WEEKDAY: "工作日没有课",
  FREE_WEEKEND: "周末没有课",
  IN_CLASS: "当前正在上课中",
  UPCOMING_SOON: "距开课不超过 60 分钟，即将上课的准备与临近感",
  UPCOMING_LATER:
    "距开课超过 60 分钟，今天稍后还有课且时间宽裕、从容；禁止出现「快出门」「马上上课」「要迟到了」「冲去教室」等催促词",
};

/**
 * V3 personal library-seat reminder buckets. They may only be generated when
 * a local/authenticated library context is explicitly supplied; public/shared
 * dictionary generation never includes personal reservation data.
 */
export const LIBRARY_BUCKET_LABELS: Record<LibraryBucketName, string> = {
  LIBRARY_MORNING:
    "今晚已无课且明早有图书馆座位预约（个人语境，仅本地/受鉴权生成；提醒早睡早起去馆，不写入公开词库）",
  LIBRARY_CHECKIN:
    "临近图书馆座位签到窗口（个人语境，仅本地/受鉴权生成；提醒具体签到截止时刻，可用 {checkInAt} 表示 HH:mm 截止）",
};

const ALL_BUCKET_LABELS: Record<QuoteBucketName, string> = {
  ...BUCKET_LABELS,
  ...LIBRARY_BUCKET_LABELS,
};

const DEFAULT_SYSTEM_PROMPT = `你是北京交通大学校园应用「交大自由行」的文案编辑。你为一朵会变形的小花写首页状态台词。

写作要求：
1. 每句是单行中文短句，建议 8–18 个汉字（含标点），口语化、轻快，可以有一点诗意或幽默。可以化用校园生活、天气、夜晚、周末的意象，但必须是原创表达。
2. 不使用 emoji、颜文字、话题标签、Markdown、书名号、引号或换行；不要写真实姓名、学号、手机号、邮箱、网址。
3. 内容安全：不涉及政治、宗教、民族、地域、性别、专业歧视，不写医疗承诺、赌博、烟酒、借贷、恋爱暗示或任何令人不适的内容。
4. 参考语料只用于理解意象、气质和节奏：自然化用、改编或致敬即可。严禁捏造语料里不存在的“原句”，严禁连续大段照抄歌词或文案；任意一句与参考文本的连续重合不得超过 6 个汉字。
5. 单句严格不超过 18 个汉字（含标点），宁短勿长。
6. 如提供天气参考，合适场景可自然点缀 1–2 句冷暖体感、温差变化、雨雪或预警关心；避免像天气预报那样生硬报数，也不要每句都强行提天气。
7. 分桶语义要准确：IN_CLASS 写课中陪伴；UPCOMING_SOON 写 60 分钟内开课的准备、带齐东西和临近感；UPCOMING_LATER 写 60 分钟以后才开课的从容感，严禁出现「快出门」「马上上课」「要迟到了」「冲去教室」等催促词。
8. 公开/共享词库不混入个人预约信息：馆室、座位号、签到时刻只能来自上下文明确提供的“图书馆座位预约语境”，且仅用于 LIBRARY_MORNING / LIBRARY_CHECKIN 两个个人桶。LIBRARY_MORNING 提醒今晚早睡、明早去馆；LIBRARY_CHECKIN 必须写清上下文给出的签到截止 HH:mm。没有该语境时禁止输出这两个桶，也不得编造预约。
9. 按本次指定的分桶输出，只输出一个 JSON 对象，不要解释，不要代码块。`;

const DEFAULT_USER_PROMPT = `今天是 {{date}}。请为北京交通大学学生的首页空闲状态写一组小花台词，每个场景 {{perBucket}} 句。

本次日期、校园与天气上下文（可自然融入冷暖或雨雪关心）：
{{context}}

参考语料（只借鉴意象与气质，不照抄）：
{{corpus}}

只输出 JSON，不要输出任何解释。`;

export function getDefaultPromptConfig(
  defaults: {
    provider?: LlmProviderId;
    baseUrl?: string;
    model?: string;
    thinkingEnabled?: boolean;
    reasoningEffort?: ReasoningEffort;
    includeThoughts?: boolean;
    maxTokens?: number;
    timeoutMs?: number;
    quotesPerBucket?: number;
  } = {},
): PromptConfig {
  const baseUrl = defaults.baseUrl ?? "";
  const provider =
    defaults.provider ??
    (baseUrl ? inferProviderFromBaseUrl(baseUrl) : "deepseek");
  return {
    systemPrompt: DEFAULT_SYSTEM_PROMPT,
    userPrompt: DEFAULT_USER_PROMPT,
    provider,
    baseUrl,
    model: defaults.model ?? "",
    thinkingEnabled:
      defaults.thinkingEnabled ?? defaultThinkingEnabledFor(provider),
    reasoningEffort:
      defaults.reasoningEffort ?? defaultReasoningEffortFor(provider),
    includeThoughts: defaults.includeThoughts ?? false,
    maxTokens: defaults.maxTokens ?? 0,
    timeoutMs: defaults.timeoutMs ?? 0,
    quotesPerBucket: defaults.quotesPerBucket ?? DEFAULT_PER_BUCKET,
    campusPhase: "",
    updatedAt: 0,
  };
}

export function validateProviderId(value: unknown): LlmProviderId {
  if (typeof value !== "string") {
    throw new ValidationError("provider 必须是字符串");
  }
  const trimmed = value.trim().toLowerCase();
  if (!(LLM_PROVIDER_IDS as readonly string[]).includes(trimmed)) {
    throw new ValidationError(
      `provider 必须是 ${LLM_PROVIDER_IDS.join(" / ")} 之一`,
    );
  }
  return trimmed as LlmProviderId;
}

export function validateThinkingEnabled(value: unknown): boolean {
  if (typeof value !== "boolean") {
    throw new ValidationError("thinkingEnabled 必须是布尔值");
  }
  return value;
}

export function validateIncludeThoughts(value: unknown): boolean {
  if (typeof value !== "boolean") {
    throw new ValidationError("includeThoughts 必须是布尔值");
  }
  return value;
}

export function validateReasoningEffort(
  value: unknown,
  provider?: LlmProviderId,
): ReasoningEffort {
  if (typeof value !== "string") {
    throw new ValidationError("reasoningEffort 必须是字符串");
  }
  const normalized = value.trim().toLowerCase();
  if (!(REASONING_EFFORTS as readonly string[]).includes(normalized)) {
    throw new ValidationError(
      `reasoningEffort 不合法：支持 none / minimal / low / medium / high / xhigh / max 或留空`,
    );
  }
  const effort = normalized as ReasoningEffort;
  if (effort !== "" && (provider === "deepseek" || provider === "gemini")) {
    const allowed = PROVIDER_PRESETS[provider].supportedEfforts;
    if (!allowed.includes(effort)) {
      throw new ValidationError(
        `${PROVIDER_PRESETS[provider].label} 仅支持思考强度：${allowed.join(" / ")}`,
      );
    }
  }
  return effort;
}

export function validateOptionalMaxTokens(value: unknown): number {
  if (value === "" || value === null || value === 0) return 0;
  if (
    typeof value !== "number" ||
    !Number.isSafeInteger(value) ||
    value < MIN_LLM_MAX_TOKENS ||
    value > MAX_LLM_MAX_TOKENS
  ) {
    throw new ValidationError(
      `maxTokens 必须是 ${MIN_LLM_MAX_TOKENS}–${MAX_LLM_MAX_TOKENS} 的整数（或 0 表示跟随默认）`,
    );
  }
  return value;
}

export function validateQuotesPerBucket(value: unknown): number {
  if (value === "" || value === null || value === undefined) {
    throw new ValidationError(
      `quotesPerBucket 必须是 ${MIN_QUOTES_PER_BUCKET_CONFIG}–${MAX_QUOTES_PER_BUCKET_CONFIG} 的整数`,
    );
  }
  if (
    typeof value !== "number" ||
    !Number.isSafeInteger(value) ||
    value < MIN_QUOTES_PER_BUCKET_CONFIG ||
    value > MAX_QUOTES_PER_BUCKET_CONFIG
  ) {
    throw new ValidationError(
      `quotesPerBucket 必须是 ${MIN_QUOTES_PER_BUCKET_CONFIG}–${MAX_QUOTES_PER_BUCKET_CONFIG} 的整数`,
    );
  }
  return value;
}

export function validateOptionalTimeoutMs(value: unknown): number {
  if (value === "" || value === null || value === 0) return 0;
  if (
    typeof value !== "number" ||
    !Number.isSafeInteger(value) ||
    value < MIN_LLM_TIMEOUT_MS ||
    value > MAX_LLM_TIMEOUT_MS
  ) {
    throw new ValidationError(
      `timeoutMs 必须是 ${MIN_LLM_TIMEOUT_MS}–${MAX_LLM_TIMEOUT_MS} 的整数（或 0 表示跟随默认）`,
    );
  }
  return value;
}

export function validatePromptText(
  field: "systemPrompt" | "userPrompt",
  value: unknown,
): string {
  if (typeof value !== "string") {
    throw new ValidationError(`${field} 必须是字符串`);
  }
  const trimmed = value.trim();
  const max =
    field === "systemPrompt" ? MAX_PROMPT_SYSTEM_CHARS : MAX_PROMPT_USER_CHARS;
  if (trimmed.length > max) {
    throw new ValidationError(`${field} 不能超过 ${max} 字符`);
  }
  if (trimmed.length === 0) {
    throw new ValidationError(`${field} 不能为空`);
  }
  return trimmed;
}

export function validateCampusPhase(value: unknown): string {
  if (typeof value !== "string") {
    throw new ValidationError("campusPhase 必须是字符串");
  }
  const trimmed = value.trim();
  if (trimmed.length > 120) {
    throw new ValidationError("campusPhase 不能超过 120 字符");
  }
  return trimmed;
}

export function validateProviderModel(value: unknown): string {
  if (typeof value !== "string") {
    throw new ValidationError("model 必须是字符串");
  }
  const trimmed = value.trim();
  if (trimmed.length > 120) {
    throw new ValidationError("model 不能超过 120 字符");
  }
  return trimmed;
}

export function validateProviderBaseUrl(value: unknown): string {
  if (typeof value !== "string") {
    throw new ValidationError("baseUrl 必须是字符串");
  }
  const trimmed = value.trim();
  if (trimmed.length === 0) return "";
  let url: URL;
  try {
    url = new URL(trimmed);
  } catch {
    throw new ValidationError("baseUrl 不是合法 URL");
  }
  if (url.protocol !== "https:") {
    throw new ValidationError("baseUrl 必须使用 https（避免 API Key 明文传输）");
  }
  return trimmed.replace(/\/+$/, "");
}

export function renderPromptTemplate(
  template: string,
  date: string,
  perBucket: number,
  context = "",
  corpus = "",
): string {
  return template
    .replaceAll("{{date}}", () => date)
    .replaceAll("{{perBucket}}", () => String(perBucket))
    .replaceAll("{{context}}", () => context)
    .replaceAll("{{corpus}}", () => corpus);
}

function outputShape(activeBuckets: readonly QuoteBucketName[]): string {
  const entries = activeBuckets
    .map((bucket) => `"${bucket}":["..."]`)
    .join(",");
  return `{"buckets":{${entries}}}`;
}

function contractBlock(
  activeBuckets: readonly QuoteBucketName[],
  perBucket: number,
): string {
  const bucketLines = activeBuckets.map(
    (bucket) => `- ${bucket}：${ALL_BUCKET_LABELS[bucket]}，目标 ${perBucket} 句`,
  );
  return [
    "本次输出硬约束：",
    `1. 只输出下面这些分桶，每个桶目标 ${perBucket} 句（校验底线至少 ${minQuotesPerBucket(perBucket)} 句），同一桶内不得重复：`,
    ...bucketLines,
    `2. JSON 必须严格使用这个结构（不要增加或删减分桶）：${outputShape(activeBuckets)}`,
    "3. 单句按实际显示长度（占位符按两位数字计）严格不超过 18 字；不要换行、不要引号包裹整句、不要序号。",
    "4. 占位符规则：URGENT_DDL 仅允许 {ddlCount}；FRIDAY_FINISHED、FINISHED_HEAVY_DAY、FINISHED_TODAY 仅允许 {count}；LIBRARY_CHECKIN 仅允许 {checkInAt}（表示 HH:mm 签到截止）；其余桶（含 IN_CLASS、UPCOMING_SOON、UPCOMING_LATER、LIBRARY_MORNING）禁止任何花括号。占位符必须原样保留，不要替换成具体数字。",
    "5. UPCOMING_SOON 仅用于距开课不超过 60 分钟的临近场景（准备出门、带齐东西、往教室走、别迟到）；UPCOMING_LATER 仅用于距开课超过 60 分钟的从容场景（今天稍后还有课、时间宽裕、先缓一缓或做点别的事），严禁出现「快出门」「马上上课」「要迟到了」「冲去教室」等催促词。",
    "6. 参考语料只能帮助把握意象和语气，不得编造不存在的原句，不得连续照抄；没有把握就只写自己的原创短句。",
    "7. 如提供天气参考，合适场景可自然点缀 1–2 句冷暖体感、温差变化、雨雪或预警关心；避免像天气预报那样生硬报数，也不要每句都强行提天气。",
    "8. 公开/共享词库不混入个人预约信息；LIBRARY_MORNING / LIBRARY_CHECKIN 只在提供本地或受鉴权“图书馆座位预约语境”且明确列入本次输出分桶时生成，并严格遵守 18 字显示上限与 40 字原始上限。",
  ].join("\n");
}

export interface PromptContextOptions {
  context?: string;
  corpus?: string;
  activeBuckets?: readonly QuoteBucketName[];
  corpusUsed?: readonly string[];
}

export function buildPromptMessages(
  config: PromptConfig,
  date: string,
  perBucket: number,
  options: PromptContextOptions = {},
): ChatMessage[] {
  const context = options.context ?? "";
  const corpus = options.corpus ?? "";
  const activeBuckets = options.activeBuckets ?? BUCKET_NAMES;

  const systemBase = renderPromptTemplate(
    config.systemPrompt,
    date,
    perBucket,
    context,
    corpus,
  );
  const systemPrompt = `${systemBase}\n\n${contractBlock(activeBuckets, perBucket)}`;

  let userPrompt = renderPromptTemplate(
    config.userPrompt,
    date,
    perBucket,
    context,
    corpus,
  );
  if (context && !config.userPrompt.includes("{{context}}")) {
    userPrompt += `\n\n本次日期与校园上下文：\n${context}`;
  }
  if (corpus && !config.userPrompt.includes("{{corpus}}")) {
    userPrompt += `\n\n参考语料（只借鉴意象与气质，不照抄）：\n${corpus}`;
  }
  if (options.corpusUsed && options.corpusUsed.length > 0) {
    userPrompt += `\n\n本次参考了：${options.corpusUsed.join("、")}。`;
  }

  return [
    { role: "system", content: systemPrompt },
    { role: "user", content: userPrompt },
  ];
}

export function formatValidationIssues(issues: ValidationIssue[]): string {
  return issues
    .slice(0, 30)
    .map((issue) => `${issue.path}: ${issue.message}`)
    .join("\n");
}

export interface RepairAssistantMetadata {
  reasoningContent?: string;
  extraContent?: Record<string, unknown>;
}

export function buildRepairMessages(
  original: ChatMessage[],
  rawOutput: string,
  issues: ValidationIssue[],
  perBucket: number,
  assistantMeta: RepairAssistantMetadata = {},
): ChatMessage[] {
  const assistantMessage: ChatMessage = {
    role: "assistant",
    content: rawOutput.slice(0, 20_000),
    ...(assistantMeta.reasoningContent
      ? { reasoning_content: assistantMeta.reasoningContent.slice(0, 30_000) }
      : {}),
    ...(assistantMeta.extraContent
      ? { extra_content: assistantMeta.extraContent }
      : {}),
  };
  return [
    ...original,
    assistantMessage,
    {
      role: "user",
      content: [
        "上面的输出没有通过校验：",
        formatValidationIssues(issues),
        `请只修复这些问题，保持原有场景与风格，每个桶恰好 ${perBucket} 句，单句不超过 18 个汉字。只输出修正后的 JSON。`,
      ].join("\n"),
    },
  ];
}
