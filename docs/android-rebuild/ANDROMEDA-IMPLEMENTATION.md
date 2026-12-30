# Aksara Andromeda — Stage 0–4 implementation ledger

Owner approval 30 December 2026. Baseline main `1a3718afc88ca5b969f37421d396e730a1a6528d`, tree `a3e48eb157e7ceefbbbff00de35adb07a76694de`. One PR, staged commits, never merge, deploy or release until separate owner approval. The closed Dive Deeper PR stays closed. Production release remains unchanged.

## Stage 0 — baseline & measurement

- Exact source baseline [Android run 52705671852](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/52705671852); trusted debug artifact `18223355260`, app APK 527,161,502 bytes and SHA-256 `54e076776dabedde0b4fa8a2141e2a79bcb75212e8ba4f0492a386a41aa8c582`. This debug APK includes x86_64 and arm64; not an installed footprint. Tree-identical PR #340 [12/12 CI](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/52701084557) tested API35 x86_64, not physical phone.
- Actual signed ARM64 [release baseline](https://github.com/AksaraAgenticAI/MigrationAksaraCode/releases/tag/aksara-1a3718afc88ca5b969f37421d396e730a1a6528d-52707803931-1) measured 475,037,694 bytes, official SHA-256 `cb2d12b606f7dc506f4fa6507566abbe190af4c8c6cf40285a7b393fb94bc4e0`. That is a baseline measurement, not a new build or release. E5 package files 252,135,261 bytes uncompressed; model and tokenizer unchanged.
- Prior end-suite Forge event reports BackupRestore 1894 MiB RSS, ChatJourney 987, CameraPermissionJourney 1227. These are aggregate `am_kill` samples without per-PID breakdown/peak/time correlation; not leak proof or idle PSS. Backup test lifecycle and allocation confounders need direct measurement. ARM64 E5 path is not established in x86_64 fixture.
- Existing A-B-A startup/streaming driver now takes baseline and candidate APK/test pairs. The same trusted baseline run is pinned and verified by APK SHA. Both test pairs run only in a disposable offline emulator; results are real paired measurements, software GPU not physical. A separate low-frequency resource snapshot tool records per-process meminfo and available OS-permitted status/smaps_rollup, process identity, missing values and timestamps. No root/debug permission bypass, no personal content or live provider calls, no Forge runtime footprint. The added probe overhead is identical across A and B, not a precise peak-memory profile. Memory data is not summed across processes or interpreted as a leak without retention evidence.
- The baseline artifact is expiring CI evidence. If unavailable, the pair fails instead of inferring results or replacing it with another APK. Rebuild the exact baseline with its pinned source, record hashes and re-run the same driver. Real ARM64 CPU/GPU/power/thermal/Voice Chat/E5 latency and PSS/USS still require device testing or authorized equivalent. Keep evidence categories separate.

## Approved scope and gates

| Stage | Scope | State |
|---|---|---|
| 0 | Actual baseline provenance and paired benchmark/diagnostic capture | Implementation and local harness tests completed; actual candidate emulator pending |
| 1 | Security/privacy, backup/restore blow-up and disk admission, Cortex process ownership/cancellation, streaming liveness and SSE parsing | Candidate implemented; Android CI/paired benchmark pending |
| 2 | Exact streaming and archive lifecycle/allocation, E5 owner/idle/DB/tokenizer lifetime, audio lifecycle/transport/continuation | Pending |
| 3 | Remove Liquid Touch, decorative gyro and Reverse Gravity with owned code/settings; static in-app wallpaper, remove no-op Personality | In progress; cream artwork from owner pending |
| 4 | Relevant technical debt, protected-component parity, final regression, paired evidence, honest handoff | Pending |

Locked: unchanged optical kernel, true refraction/lens/depth/reflection/global Liquid Glass and E5 model/tokenizer/precision/retrieval; preserve Unified/Dreaming Memory, Askesis, Cortex, Sara and separate system wallpaper, ILMU and Free Fallback, native integrations and full AI context/output. Maximize existing Fluidity 3.0. No release R8 minification, Play Protect bypass, cosmetic replacement generated without owner's artwork, or production deploy. Keep authentic security boundaries and approval. CI and physical tests are distinct.

## Stage 1 — correctness and security candidate

- Backup streams authenticated ZIP entries, uses entry-framed SHA-256 readback of exact data and full semantic validation, enforces existing archive limits and checks disk/JVM heap before restore mutation; still needs a full canonical session generation on restore. No arbitrary truncation, no AI budget change. Host backup suite 19/19 PASS; baseline repeated restore allocation for 49.15 million characters was 387/386 MB, candidate paired device evidence pending.
- Cortex owned lease avoids idle foreground service, Stop ends owned runtime, archive subprocess timeout includes pipe reads and reaping. Host 12/12 JVM and 41/41 source checks; deliberate blocked subprocess median 407→106 ms, not a device benchmark.
- Explicit confirmation for external Voice entry and ILMU speech sharing; package installation always requires system user action, refusal terminal. Cortex sensitive native requests require exact active guest identity, scoped one-use approval; no arbitrary clipboard URI dereference. Remove stale storage request and restrict internal service exports. Packaged manifest gate verifies exports and release permissions; no Play Protect bypass. Manifest policy fixtures 5/5 and update/workstation source tests 38/38 PASS; Android binary and signing verification pending.
- Netlify Server silent-stream heartbeat preserves existing deadlines and text, cancels promptly, permits valid aggregate SSE frames without changing individual safety limits; 180-second virtual silence regression, seven focused Node checks PASS. No production deployment or live quotas used.
