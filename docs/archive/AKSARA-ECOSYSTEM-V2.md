# AKSARA ECOSYSTEM V2 — Absolute Upgrade (PR336)
Base: rebuild/aksara-android-native-v1, original baseline 7f00aba6. Android owner preview remains draft/unmerged. This document distinguishes source implementation from runtime acceptance.

## P0–P6 implementation and acceptance checklist
| Workstream | Source implementation | Owner / CI acceptance |
|---|---|---|
| Explorer | Workspace navigation, file search, bounded preview (text/image/media metadata and frame), checksum/permission inspector, copy/move/rename/delete, SAF file import/export, recursive SAF folder transfer, ZIP/extract | Try normal, duplicate, symlink, archive traversal, cancelled SAF grant, full disk, large file and concurrent guest mutation |
| System Monitor | OS RAM/storage/battery/thermal, process heap/PSS/CPU, UID traffic, owned PTY PIDs/status/explicit stop, measured backend RTT/first token, debug frames, historical Android exit codes | Verify real readings, stop only chosen PTY, close/background sampling, no false device-wide metrics |
| Deep Research | 3 research angles, max 2 concurrent backend requests, synthesis, source URLs/evidence grades, domain diversity, unsupported URL warnings, stop/retry, optional encrypted checkpoint and Markdown export | Test real backend availability, partial results, cancel, restart, denied notifications, export and missing sources; never claim fact verification from URL counts |
| Context V4 | 300 candidate active-session messages, bounded 24 rows/28k chars, correction/ordinal retrieval | Long session and no cross-session leakage |
| Semantic Knowledge | Curated bilingual concept equivalence, existing lexical scoring and ambiguity rejection | No unrelated facts; not a vector embedding system |
| Intent V2 | Explicit deep research and no-web request detection, existing Malay/live-data router | Regressions for simple/live questions and user opt-out |
| Adaptive Reasoning | High-depth research effort, existing short/complex distinction | No extra hidden calls on simple prompts |
| Provider Intelligence | Observed sample-gated latency and research reliability weighting; existing capability and free-only guardrails | Verify no paid/unsupported fallback |
| Response Recovery | Partial archive checkpoint each 5s when changed, manual replay of interrupted answer as new branch | Stop, process death, retry and no duplicate/spliced messages |
| Attachment Intelligence | New code/log/config formats within bounded reader and structured data evidence instructions | PDF/CSV/JSON/log/source/image, unsupported format and file bounds |
| Evidence Engine | Tool evidence levels, distinct hosts, unsupported synthesis URLs flagged | No promotion of links into verified claims |
| Developer Self-Awareness | Updated source inventory and vetted facts | CI generator matches asset; source presence is not runtime health |
| Android Share Target | Text/content URI into existing composer/approval flow | No automatic message send or unapproved remote upload |
| Quick Settings Tile | Opens Chat from system tile | Android tile availability/device test |
| App Shortcuts | Chat, Voice, Linux, Today | Verify existing app reused and no surprise voice permission |
| Home Widget | Malaysia clock and timestamp-limited cached Today data | No background location fetch, expiry/revocation test |
| Notifications | Optional real research progress/end state | Permission and cancellation tests; not a background research service |
| Biometric Vault | Opt-in whole-app UI gate with strong biometric/device credential and FLAG_SECURE | Cold start, idle/background lock, manual unlock, cancelled authentication. Existing encrypted chat preserved; Linux workspace is not independently encrypted by this gate |
| Media Engine | Fixed-argument FFmpeg WAV extraction and MP4 clip in existing Alpine, SAF export | Real ARM64 execution, codec, cancellation, bounds; no shell injection |
| Performance/security | Lifecycle-aware sampling, bounded file/ZIP/media/research tasks, no extra rootfs, explicit user actions | Actual Android stress, thermal, memory and security tests |
| Full APK | PR336-only owner workflow, FFmpeg/ffprobe/tmux bundled and checked, one ARM64 Full Linux APK, rootfs/signature/checksum/size gates | Latest-head green CI, APK bytes and physical-device acceptance required |

Backend changes are committed in this PR, not automatically deployed to production Netlify. Android's existing API origin remains authoritative; validate new backend in a configured preview deployment before claiming end-to-end new server behavior. CI may run unit/mock tests without exercising live providers.

## Locked
Novel & Perpustakaan untouched. Today five-card one-screen layout, no signals/minimap. Official wallpaper and Liquid Glass retained. One Alpine runtime, no forced root, no Nexus/Agentic/wake-word reintroduction. Memory defaults OFF. No silent uploads, fake source verification or merge before owner device approval.

## Manual route
Settings > Tools & Research: Explorer, System Monitor, Deep Research, Media Engine. Settings > Memori & Privasi: optional access gate. Add Today widget and tile through Android launcher/system UI. Long-press launcher icon for shortcuts. For research, explicitly enable encrypted checkpoint or notifications if desired.

## Known scope limits
Explorer uses app-private workspace + selected SAF documents, not full Android filesystem access. Rootless userland and Android app share a UID; concurrent hostile changes inside workspace are not an OS isolation boundary. Media preview is bounded image/metadata/video-frame, not a full media player. Source-domain diversity is not independent factual verification. Widget uses cached data only; OS controls widget update cadence. System Monitor cannot inspect arbitrary Android process IDs. Full Linux owner APK still uses experimental targetSdk28 sideload compatibility and is not Play Store-ready.

## Critical owner feedback · 2026-11-24 · Intelligence V8 & Settings V3
- Ordinary chat answers explicit known module definitions/comparisons using bundled facts through normal message lifecycle, independent of older production backend. Ordered module follow-up and exact Malaysia date/time are local; runtime status and complex requests stay with backend.
- Backend uses the same bundled registry and request-time clock; fixed frozen 2 November date. Existing identity fingerprint remains intact. Server audio path receives registry, not a new Voice model.
- General technology headline retrieval has bounded native and server publisher RSS paths. Native sends no user prompt/history to publishers, only fixed feeds. Headlines remain metadata, not full-article verification. Deep Research marks weak/no evidence incomplete and retries insufficient angles.
- Settings is a fixed directory of categories, with separate category content, no inline utility panels. Hub uses existing four-square button, keeps literary notice route and provides standalone Explorer, Monitor, Research, Media and Linux entry. Monitor graphs use actual bounded CPU/PSS samples.
- Regression covers owner's exact comparison, local ordinal follow-up, date rollover and technology-news routing. Production deployment and device QA are separate acceptance steps. Browser audit runner pinned to supported Ubuntu 24.04; no lock tests weakened.
