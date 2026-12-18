import test from "node:test";
import assert from "node:assert/strict";

import { buildCalendarContext, buildLibrarySeatContext, resolveLibraryCheckInWindow } from "../src/context.ts";
import { getDefaultPromptConfig, buildPromptMessages, LIBRARY_BUCKET_LABELS } from "../src/prompt.ts";
import {
  buildFlowerQuotes,
  displayLengthOfQuote,
  projectToPublicV2,
  validateFlowerQuotes,
  validateLibraryQuoteBuckets,
  validateQuoteBuckets,
  validateStoredFlowerQuotes,
} from "../src/quotes.ts";
import { ValidationError } from "../src/errors.ts";
import { BUCKET_NAMES, type FlowerQuotes } from "../src/types.ts";
import { makeBuckets } from "./helpers.ts";

function expectValidation(fn: () => unknown, pattern: RegExp): void {
  assert.throws(fn, (error: unknown) => {
    assert.ok(error instanceof ValidationError);
    const text = JSON.stringify(error.details ?? error.message);
    assert.match(text, pattern);
    return true;
  });
}

function bjEpoch(text: string): number {
  const [date, time] = text.split("T");
  const [y, mo, d] = date.split("-").map(Number);
  const [h, mi] = time.split(":").map(Number);
  return Date.UTC(y, mo - 1, d, h, mi) / 1000 - 8 * 3600;
}

test("V3 validates, upgrades V2 payloads and keeps the public V2 contract version while stripping personal library buckets", () => {
  const personal = buildFlowerQuotes(makeBuckets(1), "2026-12-18", 1_792_330_000_000, {
    source: "ai_generated",
    libraryBuckets: {
      LIBRARY_MORNING: ["明早有馆约，今晚早点睡"],
      LIBRARY_CHECKIN: ["签到{checkInAt}截止别忘了"],
    },
  });
  assert.equal(personal.version, 3);
  assert.deepEqual(personal.libraryBuckets?.LIBRARY_CHECKIN, ["签到{checkInAt}截止别忘了"]);
  assert.deepEqual(validateFlowerQuotes(personal), personal);

  const publicPayload = projectToPublicV2(personal);
  // Public route stays on the published v2 response contract for older clients.
  assert.equal(publicPayload.version, 2);
  assert.equal("libraryBuckets" in publicPayload, false);
  assert.equal("corpusUsed" in publicPayload, false);

  const { libraryBuckets: _ignored, ...withoutPersonal } = personal;
  const v2 = { ...withoutPersonal, version: 2 };
  const upgraded = validateFlowerQuotes(v2);
  assert.equal(upgraded.version, 3);
  assert.equal(upgraded.revision, personal.revision);
  assert.deepEqual(upgraded.buckets, personal.buckets);
  assert.equal("libraryBuckets" in upgraded, false);

  expectValidation(
    () => validateFlowerQuotes({ ...v2, libraryBuckets: { LIBRARY_MORNING: ["明早有馆约，今晚早点睡"] } }),
    /仅 v3/,
  );
  expectValidation(
    () => validateFlowerQuotes({ ...personal, libraryBuckets: { LIBRARY_MORNING: ["明早有馆约，今晚早点睡"] }, version: 4 }),
    /version/,
  );
});

