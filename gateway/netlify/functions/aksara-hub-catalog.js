"use strict";
const H = require("./lib/aksara-hub");

let lastMusicBrainzRequestAt = 0;\nlet musicBrainzQueue = Promise.resolve();\n\nfunction cleanSearchTerm(value) {
  return value.replace(/[^\p{L}\p{N}\s_-]/gu, " ").replace(/\s+/g, " ").trim().slice(0, 90);
}

function mapAudius(track) {
  return {
    id: String(track.id),
    provider: "audius",
    title: String(track.title || "Untitled").slice(0, 240),
    artist: String(track.user?.name || "Unknown artist").slice(0, 160),
    artwork: H.safeUrl(track.artwork?.["480x480"] || track.artwork?.["150x150"] || ""),
    durationSeconds: Number(track.duration) || null,
    permalink: H.safeUrl(track.permalink || ""),
    capability: "FULL_PLAYBACK"
  };
}

function mapJamendo(track) {
  const audio = H.safeUrl(track.audio || "");
  return {
    id: String(track.id),
    provider: "jamendo",
    title: String(track.name || "Untitled").slice(0, 240),
    artist: String(track.artist_name || "Unknown artist").slice(0, 160),
    artwork: H.safeUrl(track.album_image || track.image || ""),
    durationSeconds: Number(track.duration) || null,
    licenseUrl: H.safeUrl(String(track.license_ccurl || "").replace(/^http:/, "https:")),
    downloadAllowed: track.audiodownload_allowed === true,
    capability: audio ? "FULL_PLAYBACK" : "METADATA_ONLY"
  };
}

async function searchAudius(q, limit) {
  const url = new URL("https://api.audius.co/v1/tracks/search");
  url.searchParams.set("query", q);
  url.searchParams.set("limit", String(limit));
  url.searchParams.set("app_name", "AKSARA_AI");
  const data = await H.fetchJson(url, {
    headers: process.env.AUDIUS_API_KEY ? { "x-api-key": process.env.AUDIUS_API_KEY } : {}
  });
  return (Array.isArray(data.data) ? data.data : []).map(mapAudius);
}

async function searchJamendo(q, limit) {
  if (!process.env.JAMENDO_CLIENT_ID) throw new Error("MISSING_JAMENDO_CLIENT_ID");
  const url = new URL("https://api.jamendo.com/v3.0/tracks/");
  url.searchParams.set("client_id", process.env.JAMENDO_CLIENT_ID);
  url.searchParams.set("format", "json");
  url.searchParams.set("limit", String(limit));
  url.searchParams.set("search", q);
  url.searchParams.set("audioformat", "mp32");
  url.searchParams.set("include", "licenses");
  const data = await H.fetchJson(url);
  return (Array.isArray(data.results) ? data.results : []).map(mapJamendo);
}

async function searchMusicBrainz(q, limit) {\n  const run = musicBrainzQueue.then(async () => {\n    const wait = Math.max(0, 1100 - (Date.now() - lastMusicBrainzRequestAt));\n    if (wait) await new Promise(resolve => setTimeout(resolve, wait));\n    lastMusicBrainzRequestAt = Date.now();\n    return searchMusicBrainzNow(q, limit);\n  });\n  musicBrainzQueue = run.catch(() => {});\n  return run;\n}\n\nasync function searchMusicBrainzNow(q, limit) {
  const term = cleanSearchTerm(q);
  if (term.length < 2) return [];
  const url = new URL("https://musicbrainz.org/ws/2/recording/");
  url.searchParams.set("query", 'recording:"' + term + '"');
  url.searchParams.set("fmt", "json");
  url.searchParams.set("limit", String(Math.min(limit, 25)));
  const data = await H.fetchJson(url, { timeoutMs: 12000 });
  return (Array.isArray(data.recordings) ? data.recordings : []).map(item => ({
    id: item.id,
    provider: "musicbrainz",
    title: String(item.title || "Untitled").slice(0, 240),
    artist: (item["artist-credit"] || []).map(x => x.name || x.artist?.name || "").filter(Boolean).join(""),
    release: item.releases?.[0]?.title || null,
    releaseMbid: item.releases?.[0]?.id || null,
    durationSeconds: Number(item.length) ? Math.round(Number(item.length) / 1000) : null,
    capability: "METADATA_ONLY"
  }));
}

async function searchInternetArchive(q, limit) {
  const term = cleanSearchTerm(q);
  if (term.length < 2) return [];
  const url = new URL("https://archive.org/advancedsearch.php");
  url.searchParams.set("q", 'mediatype:audio AND (title:"' + term + '" OR creator:"' + term + '")');
  ["identifier", "title", "creator", "year", "licenseurl"].forEach(field => url.searchParams.append("fl[]", field));
  url.searchParams.set("rows", String(limit));
  url.searchParams.set("output", "json");
  const data = await H.fetchJson(url);
  return (data.response?.docs || []).map(item => ({
    id: String(item.identifier || ""),
    provider: "internet-archive",
    title: String(item.title || item.identifier || "Untitled").slice(0, 240),
    artist: Array.isArray(item.creator) ? item.creator.join(", ") : String(item.creator || "Unknown creator"),
    year: item.year || null,
    licenseUrl: H.safeUrl(String(item.licenseurl || "").replace(/^http:/, "https:")),
    capability: "METADATA_ONLY",
    rightsCheckRequired: true
  })).filter(item => item.id);
}

const PROVIDERS = {
  audius: searchAudius,
  jamendo: searchJamendo,
  musicbrainz: searchMusicBrainz,
  "internet-archive": searchInternetArchive
};

exports.handler = async event => {
  const blocked = H.guard(event);
  if (blocked) return blocked;
  const q = H.query(event, "q");
  if (!H.boundedText(q, 2, 120)) return H.response(400, { error: "QUERY_REQUIRED", minimumLength: 2, maximumLength: 120 });
  const limit = H.safeLimit(H.query(event, "limit", "20"), 20, 30);
  const requested = H.query(event, "sources", "audius,jamendo,internet-archive")
    .split(",").map(x => x.trim().toLowerCase()).filter(Boolean);
  if (!requested.length || requested.some(source => !Object.prototype.hasOwnProperty.call(PROVIDERS, source))) {
    return H.response(400, { error: "UNSUPPORTED_SOURCE", supported: Object.keys(PROVIDERS) });
  }

  const providerResults = await Promise.all(requested.map(async source => {
    try {
      const results = await PROVIDERS[source](q, limit);
      return { source, results, status: { ok: true, count: results.length } };
    } catch (error) {
      const reason = error.message === "MISSING_JAMENDO_CLIENT_ID" ? "MISSING_CLIENT_ID" : "PROVIDER_UNAVAILABLE";
      return { source, results: [], status: { ok: false, error: reason, retryable: reason !== "MISSING_CLIENT_ID" } };
    }
  }));

  const results = providerResults.flatMap(item => item.results);
  const providers = Object.fromEntries(providerResults.map(item => [item.source, item.status]));
  return H.response(200, {
    ok: true,
    query: q,
    results,
    providers,
    capabilities: H.CAPABILITIES,
    note: "Metadata does not itself grant playback rights. Resolve each playable item through the playback endpoint."
  }, { "Cache-Control": "public, max-age=30, stale-while-revalidate=60" });
};
exports.mapJamendo = mapJamendo;
exports.mapAudius = mapAudius;
exports.config = H.config("aksara-hub-catalog", 45);
