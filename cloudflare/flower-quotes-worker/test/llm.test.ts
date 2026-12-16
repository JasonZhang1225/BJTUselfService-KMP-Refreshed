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
  assert.equal((firstBody as Record<string, unknown> | null)?.google, undefined);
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
    assert.equal(body.google, undefined);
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

function sseStreamResponse(chunks: string[], delayEachMs = 0): Response {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    async start(controller) {
      for (const chunk of chunks) {
        if (delayEachMs > 0) {
          await new Promise((resolve) => setTimeout(resolve, delayEachMs));
        }
        controller.enqueue(encoder.encode(chunk));
      }
      controller.close();
    },
  });
  return new Response(stream, {
    status: 200,
    headers: { "Content-Type": "text/event-stream; charset=utf-8" },
  });
}

test("Gemini SSE streams chunk-split <thought> tags, answer deltas, usage and thought_signature", async () => {
  const config = readConfig(makeEnv({
    LLM_BASE_URL: "https://gemini.540832606.xyz/v1beta/openai",
    LLM_MODEL: "gemini-4-neon",
    LLM_REASONING_EFFORT: "high",
    LLM_INCLUDE_THOUGHTS: "true",
    GEMINI_PROXY_KEY: "krg_test-PROXY-SECRET-8888",
  }));
  const reasoningDeltas: string[] = [];
  const contentDeltas: string[] = [];
  let calls = 0;
  let secondBody: Record<string, unknown> | null = null;
  const fullJson = JSON.stringify({ buckets: makeBuckets(5) });
  const splitAt = Math.floor(fullJson.length / 2);

  const fetcher: typeof fetch = async (_input, init) => {
    calls += 1;
    const body = JSON.parse(String(init?.body));
    assert.equal(body.stream, true);
    assert.deepEqual(body.stream_options, { include_usage: true });
    if (calls === 1) {
      return sseStreamResponse([
        'data: {"choices":[{"delta":{"content":"<thou"}}]}\n\n',
        'data: {"choices":[{"delta":{"content":"ght>先构思校园与天"}}]}\n\n',
        'data: {"choices":[{"delta":{"content":"气</tho"}}]}\n\n',
        'data: {"choices":[{"delta":{"content":"ught>{\\"buckets\\":{\\"URGENT_DDL\\":[]}}","extra_content":{"google":{"thought_signature":"sig-stream-1"}}},"finish_reason":"stop"}]}\n\n',
        'data: {"usage":{"prompt_tokens":100,"completion_tokens":200,"completion_tokens_details":{"reasoning_tokens":120},"total_tokens":300}}\n\n',
        "data: [DONE]\n\n",
      ]);
    }
    secondBody = body;
    return sseStreamResponse([
      'data: {"choices":[{"delta":{"content":"<thought>补充剩余分桶</thought>"}}]}\n\n',
      `data: {"choices":[{"delta":{"content":${JSON.stringify(fullJson.slice(0, splitAt))}}}]}\n\n`,
      `data: {"choices":[{"delta":{"content":${JSON.stringify(fullJson.slice(splitAt))}},"finish_reason":"stop"}],"usage":{"prompt_tokens":150,"completion_tokens":400,"completion_tokens_details":{"reasoning_tokens":80},"total_tokens":550}}\n\n`,
      "data: [DONE]\n\n",
    ]);
  };

  const result = await generateQuoteBuckets(
    config,
    getDefaultPromptConfig({
      provider: "gemini",
      baseUrl: "https://gemini.540832606.xyz/v1beta/openai",
      model: "gemini-4-neon",
      reasoningEffort: "high",
      includeThoughts: true,
    }),
    "2026-12-14",
    5,
    fetcher,
    Date.now() + 30_000,
    undefined,
    [],
    {
      stream: true,
      onReasoningDelta: (delta) => reasoningDeltas.push(delta),
      onContentDelta: (delta) => contentDeltas.push(delta),
    },
  );
  assert.equal(calls, 2);
  assert.equal(result.attempts, 2);
  assert.equal(reasoningDeltas.join(""), "先构思校园与天气补充剩余分桶");
  assert.equal(contentDeltas.join("").includes("<thought>"), false);
  assert.equal(result.usage?.reasoningTokens, 200);
  const messages = (secondBody as { messages: Array<Record<string, unknown>> } | null)?.messages ?? [];
  const assistantTurn = messages.find((m) => m.role === "assistant");
  assert.deepEqual(assistantTurn?.extra_content, {
    google: { thought_signature: "sig-stream-1" },
  });
});

