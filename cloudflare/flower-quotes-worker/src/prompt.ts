import {
  MAX_PROMPT_SYSTEM_CHARS,
  MAX_PROMPT_USER_CHARS,
} from "./config.ts";
import { ValidationError } from "./errors.ts";
import type {
  BucketName,
  ChatMessage,
  PromptConfig,
} from "./types.ts";
import { BUCKET_NAMES } from "./types.ts";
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
};

const DEFAULT_SYSTEM_PROMPT = `你是北京交通大学校园应用「交大自由行」的文案编辑。你为一朵会变形的小花写首页空闲状态台词。

写作要求：
1. 每句是单行中文短句，建议 8–18 个汉字（含标点），口语化、轻快，可以有一点诗意或幽默。可以化用校园生活、天气、夜晚、周末的意象，但必须是原创表达。
2. 不使用 emoji、颜文字、话题标签、Markdown、书名号、引号或换行；不要写真实姓名、学号、手机号、邮箱、网址。
3. 内容安全：不涉及政治、宗教、民族、地域、性别、专业歧视，不写医疗承诺、赌博、烟酒、借贷、恋爱暗示或任何令人不适的内容。
4. 参考语料只用于理解意象、气质和节奏：自然化用、改编或致敬即可。严禁捏造语料里不存在的“原句”，严禁连续大段照抄歌词或文案；任意一句与参考文本的连续重合不得超过 6 个汉字。
5. 单句严格不超过 18 个汉字（含标点），宁短勿长。
6. 按本次指定的分桶输出，只输出一个 JSON 对象，不要解释，不要代码块。`;

const DEFAULT_USER_PROMPT = `今天是 {{date}}。请为北京交通大学学生的首页空闲状态写一组小花台词，每个场景 {{perBucket}} 句。

本次日期与校园上下文：
{{context}}

参考语料（只借鉴意象与气质，不照抄）：
{{corpus}}

只输出 JSON，不要输出任何解释。`;

export function getDefaultPromptConfig(
  defaults: { baseUrl?: string; model?: string } = {},
): PromptConfig {
  return {
    systemPrompt: DEFAULT_SYSTEM_PROMPT,
    userPrompt: DEFAULT_USER_PROMPT,
    baseUrl: defaults.baseUrl ?? "",
    model: defaults.model ?? "",
    campusPhase: "",
    updatedAt: 0,
  };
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

function outputShape(activeBuckets: readonly BucketName[]): string {
  const entries = activeBuckets
    .map((bucket) => `"${bucket}":["..."]`)
    .join(",");
  return `{"buckets":{${entries}}}`;
}

function contractBlock(
  activeBuckets: readonly BucketName[],
  perBucket: number,
): string {
  const bucketLines = activeBuckets.map(
    (bucket) => `- ${bucket}：${BUCKET_LABELS[bucket]}，目标 ${perBucket} 句`,
  );
  return [
    "本次输出硬约束：",
    `1. 只输出下面这些分桶，每个桶目标 ${perBucket} 句（校验底线至少 ${Math.min(perBucket, 5)} 句），同一桶内不得重复：`,
    ...bucketLines,
    `2. JSON 必须严格使用这个结构（不要增加或删减分桶）：${outputShape(activeBuckets)}`,
    "3. 单句按实际显示长度（占位符按两位数字计）严格不超过 18 字；不要换行、不要引号包裹整句、不要序号。",
    "4. 占位符规则：URGENT_DDL 仅允许 {ddlCount}；FRIDAY_FINISHED、FINISHED_HEAVY_DAY、FINISHED_TODAY 仅允许 {count}；其余桶禁止任何花括号。占位符必须原样保留，不要替换成具体数字。",
    "5. 参考语料只能帮助把握意象和语气，不得编造不存在的原句，不得连续照抄；没有把握就只写自己的原创短句。",
  ].join("\n");
}

export interface PromptContextOptions {
  context?: string;
  corpus?: string;
  activeBuckets?: readonly BucketName[];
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

export function buildRepairMessages(
  original: ChatMessage[],
  rawOutput: string,
  issues: ValidationIssue[],
  perBucket: number,
): ChatMessage[] {
  return [
    ...original,
    { role: "assistant", content: rawOutput.slice(0, 20_000) },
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
