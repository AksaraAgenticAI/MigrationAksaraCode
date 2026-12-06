"use strict";
const H = require("./lib/aksara-hub");

exports.handler = async event => {
  const blocked = H.guard(event);
  if (blocked) return blocked;
  const name = H.query(event, "q");
  const country = H.query(event, "country").toUpperCase();
  const tag = H.query(event, "tag");
  if (name && !H.boundedText(name, 2, 100)) return H.response(400, { error: "INVALID_QUERY" });
  if (country && !/^[A-Z]{2}$/.test(country)) return H.response(400, { error: "INVALID_COUNTRY_CODE" });
  if (tag && !H.boundedText(tag, 2, 60)) return H.response(400, { error: "INVALID_TAG" });
  const url = new URL("https://all.api.radio-browser.info/json/stations/search");
  if (name) url.searchParams.set("name", name);
  if (country) url.searchParams.set("countrycode", country);
  if (tag) url.searchParams.set("tag", tag);
  url.searchParams.set("limit", String(H.safeLimit(H.query(event, "limit", "25"), 25, 50)));
  url.searchParams.set("hidebroken", "true");
  try {
    const stations = await H.fetchJson(url, { headers: { "User-Agent": "AksaraHub/1.0 (Android native media client)" } });
    const results = (Array.isArray(stations) ? stations : []).map(station => {
      const streamUrl = H.safeUrl(station.url_resolved || station.url || "", ["https:", "http:"]);
      return {
        id: station.stationuuid,
        name: String(station.name || "Unnamed station").slice(0, 180),
        country: station.country || null,
        countryCode: station.countrycode || null,
        language: station.language || null,
        tags: station.tags || null,
        favicon: H.safeUrl(station.favicon || ""),
        homepage: H.safeUrl(station.homepage || "", ["https:", "http:"]),
        streamUrl,
        secure: streamUrl ? new URL(streamUrl).protocol === "https:" : false,
        codec: station.codec || null,
        bitrate: Number(station.bitrate) || null,
        capability: streamUrl ? "RADIO_STREAM" : "UNAVAILABLE"
      };
    }).filter(item => item.streamUrl);
    return H.response(200, { ok: true, results, count: results.length }, { "Cache-Control": "public, max-age=120, stale-while-revalidate=300" });
  } catch {
    return H.response(502, { error: "RADIO_DIRECTORY_UNAVAILABLE", retryable: true });
  }
};
exports.config = H.config("aksara-hub-radio", 60);
