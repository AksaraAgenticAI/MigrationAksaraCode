# Third-Party Notices and Service Terms

## Distribution license of the combined work

Original Aksara-authored code stays available under the MIT license in [LICENSE](LICENSE). The APK, however, links GPL-3.0 and AGPL-3.0 modules into one program, so **the combined work and every published APK are distributed under the GNU Affero General Public License, version 3** ([LICENSES/AGPL-3.0.txt](LICENSES/AGPL-3.0.txt)). GPL-3.0 modules remain under [GPL-3.0](LICENSES/GPL-3.0.txt), combined as section 13 of both licenses allows. The complete corresponding source of an APK is this repository at the commit named in its release, together with the pinned upstream revisions in [docs/integrations/UPSTREAM_REGISTRY.md](docs/integrations/UPSTREAM_REGISTRY.md).

Proprietary Google SDKs (ML Kit, Play Services, ARCore) are not compatible with that license and are not used.

This file supplements, and does not replace, each upstream license or agreement. The repository root MIT license covers original Aksara-authored code only. It does not relicense bundled dependencies, SDKs, models, root filesystems, fonts, images, native libraries or other upstream materials.

## Dashboard applications

Pinned commits, name rules and status are in `docs/integrations/UPSTREAM_REGISTRY.md`. `android-native/integrations/<name>/` holds every change made to them; the build applies it to the pinned source.

| Application | Upstream and copyright | License |
|---|---|---|
| Mochy | realidkroo/mochy-music, its contributors | GPL-3.0 |
| Warden | sammyZi/warden, its contributors | GPL-3.0 |
| Editor | jub0t/concat, its contributors | AGPL-3.0-or-later |
| Stream | TeamNewPipe/NewPipe, NewPipe contributors | GPL-3.0-or-later |
| Episteme Reader | Aryan-Raj3112/episteme, its contributors | AGPL-3.0-only |
| OpenHikes | ZsomborRajki/OpenHikes, Copyright (c) 2026 Zsombor Rajki | MIT, ported to Kotlin in `feature/hikes` |

Stream and Editor are modified versions, not made or endorsed by NewPipe e.V. or the Concat project.

Material they carry:

