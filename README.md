# Aksara A.I.

Standalone native Android intelligence, creativity and engineering.

Developed by **Shaiful Ridhwan**.

[Releases](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases) · [License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)

## Intelligence

One identity, one Shared Brain and one local-first Unified Memory.

- **Adaptive AI:** automatic inference routing across eligible models.
- **BYOK:** personal model access, not a separate identity.
- **Thinking Mode:** Quick Thinking, Autonomous and Deep Reasoning.
- **Aksara Free Fallback:** NaraRouter, OpenRouter, Groq, Gemini, SEA-LION, Cloudflare Workers AI, CrowLLM and APIsFreeLLM.
- **ChatGPT Plus:** optional authenticated access.
- **Aksara On-Device LLM:** local inference using installed models.
- **Sara:** personal assistant with its own personality, sharing Unified Memory.

## Ecosystem

| Area | Features |
| --- | --- |
| Chat | Memory, attachments, vision, documents and Deep Research |
| Code | Cortex Ubuntu ARM64, Native ELF Loader, Local/SSH workspaces, OpenCode, Hermes, terminal, LSP and debugging |
| Tools | Native System Bridge, Skill Plugins, MCP and 13 Connectors |
| Voice | Voice Chat, dictation, Voice Notes, Reading Mode and Live Translation |
| Aksara HUB | Browser, Sastera, Music Player, Video Editor and Image Generation |
| Interface | Liquid Glass, Dynamic Island, Dashboard and global colors |
| Forge | Development infrastructure, outside the APK |

## Architecture

The Android application owns its identity, memory, context, permissions and execution. Cloud inference uses the dedicated Aksara Native Gateway or an authorized direct provider connection. Local inference runs on the device. No website frontend is required.

| Path | Purpose |
| --- | --- |
| `android-native/` | Android application and runtime modules |
| `gateway/` | Dedicated cloud API backend |
| `forge/` | Development infrastructure |
| `docs/` | Technical reference |

Basic and Full APKs share the same application. Basic downloads the workstation payload; Full includes it.

## Status

| Item | Status |
| --- | --- |
| Native Android application | Confirmed |
| Dedicated gateway configuration | Confirmed |
| Current provider, device and runtime availability | Not confirmed |

Android 12+ · Kotlin · Jetpack Compose · ARM64 Cortex

For build instructions, see [Android development](docs/android-rebuild/TESTING.md).
