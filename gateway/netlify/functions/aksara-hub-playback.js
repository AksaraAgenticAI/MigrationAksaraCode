"use strict";
const H = require("./lib/aksara-hub");

function jamendoResolver(track) {
  if (!track) return { capability: "UNAVAILABLE", provider: "jamendo", reason: "TRACK_NOT_FOUND" };
  const streamUrl = H.safeUrl(track.audio || "");
  if (!streamUrl) return {
    capability: "METADATA_ONLY", provider: "jamendo", id: String(track.id),
    licenseUrl: H.safeUrl(String(track.license_ccurl || "").replace(/^http:/, "https:")),
    downloadAllowed: track.audiodownload_allowed === true, reason: "NO_STREAM_URL"
  };
  return {
    capability: "FULL_PLAYBACK",
    provider: "jamendo",
    id: String(track.id),
    url: streamUrl,
    licenseUrl: H.safeUrl(String(track.license_ccurl || "").replace(/^http:/, "https:")),
    downloadAllowed: track.audiodownload_allowed === true,
    delivery: "DIRECT_PROVIDER_STREAM",
    proxy: false
  };
}

function allowedArchiveLicense(value) {
  const license = H.safeUrl(String(value || "").replace(/^http:/, "https:"));
  if (!license) return null;
  const url = new URL(license);
  if (url.hostname !== "creativecommons.org") return null;
  const path = url.pathname.toLowerCase();
  if (/^\/licenses\/(by|by-sa|by-nd)\/[0-9.]+\/?$/.test(path)) return license;
  if (/^\/publicdomain\/(zero|mark)\/1\.0\/?$/.test(path)) return license;
  return null;
}

function selectArchiveAudioFile(files) {
  const supported = /\.(mp3|mp2|ogg|oga|flac|m4a|mp4|wav|opus)$/i;
  const formats = /^(vbr mp3|128kbps mp3|64kbps mp3|mp3|ogg vorbis|flac|wave|wav|m4a|aac)$/i;
  return (Array.isArray(files) ? files : [])
    .filter(file => file && file.private !== true && file.private !== "true" && !String(file.name || "").includes("..") &&
      (supported.test(String(file.name || "")) || formats.test(String(file.format || ""))))
    .sort((a, b) => Number(b.size || 0) - Number(a.size || 0))[0] || null;
}

async function resolveAudius(id) {
  const url = new URL("https://api.audius.co/v1/tracks/" + encodeURIComponent(id) + "/stream");
  url.searchParams.set("app_name", "AKSARA_AI");
  const response = await fetch(url, {
    method: "GET",
    redirect: "manual",
    signal: AbortSignal.timeout(9000),
    headers: process.env.AUDIUS_API_KEY ? { "x-api-key": process.env.AUDIUS_API_KEY } : {}
  });
  if (![301, 302, 303, 307, 308].includes(response.status)) {
    return { capability: "UNAVAILABLE", provider: "audius", reason: "STREAM_NOT_AVAILABLE" };
  }
  const streamUrl = H.safeUrl(response.headers.get("location") || "");
  if (!streamUrl) return { capability: "UNAVAILABLE", provider: "audius", reason: "INVALID_STREAM_LOCATION" };
  return { capability: "FULL_PLAYBACK", provider: "audius", id, url: streamUrl, delivery: "DIRECT_PROVIDER_STREAM", proxy: false };
}

async function resolveJamendo(id) {
  if (!process.env.JAMENDO_CLIENT_ID) return { capability: "UNAVAILABLE", provider: "jamendo", reason: "MISSING_CLIENT_ID" };
  const url = new URL("https://api.jamendo.com/v3.0/tracks/");
  url.searchParams.set("client_id", process.env.JAMENDO_CLIENT_ID);
  url.searchParams.set("format", "json");
  url.searchParams.set("id", id);
  url.searchParams.set("audioformat", "mp32");
  url.searchParams.set("include", "licenses");
  const data = await H.fetchJson(url);
  return jamendoResolver(data.results?.[0]);
}

async function resolveInternetArchive(id) {
  if (!/^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$/.test(id)) {
    return { capability: "UNAVAILABLE", provider: "internet-archive", reason: "INVALID_IDENTIFIER" };
  }
  const metadata = await H.fetchJson("https://archive.org/metadata/" + encodeURIComponent(id));
  const item = metadata.metadata || {};
  if (item.private === true || item.private === "true" || item["access-restricted-item"] === true) {
    return { capability: "UNAVAILABLE", provider: "internet-archive", id, reason: "ITEM_NOT_PUBLIC" };
  }
  const licenseUrl = allowedArchiveLicense(item.licenseurl);
  if (!licenseUrl) return {
    capability: "UNAVAILABLE",
    provider: "internet-archive",
    id,
    reason: "RIGHTS_NOT_VERIFIABLE",
    rightsCheckRequired: true
  };
  const file = selectArchiveAudioFile(metadata.files);
  if (!file) return { capability: "UNAVAILABLE", provider: "internet-archive", id, reason: "NO_SUPPORTED_AUDIO_FILE" };
  const name = String(file.name);
  const path = name.split("/").map(encodeURIComponent).join("/");
  const streamUrl = H.safeUrl("https://archive.org/download/" + encodeURIComponent(id) + "/" + path);
  if (!streamUrl) return { capability: "UNAVAILABLE", provider: "internet-archive", id, reason: "INVALID_ARCHIVE_FILE_URL" };
  return {
    capability: "FULL_PLAYBACK",
    provider: "internet-archive",
    id,
    url: streamUrl,
    licenseUrl,
    title: String(item.title || id).slice(0, 240),
    creator: String(item.creator || "").slice(0, 180),
    attributionRequired: /\/licenses\/(by|by-sa|by-nd)\//.test(new URL(licenseUrl).pathname),
    delivery: "DIRECT_ARCHIVE_STREAM",
    proxy: false
  };
}

exports.handler = async event => {
  const blocked = H.guard(event);
  if (blocked) return blocked;
  const provider = H.query(event, "provider").toLowerCase();
  const id = H.query(event, "id");
  if (!H.boundedText(id, 1, 120)) return H.response(400, { error: "TRACK_ID_REQUIRED" });
  try {
    let result;
    if (provider === "audius") {
      if (!/^[A-Za-z0-9_-]{1,100}$/.test(id)) return H.response(400, { error: "INVALID_TRACK_ID" });
      result = await resolveAudius(id);
    } else if (provider === "jamendo") {
      if (!/^\d{1,16}$/.test(id)) return H.response(400, { error: "INVALID_TRACK_ID" });
      result = await resolveJamendo(id);
    } else if (provider === "internet-archive") {
      result = await resolveInternetArchive(id);
    } else {
      return H.response(400, { error: "UNSUPPORTED_PROVIDER", supported: ["audius", "jamendo", "internet-archive"] });
    }
    const status = result.capability === "UNAVAILABLE" ? 404 : result.capability === "METADATA_ONLY" ? 403 : 200;
    return H.response(status, result, { "Cache-Control": "no-store" });
  } catch {
    return H.response(502, { capability: "UNAVAILABLE", provider, reason: "PROVIDER_UNAVAILABLE", retryable: true });
  }
};
exports.allowedArchiveLicense = allowedArchiveLicense;
exports.selectArchiveAudioFile = selectArchiveAudioFile;
exports.jamendoResolver = jamendoResolver;
exports.config = H.config("aksara-hub-playback", 45);
