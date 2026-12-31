"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const {execFileSync} = require("node:child_process");
const {plan} = require("./forge.cjs");
const {reader} = require("./adaptive.cjs");
const names = "recon architect design build backend test diff entrepreneur brand launch deploy".split(" ");
const pathFor = name => ".agents/skills/replica-" + name + "/SKILL.md";
const parity = "python3 -B -m unittest discover -s forge/replica/tests";

test("Replica inventory, guide and exact routes agree", () => {
  const files = reader();
  const guide = files.read("forge/replica/README.md").toString();
  const paths = names.map(pathFor);
  const listed = [...guide.matchAll(/\(\.\.\/\.\.\/(\.agents\/skills\/replica-[a-z-]+\/SKILL\.md)\)/g)];
  assert.deepEqual(listed.map(m => m[1]).sort(), [...paths].sort());
  for (const name of names) {
    const p = pathFor(name);
    const body = files.read(p).toString();
    assert.ok(body.startsWith("---\nname: replica-" + name + "\ndescription: "), p);
    const result = plan([p]);
    assert.deepEqual(result.unmatched, []);
    assert.ok(!result.authority.includes(p));
    assert.ok(result.relevant.includes(p));
    assert.ok(result.changedContracts.includes(p));
    assert.ok(result.sources.some(s => s.path===p && /^[a-f0-9]{64}$/.test(s.sha256)));
    assert.ok(result.relevant.includes("forge/replica/README.md"));
    const ids = result.skills.map(s => s.id);
    for (const id of ["validation", "research-product"]) assert.ok(ids.includes(id), p);
    if (["architect", "backend", "deploy"].includes(name)) assert.ok(ids.includes("runtime-security"));
    if (name === "backend") assert.ok(ids.includes("intelligence"));
    assert.equal(ids.includes("ui-device"), name === "design");
    assert.ok(result.verification.includes(parity));
    assert.ok(result.verification.includes("node --test tests/documentation.test.cjs"));
  }
});

test("Documentation stays bounded and unknown scope keeps its fallback", () => {
  const docs = plan(["README.md", "THIRD_PARTY_NOTICES.md"]);
  assert.deepEqual(docs.unmatched, []);
  assert.ok(!docs.verification.includes(parity));
  const missing = pathFor("unregistered");
  const mixed = plan([pathFor("diff"), missing]);
  assert.deepEqual(mixed.unmatched, [missing]);
  assert.ok(mixed.skills.some(s => s.id === "root-audit"));
  assert.ok(plan(["forge/replica/replica-diff/parity.py"]).verification.includes(parity));
});

test("Upstream parity fixtures and CLI", () => {
  execFileSync("python3", ["-B", "-m", "unittest", "discover", "-s", "replica/tests"],
    {cwd: __dirname, stdio: "inherit"});
});
