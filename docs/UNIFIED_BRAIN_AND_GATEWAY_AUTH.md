# Unified Brain and gateway installation identity

## Canonical Brain
- Source of truth: `contracts/aksara-brain.json` (revision, product identity, always-on `core`, `persona`, retrievable `knowledge` sections).
- `node scripts/sync-aksara-brain.cjs` writes the byte-identical generated copies used at runtime:
  `gateway/netlify/functions/lib/aksara-brain.generated.json` and `android-native/app/src/main/assets/aksara-brain.json`.
  `--check` fails CI when either is stale or when changelog or test-history text is present.
- Prompt shape: `core` is always sent and includes a compact map of the whole product, so a question with no selected
  section still describes all of Aksara rather than one module. Detailed sections are sent only when selected for the request
  (at most 4 by default, 6 accepted, 6,000 characters).
- Selection (`AksaraBrain.select`) fuses the local E5 ranking with a lexical BM25 ranking. Either is sufficient, so a cold E5
  engine never removes knowledge. The gateway runs the same BM25 ranking when Android supplies no usable ids. An explicit empty
  list is honoured; a list containing only unknown ids counts as no selection.
- When the `overview` section ranks first the question is about the whole product: the overview is followed by at most one
  section per `domain`.
- Every section has `domain`, `title`, a bilingual `gist` used only for retrieval, and `text`, the only part sent to a model.
- Routes: Adaptive (gateway), BYOK (`PersonalInferenceSession`), ChatGPT plan (`ChatGptPlanRouting.input`), on-device
  (`LocalChatRoute`, one section when the window allows) and voice (core plus the `aksara_product_knowledge` function).
- `contracts/aksara-brain-retrieval.json` holds bilingual questions with hand-written expectations and generated rankings.
  Node and JVM tests run the same file, so Android and gateway ranking cannot drift.
- Ranking orders reference text. It never gates a capability, and there is no second product corpus.

## Installation identity (operator-funded gateway)
- `POST /.netlify/functions/aksara-installation` returns a signed, anonymous token. Android attaches it as `X-Aksara-Installation`.
- Environment: `AKSARA_AUTH_SECRET` (>= 32 characters) enables it; `AKSARA_AUTH_MODE` is `observe` (default once a secret exists:
  per-installation limits, nothing rejected) or `enforce` (requests without a valid token get 401). Move to `enforce` only after
  the first release carrying the token is the dominant client.
- This is not device attestation. Anyone can mint a token (rate limited per IP), so it narrows abuse from per-IP to per-installation.
  Hardware-backed attestation (Play Integrity) needs a Google Cloud project and is not configured here.
- Shared guard: active automatically when `AKSARA_V5_REDIS_REST_URL` is set (`AKSARA_V5_GLOBAL_GUARD=false` opts out).
  `AKSARA_V5_PER_MINUTE` and the optional `AKSARA_V5_PER_DAY` apply per installation, falling back to IP.
- Studio quota and `STUDIO_MAX_LEASES` (default 2, max 16) use the same identity.

## Gateway environment: Studio salt and attribution origin

- `STUDIO_HASH_SALT` (required for Studio image/enhance quota; at least 16 characters, random, not a provider credential). Studio quota no longer falls back to `CLOUDFLARE_API_TOKEN`; without the salt the quota reservation fails closed with HTTP 503. **Deployment:** set it in the Netlify site environment before deploying this version. Changing or first setting it starts a fresh daily allowance for every installation once (counters are keyed by the salted hash).
- `ALLOWED_ORIGIN` is now also the default for the OpenRouter attribution `HTTP-Referer` and the BilikAntara research `User-Agent`; there is no personal domain in code. `OPENROUTER_REFERER` still overrides the referer.

## Release order for a new Brain revision

The release job on `main` compares the live gateway's `identityRevision` with `REVISION` in this repository and stops when they differ.

1. Merge. Netlify builds the production gateway from `main` (base directory `gateway`) when that directory changed.
2. Wait until the production deploy of the merge commit is Published. A deploy preview or branch deploy does not count.
3. Run `AKSARA_REQUIRE_NATIVE_REVISION=5 node scripts/verify-native-gateway.cjs --contract-only` on the merged commit; it checks the revision without calling a provider. Without `--contract-only` it also sends two synthetic requests that use provider quota.
4. Let the release job run. If it stopped at "Verify deployed gateway contract before publication", re-run that job after step 3 passes; never edit the check.

An older APK keeps working against a newer gateway: section ids the gateway no longer has are ignored and it ranks the sections itself. To roll back, republish the previous production deploy in Netlify; a release then stays blocked until the revisions match again.
