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

test("DeepSeek enables thinking with max effort by default and omits temperature", async () => {
  const config = readConfig(makeEnv({
    LLM_BASE_URL: "https://api.deepseek.com/v1",
    LLM_MODEL: "deepseek-flash",
    LLM_MAX_TOKENS: "16384",
  }));
  assert.equal(config.llmProvider, "deepseek");
  assert.equal(config.thinkingEnabled, true);
  assert.equal(config.reasoningEffort, "max");
  await callChatCompletion(config, [{ role: "user", content: "JSON" }], async (_input, init) => {
    const body = JSON.parse(String(init?.body));
    assert.deepEqual(body.thinking, { type: "enabled" });
    assert.equal(body.reasoning_effort, "max");
    assert.equal(body.temperature, undefined);
    assert.equal(body.max_tokens, 16384);
    return llmResponse(makeBuckets(5));
  });
});

test("DeepSeek disabled thinking clamps max_tokens and sends temperature", async () => {
  const config = readConfig(makeEnv({
    LLM_BASE_URL: "https://api.deepseek.com/v1",
    LLM_MODEL: "deepseek-flash",
    LLM_THINKING_ENABLED: "false",
    LLM_MAX_TOKENS: "16384",
  }));
  await callChatCompletion(config, [{ role: "user", content: "JSON" }], async (_input, init) => {
    const body = JSON.parse(String(init?.body));
    assert.deepEqual(body.thinking, { type: "disabled" });
    assert.equal(body.reasoning_effort, undefined);
    assert.equal(body.temperature, 0.8);
    assert.equal(body.max_tokens, 8192);
    return llmResponse(makeBuckets(5));
  });
});

