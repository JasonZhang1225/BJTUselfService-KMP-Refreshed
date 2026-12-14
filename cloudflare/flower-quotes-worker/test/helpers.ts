import type {
  Env,
  ExecutionContextLike,
  KVLike,
  QuoteBuckets,
} from "../src/types.ts";
import { BUCKET_NAMES } from "../src/types.ts";

export class FakeKV implements KVLike {
  readonly store = new Map<string, string>();

  async get(
    key: string,
    options?: { type?: "text" | "json"; cacheTtl?: number },
  ): Promise<unknown> {
    const raw = this.store.get(key);
    if (raw === undefined) return null;
    if (options?.type === "json") return JSON.parse(raw);
    return raw;
  }

  async put(key: string, value: string): Promise<void> {
    this.store.set(key, value);
  }

  async delete(key: string): Promise<void> {
    this.store.delete(key);
  }

  seed(key: string, value: string): void {
    this.store.set(key, value);
  }

  raw(key: string): string | undefined {
    return this.store.get(key);
  }
}

export interface TestEnv extends Env {
  FLOWER_KV: FakeKV;
}

export function makeEnv(overrides: Partial<Env> = {}): TestEnv {
  return {
    FLOWER_KV: new FakeKV(),
    API_KEY: "sk-test-SECRET-123456",
    ADMIN_TOKEN: "admin-test-SECRET-7890",
    LLM_BASE_URL: "https://llm.example/v1",
    LLM_MODEL: "test-model",
    QUOTES_PER_BUCKET: "8",
    LLM_TEMPERATURE: "0.8",
    LLM_JSON_MODE: "true",
    LLM_MAX_TOKENS: "3000",
    LLM_TIMEOUT_MS: "5000",
    ...overrides,
  };
}

export interface TestContext extends ExecutionContextLike {
  promises: Promise<unknown>[];
}

export function makeCtx(): TestContext {
  return {
    promises: [],
    waitUntil(promise: Promise<unknown>) {
      this.promises.push(promise);
    },
    passThroughOnException() {
      // no-op in tests
    },
  };
}

export function request(
  path: string,
  init: RequestInit = {},
): Request {
  return new Request(`https://flower.example${path}`, init);
}

export function jsonRequest(
  path: string,
  method: string,
  body: unknown,
  headers: Record<string, string> = {},
): Request {
  return request(path, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...headers,
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

export function authHeaders(env: Env): Record<string, string> {
  return { Authorization: `Bearer ${env.ADMIN_TOKEN}` };
}

export function makeBuckets(count = 1, label = "测试台词"): QuoteBuckets {
  const result = {} as QuoteBuckets;
  for (const bucket of BUCKET_NAMES) {
    result[bucket] = Array.from({ length: count }, (_, index) => {
      const suffix = `${BUCKET_NAMES.indexOf(bucket)}-${index + 1}`;
      if (bucket === "URGENT_DDL") {
        return `${label}先清 {ddlCount} 项${suffix}`;
      }
      if (bucket === "FINISHED_HEAVY_DAY") {
        return `${label}连上 {count} 节${suffix}`;
      }
      return `${label}${suffix}`;
    });
  }
  return result;
}

export function llmResponse(
  buckets: QuoteBuckets,
  usage: Record<string, number> = {
    prompt_tokens: 100,
    completion_tokens: 200,
    total_tokens: 300,
  },
): Response {
  return new Response(
    JSON.stringify({
      choices: [
        {
          message: { content: JSON.stringify({ buckets }) },
          finish_reason: "stop",
        },
      ],
      usage,
    }),
    {
      status: 200,
      headers: { "Content-Type": "application/json" },
    },
  );
}

export function llmRawResponse(
  content: string,
  usage?: Record<string, number>,
): Response {
  return new Response(
    JSON.stringify({
      choices: [
        {
          message: { content },
          finish_reason: "stop",
        },
      ],
      ...(usage ? { usage } : {}),
    }),
    {
      status: 200,
      headers: { "Content-Type": "application/json" },
    },
  );
}

export async function readJson<T = unknown>(response: Response): Promise<T> {
  return (await response.json()) as T;
}

/** Detects weather source GET requests in test fetch mocks. */
export function isWeatherRequest(input: RequestInfo | URL): boolean {
  const url =
    typeof input === "string"
      ? input
      : input instanceof URL
        ? input.toString()
        : input.url;
  return (
    url.includes("open-meteo.com") ||
    url.includes("/v7/weather/")
  );
}

export function weatherDownResponse(): Response {
  return new Response("{}", {
    status: 503,
    headers: { "Content-Type": "application/json" },
  });
}
