import {
  MAX_PROMPT_SYSTEM_CHARS,
  MAX_PROMPT_USER_CHARS,
} from "./config.ts";
import { ValidationError } from "./errors.ts";
import type { ChatMessage, PromptConfig } from "./types.ts";
import type { ValidationIssue } from "./quotes.ts";

export const PROMPT_PLACEHOLDERS = ["{{date}}", "{{perBucket}}"] as const;

const DEFAULT_SYSTEM_PROMPT = `你是北京交通大学校园应用「交大自由行」的文案编辑。你为一朵会变形的小花写首页空闲状态台词。

写作要求：
1. 每句是单行中文短句，建议 8–20 个汉字（含标点），口语化、轻快，可以有一点诗意或幽默。可以化用校园生活、天气、夜晚、周末的意象，但必须是原创，不整句照搬歌词、诗句、网络段子或广告语。
2. 不使用 emoji、颜文字、话题标签、Markdown、书名号、引号或换行；不要写真实姓名、学号、手机号、邮箱、网址。
3. 内容安全：不涉及政治、宗教、民族、地域、性别、专业歧视，不写医疗承诺、赌博、烟酒、借贷、恋爱暗示或任何令人不适的内容。
4. 只输出一个 JSON 对象，不要解释，不要代码块。JSON 必须严格使用下面的结构：
{"buckets":{"URGENT_DDL":["..."],"LATE_NIGHT":["..."],"FRIDAY_FINISHED":["..."],"FINISHED_HEAVY_DAY":["..."],"FINISHED_TODAY":["..."],"FREE_WEEKDAY":["..."],"FREE_WEEKEND":["..."]}}
5. 七个桶必须全部出现，每个桶恰好 {{perBucket}} 句，同一桶内不得重复。每句含标点和占位符最多 24 个字符。
6. 占位符规则：URGENT_DDL 可以用 {ddlCount} 表示 48 小时内截止的作业数；FINISHED_HEAVY_DAY 可以用 {count} 表示当天课程节数；其他桶禁止使用花括号。占位符必须原样保留，不要替换成具体数字。`;

const DEFAULT_USER_PROMPT = `今天是 {{date}}。请为北京交通大学学生的首页空闲状态写一组小花台词，每个场景 {{perBucket}} 句。

场景说明：
- URGENT_DDL：首页「48 小时内截止」作业卡。提醒交作业，语气是并肩提醒，不指责；至少一半句子包含 {ddlCount}。
- LATE_NIGHT：23:00–05:00，课程已结束或当天没课。劝人早点休息，温柔、克制，不煽情。
- FRIDAY_FINISHED：周五当天有课且已全部结束。庆祝周末，可以热闹一点。
- FINISHED_HEAVY_DAY：非周五，当天上了 4 节及以上且已全部结束。肯定辛苦，带一点夸张的佩服；建议包含 {count}。
- FINISHED_TODAY：非周五，当天上了 1–3 节且已全部结束。轻松收尾，不要写成满课。
- FREE_WEEKDAY：周一至周五全天无课。替用户开心，注意不要写成周末。
- FREE_WEEKEND：周六或周日全天无课。周末的松弛感。

风格参考（只参考语感，不要照抄）：
URGENT_DDL：先把这 3 项清掉，好风就会来
LATE_NIGHT：当披上月光，走夜晚
FRIDAY_FINISHED：周五收工，今宵多欢畅
FINISHED_HEAVY_DAY：连上 5 节居然活下来了
FINISHED_TODAY：今天课上完了，去见月亮
FREE_WEEKDAY：全天无课，去泥潭捞月光
FREE_WEEKEND：周末好风来，翻过山去看海

只输出 JSON，不要输出任何解释。`;

export function getDefaultPromptConfig(): PromptConfig {
  return {
    systemPrompt: DEFAULT_SYSTEM_PROMPT,
    userPrompt: DEFAULT_USER_PROMPT,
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
  const normalized = value.replace(/\r\n?/g, "\n").trim();
  const max =
    field === "systemPrompt" ? MAX_PROMPT_SYSTEM_CHARS : MAX_PROMPT_USER_CHARS;
  if (normalized.length === 0) {
    throw new ValidationError(`${field} 不能为空`);
  }
  if (normalized.length > max) {
    throw new ValidationError(`${field} 不能超过 ${max} 个字符`);
  }
  if (/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/.test(normalized)) {
    throw new ValidationError(`${field} 包含不允许的控制字符`);
  }
  if (/[\u200B-\u200D\uFEFF]/.test(normalized)) {
    throw new ValidationError(`${field} 不能包含零宽字符`);
  }
  return normalized;
}

export function renderPromptTemplate(
  template: string,
  date: string,
  perBucket: number,
): string {
  return template
    .split("{{date}}")
    .join(date)
    .split("{{perBucket}}")
    .join(String(perBucket));
}

export function buildPromptMessages(
  config: PromptConfig,
  date: string,
  perBucket: number,
): ChatMessage[] {
  return [
    {
      role: "system",
      content: renderPromptTemplate(config.systemPrompt, date, perBucket),
    },
    {
      role: "user",
      content: renderPromptTemplate(config.userPrompt, date, perBucket),
    },
  ];
}

export function formatValidationIssues(issues: ValidationIssue[]): string {
  return issues
    .slice(0, 20)
    .map((issue) => `- ${issue.path}: ${issue.message}`)
    .join("\n");
}

export function buildRepairMessages(
  original: ChatMessage[],
  rawOutput: string,
  issues: ValidationIssue[],
  perBucket: number,
): ChatMessage[] {
  const clipped =
    rawOutput.length > 6000
      ? `${rawOutput.slice(0, 6000)}\n…（输出过长已截断）`
      : rawOutput;
  const repair = `上一次输出没有通过校验：
${formatValidationIssues(issues)}

请重新输出完整 JSON：必须包含七个桶，每个桶恰好 ${perBucket} 句，同一桶内不得重复；只输出 JSON，不要 Markdown 代码块或解释。注意占位符：URGENT_DDL 可用 {ddlCount}，FINISHED_HEAVY_DAY 可用 {count}，其他桶不要使用花括号。`;
  return [
    ...original,
    { role: "assistant", content: clipped },
    { role: "user", content: repair },
  ];
}
