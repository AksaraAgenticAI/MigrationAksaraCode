# ILMU AI — Malaysia
## Implementation brief for Claude

**Status:** Draft / planning only. Owner: Claude (implementation); Codex (independent review when requested). Maintainer decides merge and deployment.

### Goal
Replace the planned Alibaba main-provider integration with **ILMU AI**, with **Malaysia** as its secondary UI label (not part of the provider name or model ID). Keep Aksara's own identity, Adaptive intelligence, capability routing and Aksara Free Fallback intact. This is a personal trial first, not a public rollout.

### Baseline evidence
Direct API smoke tests from Cortex on phone build 801 (not integrated app verification):
- `ilmu-mini-v3.3`: chat HTTP 200; 29 input, 512 output tokens, 2.36 s; output truncated at requested cap.
- `ilmu-glm-5.3-flash`: SSE HTTP 200, first byte 1.30 s, total 15.86 s, 245 input / 849 output tokens; stop and DONE received.
- Native function call and tool-result round trip passed; two-step agent sequence passed with correct dependent arguments.
- Native image understanding passed simple four-color test.
- Long context: 35,728 input tokens, 2.9 s; retrieved the requested exact code but added a prefix, so strict output-format test failed.
- Three simultaneous short requests passed (1.12–1.17 s; wall 1.17 s).
- Client closed stream after 10 content chunks (1.18 s), then a fresh request returned READY. Server cancellation and billing cessation are unverified.
- These are isolated smoke tests, not proof of production reliability, limits, quality, or model parity. Verify the exact model IDs used per test and current availability before claiming support.

### Checkpoint 1 — inventory and plan
- Inspect current main and active work; identify actual main chat, Cortex, gateway, configuration, UI, router, persistence and tests. Record baseline SHA and architecture. Do not assume the build 801 source corresponds to main.
- Locate Alibaba placeholder/integration and redundant top-level provider entries. Replace Alibaba with ILMU AI. Explicitly remove the **ChatGPT Codex** provider/clone entry and its dedicated obsolete integration, UI, configuration and dead code once dependency checks establish that they are exclusive to that entry. Remove the redundant top-level Adaptive/BYOK segmented switch; retain Adaptive as the routing system and preserve user BYOK keys and existing free provider adapters through Aksara Free Fallback/settings. Do not delete Cortex's actual coding runtime, shared agent/tool infrastructure, or other unrelated functionality.
- Verify official API, exact model catalog, billing/limits, privacy logging and terms: https://docs.ilmu.ai/ and https://console.ilmu.ai/. Do not infer model capabilities solely from names. Distinguish PAYG from coding subscription plans.

### Checkpoint 2 — shared integration
- Integrate ILMU via the existing provider abstraction/gateway and shared streaming/agent transport rather than duplicating engines. API observed: https://api.ilmu.ai/v1/chat/completions.
- Keep main-provider selection distinct from Adaptive's capability selection and Aksara Free Fallback. The existing fallback system remains enabled and useful; route to it on appropriate upstream availability/quota/capability failures, not on ambiguous side effects. Preserve context sharing, local memory, Askesis Dreaming Memory, all existing Thinking Modes and tool permissions.
- Use native streaming/SSE, structured tool calls/tool-result IDs and argument validation, native vision where supported, cancellation and usage accounting. Validate any additional model-specific parameters against actual docs/tests rather than inventing hard-coded modes or keyword/regex gates.
- Preserve Aksara identity and original tool semantics across providers. Never silently repeat a completed/possibly committed tool action or append a duplicate answer after an interrupted stream. Respect explicit cancellation, opt-outs and privacy boundaries.
- Trial keys only in a secure server-side environment (e.g. existing Netlify gateway secret, proposed name ILMU_API_KEY, if appropriate to architecture); never APK, repository, PR, logs or client response. Verify access control before any remote deployment; no open relay, no reliance on IP alone. If existing authenticated access cannot safely support a private trial, stop and propose the minimal owner-only access mechanism instead of adding public login or embedding a shared key.
- Use the observed X-ILMU-No-Capture: true request header where supported; verify provider logging configuration, avoid sensitive prompt/response logging and avoid unapproved external data access. Add bounded usage/concurrency, spend ceiling and clear exhaustion behavior; no automatic top-up, no billable test unless authorized. Do not claim that cancellation necessarily stops upstream billing.

### Checkpoint 3 — UI and regression scope
- **Locked UI contract: AI Models must contain exactly four top-level rows, in this order.** Primary and secondary labels are separate text lines wherever a secondary label is specified:
  1. **ILMU AI** — secondary: **Malaysia**
  2. **Aksara Free Fallback**
  3. **Askesis Dreaming Memory**
  4. **Thinking Mode** — secondary: **Autonomous** (the intended baseline selection; reflect actual selection if the user changes mode).
- No additional top-level provider rows, standalone Adaptive/BYOK tabs, duplicate settings or placeholder items. Retain existing functional details/controls within the four appropriate rows; preserve other Thinking Mode options and underlying behavior. Adaptive and fallback continue to operate, not as redundant standalone top-level entries. Preserve Aksara branding, Liquid Glass, current UI style and responsive orientation.
- Acceptance: screenshot and UI test of the four-row layout in the applicable AI Models surface(s), in the exact order and with the specified labels. Check underlying settings still function.
- Remove **ChatGPT Codex** as a standalone provider entry; remove the redundant Adaptive/BYOK top-level switch. Keep **Aksara Free Fallback** and **Adaptive** working, including existing keys, provider controls and capability routing. Verify no orphaned UI, settings references or exclusive dead code remain. Do not add unnecessary prompts, duplicated screens or new authentication UX for a personal trial.
- Preserve Chat and Cortex, memory, native tools, existing free providers, user-owned credentials, and the rest of the app. No unrelated media/features or major redesign.

### Checkpoint 4 — validation
- Add focused automated tests with mocked responses and real protocol fixtures for successful chat, SSE assembly/termination, cancellation/recovery, multi-step tools and tool argument errors, vision routing, usage, quota exhaustion, transient failure, authentication, fallback boundaries, no duplicate tool side effects, secret redaction and long-context format vs retrieval. Exercise the actual Android app and Cortex paths, not just curl.
- Run required CI, relevant regression tests and real-device smoke tests where authorized. Report first-byte/total latency, usage, errors/fallbacks and actual model IDs. Test 3 concurrent requests first; do not claim 30-user readiness.
- For real-device trial, provide a signed test APK only through the established authorized workflow if requested; never publish a release automatically.

### Checkpoint 5 — personal trial and decision gate
- Owner-only usage first; measure real costs, fallback behavior and reliability over a suggested seven-day window, then decide whether ILMU remains main.
- Before an external trial of up to 30 users: verify provider terms for downstream users, authorization/account limits, abuse controls, budget/rate quotas, privacy and ongoing operational costs. Public enrollment and paid subscriptions are separate maintainer decisions.
- Do not deploy, purchase a subscription, enable automatic recharge, merge or mark ready merely because smoke tests pass.

### Handoff
At each checkpoint, update this draft PR with baseline/head SHA, files changed, concrete verification logs (redacted), CI state, limitations and remaining work. Ask for independent Codex review at the relevant checkpoint through the maintainer. Keep this branch focused; no force-push, no changes to unrelated active branches, no automatic main merge. Remove this temporary implementation brief or fold the relevant decisions into existing technical documentation before final merge, at maintainer discretion.