test("SSE enforces first-token timeout while allowing streaming beyond timeoutMs", async () => {
  const config = readConfig(makeEnv({
    LLM_BASE_URL: "https://api.deepseek.com/v1",
    LLM_MODEL: "deepseek-flash",
    LLM_TIMEOUT_MS: "3000",
  }));
  // Use 1100ms (>= 1000ms floor) for deterministic first-token vs streaming duration checks.
  const shortConfig = { ...config, timeoutMs: 1_100 };

  // 1) First token arrives within 100ms; subsequent chunks span > 1300ms total (> 1100ms timeoutMs) -> succeeds!
  const encoder = new TextEncoder();
  const payloadStr = JSON.stringify({ buckets: makeBuckets(5) });
  const streamingFetcher: typeof fetch = async (_input, init) => {
    const signal = init?.signal;
    const stream = new ReadableStream<Uint8Array>({
      async start(controller) {
        const send = (chunk: string) => {
          if (signal?.aborted) return;
          controller.enqueue(encoder.encode(chunk));
        };
        await new Promise((r) => setTimeout(r, 100));
        send('data: {"choices":[{"delta":{"reasoning_content":"思考1"}}]}\n\n');
        await new Promise((r) => setTimeout(r, 600));
        send('data: {"choices":[{"delta":{"reasoning_content":"思考2"}}]}\n\n');
        await new Promise((r) => setTimeout(r, 600));
        send(`data: {"choices":[{"delta":{"content":${JSON.stringify(payloadStr)}},"finish_reason":"stop"}]}\n\n`);
        send("data: [DONE]\n\n");
        controller.close();
      },
    });
    return new Response(stream, {
      status: 200,
      headers: { "Content-Type": "text/event-stream" },
    });
  };

  const ok = await callChatCompletion(
    shortConfig,
    [{ role: "user", content: "JSON" }],
    streamingFetcher,
    1_100,
    [],
    { stream: true, hardTimeoutMs: 5_000 },
  );
  assert.equal(ok.reasoningContent, "思考1思考2");

  // 2) Headers arrive immediately, but NO first token arrives within 1100ms -> llm_timeout!
  const stalledFirstTokenFetcher: typeof fetch = async (_input, init) => {
    const signal = init?.signal;
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        // Send an SSE comment heartbeat only — no real token! Must still trigger first-token timeout.
        controller.enqueue(encoder.encode(": keepalive\n\n"));
        signal?.addEventListener("abort", () => {
          try { controller.error(new DOMException("Aborted", "AbortError")); } catch {}
        });
      },
    });
    return new Response(stream, {
      status: 200,
      headers: { "Content-Type": "text/event-stream" },
    });
  };

  await assert.rejects(
    callChatCompletion(
      shortConfig,
      [{ role: "user", content: "JSON" }],
      stalledFirstTokenFetcher,
      1_100,
      [],
      { stream: true, hardTimeoutMs: 5_000 },
    ),
    (error: unknown) => error instanceof LlmError && error.code === "llm_timeout",
  );
});

test("generateQuoteBuckets retries llm_timeout when retryOnTimeout is enabled (cron)", async () => {
  const config = readConfig(makeEnv());
  let calls = 0;
  const fetcher: typeof fetch = async () => {
    calls += 1;
    if (calls < 3) {
      throw new DOMException("Aborted", "AbortError");
    }
    return llmResponse(makeBuckets(5));
  };

  const result = await generateQuoteBuckets(
    config,
    getDefaultPromptConfig(),
    "2026-12-14",
    5,
    fetcher,
    Date.now() + 30_000,
    undefined,
    [],
    { stream: true, retryOnTimeout: true, maxTimeoutRetries: 2, retryDelayMs: 0 },
  );
  assert.equal(calls, 3);
  assert.equal(result.attempts, 3);
  assert.equal(result.buckets.URGENT_DDL.length, 5);
});

