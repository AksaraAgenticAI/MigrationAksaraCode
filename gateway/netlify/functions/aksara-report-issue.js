"use strict";

const OWNER = "AksaraAgenticAI";
const REPO = "MigrationAksaraCode";
const API = "https://api.github.com";
const ALLOWED_ORIGIN = process.env.ALLOWED_ORIGIN || "https://aksara-native-gateway.netlify.app";
const CATEGORIES = new Set(["bug", "feature", "ui", "other"]);
const LABELS = ["user-report"];

function headers() {
  return {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "Access-Control-Allow-Origin": ALLOWED_ORIGIN,
    "Vary": "Origin",
    "Access-Control-Allow-Headers": "Content-Type, Origin",
    "Access-Control-Allow-Methods": "POST, OPTIONS"
  };
}
function response(statusCode, payload) {
  return { statusCode, headers: headers(), body: JSON.stringify(payload) };
}
function redact(value) {
  return String(value || "")
    .replace(/\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9_-]{16,}|AIza[0-9A-Za-z_-]{20,})\b/g, "[REDACTED_SECRET]")
    .replace(/\bBearer\s+[A-Za-z0-9._~+\/-]+=*/gi, "Bearer [REDACTED]")
    .replace(/\b(?:api[_-]?key|access[_-]?token|secret)\s*[:=]\s*[^\s,;]+/gi, "[REDACTED_SECRET]")
    .replace(/[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}/gi, "[REDACTED_EMAIL]")
    .replace(/(?:\+?\d[\d ()-]{7,}\d)/g, "[REDACTED_PHONE]")
    .replace(/<[^>]*>/g, " ")
    .replace(/!\[[^\]]*\]\([^)]*\)/g, "[image omitted]")
    .replace(/\[([^\]]+)\]\((?:https?:\/\/)[^)]*\)/gi, "$1")
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, " ")
    .trim();
}
function cleanText(value, max) {
  if (typeof value !== "string") return "";
  return redact(value).slice(0, max).trim();
}
function safeDiagnostics(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) return "";
  const fields = [
    ["App version", input.appVersion, 40],
    ["Android version", input.androidVersion, 30],
    ["Device model", input.deviceModel, 80],
    ["Build commit", input.buildCommit, 12],
    ["Backend status", input.backendStatus, 80]
  ];
  return fields.map(([label, value, max]) => {
    const clean = cleanText(value, max);
    return clean ? `- ${label}: ${clean}` : "";
  }).filter(Boolean).join("\n");
}
async function github(path, token, options = {}) {
  const res = await fetch(API + path, {
    ...options,
    headers: {
      "Accept": "application/vnd.github+json",
      "Authorization": "Bearer " + token,
      "X-GitHub-Api-Version": "2022-11-28",
      "Content-Type": "application/json",
      ...(options.headers || {})
    },
    signal: AbortSignal.timeout(12000)
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const error = new Error("GitHub API request failed");
    error.status = res.status;
    throw error;
  }
  return data;
}
async function ensureLabel(name, token) {
  const encoded = encodeURIComponent(name);
  try {
    await github(`/repos/${OWNER}/${REPO}/labels/${encoded}`, token);
  } catch (error) {
    if (error.status !== 404) throw error;
    await github(`/repos/${OWNER}/${REPO}/labels`, token, {
      method: "POST",
      body: JSON.stringify({
        name,
        color: name === "user-report" ? "BFA15A" : "6E7781",
        description: name === "user-report" ? "Submitted from the Aksara app" : "Category for Aksara user reports"
      })
    });
  }
}
function validate(req) {
  if (!req || typeof req !== "object" || Array.isArray(req)) return { error: "Format laporan tidak sah." };
  if (req.publicDisclosureConfirmed !== true) return { error: "Pengesahan laporan awam diperlukan." };
  const category = CATEGORIES.has(req.category) ? req.category : "other";
  const title = cleanText(req.title, 120);
  const description = cleanText(req.description, 4000);
  if (title.length < 8 || description.length < 20) return { error: "Tajuk atau penerangan terlalu pendek." };
  const appVersion = cleanText(req.appVersion, 40);
  const diagnostics = req.includeDiagnostics === true ? safeDiagnostics(req.diagnostics) : "";
  const categoryLabel = category === "feature" ? "feature-request" : category === "ui" ? "ui" : category;
  const issueTitle = `[Aksara] ${title}`.slice(0, 180);
  const body = [
    "## Laporan daripada aplikasi Aksara",
    "",
    `**Kategori:** ${category}`,
    appVersion ? `**Versi aplikasi:** ${appVersion}` : "",
    "",
    "## Penerangan",
    "",
    description,
    diagnostics ? "\n## Diagnostik (dipilih pengguna)\n\n" + diagnostics : "",
    "",
    "---",
    "_Laporan ini dihantar secara sukarela melalui Aksara. Kandungan chat, sejarah perbualan, token dan maklumat akaun tidak dilampirkan._"
  ].filter(Boolean).join("\n");
  return { issueTitle, body, labels: [...LABELS, categoryLabel] };
}
exports.handler = async event => {
  const origin = event.headers?.origin || event.headers?.Origin;
  if (origin && origin !== ALLOWED_ORIGIN) return response(403, { error: "Origin tidak dibenarkan." });
  if (event.httpMethod === "OPTIONS") return { statusCode: 204, headers: headers(), body: "" };
  if (event.httpMethod !== "POST") return response(405, { error: "POST sahaja." });
  if (Buffer.byteLength(event.body || "", "utf8") > 12000) return response(413, { error: "Laporan melebihi had." });
  let req;
  try { req = JSON.parse(event.body || "{}"); } catch { return response(400, { error: "JSON tidak sah." }); }
  const report = validate(req);
  if (report.error) return response(400, { error: report.error });
  const token = process.env.AKSARA_GITHUB_ISSUES_TOKEN;
  if (!token) return response(503, { error: "Pelaporan belum dikonfigurasi pada backend." });
  try {
    for (const label of report.labels) await ensureLabel(label, token);
    const issue = await github(`/repos/${OWNER}/${REPO}/issues`, token, {
      method: "POST",
      body: JSON.stringify({ title: report.issueTitle, body: report.body, labels: report.labels })
    });
    return response(201, { success: true, number: issue.number, url: issue.html_url });
  } catch (error) {
    const status = error.status === 403 || error.status === 404 ? 502 : error.status === 422 ? 409 : 502;
    return response(status, { error: "GitHub tidak dapat menerima laporan sekarang. Cuba lagi kemudian." });
  }
};
exports.validate = validate;
exports.redact = redact;
exports.safeDiagnostics = safeDiagnostics;
exports.config = {
  path: "/.netlify/functions/aksara-report-issue",
  rateLimit: { windowLimit: 3, windowSize: 3600, aggregateBy: ["ip"] }
};
