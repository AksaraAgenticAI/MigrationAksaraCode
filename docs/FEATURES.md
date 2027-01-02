# Aksara features and how they work

The [README](../README.md) introduces the app. This page has the detail: every feature, how a request is handled, and how Cortex runs.

## Features

**Bisik** is the official mascot and product visual identity, not another AI model. Its header animation follows native activity and interaction states, with loops and entrances of his own for every kind of work, seven things he does at rest, ears that lie flat and swing late, a body that gives way in a hop, eyes that look, and 32 fps clips produced from the original rig. Sara uses two-bone idle arm targeting, independent digit and thumb motion with wrist follow-through in the existing VRM actor. Sara is a separate voice avatar; Cortex retains its own logo. See [Bisik branding](BISIK_BRANDING.md).

### Chat and AI

- **Conversation** with streamed answers. Stop, retry an incomplete answer, undo the last turn, or long-press a message for its details.
- **Attachments**: a photo from the phone's own camera app, pictures, documents and Smart Clipboard, in one list. DOCX and text are read on the device; OCR covers the first three pages of a scanned PDF.
- **Web Search**, described in the Chat Dashboard, for questions that need current information, with its sources listed under the answer. ILMU can also search the web by itself and names the sites it used. **Deep Research** studies a topic from three angles and writes a report with its sources.
- **Thinking modes**: Quick Thinking, Autonomous and Deep Reasoning change the effort, not the personality.
- **Your own access**: bring an API key for OpenAI, Anthropic Claude, Google Gemini, DeepSeek, OpenRouter, Groq or Mistral AI.
- **ILMU**: the main provider by YTL AI Labs in Malaysia, on trial. It answers first without any setup, within daily, weekly and monthly spending limits shared by everyone and the monthly tokens of its Claw Free plan; otherwise the free providers answer. What is left is shown in percent in Settings → Usage and in Core → ILMU.
- **Askesis**, a small language model of about 105 MB that you can download to chat without internet.
- **Connectors** for GitHub, Netlify, Sentry and Notion. Actions that change data ask for approval.

### Memory

- **Unified Memory** keeps facts and preferences on the device, across sessions and providers.
- **Dreaming Memory** turns finished conversations into notes while the app is open and quiet, and shows everything Aksara remembers: what you said, what came from AI answers, and where each came from. Correct or forget any of it, and settle answers that disagree. Open a dream to see what it learned. People you introduce by name and relation have their own page, and are sent to an AI provider only when a question is about them. A birth date stays on the phone; only the age is sent. An answer's Details show which notes it used. It keeps everything it learns, with no limit on the number of notes. Notes are sorted by what they are about into everyday topics, and an idea you state yourself is kept as your idea, never as a fact. A note that fits no topic clearly stays without one.
- **Graph** in Core is a web with Bisik living on it, and its card says how many works, parts and memories it holds. Open Source shows the works inside Aksara with their licence and developer, the people and tools behind it, and what Aksara made of Sara and Bisik. Explore shows how its parts work together. Memory joins topics, memories and the chats they came from. Press a node and it becomes the middle of a web of its own, with a card of what it holds and the sources. Everything is worked out on the phone.
- **About Me** is an optional form for your name, language, answer style, work and interests.

### Voice

- **Voice Chat** uses real-time PCM16 over the Aksara Netlify Server WebSocket to ILMU ASR; the Adaptive inference route (ILMU GLM by default) produces each turn, and ILMU TTS streams spoken output, starting with the first complete sentence while the rest is still being written. The Autonomous Thinking Mode thinks less in Voice Chat than in Chat, because it is heard as silence; Deep keeps its full reasoning. It is turn-based, not a direct speech-to-speech model. The phone itself hears when somebody speaks and sends nothing else; speaking over an answer pauses it, and only a real question replaces it ([how](VOICE_CHAT.md)). There are two female voices and a speed of 0.80× to 1.20×. The conversation goes on when you leave its page or Aksara, until you touch Stop in the Dynamic Island or the notification.
- **Dictation** (hold the voice button; its Microphone row is hidden from the Audio menu for now), **Voice Notes**, **Listening Mode** and Gutenberg reading preserve their own audio lifecycles. ILMU ASR/TTS are the primary and default speech engines across these modules; Android Speech, bundled offline Sherpa recognition and local phone speech are secondary fallback/offline paths and explicit local engine choices remain respected. ILMU Voice Data is a switch in Privacy, on by default: off keeps audio and reading text on the phone, and Voice Chat asks to turn it on; microphone permission and active feature use still govern capture. Saved recordings stay local unless transcription to the cloud is explicitly requested.
- **Live Translation** retains its local translation models and language packs; speech capture and supported spoken output use ILMU by default, respecting explicit local/private choices. Languages other than Malay and English need a downloaded pack for the offline translation path.

