# Aksara Gateway — CPU incident and Paid-ready preview

## Incident (physical Android, 30 December 2026 MYT)

The owner's Worker logs tie one `first_delta` event (29,710 ms after ingress)
to a Cloudflare **Worker exceeded CPU time limit** error on the same request,
version and trace 89,757 ms later. The real response stopped mid-text, with
no terminal NDJSON frame. This is a platform CPU termination, not evidence of
a 120-second gateway wall-clock deadline. The owner confirmed Workers Free.
The production/Netlify route was not changed or cut over.

Cloudflare distinguishes CPU time from wall time: Free permits 10 ms of CPU
per HTTP invocation; Paid provides a higher CPU budget. See
[Workers limits](https://developers.cloudflare.com/workers/platform/limits/).
The configured 330,000 ms stream envelope and Android 350,000 ms HTTP deadline
are independent of the account CPU entitlement. Increasing either cannot
repair a CPU kill. The Worker must not claim a completed answer after an
uncommitted stream or automatically replay already-visible paid inference.

## Changes

- Replace repeated full-answer normalization with a stateful classifier-prefix
  guard (linear across input; ordinary tokens pass directly after admission).
  Preserve final classifier validation, including split Markdown bold markers,
  model validation, hidden reasoning suppression, output budgets, and exactly
  one terminal frame. No safety gate was removed.
- Forward accepted chunks instead of slicing the entire accumulated reply.
  Recheck classifier-model admission only when the upstream model changes.
- Fast path for one-line SSE data frames; retain multiline, CRLF, UTF-8,
  bounded-buffer, terminal, cancellation and malformed-frame safeguards.
- Share the size-checked ingress JSON decode with the native request validator
  through an internal symbol. Credential overrides still validate and scrub
  output; do not trust client-supplied decoded data.
- Emit a small correlated transport diagnostic **before** visible provider
  output on Cloudflare. Android retains attempted endpoint, request UUID,
  Worker revision, deadline and known ILMU route in the volatile request trace
  even if the terminal frame is lost. An attempted model is not an actual
  completed model. No prompts, keys, private memory or provider raw errors
  are included.

The native ReadableStream API already streams response and upstream reads
incrementally. Raw zero-copy SSE forwarding is not safe here: the gateway must
validate provider/model, filter private reasoning/control metadata, check
terminal state, enforce output/session budgets, and settle the quota ledger.
No second stream engine, retry bridge, new provider, or hidden deadline was
added. DO quota accounting and the preview IP admission/security remain intact.
The Worker version budget stays independent of business logic and plan.
Do not add `limits.cpu_ms` to the Free-compatible Wrangler configuration.
An explicitly authorized later Workers Paid upgrade can deploy the same
Worker code and origin, without rebuilding Android or changing inference
semantics. Production activation and the plan upgrade remain owner decisions.

## Offline profiling

Reproduce in the gateway directory with dependencies installed:
```sh
npx wrangler deploy --dry-run --outdir /tmp/aksara-profile-bundle
PROFILE_FRAMES=5550 PROFILE_RUNS=8 node cloudflare/profile.cjs /tmp/aksara-profile-bundle/worker.js
PROFILE_FRAMES=500 PROFILE_RUNS=4 PROFILE_CONCURRENT=1 node cloudflare/profile.cjs /tmp/aksara-profile-bundle/worker.js
```
The script uses the actual bundled Worker, local Workerd and SQLite Durable
Object, Android unified native request shape, simulated ILMU SSE, no network
provider calls, fake credentials, exact text reconstruction and terminal
validation. It preserves the 12-request/minute admission policy.
`PROFILE_HISTORY=1` adds synthetic conversation context. `PROFILE_JSON_ROWS=1`
prints fixture-only measurements for aggregation across fresh isolates.

V8 inspector samples are **local non-idle/sample proxies, not Cloudflare
billed CPU** (sampling overhead, scheduling, GC and native runtime waiting can
affect them). Heap values are the sampled JS heap, not per-invocation platform
RSS. TTFT measures the local fixture, not real inference. In a first paired
8-run set (ms, nearest-rank percentiles; p95/p99 both max with n=8):

| Frames | Baseline non-idle p50/p95/p99 | Candidate p50/p95/p99 |
|---|---:|---:|
| 5 | 33.880 / 101.168 / 101.168 | 73.483 / 120.843 / 120.843 |
| 500 | 71.995 / 126.654 / 126.654 | 50.876 / 67.660 / 67.660 |
| 5550 | 323.867 / 379.902 / 379.902 | 111.446 / 159.003 / 159.003 |

Short-run results are noisy and show no proven improvement. For 5,550 frames,
the baseline profiler attributed 1,402 ms of sampled time over 8 requests to
the quadratic prefix guard; it disappeared from the candidate hot list. JS/GC
sample p50 fell 318.735→94.396 ms, fixture TTFT p50 49.203→52.465 ms, wall p50
342.639→121.952 ms, sampled heap p50 9,613,448→9,165,620 bytes. Four simultaneous
500-frame requests completed exactly 4/4: overall wall 141.517→74.022 ms; no
replay, no quota bypass. This was controlled local concurrency, not global
horizontal scale validation. The isolated Node prefix loop (15 repetitions,
5,550 deltas) median CPU 178.856→0.428 ms; that is **only** the hot loop.

The current candidate cannot establish a production Free-Tier 10 ms gate
from local samples. Remaining hot functions include UTF-8 decode/encode,
stream scheduling/enqueue, JSON and GC. No provider quality or authorization
cut is justified by these numbers. Cloudflare's real invocation CPU readings
under live GLM-5.3, with exact deployed version, are needed to establish the
minimum actual CPU budget and p95/p99.

## Live acceptance (still pending)

Use the owner-admitted physical preview APK, deployed Worker version and
matching request UUID/trace. Keep the Free plan and existing quotas unchanged.
Collect invocation CPU time, wall time, memory when Cloudflare reports it,
first-delta elapsed time, terminal status, visible output length/token count
and request outcome from the same invocation. Compare short requests, a
long essay, all Thinking Modes, controlled 60/120/300-second fixture and
long actual inference; avoid excessive paid ILMU calls. Measure simultaneous
requests only within existing admission/concurrency limits. A CPU-killed
request is a failure/censored measurement, not a completed response or
a sample silently discarded from the failure rate. The actual paid inference
and production CPU metrics are not available to the offline profiler.
Do not claim Phase 2 or Free-Tier capacity accepted until live evidence passes.
