/**
 * Typed errors that map cleanly to HTTP responses.
 *
 * `message` is safe to show to an operator. Provider responses and raw model
 * output must be sanitized before they are attached as `details`.
 */
export class HttpError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details?: unknown;

  constructor(
    status: number,
    code: string,
    message: string,
    details?: unknown,
  ) {
    super(message);
    this.name = "HttpError";
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export class ValidationError extends HttpError {
  constructor(message: string, details?: unknown) {
    super(400, "validation_error", message, details);
    this.name = "ValidationError";
  }
}

export class UnauthorizedError extends HttpError {
  constructor(message = "管理口令无效") {
    super(401, "unauthorized", message);
    this.name = "UnauthorizedError";
  }
}

export class ConfigError extends HttpError {
  constructor(message: string) {
    super(503, "service_not_configured", message);
    this.name = "ConfigError";
  }
}

export class StoredDataError extends HttpError {
  constructor(message: string, details?: unknown) {
    super(503, "stored_data_invalid", message, details);
    this.name = "StoredDataError";
  }
}

export class LlmError extends HttpError {
  constructor(
    status: number,
    message: string,
    details?: unknown,
    code = "llm_failed",
  ) {
    super(status, code, message, details);
    this.name = "LlmError";
  }
}

export class PayloadTooLargeError extends HttpError {
  constructor(maxBytes: number) {
    super(413, "payload_too_large", `请求体超过 ${maxBytes} 字节上限`);
    this.name = "PayloadTooLargeError";
  }
}
