import test from "node:test";
import assert from "node:assert/strict";

import {
  activeBucketsForDate,
  beijingDate,
  buildFlowerQuotes,
  countsFor,
  inheritedBucketsForDate,
  isValidDateString,
  totalQuotes,
  validateFlowerQuotes,
  validatePartialQuoteBuckets,
  validateQuoteBuckets,
} from "../src/quotes.ts";
import { buildCalendarContext, solarToLunar } from "../src/context.ts";
import { ValidationError } from "../src/errors.ts";
import { makeBuckets } from "./helpers.ts";

function expectValidation(fn: () => unknown, pattern: RegExp): void {
  assert.throws(fn, (error: unknown) => {
    assert.ok(error instanceof ValidationError);
    const text = JSON.stringify(error.details ?? error.message);
    assert.match(text, pattern);
    return true;
  });
}

test("beijingDate switches at 16:00 UTC", () => {
  assert.equal(beijingDate(Date.UTC(2026, 11, 11, 15, 59)), "2026-12-11");
  assert.equal(beijingDate(Date.UTC(2026, 11, 11, 16, 0)), "2026-12-12");
});

test("isValidDateString rejects impossible dates", () => {
  assert.equal(isValidDateString("2026-12-11"), true);
  assert.equal(isValidDateString("2024-02-29"), true);
  assert.equal(isValidDateString("2026-02-29"), false);
  assert.equal(isValidDateString("2026-13-01"), false);
  assert.equal(isValidDateString("2026-1-1"), false);
});

test("validateQuoteBuckets accepts a minimal complete payload", () => {
  const buckets = validateQuoteBuckets(makeBuckets(1));
  assert.deepEqual(Object.keys(buckets), [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FRIDAY_FINISHED",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "FREE_WEEKEND",
    "IN_CLASS",
    "UPCOMING_SOON",
    "UPCOMING_LATER",
  ]);
  assert.equal(totalQuotes(buckets), 10);
  assert.equal(countsFor(buckets).URGENT_DDL, 1);
});

test("validateQuoteBuckets rejects a missing bucket", () => {
  const broken: Record<string, unknown> = { ...makeBuckets(1) };
  delete broken.LATE_NIGHT;
  expectValidation(() => validateQuoteBuckets(broken), /LATE_NIGHT/);
});

test("placeholder rules are bucket-specific", () => {
  const wrong = makeBuckets(1);
  wrong.FREE_WEEKDAY = ["今天 {count} 节没课"];
  expectValidation(() => validateQuoteBuckets(wrong), /不允许占位符/);

  const wrongDdl = makeBuckets(1);
  wrongDdl.FINISHED_TODAY = ["还有 {ddlCount} 项"];
  expectValidation(() => validateQuoteBuckets(wrongDdl), /不允许占位符/);

  const unknown = makeBuckets(1);
  unknown.URGENT_DDL = ["还有 {foo} 项作业"];
  expectValidation(() => validateQuoteBuckets(unknown), /不允许占位符/);

  const fine = makeBuckets(1);
  fine.URGENT_DDL = ["还有 {ddlCount} 项作业"];
  fine.FRIDAY_FINISHED = ["周五 {count} 节课全收工"];
  fine.FINISHED_HEAVY_DAY = ["连上 {count} 节居然活下来了"];
  fine.FINISHED_TODAY = ["今天 {count} 节课圆满结束"];
  const validated = validateQuoteBuckets(fine);
  assert.deepEqual(validated.URGENT_DDL, ["还有 {ddlCount} 项作业"]);
  assert.deepEqual(validated.FRIDAY_FINISHED, ["周五 {count} 节课全收工"]);
  assert.deepEqual(validated.FINISHED_TODAY, ["今天 {count} 节课圆满结束"]);
});

