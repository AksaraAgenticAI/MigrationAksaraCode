"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { handler, validate, redact } = require("../netlify/functions/aksara-report-issue.js");

test("requires explicit public disclosure confirmation", () => {
  assert.match(validate({ title: "Aksara issue", description: "A sufficiently long report description." }).error, /awam/);
});
test("validates user message and strips secrets, emails, phone numbers and markup", () => {
  const report = validate({
    publicDisclosureConfirmed: true, category: "bug",
    title: "Crash selepas buka settings",
    description: "App crash selepas tekan settings. Key: api_key=abc123. Hubungi me@test.com atau 60123456789 <script>x</script>",
    appVersion: "1.2.3",
    diagnostics: { deviceModel: "Do not include", chatHistory: "private conversation", apiKey: "secret" }
  });
  assert.ok(report.issueTitle);
  assert.match(report.body, /\[REDACTED_SECRET\]/);
  assert.match(report.body, /\[REDACTED_EMAIL\]/);
  assert.match(report.body, /\[REDACTED_PHONE\]/);
  assert.doesNotMatch(report.body, /Do not include|private conversation|secret|1\.2\.3|<script>/);
  assert.deepEqual(report.labels, ["user-report", "bug"]);
});
test("redactor masks common provider and GitHub credentials", () => {
  const value = redact("github_pat_abcdefghijklmnopqrstuvwxyz1234567890 Bearer abc.def api_key=supersecret");
  assert.match(value, /REDACTED/);
  assert.doesNotMatch(value, /abcdefghijklmnopqrstuvwxyz1234567890|supersecret/);
});
test("a public report notifies nobody by name", () => {
  const report = validate({ publicDisclosureConfirmed: true, title: "Please ask @octocat now", description: "Ping @some-team/security and (@another) about this please." });
  assert.doesNotMatch(report.issueTitle + report.body, /@[A-Za-z0-9]/);
  assert.match(report.body, /some-team\/security/);
});
test("handler rejects requests without confirmation before contacting GitHub", async () => {
  const result = await handler({ httpMethod: "POST", headers: {}, body: JSON.stringify({ title: "Aksara issue", description: "A sufficiently long report description." }) });
  assert.equal(result.statusCode, 400);
});
test("one address can publish three reports an hour, through the deployed entrypoint", async () => {
  const { default: entry } = await import("../entrypoints/aksara-report-issue.mjs");
  const before = global.fetch, token = process.env.AKSARA_GITHUB_ISSUES_TOKEN;
  process.env.AKSARA_GITHUB_ISSUES_TOKEN = "test-only";
  let issues = 0;
  global.fetch = async url => { if (url.endsWith("/issues")) issues++; return { ok: true, json: async () => ({ number: 1, html_url: "https://github.test/1" }) }; };
  const send = ip => entry(new Request("https://gateway.test/.netlify/functions/aksara-report-issue", { method: "POST",
    body: JSON.stringify({ publicDisclosureConfirmed: true, category: "bug", title: "Aksara issue", description: "A sufficiently long report description." }) }), { ip });
  try {
    const statuses = [];
    for (let i = 0; i < 4; i++) statuses.push((await send("192.0.2.1")).status);
    assert.deepEqual(statuses, [201, 201, 201, 429]);
    assert.equal(issues, 3);
    assert.equal((await send("192.0.2.2")).status, 201);
    const preflight = await entry(new Request("https://gateway.test/", { method: "OPTIONS" }), { ip: "192.0.2.3" });
    assert.equal(preflight.status, 204);
  } finally {
    global.fetch = before;
    if (token === undefined) delete process.env.AKSARA_GITHUB_ISSUES_TOKEN; else process.env.AKSARA_GITHUB_ISSUES_TOKEN = token;
  }
});
test("a platform rate limit is only written where Netlify reads it", () => {
  const root = path.join(__dirname, "..");
  for (const dir of ["entrypoints", "netlify/functions", "netlify/functions/lib"]) for (const name of fs.readdirSync(path.join(root, dir))) {
    if (!/\.m?js$/.test(name)) continue;
    const source = fs.readFileSync(path.join(root, dir, name), "utf8");
    if (!/rateLimit\s*:/.test(source)) continue;
    assert.equal(dir, "entrypoints", name);
    assert.match(source, /^export default /m, name);
    assert.match(source, /^export const config=\{rateLimit:/m, name);
    assert.ok(Number(source.match(/windowSize:(\d+)/)[1]) <= 180, name);
  }
});
test("SEC-05 report issue requires verified installation when auth is configured", async () => {
  const Auth = require("../netlify/functions/lib/aksara-auth.js");
  const before = global.fetch;
  const saved = { token: process.env.AKSARA_GITHUB_ISSUES_TOKEN, secret: process.env.AKSARA_AUTH_SECRET, mode: process.env.AKSARA_AUTH_MODE };
  process.env.AKSARA_GITHUB_ISSUES_TOKEN = "fixture";
  process.env.AKSARA_AUTH_SECRET = "fixture-installation-secret-at-least-32-bytes";
  process.env.AKSARA_AUTH_MODE = "observe";
  let fetches = 0;
  global.fetch = async () => { fetches++; return { ok: true, json: async () => ({ number: 7, html_url: "https://github.test/7" }) }; };
  const body = JSON.stringify({ publicDisclosureConfirmed: true, category: "bug", title: "Aksara issue", description: "A sufficiently long report description." });
  try {
    const denied = await handler({ httpMethod: "POST", headers: { "x-nf-client-connection-ip": "192.0.2.9" }, body });
    assert.equal(denied.statusCode, 401);
    assert.equal(fetches, 0);
    const issued = Auth.mint(process.env);
    const allowed = await handler({ httpMethod: "POST", headers: { "x-nf-client-connection-ip": "192.0.2.9", "x-aksara-installation": issued.token }, body });
    assert.equal(allowed.statusCode, 201);
    assert.ok(fetches > 0);
  } finally {
    global.fetch = before;
    for (const [k, v] of [["AKSARA_GITHUB_ISSUES_TOKEN", saved.token], ["AKSARA_AUTH_SECRET", saved.secret], ["AKSARA_AUTH_MODE", saved.mode]])
      if (v === undefined) delete process.env[k]; else process.env[k] = v;
  }
});
