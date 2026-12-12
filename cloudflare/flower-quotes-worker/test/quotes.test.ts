import test from "node:test";
import assert from "node:assert/strict";

import {
  beijingDate,
  buildFlowerQuotes,
  countsFor,
  isValidDateString,
  totalQuotes,
  validateFlowerQuotes,
  validateQuoteBuckets,
} from "../src/quotes.ts";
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
  ]);
  assert.equal(totalQuotes(buckets), 7);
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

  const unknown = makeBuckets(1);
  unknown.URGENT_DDL = ["还有 {foo} 项作业"];
  expectValidation(() => validateQuoteBuckets(unknown), /不允许占位符/);

  const fine = makeBuckets(1);
  fine.URGENT_DDL = ["还有 {ddlCount} 项作业"];
  fine.FINISHED_HEAVY_DAY = ["连上 {count} 节居然活下来了"];
  assert.deepEqual(validateQuoteBuckets(fine).URGENT_DDL, [
    "还有 {ddlCount} 项作业",
  ]);
});

test("quotes reject newlines, duplicates, URLs and empty content", () => {
  const newline = makeBuckets(1);
  newline.LATE_NIGHT = ["夜深了\n早点休息"];
  expectValidation(() => validateQuoteBuckets(newline), /控制字符/);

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

test("quotes require Han characters and a length limit", () => {
  const english = makeBuckets(1);
  english.FREE_WEEKDAY = ["no class today"];
  expectValidation(() => validateQuoteBuckets(english), /汉字/);

  const long = makeBuckets(1);
  long.FREE_WEEKEND = ["周".repeat(24)];
  validateQuoteBuckets(long);
  long.FREE_WEEKEND = ["周".repeat(23) + "🌸"];
  expectValidation(() => validateQuoteBuckets(long), /不能超过 24/);
});

test("validateFlowerQuotes keeps the contract version fixed at 1", () => {
  const payload = buildFlowerQuotes(makeBuckets(1), "2026-12-11", 1_766_000_000_000);
  assert.equal(payload.version, 1);
  assert.deepEqual(validateFlowerQuotes(payload), payload);

  expectValidation(
    () => validateFlowerQuotes({ ...payload, version: 2 }),
    /version/,
  );
  expectValidation(
    () => validateFlowerQuotes({ ...payload, date: "2026-02-30" }),
    /date/,
  );
});
