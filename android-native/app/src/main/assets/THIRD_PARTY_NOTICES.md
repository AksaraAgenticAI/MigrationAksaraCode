# Third-Party Notices

This APK is distributed as a combined work under the GNU Affero General Public License, version 3 (assets/licenses/AGPL-3.0.txt), WITHOUT ANY WARRANTY. Its complete corresponding source is available at https://github.com/AksaraAgenticAI/MigrationAksaraCode. Original Aksara-authored code is also available under the MIT license (assets/licenses/AKSARA-MIT.txt).

This application includes the Termux terminal-view and terminal-emulator libraries, version 0.118.0, distributed under the Apache License 2.0. The full license text is included at assets/licenses/Apache-2.0.txt. Upstream license confirmation: https://github.com/termux/termux-app/discussions/4642.

Offline OCR uses Tesseract4Android 4.9.0 with Tesseract (Apache License 2.0), Leptonica (BSD-2-Clause) and the eng and msa tessdata_fast 4.1.0 models (Apache License 2.0). It makes no network requests.

Offline translation uses DuckDuckGo TranslateKit 0.4.2 (Apache License 2.0) and Mozilla Bergamot models (MPL-2.0). See assets/translation-licenses.

Local semantic retrieval uses the MIT-licensed intfloat/multilingual-e5-small model and matching tokenizer bundled as APK assets. The Gradle build fetches them from an immutable revision and verifies their pinned SHA-256 values before packaging. On first use, the app copies the already-bundled assets into app-private storage and verifies them again; no model download occurs on the device. Immutable revision: `ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3`. ONNX SHA-256: `4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0`; tokenizer SHA-256: `0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39`. Model card and technical report: https://huggingface.co/intfloat/multilingual-e5-small and https://arxiv.org/abs/2402.05672. The model's MIT license text is included at assets/licenses/MIT.txt. The ONNX Runtime Android 1.31.1 dependency is also MIT-licensed; its separate notice is included at assets/licenses/ONNX-Runtime-MIT.txt.

The local Android tokenizer bridge is built from Hugging Face tokenizers Rust crate 0.22.1 (Apache License 2.0) and jni crate 0.21.1 (MIT/Apache-2.0). The project-built JNI library uses a 16 KB page-alignment linker flag. The full locked Rust dependency graph and individual upstream license metadata are tracked in the repository THIRD_PARTY_NOTICES.md. Apache-2.0 is included at assets/licenses/Apache-2.0.txt and the jni crate's MIT notice, including its upstream copyright line, is included at assets/licenses/jni-MIT.txt.

The Liquid Touch wallpaper fluid adapts the curl, vorticity, divergence, pressure and advection shaders of WebGL-Fluid-Simulation, Copyright (c) 2017 Pavel Dobryakov, under the MIT License. The full text is included at assets/licenses/WebGL-Fluid-Simulation-MIT.txt.

The character Sara is "Victoria Rubin", a VRoid sample model by pixiv Inc. Her file states the licence CC0 and allows use, change and commercial use by everyone. Her pictures were compressed again and two unused ones were left out; her shape is unchanged. The renderer is Aksara's own and follows the public VRM 0.x, VRM 1.0 and MToon specifications.

These notices do not replace the license terms, copyright notices or attribution requirements of other components. See the repository-level THIRD_PARTY_NOTICES.md for the dependency inventory and current review status.

The Dive Deeper semantic privacy filter adapts OpenRing `SensitiveFilter.kt`
(commit b61094ab9e427d14913e61cea194fe9f4cee43cb, MIT, Copyright (c) 2026
OpenRing Contributors). The complete MIT license is at `licenses/OpenRing-MIT.txt`.

Dive Deeper adapts Freedive `AgentScreen.kt` (commit
231a5fb9155ac2b49ae3afd0502310d77be811e8, MIT, Copyright (c) 2026 Larry Wang)
for exact observation-ID binding, and `AgentGeometry.kt` / `AgentGesture.kt`
at the same commit for native visual window geometry and conservative
occlusion checking. License: `licenses/Freedive-MIT.txt`.

