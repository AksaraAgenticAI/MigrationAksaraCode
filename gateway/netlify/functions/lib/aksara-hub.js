"use strict";

const ALLOWED_ORIGIN = process.env.ALLOWED_ORIGIN || "https://aksara-native-gateway.netlify.app";
const CAPABILITIES = Object.freeze([
  "FULL_PLAYBACK", "PREVIEW_ONLY", "METADATA_ONLY",
  "RADIO_STREAM", "LOCAL_FILE", "UNAVAILABLE"
]);

function headers(extra = {}) {
  return {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "Access-Control-Allow-Origin": ALLOWED_ORIGIN,
    "Access-Control-Allow-Methods": "GET, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Origin",
    "Vary": "Origin",
    "X-Content-Type-Options": "nosniff",
    ...extra
  };
}

function response(statusCode, payload, extraHeaders = {}) {
  return { statusCode, headers: headers(extraHeaders), body: payload == null ? "" : JSON.stringify(payload) };
}

function guard(event) {
  const origin = event.headers?.origin || event.headers?.Origin;
  if (origin && origin !== ALLOWED_ORIGIN) return response(403, { error: "ORIGIN_NOT_ALLOWED" });
  if (event.httpMethod === "OPTIONS") return { statusCode: 204, headers: headers(), body: "" };
  if (event.httpMethod !== "GET") return response(405, { error: "METHOD_NOT_ALLOWED" }, { Allow: "GET, OPTIONS" });
  if (process.env.AKSARA_HUB_API_ENABLED === "false") return response(503, { error: "SERVICE_DISABLED" });
  return null;
}

function query(event, key, fallback = "") {
  const value = event.queryStringParameters?.[key];
  return typeof value === "string" ? value.trim() : fallback;
}

function boundedText(value, min = 1, max = 120) {
  return typeof value === "string" && value.trim().length >= min && value.trim().length <= max;
}

function safeUrl(value, protocols = ["https:"]) {
  try {
    const url = new URL(value);
    if (!protocols.includes(url.protocol) || url.username || url.password) return null;
    if (url.hostname === "localhost" || url.hostname.endsWith(".localhost") ||
        url.hostname === "127.0.0.1" || url.hostname === "::1" ||
        /^10\./.test(url.hostname) || /^192\.168\./.test(url.hostname) ||
        /^169\.254\./.test(url.hostname) || /^172\.(1[6-9]|2\d|3[01])\./.test(url.hostname)) return null;
    return url.toString();
  } catch {
    return null;
  }
}

async function fetchJson(url, options = {}) {
  const response = await fetch(url, {
    method: "GET",
    redirect: "follow",
    signal: AbortSignal.timeout(options.timeoutMs || 9000),
    headers: {
      Accept: "application/json",
      "User-Agent": process.env.MUSICBRAINZ_USER_AGENT || "AksaraHub/1.0 (Android native media client)",
      ...(options.headers || {})
    }
  });
  if (!response.ok) {
    const error = new Error("UPSTREAM_HTTP_" + response.status);
    error.status = response.status;
    throw error;
  }
  return response.json();
}

function errorPayload(source) {
  return { ok: false, source, capability: "UNAVAILABLE", error: "PROVIDER_UNAVAILABLE", retryable: true };
}

function safeLimit(value, fallback = 20, max = 30) {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? Math.min(max, Math.max(1, Math.floor(parsed))) : fallback;
}

function isMbid(value) {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}

function config(path, windowLimit = 60) {
  return {
    path: "/.netlify/functions/" + path,
    rateLimit: { windowLimit, windowSize: 60, aggregateBy: ["ip"] }
  };
}

module.exports = {
  ALLOWED_ORIGIN, CAPABILITIES, headers, response, guard, query,
  boundedText, safeUrl, fetchJson, errorPayload, safeLimit, isMbid, config
};