- **Sara** is the character of the voice, built on a CC0 VRoid sample model. Her face, lips, hands, steps, skirt and camera are driven by Aksara's own engine. In a song she dances single moves and whole phrases chosen by the kind of song and by verse or chorus, and follows a finger drawn over her: left, right, up for a hop, down to bend her knees, round to turn. When nobody needs her she plays on her own. The camera moves round, above and along with her; see [origin, engine and evidence](SARA_ENGINE.md).

### Explore — Aksara

Thirteen applications open from Explore. Discovery lists registered
sources without opening their records; reading and disclosing a saved record
still depend on availability, context settings and explicit approval.

| Application | What it does |
| --- | --- |
| Mochy | Plays music from online sources and from the phone, with lyrics, a queue, downloads and background playback. Name a song or an artist in Chat and it plays. |
| Stream | Watches videos and channels, with subscriptions, playlists, a popup player and background audio. Its screens follow Aksara's theme and wallpaper. |
| Editor | Edits video on several tracks, with effects, transitions, captions and keyframes, and exports on the phone. An image or video from Studio opens in it as a new project. |
| Studio | Generates images from a prompt. Generating video needs a compatible provider. |
| Today | The weather now with its forecast hour by hour and day by day, prayer times on the line of the day, the date with its Hijri date, the next public holiday and home-screen widgets. |
| Crypto | Bitcoin in US dollars and ringgit with a chart of a day, a week, a month or a year, the prices of the coins on the SC Malaysia list with their Shariah status, and news headlines that open in Browser. Nothing is bought or sold. |
| Browser | Tabs, bookmarks, incognito and downloads, with ads blocked from the start. |
| Warden | Blocks network access per app and filters domains. It starts only after you allow Android's VPN request. |
| Gutenberg | Classic public-domain books, downloaded for reading offline. |
| Philosophy | Words of Wisdom: sourced quotations in eight categories, from Stoicism to Islamic Philosophy. |
| Typewriter | A quiet page with a moving carriage, a bell and strike-over. Save or share editable DOCX and plain text without struck characters, or PDF with the paper appearance. Attach a DOCX to Chat to read its text. |
| Literature | Puisi Gaya Bebas, free-verse poetry by Shaiful Ridhwan, and the novel *Antara Cahaya dan Gelap*. |
| Games | A card with its own list, ready for more games. The first is Ordinary Puzzles: pull every number into a line as long as the number, cover every dot and let no lines cross. Five practice boards and 689 puzzles in four sizes, without the Internet. Progress is kept on the phone and is part of Settings in a backup; Merge adds solved puzzles and removes none. |

These applications are part of Aksara; nothing else needs installing. Mochy, Stream, Editor, Browser and Warden are built from open-source projects, listed with their exact versions in the [upstream registry](integrations/UPSTREAM_REGISTRY.md). What is present, limited or left out is in the [feature parity list](integrations/FEATURE_PARITY.md).

### Cortex

- One **Terminal** for Bash commands and interactive programs on Ubuntu ARM64.
- **OpenCode** for engineering requests in everyday language, with your approval. Ordinary project edits and verified local inspections such as `ls` can proceed directly. Other commands, sensitive files and access outside the project can require a decision. The card shows the command or path. It uses a project's instructions and skills, not its OpenCode settings.
- **SSH** workspaces with pinned host keys, and GitHub through its own command-line sign-in.
- **Packages**, **Doctor**, **Keyboard** and **Storage** pages for the workspace.

### Interface

