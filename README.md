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

**Cortex**: an Ubuntu terminal and coding agents on the phone.

![Cortex in the Liquid Glass, Light and Dark themes](docs/screenshots/cortex.webp)

## Get started

1. Install `Aksara-Basic-arm64.apk` from [Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) on an ARM64 Android device.
2. Open **Chat** and ask something.
3. For Linux, open **Settings**, **Cortex** and select **Install Ubuntu**. Chat works without it.

Later versions install from **Settings**, **Update**. Aksara checks only when you ask.

## Features

- **Chat**: attachments, web search, Deep Research, connectors and three levels of thinking. ILMU AI by YTL Labs in Malaysia answers first, with free providers behind it, or use your own API key.
- **Memory**: facts and preferences stay on the device, across sessions and providers. Read, correct or delete them at any time.
- **Voice**: dictation, live voice chat, voice notes and translation.
- **Offline**: Askesis, a small language model of about 105 MB, answers without internet.
- **Applications**: Mochy, Stream, Editor, Studio, Today, Crypto, Browser, Warden, Gutenberg, Philosophy, Typewriter and Literature. Nothing else needs installing.
- **Cortex**: Ubuntu 26.04 with a terminal, development tools and OpenCode, without root.
- **Interface**: Liquid Glass, Light and Dark themes, Dynamic Island and living wallpapers, in English or Malay.
- **Privacy**: history and memory are encrypted on the device, and actions that change data ask first. Text sent to a cloud provider falls under that provider's policy.

Every feature, its limits and what happens to a request are in [Features and how they work](docs/FEATURES.md).

## Build from source

Use JDK 17 and the [Android toolchain configured in CI](.github/workflows/android-source-check.yml).

```sh
cd android-native
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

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