test("V3 library buckets obey the 18-char display cap (checkInAt counts as 23:59) and 40-char raw cap", () => {
  assert.equal(displayLengthOfQuote("签到{checkInAt}截止别忘了"), 12);
  const exact18 = "图".repeat(13) + "{checkInAt}";
  assert.equal(displayLengthOfQuote(exact18), 18);
  assert.deepEqual(
    validateLibraryQuoteBuckets({ LIBRARY_CHECKIN: [exact18] }),
    { LIBRARY_CHECKIN: [exact18] },
  );

  expectValidation(
    () => validateLibraryQuoteBuckets({ LIBRARY_CHECKIN: ["图".repeat(14) + "{checkInAt}"] }),
    /不能超过 18/,
  );
  expectValidation(
    () => validateLibraryQuoteBuckets({ LIBRARY_CHECKIN: ["图".repeat(31) + "{checkInAt}"] }),
    /不能超过 40/,
  );
  expectValidation(
    () => validateLibraryQuoteBuckets({ LIBRARY_MORNING: ["明早{checkInAt}去馆别忘了"] }),
    /不允许占位符/,
  );
  expectValidation(
    () => validateLibraryQuoteBuckets({ LIBRARY_CHECKIN: ["还有{ddlCount}项作业"] }),
    /不允许占位符/,
  );
  expectValidation(
    () => validateLibraryQuoteBuckets({ UNKNOWN_BUCKET: ["明早有馆约，今晚早点睡"] }),
    /未知分桶/,
  );
});

test("stored V3 rows drop over-limit lines, sanitize library buckets and keep V2 readable", () => {
  const stored = buildFlowerQuotes(makeBuckets(1), "2026-12-18", 1_792_330_000_000, {
    source: "ai_generated",
    libraryBuckets: {
      LIBRARY_MORNING: ["明早有馆约，今晚早点睡"],
      LIBRARY_CHECKIN: ["签到 {checkInAt} 截止别忘了"],
    },
  });
  stored.libraryBuckets = {
    LIBRARY_MORNING: ["明早有馆约，今晚早点睡", "图".repeat(19)],
    LIBRARY_CHECKIN: ["签到 {checkInAt} 截止别忘了", "图".repeat(14) + "{checkInAt}"],
  };
  const sanitized = validateStoredFlowerQuotes(stored);
  assert.deepEqual(sanitized.libraryBuckets?.LIBRARY_MORNING, ["明早有馆约，今晚早点睡"]);
  assert.deepEqual(sanitized.libraryBuckets?.LIBRARY_CHECKIN, ["签到 {checkInAt} 截止别忘了"]);

  const { libraryBuckets: _ignored, ...withoutPersonal } = stored;
  const upgraded = validateStoredFlowerQuotes({ ...withoutPersonal, version: 2 });
  assert.equal(upgraded.version, 3);
  assert.equal("libraryBuckets" in upgraded, false);
  // Main buckets still pass strict validation under V3.
  assert.doesNotThrow(() => validateQuoteBuckets(upgraded.buckets));
});

