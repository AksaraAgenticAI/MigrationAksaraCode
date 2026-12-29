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
  const config = JSON.parse(readFileSync(path.join(gateway, "wrangler.jsonc"), "utf8"));
  const calls = [];
  const worker = new Miniflare(convertV4MiniflareOptions({
    cf: false,
    workers: [{
      name: "gateway",
      modules: true,
      script: readFileSync(path.join(bundle, "worker.js"), "utf8"),
      scriptPath: "worker.js",
      compatibilityDate: config.compatibility_date,
      compatibilityFlags: config.compatibility_flags,
      bindings: {
        ALLOWED_ORIGIN: origin,
        AKSARA_PREVIEW_ALLOWED_IP: allowedIp,
        ILMU_API_KEY: "fixture-ilmu-key"
      },
      outboundService: async request => {
        calls.push(request.url);
        assert.equal(request.url, "https://api.ilmu.ai/v1/chat/completions");
        assert.equal(request.headers.get("Authorization"), "Bearer fixture-ilmu-key");
        const {model, stream} = await request.json();
        assert.equal(stream, true);
        const frames = [
          {model, choices: [{index: 0, delta: {content: "ILMU fixture OK"}}]},
          {model, choices: [{index: 0, delta: {}, finish_reason: "stop"}],
            usage: {prompt_tokens: 30, completion_tokens: 4, total_tokens: 34}}
        ];
        const wire = frames.map(frame => "data: " + JSON.stringify(frame) + "\n\n").join("");
        return new Response(wire + "data: [DONE]\n\n", {
          headers: {"Content-Type": "text/event-stream"}
        });
      },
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

  const providerResponse = await worker.dispatchFetch(url, {
    method: "POST", headers,
    body: JSON.stringify({...payload, calculatorOnly: false, nativeIntentResolved: true, question: "Say OK."})
  });
  const providerFrames = (await providerResponse.text()).trim().split("\n").map(JSON.parse);
  const terminal = providerFrames.at(-1);
  assert.equal(terminal.type, "done", JSON.stringify({terminal, calls}));
  assert.equal(terminal.provider, "ilmu");
  assert.equal(terminal.reply, "ILMU fixture OK");
  assert.ok(providerFrames.some(frame => frame.type === "delta"));
  assert.equal(calls.length, 1);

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
