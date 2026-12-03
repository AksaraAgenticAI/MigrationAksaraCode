"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const { handler, validate, redact } = require("../netlify/functions/aksara-report-issue.js");

test("requires explicit public disclosure confirmation", () => {
  assert.match(validate({ title: "Aksara issue", description: "A sufficiently long report description." }).error, /awam/);
});
test("validates fields and strips secrets, emails, phone numbers and markup", () => {
  const report = validate({
    publicDisclosureConfirmed: true, category: "bug",
    title: "Crash selepas buka settings",
    description: "App crash selepas tekan settings. Key: api_key=abc123. Hubungi me@test.com atau 60123456789 <script>x</script>",
    includeDiagnostics: true,
    diagnostics: { appVersion: "1.2.3", deviceModel: "Pixel", chatHistory: "private conversation", apiKey: "secret" }
  });
  assert.ok(report.issueTitle);
  assert.match(report.body, /\[REDACTED_SECRET\]/);
  assert.match(report.body, /\[REDACTED_EMAIL\]/);
  assert.match(report.body, /\[REDACTED_PHONE\]/);
  assert.doesNotMatch(report.body, /private conversation|secret|<script>/);
  assert.deepEqual(report.labels, ["user-report", "bug"]);
});
test("never includes diagnostics unless separately opted in", () => {
  const report = validate({
    publicDisclosureConfirmed: true, category: "other",
    title: "Something is not working",
    description: "This is a long enough report description for validation.",
    diagnostics: { deviceModel: "Hidden model" }
  });
  assert.doesNotMatch(report.body, /Hidden model/);
});
test("redactor masks common provider and GitHub credentials", () => {
  const value = redact("github_pat_abcdefghijklmnopqrstuvwxyz1234567890 Bearer abc.def api_key=supersecret");
  assert.match(value, /REDACTED/);
  assert.doesNotMatch(value, /abcdefghijklmnopqrstuvwxyz1234567890|supersecret/);
});
test("handler rejects requests without confirmation before contacting GitHub", async () => {
  const result = await handler({ httpMethod: "POST", headers: {}, body: JSON.stringify({ title: "Aksara issue", description: "A sufficiently long report description." }) });
  assert.equal(result.statusCode, 400);
});
