import { ValidationError } from "./errors.ts";
import type { CorpusEntry, CorpusReadResult, CorpusSample } from "./types.ts";

export const MAX_CORPUS_ENTRIES = 40;
export const MAX_CORPUS_CONTENT_CHARS = 40_000;
export const CORPUS_SAMPLE_BUDGET_CHARS = 3_200;
export const MAX_PROMPT_TITLE_CHARS = 24;
const MIN_SAMPLE_BUDGET_CHARS = 300;
const MAX_SAMPLED_DOCUMENTS = 3;
const MIN_SAMPLED_DOCUMENTS = 2;

function truncateTitleForPrompt(name: string): string {
  const trimmed = name.trim();
  const chars = Array.from(trimmed);
  if (chars.length <= MAX_PROMPT_TITLE_CHARS) return trimmed;
  return `${chars.slice(0, MAX_PROMPT_TITLE_CHARS - 1).join("")}…`;
}

/**
 * Out-of-the-box references. Replace or extend them in the admin console.
 * Contents are intentionally short, rights-safe descriptions and original
 * lines so a first deployment works without shipping copyrighted lyrics.
 */
export const DEFAULT_CORPUS: CorpusEntry[] = [
  {
    id: "friends_wine",
    name: "朋友的酒",
    enabled: true,
    pinned: true,
    note: "豪迈放松、干杯庆祝感",
    content:
      "朋友的酒，越喝越有。\n老朋友围坐一桌，话不用多，杯子碰在一起就是热闹。\n下课以后去食堂加个鸡腿，也算给自己干一杯。\n把今天的疲惫放下，明天再继续赶路。",
  },
  {
    id: "zhou_shen",
    name: "周深精选",
    enabled: true,
    pinned: false,
    note: "空灵、温柔、夜色与远方",
    content:
      "声音像从很远的地方飘来，轻轻落在夜里。\n风穿过走廊，灯还亮着，人慢慢安静下来。\n愿你走过长路，仍记得抬头看星星。\n把心事交给晚风，明天会有新的答案。",
  },
  {
    id: "campus_seasons",
    name: "校园四季",
    enabled: true,
    pinned: false,
    note: "校园、季节、树影与教室",
    content:
      "春天看玉兰，夏天听蝉，秋天踩落叶，冬天等第一场雪。\n教室的窗开着，风把书页翻到下一行。\n操场边的树影一寸寸挪动，下午的课也快结束了。\n校园很大，慢慢走，总能遇见一点好天气。",
  },
  {
    id: "late_night_radio",
    name: "深夜电台",
    enabled: true,
    pinned: false,
    note: "深夜、耳机、独处与自我和解",
    content:
      "耳机里放到下一首，窗外只剩零星几盏灯。\n今天的任务先写到这里，剩下的交给明天。\n熬夜不是勋章，困了就睡，醒来再战。\n夜深了，世界很安静，你也可以慢一点。",
  },
  {
    id: "weekend_breeze",
    name: "周末的风",
    enabled: true,
    pinned: false,
    note: "周末、闲逛、松弛感",
    content:
      "周末不用赶路，沿着校园随便走走。\n去便利店买一瓶汽水，坐在台阶上看云。\n把闹钟关掉，把时间还给自己。\n风很轻，日子也可以很轻。",
  },
];

/** Removes LRC timestamps (including enhanced word tags), metadata tags, blank runs and noise. */
export function cleanCorpusText(raw: string): string {
  const lines = raw
    .replace(/\r\n?/g, "\n")
    .replace(/\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\]/g, "")
    .replace(/<\d{1,3}:\d{2}(?:[.:]\d{1,3})?>/g, "")
    .replace(/\[(?:ti|ar|al|by|offset|re|ve|length|kana|language):[^\]]*\]/gi, "")
    .split("\n")
    .map((line) =>
      line
        .replace(/[ \t\u00a0]+/g, " ")
        .replace(/^[\s\-–—•·]+/, "")
        .trim(),
    )
    .filter((line) => line.length > 0 && /[\p{L}\p{N}]/u.test(line));

  const joined: string[] = [];
  for (const line of lines) {
    if (joined.length > 0 && joined[joined.length - 1] === line) continue;
    joined.push(line);
  }
  return joined.join("\n").slice(0, MAX_CORPUS_CONTENT_CHARS);
}