- **Mochy**: Inter and BBH Bartle (OFL-1.1), Kuromoji with the IPADIC dictionary (Apache-2.0 and the NAIST licence), and the parts listed in its own `third_party_notices.txt`, which is in the APK and in its About screen.
- **Warden**: Rubik and Pixelify Sans (OFL-1.1), Phosphor icons (MIT), 3dicons (CC0), Natural Earth (public domain), and IP geolocation by [DB-IP](https://db-ip.com) (CC BY 4.0).
- **Editor**: FFmpeg built from source as LGPL-2.1-or-later without GPL or non-free parts, whisper.cpp (MIT), Silero VAD (MIT), DeepFilterNet 3 (MIT or Apache-2.0), Beat This (MIT), Bungee (MPL-2.0) and the OFL title fonts. Upstream's `THIRD_PARTY_NOTICES.md` and the licence beside each font give the full text.
- **Stream**: the licence texts inside its About screen.
- **Episteme Reader**: PDFium (BSD-3-Clause and Apache-2.0), libmobi (LGPL-3.0-or-later), md4c (MIT), WOFF2 and Brotli (MIT), MathJax (Apache-2.0), Lato, Lexend, Lora and Merriweather (OFL-1.1), Roboto Mono (Apache-2.0). Its page textures have no licence file upstream and must be reviewed before a public release.
- **OpenHikes**: map data © OpenStreetMap contributors (ODbL), tiles by OpenFreeMap © OpenMapTiles, paths through the Overpass API, and heights from Open-Meteo made with Copernicus DEM data © DLR e.V. and © Airbus Defence and Space GmbH, provided under COPERNICUS by the European Union and ESA.

Dashboard logos: the marks of Mochy (GPL-3.0), Warden (GPL-3.0), Episteme Reader (AGPL-3.0) and OpenHikes (MIT, `App_icon_1.4.png`) come from the pinned upstream sources and are shown on AKSARA's shared tile, scaled, with the background adjusted; Warden's shield and check also gain shading and rings. They name those projects and imply no endorsement. The other eight logos are original AKSARA artwork; NewPipe's and Concat's marks are not used.

OpenHikes' MIT permission notice:

> MIT License
>
> Copyright (c) 2026 Zsombor Rajki
>
> Permission is hereby granted, free of charge, to any person obtaining a copy
> of this software and associated documentation files (the "Software"), to deal
> in the Software without restriction, including without limitation the rights
> to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
> copies of the Software, and to permit persons to whom the Software is
> furnished to do so, subject to the following conditions:
>
> The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software.
>
> THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
> IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
> FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
> AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
> LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
> OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
> SOFTWARE.

## Android runtime dependency review

The reviewed CycloneDX 1.6 artifact was generated by Android Dependency SBOM run [47471168506](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/47471168506) for commit c72ea600c806e4d3d225550f8aae6c12e034a2d4. Its SHA-256 is e94a7e7498e80a71cc3ae768d87ab58fd3ec1b0f10b2b60c5261de8a1ce1317c. It contains 212 components, of which 206 are external. All 206 external components have declared license metadata. Thirteen entries have no license text embedded in the SBOM; this is an evidence gap, not evidence that they have no license.

### Removed proprietary Google SDKs

The reviewed SBOM above predates the removal of ML Kit, Play Services (sign-in, base, basement, tasks), `com.google.android.odml:image` and ARCore. None of them is a dependency any more, and a source contract test rejects their return. The SBOM must be regenerated from the next CI build before a release.

### Offline OCR

`cz.adaptech.tesseract4android:tesseract4android:4.9.0` packages Tesseract (Apache-2.0) and Leptonica (BSD-2-Clause). The build downloads `eng.traineddata` and `msa.traineddata` from tesseract-ocr/tessdata_fast 4.1.0 (Apache-2.0) and verifies their pinned SHA-256.

### Offline translation

DuckDuckGo TranslateKit 0.4.2 (Apache-2.0) runs Mozilla's Bergamot models (MPL-2.0). Malay ships in the APK; other languages are downloaded on request from Mozilla's public model store and checked against the size and SHA-256 in `assets/translation-packs/packs.tsv`.

### Termux terminal libraries: 2 SBOM entries

| Maven component | Version |
|---|---:|
| com.termux.termux-app:terminal-emulator | 0.118.0 |
| com.termux.termux-app:terminal-view | 0.118.0 |

The SBOM reports Other, but the upstream Termux maintainer explicitly confirmed that both terminal-view and terminal-emulator are Apache License 2.0 and may be reused under its terms: [Termux maintainer confirmation, Discussion #4642](https://github.com/termux/termux-app/discussions/4642). The upstream repository also identifies these two libraries as Apache-2.0 exceptions to the GPLv3-only Termux app license: [Termux LICENSE.md](https://github.com/termux/termux-app/blob/master/LICENSE.md).

Review outcome: Conclude Apache-2.0 for these two library artifacts, not GPL-3.0 and not Other. Preserve Apache-2.0 attribution and include the full Apache-2.0 license text in the distribution notice bundle. Canonical text: [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0.txt). This conclusion is limited to the two named library modules; it does not license other Termux app code, termux-shared, bootstrap packages or rootfs packages.

### Complete dependency license text bundles

The six Aksara-owned Android modules are covered by the repository MIT license, copied to `android-native/app/src/main/assets/licenses/AKSARA-MIT.txt`. The Android dependency license texts are consolidated at `android-native/app/src/main/assets/licenses/THIRD-PARTY-LICENSES.txt`. The locked Rust dependency license texts are consolidated at android-native/app/src/main/assets/licenses/THIRD-PARTY-RUST-LICENSES.html. Both bundles are generated from the resolved CycloneDX/Cargo dependency graphs and checked against the locked dependency metadata in CI.

### Termux terminal libraries: source

The Termux terminal libraries are attributed to the Apache-2.0 exception in `android-native/app/src/main/assets/licenses/TERMUX-TERMINAL-LIBRARIES-SOURCE.md`; the full Apache-2.0 text is shipped as `Apache-2.0.txt`.

### ONNX Runtime Android

The Android application uses `com.microsoft.onnxruntime:onnxruntime-android:1.31.1` for local CPU inference. The upstream ONNX Runtime project is MIT-licensed; the full MIT notice is shipped separately at `android-native/app/src/main/assets/licenses/ONNX-Runtime-MIT.txt`. This runtime is distinct from the E5 model weights and tokenizer, whose separate provenance and notice are recorded below.

### Multilingual E5-Small model and tokenizer

The local semantic-retrieval feature ships `intfloat/multilingual-e5-small` and its matching Hugging Face tokenizer as build-generated APK assets. The Gradle build fetches both artifacts from the immutable upstream revision pinned in `E5SmallModelManifest.kt` and verifies each SHA-256 before packaging. On first use, the app copies the bundled assets into app-private storage and verifies them again; the device does not download model files and does not require an unmetered connection. Upstream model metadata declares the model MIT-licensed and describes support for 94 languages. Immutable revision: `ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3`. ONNX asset SHA-256: `4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0`; tokenizer asset SHA-256: `0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39`. Model card and license evidence: [official Hugging Face model card](https://huggingface.co/intfloat/multilingual-e5-small), [Multilingual E5 technical report](https://arxiv.org/abs/2402.05672). The MIT license text is included in the Android notice assets. Exact model provenance is pinned in source; final copyright/redistribution review remains part of the open release inventory.

### Android Hugging Face tokenizer JNI

The Android tokenizer bridge is built from the pinned Rust crate graph in `android-native/app/src/main/rust/Cargo.toml` and `Cargo.lock`. Hugging Face `tokenizers` 0.22.1 is Apache-2.0; `jni` 0.21.1 is dual MIT/Apache-2.0. The Android JNI shared library is compiled from Aksara-owned bridge code with the Android NDK and a 16 KB maximum-page-size linker flag. The jni crate's MIT copyright notice is shipped at `android-native/app/src/main/assets/licenses/jni-MIT.txt`; Apache-2.0 text is shipped separately. Transitive Rust crate licenses remain those declared by their upstream packages; the complete locked dependency graph is retained for license inventory. Canonical texts: [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0.txt), [MIT License](https://opensource.org/license/mit).

### Liquid Touch fluid shaders and Gravity

`LiquidShaders.kt` adapts the curl, vorticity, divergence, pressure and advection steps of [WebGL-Fluid-Simulation](https://github.com/PavelDoGreat/WebGL-Fluid-Simulation) (revision `a2d2929`, MIT License, Copyright (c) 2017 Pavel Dobryakov). The license text ships in the app at `assets/licenses/WebGL-Fluid-Simulation-MIT.txt`. No package is added.

[Matter.js](https://github.com/liabru/matter-js) (`b8ee71c`, MIT) and [Sandspiel](https://github.com/MaxBittker/sandspiel) (`9936e06`, MIT) were studied for their approach. No code from either is included; `GravityWorld.kt` is an original implementation.

## Free Fallback provider marks

Local, monochrome vectors only; nothing is loaded remotely. Names and marks belong to their owners and are used solely to identify the service.

| Provider | Asset | Source and license |
|---|---|---|
| NaraRouter | res/drawable/ic_provider_nararouter.xml | Traced from the reference supplied by the app owner; the lighter blue becomes a lighter white |
| OpenRouter | res/drawable/ic_provider_openrouter.xml | Path unmodified (arc flags written apart, as Android requires) from @lobehub/icons-static-svg 1.107.0 (MIT), "openrouter" |
| Groq | res/drawable/ic_provider_groq.xml | Path unmodified (arc flags written apart, as Android requires) from @lobehub/icons-static-svg 1.107.0 (MIT), "groq" |
| Gemini | res/drawable/ic_provider_gemini.xml | Path unmodified (arc flags written apart, as Android requires) from @lobehub/icons-static-svg 1.107.0 (MIT), "gemini" |
| SEA-LION | res/drawable/ic_provider_sealion.xml | Traced from the official SEA-LION-logo_v2-1.png on sea-lion.ai, which publishes no vector. Light areas only; the smallest islands are left out. No separate license is stated for the logo |
| Cloudflare Workers AI | res/drawable/ic_provider_workers_ai.xml | Paths unmodified (arc flags written apart, as Android requires) from @lobehub/icons-static-svg 1.107.0 (MIT), "cloudflare" |
| CrowLLM | res/drawable/ic_provider_crowllm.xml | Paths unmodified from the official crowllm.com/favicon.svg, without its background tile |
| APIsFreeLLM | res/drawable/ic_provider_apisfreellm.xml | Official apisfreellm.com/favicon.svg: a disc with the letter A. The file names Arial Bold; the cut-out uses the metric-compatible Liberation Sans Bold (SIL OFL 1.1) |
| LLMFaucet | res/drawable/ic_provider_llmfaucet.xml | Traced from the official banner in github.com/llmfaucet/llmfaucet (MIT, Copyright (c) 2026 llmfaucet contributors), which publishes no vector |
| Kilo | res/drawable/ic_provider_kilo.xml | Path unmodified (arc flags written apart, as Android requires) from @lobehub/icons-static-svg 1.107.0 (MIT), "kilocode", with a margin |
| AI Horde | res/drawable/ic_provider_ai_horde.xml | Outline unmodified from github.com/Haidra-Org/haidra-assets (eb08468), haidra-logo/haidra-logo-path.svg, filled. That repository notes that its images may be trademarks of Haidra |
| OVHcloud | res/drawable/ic_provider_ovhcloud.xml | Path unmodified from simple-icons 16.41.0 (CC0-1.0), "ovh"; upstream cites ovh.com/ca/en/newsroom |
| BlockRun | res/drawable/ic_provider_blockrun.xml | Geometry of the official blockrun.ai/icon.svg |

## Additional distribution inventory: separate from the 212-component Maven SBOM

The Android runtime SBOM does not prove that all files shipped in every APK or downloaded after installation have been inventoried. The E5-Small model and tokenizer are build-time downloaded, checksum-pinned APK assets and must appear in the APK asset hash inventory. These remain separate release gates:

| Material | Required evidence before distribution | Status |
|---|---|---|
| Native shared libraries, JNI and prebuilt executables | Exact binary SHA-256, upstream repository/tag/commit, license and corresponding source/offer obligations | Open |
| Ubuntu rootfs and package payloads | Package-level manifest (name/version/source/repository/license), copyright files and source availability for GPL/LGPL packages | Open |
| AI model weights/tokenizers | Exact model revision and hashes, model-specific license/acceptable-use terms, redistribution and commercial-use permission | E5-Small pinned + MIT notice; legal redistribution review open |
| Fonts | Font file inventory, upstream family/version and OFL or other license text | Open |
| Images, icons, avatars and wallpapers | Asset inventory, author/source, permission/license, trademark/brand-use restrictions and hashes | Open |
| Bundled archives, tools and scripts | Component manifest, exact version/revision, license text, source offer and hash | Open |
| Downloaded/optional runtime payloads | Same provenance and license review as bundled content; document install-time/runtime fetch behavior | Open |

A release must not be declared license-cleared until these inventories are generated from the actual release APK and all first-run/downloadable payloads, not only Gradle dependency resolution.

## Cortex workstation: overwritten and separately shipped upstream artifacts

The workstation builder installs Ubuntu's `gh` package, then replaces `/usr/bin/gh` with a Cortex-compatible build of GitHub CLI 2.46.0, using the Aksara safeexec replacement. The dpkg package version and copyright file do not independently describe the actual replacement binary. The Full APK also ships the same replacement as a recovery asset. The inventory now verifies the APK recovery binary, rootfs binary and workstation manifest SHA-256 agree, records the custom origin separately, and explicitly leaves the exact upstream license and transitive Go dependency review open. Upstream source: [cli/cli v2.46.0](https://github.com/cli/cli/tree/v2.46.0); local patch: `android-native/tools/cortex-gh-safeexec`.

The separately shipped pnpm 10.34.7 archive is likewise matched between the APK and rootfs against the workstation manifest. The builder now requires a fixed SHA-512 pin, cross-checked against two independent Corepack packageManager declarations, to agree with registry metadata and downloaded bytes. Upstream: [pnpm registry metadata](https://registry.npmjs.org/pnpm/10.34.7). Preserve exact license notices and inspect bundled dependencies before redistribution clearance.

Other separate payloads still requiring exact-revision/source and license evidence include OpenCode 2.4.0, Hermes and its sealed dependencies, the patched Ubuntu bootstrap/development overlay and the Python wheel. An installed-package list cannot substitute for those reviews. Preserve existing notices and corresponding-source artifacts. Do not infer clearance from a successful hash check.

### Exact upstream project licenses

The shipped `android-native/app/src/main/assets/licenses/CORTEX-WORKSTATION-UPSTREAM.txt` contains the complete upstream license files, with source links and Git blob IDs.

| Component | Source revision | Project license |
|---|---|---|
| Cortex 1.29.1 | [8f0c2c9](https://github.com/ssfuisu/cortex/tree/8f0c2c9408738c95c31bb5fcf73a4d419f15b054) | Apache-2.0 |
| GitHub CLI 2.46.0 | [b54f7a3](https://github.com/cli/cli/tree/b54f7a3bde50df3c31fdd68b638a0c0378a0ad58) | MIT |
| OpenCode 2.4.0 | [44aed4f](https://github.com/anomalyco/opencode/tree/44aed4fd144611879046ae923c25541f913780ad) | MIT |
| Hermes | [8fc0374](https://github.com/NousResearch/hermes-agent/tree/8fc0374447313e276f6b9a2764bfc750190c966a) | MIT |
| pnpm 10.34.7 | [f2c3feb](https://github.com/pnpm/pnpm/tree/f2c3feb5e3464ed8353534536bf78bd4a3ee885a) | MIT |
| python-pptx 1.0.2 | [278b47b](https://github.com/scanny/python-pptx/tree/278b47b1dedd5b46ee84c286e77cdfb0bf4594be) | MIT |

Cortex's Apache-2.0 license applies to the Cortex project, not the entire Ubuntu rootfs. Preserve upstream notices, identify modified files, and meet individual Ubuntu package and bundled dependency license/source obligations (including the patched glibc and development overlay). These project-license findings do not clear every binary or transitive component.

## Content fetched on request

Project Gutenberg book texts and cover images are requested from www.gutenberg.org by the user's device and kept in app-private storage; none is packaged in the APK. Project Gutenberg's own terms apply to them, and copyright status outside the United States depends on the reader's country. No clearance of individual cover images is claimed. The library hero, generated covers, weather scenes, typewriter artwork and typewriter sounds are drawn or synthesised by this repository's own code.

## Maintainer release checklist

- [x] Distinguish missing embedded license text from missing license metadata.
- [x] Identify all 13 entries from the resolved SBOM and record their package coordinates.
- [x] Record the Termux maintainers' Apache-2.0 confirmation for the two terminal libraries.
- [x] Add canonical Apache-2.0 text and third-party notices to Android app assets.
- [x] Verify both notice assets are present in the CI-built APK (Android Source Checks run 47474901937, `android-compile` job).
- [x] Generate exact APK-entry SHA-256 inventory in Android compile CI.
- [ ] Complete manual review of native/rootfs/model/font/image/archive/tool source and license evidence. The automated inventory deliberately does not claim legal clearance; Cortex Ubuntu rootfs per-file expansion remains outstanding.
- [ ] Regenerate the SBOM after the removal of the proprietary Google SDKs and the addition of the integrated modules.
- [ ] Obtain qualified legal review of the AGPL-3.0 distribution obligations before stable/public release.

No legal clearance is claimed by this file. It records available evidence and technical conclusions so unresolved items remain visible rather than being silently assigned a permissive license.