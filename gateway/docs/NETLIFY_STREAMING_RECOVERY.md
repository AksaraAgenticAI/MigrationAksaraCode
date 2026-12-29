# Netlify Free Tier streaming recovery / preview

Baseline: main `7a7ca4ccaeef929023e9248d63f0eb8b0213650c` (merged PR #335). Cloudflare #336 remains separate. No production endpoint, release, plan, credit purchase, quota or UI change.

## Evidence and limits

Owner dashboard (30 Dec 2026 MYT): Credit-based Free, effective 29 Dec, 300/300 credits, no reported usage; no `AKSARA_STREAM` environment variable. The date a plan took effect is not necessarily the account creation date. The Free plan meets documented Server Early Access plan eligibility; actual deploy remains to be verified.

| Stage | Baseline | Candidate |
|---|---|---|
| Android ordinary Netlify | Connect 20s, inactivity read 165s, HTTP total 170s, collection 190s | unchanged |
| Function envelope | `AKSARA_STREAM_LIMIT_SECONDS`, seconds; 20–60, fallback 30 absent/invalid | unchanged policy, integer only; operator may test 60 in preview |
| Gateway stream/inference | outer min(50s, envelope minus 1.5s/upload), inference another 1.5s earlier; 30 default gives ~27s, 60 gives ~48.5s | validated envelope less actual upload and 3s reserve; 60 gives ~57s |
| ILMU pre-admission | 12s stream, 18s buffered, subject to fallback/recovery reserve | bounded 32s stream (50s Server) or verified remaining buffered budget; same fallback/recovery reserve and no replay after admission |
| First token | accepted SSE gets remaining inference deadline; local first-text handoff reserves 12s for eligible fallback | same, with correlated diagnostics |
| Server preview only | no Server deployment | 330s app envelope, ~327s inference, Android 350s/370s preview only; platform 30min overall, 20s header, 60s upstream inactivity |

The original wrapper's default and redundant 50s clamp are proven source causes of premature application deadlines. The old source explicitly records a 30s site termination on 27 Dec 2026; no matching production runtime log for the user's 40s cut has been supplied. Edge's 40s is *response header* timeout; this repo's stream is a native Function, not Edge. Do not attribute an observed 40s midstream to Edge without evidence. Use exact HTTP UUID and platform request ID (not UI turn UUID) to compare `ingress/body_received/inference_budget/upstream_dispatch/upstream_headers/upstream_first_text/first_delta/upstream_terminal/gateway_timeout/terminal/stream_closed`. Missing terminal is an interruption, not success. No raw EOF automatic paid replay.

ILMU's wire max tokens remain capped by existing model/ledger shaping (reasoning min8192, max16384), now report actual wire budget and shaped context bytes. The preview retains the site-wide strongly consistent compare-and-swap Blobs ledger, installation identity, global guard, circuit breaker and existing quotas/fallback. No prompt, API key, IP, response text or hidden reasoning in diagnostic events. The Server admission uses mandatory platform deploy context/branch and authoritative client IP. The owner explicitly requested no IP allowlist on changing mobile networks. Existing shared identity/quota gates remain in force. Never trusts incoming spoofable IP headers. Server routes only its dedicated preview path; existing Functions still take priority. No new orchestration or separate ledger.

## Owner dashboard

1. [Billing](https://app.netlify.com/teams/mshaifulridhwan/billing/general) verify Free and baseline credits. No upgrade or payment.
2. [Environment variables](https://app.netlify.com/projects/aksara-native-gateway/configuration/env): add `AKSARA_STREAM_LIMIT_SECONDS=60`, scope Functions, Deploy Previews only. Redeploy needed. Production stays at current setting pending verified results. No other existing env controls streaming deadline. No IP allowlist or additional manual environment variable is required. Server requires exact platform deploy-preview, unpublished, correct branch and trusted platform IP, plus existing authorization/quotas. Keep existing ILMU and auth/quota variables; do not widen admission or duplicate keys.
3. [Functions](https://app.netlify.com/projects/aksara-native-gateway/functions) → aksara-native-stream, select deployed revision, last hour, filter HTTP UUID/platform request ID. Export only redacted diagnostic events.
4. [Observability](https://app.netlify.com/projects/aksara-native-gateway/analytics-and-metrics/observability) inspect status, duration, request identity. [Function region](https://app.netlify.com/projects/aksara-native-gateway/functions?tab=region) inspect only. Do not change ledger region or clear Blobs. Singapore Functions region is optional and needs controlled latency + quota testing.
5. Cloud compute → Server on the PR Deploy Preview. No separately documented Early Access toggle; Node 24+, size small, Ohio, min0/max1; preview config supplied in repository, no production publish. Verify actual Server deployment before using preview APK; if feature unavailable, keep Functions, do not switch plan. Background Functions are asynchronous 202 jobs (not live streaming); Edge is not a legal workaround.

Official primary references (accessed 30 Dec 2026 MYT):
- https://docs.netlify.com/build/functions/api/ and https://docs.netlify.com/build/functions/configuration/
- https://docs.netlify.com/build/edge-functions/limits/
- https://docs.netlify.com/build/functions/background-functions/
- https://docs.netlify.com/build/server/ and https://docs.netlify.com/build/server/limits/
- https://docs.netlify.com/build/server/configuration/ and https://docs.netlify.com/build/server/api/
- https://docs.netlify.com/build/data-and-storage/netlify-blobs/
- https://docs.netlify.com/manage/billing/billing-for-credit-based-plans/how-credits-work/
- https://docs.netlify.com/manage/monitoring/observability/overview/

Current documented limits: native Functions 60s/20MB; Edge 50ms active CPU/40s header; Background Functions 15min, no streaming; Server Free one small instance 32 concurrent requests at platform level, 30min request / 20s header / 60s upstream inactivity. Aksara's much lower existing paid concurrency limit remains authoritative. Server only Ohio/Frankfurt; Ohio is default and colocated with default Blobs. Server scales down after 5min idle and no artificial pings are sent. Functions compute 10 credits/GB-hour, Server small 3 credits/hour after GA, 20 credits/GB egress, 2 credits/10k web requests; Deploy Preview itself free; runtime/bandwidth metered. Server compute free before 7 Jan 2027 **only** for accounts created before 16 Dec 2026, unknown here. Six serial tests totalling 730s + 5min idle estimate 0.858 compute credits at regular Server small rate, excluding billing/ILMU fees, not measured. No production deploy (15 credits) in this PR.

## Acceptance matrix

Run short preview Functions, then Server preview if admission succeeds. Test real ILMU GLM-5.3 Quick, Autonomous and Deep; short 30/40/60s then longer Server 120/180/300s, 9 chapters, continuation, research, eligible fallback, cancellation, network interruption and bounded concurrent requests. Do not force durations using artificial work, retry an unknown admitted request, or incur additional provider costs outside existing limits. Durations are targets, not guarantee the model writes that long. Compare compatible direct ILMU request from owner-authorized secure environment only, with explicit current credits and same bounded output; no API keys in chat/logs. Match UUID/revision to each benchmark, report TTFT, delta gaps (not token latency), reported output tokens/throughput, elapsed, process memory (shared process, not per-request allocation), terminal reason and credit use before/after from billing. Record real provider/model from terminal only.

Controlled virtual-time gateway fixture: 29s delayed headers and 20s buffered suffix complete with one dispatch; 300s shared Server path fixture uses actual gateway/ILMU adapter + mocked upstream + CAS ledger, not actual Netlify runtime/model. Exact actual Functions/Server deployed benchmark, direct live API, account metrics and physical APK remain unverified until owner tests. No claims of 300s live from fixture.

## Production live baseline (30 Dec 2026, 07:34 MYT)

One authorized, synthetic nine-chapter request to the existing production Function with existing ledger/limits (no replay). HTTP UUID `5fac04ea-25dd-4068-a2a1-53c760d9b2bf` echoed exactly by response. HTTP 200 headers at 3.213s, first visible delta at 6.093s, last delta/terminal at 29.093s, total 29.198s; 1098 delta frames, 3380 visible characters, max inter-delta gap 289ms. Terminal explicitly named `ilmu-glm-5.3-flash`, `partial: true`, `partialReason: gateway_deadline`. This proves the current production **application deadline** interrupted a live ILMU response, rather than raw platform EOF or Android's 170s. It does not prove the historical phone 40s request had the same cause. Token usage was not reported; delta count is not token count. The read-only health request returned ILMU ready; installation mint indicated current production auth mode off (not modified; the existing ledger still governs spending). No direct ILMU key available here; direct API comparison and preview live metrics remain pending. Billing delta comes from the owner dashboard, not guessed from the response.

Exact controlled tests: 403/403 gateway tests PASS, including 300s virtual Server inference and fail-closed preview admission. CI and physical acceptance remain pending.
