# Bisik: official Aksara identity

Owner-approved hotfix from main `59311c5`. Aksara is the product and assistant; Bisik is its official mascot and primary visual identity (cream/caramel fennec fox, oversized upright ear and floppy ear). The header performance system reflects actual native state signals. Neither Bisik nor Sara is a second provider. Sara is the separate optional VRM character for Aksara voice; Aksara Cortex is the native Ubuntu workspace and retains its own logo and About screen.

## Origin and attribution

| Part | Where it comes from |
|---|---|
| Idea of a small companion in the middle of the chat header | The chat of Muse.ai (stated by the owner, Shaiful Ridhwan, 2027-01-01). Only the idea: Bisik is another character, and no picture, model, animation or code of Muse is in Aksara |
| Character, sculpt, fur and first performances | The owner's own rig, [Aksara-Mascot](https://github.com/AksaraAgenticAI/Aksara-Mascot/tree/ac47e17), `bisik.py`, commit `ac47e17`. It is built by code from simple shapes; no downloaded model |
| Header playback and brand pictures | PR #348 and the identity change after it |
| Three-joint ears, fingers and toes, six-joint tail | Anima, PR #352 |
| Performances, eyes, mouth, weight, entrances, soft changes, larger drawing | Acting pass, PR #359, directed by Shaiful Ridhwan |
| Tools | Blender draws the frames and Pillow packs them. They are used only to make the files and are not in the APK |

Bisik is part of Aksara's own work and is not the product or a mark of Muse.ai, which does not endorse Aksara. He is not [Sara](SARA_ENGINE.md), whose model comes from pixiv Inc.

## Static brand assets
One Bisik everywhere (owner decision 2027-01-01): launcher, adaptive and themed icon, splash, header, shortcuts, Quick Settings tile, About, Voice and Update. The still pictures come from the rig that draws the clips and show the first picture of his rest, so the icon, the splash and the moving Bisik are the same. Before, they showed an older rig with plain paws and a round tail tip.

```
blender -b --python-exit-code 1 -P tools/living/bisik_rig.py -- --brand
python tools/living/bisik_brand.py
```

- `bisik_brand.webp`: 512² transparent full-colour mark, original aspect ratio, used by About, Voice, Update, shortcuts and the README.
- `bisik_launcher_foreground.webp`: 648², scaled and centred in Android's 108 dp adaptive frame; all visible pixels fit the centred 66 dp safe circle (the script stops otherwise; maximum reach 32.4 of 33 dp). Shared by launcher and Android/Compose splash. Cream background uses the existing launcher colour.
- The in-app splash plays `bisik/Splash.webp`, Bisik with the magnifying glass, in the place and size of that still mark, which shows first and fades out when the clip is ready. It does not lengthen the splash, a touch still ends it, playback stops and its memory is released when the splash closes, and reduced motion keeps the still mark.
- `bisik_launcher_monochrome.png` and `bisik_brand_monochrome.png`: same alpha silhouette for Android themed launcher and Quick Settings tile, respectively.
- Original calligraphy assets (`aksara_icon_transparent`, `aksara_logo_dark`, `aksara_launcher_*`, `aksara_mark_*`, `aksara_launch_*`) remain unmodified as legacy artwork, not the product's active identity.

## Runtime knowledge

Brain V56 adds always-on identity facts and a retrievable Bisik section; canonical contract, Android and gateway generated data are synchronized. The existing provider prompt assembly consumes this contract, including ILMU. No gateway code or routing changes, no Persona.md / memory / E5 / Askesis change. An existing deployed gateway must receive the updated generated data through the owner's normal manual publishing process before its cloud prompt reflects V56; this PR does not publish anything.

## Dashboard regression

PR #348's floating surface token is correct for the standalone composer/navigation but visually identical to the surrounding dashboard panel. The search and New Chat pills now opt into a shared inset component tone: the existing secondary surface for Light/Dark, a low-opacity global foreground for Glass. Geometry, interaction, typography, dashboard panels, compositor, and optical kernel remain unchanged. Flat-theme device assertions verify contrast from the parent and palette consistency between all three pills; Glass keeps the same optics and a distinct inset tone.

## Acceptance

Device CI records actual installed launcher/shortcut, splash, About Aksara/Cortex, dashboard and Chat evidence. Physical validation of this new hotfix is pending owner testing; the already approved #348 header/navigation/composer remains unchanged.

## Anima motion pass

History: the lengths, the canvas and the performances below were replaced by the acting pass at the end of this page.

The original neutral asymmetrical ear silhouette is retained. Its base, middle and tip now have independent weighted controls; the ear fur and skin share the weights. Each of the 18 original source performances (31 mapped states, including laptop Open/Typing/Close) has state-specific anticipation and delayed ear motion. The 32 fps clips retain the 192 × 192 canvas. Idle now lasts 12 seconds. Other durations are unchanged. Production source and packer: `tools/living/bisik_rig.py`, `tools/living/bisik_pack.py`. Static brand assets were unchanged then. See [The Anima plan and evidence](AKSARA_ANIMA.md).

