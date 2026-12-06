"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");

const catalog = require("../netlify/functions/aksara-hub-catalog");
const playback = require("../netlify/functions/aksara-hub-playback");
const radio = require("../netlify/functions/aksara-hub-radio");
const artwork = require("../netlify/functions/aksara-hub-artwork");
const discovery = require("../netlify/functions/aksara-hub-discovery");
const health = require("../netlify/functions/aksara-hub-health");
const H = require("../netlify/functions/lib/aksara-hub");

const event = (path, query = {}, method = "GET", origin) => ({
  path: "/.netlify/functions/" + path,
  httpMethod: method,
  headers: origin ? { origin } : {},
  queryStringParameters: query
});
const body = result => JSON.parse(result.body);
const originalFetch = global.fetch;
const originalJamendo = process.env.JAMENDO_CLIENT_ID;

test.after(() => {
  global.fetch = originalFetch;
  if (originalJamendo === undefined) delete process.env.JAMENDO_CLIENT_ID;
  else process.env.JAMENDO_CLIENT_ID = originalJamendo;
});

test("shared URL guard accepts provider HTTPS and rejects private/local targets", () => {
  assert.equal(H.safeUrl("https://cdn.example.org/audio.mp3"), "https://cdn.example.org/audio.mp3");
  assert.equal(H.safeUrl("http://cdn.example.org/audio.mp3"), null);
  assert.equal(H.safeUrl("https://127.0.0.1/audio.mp3"), null);
  assert.equal(H.safeUrl("https://user:pass@example.org/audio.mp3"), null);
});

test("catalog validates query and source allowlist before upstream requests", async () => {
  assert.equal((await catalog.handler(event("aksara-hub-catalog"))).statusCode, 400);
  assert.equal(body(await catalog.handler(event("aksara-hub-catalog", { q: "a" }))).error, "QUERY_REQUIRED");
  const invalid = await catalog.handler(event("aksara-hub-catalog", { q: "jazz", sources: "arbitrary" }));
  assert.equal(invalid.statusCode, 400);
  assert.equal(invalid.body.includes("UNSUPPORTED_SOURCE"), true);
});