- **Light Mode** uses warm cream and dark ink on fresh installs and reset. Dark and **Liquid Glass** remain available; Glass panels refract the wallpaper behind them. Integrated modules release their wallpaper bitmap cache on returning to a flat theme and load the selected artwork again when Glass returns.
- **Dynamic Island**, one place for running work, time and Stop. It shows backup, restore, Cortex backup and Gutenberg downloads too. It also controls the song or video that is on: swipe to change it, drag its time line, or jump ten seconds in a video.
- **Chat controls the player too**: ask to pause, play, skip or move forward, or what is playing.
- Fluidity keeps responsive navigation and interaction motion; decorative fluid, gravity, and gyro effects have been retired.
- Static built-in and imported photo wallpapers, with The Stillness of Ivory as the default and black default icon/font ink on cream. No in-app Living or Video wallpaper choices. Android system live wallpapers remain a separate choice.
- English or Malay, and layouts for portrait, landscape, tablets, foldables and split screen.

### Privacy

- History, drafts and memory are encrypted on the device, and keys are protected by the Android Keystore.
- There is no account. Each phone registers itself in the background with a key from its secure hardware and gets access to the gateway one hour at a time. How it works, and what it does not prove: [Aksara Sentinel](AKSARA_SENTINEL.md).
- After Aksara has read a page, a search result, a connector or an attached file, a task for the coding agent waits for your approval of its exact text.
- **Delete Local Chat Data** also removes the files made in chats and the phone's gateway key. It asks you to stop a running task first.
- Settings → Usage shows this week, last week and cumulative activity from the first participating phone. Phone counts are estimates. In a small group public totals may reveal individual activity. No content, amounts of money or figures per phone.
- **Vault** can lock the app with the device's own authentication.
- Text sent to a cloud provider falls under that provider's policy. A JSON export is plain text.
- **Backup recovery** keeps a device-encrypted undo generation while a restore changes multiple stores. An interruption before completion restores the previous generation before its data is opened. If recovery cannot finish, the app retains the journal, shows the reason and offers Retry. After a fresh start the owner can also choose **Start without this data**: the parts being restored start empty, and both they and the undo copy stay on the phone, so old and new data are never mixed; portable backups still use the owner's passphrase and keep their existing format.

### Feature status

| Status | Features |
| --- | --- |
| Depends on the device | Android system live wallpapers and full glass effects (Android 13+), speech recognition quality, Cortex performance |
| Depends on a provider or account | Cloud models, Voice Chat, image and video generation, quotas |
| Experimental | OCR of scanned documents |
| Trial | ILMU (needs its key on the gateway) |
| Not active | Aksara Dive Deeper: cancelled design, not a deployed autonomous device-control engine |

A provider or model appearing in a list does not mean it is online.

## More screens

These earlier screenshots predate the current navigation. See the [workspace guide](WORKSPACE_GUIDE.md) for current routes, Bisik and branding.

**Explore**: the Aksara Playground tab opens the application categories; the separate Chat dashboard holds saved chats. The Cortex Ubuntu LTS tab opens the Cortex categories.

![The Explore Aksara menu, before the Games card was added](screenshots/explore-aksara.webp)

**Cortex Ubuntu LTS tab in Explore**: accounts, packages, health checks and storage for the workspace.

**Shared Brain** — Questions spanning multiple features can retrieve more than six relevant sections. The local model selects complete sections that fit its context. A registration describes what can be read. Only a completed action confirms a transfer, edit or export.

**Explore discovery** — Ask Chat which Explore sources it can read. The native registry lists available destinations and the kind of information each reader supports. It does not open projects, inspect saved data or authorize sharing. A listed reader can still have no data.

**Explore contents from Chat**: with Context Sharing enabled, a provider can propose a bounded read of one named module, such as a poem title in Literature or a Typewriter draft. Aksara reads the actual module source, asks which record when ambiguous, and asks before private content is sent to the originating provider. Published poems, Gutenberg, Words of Wisdom, Today and Crypto are read without asking. Your own drafts and poems are read without asking when ILMU answers, and ask when a fallback provider or your own key does. Browser, Warden, Studio, Editor, player and Cortex information always asks. The result is not replayed through another provider or harvested by Dreaming Memory. Isolated /umum, private/local and attached-file turns do not offer this read. Metadata-only sources are explicitly labelled, including media session, project, normal-browser and Warden status; unavailable content is never invented.

