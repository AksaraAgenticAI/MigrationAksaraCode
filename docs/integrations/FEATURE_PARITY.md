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
| Search, home, charts, artists, albums, playlists, radio and importing from other services | Awaiting device | Upstream has no source for these in its tree; they come from a pack. Aksara's own catalog, `YouTubeMusicModule`, answers instead: `MusicPagesTest` covers reading the pages |
| Playing and downloading a song | Awaiting device | Streams come from NewPipeExtractor, the version Stream uses |
| Queue, library on the phone, history, recap | Awaiting device | |
| YouTube Music account: likes, history and playlists on the account | Technical limit | The built-in catalog does not sign in. A pack the person adds can bring it |
| Mood pages | Awaiting device | YouTube lists the moods on Explore; their own page did not answer from the build environment |
| Background playback, lock screen player, Android Auto, widgets | Awaiting device | |
| Lyrics from LRCLIB and YouTube Music | Awaiting device | Aksara's own `OpenLyricsModule`; upstream's sources were in its pack |
| Floating lyrics, translation, equaliser, crossfade, USB audio | Awaiting device | |
| Music on the phone | Awaiting device | |
| Profiles, transfer file, scheduled backup | Awaiting device | Upstream moves its whole application folder; here every move and delete is limited to Mochy's own files, which `HostFilesStayPutTest` in the module covers |
| Landscape | Awaiting device | Always on; upstream hides it under Experimental |
| Community packs and scripts | Awaiting device | They run in an isolated process without files, keys or network. Code signed by upstream gets no exception |
| Modules and packs added from a link or a file | Awaiting device | A pack with its own catalog is asked before the built-in one |
| Module Store | Licence or platform | Upstream's server answers only builds that carry its private key, and its notes ask changed copies to switch the store off |
| Modules installed as separate APKs, upstream's preinstalled pack | Licence or platform | No external installation, and no code inside the APK whose source is not in the pinned tree |
| Last.fm, Discord, Dropbox and OneDrive sign-in | Licence or platform | Upstream's private application keys are not in its source |
| Casting to Chromecast and DLNA devices | Awaiting device | Upstream's own open-source sender, without Play Services |
| Upstream's donation prompt | Awaiting device | Kept as upstream wrote it |
| Google Drive backup | Licence or platform | Proprietary Google SDK |
| Friends and shared playlists at upstream's service | Licence or platform | The service refuses unofficial builds |
| Alternative launcher icons, updater | Licence or platform | There is one application and one updater: Aksara's |
| Television interface | Technical limit | Aksara has no television launcher |

## Stream (from NewPipe)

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

## Warden (Network Protection)

| Feature | Class | Note |
|---|---|---|
| Per-app and lockdown blocking, domain rules, blocklists, encrypted DNS | Awaiting device | Starts only after Android's own VPN consent, never by itself |
| Tor, WireGuard, per-app routes | Awaiting device | |
| Live log, globe, trackers, report cards, data usage, history, quick settings tile | Awaiting device | |
| Filtering the traffic of Aksara itself | Technical limit | Android removes the VPN's own application from the tunnel, otherwise its traffic would loop. This also covers the other applications in the Dashboard, AI providers, connectors and Cortex |
| Another VPN at the same time | Licence or platform | Android allows one active VPN |

## Lightning Browser (Browser)

| Feature | Class | Note |
|---|---|---|
| Tabs, bookmarks, history, incognito, downloads, search engines, find in page, reader and page settings | Awaiting device | |
| Ad blocking | Awaiting device | On from the start here, off upstream. The list is StevenBlack/hosts instead of the unmaintained hpHosts |
| Pages that exist only over http | Technical limit | Aksara permits no cleartext traffic. The browser asks for https and shows an error when a site has none |
| Opening links of other apps, home screen icon choice, panic trigger | Left out | The browser is a part of Aksara and other apps cannot open it |

## Weather and Typewriter

Both references, (Not Boring) Weather and Platen, are proprietary. These are independent implementations with no code, asset or sound from them, so parity cannot be claimed.

| Feature | Class | Note |
|---|---|---|
| Weather: reading the forecast, day selection, conditions | Verified | `WeatherModelTest` |
| Weather: animated scene, hourly graph, gestures | Awaiting device | |
| Typewriter: carriage, strike-over, sheets, drafts, text and PDF content | Verified | `TypewriterEditingTest`, `WritingDocumentTest` |
| Typewriter: appearance, sound, haptics, real keyboards, share sheet | Awaiting device | |
| Original artwork, 3D scenes, sounds and typefaces | Licence or platform | Proprietary |
