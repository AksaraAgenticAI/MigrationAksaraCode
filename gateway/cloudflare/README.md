# Aksara Cloudflare preview

This preview runs the Android gateway contract on the Worker named `aksara-gateway`. The same nine function paths are used so a debug build can select the preview with a different origin. Use an isolated Worker and ledger for testing. The release build continues to use its production origin.

## Local verification

Run from `gateway` with the repository's Node version.

```sh
npm ci
npm test
npm run test:cloudflare
```

The Cloudflare smoke test bundles through Wrangler and executes in workerd. It verifies the streaming calculator, request ID and concurrent writes to its SQLite Durable Object. It requires no Cloudflare credentials or inference credit.

## Workers Builds

For a Git-connected preview, set the Worker’s build branch to `feat/cloudflare-gateway-preview` and the root directory to `gateway`. Leave the separate build command empty. Set the deploy command to the Wrangler command below with the account’s Workers subdomain. Once connected, a push to the selected branch triggers the first build. A deployment is ready for smoke testing when the gateway responds at the function path and the designated operator IP is configured.

## Account preview

Use an authorized Cloudflare session. Confirm `aksara-gateway` is available in the intended account. Replace the example Workers subdomain with the account's actual subdomain. The Worker accepts requests at this origin from the one operator IP configured as a secret.

```sh
npx wrangler deploy --var ALLOWED_ORIGIN:https://aksara-gateway.ACCOUNT_SUBDOMAIN.workers.dev
npx wrangler secret put AKSARA_PREVIEW_ALLOWED_IP
```

Enter the operator's public IP at the prompt. From that IP, smoke-test the calculator NDJSON path before configuring upstream keys. Set any provider credentials with `npx wrangler secret put SECRET_NAME`. Use credentials scoped to the authorized preview. The native Workers AI binding is available behind the server variable `AKSARA_ENABLE_WORKERS_AI_BINDING=true`. Leave it unset for the initial ILMU comparison. Check the dashboard configuration and resource usage before enabling either paid service. Limits for ILMU are RM20 daily, RM50 weekly and RM80 monthly with a separate RM20 reserve. The preview ledger has no production balance import.

To install a debug build for the same preview:

```sh
cd ../android-native
./gradlew :app:assembleDebug -PaksaraPreviewGateway=https://aksara-gateway.ACCOUNT_SUBDOMAIN.workers.dev
```

The preview Worker reserves up to 330 seconds at ingress and the debug client gives that stream a 350-second total HTTP deadline. Idle and per-provider read budgets still apply. Verify time to first delta, terminal reason and Stop using `X-Aksara-Request-Id`. Compare 60, 120 and 300-second streams with a controlled upstream and run the same ILMU essay used for the Netlify baseline. Validate the Android app and check long-stream, native action, fallback, outbound web reader and the remaining route contracts on Cloudflare before production migration. Roll out credentials, quota reconciliation and access safeguards before any cutover.
