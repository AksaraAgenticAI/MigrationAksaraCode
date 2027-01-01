# Aksara Anima — character motion engineering

Owner direction, 2027-01-01: animation quality first; no arbitrary RAM,
battery, GPU, asset or clip count targets. Keep Bisik and Sara's identities,
existing header geometry, real activity events, separate Dynamic Island and
Ambient, Liquid Glass kernel, reduced-motion accessibility and lifecycle.

Sara's later work, her origin and the current state of verification are in [Sara: origin, engine and evidence](SARA_ENGINE.md). This page records PR #355.

## Baseline and findings

- MigrationAksaraCode main: `8f4af05151d8ec368dc30418c8ec09633a940eaa`.
- Original Bisik source: owner repository Aksara-Mascot, commit
  `ac47e17e032c44b8458cd440f736af7d77df301f`. The original sculpt and branding
  are unchanged. The former ears were each weighted to one rigid joint with
  low-angle repeating motion. The existing header played 16 fps WebPs.
- Sara already uses a native skeletal VRM actor with body, face, gaze, speech,
  spring hair and clothing. Its finger list flattened available joints and
  omitted thumbs; a single uniform grip per hand produced rigid-looking hands.
- The existing kitten scene is a backdrop, not independently articulated 3D
  kittens that Sara can hold. Do not claim contact animations on it.

## Implemented motion pass

1. Retain existing Bisik shapes, prop/arm anchors and camera. Use three weighted
   controls per ear with matching surface and pile weights. Cue different poses
   for listening, speaking, dreaming, working, thinking and the other original
   source performances. Per-ear root, middle and tip curves have phase lag and
   return to the asymmetrical rest shape. Allow the floppy ear to perk and
   relax. Resample all animation curves at 32 fps (original durations and
   31 state routes retained); keep the existing Android playback contract.
2. Sara: stable per-digit/per-joint VRM mapping including both thumb naming
   conventions as normalized by VrmModel. Add distinct curl profiles,
   independent spread and flexion, thumb opposition and delayed fingertip
   motion, plus wrist articulation responsive to existing speech/gesture cues.
   Preserve existing actor body, gaze/expression, lips and pose consumers.
3. Store reproducible Blender source and packer with the app. Nothing is
   fetched at runtime. Static branding and artwork are unchanged.

## Full Anima roadmap and acceptance

- [x] Root-cause inspection, reproducible ear articulation and source-level hand
  motion.
- [x] Independent source/render sample review.
- [ ] Device playback of every clip and real Sara in Voice Chat, Dengar, music,
  touch, imported VRM and reduced motion mode. Review hand silhouette, clipping,
  gestures, shoulders and fingers in multiple camera positions.
- [ ] Refine gestures and extend the idle arm solver to contact-aware hand
  inverse kinematics using actual VRM bone axes, limits and target geometry,
  and iterate with physical device recordings. No claim of complete IK yet.
- [ ] Extend full-body animations with authored pose/contact sequences, secondary
  motion and transitions where the current actor remains rigid; separate kitten
  rigs and Sara/kitten contact only when real 3D actors and contact targets exist.
- [ ] CI and physical verification; owner decides release. No merge or deploy.

Bisik was performed anew on 2027-01-01: see [the acting pass](BISIK_BRANDING.md#acting-pass-2027-01-01).

Render from the root with Blender 4.0.2 or later 4.x and Pillow:
`blender -b --python-exit-code 1 -P tools/living/bisik_rig.py`, then
`python tools/living/bisik_pack.py`. `-- Idle Reading` after the first command
draws only those clips, and `-- --check` tries every pose without drawing. The
packer checks every clip before it writes the WebPs and `clips.json` to the app.
The still brand pictures have their own two commands in [Bisik branding](BISIK_BRANDING.md#static-brand-assets).

## Verification

Local Blender rig validations and full clip render/pack are recorded on the PR.
Sara's pure motion and packaged-rig regression tests are in the existing Android
JVM test tree. The local workspace cannot clone the full Git repository due to
a certificate failure and has no Kotlin compiler/Android SDK; CI must establish
compilation and tests. Device acceptance is explicitly outstanding.

## Idle and rendering follow-up

(Replaced on 2027-01-01 by [the acting pass](BISIK_BRANDING.md#acting-pass-2027-01-01).) Bisik's 12-second Idle (384 frames at 32 fps) follows a distant sound, looks
aside, rubs one cheek and rests. The Blender idle uses key, fill and rim lights
and existing shape keys. Other packaged actions retain their existing lighting.

Sara's native GLES 3 path keeps four-weight linear blend skinning, facial
morph targets and derivative-based tangent-space normal maps when the model
supplies them. A two-bone solver refines idle arm targets with the authored
elbow plane and clamps unreachable targets. It does not implement kitten contact.
The key casts a depth map with nine PCF samples for opaque and cutout geometry.
The fill and back lights and GGX specular term preserve the existing toon
base. Roughness is estimated by material role. An incomplete shadow framebuffer
falls back to unshadowed rendering.

For local mesh inspection, set either Android log tag before recreating the
Sara renderer. Use adb shell setprop log.tag.SaraWire DEBUG for triangle
edges over opaque surfaces or adb shell setprop log.tag.SaraUV DEBUG for a
24-cell checker. Set the tag to WARN and reopen Sara to restore normal rendering.
Neither diagnostic is shown by default. Inspect hair cutouts, finger contact,
shadows, cheek motion and eye highlights on the actual device. The header
plays baked images, so runtime mesh diagnostics apply only to Sara.