**Open and save from Chat and Voice Chat**: ask in your own words. Every one of the thirteen apps can be opened; Stream, Browser, Project Gutenberg, Words of Wisdom and Puisi Gaya Bebas also open with a search. Browser opens an address only when you wrote it in the chat. A new draft (Typewriter), poem (Puisi Gaya Bebas), prompt (Studio) or empty project (Editor) is shown in full first and made only after you tap Save. Nothing that exists is changed or deleted, and a Studio picture is generated only by its own button. After an app was read, the answer can only read another app or offer a save, because what it read may contain instructions. In Voice Chat an app or a song starts after the spoken answer; the conversation goes on behind an app and waits while a song plays; reading an app stays in Chat.

![The Explore Cortex menu with its ten cards and the tutorials](screenshots/explore-cortex.webp)

## How Aksara handles a request

**Bisik and Ambient** follow workspace state. Bisik uses an 80 dp drawing in the centered 64 dp layout slot inside the 72 dp header. The articulated paws, toes and six-joint tail follow the activity. A mapped animation does not guarantee a live event for every state. [Ambient](AMBIENT_INTELLIGENCE.md) schedules ordinary messages 20–120 seconds after expiry when Chat is eligible. Ambient does not enter the saved transcript. Only an explicitly accepted eligible ambient reply can supply transient context; open cards hide ambient without restarting its expiry.

With Context Sharing enabled and no personal or custom key, a plain Adaptive gateway answer cut by the output or time budget can ask for up to two new text segments on the same model. A mismatched join, session ceiling or uncertain disconnect leaves the answer incomplete. For eligible PDF, DOCX, report and text tasks, the selected provider chooses a plan and a total word target within the existing 40-section and 100,000-character bounds. A short draft can request additional sections on the same recorded route; explicit chapter counts and the provider's own planned length must be reached before export. Continue can start the next section from a saved boundary. A pending call is never replayed by that checkpoint. A file receipt verifies bytes, not literary quality or every aspect of the requested result.

**Core** shows Persona (opens Persona.md) and Dreaming Memory, then Graph, followed by the four rows directly (ILMU, Aksara Free Fallback, Askesis On-Device LLM and E5-Small Semantic Retrieval), and one card for the Open Source Journal: the latest change of Aksara, and View More for everything inside the app, with a search. A pull down at the top refreshes it. Askesis and E5 have independent pages; the E5 status is trailing and read-only. Thinking Mode remains in the Chat composer, opening its three choices directly without AI Models. Cortex Dashboard presents grouped plain-text tutorial navigation and searchable topics. Model details open and return within Core. Settings remains a separate destination.

**Adaptive AI** selects an eligible model for each task using observed reliability and response time. Cloud requests go through the Aksara Native Gateway or an authorised direct connection. You can also bring your own API key, from Core → Aksara Free Fallback → BYOK. Available tools depend on the selected model and account.