test("library context hints: tonight no class + morning reservation, near check-in, immediate, system priority, cross-midnight", () => {
  const morning = buildLibrarySeatContext({
    nowEpoch: bjEpoch("2026-12-18T22:30"),
    tonightNoClass: true,
    reservations: [{
      room: "第一自习室（5层）", seat: "042", date: "2026-12-19", startTime: "08:00",
      createdAtEpoch: bjEpoch("2026-12-18T20:00"),
    }],
  });
  assert.equal(morning.personal, true);
  assert.deepEqual(morning.activeBuckets, ["LIBRARY_MORNING"]);
  assert.match(morning.promptText, /今晚已无课/);
  assert.match(morning.promptText, /2026-12-19 08:00 有图书馆预约/);
  assert.match(morning.promptText, /第一自习室（5层） 042/);
  assert.match(morning.promptText, /早起去馆/);

  const nearAdvance = buildLibrarySeatContext({
    nowEpoch: bjEpoch("2026-12-18T13:45"),
    reservations: [{
      room: "第一自习室（5层）", seat: "042", date: "2026-12-18", startTime: "14:00",
      createdAtEpoch: bjEpoch("2026-12-18T08:05"),
    }],
  });
  assert.deepEqual(nearAdvance.activeBuckets, ["LIBRARY_CHECKIN"]);
  assert.match(nearAdvance.promptText, /签到截止 2026-12-18（周五）14:20/);
  assert.match(nearAdvance.promptText, /14:20/);

  const immediate = buildLibrarySeatContext({
    nowEpoch: bjEpoch("2026-12-18T08:06"),
    reservations: [{
      room: "第二自习室", seat: "007", date: "2026-12-18", startTime: "08:00",
      createdAtEpoch: bjEpoch("2026-12-18T08:05"),
    }],
  });
  assert.match(immediate.promptText, /签到截止 2026-12-18（周五）08:25/);

  const systemPriority = buildLibrarySeatContext({
    nowEpoch: bjEpoch("2026-12-18T14:00"),
    reservations: [{
      room: "第一自习室（5层）", seat: "088", date: "2026-12-18", startTime: "14:00",
      createdAtEpoch: bjEpoch("2026-12-18T08:05"), expireEpoch: bjEpoch("2026-12-18T14:30"),
    }],
  });
  assert.match(systemPriority.promptText, /签到截止 2026-12-18（周五）14:30/);
  assert.equal(resolveLibraryCheckInWindow({
    room: "第一自习室（5层）", seat: "088", date: "2026-12-18", startTime: "14:00",
    createdAtEpoch: bjEpoch("2026-12-18T08:05"), expireEpoch: bjEpoch("2026-12-18T14:30"),
  })?.source, "system_expire");

  const crossMidnight = buildLibrarySeatContext({
    nowEpoch: bjEpoch("2026-12-18T23:55"),
    reservations: [{
      room: "第一自习室（5层）", seat: "101", date: "2026-12-19", startTime: "00:10",
      createdAtEpoch: bjEpoch("2026-12-18T21:00"),
    }],
  });
  assert.match(crossMidnight.promptText, /签到截止 2026-12-19（周六）00:30/);
});

test("privacy boundary: public context stays personal-free, library context only enters explicit library buckets", () => {
  const publicCalendar = buildCalendarContext("2026-12-18", "第16教学周");
  assert.equal(publicCalendar.promptText.includes("第一自习室"), false);
  assert.equal(publicCalendar.promptText.includes("签到截止"), false);

  const library = buildLibrarySeatContext({
    nowEpoch: bjEpoch("2026-12-18T13:45"),
    tonightNoClass: true,
    reservations: [
      { room: "第一自习室（5层）", seat: "042", date: "2026-12-18", startTime: "14:00", createdAtEpoch: bjEpoch("2026-12-18T08:05") },
      { room: "第一自习室（5层）", seat: "043", date: "2026-12-19", startTime: "08:00", createdAtEpoch: bjEpoch("2026-12-18T08:05") },
    ],
  });
  assert.deepEqual(library.activeBuckets, ["LIBRARY_CHECKIN", "LIBRARY_MORNING"]);

  const config = getDefaultPromptConfig();
  const publicMessages = buildPromptMessages(config, "2026-12-18", 5, { context: publicCalendar.promptText });
  assert.equal(publicMessages[0].content.includes("LIBRARY_MORNING："), false);
  assert.equal(publicMessages[1].content.includes("第一自习室"), false);

  const personalMessages = buildPromptMessages(config, "2026-12-18", 5, {
    context: `${publicCalendar.promptText}\n\n${library.promptText}`,
    activeBuckets: [...BUCKET_NAMES, ...library.activeBuckets],
  });
  assert.match(personalMessages[0].content, /LIBRARY_MORNING：/);
  assert.match(personalMessages[0].content, /LIBRARY_CHECKIN：/);
  assert.match(personalMessages[0].content, /公开\/共享词库不混入个人预约信息/);
  assert.equal(personalMessages[0].content.includes("第一自习室（5层） 042"), false);
  assert.match(personalMessages[1].content, /第一自习室（5层） 042/);
  assert.match(personalMessages[1].content, /签到截止/);
  assert.match(LIBRARY_BUCKET_LABELS.LIBRARY_CHECKIN, /个人语境/);
});
