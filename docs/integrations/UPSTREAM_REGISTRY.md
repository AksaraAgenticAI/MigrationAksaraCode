# Upstream registry

Every upstream considered for the Dashboard modules, pinned to an exact commit. A row's status describes this repository, not the upstream project.

| Module | Upstream | Pinned commit | License | Name and artwork | Status |
|---|---|---|---|---|---|
| Network Protection | [sammyZi/warden](https://github.com/sammyZi/warden) | `cbdff3c7eb98589beb33b0b34bfa16508bc18ac4` | GPL-3.0 | No restriction published | Integrated |
| Video Editor | [jub0t/concat](https://github.com/jub0t/concat) | `08b59d72020972f5a4b31b2aa9c2ca268c5fdb25` | AGPL-3.0-or-later | Upstream trademark policy: a modified build needs another name and icon | Integrated |
| Video Streaming | [TeamNewPipe/NewPipe](https://github.com/TeamNewPipe/NewPipe) | `da0f329abcd316aa57122bc96034376ab0a8926f` | GPL-3.0-or-later | NewPipe e.V. policy: only official builds may use the mark | Integrated |
| Music Player | [realidkroo/mochy-music](https://github.com/realidkroo/mochy-music) | `2f5b168ebb3bd595570271712cf32a6af675c806` | GPL-3.0 | No restriction published. Artwork and sounds without a stated licence are left out | Integrated |
| Browser | [anthonycr/Lightning-Browser](https://github.com/anthonycr/Lightning-Browser) | `48b027b6c16a5faff5890925b3dbb7b270b45eb4` | MPL-2.0 | MPL grants no right to the name or logo, so the card is "Browser" with Aksara's logo | Integrated |
| Games: Ordinary Puzzles | [mmazzarolo/ordinary-puzzles-app](https://github.com/mmazzarolo/ordinary-puzzles-app) | `d6bc2441cadadfd7f4a477d8ce4bee1fb7fdcf6a` | MIT | No restriction published. The logo and the licensed Averta font are left out | Independent Kotlin implementation of the rules; 689 generated puzzles reused |
| Weather Forecast | (Not Boring) Weather | none | Proprietary | Visual reference only. No code or asset is copied | Independent implementation |
| Writing | Platen | none | Proprietary | Visual reference only. No code or asset is copied | Independent implementation |
| Engineering Replica skills | [Jakeschincariol/replica-skill](https://github.com/Jakeschincariol/replica-skill) | `77c9436fb3d18c3d58169efb8caf4fe906b0dc51` | MIT | Engineering tooling only; no APK runtime | Adapted (11 skills, parity utility) |

The Browser's list of blocked hosts comes from [StevenBlack/hosts](https://github.com/StevenBlack/hosts) (MIT) at the commit and SHA-256 in `upstreams.json`. Upstream's own list has no clear licence and is no longer maintained.

Ordinary Puzzles: `assets/ordinary-puzzles.txt` holds only puzzles that upstream's own generator made and that have exactly one solution. The 297 curated puzzles are left out because their design is credited to another author, and 214 generated ones because our solver found more than one solution. `tests/aksara-games.test.cjs` checks every packaged puzzle again.

## Updating an upstream

1. Read the upstream license, trademark policy and changelog again. Stop if the license changed.
2. Fetch the new commit into a clean checkout and compare it with the pinned one.
3. Reapply only the documented Aksara changes for that module, then run its tests, the Android compile job and the UI audit.
4. Change the pinned commit here and the matching entry in `THIRD_PARTY_NOTICES.md` in the same pull request.
