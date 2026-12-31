# Upstream registry

Every upstream considered for the Dashboard modules, pinned to an exact commit. A row's status describes this repository, not the upstream project.

| Module | Upstream | Pinned commit | License | Name and artwork | Status |
|---|---|---|---|---|---|
| Network Protection | [sammyZi/warden](https://github.com/sammyZi/warden) | `cbdff3c7eb98589beb33b0b34bfa16508bc18ac4` | GPL-3.0 | No restriction published | Integrated |
| Video Editor | [jub0t/concat](https://github.com/jub0t/concat) | `08b59d72020972f5a4b31b2aa9c2ca268c5fdb25` | AGPL-3.0-or-later | Upstream trademark policy: a modified build needs another name and icon | Integrated |
| Video Streaming | [TeamNewPipe/NewPipe](https://github.com/TeamNewPipe/NewPipe) | `da0f329abcd316aa57122bc96034376ab0a8926f` | GPL-3.0-or-later | NewPipe e.V. policy: only official builds may use the mark | Integrated |
| Music Player | [realidkroo/mochy-music](https://github.com/realidkroo/mochy-music) | `2f5b168ebb3bd595570271712cf32a6af675c806` | GPL-3.0 | No restriction published. Artwork and sounds without a stated licence are left out | Integrated |
| Browser | [anthonycr/Lightning-Browser](https://github.com/anthonycr/Lightning-Browser) | `48b027b6c16a5faff5890925b3dbb7b270b45eb4` | MPL-2.0 | MPL grants no right to the name or logo, so the card is "Browser" with Aksara's logo | Integrated |
| Weather Forecast | (Not Boring) Weather | none | Proprietary | Visual reference only. No code or asset is copied | Independent implementation |
| Writing | Platen | none | Proprietary | Visual reference only. No code or asset is copied | Independent implementation |
| Video | [Augani/openreel-video](https://github.com/Augani/openreel-video) | `ed150e8900a6b75713d4fd57418ea132e1a0a888` | MIT | Aksara UI | Partial Kotlin port |
| Office | [genspark-ai/genoffice](https://github.com/genspark-ai/genoffice) | `67c5ccd1832138a23dad232b05c2b0bb43b492e1` | Apache-2.0 | Aksara UI | Partial Kotlin port |
| Learning | [THU-MAIC/OpenMAIC](https://github.com/THU-MAIC/OpenMAIC) | `089454b647f55afc5590dab1b8c116018012674d` | MIT | Aksara UI | Partial Kotlin port |
| World | [bilawalsidhu/gods-eye-view](https://github.com/bilawalsidhu/gods-eye-view) | `c91ea58f1396f6d5e482c8ee491555e894955948` | MIT | Aksara UI | Partial Kotlin port |

The Browser's list of blocked hosts comes from [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (MIT) at the commit and SHA-256 in `upstreams.json`. Upstream's own list has no clear licence and is no longer maintained.

## Updating an upstream

1. Read the upstream license, trademark policy and changelog again. Stop if the license changed.
2. Fetch the new commit into a clean checkout and compare it with the pinned one.
3. Reapply only the documented Aksara changes for that module, then run its tests, the Android compile job and the UI audit.
4. Change the pinned commit here and the matching entry in `THIRD_PARTY_NOTICES.md` in the same pull request.
