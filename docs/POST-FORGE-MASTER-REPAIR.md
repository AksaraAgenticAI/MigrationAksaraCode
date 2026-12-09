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
