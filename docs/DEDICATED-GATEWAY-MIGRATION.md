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
