import test from "node:test";
import assert from "node:assert/strict";

import {
  callChatCompletion,
  chatCompletionsUrl,
  extractJsonObject,
  generateQuoteBuckets,
} from "../src/llm.ts";
import { ConfigError, HttpError, LlmError, ValidationError } from "../src/errors.ts";
import { getDefaultPromptConfig } from "../src/prompt.ts";
import { readConfig } from "../src/config.ts";
import type { Env } from "../src/types.ts";
import {
  llmRawResponse,
  llmResponse,
  makeBuckets,
  makeEnv,
} from "./helpers.ts";

test("chatCompletionsUrl appends the OpenAI-compatible path once", () => {
  assert.equal(
    chatCompletionsUrl("https://api.deepseek.com/v1"),
    "https://api.deepseek.com/v1/chat/completions",
  );
  assert.equal(
    chatCompletionsUrl("https://llm.example/v1/chat/completions"),
    "https://llm.example/v1/chat/completions",
  );
  assert.throws(
    () => chatCompletionsUrl("http://llm.example/v1"),
    (error: unknown) => error instanceof ConfigError,
  );
});

test("extractJsonObject tolerates fences, prose and trailing commas", () => {
  assert.deepEqual(
    extractJsonObject('```json\n{"buckets":{"URGENT_DDL":["测试"]}}\n```'),
    { buckets: { URGENT_DDL: ["测试"] } },
  );
  assert.deepEqual(
    extractJsonObject('说明文字 {"URGENT_DDL":["测试",],} 结束'),
    { URGENT_DDL: ["测试"] },
  );
  assert.deepEqual(
    extractJsonObject('{"quotes":{"buckets":{}}}'),
    { buckets: {} },
  );

  assert.throws(
    () => extractJsonObject("没有 JSON"),
    (error: unknown) => error instanceof ValidationError,
  );
});

test("DeepSeek Flash requests direct JSON output without thinking", async () => {
  const config = readConfig(makeEnv({
    LLM_BASE_URL: "https://api.deepseek.com/v1",
    LLM_MODEL: "deepseek-flash",
  }));
  await callChatCompletion(config, [{ role: "user", content: "JSON" }], async (_input, init) => {
    const body = JSON.parse(String(init?.body));
    assert.deepEqual(body.thinking, { type: "disabled" });
    return llmResponse(makeBuckets(5));
  });
});

test("callChatCompletion sends the key only in the Authorization header", async () => {
  const env = makeEnv();
  const config = readConfig(env);
  let seenUrl = "";
  let seenInit: RequestInit | undefined;
  const fetcher: typeof fetch = async (input, init) => {
    seenUrl = String(input);
    seenInit = init;
    return llmResponse(makeBuckets(5));
  };

  const result = await callChatCompletion(
    config,
    [
      { role: "system", content: "system" },
      { role: "user", content: "user" },
    ],
    fetcher,
  );
  assert.equal(seenUrl, "https://llm.example/v1/chat/completions");
  assert.equal(seenInit?.method, "POST");
  const headers = new Headers(seenInit?.headers);
  assert.equal(headers.get("authorization"), "Bearer sk-test-SECRET-123456");
  assert.equal(headers.get("content-type"), "application/json");
  const body = JSON.parse(String(seenInit?.body));
  assert.equal(body.model, "test-model");
  assert.equal(body.thinking, undefined);
  assert.equal(body.stream, false);
  assert.deepEqual(body.response_format, { type: "json_object" });
  assert.equal(result.content.length > 0, true);
  assert.equal(result.usage?.totalTokens, 300);
});

test("provider errors are redacted before they reach the caller", async () => {
  const env = makeEnv();
  const config = readConfig(env);
  const fetcher: typeof fetch = async () =>
    new Response("invalid key sk-test-SECRET-123456", { status: 401 });

  await assert.rejects(
    callChatCompletion(config, [{ role: "user", content: "hi" }], fetcher),
    (error: unknown) => {
      assert.ok(error instanceof LlmError);
      const serialized = JSON.stringify(error.details);
      assert.equal(serialized.includes("sk-test-SECRET-123456"), false);
      assert.match(serialized, /\[redacted\]/);
      return true;
    },
  );
});

test("missing API_KEY is a configuration error", async () => {
  const env: Env = makeEnv({ API_KEY: undefined });
  const config = readConfig(env);
  await assert.rejects(
    callChatCompletion(config, [{ role: "user", content: "hi" }]),
    (error: unknown) => error instanceof ConfigError,
  );
});

test("truncated model output is rejected", async () => {
  const config = readConfig(makeEnv());
  const fetcher: typeof fetch = async () =>
    new Response(
      JSON.stringify({
        choices: [
          { message: { content: "{}" }, finish_reason: "length" },
        ],
      }),
      { status: 200 },
    );
  await assert.rejects(
    callChatCompletion(config, [{ role: "user", content: "hi" }], fetcher),
    (error: unknown) =>
      error instanceof HttpError && error.code === "llm_truncated",
  );
});

test("generateQuoteBuckets repairs one invalid response", async () => {
  const config = readConfig(makeEnv());
  let calls = 0;
  const fetcher: typeof fetch = async () => {
    calls += 1;
    if (calls === 1) {
      return llmRawResponse('{"buckets":{"URGENT_DDL":[]}}', {
        prompt_tokens: 100,
        completion_tokens: 200,
        total_tokens: 300,
      });
    }
    return llmResponse(makeBuckets(5), {
      prompt_tokens: 10,
      completion_tokens: 20,
      total_tokens: 30,
    });
  };

  const result = await generateQuoteBuckets(
    config,
    getDefaultPromptConfig(),
    "2026-12-11",
    5,
    fetcher,
  );
  assert.equal(calls, 2);
  assert.equal(result.attempts, 2);
  assert.equal(result.usage?.totalTokens, 330);
  assert.equal(result.buckets.FREE_WEEKEND.length, 5);
});

test("generateQuoteBuckets skips repair when the admin deadline is exhausted", async () => {
  const config = readConfig(makeEnv());
  let calls = 0;
  const fetcher: typeof fetch = async () => {
    calls += 1;
    return llmRawResponse('{"buckets":{"URGENT_DDL":[]}}');
  };

  await assert.rejects(
    generateQuoteBuckets(
      config,
      getDefaultPromptConfig(),
      "2026-12-11",
      5,
      fetcher,
      Date.now() + 1500,
    ),
    (error: unknown) =>
      error instanceof LlmError && error.code === "llm_invalid_output",
  );
  assert.equal(calls, 1);
});

test("generateQuoteBuckets stops after two invalid responses", async () => {
  const config = readConfig(makeEnv());
  let calls = 0;
  const fetcher: typeof fetch = async () => {
    calls += 1;
    return llmRawResponse('{"buckets":{"URGENT_DDL":[]}}');
  };

  await assert.rejects(
    generateQuoteBuckets(
      config,
      getDefaultPromptConfig(),
      "2026-12-11",
      5,
      fetcher,
    ),
    (error: unknown) =>
      error instanceof LlmError && error.code === "llm_invalid_output",
  );
  assert.equal(calls, 2);
});
