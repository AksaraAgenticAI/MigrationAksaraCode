# Sara: origin, engine and evidence

Sara is an improved implementation of an existing VRM character. The model is the work of others. How she moves, acts, is lit and is filmed is Aksara's own, directed by **Shaiful Ridhwan** and written with the agents named in the [README](../README.md).

Source and tests decide. When this page disagrees with them, correct it.

## The original model

| | |
|---|---|
| Name | "Victoria Rubin", a VRoid sample model |
| Author | pixiv Inc. (VRoid Project). The author field inside the file is empty |
| Source | [`madjin/vrm-samples`](https://github.com/madjin/vrm-samples), `vroid/beta/Victoria_Rubin.vrm` |
| Licence | CC0. The file states it itself: `licenseName` CC0, `allowedUserName` Everyone, commercial use Allow. A test reads this from the packaged file |
| Not confirmed | The official VRoid page could not be reached when the model was taken in. The statement was read from the file |
| Format | VRM 0.x, written by UniGLTF 1.24 |
| Packaged file | `android-native/app/src/main/assets/sara/sara.vrm` |

The full notice is in [Third-Party Notices](../THIRD_PARTY_NOTICES.md). Aksara does not claim the model as its own creation.

### What was changed in the file

| Part | State |
|---|---|
| Mesh (28,928 triangles), skeleton (167 nodes), 41 face shapes, 15 expressions, 16 spring groups | Not changed since the model was taken in. Nodes and meshes in the file of PR #298 and in today's are equal |
| Pictures | Compressed again; two unused ones left out |
| Iris | Fine fibres worked into her own iris, her colours kept (PR #311) |
| `Aksara_Eye`, `Aksara_Cloth` | Two added maps: what her eyes mirror, and the metal and satin of her dress (PR #311). Made for Aksara by Codex from her own file, CC0 1.0 |

Everything below happens while the app draws her. No face shape, bone or clip was added to the file.

## Two engines with different owners

- **Mochy** is an open-source music app by realidkroo and its contributors (GPL-3.0), pinned in the [upstream registry](integrations/UPSTREAM_REGISTRY.md). Its crossmix measures beat, bars, loudness and feeling of a song, and it supplies the lyrics. Aksara's [patch 0012](../android-native/integrations/mochy/patches/0012-beat-for-the-figure.patch) hands that reading over. Mochy draws nothing of Sara.
- **Sara's engine** is Aksara's own Kotlin and OpenGL ES 3 code in [`feature/sara`](../android-native/app/src/main/java/my/aksara/nativeapp/feature/sara). It follows the public VRM 0.x, VRM 1.0 and MToon specifications and contains no code of a VRM library. When "Mochy Engine" is said about Sara's movement, this engine is meant.

## Before and after

What the file brings: shapes for vowels, blinking and a few whole-face expressions, toon materials, and springs for hair and skirt. It has no animation.

What Aksara's engine could do before PR #359: read and draw VRM files, breathe, blink, look at a finger, tilt the head, move the mouth, drive hair and cloth by springs, five moods, light and wind of the wallpaper, sing timed lyrics, move fingers one by one, reach with two-bone arms, and cast a shadow.

| Added or rebuilt in PR #359 | Where |
|---|---|
| Facial expression: looks that follow one another, eyes that smile with the mouth, looks that answer what happens | `SaraMien.kt`, `SaraActor.kt` |
| Asymmetry: brows and mouth lean to one side by mixing the left and right half of existing shapes, and by a mouth pull in the shader | `VrmRig.kt`, `VrmShaders.kt` |
| Eyes and gaze: glances, a look away when shy, lids that follow the eyes; the eyes go first, then the head, then the back | `SaraActor.kt` |
| Continuity and small expressions: feelings fade and blend, tears only for sad words that last | `SaraMien.kt`, `SaraActor.kt` |
| Lip-sync: vowel shapes from the formants of the sound, lips closed on b, m and p, timed to the sound that is heard | `engine/voice`, `SaraActor.kt` |
| Blush, tears and full cheeks, drawn in the shader | `VrmShaders.kt` |
| Dance: 45 moves in four kinds, turns, choruses larger than verses | `SaraDance.kt` |
| Steps: a place on the floor for each foot, knees and ankles solved for it, toes that bend at the ball | `SaraSteps.kt`, `VrmRig.kt` |
| Stances: nine, with weight on one leg, a raised hip, a giving knee, shoulders that answer, and balance over the standing foot | `SaraSteps.kt`, `SaraActor.kt` |
| Hands kept out of face, dress and skirt; arms that go round the skirt to her back; elbows and knees with limits | `SaraDance.kt`, `SaraActor.kt`, `VrmRig.kt` |
| Skirt held by the hips and not by a raised thigh; hair and cloth react to all of the above | `VrmRig.kt` |
| Camera: near while somebody speaks, whole when it is quiet or in a chorus, slow visits to her face | `VrmRenderer.kt`, `SaraActor.kt` |
| A shadow for her body and one for each foot | `VrmRenderer.kt`, `SaraFigure.kt`, `SaraStage.kt` |
| Iris drawn 2 mm deeper, so that it does not show through the lower lid | `VrmShaders.kt` |

| Added in PR #361, beside everything above | Where |
|---|---|
| Looser movement: fingers, brows, eyes and joints set out and settle one after another; holds keep living | `SaraActor.kt`, `SaraHandMotion.kt`, `VrmRig.kt` |
| Eight looks (sly, shock, sidelong, cosy, tired, grin, oops, muse), 22 in all; irises shrink in a fright and widen for what she likes | `SaraMien.kt`, `SaraActor.kt` |
| Nine things she does when nobody needs her: finger-by-finger wave, cheeks in hands, eye rub, peek, look over the shoulder, curtsy, a few steps and others. Words, touch or a song end them at once | `SaraActs.kt` |
| Eighteen dance phrases of four or eight beats in which arms, steps, head and face belong together, for about a third of a dance | `SaraPhrases.kt`, `SaraDance.kt` |
| Dancing after a finger while a song plays; she is back on the beat when it leaves. A tap and touch without a song are as before | `SaraDance.kt`, `SaraActor.kt` |
| Six steps: walk, sweep, rock, prance, and two led by the finger | `SaraSteps.kt` |
| Steps come back to the beat after half-beat steps; before, in some songs most landed between two beats until the end | `SaraDance.kt` |
| A camera that moves round, above, along and nearer with another lens, in takes that change on a bar or with the chorus. In a song it goes up to about 35 degrees to each side, some twenty on average, and shows her whole, from the knees or nearer, as far as her hands have room; her body stays where she dances and only head and eyes follow. In a talk it only drifts while she speaks. It never looks up at her and never stands below her hips | `SaraDirector.kt`, `VrmRenderer.kt` |

The movements were studied in films chosen by the owner. No face, figure, clothes or film of theirs is in Aksara. Left out on purpose: lying down, wide open knees and anything about the body. A full crouch is left out because her thighs pass through the skirt.

## Audit of movement quality, 2027-01-01

| Technique | State |
|---|---|
| Motion inertialization | Present. Joints move on critically damped springs that keep their speed when the goal changes |
| Foot planting and locking | Present, tested: a standing foot does not slide |
| Pelvis compensation | Present. Hips come down when a leg would not reach, balance over the standing foot, and now rise again in their own time |
| Joint limits | Elbow limit added (161° was measured, now below 153°); knee tested below 120°. Shoulders, hips and the spine have no general limit |
| Gaze, head and body in order | Present, tested |
| Variation | Present, tested: no two rounds of a song are the same |
| Interruption and recovery | Four causes of jolts found and removed: a song that took hold at full speed, hips that let go of a straight leg at once, half-beat steps at the speed of a song, and two head reactions added together. The worst change of speed at the hips fell from 51 to 15 m/s² |
| Acting from context | Present for moods found in words, speaking, listening, thinking, touch and music. It knows words, not meaning, and can be wrong |
| Muscle tension | Only what is seen: raised shoulders, closed fingers and quicker breath when tense. No simulation |
| Corrective shapes | Not present. The model has none, and bent joints keep the shape of its linear skinning |

## History

| PR | What came |
|---|---|
| [#298](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/298) | The model and the first engine are in this repository |
| [#306](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/306) | Singing in the time of the lyrics |
| [#311](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/311) | Light and wind of the wallpaper, iris fibres, the two maps |
| [#342](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/342) | In-app wallpapers stand still; her surroundings follow |
| [#355](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/355) | Single fingers, two-bone arms, lights and shadow map ([Anima](AKSARA_ANIMA.md)) |
| [#359](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/359) | Everything in the first table above |
| [#361](https://github.com/AksaraAgenticAI/MigrationAksaraCode/pull/361) | Everything in the second table above |

## What was verified, and how

| Kind | What it shows | State of PR #359 |
|---|---|---|
| Automatic tests on the real model (`SaraBodyTest`, `SaraMienTest`, `SaraDanceTest`, `SaraStepsTest` and the lip tests in `engine/voice`) | Speed and jolts, standing feet, balance, floor, knees and elbows, fingers in the dress, skirt coverage, looks, tears, blush, camera | Pass |
| Software rendering | Films drawn on a computer from the real movement code and textures, without the app's shaders | Seen: face, stances, hands, skirt |
| Shader compilation | The GLSL compiles and links in a desktop browser's OpenGL ES 3 | Pass |
| Emulator | `SaraOnScreenTest` starts the real Voice Chat and Main Chat with the app's shaders and keeps pictures | Passed for commit `2cc4798`; the ten pictures were looked at: face, a stance with crossed arms, skirt, near and whole camera, dancing. They showed two faults, a hand's hard shadow on her nose and the floor shadow below the chat box. Both were repaired after it; the test passed again for `b6690e1`, whose pictures do not show them, though none of them repeats the same gesture |
| Physical phone | How it looks, runs and keeps time on a real device | The owner found an earlier debug build of this PR smooth. The newest face, stances and lip timing have not been checked. Steps: [D20a to D20c](PHYSICAL-QA.md) |

PR #361 was tested the same way: `SaraActsTest`, `SaraPhrasesTest` and `SaraCameraTest` are new, count that every earlier move, step, look and hold is still chosen, keep her face in the picture, and look at the skirt from every side the camera goes to. Its films were drawn on a computer. Smoothness, heat and the finger dance have not been tried on a phone: [D20d to D20f](PHYSICAL-QA.md).

## Known limits

- The delay of Bluetooth is measured by the app, but the result has not been compared on a phone.
- Real ILMU Malay speech has not been tested against the lips. The phone's own voice and songs follow letters and lyrics, not sound.
- Stances and steps show only when all of her is in the picture.
- Fingers are still inside the dress for about 2% of the measured points at rest.
- An imported VRM gets less when it has no toe bones, no single face shapes or other proportions. The tests use the packaged model.
- She holds no objects and does not touch the kittens.
