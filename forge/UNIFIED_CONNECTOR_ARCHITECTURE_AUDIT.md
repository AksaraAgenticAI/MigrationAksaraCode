# Unified Connector Architecture — initial P0 audit
Baseline: `c9680d8264509b1fb7d74c0ad9acde870261ceaa` (merged PR #174). Owner scope: full existing tools audit; 13 connectors; provider-independent actions and shared official authorization. Cortex runtime and SSH are separate. Two-column Liquid Glass, no search, GitHub | Netlify, Sentry | Notion, Gmail followed by Drive, Calendar, Docs, Sheets, Slides, Chat, Tasks, Contacts. No fake available states.

## Source findings (E2, not runtime proof)
| ID | Severity | Source and root cause | Status / next action |
|---|---|---|---|
| UC-01 | High | McpServerRegistry.register preserves createdAt; McpIntegrationService.callTool compares ServerSummary without grant identity. Re-registration with identical visible metadata but different credentials can retain approval identity. | Mitigated: persisted opaque revision rotates on registration, retained on refresh. Legacy records decode without revision. Regression fixture added, not executed. Verify concurrent revoke and reauthorization. Cannot undo an already submitted remote action. |
| UC-02 | High | ChatViewModel and McpChatTools.run: ChatGPT plan selector only for pinned public endpoints; other selection uses BackendRoutes.CHAT. Private observations must not silently cross provider boundaries. | Open: trace provider consent and bind result disclosure to authorized route. Preserve privacy guards. |
| UC-03 | High | PersonalToolSelection is a typed preflight for eight fixed actions and calculator, not general function-result replay. ChatGptPlanToolLoop is separate. | Open: inventory transports, reuse and unify compatible round-trip execution. |
| UC-04 | Medium | McpChatTools and ChatGptPlanToolLoop cap calls at six; MCP has 1200-character admission and phrase matcher. | Open: separate real protocol, cost, context, abuse and cancellation constraints from arbitrary caps. No unbounded execution or silent paid fallback. |
| UC-05 | High | McpOAuth has PKCE S256, public-client discovery/registration and refresh; CortexGitHubController checks gh auth/repository and requires Ubuntu. | Open: reuse OAuth primitives, verify official client IDs, scopes, redirects and revocation for each vendor. Native connector independent of Ubuntu; no embedded client secrets. |
| UC-06 | Medium | Registry and codec cap registrations at 16; eight public presets plus thirteen connectors would exceed that if all registered. | Open: review actual capacity, storage and ownership; preserve pinned public read-only policy. |
| UC-07 | Medium | AttachmentsPopover shared sheet has five items, no Connectors. | Open: inspect Hub, icon registry, focus and locale integration before UI. |
| UC-08 | Medium | McpChatTools returns partial results on failure; ChatViewModel counts nonempty toolsUsed as success. | Open: distinguish completed task and action success; preserve evidence and partial results. |

Reuse McpIntegrationService, McpServerRegistry, McpOAuth, McpArgumentSchema, StreamableMcpClient, ChatMcpApprovalCoordinator, ModelCapabilityProfiler and existing provider adapters where compatible. Preserve explicit approvals, endpoint checks, no retry of ambiguous mutations, and separate data-disclosure consent.

Remaining: full native/Skills/Cortex interface and gateway audit, service contracts and OAuth eligibility, 13 real connector adapters, UI, provider round-trip tests, Dynamic Island, language/UI, reverse audit. No new engine or vault solely for connectors.

Verification: read AGENTS, Forge README/Constitution, root-audit skill, EVIDENCE and Global UI contract; pinned tree and relevant source inspected. Local checkout blocked by DNS; full Forge plan/audit, Android compile/tests, CI, device and live OAuth not executed. Required gates unchanged. No paid calls, secrets, production deployment or UI changes. Initial patch is E2, tests pending.

## Second consolidated source checkpoint
- UC-02: mitigated for the reached Main Chat MCP path. Selected ChatGPT plan now fails explicitly if its public adapter cannot handle the registered target; no silent substitute gateway. Public adapter rejects authenticated grants and modified allowlists. BYOK MCP dialogue calls pin to the personal session rather than generic billing/transient fallback. Adaptive gateway routing itself is unchanged. Private connector consent, selected-plan custom intent admission and general provider round-trip support remain open.
- UC-06: registry capacity unified at 32 (21 approved public/connector catalog entries plus custom headroom); encrypted 256 KiB bound and per-entry validation retained. Capacity fixture covers roundtrip, overflow and byte limit. Actual connector credential sizes and vendor registration still unverified.
- UC-08: only mcp_result with genuine tool use counts as completed; partial observations retained, failure count updated. Approval callback checks request ownership.
- UC-04: six-call cap retained pending a request-scoped budget and replay strategy; do not bypass personal paid-call consent or context limits.
- Additional E2 inventory: NativeRuntimePlanner has explicit local typed plans, bounded compound and autonomous read-only plans; NativeRuntimeBus owns metadata and cancellation; PersonalInferenceSession enforces existing user-authorized maxCalls and output budget. Cortex gh checks require Ubuntu. Full gateway/Skills and all provider contracts still open.
- DNS still fails git ls-remote; no local checkout, Forge or Android test execution. Fixtures added, no claim of successful CI or live auth. No paid calls or deployment.
