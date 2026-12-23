# Dashboard applications: feature parity

What each application in the Dashboard contains, compared with the upstream version pinned in the [registry](UPSTREAM_REGISTRY.md).

Every row has one of four classes:

- **Verified**: shown to work by an automated test in this repository. No row is verified by looking at a phone yet.
- **Awaiting device**: the code is built into the application, but nobody has confirmed it on a phone.
- **Technical limit**: missing or reduced for the technical reason given.
- **Licence or platform**: missing because of a licence, trademark or platform rule.

## Mochy (Music Player, from Mochy Music)

Upstream's own screens and code in its F-Droid flavour, compiled as a module. Its files, databases and preferences sit in a folder of its own.

| Feature | Class | Note |
|---|---|---|
| Search, home, artists, albums, playlists, queue, library, history, recap | Awaiting device | |
| Background playback, lock screen player, Android Auto, widgets | Awaiting device | |
| Lyrics, floating lyrics, translation, equaliser, crossfade, USB audio | Awaiting device | |
| Downloads, music on the phone, importing from other services | Awaiting device | Accounts are optional |
| Profiles, transfer file, scheduled backup | Awaiting device | Upstream moves its whole application folder; here every move and delete is limited to Mochy's own files, which `HostFilesStayPutTest` in the module covers |
| Landscape | Awaiting device | Always on; upstream hides it under Experimental |
| Community packs and scripts | Awaiting device | They run in an isolated process without files, keys or network. Code signed by upstream gets no exception |
| Modules installed as separate APKs, upstream's preinstalled pack | Licence or platform | No external installation, and no code inside the APK whose source is not in the pinned tree |
| Last.fm, Discord, Dropbox and OneDrive sign-in | Licence or platform | Upstream's private application keys are not in its source |
| Casting to Chromecast and DLNA devices | Awaiting device | Upstream's own open-source sender, without Play Services |
| Upstream's donation prompt | Awaiting device | Kept as upstream wrote it |
| Google Drive backup | Licence or platform | Proprietary Google SDK |
| Friends and shared playlists at upstream's service | Licence or platform | The service refuses unofficial builds |
| Alternative launcher icons, updater | Licence or platform | There is one application and one updater: Aksara's |
| Television interface | Technical limit | Aksara has no television launcher |

## Stream (Video Streaming, from NewPipe)

Upstream's own screens and code, compiled as a module.

| Feature | Class | Note |
|---|---|---|
| Search, channels, playlists, comments, related videos, live streams, up to 4K | Awaiting device | |
| Background audio, popup player, subtitles, queue | Awaiting device | |
| Subscriptions, groups, feed, new-video notifications, history, local playlists | Awaiting device | |
| Downloads, Kodi, age-restricted setting, import and export | Awaiting device | |
| Own language setting | Awaiting device | Applied inside its own process, so it does not change the language of Aksara |
| NewPipe name and logo | Licence or platform | Trademark policy: official builds only |
| Update check, crash e-mail to the upstream team | Licence or platform | This is not an official build; reports go to the Aksara issue tracker |

## Editor (Video Editor, from Concat)

Upstream's Android application with its Rust engine built from source.

| Feature | Class | Note |
|---|---|---|
| Multi-track timeline, trim, split, ripple, speed curves, reverse, freeze | Awaiting device | |
| Effects, filters, transitions, keyframes, masks, chroma key, blend modes | Awaiting device | |
| Titles, shapes, captions, voice isolation, background removal, stabilise | Awaiting device | Models are downloaded by the person from Settings |
| Voiceover, voice cleanup, sound effects | Awaiting device | |
| Export with the phone's own encoders | Awaiting device | |
| Text to speech, voice cloning, MCP server, command line | Technical limit | Desktop only upstream |
| 32-bit and x86 phones | Technical limit | The engine is built for arm64-v8a; the card stays hidden without it |
| Concat name and logo | Licence or platform | Trademark policy: a modified build needs its own name and icon |

## Episteme Reader (Books & Documents)