test("quotes strip outer quotes and reject newlines, U+2028/U+2029, duplicates, URLs and empty content", () => {
  const quoted = makeBuckets(1);
  quoted.FREE_WEEKEND = ["「周末微风刚刚好」", "“晒会儿太阳吧”"];
  const cleaned = validateQuoteBuckets(quoted);
  assert.deepEqual(cleaned.FREE_WEEKEND, ["周末微风刚刚好", "晒会儿太阳吧"]);

  const newline = makeBuckets(1);
  newline.LATE_NIGHT = ["夜深了\n早点休息"];
  expectValidation(() => validateQuoteBuckets(newline), /控制字符|行分隔符/);

  const lineSep = makeBuckets(1);
  lineSep.LATE_NIGHT = ["夜深了\u2028早点休息"];
  expectValidation(() => validateQuoteBuckets(lineSep), /控制字符|行分隔符/);

  const paraSep = makeBuckets(1);
  paraSep.LATE_NIGHT = ["夜深了\u2029早点休息"];
  expectValidation(() => validateQuoteBuckets(paraSep), /控制字符|行分隔符/);

  const duplicate = makeBuckets(2);
  duplicate.FREE_WEEKEND = ["周末好风来", "周末好风来"];
  expectValidation(() => validateQuoteBuckets(duplicate), /不能重复/);

  const url = makeBuckets(1);
  url.FINISHED_TODAY = ["去 https://example.com 看看"];
  expectValidation(() => validateQuoteBuckets(url), /网址/);

  const blank = makeBuckets(1);
  blank.FRIDAY_FINISHED = ["   "];
  expectValidation(() => validateQuoteBuckets(blank), /不能为空/);
});

test("quotes require Han characters and enforce 18-char display length with placeholders", () => {
  const english = makeBuckets(1);
  english.FREE_WEEKDAY = ["no class today"];
  expectValidation(() => validateQuoteBuckets(english), /汉字/);

  const okExact18 = makeBuckets(1);
  okExact18.FREE_WEEKEND = ["周".repeat(18)];
  validateQuoteBuckets(okExact18);

  // {ddlCount} counts as 2 display chars ("99"), so 16 Han + {ddlCount} = 18 display chars (raw 26 chars).
  const okWithPlaceholder = makeBuckets(1);
  okWithPlaceholder.URGENT_DDL = ["还有{ddlCount}项重要作业要尽快交上去呀"];
  assert.equal(validateQuoteBuckets(okWithPlaceholder).URGENT_DDL.length, 1);

  const tooLong = makeBuckets(1);
  tooLong.FREE_WEEKEND = ["周".repeat(19)];
  expectValidation(() => validateQuoteBuckets(tooLong), /不能超过 18/);

  const tooLongWithPlaceholder = makeBuckets(1);
  tooLongWithPlaceholder.URGENT_DDL = ["还有{ddlCount}项超级紧急的期末大作业要今晚交上去呀"];
  expectValidation(() => validateQuoteBuckets(tooLongWithPlaceholder), /不能超过 18/);
});

test("validateFlowerQuotes emits v3 and upgrades legacy v1/v2 payloads", () => {
  const payload = buildFlowerQuotes(makeBuckets(1), "2026-12-11", 1_766_000_000_000, {
    source: "manual_override",
    contextLabel: "农历冬月初三 · 周六",
    activeBuckets: ["URGENT_DDL"],
    corpusUsed: ["朋友的酒"],
  });
  assert.equal(payload.version, 3);
  assert.equal(payload.revision, "2026-12-11-1766000000000");
  assert.deepEqual(validateFlowerQuotes(payload), payload);

  const legacy = {
    version: 1,
    date: "2026-12-11",
    updatedAt: 1_766_000_000_000,
    buckets: makeBuckets(1),
  };
  const upgraded = validateFlowerQuotes(legacy);
  assert.equal(upgraded.version, 3);
  assert.equal(upgraded.source, "worker_fallback");
  assert.equal(upgraded.revision, "2026-12-11-1766000000000");
  assert.equal(upgraded.activeBuckets.length, 10);

  expectValidation(
    () => validateFlowerQuotes({ ...payload, version: 4 }),
    /version/,
  );
  expectValidation(
    () => validateFlowerQuotes({ ...payload, date: "2026-02-30" }),
    /date/,
  );
  expectValidation(
    () => validateFlowerQuotes({ ...payload, source: "unknown" }),
    /source/,
  );
});

