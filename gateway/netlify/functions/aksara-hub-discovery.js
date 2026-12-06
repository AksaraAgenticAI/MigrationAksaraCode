"use strict";
const H = require("./lib/aksara-hub");

exports.handler = async event => {
  const blocked = H.guard(event);
  if (blocked) return blocked;
  const username = H.query(event, "username");
  if (!H.boundedText(username, 1, 80) || !/^[A-Za-z0-9_.-]+$/.test(username)) {
    return H.response(400, { error: "VALID_LISTENBRAINZ_USERNAME_REQUIRED" });
  }
  const count = H.safeLimit(H.query(event, "count", "20"), 20, 100);
  const offset = Math.min(10000, Math.max(0, Number(H.query(event, "offset", "0")) || 0));
  try {
    const url = new URL("https://api.listenbrainz.org/1/cf/recommendation/user/" + encodeURIComponent(username) + "/recording");
    url.searchParams.set("count", String(count));
    url.searchParams.set("offset", String(offset));
    const data = await H.fetchJson(url);
    const payload = data.payload || {};
    const recommendations = (payload.mbids || []).map(item => ({
      recordingMbid: item.recording_mbid,
      score: Number(item.score) || null,
      capability: "METADATA_ONLY"
    })).filter(item => H.isMbid(item.recordingMbid));
    return H.response(200, {
      ok: true,
      provider: "listenbrainz",
      username: payload.user_name || username,
      lastUpdated: payload.last_updated || null,
      recommendations,
      count: recommendations.length,
      note: "ListenBrainz returns recommendation identifiers, not playable audio. Resolve metadata through MusicBrainz and audio through a separately licensed provider."
    }, { "Cache-Control": "public, max-age=900, stale-while-revalidate=1800" });
  } catch {
    return H.response(502, { error: "LISTENBRAINZ_UNAVAILABLE", retryable: true });
  }
};
exports.config = H.config("aksara-hub-discovery", 30);
