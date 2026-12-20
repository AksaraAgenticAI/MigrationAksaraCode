# Aksara

Aksara is a native Android app for conversation, creative work and software development. Use **Chat** to work with documents, images and voice. Open **Code** to run an Ubuntu workspace on the same device.

Developed by **Shaiful Ridhwan** · Android 12+ · ARM64 · Kotlin · Jetpack Compose

[Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) · [Build from source](#build-from-source) · [License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)

## Get started

1. Download `Aksara-Basic-arm64.apk` from a Cortex release and install it on an ARM64 Android device.
2. Open **Chat** to start a conversation. Choose **Quick Thinking**, **Autonomous** or **Deep Reasoning** to set the level of reasoning.
3. For a Linux workspace, open **Code** and select **Install Ubuntu**. Aksara downloads and verifies the matching workstation package. You can use Chat without installing Ubuntu.

## What you can do

The Liquid Glass interface brings Chat and Code together. The Dashboard provides quick access to tools, and the Dynamic Island shows ongoing activity.

| Area | What it does |
| --- | --- |
| Chat | Ask questions about attachments, analyse images, work with documents and run Deep Research. |
| Code | Manage tasks and terminal sessions in Cortex. Work locally or over SSH, with OpenCode and Hermes available through the workstation. |
| Voice | Dictate messages, record voice notes, use Voice Chat and Live Translation, or listen in Reading Mode. |
| Aksara Hub | Open Browser, Literature, Music Player, Video Editor or Image Generation. |
| Skills and connectors | Apply a skill to a task or connect to a service through the Model Context Protocol (MCP). The 13 built-in connectors include GitHub, Netlify, Sentry, Notion and Google Workspace services. |
| Sara | Talk to a personal assistant that shares Aksara’s Unified Memory. |

## How Aksara handles a request

**Adaptive AI** selects an eligible model for each task using observed reliability and response time. Cloud requests go through the Aksara Native Gateway or an authorised direct connection. You can also bring your own API key or connect ChatGPT Codex. Available tools depend on the selected model and account.

**Aksara Free Fallback** supports Gemini, Groq, Cloudflare Workers AI, OpenRouter, SEA-LION, CrowLLM, APIsFreeLLM and NaraRouter. The available models vary by provider.

**On-device inference** runs locally with an installed model. Askesis is available for evaluation. Start a message with `/local` to keep that request on the device, even if the local model is unavailable.

**Shared Brain** supplies Aksara’s identity and product knowledge. **Unified Memory** keeps your saved facts and preferences on the device across sessions and providers. You can review, correct or delete entries. Context Sharing controls what saved context Adaptive AI can receive.

**Tool execution** stays under Android’s control. A model can propose an action in response to a natural-language request. Aksara checks the arguments, permissions and required approvals before running it. For example, if you ask how much RAM is available, Aksara can read System Monitor and send the measurement back to the same Adaptive provider when Context Sharing is on. Private connector responses and memory changes stay outside that automatic follow-up.

## Build from source

The standard debug build uses JDK 17 and the [Android toolchain configured in CI](.github/workflows/android-source-check.yml). Run the checked-in Gradle wrapper from the Android project directory.

```sh
cd android-native
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

For the workstation build, see the [Cortex workflow](.github/workflows/aksara-cortex-preview.yml). Cortex runs Ubuntu 26.04 ARM64 through the Native ELF Loader without root access or PRoot.

## Repository guide

| Directory | Contents |
| --- | --- |
| [android-native/](android-native/) | Android app, Compose interface and runtime modules |
| [gateway/](gateway/) | Native Gateway, provider routing and API handlers |
| [contracts/](contracts/) | Shared product and knowledge definitions |
| [forge/](forge/) | Development and verification tools kept outside the APK |
| [docs/](docs/) | Engineering references and design notes |
