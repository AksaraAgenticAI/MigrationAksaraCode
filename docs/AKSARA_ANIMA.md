# Aksara Anima — character motion engineering

Owner direction, 2027-01-01: animation quality first; no arbitrary RAM,
battery, GPU, asset or clip count targets. Keep Bisik and Sara's identities,
existing header geometry, real activity events, separate Dynamic Island and
Ambient, Liquid Glass kernel, reduced-motion accessibility and lifecycle.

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
- [ ] If visual acceptance fails, refine gestures, add contact-aware arm/hand
  inverse kinematics using actual VRM bone axes, limits and target geometry,
  and iterate with physical device recordings. No claim of complete IK yet.
- [ ] Extend full-body animations with authored pose/contact sequences, secondary
  motion and transitions where the current actor remains rigid; separate kitten
  rigs and Sara/kitten contact only when real 3D actors and contact targets exist.
- [ ] CI and physical verification; owner decides release. No merge or deploy.

Render reproducibly from the root in an environment with Blender 4.3.2 and
Pillow: `blender -b --python-exit-code 1 -P tools/living/bisik_rig.py`, then
`python tools/living/bisik_pack.py`. The optional BISIK_RIG_ONLY=1 generates
the scene and verifies skin weights/arm reach without full renders. The optional
packer --ready is for development previews only; full pack validates all clips.
Copy only the fully validated WebPs and state manifest from out/bisik to the
existing app assets directory. No earlier static brand assets are regenerated.

## Verification

Local Blender rig validations and full clip render/pack are recorded on the PR.
Sara's pure motion and packaged-rig regression tests are in the existing Android
JVM test tree. The local workspace cannot clone the full Git repository due to
a certificate failure and has no Kotlin compiler/Android SDK; CI must establish
compilation and tests. Device acceptance is explicitly outstanding.
