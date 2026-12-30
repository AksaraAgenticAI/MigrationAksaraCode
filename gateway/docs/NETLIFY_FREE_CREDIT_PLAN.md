# Netlify Credit-Based Free — capacity and deployment discipline

Owner verified Free Credit-Based plan, no payment method, 300 credits/month, RM0 hosting. On 30 Dec 2026 at 07:47 MYT, the billing UI displayed 299.9/300 after baseline and preview requests, with 0 production publishes and 0 Netlify AI inference credits displayed. Reporting lag and other activity mean this delta cannot be attributed to one invocation. ILMU is billed separately by its own provider; existing RM limits and fallback stay unchanged.

## Real performance and allocation

The actual Netlify Server Deploy Preview succeeded: 120.528s full response via GLM-5.3 Flash, and 331.751s live streaming with 15 chapter headings, 47,427 characters, 15,506 deltas, explicit provider_output_limit at the existing wire budget 16,384. No gateway deadline or platform interruption. Native Functions preview declared the 60s envelope but raw EOF around 32.498s; awaiting platform log. Owner changed the rollout plan at 08:24 MYT and approved production routing preparation in this PR; owner will merge and manually publish. Use Server for long inference, not a timeout workaround or Edge proxy. Physical acceptance remains pending. Keep the same shared core, Blobs ledger, authentication policy, admission, concurrency and ILMU fallback. Production routing is prepared in the branch but not deployed.

## Capability selection

| Netlify technology | Measured or documented bounds | Decision and efficiency/security implications |
|---|---|---|
| Server | Verified deployment; 120s complete, 331s live; Free small one autoscaled instance, 30m request, 20s header, 60s upstream idle | Long inference; Node native fetch/Streams, warm connection reuse without keepalive, scale zero, bounded requests/ledger. No second orchestration engine. |
| Native Functions | Documented 60s; actual Function preview raw EOF around 32.5s | Keep existing short API/health/installation and media routes. Keep the original Function stream for older APKs; do not assume 60s works from docs. Production publication remains manual. |
| Edge Functions | 50ms active CPU, 40s header timeout | Only justified for independent light edge admission/rewrite/caching. No direct use now, no added proxy or second security layer. |
| Background Functions | 15min, initial HTTP 202; no client stream | Only asynchronous user-approved work, idempotency and guarded retries. Not a workaround for interactive streaming; none added. |
| Scheduled Functions | 30s, production scheduled UTC; billed as Functions | Only genuinely needed maintenance. Never ping/keep Server awake. Existing ledger rollover occurs on real request; no scheduler needed. |
| Blobs | Existing strongly consistent CAS ledger, site scope | Reuse. Storage/API access stays server-side. No per-token Blob write or duplicate database. Do not reset or migrate region. |
| Database | Free 1 CU, 3 databases, 20 branches each, 48 CU-hour cap per database, 5GB data/storage/bandwidth; compute 10 credits/CU-hour | Do not provision; duplicates ledger/storage and creates idle spend/privacy surface. Credit pool binds even before product quotas. Consider only future measured workload requiring relational queries. |
| Observability + logs | Credit-based Free request-level history 24h | Correlate UUID, duration, status, deployment, memory/CPU in UI; no sensitive content. Existing bounded aggregate logs, no per-token telemetry. No new paid log drain. |
| Deploy Previews | Preview publication itself 0 credits; runtime/request/bandwidth still metered | Use PR preview for exact CI/physical validation. Source changes consolidated to avoid needless rebuilds. |
| Branch Deploys | Separate staging context; runtime costs as above | Optional stable staging branch only when needed, not a duplicate of every PR preview. Avoid always-on second Server. Do not confuse optional development Preview Servers (separate compute meter) with Server in a Deploy Preview. |

Primary sources (accessed 30 Dec 2026 MYT):
https://docs.netlify.com/build/server/
https://docs.netlify.com/build/server/limits/
https://docs.netlify.com/build/functions/configuration/
https://docs.netlify.com/build/edge-functions/limits/
https://docs.netlify.com/build/functions/background-functions/
https://docs.netlify.com/build/functions/scheduled-functions/
https://docs.netlify.com/build/data-and-storage/netlify-blobs/
https://docs.netlify.com/build/data-and-storage/netlify-database/billing-and-usage/
https://docs.netlify.com/manage/monitoring/observability/overview/
https://docs.netlify.com/manage/billing/billing-for-credit-based-plans/how-credits-work/
https://docs.netlify.com/deploy/manage-deploys/manage-deploys-overview/
https://docs.netlify.com/build/configure-builds/ignore-builds/

