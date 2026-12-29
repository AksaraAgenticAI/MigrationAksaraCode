# Aksara Cloudflare preview

This preview runs the Android gateway contract on the Worker named `aksara-gateway`. The same nine function paths are used so a debug build can select the preview with a different origin. Use an isolated Worker and ledger for testing. The release build continues to use its production origin.

## Local verification

Run from `gateway` with the repository's Node version.

```sh
npm ci
npm test
npm run test:cloudflare
```

The Cloudflare smoke test bundles through Wrangler and executes in workerd. It verifies the streaming calculator, request IDs, the historical redirect failure and fail-closed redirect handling, the live protocol with controlled SSE (including 60/120/300-second wall-clock streams across low/medium/high Thinking Mode), free fallback during an ILMU recovery interval, and concurrent writes to its SQLite Durable Object. The long gate runs for approximately five minutes, using no Cloudflare account credentials or inference credit.

## Workers Builds

For a Git-connected preview, set the Worker’s build branch to `feat/cloudflare-gateway-preview` and the root directory to `gateway`. Leave the separate build command empty. Set the deploy command to the Wrangler command below with the account’s Workers subdomain. Once connected, a push to the selected branch triggers the first build. A deployment is ready for smoke testing when the gateway responds at the function path and the designated operator IP is configured.

## Account preview

Use an authorized Cloudflare session. Confirm `aksara-gateway` is available in the intended account. Replace the example Workers subdomain with the account's actual subdomain. The Worker accepts requests at this origin from the one operator IP configured as a secret.

```sh
npx wrangler deploy --var ALLOWED_ORIGIN:https://aksara-gateway.ACCOUNT_SUBDOMAIN.workers.dev
npx wrangler secret put AKSARA_PREVIEW_ALLOWED_IP
```

Enter the operator's public IP at the prompt. From that IP, smoke-test the calculator NDJSON path before configuring upstream keys. Set any provider credentials with `npx wrangler secret put SECRET_NAME`. The existing automatic free fallback policy is pinned by `AKSARA_FREE_FALLBACKS=true`; individual provider admission still requires its existing credentials and free-tier confirmation where applicable. No paid Workers AI routing is enabled by that flag. Use credentials scoped to the authorized preview. The native Workers AI binding is available behind the server variable `AKSARA_ENABLE_WORKERS_AI_BINDING=true`. Leave it unset for the initial ILMU comparison. Check the dashboard configuration and resource usage before enabling either paid service. Limits for ILMU are RM20 daily, RM50 weekly and RM80 monthly with a separate RM20 reserve. The preview ledger has no production balance import. It cannot meter simultaneous spending by Netlify: use one paid gateway at a time and reconcile actual account spending before enabling live preview spending. Keep the Cloudflare account budget at RM20/month and ILMU total allocation at RM100 (RM20 reserve), not two independent spend allowances. Never increase limits or delete a cooldown or pending reservation to make a test pass.

To install a debug build for the same preview:

```sh
cd ../android-native
./gradlew :app:assembleDebug -PaksaraPreviewGateway=https://aksara-gateway.ACCOUNT_SUBDOMAIN.workers.dev
```

The preview Worker reserves up to 330 seconds at ingress and the debug client gives that stream a 350-second total HTTP deadline. Idle and per-provider read budgets still apply. Verify time to first delta, terminal reason and Stop using `X-Aksara-Request-Id`. Compare 60, 120 and 300-second streams with a controlled upstream and run the same ILMU essay used for the Netlify baseline. Validate the Android app and check long-stream, native action, fallback, outbound web reader and the remaining route contracts on Cloudflare before production migration. Roll out credentials, quota reconciliation and access safeguards before any cutover.


## TypeError recovery and live acceptance

The pre-fix configuration (`440ef24`, compatibility date 2026-12-17) could not use the already fail-closed upstream `fetch(...,{redirect:"error"})`. The pinned workerd runtime reproduces the **exact** message, `TypeError: Invalid redirect value. Use "follow" or "manual". To use "error", enable the fetch_redirect_error compatibility flag.`, before any outbound request. The correct fix is the opt-in added by `03f9ef7`, not following redirects or relaxing admission. The current smoke test verifies both settings and proves a redirect cannot forward credentials to a second URL. This is not proof of the deployed version or the historical live request's stack: correlate the Worker deployment commit/compatibility flags and the request's actual log before attributing an incident.

For the live preview, verify the deployment is built from the reviewed PR head (including the flag) and its origin/IP bindings are configured; never copy secret values into diagnostics. Filter `[aksara-stream]` by the request UUID, capture `upstream_dispatch`, `upstream_headers`, `upstream_first_text`, `upstream_terminal`, and `terminal` or `upstream_failure`. Failure logs use bounded stage, error-name and category labels instead of raw error messages/stack/prompt/headers. For example `fetch_dispatch / TypeError / redirect_flag_missing` identifies the local incompatible fetch option. Preserve the old cooldown through its expiry.

From the allowed operator IP, test a short ordinary question, the same long essay as the Netlify baseline, and Quick/Autonomous/Deep with a fresh request UUID. Record model attribution (expected ordinary-chat model `ilmu-glm-5.3-flash`), time to first visible delta, elapsed time, terminal status, partial reason, and any fallback, and compare Android's own request UUID with the gateway trace. A controlled 300-second SSE fixture tests transport duration, not model output quality or live deployment. A live model may correctly complete earlier; do not force responses to spend five minutes. Verify cancellation, no invisible or repeated termination, IP/origin denial, quota visibility and remaining other route parity (issue reporting must not create an issue merely as a smoke test). Physical Android preview and real ILMU traffic remain separate gates. No production cutover, release or merge is authorized by these checks.
