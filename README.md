# Aksara

<img src="android-native/app/src/main/res/drawable-nodpi/bisik_brand.webp" width="112" alt="Bisik, Aksara’s official cream and caramel fennec fox mascot">

**Bisik** is Aksara’s official mascot and primary visual identity. His animations in the header follow what Aksara is really doing: he reads, searches, writes, listens, stretches and yawns. He is Aksara’s own character, drawn in Blender from the owner’s rig; the idea of a companion in the chat header came from Muse.ai. Sara remains the separate [voice character](docs/SARA_ENGINE.md), and Cortex retains its own identity. [Origin, branding and animation](docs/BISIK_BRANDING.md).

Aksara is a native Android app that brings AI, personal memory, voice, creative tools, reading and software development into one place. **Chat** is for conversation, documents, images and research. **Code** is an Ubuntu workspace on the same phone.

The app owns your conversations, memory and permissions. AI models are interchangeable engines behind it: changing the provider does not change who you are talking to or what Aksara remembers.

Developed by **Shaiful Ridhwan** · Android 12+ · ARM64 · Kotlin · Jetpack Compose

[Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) · [Screens](#screens) · [Get started](#get-started) · [Features](#features) · [Privacy](#privacy) · [Build from source](#build-from-source) · [License](#license)

### Why hide your agents? Ours have commit history.

Aksara is designed and directed by **Shaiful Ridhwan** and **李珍娜**, and built with **Claude** and **Codex**. The humans make the decisions. The agents write code, break things, and fix them. It's all in the git log.

## Screens

New installs and resets use warm cream **Light**. Choose **Dark** or **Liquid Glass** in Settings → Customize. Updates preserve your selected theme. See the [workspace guide](docs/WORKSPACE_GUIDE.md) for current routes and changes by build.

| Main Chat | Explore Aksara | Cortex | Explore Cortex |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/main-chat.webp" width="200" alt="Main Chat (historical screenshot before the Bisik identity hotfix)"> | <img src="docs/screenshots/explore-aksara.webp" width="200" alt="Historical Explore Aksara screenshot before the direct workspace routes"> | <img src="docs/screenshots/cortex.webp" width="200" alt="The Cortex terminal running Ubuntu 26.04 on aarch64 through the Native ELF Loader"> | <img src="docs/screenshots/explore-cortex.webp" width="200" alt="Explore Cortex with ten cards for the workspace and the tutorials below"> |
| Ask, attach a file or talk | Explore applications (historical) | Ubuntu in the terminal | Tools and tutorials for the workspace |

The default static wallpaper for Liquid Glass is **The Stillness of Ivory**, the owner-supplied cream artwork, with automatic dark icon and font ink on that artwork. Static wallpapers and imported photos are available in Settings → Customize → Wallpaper. Android system live wallpaper remains a separate option. Valid saved static selections stay in place.

The screenshots above are historical; see the workspace guide for current routes and evidence. Light and Dark themes are in Settings, Customize.

## Get started

1. Install `Aksara-Basic-arm64.apk` from [Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) on an ARM64 phone with Android 12 or later.
2. Open **Chat** and ask something. No account or API key is needed.
3. If you want Linux, choose **Code** in the bottom bar and tap **Install Ubuntu**. Use Wi-Fi: the download is about 1.8 GB and needs about 10 GB of free space. Chat works without it.

Later versions install from **Settings**, **Update**. Aksara looks for one only when you ask.

## Features

**Chat | Code | Core | Explore**

Open **Core** for Persona.md, Dreaming Memory, Graph, ILMU, Aksara Free Fallback, Askesis and E5. Change Thinking Mode in the Chat composer. Open **Explore** for Aksara Playground and Cortex Ubuntu LTS. The Chat dashboard holds conversations and the Code dashboard holds tutorials.

### Chat and AI

- **ILMU by YTL AI Labs, Malaysia** answers first, with nothing to set up. It is on trial: part of it is paid, with a spending limit shared by everyone, and part comes from the monthly tokens of its Claw Free plan. Settings → Usage shows how much is left.
- **Aksara Free Fallback** takes over when ILMU cannot answer: 11 free providers, chosen by how well and how fast they have been answering.
- **Thinking Mode**: Quick Thinking, Autonomous or Deep Reasoning. It changes the depth of an answer, not the personality.
- **Web Search** for current facts, and **Deep Research** for a report with its sources.
- **Files and pictures**: attach photos, PDF, DOCX and tables, or ask for a PDF, document, slides, spreadsheet, web page or picture.
- **Actions in plain words**: the weather, prayer times, a song to play, the phone's battery or something to remember. Actions that change data ask first.
- **Your own access**: bring an API key for OpenAI, Anthropic Claude, Google Gemini, DeepSeek, OpenRouter, Groq or Mistral AI.
- **Connectors** for GitHub, Netlify, Sentry and Notion.
- **Askesis**, an optional language model of about 105 MB, answers short text chats on the phone without internet.

### Memory

Aksara keeps facts and preferences on the phone, across conversations and providers. **Dreaming Memory** turns finished conversations into notes while the app is open and quiet. You can read, correct or forget every note, and see which ones an answer used.

### Voice

Dictation, **ILMU Voice Chat** with real-time ASR, Adaptive inference that is spoken from its first sentence, Malay (default), English and Mandarin language selection, and two female voices, **Voice Notes**, **Listening Mode** and on-device translation between ten languages. ILMU AI is the default speech recognition and synthesis engine across speech input, Voice Notes, Voice Chat, Listening Mode, book narration and Live Translation; Android Speech and Sherpa remain offline/fallback options.

**Sara**, a 3D character, gives the voice a face: her lips follow the sound, her face and body follow the mood, and she dances to Mochy's songs, on her own or after your finger. Her model is "Victoria Rubin", a CC0 VRoid sample model by pixiv Inc.; the engine that moves, draws and films her is Aksara's own. [Origin, engine and what has been verified](docs/SARA_ENGINE.md).

### Explore Aksara

Ask in Chat or Voice Chat to open an app, search in it or save a draft, poem, Studio prompt or empty video project. A save is shown first and needs your tap.

| Application | What it is for |
| --- | --- |
| Mochy | Music, with lyrics; Sara dances to its beat |
| Stream | Videos and channels |
| Editor | Video projects |
| Studio | Pictures from a description; video needs a compatible provider |
| Today | Weather, prayer times and the date |
| Crypto | Bitcoin prices and news, nothing to buy or sell |
| Browser | The web, with ads blocked |
| Warden | Network protection for each app |
| Gutenberg | Classic books, also read aloud |
| Philosophy | Words of Wisdom, with their sources |
| Typewriter | Drafts and pages |
| Literature | Puisi Gaya Bebas and the novel *Antara Cahaya dan Gelap* |
| Games | Ordinary Puzzles, a number logic game |

All of them are part of Aksara. Nothing else needs installing.

### Changes by build

Editor (Concat) handles video projects and Typewriter handles documents. The former Video, Office, Learning and World native workspaces have been removed. See [workflows and limitations](docs/WORKSPACE_GUIDE.md#changes-by-build).

### Cortex

Ubuntu 26.04 ARM64 runs inside the app's own sandbox, without root or a virtual machine. One terminal takes Bash commands, and **OpenCode** takes engineering tasks in everyday language after you approve them. It works freely inside its project and asks before commands and before files outside it. Ubuntu comes with C/C++, Rust, Go, Java, Python, Node.js, Git and FFmpeg, and has pages for SSH, GitHub, Projects, Backup, Packages, Doctor, Keyboard and Storage.

Android still sets the limits: there is no systemd or full container support, and the system may stop processes when memory is low.

### Interface

**Bisik**, the fennec mascot, reflects activity in the workspace header. **Dynamic Island** shows progress and controls. Aksara includes Liquid Glass panels that bend the wallpaper behind them, static in-app wallpapers, and home-screen widgets. The app is in English or Malay and adapts to landscape, tablets and split screen. Separate Android system live wallpapers and the full glass effect need Android 13 or later.

Every feature, its limits and the way a request is handled are in [Features and how they work](docs/FEATURES.md).

## Privacy

- Aksara works right after installation, without an account. Each phone registers itself in the background with a key from its secure hardware, and gets access to the gateway one hour at a time.
- Conversations, drafts and memory are encrypted on the phone, and keys are protected by the Android Keystore.
- A question to a cloud model leaves the phone, with the parts of your history and memory that it needs. **Context Sharing** in Privacy turns that extra context off. The provider's own policy applies to what it receives.
- A web search sends its search words to a search service.
- Aksara can be locked with the phone's own fingerprint, face or PIN. **Backup & Restore** makes one file, encrypted with your password. An interrupted restore goes back to what was there before.

## Build from source

Use JDK 17 and the [Android toolchain configured in CI](.github/workflows/android-source-check.yml).

```sh
cd android-native
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The gateway and contract tests need Node 22; see [Running the Node tests](docs/FEATURES.md#running-the-node-tests).

## Repository guide

| Directory | Contents |
| --- | --- |
| [android-native/](android-native/) | Android app, Compose interface and runtime modules |
| [gateway/](gateway/) | Native Gateway: provider routing, ILMU and web search |
| [contracts/](contracts/) | Shared Brain, provider list and release definitions |
| [Replica skills](forge/replica/README.md) | Eleven development skills for evaluating and porting Explore apps, including a read-only Muse.ai trial |
| [forge/](forge/) | Development and verification tools kept outside the APK |
| [scripts/](scripts/) | Generators and source checks |
| [tests/](tests/) | Contract tests across the app and the gateway |
| [docs/](docs/README.md) | Engineering references and design notes |

Before changing anything, read the [repository instructions](AGENTS.md).

## License

Original Aksara code is available under the [MIT license](LICENSE). The APK combines it with GPL-3.0 and AGPL-3.0 modules, so published APKs are distributed under the [GNU AGPL, version 3](LICENSES/AGPL-3.0.txt). See the [third-party notices](THIRD_PARTY_NOTICES.md).
