// Counterproof contest demo proxy.
//
// Accepts Gemini `generateContent` calls from the app, authenticates them with a
// shared demo token, rate-limits per IP and globally, bounds the request size and
// output budget, then relays to Google with the server-held key and a forced model.
// Errors use the Google RPC JSON shape so the app's existing error handling applies.

const MAX_BODY_BYTES = 128 * 1024;
const MAX_OUTPUT_TOKENS = 8192;
const MAX_CONTENTS = 64;
const PATH_RE = /^\/v1(?:beta)?\/models\/[^/]+:generateContent$/;

const UPSTREAM_BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
const RETRY_DELAY = "30s";
const BUDGET_RE = /billing|credit|budget|prepa(?:y|id)/i;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (url.pathname === "/health") {
      if (request.method !== "GET") return rpcError(405, "INVALID_ARGUMENT", "Method not allowed.");
      return json(200, { ok: env.DEMO_ENABLED === "true", model: env.FORCED_MODEL });
    }

    if (!PATH_RE.test(url.pathname)) return rpcError(404, "NOT_FOUND", "Unknown endpoint.");
    if (request.method !== "POST") return rpcError(405, "INVALID_ARGUMENT", "Method not allowed.");

    // Kill switch: manual flag or past the sunset date. An unparseable date fails closed.
    const sunset = Date.parse(env.SUNSET_ISO ?? "");
    if (env.DEMO_ENABLED !== "true" || Number.isNaN(sunset) || Date.now() >= sunset) {
      return budgetExhausted();
    }

    // Auth: the app sends the shared demo token where a Gemini key would go.
    const presented = request.headers.get("x-goog-api-key") ?? url.searchParams.get("key") ?? "";
    if (!env.DEMO_CLIENT_TOKEN || !(await tokensMatch(presented, env.DEMO_CLIENT_TOKEN))) {
      return rpcError(401, "UNAUTHENTICATED", "Demo token missing or invalid.", [errorInfo("DEMO_UNAUTHENTICATED")]);
    }

    // Rate limits: per client IP and for the whole demo.
    const ip = request.headers.get("CF-Connecting-IP") ?? "unknown";
    const [ipResult, globalResult] = await Promise.all([
      env.IP_LIMITER.limit({ key: ip }),
      env.GLOBAL_LIMITER.limit({ key: "global" }),
    ]);
    if (!ipResult.success || !globalResult.success) return rateLimited();

    // Body: bounded size, valid JSON, bounded conversation, clamped output budget.
    const declared = Number(request.headers.get("content-length") ?? "0");
    if (declared > MAX_BODY_BYTES) return tooLarge();
    const raw = await readCapped(request, MAX_BODY_BYTES);
    if (raw === null) return tooLarge();

    let body;
    try {
      body = JSON.parse(raw);
    } catch {
      return rpcError(400, "INVALID_ARGUMENT", "Request body is not valid JSON.");
    }
    if (body === null || typeof body !== "object" || Array.isArray(body)) {
      return rpcError(400, "INVALID_ARGUMENT", "Request body must be a JSON object.");
    }
    if (!Array.isArray(body.contents) || body.contents.length === 0 || body.contents.length > MAX_CONTENTS) {
      return rpcError(400, "INVALID_ARGUMENT", `contents must hold 1 to ${MAX_CONTENTS} entries.`);
    }

    const config =
      body.generationConfig && typeof body.generationConfig === "object" && !Array.isArray(body.generationConfig)
        ? body.generationConfig
        : {};
    const requested = Number(config.maxOutputTokens);
    config.maxOutputTokens =
      Number.isFinite(requested) && requested > 0 ? Math.min(Math.floor(requested), MAX_OUTPUT_TOKENS) : MAX_OUTPUT_TOKENS;
    body.generationConfig = config;

    if (!env.GEMINI_API_KEY) {
      console.error("contest-proxy: GEMINI_API_KEY is not configured");
      return rpcError(503, "UNAVAILABLE", "Demo server is not configured.");
    }

    // Forward with the server key and the forced model, whatever model the client asked for.
    let upstream;
    try {
      upstream = await fetch(`${UPSTREAM_BASE}${encodeURIComponent(env.FORCED_MODEL)}:generateContent`, {
        method: "POST",
        headers: { "content-type": "application/json", "x-goog-api-key": env.GEMINI_API_KEY },
        body: JSON.stringify(body),
      });
    } catch (err) {
      console.error(`contest-proxy: upstream fetch failed: ${err && err.message}`);
      return rpcError(502, "UNAVAILABLE", "Upstream model service unreachable.");
    }

    const contentType = upstream.headers.get("content-type") ?? "application/json";
    if (upstream.status === 200) {
      return new Response(upstream.body, { status: 200, headers: { "content-type": contentType } });
    }

    const text = await upstream.text();
    console.error(`contest-proxy: upstream ${upstream.status}: ${text.slice(0, 2000)}`);

    if (upstream.status === 402 || (upstream.status === 429 && BUDGET_RE.test(text))) return budgetExhausted();
    if (upstream.status === 429) return rateLimited();

    // 403 and everything else pass through unmasked so real failures stay visible.
    return new Response(text, { status: upstream.status, headers: { "content-type": contentType } });
  },
};

// region Responses

function json(status, payload, extraHeaders = {}) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...extraHeaders },
  });
}

function rpcError(code, status, message, details = [], extraHeaders = {}) {
  const error = { code, message, status };
  if (details.length > 0) error.details = details;
  return json(code, { error }, extraHeaders);
}

function errorInfo(reason) {
  return { "@type": "type.googleapis.com/google.rpc.ErrorInfo", reason, domain: "counterproof.dev" };
}

function budgetExhausted() {
  return rpcError(
    402,
    "FAILED_PRECONDITION",
    "DEMO_BUDGET_EXHAUSTED: the shared contest demo is offline. Add your own Gemini key in Settings.",
    [errorInfo("DEMO_BUDGET_EXHAUSTED")],
  );
}

function rateLimited() {
  return rpcError(
    429,
    "RESOURCE_EXHAUSTED",
    "DEMO_RATE_LIMITED: the shared contest demo is busy. Retry in 30s.",
    [errorInfo("DEMO_RATE_LIMITED"), { "@type": "type.googleapis.com/google.rpc.RetryInfo", retryDelay: RETRY_DELAY }],
    { "retry-after": "30" },
  );
}

function tooLarge() {
  return rpcError(413, "INVALID_ARGUMENT", `Request body exceeds ${MAX_BODY_BYTES} bytes.`);
}

// endregion

// region Helpers

/** Reads the body as text, or returns null as soon as it grows past `limit` bytes. */
async function readCapped(request, limit) {
  if (!request.body) return "";
  const reader = request.body.getReader();
  const chunks = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > limit) {
      await reader.cancel();
      return null;
    }
    chunks.push(value);
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return new TextDecoder().decode(bytes);
}

/** Compares SHA-256 digests in constant time, so neither token length nor content leaks through timing. */
async function tokensMatch(a, b) {
  const enc = new TextEncoder();
  const [da, db] = await Promise.all([
    crypto.subtle.digest("SHA-256", enc.encode(a)),
    crypto.subtle.digest("SHA-256", enc.encode(b)),
  ]);
  return crypto.subtle.timingSafeEqual(da, db);
}

// endregion
