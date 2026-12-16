import test from "node:test";
import assert from "node:assert/strict";

import { cleanCorpusText, DEFAULT_CORPUS, sampleCorpus } from "../src/corpus.ts";
import { renderPromptTemplate } from "../src/prompt.ts";
import type { CorpusEntry } from "../src/types.ts";

function entry(overrides: Partial<CorpusEntry>): CorpusEntry {
  return {
    id: "sample",
    name: "示例",
    enabled: true,
    pinned: false,
    note: "",
    content: "",
    ...overrides,
  };
}

test("LRC timestamps, metadata tags and blank noise are removed", () => {
  const raw = [
    "[ti:朋友的酒]",
    "[ar:示例]",
    "[00:12.34]朋友的酒，越喝越有",
    "[00:18.00][00:20.00]下课以后去食堂",
    "",
    "   ",
    "---",
    "把今天的疲惫放下。",
  ].join("\n");
  const cleaned = cleanCorpusText(raw);
  assert.equal(cleaned.includes("[00:"), false);
  assert.equal(cleaned.includes("[ti:"), false);
  assert.equal(cleaned.includes("---"), false);
  assert.match(cleaned, /^朋友的酒，越喝越有/m);
  assert.match(cleaned, /下课以后去食堂/);
  assert.match(cleaned, /把今天的疲惫放下/);
});

test("sampling includes every pinned entry plus two or three optional ones", () => {
  const entries = [
    entry({ id: "pinned", name: "常驻", pinned: true, content: "常驻语料，第一句。\n常驻语料，第二句。" }),
    entry({ id: "a", name: "甲", content: "甲语料的第一段。\n甲语料的第二段。" }),
    entry({ id: "b", name: "乙", content: "乙语料的第一段。\n乙语料的第二段。" }),
    entry({ id: "c", name: "丙", content: "丙语料的第一段。\n丙语料的第二段。" }),
    entry({ id: "off", name: "停用", enabled: false, content: "不应该出现" }),
  ];
  for (let seed = 0; seed < 20; seed += 1) {
    const sample = sampleCorpus(entries, () => (seed % 10) / 10);
    assert.equal(sample.usedNames.includes("常驻"), true);
    assert.equal(sample.usedNames.includes("停用"), false);
    assert.ok(sample.usedNames.length >= 3);
    assert.ok(sample.usedNames.length <= 4);
    assert.equal(sample.text.includes("不应该出现"), false);
  }
});

test("sampling respects the character budget and truncates long documents", () => {
  const long = "长".repeat(5_000);
  const entries = [
    entry({ id: "long", name: "超长", pinned: true, content: long }),
    entry({ id: "b", name: "乙", content: "乙".repeat(2_000) }),
    entry({ id: "c", name: "丙", content: "丙".repeat(2_000) }),
    entry({ id: "d", name: "丁", content: "丁".repeat(2_000) }),
  ];
  const sample = sampleCorpus(entries, () => 0, 3_200);
  assert.ok(sample.text.length <= 3_200);
  assert.deepEqual(sample.usedNames.slice(0, 1), ["超长"]);
  assert.ok(sample.usedNames.length >= 2);
});

test("default corpus is usable out of the box", () => {
  assert.ok(DEFAULT_CORPUS.length >= 4);
  assert.ok(DEFAULT_CORPUS.some((item) => item.name === "朋友的酒" && item.pinned));
  for (const item of DEFAULT_CORPUS) {
    assert.ok(item.content.length > 0);
    assert.ok(item.id.length > 0);
  }
});

test("enhanced LRC cleaning removes same-line multi-tags and word-by-word timestamps", () => {
  const raw = [
    "[ar:甲][ti:乙]",
    "[00:12.34]朋<00:12.50>友<00:12.80>的酒",
    "[by:作者]普通一句歌词",
  ].join("\n");
  const cleaned = cleanCorpusText(raw);
  assert.equal(cleaned.includes("[ar:"), false);
  assert.equal(cleaned.includes("[ti:"), false);
  assert.equal(cleaned.includes("<00:"), false);
  assert.match(cleaned, /朋友的酒/);
  assert.match(cleaned, /普通一句歌词/);
});

test("40 long pinned entries stay within 3200 budget and corpusUsed matches text exactly", () => {
  const entries = Array.from({ length: 40 }, (_, i) =>
    entry({
      id: `p_${i}`,
      name: `常驻${i + 1}`,
      pinned: true,
      content: `第${i + 1}篇语料正文内容。`.repeat(100),
    }),
  );
  const sample = sampleCorpus(entries, () => 0, 3_200);
  assert.ok(sample.text.length <= 3_200);
  assert.ok(sample.usedNames.length >= 20);
  for (const name of sample.usedNames) {
    assert.ok(sample.text.includes(`【${name}】`), `missing header for ${name}`);
  }
});

test("40 long pinned entries with 80-char titles and 4000-char bodies all fit within 3200 budget", () => {
  const entries = Array.from({ length: 40 }, (_, i) => {
    const prefix = `常驻${String(i + 1).padStart(2, "0")}`;
    const longTitle = `${prefix}${"标".repeat(80 - prefix.length)}`;
    return entry({
      id: `p_long_${i}`,
      name: longTitle,
      pinned: true,
      content: `第${i + 1}篇语料正文内容。`.repeat(400).slice(0, 4_000),
    });
  });
  const sample = sampleCorpus(entries, () => 0, 3_200);
  assert.ok(sample.text.length <= 3_200, `text length ${sample.text.length} exceeded 3200`);
  assert.equal(sample.usedNames.length, 40);
  for (let i = 0; i < 40; i += 1) {
    assert.ok(
      sample.text.includes(`第${i + 1}篇语料正文内容`),
      `missing body for doc ${i + 1}`,
    );
  }
});

test("renderPromptTemplate preserves $& and $' literally in corpus", () => {
  const rendered = renderPromptTemplate(
    "语料：{{corpus}}",
    "2026-12-12",
    8,
    "",
    "保留 $& 和 $' 原样",
  );
  assert.equal(rendered, "语料：保留 $& 和 $' 原样");
});