## Production deployment audit and guard

Repository's Netlify base is `gateway` (verify in owner dashboard), command `npm ci --omit=dev`, public output `gateway/public`, Function directory `gateway/entrypoints`. No Netlify build-hook workflow found in repo. Default Netlify ignore likely compares base directory; no code-defined production gate before this patch. GitHub main checks do not establish which Netlify deploys were published or billed; owner dashboard is authoritative. Recent #330/#334 merge diffs have zero gateway changes. #331/#332 each genuinely changed deployed brain generated JSON; those are runtime relevant even if the original request concerned wallpaper. Don't discard model/context changes just because the rest is UI. Consolidate such gateway changes before consciously publishing.

The production-specific Bash ignore guard compares the full cached-to-current commit tree. Android/UI/Cortex, unrelated docs/assets and gateway tests/docs alone skip builds; runtime files, generated brain, its canonical contract, public gateway assets, package/lock, deploy config and unknown new gateway input build. Invalid/missing/divergent/same cached refs fail open to build, not accidentally skip a real deploy. Preview/branch builds are unaffected. Tests exercise multi-commit changes, deletions, malformed/missing refs and context. Build hooks/manual retries can bypass ignore; lock production publishing for approval. Do not disable GitHub CI.

## Required owner controls

- [Deploys](https://app.netlify.com/projects/aksara-native-gateway/deploys) → **Lock to stop auto publishing** the currently published production. Ready builds and Deploy Previews can continue without publishing. Keep builds enabled; manual Publish Deploy only after approval. The guard filters unnecessary production builds once merged (not active while only in draft). Lock is stronger protection since build hooks bypass ignore.
- Project configuration → Developer settings → Continuous deployment → Build settings: verify base `gateway`, existing functions directory, build command, publish directory. Repository config should be authoritative; don't change them if already correct. Production branch main remains. Branches and deploy contexts: keep Deploy Previews; enable only explicitly used staging branch if needed, do not enable all branch deploys.
- [Billing](https://app.netlify.com/teams/mshaifulridhwan/billing/general): Free 300 monthly, no payment method, no paid auto-recharge/upgrade; monitor remaining. [Observability](https://app.netlify.com/projects/aksara-native-gateway/analytics-and-metrics/observability) and Cloud compute → Server/Functions logs: real elapsed/CPU/memory/requests, use correlated UUID. Netlify credits are team-wide.
- No manual IP, new database, extra service or stream variable is needed. No environment secret changes. Owner can optionally configure a conservative Function envelope only for platform-proven limit, with redeploy; native Server maximum selected automatically. Do not move Blobs region or duplicate ledger.

## Estimated recurring budget (after ordinary Server billing begins)

Rates: 3 credits/GB-hour Server small including five-minute idle tail; Functions 10 credits/GB-hour; 20 credits/GB egress, 2 credits/10k web requests; published production deploy 15 credits. Server compute free until Jan 7 2027 for accounts created before Dec 16 2026 only; actual creation date not established. Budget conservatively at regular rates. Deploy previews are not charged 15-credit production publication; runtime is metered.

| Personal usage scenario (30 days) | Server | 2 production publishes | Other functions, bandwidth, requests allowance | Total | Remaining |
|---|---:|---:|---:|---:|---:|
| 10 isolated 120s requests/day, each with 5min idle tail | 105 | 30 | 15 | 150 | 150 |
| 10 isolated 300s requests/day incl idle tails | 150 | 30 | 15 | 195 | 105 |
| 2 measured billable instance-hours/day incl idle | 180 | 30 | 15 | 225 | 75 |

Target reserve at least 60 credits for operational capacity rather than a new hard application restriction. Forecast, not measured. With 30 credits for releases, 20 for non-Server activity and 60 reserve, 190 credits buy about 63.3 Server instance-hours/month (2.1h/day), including idle. Every avoided production publish buys five hours of regular-rate Server small. Concurrent overlapping requests share instance time; group legitimate work naturally rather than sending keepalive. No auto scaling beyond small max1, no new datastore, no paid plan or payment method. Direct provider ILMU billing is separate.
