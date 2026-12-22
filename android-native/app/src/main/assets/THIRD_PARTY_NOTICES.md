# Third-Party Notices

This application includes the Termux terminal-view and terminal-emulator libraries, version 0.118.0, distributed under the Apache License 2.0. The full license text is included at assets/licenses/Apache-2.0.txt. Upstream license confirmation: https://github.com/termux/termux-app/discussions/4642.

Google ML Kit components are subject to the Google ML Kit Terms of Service (https://developers.google.com/ml-kit/terms), which incorporate the Google APIs Terms of Service (https://developers.google.com/terms). ML Kit processes API input on-device but may contact Google for updates/compatibility and transmits performance and utilization metrics. See the linked terms and Aksara privacy policy for disclosures.

The four Google Maven components identified in the resolved SBOM carry the Android Software Development Kit License Agreement URL in their upstream POM metadata (https://developer.android.com/studio/terms). Their exact coordinates and independent notice cross-checks are recorded in the repository THIRD_PARTY_NOTICES.md. The Android SDK build tools themselves are not bundled in this application.

Local semantic retrieval uses the MIT-licensed intfloat/multilingual-e5-small model and matching tokenizer bundled as APK assets. The Gradle build fetches them from an immutable revision and verifies their pinned SHA-256 values before packaging. On first use, the app copies the already-bundled assets into app-private storage and verifies them again; no model download occurs on the device. Immutable revision: `ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3`. ONNX SHA-256: `4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0`; tokenizer SHA-256: `0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39`. Model card and technical report: https://huggingface.co/intfloat/multilingual-e5-small and https://arxiv.org/abs/2402.05672. The model's MIT license text is included at assets/licenses/MIT.txt. The ONNX Runtime Android 1.31.1 dependency is also MIT-licensed; its separate notice is included at assets/licenses/ONNX-Runtime-MIT.txt.

The local Android tokenizer bridge is built from Hugging Face tokenizers Rust crate 0.22.1 (Apache License 2.0) and jni crate 0.21.1 (MIT/Apache-2.0). The project-built JNI library uses a 16 KB page-alignment linker flag. The full locked Rust dependency graph and individual upstream license metadata are tracked in the repository THIRD_PARTY_NOTICES.md. Apache-2.0 is included at assets/licenses/Apache-2.0.txt and the jni crate's MIT notice, including its upstream copyright line, is included at assets/licenses/jni-MIT.txt.

The Liquid Touch wallpaper fluid adapts the curl, vorticity, divergence, pressure and advection shaders of WebGL-Fluid-Simulation, Copyright (c) 2017 Pavel Dobryakov, under the MIT License. The full text is included at assets/licenses/WebGL-Fluid-Simulation-MIT.txt.

These notices do not replace the license terms, copyright notices or attribution requirements of other components. See the repository-level THIRD_PARTY_NOTICES.md for the dependency inventory and current review status.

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