Dive Deeper adapts Dynamic Island Android `IslandOverlay.kt` (commit
f9173d680cf9fda1f604b81a3f12d72ff9cf0075, MIT, Copyright (c) 2026 Ajit Kumar
Pal) for camera-cutout geometry. License: `licenses/Dynamic-Island-Android-MIT.txt`.

Dive Deeper adapts AndroidWorld `AccessibilityTreeCreator.kt` (commit
55ddaf5edc6f6c25673aed343907d5b9dca66f84, Apache-2.0, AndroidWorld authors)
for bounded first-seen accessibility-node traversal. Complete upstream license:
`licenses/AndroidWorld-LICENSE.txt`. No MiniWoB HTML or AndroidWorld benchmark
runtime is included.

Dive Deeper adapts DroidRun/Mobilerun `replay_actions.py` (commit
098842a8b31afbfaab0cde586ae617670f777101, MIT, Copyright (c) 2025 Niels Schmidt)
for the closed typed action argument schema in Kotlin. License:
`licenses/DroidRun-MIT.txt`. No upstream replay or host controller is included.

Dive Deeper adapts Skydive iOS/cell-use `SelectedSequenceGate.swift`
(commit 10456012c84261a648005dc594c07bde4c5a5370, Apache-2.0,
Copyright 2026 Raynan Wuyep and cell-use contributors) for exact one-shot
gesture acknowledgment and strictly newer post-ack frame evidence. Complete
upstream license and notice: `licenses/Skydive-iOS-Apache-2.0.txt` and
`licenses/Skydive-iOS-NOTICE.txt`. No iOS transport/tunnel is included.

## Free Fallback provider marks

One-ink vectors bundled with the app; nothing is loaded remotely. Names and marks belong to their owners and are used only to identify each service.

- NaraRouter: Geometry of provider_nararouter.xml, traced from the reference supplied by the app owner; the lighter blue becomes a lighter white.
- OpenRouter: Path unmodified from @lobehub/icons-static-svg 1.107.0 (MIT), "openrouter".
- Groq: Path unmodified from @lobehub/icons-static-svg 1.107.0 (MIT), "groq".
- Gemini: Path unmodified from @lobehub/icons-static-svg 1.107.0 (MIT), "gemini".
- SEA-LION: Traced from the official SEA-LION-logo_v2-1.png on sea-lion.ai, which publishes no vector. Light areas only; the smallest islands are left out. No separate license is stated for the logo.
- Cloudflare Workers AI: Paths unmodified from @lobehub/icons-static-svg 1.107.0 (MIT), "cloudflare".
- CrowLLM: Paths unmodified from the official crowllm.com/favicon.svg, without its background tile.
- APIsFreeLLM: Official apisfreellm.com/favicon.svg: a disc with the letter A. The file names Arial Bold; the cut-out uses the metric-compatible Liberation Sans Bold (SIL OFL 1.1).
- LLMFaucet: Traced from the official banner in github.com/llmfaucet/llmfaucet (MIT, Copyright (c) 2026 llmfaucet contributors), which publishes no vector.
- Kilo: Path unmodified from @lobehub/icons-static-svg 1.107.0 (MIT), "kilocode", with a margin.
- AI Horde: Outline unmodified from github.com/Haidra-Org/haidra-assets (eb08468), haidra-logo/haidra-logo-path.svg, filled. That repository notes that its images may be trademarks of Haidra.
- OVHcloud: Path unmodified from simple-icons 16.41.0 (CC0-1.0), "ovh"; upstream cites ovh.com/ca/en/newsroom.
- BlockRun: Geometry of the official blockrun.ai/icon.svg.

The LobeHub MIT text ships at `licenses/LobeHub-Brand-Icons-MIT.txt`; the LLMFaucet MIT text is the same license with the copyright line above.

## Coin marks

White local marks on the Crypto page and in Today. Names and marks belong to their owners and are used only to identify each coin.

- NEAR and HBAR: simple-icons 16.41.0 (CC0-1.0), "near" (made smaller and cut out of a disc) and "hedera" (scaled).
- WLD: drawn for AKSARA after the Worldcoin mark.
- All others: paths unmodified from cryptocurrency-icons 0.18.1 (CC0-1.0).