test("DeepSeek extracts reasoning_content and echoes it back on repair turn", async () => {
  const config = readConfig(makeEnv({
    LLM_BASE_URL: "https://api.deepseek.com/v1",
    LLM_MODEL: "deepseek-flash",
    LLM_MAX_TOKENS: "16384",
    LLM_TIMEOUT_MS: "90000",
  }));
  let calls = 0;
  let secondBody: Record<string, unknown> | null = null;
  const fetcher: typeof fetch = async (_input, init) => {
    calls += 1;
    if (calls === 1) {
      return new Response(
        JSON.stringify({
          choices: [
            {
              message: {
                reasoning_content: "第一轮先构思歌词意象",
                content: '{"buckets":{"URGENT_DDL":[]}}',
              },
              finish_reason: "stop",
            },
          ],
          usage: {
            prompt_tokens: 100,
            completion_tokens: 500,
            completion_tokens_details: { reasoning_tokens: 420 },
            total_tokens: 600,
          },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      );
    }
    secondBody = JSON.parse(String(init?.body));
    return new Response(
      JSON.stringify({
        choices: [
          {
            message: {
              reasoning_content: "第二轮修复分桶数量",
              content: JSON.stringify({ buckets: makeBuckets(5) }),
            },
            finish_reason: "stop",
          },
        ],
        usage: {
          prompt_tokens: 120,
          completion_tokens: 300,
          completion_tokens_details: { reasoning_tokens: 180 },
          total_tokens: 420,
        },
      }),
      { status: 200, headers: { "Content-Type": "application/json" } },
    );
  };

  const result = await generateQuoteBuckets(
    config,
    getDefaultPromptConfig({
      provider: "deepseek",
      baseUrl: "https://api.deepseek.com/v1",
      model: "deepseek-flash",
    }),
    "2026-12-12",
    5,
    fetcher,
  );
  assert.equal(calls, 2);
  assert.equal(result.reasoningContent, "第二轮修复分桶数量");
  assert.equal(result.usage?.reasoningTokens, 600);
  const messages = (secondBody as { messages: Array<Record<string, unknown>> } | null)?.messages ?? [];
  const assistantTurn = messages.find((m) => m.role === "assistant");
  assert.equal(assistantTurn?.reasoning_content, "第一轮先构思歌词意象");
});

test("Gemini sends reasoning_effort by default without extra_body conflict", async () => {
  const config = readConfig(makeEnv({
    LLM_BASE_URL: "https://generativelanguage.googleapis.com/v1beta/openai",
    LLM_MODEL: "gemini-3-flash",
    LLM_REASONING_EFFORT: "high",
  }));
  assert.equal(config.llmProvider, "gemini");
  await callChatCompletion(config, [{ role: "user", content: "JSON" }], async (_input, init) => {
    const body = JSON.parse(String(init?.body));
    assert.equal(body.reasoning_effort, "high");
    assert.equal(body.extra_body, undefined);
    assert.equal(body.thinking, undefined);
    return llmResponse(makeBuckets(5));
  });
});

test("Gemini includeThoughts uses extra_body.google.thinking_config without reasoning_effort and preserves thought_signature", async () => {
  const config25 = readConfig(makeEnv({
    LLM_BASE_URL: "https://generativelanguage.googleapis.com/v1beta/openai",
    LLM_MODEL: "gemini-2.5-flash",
    LLM_REASONING_EFFORT: "medium",
    LLM_INCLUDE_THOUGHTS: "true",
    LLM_TIMEOUT_MS: "90000",
  }));
  let calls = 0;
  let firstBody: Record<string, unknown> | null = null;
  let secondBody: Record<string, unknown> | null = null;
  const fetcher: typeof fetch = async (_input, init) => {
    calls += 1;
    if (calls === 1) {
      firstBody = JSON.parse(String(init?.body));
      return new Response(
        JSON.stringify({
          choices: [
            {
              message: {
                content: '<thought>先检查每个分桶的要求</thought>\n{"buckets":{"URGENT_DDL":[]}}',
                extra_content: { google: { thought_signature: "sig-xyz-123" } },
              },
              finish_reason: "stop",
            },
          ],
        }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      );
    }
    secondBody = JSON.parse(String(init?.body));
    return llmResponse(makeBuckets(5));
  };

  const result = await generateQuoteBuckets(
    config25,
    getDefaultPromptConfig({
      provider: "gemini",
      baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai",
      model: "gemini-2.5-flash",
      reasoningEffort: "medium",
      includeThoughts: true,
    }),
    "2026-12-12",
    5,
    fetcher,
  );
  assert.equal(calls, 2);
  assert.equal(result.reasoningContent, "先检查每个分桶的要求");
  assert.equal((firstBody as Record<string, unknown> | null)?.reasoning_effort, undefined);
  assert.deepEqual((firstBody as Record<string, unknown> | null)?.extra_body, {
    google: {
      thinking_config: {
        include_thoughts: true,
        thinking_budget: 8192,
      },
    },
  });
  const messages = (secondBody as { messages: Array<Record<string, unknown>> } | null)?.messages ?? [];
  const assistantTurn = messages.find((m) => m.role === "assistant");
  assert.deepEqual(assistantTurn?.extra_content, {
    google: { thought_signature: "sig-xyz-123" },
  });
  assert.equal(assistantTurn?.reasoning_content, undefined);

  // Gemini 3/4 uses thinking_level instead of thinking_budget when includeThoughts is true.
  const config3 = readConfig(makeEnv({
    LLM_BASE_URL: "https://generativelanguage.googleapis.com/v1beta/openai",
    LLM_MODEL: "gemini-4-hydrogen",
    LLM_REASONING_EFFORT: "xhigh",
    LLM_INCLUDE_THOUGHTS: "true",
  }));
  await callChatCompletion(config3, [{ role: "user", content: "JSON" }], async (_input, init) => {
    const body = JSON.parse(String(init?.body));
    assert.equal(body.reasoning_effort, undefined);
    assert.deepEqual(body.extra_body, {
      google: {
        thinking_config: {
          include_thoughts: true,
          thinking_level: "xhigh",
        },
      },
    });
    return llmResponse(makeBuckets(5));
  });
});

test("Gemini Chuncheon relay attaches X-Proxy-Key and fails safely when missing", async () => {
  const missing = readConfig(makeEnv({
    LLM_BASE_URL: "https://gemini.540832606.xyz/v1beta/openai",
    LLM_MODEL: "gemini-2.5-flash",
  }));
  assert.equal(missing.llmProvider, "gemini");
  await assert.rejects(
    callChatCompletion(missing, [{ role: "user", content: "JSON" }]),
    (error: unknown) => error instanceof ConfigError,
  );

  const configured = readConfig(makeEnv({
    LLM_BASE_URL: "https://gemini.540832606.xyz/v1beta/openai",
    LLM_MODEL: "gemini-2.5-flash",
    GEMINI_PROXY_KEY: "krg_test-PROXY-SECRET-8888",
  }));
  await callChatCompletion(configured, [{ role: "user", content: "JSON" }], async (_input, init) => {
    const headers = new Headers(init?.headers);
    assert.equal(headers.get("x-proxy-key"), "krg_test-PROXY-SECRET-8888");
    const body = JSON.parse(String(init?.body));
    assert.equal(body.reasoning_effort, "high");
    return llmResponse(makeBuckets(5));
  });

  // Never leak GEMINI_PROXY_KEY to DeepSeek or direct Google.
  const deepseek = readConfig(makeEnv({
    LLM_BASE_URL: "https://api.deepseek.com/v1",
    LLM_MODEL: "deepseek-flash",
    GEMINI_PROXY_KEY: "krg_test-PROXY-SECRET-8888",
  }));
  await callChatCompletion(deepseek, [{ role: "user", content: "JSON" }], async (_input, init) => {
    const headers = new Headers(init?.headers);
    assert.equal(headers.get("x-proxy-key"), null);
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