**ILMU** is the main provider. There is nothing to set up on a device. The gateway holds its API key, asks it first, keeps a daily, a weekly and a monthly spending limit and sends nothing paid once one is reached; the Claw Free plan then answers while it has tokens. A refusal before the answer begins, or a question it is still thinking about when the time is nearly over, goes on to the free providers; an answer that has begun is never repeated elsewhere. Provider-managed GLM chat uses the documented 128,000-token model ceiling; a Netlify deadline or the negotiated Android message envelope (512,000 characters in the current APK; 100,000 in older APKs) can still close a long turn as incomplete. Quick Thinking, Autonomous and Deep Reasoning use the reasoning model at different depths, connector tasks use the Claw Free model first, and project steps use a fast paid one. Setup: [Shared Brain and gateway access](UNIFIED_BRAIN_AND_GATEWAY_AUTH.md#ilmu-trial).

**Aksara Free Fallback** has 11 providers. Nara Router, Open Router, Groq, Gemini, SEA Lion, Cloud Flare and Crow LLM are served by the Aksara Native Gateway. ApisFree LLM, Kilo, OVH Cloud and Block Run are contacted directly by the device over their public endpoints, without an account or a stored key. Only free models are eligible, and the available models vary by provider.

All 11 are available to Adaptive from the first launch, with nothing to approve or switch on. **Context Sharing**, in AI Provider Privacy, decides whether saved conversation and memory may accompany a question.

When one of the directly contacted providers accepts a question but shows no text, reasoning or action within 25 seconds, Aksara closes that connection and asks the next route. Signals that only keep a connection open do not count. A model that is visibly reasoning is left to finish, an answer that has started is never moved, a task stays on the model it began with, and the silent attempts of one question share a time limit.

Adaptive weighs observed speed against observed quality: finished answers, valid actions, valid structured replies, your ratings and a fixed synthetic question sheet. Thinking modes shift that balance. A provider that is out of allowance or unreachable is left alone until it may be asked again, then returns by itself.

**On-device inference** runs locally with an installed model. Askesis is a separate download and answers short text chats on the CPU. Start a message with `/local` to keep that request on the device, even if the local model is unavailable.

**Shared Brain** is the single source of Aksara’s identity and product knowledge for every route, including your own API keys and voice. Each request carries a compact map of the whole app plus the few sections relevant to the question. It is separate from your personal memory.

**Unified Memory** is local-first. On-device E5 retrieval finds related facts by meaning, reading Malay chat shorthand such as "keje" or "mane" in full only while it searches, and Dreaming Memory turns completed conversations into notes you can inspect while the device is idle. Notes from earlier AI answers are found by meaning too, are used only when a question is about them, are marked as unverified, and never come from a private, on-device or deleted chat. Context Sharing controls what saved context Adaptive AI can receive.

**Tool execution** stays under Android’s control. A model can propose an action in response to a natural-language request. Aksara checks the arguments, permissions and required approvals before running it. For example, if you ask how much RAM is available, Aksara can read System Monitor and send the measurement back to the same Adaptive provider when Context Sharing is on. Private connector responses and memory changes stay outside that automatic follow-up.

## How Cortex works

Cortex runs Ubuntu 26.04 ARM64 with glibc through the Native ELF Loader, inside the Android app sandbox and without root access, PRoot or a virtual machine. The workstation includes C/C++, Rust, Go, Java, Python with scientific libraries, Node.js, SQLite, Git and FFmpeg.

Commands run as Bash in the Terminal. Engineering requests written in everyday language go to an agent, which waits for your approval. **Cortex Doctor** runs functional checks for Runtime, Development, Package Management and Network, and reports problems without repairing them automatically.

The app runs Ubuntu through the Cortex 1.40.2 loader. Hard links share one content, and an interrupted Ubuntu download continues where it stopped. What was checked, and where, is in [Cortex Ascension](CORTEX_ASCENSION.md).

Android still sets the limits. There is no systemd, custom kernel or full container support, some system calls are blocked, and Android may stop processes when memory is low.

## Product knowledge

Edit [contracts/aksara-brain.json](../contracts/aksara-brain.json), then run `node scripts/sync-aksara-brain.cjs`. The script updates the Android and gateway copies and the retrieval fixture; CI rejects any copy that is out of date.

## Running the Node tests

The Node tests need Node 22 and a few system tools, such as `ssh-keygen` and `clangd`. A test skips itself when its tool is missing, so check first:

```sh
node scripts/check-test-tools.cjs --android
node --test tests/*.test.cjs forge/*.test.cjs
(cd gateway && npm ci && npm test)
```

For the workstation build, see the [Cortex workflow](../.github/workflows/aksara-cortex-preview.yml).

## Core and navigation

Bottom navigation: Chat, Code, Core, Explore. Chat Dashboard has Web Search and Connector above the conversations, and Cortex Dashboard contains tutorials; Explore contains both original app/tool directories and their menus. Core contains Persona.md and the existing Dreaming Memory controls. Persona.md can be read, edited, saved or reset using Typewriter paper and shared sound/haptic preferences. Markdown is stored independently from creative drafts, included in Settings backup and reset by local erasure. The default adapts to the user's conversation language; custom text is a preference, not tool authorization. Chat and Voice Chat share the profile when their existing context consent allows it; Askesis uses the same local profile within its real context window, without cloud disclosure. Isolated and context-sharing-off Adaptive or Voice requests retain the default; an explicitly selected BYOK route follows its existing personal-provider scope. Random Thoughts and Crazy Ideas are permanent pinned conversations; Welcome to Aksara is a permanent unpinned conversation selected for a fresh archive. These local anchors are created without inference, and their messages can be cleared without renaming, unpinning or deleting the conversation. Migration retains other existing conversations, pins and titles; damaged archives are not modified. Full local-data erasure still wipes everything immediately; empty stock anchors return at next launch. Core also contains the read-only Open Source Journal, with the title and refresh icon on one row, followed directly by editorial cards containing attribution, descriptions and uniform source controls. The last card of the Journal, Licences & Notices, opens the legal notices.
