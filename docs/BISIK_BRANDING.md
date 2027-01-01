# Bisik: official Aksara identity

Owner-approved hotfix from main `59311c5`. Aksara is the product and assistant; Bisik is its official mascot and primary visual identity (cream/caramel fennec fox, oversized upright ear and floppy ear). The header performance system reflects actual native state signals. Neither Bisik nor Sara is a second provider. Sara is the separate optional VRM character for Aksara voice; Aksara Cortex is the native Ubuntu workspace and retains its own logo and About screen.

## Static brand assets
Source: the owner's [Aksara-Mascot](https://github.com/AksaraAgenticAI/Aksara-Mascot/tree/ac47e17) rig, `bisik.py`, commit `ac47e17` (the same approved source as PR #348). Rendered Idle frame 1 in Blender 4.3.2 with the same camera, rig, materials, lighting and pose; only resolution (768²), samples (64), and single-frame output changed. No generative redesign, altered expression, recolouring or changes to animated WebP files. Render SHA-256: `2c0ed7de75238b5732a4c0d26df0ea71b15505609bb435b011d0e7a5778271a2`.

- `bisik_brand.webp`: 512² transparent full-colour mark, original aspect ratio, used by About, Voice, Update and shortcuts.
- `bisik_launcher_foreground.webp`: 648², scaled and centred in Android's 108 dp adaptive frame; all visible pixels fit the centred 66 dp safe circle (maximum radial extent 31.92 dp). Shared by launcher and Android/Compose splash. Cream background uses the existing launcher colour.
- The in-app splash plays the existing `bisik/Searching.webp` (Bisik with the magnifying glass) in the place and size of that still mark, which shows first and fades out when the clip is ready. It does not lengthen the splash, a touch still ends it, playback stops and its memory is released when the splash closes, and reduced motion keeps the still mark.
- `bisik_launcher_monochrome.png` and `bisik_brand_monochrome.png`: same alpha silhouette for Android themed launcher and Quick Settings tile, respectively.
- Original calligraphy assets (`aksara_icon_transparent`, `aksara_logo_dark`, `aksara_launcher_*`, `aksara_mark_*`, `aksara_launch_*`) remain unmodified as legacy artwork, not the product's active identity.

## Runtime knowledge

Brain V56 adds always-on identity facts and a retrievable Bisik section; canonical contract, Android and gateway generated data are synchronized. The existing provider prompt assembly consumes this contract, including ILMU. No gateway code or routing changes, no Persona.md / memory / E5 / Askesis change. An existing deployed gateway must receive the updated generated data through the owner's normal manual publishing process before its cloud prompt reflects V56; this PR does not publish anything.

## Dashboard regression

PR #348's floating surface token is correct for the standalone composer/navigation but visually identical to the surrounding dashboard panel. The search and New Chat pills now opt into a shared inset component tone: the existing secondary surface for Light/Dark, a low-opacity global foreground for Glass. Geometry, interaction, typography, dashboard panels, compositor, and optical kernel remain unchanged. Flat-theme device assertions verify contrast from the parent and palette consistency between all three pills; Glass keeps the same optics and a distinct inset tone.

## Acceptance

Device CI records actual installed launcher/shortcut, splash, About Aksara/Cortex, dashboard and Chat evidence. Physical validation of this new hotfix is pending owner testing; the already approved #348 header/navigation/composer remains unchanged.

## Anima motion pass

The original neutral asymmetrical ear silhouette is retained. Its base, middle and tip now have independent weighted controls; the ear fur and skin share the weights. Each of the 18 original source performances (31 mapped states, including laptop Open/Typing/Close) has state-specific anticipation and delayed ear motion. The 32 fps clips retain the 192 × 192 canvas. Idle now lasts 12 seconds. Other durations are unchanged. Production source and packer: `tools/living/bisik_rig.py`, `tools/living/bisik_pack.py`. Static brand assets are unchanged. See [The Anima plan and evidence](AKSARA_ANIMA.md).

## Articulated paws and tail

The animated header uses a centered 68 dp drawing in its existing 64 dp layout slot.
Its 37-bone Blender rig includes 12 independently hinged digits, wrist and ankle
controls, and a tapered six-joint brush with a cream tip. The Sleeping and Error
camera tracks keep the ear inside the frame during head tilts. One-shot reactions
return to Idle when no newer event interrupts playback. Launcher icons stay unchanged.

In Searching the magnifying glass rests fully below the frame and rises into the paw; its rim used to stay visible at the feet. Only this clip was rendered again, in Blender 4.0.2 with the same rig, camera, lighting, samples and timing. When work ends, the laptop closes before the next performance; only an error or a stop is shown at once.