test("Jamendo stream remains playable when download permission is false", () => {
  const result = playback.jamendoResolver({
    id: 12,
    audio: "https://prod-1.storage.jamendo.com/?trackid=12",
    audiodownload: "",
    audiodownload_allowed: false,
    license_ccurl: "http://creativecommons.org/licenses/by/4.0/"
  });
  assert.equal(result.capability, "FULL_PLAYBACK");
  assert.equal(result.downloadAllowed, false);
  assert.match(result.licenseUrl, /^https:\/\//);
  assert.equal(result.proxy, false);
});

test("Jamendo catalog labels stream capability independently from download permission", async () => {
  process.env.JAMENDO_CLIENT_ID = "test-client-id";
  global.fetch = async () => new Response(JSON.stringify({
    results: [{
      id: "12", name: "Quiet Night", artist_name: "Example Artist", duration: 180,
      audio: "https://prod-1.storage.jamendo.com/track.mp3",
      audiodownload: "", audiodownload_allowed: false,
      license_ccurl: "http://creativecommons.org/licenses/by/4.0/"
    }]
  }), { status: 200, headers: { "content-type": "application/json" } });
  const result = await catalog.handler(event("aksara-hub-catalog", { q: "quiet night", sources: "jamendo" }));
  assert.equal(result.statusCode, 200);
  assert.equal(body(result).results[0].capability, "FULL_PLAYBACK");
  assert.equal(body(result).results[0].downloadAllowed, false);
});

test("Audius playback returns a provider redirect and never proxies audio bytes", async () => {
  global.fetch = async () => new Response(null, {
    status: 302,
    headers: { location: "https://content.audius.co/track/stream.mp3" }
  });
  const result = await playback.handler(event("aksara-hub-playback", { provider: "audius", id: "track_123" }));
  assert.equal(result.statusCode, 200);
  assert.equal(body(result).capability, "FULL_PLAYBACK");
  assert.equal(body(result).delivery, "DIRECT_PROVIDER_STREAM");
  assert.equal(body(result).proxy, false);
});

test("Internet Archive blocks playback unless explicit supported license and audio file exist", async () => {
  global.fetch = async () => new Response(JSON.stringify({
    metadata: { title: "Unclear rights", licenseurl: "" },
    files: [{ name: "track.mp3", format: "VBR MP3", private: false }]
  }), { status: 200, headers: { "content-type": "application/json" } });
  const blocked = await playback.handler(event("aksara-hub-playback", { provider: "internet-archive", id: "sample_item" }));
  assert.equal(blocked.statusCode, 404);
  assert.equal(body(blocked).reason, "RIGHTS_NOT_VERIFIABLE");
});

test("Internet Archive resolves direct audio only for explicit approved license", async () => {
  global.fetch = async () => new Response(JSON.stringify({
    metadata: {
      title: "Public domain recording",
      creator: "Archive artist",
      licenseurl: "https://creativecommons.org/publicdomain/mark/1.0/"
    },
    files: [
      { name: "metadata.xml", format: "Metadata", private: false },
      { name: "recording.mp3", format: "VBR MP3", private: false, size: "1200000" }
    ]
  }), { status: 200, headers: { "content-type": "application/json" } });
  const result = await playback.handler(event("aksara-hub-playback", { provider: "internet-archive", id: "sample_item" }));
  assert.equal(result.statusCode, 200);
  assert.equal(body(result).capability, "FULL_PLAYBACK");
  assert.match(body(result).url, /^https:\/\/archive\.org\/download\/sample_item\/recording\.mp3$/);
  assert.equal(body(result).proxy, false);
});

test("Internet Archive rejects non-commercial licenses for an app with unknown commercial status", () => {
  assert.equal(playback.allowedArchiveLicense("https://creativecommons.org/licenses/by-nc/4.0/"), null);
  assert.ok(playback.allowedArchiveLicense("https://creativecommons.org/licenses/by/4.0/"));
  assert.ok(playback.allowedArchiveLicense("https://creativecommons.org/licenses/by-sa/4.0/"));
});

test("Radio Browser reports stream security without silently dropping HTTP stations", async () => {
  global.fetch = async () => new Response(JSON.stringify([{
    stationuuid: "station-1", name: "Community Radio", url_resolved: "http://radio.example.org/live",
    codec: "MP3", bitrate: 128, country: "Malaysia", countrycode: "MY"
  }]), { status: 200, headers: { "content-type": "application/json" } });
  const result = await radio.handler(event("aksara-hub-radio", { q: "community" }));
  assert.equal(result.statusCode, 200);
  assert.equal(body(result).results[0].capability, "RADIO_STREAM");
  assert.equal(body(result).results[0].secure, false);
});

test("Cover Art Archive requires a valid release MBID", async () => {
  const result = await artwork.handler(event("aksara-hub-artwork", { mbid: "not-an-mbid" }));
  assert.equal(result.statusCode, 400);
  assert.equal(body(result).error, "VALID_RELEASE_MBID_REQUIRED");
});

test("ListenBrainz discovery returns recommendation IDs only, never playable audio", async () => {
  global.fetch = async () => new Response(JSON.stringify({
    payload: {
      user_name: "listener",
      last_updated: 1700000000,
      mbids: [
        { recording_mbid: "526bd613-fddd-4bd6-9137-ab709ac74cab", score: 9.3 },
        { recording_mbid: "not-a-mbid", score: 7 }
      ]
    }
  }), { status: 200, headers: { "content-type": "application/json" } });
  const result = await discovery.handler(event("aksara-hub-discovery", { username: "listener" }));
  assert.equal(result.statusCode, 200);
  assert.equal(body(result).recommendations.length, 1);
  assert.equal(body(result).recommendations[0].capability, "METADATA_ONLY");
});

test("health exposes provider readiness without exposing secret values", async () => {
  process.env.JAMENDO_CLIENT_ID = "secret-test-value";
  const result = await health.handler(event("aksara-hub-health"));
  assert.equal(result.statusCode, 200);
  assert.equal(body(result).providers.jamendo.configured, true);
  assert.equal(result.body.includes("secret-test-value"), false);
});

test("Hub endpoints enforce allowed origin, methods and preflight", async () => {
  const denied = await health.handler(event("aksara-hub-health", {}, "GET", "https://attacker.example"));
  assert.equal(denied.statusCode, 403);
  const method = await health.handler(event("aksara-hub-health", {}, "POST"));
  assert.equal(method.statusCode, 405);
  const options = await health.handler(event("aksara-hub-health", {}, "OPTIONS"));
  assert.equal(options.statusCode, 204);
});
