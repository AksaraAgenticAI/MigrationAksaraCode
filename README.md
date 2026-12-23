# Aksara

Aksara is a native Android app that brings AI, personal memory, voice, creative work, reading and software development into one place. Use **Chat** for conversation, documents, images and research. Open **Code** when you want an Ubuntu workspace on the same device.

The app owns your sessions, memory and permissions. Models are interchangeable engines behind it, so switching provider does not change who you are talking to or what Aksara remembers.

Developed by **Shaiful Ridhwan** · Android 12+ · ARM64 · Kotlin · Jetpack Compose

[Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) · [Build from source](#build-from-source) · [License](#license) · [Third-party notices](THIRD_PARTY_NOTICES.md)

## Get started

1. Download `Aksara-Basic-arm64.apk` from a Cortex release and install it on an ARM64 Android device.
2. Open **Chat** to start a conversation. Choose **Quick Thinking**, **Autonomous** or **Deep Reasoning** to set the level of reasoning.
3. For a Linux workspace, open **Settings**, **Cortex** and select **Install Ubuntu**. Aksara downloads and verifies the matching workstation package. You can use Chat without installing Ubuntu.

## What you can do

| Area | What it does |
| --- | --- |
| Chat | Ask questions, work with documents and images, search the web, use Camera Vision and run Deep Research. |
| Memory | Keep facts and preferences on the device across sessions and providers. Review, correct or delete them in Memory Summary. |
| Voice | Dictate messages, hold a live Voice Chat, record Voice Notes, listen to replies in Listening Mode and use Live Translation. Speech recognition uses the Android Speech Engine or the offline Sherpa ONNX Engine. |
| Dashboard | A glass panel beside the live wallpaper with cards for Studio (image and video generation), Weather and Maps, reading shortcuts, and pinned and recent chats. New Chat stays fixed below. Cards for other application modules appear only when the module is part of the build. |
| Reading | Words of Wisdom, free-verse poetry, a novel and the 30 chapters of Beyond the Code, available offline. |
| Today | Opened from Settings: clock and calendar, weather, prayer times, crypto market, GitHub activity and home-screen widgets. |
| Connectors | GitHub, Netlify, Sentry and Notion. Actions that change data ask for approval. |
| Cortex | An optional Ubuntu workstation opened from Settings, with one Terminal, OpenCode, Hermes Agent and SSH workspaces. |

Settings also opens Browser, Literature (with the library and Project Gutenberg), the shared workspace and System Monitor. Every screen follows portrait, landscape, tablet, foldable and split-screen windows.

The Liquid Glass interface, Dynamic Island, themes, icon and font colours, and photo or video wallpapers are shared across the app.

### Feature status

| Status | Features |
| --- | --- |
| Depends on the device | Live wallpaper and full glass effects (Android 13+), speech recognition quality, Cortex performance |
| Depends on a provider or account | Cloud models, Voice Chat, image and video generation, quotas |
| Experimental | On-device inference with Askesis, OCR of scanned documents |
| Not active | Alibaba Cloud (listed as Incoming) |

Generate Video needs a compatible video provider; without one it cannot produce a video. A provider or model appearing in a list does not mean it is online.

## How Aksara handles a request

**Adaptive AI** selects an eligible model for each task using observed reliability and response time. Cloud requests go through the Aksara Native Gateway or an authorised direct connection. You can also bring your own API key or connect ChatGPT Codex. Available tools depend on the selected model and account.

**Aksara Free Fallback** has 13 providers. Nara Router, Open Router, Groq, Gemini, SEA Lion, Cloud Flare and Crow LLM are served by the Aksara Native Gateway. ApisFree LLM, Faucet LLM, Kilo, Horde, OVH Cloud and Block Run are contacted directly by the device over their public endpoints, without an account or a stored key. Only free models are eligible, and the available models vary by provider.

All 13 are available to Adaptive from the first launch, with nothing to approve or switch on. **Context Sharing**, in AI Provider Privacy, decides whether saved conversation and memory may accompany a question. Faucet LLM forwards requests to other services and Horde runs on volunteer computers, so both receive only a standalone question: never history, memory or documents, and never the result of an action that read this device or your workspace.

Adaptive weighs observed speed against observed quality: finished answers, valid actions, valid structured replies, your ratings and a fixed synthetic question sheet. Thinking modes shift that balance. A provider that is out of allowance or unreachable is left alone until it may be asked again, then returns by itself.

**On-device inference** runs locally with an installed model. Askesis is available for evaluation. Start a message with `/local` to keep that request on the device, even if the local model is unavailable.

**Shared Brain** is the single source of Aksara’s identity and product knowledge for every route, including your own API keys, ChatGPT and voice. Each request carries a compact map of the whole app plus the few sections relevant to the question. It is separate from your personal memory.

**Unified Memory** is local-first. On-device E5 retrieval finds related facts by meaning, and Dreaming Memory turns completed conversations into notes you can inspect while the device is idle. Context Sharing controls what saved context Adaptive AI can receive.

**Tool execution** stays under Android’s control. A model can propose an action in response to a natural-language request. Aksara checks the arguments, permissions and required approvals before running it. For example, if you ask how much RAM is available, Aksara can read System Monitor and send the measurement back to the same Adaptive provider when Context Sharing is on. Private connector responses and memory changes stay outside that automatic follow-up.

## Build from source

The standard debug build uses JDK 17 and the [Android toolchain configured in CI](.github/workflows/android-source-check.yml). Run the checked-in Gradle wrapper from the Android project directory.

```sh
cd android-native
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

The Node tests need Node 22 and a few system tools, such as `ssh-keygen` and `clangd`. A test skips itself when its tool is missing, so check first:

```sh
node scripts/check-test-tools.cjs --android
node --test tests/*.test.cjs forge/*.test.cjs
(cd gateway && npm ci && npm test)
```

For the workstation build, see the [Cortex workflow](.github/workflows/aksara-cortex-preview.yml).

## Cortex

Cortex runs Ubuntu 26.04 ARM64 with glibc through the Native ELF Loader, inside the Android app sandbox and without root access, PRoot or a virtual machine. The workstation includes C/C++, Rust, Go, Java, Python with scientific libraries, Node.js, SQLite, Git and FFmpeg.

Commands run as Bash in the Terminal. Engineering requests written in everyday language go to an agent, which waits for your approval. **Cortex Doctor** runs functional checks for Runtime, Development, Package Management and Network, and reports problems without repairing them automatically.

Android still sets the limits. There is no systemd, custom kernel or full container support, some system calls are blocked, and Android may stop processes when memory is low.

## Product knowledge

Edit [contracts/aksara-brain.json](contracts/aksara-brain.json), then run `node scripts/sync-aksara-brain.cjs`. The script updates the Android and gateway copies and the retrieval fixture; CI rejects any copy that is out of date.

## Repository guide

| Directory | Contents |
| --- | --- |
| [android-native/](android-native/) | Android app, Compose interface and runtime modules |
| [gateway/](gateway/) | Native Gateway, provider routing and API handlers |
| [contracts/](contracts/) | Shared product and knowledge definitions |
| [forge/](forge/) | Development and verification tools kept outside the APK |
| [docs/](docs/README.md) | Engineering references and design notes |

## License

Original Aksara code is available under the [MIT license](LICENSE). The APK combines it with GPL-3.0 and AGPL-3.0 modules, so published APKs are distributed under the [GNU AGPL, version 3](LICENSES/AGPL-3.0.txt). See the [third-party notices](THIRD_PARTY_NOTICES.md).
