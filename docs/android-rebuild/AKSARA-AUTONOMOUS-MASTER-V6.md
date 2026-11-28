# Aksara Autonomous Master V6

## Execution contract
An explicit /agent prefix is still required. Normal chat cannot enter autonomous execution. The native route retains its existing local/private eligibility checks. Typed artifact planning cannot grant permissions, execute arbitrary generated source, or choose a remote agent. Explicit named agent requests and explicit "guna agent" requests authorize an installed agent using its own configuration; the latter chooses OpenCode for coding or Hermes for other tasks, with an installed alternative selected only before execution. No automatic replay of external agents.

## Video
- Direct local scene recognition: neuron/network signals, solar orbits, sinusoidal waves, particles, projectile, pendulum, perspective cube, Aksara promotion, and bar data supplied as label=value pairs after a colon.
- More complex requests use a validated JSON scene plan, optionally from an explicitly authorized Hermes/OpenCode. CUSTOM supports up to 96 animated circles, rectangles, lines, arrows and text elements with bounded keyframes and colors. Bar data is checked against user-provided pairs; unsupported output is rejected instead of pretending that arbitrary footage was created.
- Real frames rendered with Android Canvas and streamed into Kali PRoot FFmpeg as RGBA at 24/30/60fps; H.264 MP4, silent, 1–300 seconds, 720p/1080p/1440p/4K, landscape/portrait/square. Dynamic scenes default to 720p; existing Aksara promo defaults to 1080p. Native renderer never executes generated scripts or shell commands. Explicit developer execution routes are separate. Generic photorealism, audio and arbitrary 3D are not native renderer capabilities; explicit agent media projects can attempt them if installed tools support them.
- Process cancellation, 30-minute render ceiling, 2 GiB artifact limit, bounded bitmap/buffer memory, periodic device resource checks. One retry of classified encoder/pipe failures only; user-authorized resume restores validated scene data rather than repeating an agent request.
- MP4 duration, dimensions and decoded frames are verified before artifact marker. Play/Save/Share retained; preview respects aspect ratio. The private checkpoint stores bounded scene labels/keyframes for resume, not full prompts or credentials.
- Existing PDF/DOCX/Markdown/Python source/TXT exports retained. Python source export remains non-executing; explicit /agent run python: executes user-provided Python using Kali Python.

## Developer execution
- /agent run python: print(2+2) executes the literal code in Kali, returning stdout as a text artifact. No automatic execution of generated source.
- /agent run media: <project> launches the available OpenCode build agent or Hermes with explicit consent. It requests a real /workspace/output.mp4 and imports only that fixed, non-symlink, size-bounded file after verifying duration, dimensions and decoding. Other output files remain in the agent workspace. No replay after failure.
- Agent runtime and Python are PRoot processes, not a security sandbox. They use installed tools and agent permissions; no silent permission bypass. Actual output, audio, 3D, dependencies and model access are not guaranteed. A 2 GiB artifact ceiling, resource checks and cancellation remain.
- Complex profiles (4K/60fps/300s) may exceed actual device throughput. Settings are selectable, not a performance guarantee.

## Acceptance commands
- /agent buat video animasi neuron 10 saat
- /agent hasilkan animasi sistem suria 15 saat 9:16
- /agent buat video kubus 3D 10 saat
- /agent buat video carta bar: A=10, B=20
- /agent buat video diagram aliran air dengan label 10 saat
- /agent guna agent untuk buat skrip Python tentang kalkulator
- /agent buat video animasi neuron 10 saat guna Hermes
- /agent buat video animasi neuron 120 saat 1440p 30 fps
- /agent run python: print(sum(range(101)))
- /agent run media: buat animasi 3D 10 saat dengan audio sintetik
- /agent status

## Verification
Source-level regression cases cover parser, consent, scene schema, bounds, chart source, aspect and checkpoint scene round-trip. Host FFmpeg raw RGBA pipe smoke test encoded 120 frames, 5 seconds, H.264. This does not validate the Android Canvas or Kali PRoot path. Android Gradle, actual device render, agent/provider access, timing/resource use and cancellation/resume QA remain required before declaring production readiness. Adaptive Orbit and literary UI untouched.

> V20 profile update supersedes the historical V6 profiles above: new native and explicit agent video generation is limited to 720p/1080p, 24/30 FPS and 16:9/9:16. Old outputs are not deleted. Duration remains 1–300 seconds.
