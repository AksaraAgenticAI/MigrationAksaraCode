const assert = require("node:assert/strict");
const {execFileSync} = require("node:child_process");
const {mkdtempSync, readFileSync, rmSync} = require("node:fs");
const os = require("node:os");
const path = require("node:path");
const test = require("node:test");
const {Miniflare, convertV4MiniflareOptions} = require("miniflare");

test("Worker runtime routes streaming chat and commits its quota ledger atomically", async t => {
  const bundle = mkdtempSync(path.join(os.tmpdir(), "aksara-worker-"));
  t.after(() => rmSync(bundle, {recursive: true, force: true}));
  const gateway = path.resolve(__dirname, "..");
  const wrangler = path.join(gateway, "node_modules/wrangler/bin/wrangler.js");
  execFileSync(process.execPath, [wrangler, "deploy", "--dry-run", "--outdir", bundle], {
    cwd: gateway,
    env: {...process.env, WRANGLER_SEND_METRICS: "false"}
  });
  const origin = "https://aksara-gateway.fixture.workers.dev";
  const allowedIp = "192.0.2.21";
  const worker = new Miniflare(convertV4MiniflareOptions({
    cf: false,
    workers: [{
      name: "gateway",
      modules: true,
      script: readFileSync(path.join(bundle, "worker.js"), "utf8"),
      scriptPath: "worker.js",
      compatibilityDate: "2026-12-17",
      compatibilityFlags: ["nodejs_compat"],
      bindings: {ALLOWED_ORIGIN: origin, AKSARA_PREVIEW_ALLOWED_IP: allowedIp},
      durableObjects: {GATEWAY_LEDGER: {className: "GatewayLedger", useSQLite: true}}
    }]
  }));
  t.after(() => worker.dispose());
  const url = origin + "/.netlify/functions/aksara-native-stream";
  const requestId = "d0e68f93-cbb4-4f21-ba3c-fc1b51d7f8fa";
  const payload = {
    nativeProtocol: 1,
    nativePlan: {purpose: "chat", task: "general", effort: "low", providers: ["ilmu"]},
    question: "kira 6 * 7",
    calculatorOnly: true,
    history: []
  };
  const headers = {
    "CF-Connecting-IP": allowedIp,
    "Content-Type": "application/json",
    Origin: origin,
    "X-Aksara-Request-Id": requestId
  };
  const denied = await worker.dispatchFetch(url, {method: "OPTIONS",
    headers: {...headers, "CF-Connecting-IP": "192.0.2.22"}});
  assert.equal(denied.status, 403);
  const response = await worker.dispatchFetch(url, {method: "POST", headers, body: JSON.stringify(payload)});
  const body = await response.text();
  assert.equal(response.status, 200, body);
  assert.equal(response.headers.get("X-Aksara-Request-Id"), requestId);
  const frames = body.trim().split("\n").map(JSON.parse);
  assert.deepEqual(frames.map(frame => frame.type), ["start", "done"]);
  assert.equal(frames[1].reply, "42");
  assert.equal(frames[1].model, "native-calculator");

  const {GATEWAY_LEDGER} = await worker.getBindings("gateway");
  const stub = GATEWAY_LEDGER.get(GATEWAY_LEDGER.idFromName("test"));
  const first = await stub.write("month/test", {spent: 10}, {onlyIfNew: true});
  assert.equal(first.modified, true);
  const concurrent = await Promise.all([12, 14].map(spent =>
    stub.write("month/test", {spent}, {onlyIfMatch: first.etag})
  ));
  assert.equal(concurrent.filter(result => result.modified).length, 1);
  assert.ok([12, 14].includes((await stub.read("month/test")).data.spent));
});
