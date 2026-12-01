# Aksara Dedicated Gateway — migration preflight

This is a staged migration, not a live cutover. Android PR #37 and the existing production origins are unchanged.

Source: Native Gateway identity-parity PR #396, pinned commit `88051344101c9d13e0dd9943aaaebb62d679e30d`. Copy once, review and commit the resulting source to this repository. Do not clone the old repository during each deployment.

## Candidate gateway
Six Android endpoints: native chat, native stream, Gemini Live token, large upload, Studio image, Studio enhance. Local research/provider dependencies follow static imports. The existing Web Chat handler and Web streaming handler are forbidden in the extraction. No website pages, literary content, browser tests, or credentials are included intentionally.

## One-time import
```sh
git clone https://github.com/ShaifulRidhwan/shaifulridhwan-penulispuisigayabebas.git /tmp/aksara-gateway-source
git -C /tmp/aksara-gateway-source checkout --detach 88051344101c9d13e0dd9943aaaebb62d679e30d
python3 scripts/import-dedicated-gateway.py /tmp/aksara-gateway-source gateway
```
Review manifest and reconcile dynamic dependencies and actual Android call sites before committing the candidate. Run `npm ci` in gateway and the six extracted test files; add endpoint smoke tests, voice/upload/Studio mocks and deployment bundler checks. Restrict public functions to intended endpoints; check internal module placement and routing. Do not deploy the raw extraction without this review.

## Cutover gates
1. Create separate Netlify project with base directory `gateway`, server-only provider environment variables, CORS configuration and storage/quota isolation. Do not put secrets in APK, GitHub files or logs.
2. Validate native protocol, real provider attribution and streaming terminal frame; verify all nine text candidates and AI Horde queue capability as configured. Verify Voice token, upload and Studio separately with synthetic inputs. Do not conflate readiness with inference.
3. Audit Android BuildConfig and callers including ChatApi, Voice, Studio, upload and any extra endpoints; route to verified dedicated host in a separate PR. Keep current endpoints until acceptance, and preserve rollback.
4. Validate APK on device; only then retire the legacy dependency. Web PR #397 and browser CI do not gate the independent gateway.

Current blocker: no direct Netlify administration access or Git checkout network access in the assistant environment. Extraction has not been executed against the source; this PR only prepares the migration. No new Netlify site, secrets transfer, origin switch or deployment has occurred.

## Live deployment and credential recovery — 2026-12-02 MYT

- Candidate source imported in commit 28f6630: 54 tracked source files, 82/82 Node regression tests, six adapters loaded. Owner screenshot confirms production deployment of six functions at https://aksara-native-gateway.netlify.app.
- Live acceptance run 46736204447: native protocol, mesh patch, identity and parity assertions passed; HTTP 200 health. Observed Gemini HTTP 400 and all eight remaining text providers HTTP 401. After respecting the reported cooldown, the chat still returned HTTP 503. No successful inference, streaming or auxiliary service acceptance has been demonstrated.
- Likely credential migration issue: Netlify production secrets are write-only and are masked when exported in the UI/API/CLI. See https://docs.netlify.com/build/environment-variables/secrets-controller/. Do not attempt to extract secrets from runtime or print them. Owner must supply genuine values directly in the new project's Functions/Production context, from original copies or provider-issued keys. Preserve the old project/keys for rollback; do not revoke them prematurely.
- Start with GEMINI_API_KEY and GROQ_API_KEY (GROQ_FREE_CONFIRMED=true only if account is confirmed free), then verify CLOUDFLARE_ACCOUNT_ID and actual CLOUDFLARE_API_TOKEN (Workers AI may instead use CLOUDFLARE_WORKERS_AI_TOKEN or CLOUDFLARE_AUTH_TOKEN), NVIDIA_API_KEY (NVIDIA_FREE_CONFIRMED=true only if confirmed free), OPENROUTER_API_KEY, ZAI_API_KEY, TYPHOON_API_KEY, SEALION_API_KEY, CROWLLM_API_KEY. Verify AIHORDE_API_KEY separately; Ready does not prove inference. Check additional Gemini pool slots and signing/research settings as applicable. Keep ALLOWED_ORIGIN=https://aksara-native-gateway.netlify.app.
- Redeploy after credentials are corrected. Use the live acceptance workflow; do not lower protection, remove cooldown, or claim successful inference from health alone.
- Android opt-in QA flag: `-PaksaraDedicatedGateway=true` sets both BuildConfig origins to the dedicated hostname and enables native protocol. Default release origin remains unchanged. Added a MockWebServer route contract test (not yet executed by Gradle). Before enabling the flag for release, validate actual chat, NDJSON, Live token, Studio, upload and device QA, and reconcile CI gateway preflight with the deployed patch/identity version. Verify every direct caller and keep rollback until acceptance.
- Web PR #397 is not a release prerequisite for this migration. PR #38 remains draft. No production Android origin change or APK release performed.