function truncateAtBoundary(text: string, maxChars: number): string {
  if (maxChars <= 0) return "";
  if (text.length <= maxChars) return text;
  const slice = text.slice(0, maxChars);
  const newline = slice.lastIndexOf("\n");
  const punctuation = Math.max(
    slice.lastIndexOf("。"),
    slice.lastIndexOf("！"),
    slice.lastIndexOf("？"),
  );
  const cut = Math.max(newline, punctuation);
  return (cut > maxChars * 0.5 ? slice.slice(0, cut) : slice).trimEnd();
}

const MIN_BODY_PER_INCLUDED_DOC = 20;

/**
 * Selects all enabled pinned entries plus 2–3 random optional entries, then
 * allocates the total character budget fairly (including header & separator
 * overhead) so no single long document starves the rest and `usedNames`
 * strictly matches the documents present in `text`.
 */
export function sampleCorpus(
  entries: CorpusEntry[],
  random: () => number = Math.random,
  budget = CORPUS_SAMPLE_BUDGET_CHARS,
): CorpusSample {
  const cleaned = entries
    .filter((entry) => entry.enabled)
    .map((entry) => ({ entry, text: cleanCorpusText(entry.content) }))
    .filter((item) => item.text.length > 0);

  const pinned = cleaned.filter((item) => item.entry.pinned);
  const optional = cleaned.filter((item) => !item.entry.pinned);
  if (pinned.length === 0 && optional.length === 0) {
    return { text: "", usedNames: [] };
  }

  for (let index = optional.length - 1; index > 0; index -= 1) {
    const swap = Math.floor(random() * (index + 1));
    [optional[index], optional[swap]] = [optional[swap], optional[index]];
  }

  const optionalTarget = Math.min(
    optional.length,
    Math.min(
      MAX_SAMPLED_DOCUMENTS,
      MIN_SAMPLED_DOCUMENTS + (random() < 0.5 ? 0 : 1),
    ),
  );
  const selected = [...pinned, ...optional.slice(0, optionalTarget)];
  const totalBudget = Math.max(MIN_SAMPLE_BUDGET_CHARS, budget);

  // Determine how many selected docs can actually fit with truncated header + minimum body.
  const fitting: Array<{ name: string; header: string; text: string }> = [];
  let fixedOverhead = 0;
  let reservedMinBody = 0;
  for (const item of selected) {
    const promptTitle = truncateTitleForPrompt(item.entry.name);
    const header = `【${promptTitle}】\n`;
    const sep = fitting.length > 0 ? 2 : 0;
    const minBody = Math.min(item.text.length, MIN_BODY_PER_INCLUDED_DOC);
    const needed = fixedOverhead + reservedMinBody + sep + header.length + minBody;
    if (needed > totalBudget) break;
    fitting.push({ name: item.entry.name, header, text: item.text });
    fixedOverhead += sep + header.length;
    reservedMinBody += minBody;
  }

  if (fitting.length === 0) return { text: "", usedNames: [] };

  // Water-filling allocation of the remaining body budget across fitting docs.
  const bodyBudget = Math.max(0, totalBudget - fixedOverhead);
  const allocations = new Array<number>(fitting.length).fill(0);
  let remainingBudget = bodyBudget;
  let undecided = fitting.map((_, i) => i);

  while (undecided.length > 0 && remainingBudget > 0) {
    const share = Math.floor(remainingBudget / undecided.length);
    if (share <= 0) {
      for (const idx of undecided) {
        if (remainingBudget <= 0) break;
        if (allocations[idx] < fitting[idx].text.length) {
          allocations[idx] += 1;
          remainingBudget -= 1;
        }
      }
      break;
    }
    const nextUndecided: number[] = [];
    let progressed = false;
    for (const idx of undecided) {
      const cap = fitting[idx].text.length - allocations[idx];
      if (cap <= share) {
        allocations[idx] += cap;
        remainingBudget -= cap;
        progressed = true;
      } else {
        allocations[idx] += share;
        remainingBudget -= share;
        nextUndecided.push(idx);
      }
    }
    if (!progressed) {
      // Distribute any remainder (< undecided.length) 1 char each.
      for (const idx of nextUndecided) {
        if (remainingBudget <= 0) break;
        if (allocations[idx] < fitting[idx].text.length) {
          allocations[idx] += 1;
          remainingBudget -= 1;
        }
      }
      break;
    }
    undecided = nextUndecided;
  }

  const used: Array<{ name: string; block: string }> = [];
  for (let i = 0; i < fitting.length; i += 1) {
    const body = truncateAtBoundary(fitting[i].text, allocations[i]);
    if (body.length === 0) continue;
    used.push({
      name: fitting[i].name,
      block: `${fitting[i].header}${body}`,
    });
  }

  if (used.length === 0) return { text: "", usedNames: [] };
  return {
    text: used.map((item) => item.block).join("\n\n"),
    usedNames: used.map((item) => item.name),
  };
}