## Articulated paws and tail

The animated header uses a centered drawing in its existing 64 dp layout slot: 80 dp since 2027-01-01 (owner decision), 68 dp before.
Its 38-bone Blender rig includes 12 independently hinged digits, wrist and ankle
controls, and a tapered six-joint brush with a cream tip. The Sleeping and Error
camera tracks keep the ear inside the frame during head tilts. One-shot reactions
return to Idle when no newer event interrupts playback. Launcher icons stayed unchanged then.

In Searching the magnifying glass rests fully below the frame and rises into the paw; its rim used to stay visible at the feet. Only this clip was rendered again, in Blender 4.0.2 with the same rig, camera, lighting, samples and timing. When work ends, the laptop closes before the next performance; only an error or a stop is shown at once.

## Acting pass, 2027-01-01

Owner request: the same care for Bisik as for [Sara](SARA_ENGINE.md). His sculpt, fur and colours are unchanged; the brand pictures were drawn again from the same rig.

What was wrong: every clip was two or three seconds of the same waves and came back to an empty pose at its end, so in a long task the book or the glass sank and rose again every two seconds. He never looked anywhere, had one shape of eye and one of mouth, never moved his weight, and a change of state cut from one pose to another.

| Now | Where |
|---|---|
| What he does is written apart from the sculpt, as curves that need no Blender. Springs turn them into movement: eyes, then head, then body; ears and tail trail and swing past their place | `tools/living/bisik_acts.py` |
| Loops of 5 to 12 s that close on themselves, each with an entrance; reactions of 2 to 3 s that end in the rest; three ways to rest, never one twice in a row | `bisik_acts.py`, `bisikPlan` in `Bisik.kt` |
| Eyes look, widen, narrow, grow sad and shut downwards or in a smile, each lid alone; the mouth speaks in syllables, rounds, frowns and leans; cheeks redden; a tear when something failed | `bisik_rig.py` |
| Weight on one side, with the back answering and the free foot up; breathing; crouch and stretch; paws that rest on fur and not in it; a glass that keeps to the eye behind it | `bisik_rig.py` |
| A clip that is interrupted melts into the next within 160 ms, the new one covering first; the next clip is decoded while one plays | `Bisik.kt` |
| The splash has a performance of its own, as the welcome lasts under two seconds: the glass comes up, one large eye looks through it, he smiles. Place and time of the splash are as before; the clip lies exactly over the still (owner request) | `splash` in `bisik_acts.py`, `LaunchWelcome.kt` |
| The same light in all clips; canvas 256 x 256 for the larger drawing | `bisik_rig.py` |

Made with `blender -b --python-exit-code 1 -P tools/living/bisik_rig.py` (4.0.2; clip names after `--` draw only those) and `python tools/living/bisik_pack.py`. `bisik_acts.py` stops when a joint jumps in a clip or between two; the rig stops when a paw leaves its arm; the packer stops when an ear or a paw leaves the picture.

Kinds of evidence, kept apart:

| Evidence | State |
|---|---|
| Curves and poses | Checked by the two scripts while they run |
| Picture | Every clip drawn on a computer with Blender, looked at in samples |
| App | JVM tests of the order of clips; root test of states, entrances, lengths and canvas |
| Emulator | Launcher icon, shortcut menu and header (writing, at rest) seen in the pictures of commit `b6690e1`; its check of the artwork still expected the old size and was corrected after it |
| Phone | Not yet seen with these clips |

## Ears, give and four pastimes, 2027-01-02 (PR #361)

Owner request: what he lacked against the owner's reference films, and nothing old taken away. All 33 clips are kept and 4 are new; 29 old ones are the same bytes. Greeting, Completed, Error and Cancelled were drawn again with the same gesture and length.

| Now | Where |
|---|---|
| Ears lie flat one by one, fly up and arrive late; body and head give way and stretch in a hop; eyes grow and shrink; each toe moves by itself | `bisik_rig.py`, `bisik_acts.py` |
| Four pastimes more: he nuzzles, startles and is relieved, peeks from behind his paws, and plays with his toes | `bisik_acts.py` |
| The old pastimes (stretch, play) and the new take turns, so an old one is every second; nothing comes twice in a row in its own list | `BISIK_PASTIMES`, `bisikPlan` in `Bisik.kt` |

Tests count that every old clip is still reached. The clips add about 5 MB to the APK. They have not been seen on a phone; at 80 dp the toes are hard to see.

Limits: clips are films, so speaking follows no sound and no clip reacts to touch. The sculpt has no brows; ears and lids do their work.
