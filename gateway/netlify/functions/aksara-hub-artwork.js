"use strict";
const H = require("./lib/aksara-hub");

exports.handler = async event => {
  const blocked = H.guard(event);
  if (blocked) return blocked;
  const mbid = H.query(event, "mbid");
  if (!H.isMbid(mbid)) return H.response(400, { error: "VALID_RELEASE_MBID_REQUIRED" });
  try {
    const response = await fetch("https://coverartarchive.org/release/" + encodeURIComponent(mbid), {
      headers: { Accept: "application/json", "User-Agent": process.env.MUSICBRAINZ_USER_AGENT || "AksaraHub/1.0" },
      signal: AbortSignal.timeout(9000),
      redirect: "follow"
    });
    if (response.status === 404) return H.response(200, { ok: true, mbid, artwork: [], capability: "UNAVAILABLE" });
    if (!response.ok) throw new Error("CAA_UPSTREAM");
    const data = await response.json();
    const artwork = (data.images || []).map(image => ({
      front: image.front === true,
      types: image.types || [],
      thumbnails: Object.fromEntries(Object.entries(image.thumbnails || {})
        .map(([size, url]) => [size, H.safeUrl(url)]).filter(([, url]) => url)),
      image: H.safeUrl(image.image || "")
    })).filter(item => item.image || Object.keys(item.thumbnails).length);
    return H.response(200, { ok: true, mbid, artwork, capability: artwork.length ? "METADATA_ONLY" : "UNAVAILABLE" }, {
      "Cache-Control": "public, max-age=3600, stale-while-revalidate=86400"
    });
  } catch {
    return H.response(502, { error: "ARTWORK_LOOKUP_UNAVAILABLE", retryable: true });
  }
};
exports.config = H.config("aksara-hub-artwork", 90);
