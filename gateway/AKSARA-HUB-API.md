# Aksara Hub Media API

This is the Netlify API surface for the native Aksara A.I Android Hub. It lives inside the existing dedicated gateway project, not the writer website and not the Android inference/voice/chat code.

## Deployment layout

- Netlify base directory: `gateway/`
- Netlify config: `gateway/netlify.toml`
- Function source: `gateway/netlify/functions/`
- Netlify entrypoints: `gateway/entrypoints/`
- Existing Android gateway origin: `https://aksara-native-gateway.netlify.app`

Each new function has a small entrypoint wrapper under `gateway/entrypoints/`. Do not add these endpoints to the writer website's Netlify project or modify the Native Chat/Stream, Voice, or Studio handlers.

## Endpoints

All endpoints support GET and OPTIONS.

| Endpoint | Purpose |
| --- | --- |
| `/.netlify/functions/aksara-hub-health` | API status and provider configuration |
| `/.netlify/functions/aksara-hub-catalog?q=...` | Search Audius, Jamendo and Internet Archive |
| `/.netlify/functions/aksara-hub-catalog?q=...&sources=musicbrainz` | Optional MusicBrainz recording metadata search |
| `/.netlify/functions/aksara-hub-playback?provider=audius&id=...` | Resolve Audius stream URL |
| `/.netlify/functions/aksara-hub-playback?provider=jamendo&id=...` | Resolve Jamendo stream URL |
| `/.netlify/functions/aksara-hub-playback?provider=internet-archive&id=...` | Resolve audio only when an explicit supported license and an audio file are present |
| `/.netlify/functions/aksara-hub-radio?q=...` | Search Radio Browser stations; optional `country=MY` and `tag=...` |
| `/.netlify/functions/aksara-hub-artwork?mbid=...` | Cover Art Archive release artwork |
| `/.netlify/functions/aksara-hub-discovery?username=...` | ListenBrainz recording recommendations |

Catalog parameters:
- `q`: required, 2-120 characters.
- `sources`: optional comma-separated provider allowlist: `audius,jamendo,musicbrainz,internet-archive`.
- `limit`: optional; clamped to a bounded provider-safe range.

## Playback capability contract

Every media result must retain its capability label. The client must not infer playback from metadata alone.

- `FULL_PLAYBACK`: a provider stream URL was resolved for this item.
- `PREVIEW_ONLY`: reserved for future preview-only integrations.
- `METADATA_ONLY`: catalog identity or recommendation identifiers only.
- `RADIO_STREAM`: live radio station URL.
- `LOCAL_FILE`: local device media, resolved by Android.
- `UNAVAILABLE`: source, rights or stream unavailable.

Jamendo's `audio` field is the stream URL. Its `audiodownload_allowed` field controls download permission separately; a false download flag does not automatically mean the stream field is unavailable. The app must not expose a download action unless the provider says download is allowed.

Internet Archive playback is intentionally conservative: only explicit CC BY, CC BY-SA, CC BY-ND, CC0 or Public Domain Mark licenses are accepted by this resolver. Non-commercial or missing/unclear licenses are not treated as playable. This allowlist is a product safety rule, not a legal opinion; retain item attribution and license details in the client.

MusicBrainz and Cover Art Archive are metadata/artwork sources, not audio providers. ListenBrainz returns recommendation recording MBIDs, not audio. Resolve a recommended MBID to metadata separately and find a separately licensed playable source.

## Playback architecture

Android owns playback through Jetpack Media3 / ExoPlayer and MediaSession. Netlify only returns catalog metadata, artwork, radio station URLs and provider-authorized stream URLs. It never downloads, buffers, caches or proxies music bytes. The app should handle background playback, notification controls, queue, audio focus and lifecycle on-device.

No scraping, DRM bypass or unlicensed caching is implemented.

## Netlify environment variables

Configure these on the existing `aksara-native-gateway` Netlify site, with the Functions runtime scope. Do not commit credentials or put them in `netlify.toml`.

| Variable | Required | Notes |
| --- | --- | --- |
| `JAMENDO_CLIENT_ID` | For Jamendo | Jamendo API client ID |
| `AUDIUS_API_KEY` | Optional | Read-only endpoints may work without it; use a key if the chosen Audius access tier requires one |
| `MUSICBRAINZ_USER_AGENT` | Recommended | Identifiable app and contact string |
| `ALLOWED_ORIGIN` | Optional | Defaults to the existing native gateway origin |
| `AKSARA_HUB_API_ENABLED` | Optional | Set to `false` to disable all Hub endpoints |

After changing environment variables, trigger a new deploy so Functions receive the updated values. No secret value belongs in Git.

## Verification

From the `gateway/` directory:

```sh
npm test
```

The Hub contract tests mock upstream providers and cover validation, CORS, rights checks and direct-stream URL resolution. Live provider smoke tests and deployment acceptance must be performed against a Netlify Deploy Preview before any Android client starts depending on these endpoints.
