# Unified Brain and gateway installation identity

## Canonical Brain
- Source of truth: `contracts/aksara-brain.json` (revision, product identity, always-on `core`, `persona`, retrievable `knowledge` sections).
- `node scripts/sync-aksara-brain.cjs` writes the byte-identical generated copies used at runtime:
  `gateway/netlify/functions/lib/aksara-brain.generated.json` and `android-native/app/src/main/assets/aksara-brain.json`.
  `--check` fails CI when either is stale or when changelog or test-history text is present.
- Prompt shape: `core` is always sent. Product knowledge is sent only for the section ids selected for the request.
  Android selects ids with the local E5 model and sends `knowledgeIds`; the gateway validates them (unknown ids are ignored,
  at most 6, 6,000 characters). With no ids supplied the gateway falls back to a lexical (BM25) ranker. An empty list is honoured.
- Keyword admission is never the primary mechanism and never gates a capability.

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