function asRecord(value: unknown): Record<string, unknown> | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return null;
  }
  return value as Record<string, unknown>;
}

export function validateCorpusEntries(value: unknown): CorpusEntry[] {
  if (!Array.isArray(value)) {
    throw new ValidationError("语料库必须是 JSON 数组");
  }
  if (value.length > MAX_CORPUS_ENTRIES) {
    throw new ValidationError(`语料库最多 ${MAX_CORPUS_ENTRIES} 条`);
  }
  const ids = new Set<string>();
  const entries: CorpusEntry[] = [];
  value.forEach((item, index) => {
    const record = asRecord(item);
    if (!record) {
      throw new ValidationError(`语料库第 ${index + 1} 条必须是对象`);
    }
    const id = typeof record.id === "string" ? record.id.trim() : "";
    const name = typeof record.name === "string" ? record.name.trim() : "";
    const content = typeof record.content === "string" ? record.content : "";
    if (!/^[a-zA-Z0-9_-]{1,64}$/.test(id)) {
      throw new ValidationError(`第 ${index + 1} 条 id 只能包含字母、数字、_ 或 -，且不超过 64 字符`);
    }
    if (ids.has(id)) {
      throw new ValidationError(`语料库 id 重复：${id}`);
    }
    ids.add(id);
    if (name.length === 0 || name.length > 80) {
      throw new ValidationError(`第 ${index + 1} 条名称不能为空且不超过 80 字符`);
    }
    if (content.length > MAX_CORPUS_CONTENT_CHARS) {
      throw new ValidationError(
        `语料「${name}」超过 ${MAX_CORPUS_CONTENT_CHARS} 字符上限`,
      );
    }
    const note = typeof record.note === "string" ? record.note.trim().slice(0, 200) : "";
    if (typeof record.enabled !== "boolean" || typeof record.pinned !== "boolean") {
      throw new ValidationError(`语料「${name}」的 enabled / pinned 必须是布尔值`);
    }
    entries.push({
      id,
      name,
      enabled: record.enabled,
      pinned: record.pinned,
      note,
      content,
    });
  });
  return entries;
}

export function defaultCorpusReadResult(warning?: string): CorpusReadResult {
  return {
    entries: DEFAULT_CORPUS.map((entry) => ({ ...entry })),
    isDefault: true,
    ...(warning ? { warning } : {}),
  };
}
