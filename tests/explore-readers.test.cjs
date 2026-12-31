"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const {execFileSync} = require("node:child_process");
const intent = require("../gateway/netlify/functions/aksara-native-intent");
const readers = require("../gateway/netlify/functions/lib/explore-readers.json");

test("Android and gateway expose the same complete Explore read vocabulary", () => {
  execFileSync(process.execPath, [require.resolve("../scripts/sync-explore-readers.cjs"), "--check"]);
  const schema = intent.unifiedDeclaration(["explore.read"]).parameters.properties;
  assert.equal(Object.keys(readers).length, 22);
  assert.deepEqual(schema.module.enum, Object.keys(readers));
  assert.match(readers.editor, /metadata only/);
  assert.match(readers.today, /cached/);
  for (const id of Object.keys(readers)) {
    const request = {action:"explore.read", module:id, prompt:""};
    assert.equal(intent.parse(JSON.stringify(request), "list")?.module, id);
  }
});

test("registry discovery cannot authorize reading or invent unintegrated readers", () => {
  const properties = intent.unifiedDeclaration(["system.registry"]).parameters.properties;
  assert.equal(properties.module, undefined);
  for (const module of ["office", "world", "learning", "video", "../private", "constructor", "__proto__"]) {
    assert.notEqual(intent.parse(JSON.stringify({action:"explore.read",module,prompt:""}), "list")?.action,"explore.read");
  }
});