Upstream's open-source edition.

| Feature | Class | Note |
|---|---|---|
| PDF, EPUB, MOBI/AZW3, FB2, DOCX, ODT, TXT, Markdown, HTML, comics | Awaiting device | |
| Paged and scrolling reading, PDF tabs and reflow, auto-scroll, musician mode | Awaiting device | |
| Ink, highlights, text notes, bookmarks, folders, themes, fonts, system speech | Awaiting device | |
| Opening files from other applications | Awaiting device | |
| Office documents through the Rust converter | Technical limit | arm64-v8a only |
| ML Kit OCR, cloud sync, hosted AI and cloud speech, PDF bubble zoom | Licence or platform | Proprietary extras of upstream's Play Store edition; not in its open-source edition |

## Warden (Network Protection)

| Feature | Class | Note |
|---|---|---|
| Per-app and lockdown blocking, domain rules, blocklists, encrypted DNS | Awaiting device | Starts only after Android's own VPN consent, never by itself |
| Tor, WireGuard, per-app routes | Awaiting device | |
| Live log, globe, trackers, report cards, data usage, history, quick settings tile | Awaiting device | |
| Filtering the traffic of Aksara itself | Technical limit | Android removes the VPN's own application from the tunnel, otherwise its traffic would loop. This also covers the other applications in the Dashboard, AI providers, connectors and Cortex |
| Another VPN at the same time | Licence or platform | Android allows one active VPN |

## OpenHikes (Maps & Navigation)

Upstream is an iPhone application written in Swift, so nothing of it can run on Android. This is a Kotlin port of its recording, route, junction and GPX logic with screens written for Aksara. It is **not** full parity.

| Feature | Class | Note |
|---|---|---|
| Distance, climb, moving time, automatic pause and resume | Verified | `HikesTest`; accuracy on a real walk awaits a device |
| Path routing, fork detection, spoken cue timing | Verified | `HikesTest`, on constructed networks |
| GPX import and export with places and segments, reversing, cutting, totals | Verified | `HikesTest` |
| Background recording with crash recovery, barometer | Awaiting device | |
| Library, rename, places, photos, elevation profile, revert | Awaiting device | |
| Drawing a trail along mapped paths, heights, round trip, undo | Awaiting device | Paths from OpenStreetMap, heights from Open-Meteo, both on request |
| Following a trail, time left, junction warnings by voice, history of walks | Awaiting device | |
| Waymarked trails, huts, springs and peaks in view | Awaiting device | |
| Surface and difficulty | Awaiting device | |
| Day and night map, map for offline use | Awaiting device | Areas up to about 25 km across; the tile service does not allow whole countries |
| Car and bicycle directions, traffic, place search | Awaiting device | Existing Aksara map, kept under Directions |
| Offline countries, shaded relief, OpenHikes tiles | Licence or platform | Served by upstream's own server, which is not ours to use |
| Community hikes, links at openhikes.app, iCloud sync | Licence or platform | Needs upstream's service or Apple's |
| Apple Watch, Siri, Live Activity, Health | Licence or platform | Apple platforms |
| Paid Stadia and Thunderforest styles | Licence or platform | Paid provider keys |
| Dragging a stretch onto another path, drawing by finger, Wikipedia extracts, shareable photo card, statistics by segment | Technical limit | Not ported yet; no replacement is shown in the application |

## Weather and Platen

Both references are proprietary. These are independent implementations with no code, asset or sound from them, so parity cannot be claimed.

| Feature | Class | Note |
|---|---|---|
| Weather: reading the forecast, day selection, conditions | Verified | `WeatherModelTest` |
| Weather: animated scene, hourly graph, gestures | Awaiting device | |
| Platen: carriage, strike-over, sheets, drafts, text and PDF content | Verified | `TypewriterEditingTest`, `WritingDocumentTest` |
| Platen: appearance, sound, haptics, real keyboards, share sheet | Awaiting device | |
| Original artwork, 3D scenes, sounds and typefaces | Licence or platform | Proprietary |
