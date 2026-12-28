# Autonomous execution and long-response continuity — audit checkpoint

Baseline: `99b549daaf9ef74a129bcc0e564cecbe6258be77` (main). Scope: chat streaming, Adaptive/ILMU, autonomous content and native task lifecycle. This is an audit checkpoint, not a fix or a production incident root-cause verdict.

## Observed user evidence

The user reports a short PDF succeeded while longer artifact requests failed. In a recorded DOCX attempt the application timer showed 43 s and autonomous content 26 s before a failure appeared shortly afterwards. A later chat response ended mid-word with the gateway's incomplete-answer marker. The recording began after the job started; UI timers are not gateway request timestamps. Inspector identifies the local runtime error message, not the model that served its content step. Do not copy private prompts, user data or runtime credentials into evidence.

## Source findings

1. **Gateway deadline** — `gateway/netlify/functions/aksara-native-stream.mjs` defaults `AKSARA_STREAM_LIMIT_SECONDS` to 30 and subtracts ingress/overhead when computing the streaming budget. The environment value and deployed source have not been verified. The repository's gateway documentation reports an earlier site measurement ending at 30 s; this is not an independent reproduction.
2. **Ambiguous incomplete marker** — `gateway/netlify/functions/lib/aksara-transport.js` emits a single marker for time, output or session limits. `aksara-native-provider-router.js` can stop output near the deadline and finalize it as partial. An error frame with `STREAM_INTERRUPTED` is a different outcome. The marker alone does not establish which condition occurred or attribute the cutoff to Netlify.
3. **Single-pass artifact content** — `AutonomousCore.kt` requests complete content in one query, then stages and exports it. `AksaraDeepResearch.kt` rejects a `partial` result in `whole()`. Existing export checkpoints are created only after the content completes; this path has no demonstrated continuation for rejected partial output. Do not remove completeness checks to claim success.
4. **Actual model depends on work** — `aksara-ilmu.js` and `aksara-native-provider-router.js` route task inference to the fast ILMU model first, whereas ordinary unstructured chat selects the reasoning model. Actual provider and model per failed step have not been observed. Inspector reporting GLM for a different chat message does not prove that GLM generated the artifact.
5. **Fallback is bounded** — existing router logic deliberately avoids repeating accepted or already emitting requests whose outcome is uncertain. Existing tests cover selected refusal/interruption cases. These safeguards do not constitute automatic verified continuation of a partial document.
6. **Existing native runtime matters** — `AutonomousMediaService.kt` owns execution; `AutonomousWorkspace.kt` implements a typed DAG and durable receipts; `AutonomousJournal` supports staged export recovery. A long overall service timeout does not override a shorter individual gateway request. Reuse these owners and preserve Stop, approvals, explicit provider selection and paid-operation replay protections.
7. **Context and lifecycle remain open** — task query payload is built with an empty history in `AksaraDeepResearch.kt`, but this alone does not establish what contextual information other task layers pass. Trace receipts and conversation history end-to-end before claiming root cause. No evidence currently establishes Dreaming Memory cancels the task; the supplied recording shows it waiting.

## Proposed engineering work

- Correlate sanitized per-step task ID, route, model, elapsed time and distinct terminal reason; do not log prompts, output, secrets or personal memory. Verify actual production deployment/configuration separately without changing it.
- Reuse the existing workspace and journal to generate long documents in complete, bounded steps with an outline and explicit continuity state. Checkpoint completed sections, avoid duplicate side effects, allow Stop, recover only work with a known safe state, and verify the actual exported artifact.
- Define safe continuation and completion behavior for truncated ordinary chat and content separately; preserve explicit provider/data-sharing decisions, no replay of uncertain external actions, and no silent charging. Retain partial output with honest status when continuation is unavailable.
- Evaluate the actual model per phase against quality, latency, cost and failure cases. Do not assume the chat model was used for every task, force a specific model where unsupported, introduce new provider gates or weaken test assertions.
- Add deterministic regression coverage for timed/length/session partials, chat continuation, document checkpoints, Stop, process interruption, fallback boundaries, and artifact validation. Run existing relevant tests and Forge. Validate real gateway and device behavior separately.

## Evidence and verification

- Source inspection: completed for the cited paths at baseline.
- Existing tests: located by source inspection; not executed in this environment.
- Git checkout: failed with a certificate-chain error; retry using the provided CA reached a gateway timeout (HTTP 503). No insecure TLS bypass was used. Repository connector remains available for read-only inspection and draft PR.
- Forge, Android build, live provider/gateway, physical device and performance: **not run**.
- No production configuration, UI branch, runtime code, release or deployment changed by this checkpoint.

This draft records the audit and implementation plan. It is not complete and must not be merged as a fix.
## Follow-up on PR branch (local source and fixture evidence)

Reviewed `b9699df286af7e87a991c484f2b6bea9cde1f356` against `main` `99b549daaf9ef74a129bcc0e564cecbe6258be77` before editing. The draft PR is isolated on `audit/autonomous-execution-continuity`; no Liquid Glass files or production settings were changed.

Confirmed in current source: the native stream defaults to a 30-second gateway envelope, reserving time for ingress and close; its deployed setting and deployed commit are unknown. Streamed ordinary answers can be finalized as partial near this deadline, on a provider `length` finish, or at the client session character ceiling. Previously these all shared one marker. An accepted stream that breaks without a terminal result is a separate interrupted outcome and is not automatically replayed. Autonomous document content currently uses one complete inference call before its export stage; the journal can recover a staged export but cannot resume a rejected partial content response. The native service owns Stop and task state. The receipt lookup checked path, kind, and size, but not bytes. These are source findings, not proof of the particular phone failure.

Changes in this follow-up: attach a bounded `partialReason` (`gateway_deadline`, `provider_output_limit`, `session_limit`, or `unknown`) to complete partial gateway replies, parse it on Android, and store SHA-256 in new artifact ready receipts. Lookup checks the digest when present; older receipts remain readable. Register this audit in `docs/README.md`, fixing the draft PR's original source-check failure. No automatic replay of an accepted provider request was added.

Fixture tests: native text integrity 18/18, recovery and task routing 26/26, documentation 2/2, Forge registry and fixture suite 6/6 passed locally. Android unit test was attempted but could not start: the Gradle 9.9.1 distribution download returned `java.net.ConnectException: Connection refused`. CI must compile and run the Android suite. No live gateway, provider, production or phone test was run.

**Still open:** automatic safe chat continuation; bounded document section generation with durable per-section checkpoints and continuity state; interruption and Stop regression coverage for those paths; correlating production gateway commit, setting, provider/model/finish reason with a device trace. The new reason describes the locally observed termination condition only; it does not prove the root cause of the reported phone sessions. ILMU source chooses `ilmu-mini-v3.3` first for project/task inference and `ilmu-glm-5.3-flash` for ordinary unstructured chat, subject to route and fallback. No failed step's actual model has been observed. Keep this PR draft and do not call the long-document repair complete until the open implementation and gates pass.