test("weekday rules choose weekday buckets and inherit the rest", () => {
  assert.deepEqual(activeBucketsForDate("2026-12-14"), [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "IN_CLASS",
    "UPCOMING_SOON",
    "UPCOMING_LATER",
  ]);
  assert.deepEqual(activeBucketsForDate("2026-12-18"), [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FREE_WEEKDAY",
    "FRIDAY_FINISHED",
    "FREE_WEEKEND",
    "IN_CLASS",
    "UPCOMING_SOON",
    "UPCOMING_LATER",
  ]);
  assert.deepEqual(activeBucketsForDate("2026-12-12"), [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FREE_WEEKEND",
    "FINISHED_TODAY",
    "FINISHED_HEAVY_DAY",
  ]);
  assert.deepEqual(inheritedBucketsForDate("2026-12-18"), [
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
  ]);
  assert.deepEqual(inheritedBucketsForDate("2026-12-12"), [
    "FRIDAY_FINISHED",
    "FREE_WEEKDAY",
    "IN_CLASS",
    "UPCOMING_SOON",
    "UPCOMING_LATER",
  ]);
});

test("partial bucket validation only requires the requested buckets", () => {
  const partial = validatePartialQuoteBuckets(
    { URGENT_DDL: ["先清 {ddlCount} 项"] },
    ["URGENT_DDL"],
  );
  assert.deepEqual(partial.URGENT_DDL, ["先清 {ddlCount} 项"]);
  assert.equal(partial.LATE_NIGHT, undefined);
  expectValidation(
    () => validatePartialQuoteBuckets({ URGENT_DDL: [] }, ["URGENT_DDL"]),
    /至少需要/,
  );
});

test("lunar and solar-term context match authoritative 2024–2030 dates and reject pre-1900-01-31", () => {
  assert.equal(solarToLunar(2026, 12, 12).label, "冬月初四");
  assert.equal(solarToLunar(2026, 2, 17).label, "正月初一");
  assert.equal(solarToLunar(2027, 2, 6).label, "正月初一");
  assert.equal(solarToLunar(2026, 9, 25).label, "八月十五");
  assert.equal(solarToLunar(2028, 6, 30).label, "闰五月初八");
  assert.equal(solarToLunar(1900, 1, 31).label, "正月初一");

  expectValidation(() => solarToLunar(1900, 1, 1), /1900-01-31/);
  expectValidation(() => solarToLunar(1900, 1, 30), /1900-01-31/);

  const chushu2024 = buildCalendarContext("2024-08-22");
  assert.equal(chushu2024.solarTerm?.name, "处暑");
  assert.equal(chushu2024.solarTerm?.dayOffset, 0);

  const mangzhong2026 = buildCalendarContext("2026-06-05");
  assert.equal(mangzhong2026.solarTerm?.name, "芒种");
  assert.equal(mangzhong2026.solarTerm?.dayOffset, 0);

  const mangzhong2030 = buildCalendarContext("2030-06-05");
  assert.equal(mangzhong2030.solarTerm?.name, "芒种");
  assert.equal(mangzhong2030.solarTerm?.dayOffset, 0);

  const dongzhi2026 = buildCalendarContext("2026-12-22");
  assert.equal(dongzhi2026.solarTerm?.name, "冬至");
  assert.equal(dongzhi2026.solarTerm?.dayOffset, 0);

  const snow = buildCalendarContext("2026-12-07");
  assert.equal(snow.solarTerm?.name, "大雪");
  assert.equal(snow.solarTerm?.dayOffset, 0);

  const springFestival = buildCalendarContext("2026-02-17");
  assert.equal(springFestival.festival, "春节");
  assert.equal(springFestival.lunar.label, "正月初一");

  const campus = buildCalendarContext("2026-12-12", "第13教学周 · 临近期末");
  assert.match(campus.contextLabel, /农历冬月初四/);
  assert.match(campus.contextLabel, /第13教学周/);
  assert.match(campus.promptText, /周六/);
});
