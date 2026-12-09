# Post-Forge Master Repair — evidence ledger

Baseline: 227233fc78c35ac04ef016f2c555c69d9f7b1c17. User-reported device evidence: 13/13 camera checks passed; ambient regenerates on ordinary app switches; MCP directory has excess bottom space; self-knowledge is inaccurate; LLM download absent; multi-intent 503; current weather/news failed. No physical rerun or compile has been performed for this change.

## Implemented in this initial commit
- Move narrow, authoritative self-knowledge before provider session and tool routing. Reuse both bundled knowledge corpora, existing model catalogue/manager, and live capability snapshot. Keep configuration distinct from operational evidence. Forge is development-only; fix obsolete media/Basic payload claims.
- Show existing Download action with progress/cancel/verification unchanged; explicit unavailable label and disabled control when runtime is unavailable. No model approval or release guard bypass.
- Alibaba Cloud Incoming in Adaptive and Hybrid Built-in Providers, using bundled mark; no paid inference route.
- Ambient task-entry gate instead of 1.5s background timeout; tests for warm resume, owned activity, config change and new task entry. Existing transient reply policy preserved.
- MCP directory uses shared content-height modal and global padding; custom configuration remains bounded and scrollable.
- Chat | Linux, existing camera and visual materials unchanged.

## Open / evidence required
- HTTP 503 failure origin and end-to-end provider recovery, multi-intent requests, real-time tools, shared provider context, persistent memory, all-dialog layout audit, broader Forge regression, and physical verification. No claim of completion.
- Local model runtime variant and actual download must be verified on Basic APK. No inference or download performed.
- Required local Forge plan/audit, JVM tests, source/global UI checks, device sizes and motion, and CI remain unexecuted here (connector-only repository access; no complete local checkout). Existing checks must not be bypassed.

## Follow-up implementation
- Bounded all-or-nothing local batch resolution for independent self-knowledge questions; mixed/unknown batches remain normal chat.
- Named-city weather takes precedence over coarse device location; current weather reads timestamped Open-Meteo current values, and JAKIM date must match. Narrow standalone live-fact routing may bypass web-search intent; privacy/veto retained.
- Gateway preserves actual public research excerpts on synthesis outage with explicit partial-result label; no retry of function execution, no fabricated sources or private-context fallback. Actual 503 cause remains unverified.
- Added Kotlin regressions for Forge fact and batch bounds. No CI, compile, provider or device validation claimed. Gateway production deployment remains separate. Shared provider context, memory end-to-end and global dialog audit remain open.

## Provider-context audit and test wiring
- Gateway shared identity, direct BYOK asset and both generated Voice assets use the same additional product-boundary facts. Existing V13 identifier retained for protocol compatibility; no provider roster or access-policy change.
- Moved mocked live-fact tests outside deployable functions and wired into existing npm test command. Added shared-brain parity regression.
- Inspected canonical context maintenance, ContextParityTest, ContextContinuityRegressionTest and ForgeProductConformanceTest. Existing storage and provider-switch history contracts are retained; no fabricated memory defect or duplicate engine introduced. Cross-session/restart physical proof remains open.

## Consolidated repair and regression batch
- Source audit of the shared modal, Settings, Hub, Official Plugins, MCP, Cortex Settings/System Monitor, search, tutorial, Dashboard details, and overlay layout: preserve existing bounded scrollable detail/list surfaces. Fixed Hub and Plugins directory now use content-fit shared glass and standard dialog padding; no change to destinations, navigation, camera, wallpaper, or themes. Physical small-screen/IME fit and full overlay coverage remain to be measured.
- MCP and Ambient regression contracts updated to match the new fixed-directory/scrollable-detail and fresh-task lifecycle behavior, without dropping the old behavioral guards. Added source assertions for Hub/Plugins.
- Standalone live-fact routing rejects multi-task prompts instead of silently consuming one instruction. The existing provider/tool path retains mixed requests. Added mixed-intent regressions; no promise of complete multi-tool orchestration.
- Identified a concrete 503-capable source path: optional post-answer diagnostics could throw after a valid ordinary chat result. Preserve the guarded reply, mark unavailable diagnostics individually and keep other evidence. Added regression and stable maintenance/provider failure codes. The cause of the user's actual historical 503 is still unconfirmed; production logs/receipt needed. No retry or privacy/guard bypass.
- Added an encrypted-store reopen instrumented regression using the real context storage and existing payload builder for Adaptive/BYOK history parity and explicit opt-out. This is not a physical cold-process or live-provider test.
- Enabled the existing full Forge report, compiler IR/bytecode and associated visual evidence path for master-repair PR branches, even without edits under forge/. No gate disabled. Evidence must be generated by CI for the exact pushed commit.
- No build, live gateway request, device verification or full checkout executed by this connector-only session. Source edits and tests are not execution evidence. Remaining acceptance: CI, full visual/device validation, Basic model download, actual 503 production trace, live provider context and real restart memory check, and separately authorized gateway deployment.

## Engineering closure follow-up
- Run 48307971584, head 3c682a1: full Forge repository report, Kotlin PSI, mutation evidence, symbol indexing, test mapping/evidence integrity and Global UI audit completed successfully. Later source suite identified two old assertions (Ambient activity negation and fixed Hub 390dp); updated them to preserve the actual lifecycle and content-fit contracts. Android compile and visual/device evidence were still running when inspected. Superseding commit requires fresh evidence.
- Approved local-model manifest and default-enabled ARM64 runtime confirmed in source. Historical model acceptance run 48242959044 has successful llama ARM64 and license-review jobs; this is not device download evidence. Reuse existing APK payload verifier for signed primary and optional separately built Basic APK, include receipts in delivery checksums, keep no bundled GGUF and no automatic downloads.
- Added additive Post-Forge gateway health receipt and required it in existing release contract and live acceptance; old production deployment must not be treated as current. Production probe error diagnostics allowlist only safe codes/provider statuses; fixed missing checkout and CommonJS require under ESM in dedicated acceptance workflow. No production request, deployment, secret modification, or merge performed.
- Remaining engineering evidence: exact-head CI including full Forge compiler/visual checks, production deployment/trace and live acceptance. Physical user APK validation remains separate.

## Numbered self-knowledge batch regression
- Head b4da8a1, Android Source Checks 48308882727: source-check passed; Android JVM suite compiled and ran 600 tests, one failed at AksaraIntelligenceV8Test.kt:33. Forge visual checks were skipped because of that failure. Corrected over-escaped digit and whitespace matching in the actual numbered-question parser using a Kotlin raw regex. Retained the failing assertion and added numbered/unnumbered, CRLF/blank-line and single-question regressions. Fresh CI must verify the fix; no physical testing claimed.
