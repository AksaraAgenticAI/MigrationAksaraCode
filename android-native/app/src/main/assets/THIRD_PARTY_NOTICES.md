# Third-Party Notices

This application includes the Termux terminal-view and terminal-emulator libraries, version 0.118.0, distributed under the Apache License 2.0. The full license text is included at assets/licenses/Apache-2.0.txt. Upstream license confirmation: https://github.com/termux/termux-app/discussions/4642.

Google ML Kit components are subject to the Google ML Kit Terms of Service (https://developers.google.com/ml-kit/terms), which incorporate the Google APIs Terms of Service (https://developers.google.com/terms). ML Kit processes API input on-device but may contact Google for updates/compatibility and transmits performance and utilization metrics. See the linked terms and Aksara privacy policy for disclosures.

The four Google Maven components identified in the resolved SBOM carry the Android Software Development Kit License Agreement URL in their upstream POM metadata (https://developer.android.com/studio/terms). Their exact coordinates and independent notice cross-checks are recorded in the repository THIRD_PARTY_NOTICES.md. The Android SDK build tools themselves are not bundled in this application.

Local semantic retrieval uses the MIT-licensed intfloat/multilingual-e5-small model and matching tokenizer bundled as APK assets. The Gradle build fetches them from an immutable revision and verifies their pinned SHA-256 values before packaging. On first use, the app copies the already-bundled assets into app-private storage and verifies them again; no model download occurs on the device. Model card and technical report: https://huggingface.co/intfloat/multilingual-e5-small and https://arxiv.org/abs/2402.05672. The MIT license text is included at assets/licenses/MIT.txt.

The local Android tokenizer bridge is built from Hugging Face tokenizers Rust crate 0.22.1 (Apache License 2.0) and jni crate 0.21.1 (MIT/Apache-2.0). The project-built JNI library uses a 16 KB page-alignment linker flag. The full locked Rust dependency graph and individual upstream license metadata are tracked in the repository THIRD_PARTY_NOTICES.md. Apache-2.0 and MIT license texts are included in assets/licenses/.

These notices do not replace the license terms, copyright notices or attribution requirements of other components. See the repository-level THIRD_PARTY_NOTICES.md for the dependency inventory and current review status.