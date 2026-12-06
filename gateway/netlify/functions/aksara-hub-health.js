"use strict";
const H = require("./lib/aksara-hub");

exports.handler = async event => {
  const blocked = H.guard(event);
  if (blocked) return blocked;
  return H.response(200, {
    ok: true,
    service: "aksara-hub-media-api",
    version: "1.0.0",
    providers: {
      audius: { configured: true, credential: process.env.AUDIUS_API_KEY ? "configured" : "optional", role: "catalog-and-stream-resolution" },
      jamendo: { configured: Boolean(process.env.JAMENDO_CLIENT_ID), role: "catalog-and-stream; download permission reported separately" },
      musicbrainz: { configured: true, userAgentConfigured: Boolean(process.env.MUSICBRAINZ_USER_AGENT), role: "metadata-only" },
      coverArtArchive: { configured: true, role: "artwork-only" },
      radioBrowser: { configured: true, role: "radio-directory-and-stream-url" },
      internetArchive: { configured: true, role: "catalog-and-license-checked-audio" },
      listenBrainz: { configured: true, role: "recommendation-identifiers-only" },
      localMusic: { configured: false, role: "native-device-library; Android-side" }
    },
    playbackArchitecture: "Android Media3 / ExoPlayer with MediaSession and background playback. Netlify resolves metadata and authorized URLs; it never proxies audio bytes.",
    capabilities: H.CAPABILITIES
  });
};
exports.config = H.config("aksara-hub-health", 120);
