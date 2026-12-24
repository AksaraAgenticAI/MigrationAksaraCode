# Aksara

Aksara is a native Android app that brings AI, personal memory, voice, creative work, reading and software development into one place. Use **Chat** for conversation, documents, images and research. Open **Code** when you want an Ubuntu workspace on the same device.

The app owns your sessions, memory and permissions. Models are interchangeable engines behind it, so switching provider does not change who you are talking to or what Aksara remembers.

Developed by **Shaiful Ridhwan** · Android 12+ · ARM64 · Kotlin · Jetpack Compose

[Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) · [Screens](#screens) · [Features](#features) · [Build from source](#build-from-source) · [License](#license) · [Third-party notices](THIRD_PARTY_NOTICES.md)

### Why hide your agents? Ours have commit history.

Aksara is designed and directed by **Shaiful Ridhwan** and **李珍娜**, and built with **Claude** and **Codex**. The humans make the decisions. The agents write code, break things, and fix them. It's all in the git log.

## Screens

Every screen comes in three themes: Liquid Glass, Light and Dark, shown here in that order.

**Main Chat**: ask a question, attach a file or start talking.

![Main Chat in the Liquid Glass, Light and Dark themes](docs/screenshots/main-chat.webp)

**Explore Aksara**: open the menu to reach every application, with your chats below.

![Explore Aksara in the Liquid Glass, Light and Dark themes](docs/screenshots/explore-aksara.webp)

**Cortex**: an Ubuntu terminal and coding agents on the phone.

![Cortex in the Liquid Glass, Light and Dark themes](docs/screenshots/cortex.webp)

**Explore Cortex**: accounts, packages, health checks and storage for the workspace.

![Explore Cortex in the Liquid Glass, Light and Dark themes](docs/screenshots/explore-cortex.webp)

## Get started

1. Download `Aksara-Basic-arm64.apk` from [Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) and install it on an ARM64 Android device.
2. Open **Chat** to start a conversation. Choose **Quick Thinking**, **Autonomous** or **Deep Reasoning** to set the level of reasoning.
3. For a Linux workspace, open **Settings**, **Cortex** and select **Install Ubuntu**. Aksara downloads and verifies the matching workstation package. You can use Chat without installing Ubuntu.

Later versions install from inside the app: open **Settings**, **Update** and select **Check for Updates**. Aksara checks only when you ask, and verifies the checksum, package, signing certificate and version before Android asks you to confirm.

## Features

### Chat and AI

- **Conversation** with streamed answers. Stop, retry an incomplete answer, undo the last turn, or long-press a message for its details.
- **Attachments**: a photo from the phone's own camera app, pictures, documents, connector content and Smart Clipboard. DOCX and text are read on the device; OCR covers the first three pages of a scanned PDF.
- **Web Search** for questions that need current information, and **Deep Research**, which studies a topic from three angles and writes a report with its sources.
- **Thinking modes**: Quick Thinking, Autonomous and Deep Reasoning change the effort, not the personality.
- **Your own access**: bring an API key for OpenAI, Anthropic Claude, Google Gemini, DeepSeek, OpenRouter, Groq or Mistral AI, or connect ChatGPT Codex.
- **Askesis**, a small language model of about 105 MB that you can download to chat without internet.
- **Connectors** for GitHub, Netlify, Sentry and Notion. Actions that change data ask for approval.

### Memory

- **Unified Memory** keeps facts and preferences on the device, across sessions and providers.
- **Memory Summary** shows what is remembered. Read, correct or delete it there.
- **Dreaming Memory** turns finished conversations into notes while the device is idle, and keeps their source.

### Voice

- **Microphone** for dictation, **Voice Chat** for a live two-way conversation, **Voice Notes** with transcripts, and **Listening Mode** to hear replies.
- Two speech engines: the Android Speech Engine and the offline Sherpa ONNX Engine.
- **Live Translation** on the device between ten languages. Languages other than Malay and English need a downloaded pack.

### Explore Aksara

| Application | What it does |
| --- | --- |
| Mochy | Plays music from online sources and from the phone, with lyrics, a queue, downloads and background playback. |
| Stream | Watches videos and channels, with subscriptions, playlists, a popup player and background audio. Its screens follow Aksara's theme and wallpaper. |
| Editor | Edits video on several tracks, with effects, transitions, captions and keyframes, and exports on the phone. |
| Studio | Generates images from a prompt. Generating video needs a compatible provider. |
| Weather | Shows the forecast as an animated scene, hour by hour and day by day. |
| Today | Clock and calendar, prayer times with the Hijri date, crypto prices, GitHub activity, a map and home-screen widgets. |
| Browser | Tabs, bookmarks, incognito and downloads, with ads blocked from the start. |
| Warden | Blocks network access per app and filters domains. It starts only after you allow Android's VPN request. |
| Gutenberg | Classic public-domain books, downloaded for reading offline. |
| Philosophy | Words of Wisdom: sourced quotations in eight categories, from Stoicism to Islamic Philosophy. |
| Typewriter | A quiet page with a moving carriage, a bell and strike-over. Exports text and PDF. |
| Literature | Puisi Gaya Bebas, free-verse poetry by Shaiful Ridhwan, and the novel *Antara Cahaya dan Gelap*. |

These applications are part of Aksara; nothing else needs installing. Mochy, Stream, Editor, Browser and Warden are built from open-source projects, listed with their exact versions in the [upstream registry](docs/integrations/UPSTREAM_REGISTRY.md). What is present, limited or left out is in the [feature parity list](docs/integrations/FEATURE_PARITY.md).

### Cortex

- One **Terminal** for Bash commands and interactive programs on Ubuntu ARM64.
- **OpenCode** and **Hermes Agent** for engineering requests in everyday language, with your approval.
- **SSH** workspaces with pinned host keys, and GitHub through its own command-line sign-in.
- **Packages**, **Doctor**, **Keyboard** and **Storage** pages for the workspace.

### Interface

- **Liquid Glass** panels that refract the wallpaper behind them, plus Light and Dark themes.
- **Dynamic Island**, one place for running work, music, time and Stop.
- **Liquid Touch** moves water over the Main Chat wallpaper under your finger. **Gravity** drops the chat bubbles when you shake the phone, and **Reverse Gravity** pulls them back.
- Built-in, photo, video and live wallpapers, with separate icon and font colours.
- English or Malay, and layouts for portrait, landscape, tablets, foldables and split screen.

### Privacy

- History, drafts and memory are encrypted on the device, and keys are protected by the Android Keystore.
- **Vault** can lock the app with the device's own authentication.
- Text sent to a cloud provider falls under that provider's policy. A JSON export is plain text.

### Feature status

| Status | Features |
| --- | --- |
| Depends on the device | Live wallpaper and full glass effects (Android 13+), speech recognition quality, Cortex performance |
| Depends on a provider or account | Cloud models, Voice Chat, image and video generation, quotas |
| Experimental | OCR of scanned documents |
| Not active | Alibaba Cloud (listed as Incoming) |

A provider or model appearing in a list does not mean it is online.

## How Aksara handles a request

**Adaptive AI** selects an eligible model for each task using observed reliability and response time. Cloud requests go through the Aksara Native Gateway or an authorised direct connection. You can also bring your own API key or connect ChatGPT Codex. Available tools depend on the selected model and account.

**Aksara Free Fallback** has 13 providers. Nara Router, Open Router, Groq, Gemini, SEA Lion, Cloud Flare and Crow LLM are served by the Aksara Native Gateway. ApisFree LLM, Faucet LLM, Kilo, Horde, OVH Cloud and Block Run are contacted directly by the device over their public endpoints, without an account or a stored key. Only free models are eligible, and the available models vary by provider.

All 13 are available to Adaptive from the first launch, with nothing to approve or switch on. **Context Sharing**, in AI Provider Privacy, decides whether saved conversation and memory may accompany a question. Faucet LLM forwards requests to other services and Horde runs on volunteer computers, so both receive only a standalone question: never history, memory or documents, and never the result of an action that read this device or your workspace.

Adaptive weighs observed speed against observed quality: finished answers, valid actions, valid structured replies, your ratings and a fixed synthetic question sheet. Thinking modes shift that balance. A provider that is out of allowance or unreachable is left alone until it may be asked again, then returns by itself.

**On-device inference** runs locally with an installed model. Askesis is a separate download and answers short text chats on the CPU. Start a message with `/local` to keep that request on the device, even if the local model is unavailable.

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

## How Cortex works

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