test("Gemini native v1beta URL uses streamGenerateContent SSE, x-goog-api-key, thought parts and thoughtSignature", async () => {
  const config = readConfig(makeEnv({
    LLM_PROVIDER: "gemini",
    LLM_BASE_URL: "https://gemini.540832606.xyz/v1beta",
    LLM_MODEL: "gemini-4-neon",
    LLM_REASONING_EFFORT: "high",
    LLM_INCLUDE_THOUGHTS: "true",
    API_KEY: "AIza-native-test-SECRET-1234",
    GEMINI_API_KEY: "AIza-native-test-SECRET-1234",
    GEMINI_PROXY_KEY: "krg_test-PROXY-SECRET-8888",
  }));
  const reasoningDeltas: string[] = [];
  const contentDeltas: string[] = [];
  const fullJson = JSON.stringify({ buckets: makeBuckets(5) });
  let calls = 0;
  let seenSecondBody: Record<string, unknown> | null = null;

  const fetcher: typeof fetch = async (input, init) => {
    calls += 1;
    const url = String(input);
    assert.equal(
      url,
      "https://gemini.540832606.xyz/v1beta/models/gemini-4-neon:streamGenerateContent?alt=sse",
    );
    const headers = new Headers(init?.headers);
    assert.equal(headers.get("x-goog-api-key"), "AIza-native-test-SECRET-1234");
    assert.equal(headers.get("x-proxy-key"), "krg_test-PROXY-SECRET-8888");
    assert.equal(headers.get("authorization"), null);
    const body = JSON.parse(String(init?.body));
    assert.equal(body.generationConfig.responseMimeType, "application/json");
    assert.deepEqual(body.generationConfig.thinkingConfig, {
      includeThoughts: true,
      thinkingLevel: "HIGH",
    });

    if (calls === 1) {
      return sseStreamResponse([
        'data: {"candidates":[{"content":{"parts":[{"text":"原生思考第一段","thought":true}]}}]}\n\n',
        'data: {"candidates":[{"content":{"parts":[{"text":"{\\"buckets\\":{\\"URGENT_DDL\\":[]}}","thoughtSignature":"native-sig-1"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":100,"candidatesTokenCount":50,"thoughtsTokenCount":40,"totalTokenCount":190}}\n\n',
      ]);
    }
    seenSecondBody = body;
    return sseStreamResponse([
      'data: {"candidates":[{"content":{"parts":[{"text":"原生修复思考","thought":true}]}}]}\n\n',
      `data: {"candidates":[{"content":{"parts":[{"text":${JSON.stringify(fullJson)}}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":120,"candidatesTokenCount":200,"thoughtsTokenCount":60,"totalTokenCount":380}}\n\n`,
    ]);
  };

  const result = await generateQuoteBuckets(
    config,
    getDefaultPromptConfig({
      provider: "gemini",
      baseUrl: "https://gemini.540832606.xyz/v1beta",
      model: "gemini-4-neon",
      reasoningEffort: "high",
      includeThoughts: true,
    }),
    "2026-12-15",
    5,
    fetcher,
    Date.now() + 30_000,
    undefined,
    [],
    {
      stream: true,
      onReasoningDelta: (delta) => reasoningDeltas.push(delta),
      onContentDelta: (delta) => contentDeltas.push(delta),
    },
  );
  assert.equal(calls, 2);
  assert.equal(reasoningDeltas.join(""), "原生思考第一段原生修复思考");
  assert.equal(result.usage?.reasoningTokens, 100);
  const contents = (seenSecondBody as { contents?: Array<{ role: string; parts: Array<Record<string, unknown>> }> } | null)?.contents ?? [];
  const modelTurn = contents.find((c) => c.role === "model");
  assert.equal(modelTurn?.parts[0]?.thoughtSignature, "native-sig-1");
});
