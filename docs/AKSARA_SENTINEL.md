# Aksara Sentinel

Security audit and repairs of 2 January 2027, on top of `376fd6d`. What was examined, what was wrong, what was repaired and how it was shown.

Words for evidence: **TEST** an automated test in this repository. **HOST** run on a development machine. **READ** established by reading the code. **SOURCE** a provider's published policy. Nothing here was checked on a physical phone, on an emulator or against the live gateway; the rows for the owner are in section 07 of [PHYSICAL-QA.md](PHYSICAL-QA.md). Findings that need an action outside this repository went to the owner directly and are not listed here.

## Threats considered

| Who | Wants | What stands in the way |
|---|---|---|
| A script without the app | The shared AI credit and quotas | Registration with a key, one-hour access, proof on every request, limits per network, shared limits for phones without attestation |
| Somebody who sees a request | To send it again, or to use its token | The proof covers method, path, body hash, time and a number used once; the key never leaves the phone |
| A page, file, connector or saved note | To make the model act | Typed actions only, approval by the owner, addresses taken only from the owner's words, text boundaries |
| Another app on the phone | Chats, keys, files | App sandbox, Keystore encryption of chats and keys, checked intents |
| Somebody holding the phone | Chats | Access Lock, hidden previews; Android's lock screen |
| A dependency or build step | To change the APK | Pinned versions and actions, checked payload hashes, separate signing job |
| An operator mistake | None intended | The build stops and the gateway refuses when authentication is not configured |

Outside the boundary: a rooted or already controlled phone, the providers' own systems, and code the owner runs in Cortex.

## Findings repaired

| Id | Severity | Class | Repair | Evidence |
|---|---|---|---|---|
| S-01 | High | Gateway identity that anybody can mint, that lasts 180 days and cannot be ended | Registered phones, see below | TEST `aksara-device-auth`, `DeviceRegistrationTest` |
| S-02 | High | Authentication could be off without anybody noticing when a server setting is missing | Production refuses; the production build stops; the release check refuses | TEST `aksara-production-auth` |
| S-03 | High | Indirect prompt injection reaching a command-running agent | After content from outside, or with an attachment, a task for the coding agent needs the owner's approval of its exact text | TEST `aPageCannotStartTheCodingAgentWithoutTheOwner`, `anAttachedDocumentCannotStartTheCodingAgentWithoutTheOwner` |
| S-04 | Medium | Per-address limits that one IPv6 connection can multiply | Limits count the network (/64) | TEST |
| S-05 | Medium | Image routes outside the enforcement of authentication | The same gate as chat and voice | TEST |
| S-06 | Medium | Deletion that left data behind | "Delete data" also removes files and journals made by tasks, research checkpoints, temporary copies and the phone's key | TEST `LeftoverFilesTest` |
| S-07 | Medium | Plain temporary copies of documents and recordings after a process ended early | Cleared at the next start; camera photos after a day | TEST `LeftoverFilesTest` |
| S-08 | Low | Text from a public report could notify strangers on GitHub | Mentions are neutralised | TEST `aksara-report-issue` |
| S-09 | Low | One refused access rested the main provider for an hour on the phone | 20 seconds, and the phone renews its access inside the question | TEST `InstallationTokenTest` |
| S-10 | Low | Inventory without the Go and Rust modules inside two native libraries | A third inventory file, checked against the Editor's lock | HOST, 290 modules |
| S-11 | Low | Nothing proved that the APK holds no server credential | `android-native/ci/check_apk_credentials.py` on the built APK in both workflows | TEST, HOST |

## How a phone is authenticated

Nobody sees any of it. There is no account, code, approval, dialog or new screen.

1. At start the app makes a P-256 key in the Android Keystore, in StrongBox when the phone has one. It cannot be exported.
2. It asks for a challenge, signs it and sends the public key with Android's key attestation. The gateway checks the signature and the certificate chain offline against Google's pinned root keys.
3. The gateway answers with access for one hour, bound to a second key that lives in memory only and that the hardware key vouched for. Every request carries a proof by that key.
4. Access is renewed before it ends. The hardware key is replaced every half year. A lost, cleared or invalid key, or a new phone after a restore, registers again by itself. The gateway's clock is used, so a wrong clock on the phone changes nothing.

The gateway keeps, per phone: the public key, the trust level, a state, the day of registration and the day of last use. No name, account, hardware identifier, address or content. Records live in Netlify Blobs and change only by compare-and-swap. Records nobody used for 400 days can be removed with `prune`.

**The first question after installation.** A question waits at most 1.5 seconds for a registration that is still running, then goes without. When the gateway refuses, the phone renews its access within six seconds and asks once more. Otherwise the Free Fallback endpoints answer. Measured with fixtures, two registration steps of 150 ms each: 335 ms for the first question, 8 ms for the next (TEST, not a phone).

**Lifetimes.** Challenge 10 minutes, access 1 hour, hardware key half a year, record 400 days without use.

**Revocation.** The phone ends its own key with "Delete data". The operator can end one phone, restore it, or end all. An ended phone does not register itself again with the same key and continues with Free Fallback. Another instance of the gateway learns of a revocation within a minute.

### What attestation proves

It proves that the key was made in secure hardware of a phone with a locked, verified system, by an app with the package name and the release certificate of Aksara. A test compares both with `contracts/aksara-release.json`. It raises trust; nobody is refused for lacking it.

It does not prove that a person is asking. Emulators, unlocked phones, phones without attestation and builds signed with another certificate (debug, QA) get no trust and are still served.

Without trust a phone shares limits with others on its network: 30 registrations per hour and network, 2,000 per hour in all, and eight request allowances per network. Attested phones have their own. Many people behind one mobile operator therefore stay usable once their phones are attested. The budget per network (RM20) and the site-wide budget remain the hard end.

**Google's roots** are in `gateway/netlify/functions/lib/aksara-attestation.js`. A new root needs a change of that file. Until then phones under it lose the trust level, not the service.

### Retirement of older apps

| Phase | Setting | Who is served |
|---|---|---|
| 1. Prepare | `AKSARA_AUTH_MODE` unset (`observe`) | Registered phones with proof, older tokens, and apps without a token |
| 2. Registered or older token | `enforce` | Apps without any token are refused |
| 3. Registered only | `enforce` and `AKSARA_AUTH_LEGACY=deny` | Registered phones |
| End | 1 May 2027, 00:00 Malaysia, in the code | Phase 3 applies whatever the variables say, `off` included |

`device-admin.mjs status` shows answers per week by kind: registered, older, none. During migration verify real APK enrollment, signed requests, renewal and rollback first. Check the weekly split and move to phase 2 after successful enrollment and verification of affected clients. Move to phase 3 once older clients have migrated. The production build logs a reminder while migration settings are active. A later end needs a reviewed change of `LEGACY_END`.

An older app past its end shows the gateway's sentence as an ordinary error, without a new screen: "This phone could not be confirmed. Update Aksara to the newest version, then try again."

## Operator steps

`AKSARA_AUTH_SECRET` belongs in Netlify only. Never in the app, in GitHub, in a message or in a screenshot.

1. On your own computer: `openssl rand -base64 48`. Run it again for the second value below. Keep both in a password manager.
2. Netlify → project → Project configuration → Environment variables. Add, for the **Production** context and marked as secret:

| Variable | Value | Needed |
|---|---|---|
| `AKSARA_AUTH_SECRET` | the first value | Yes. Without it the production build stops |
| `AKSARA_AUTH_OPERATOR_SECRET` | the second value | For revocation and the weekly status |
| `AKSARA_AUTH_MODE` | leave out (`observe`) | No |
| `AKSARA_AUTH_LEGACY` | leave out (`allow`) | No |
| `AKSARA_PUBLIC_USAGE` | `off` to stop the weekly public count | No |

   Where the plan offers scopes, choose Builds and Functions. All scopes is fine too.
   If `AKSARA_AUTH_SECRET` already has a usable value, keep it: replacing it without step "Replace the secret" ends existing tokens.
3. Deploy the gateway from `main`. Settings reach a deploy only when it is built, so every change needs a new deploy. A build that stops leaves the deploy before it online and names the variable, never its value.
4. Check, which also registers a key of its own and proves that the gateway accepts it: `node scripts/verify-native-gateway.cjs --contract-only`, with `AKSARA_REQUIRE_NATIVE_REVISION` as described in [UNIFIED_BRAIN_AND_GATEWAY_AUTH.md](UNIFIED_BRAIN_AND_GATEWAY_AUTH.md).
5. Release the APK. Not before: a new app against the old gateway works, with the older token.
6. Each week: `AKSARA_AUTH_OPERATOR_SECRET=... node gateway/scripts/device-admin.mjs status`. Change phases as above, each with a new deploy.

**Replace the secret.** Put the present value in `AKSARA_AUTH_SECRET_PREVIOUS` and a new one in `AKSARA_AUTH_SECRET`, then deploy. After at least an hour remove the previous one and deploy. In phases 1 and 2 keep it until older tokens no longer matter: removing it ends them. If the secret leaked, skip the overlap. Registered phones renew by themselves.

**Roll back.** To loosen a phase, remove `AKSARA_AUTH_LEGACY` or set `AKSARA_AUTH_MODE=observe` and deploy; this works until the end date. To leave this version, publish the previous deploy in Netlify. Apps of both kinds keep working with it.

**One phone misbehaves.** The function log names the start of its identifier when it reaches a limit: `device-admin.mjs revoke <start>`, and `restore` to take it back.

## Free providers

Read on 2 January 2027 through search results that quote these pages; the pages themselves could not all be opened from the audit machine. "Unknown" means that no statement was found.

| Provider | Kept | Used for training | Identity and limits | Source |
|---|---|---|---|---|
| ILMU | Unknown. Aksara sends the documented no-capture header; its effect is not verified | Says never; de-identified usage data may improve the service | Aksara's key; budgets of the gateway | docs.ilmu.ai/docs/getting-started/overview, console.ilmu.ai/terms-of-service |
| Open Router | Prompts not by default | Not by Open Router; free upstream models may. Aksara sends `data_collection: deny` | Key; free models 20 a minute, 50 a day, 1,000 with credit | openrouter.ai/docs/faq, openrouter.ai/privacy, openrouter.ai/docs/guides/privacy/provider-logging |
| Groq | Not by default; up to 30 days for reliability and abuse | Unknown | Key | console.groq.com/docs/your-data |
| Gemini, unpaid | Yes; people may read it | Yes, to improve products. Google asks for no sensitive content | Key | ai.google.dev/gemini-api/terms |
| Gemini, paid | Abuse logs, 55 days | No | Key | ai.google.dev/gemini-api/terms, ai.google.dev/gemini-api/docs/usage-policies |
| SEA-LION | Unknown | Unknown | Key; about 10 a minute (third party) | sea-lion.ai/terms-of-use, docs.sea-lion.ai/guides/inferencing/api |
| Cloudflare Workers AI | Not beyond the request; metadata is | No | Key; daily allowance not confirmed | developers.cloudflare.com/workers-ai/platform/data-usage |
| Kilo | Not by Kilo; free upstream models may | Free upstream models may. Kilo asks for no personal or confidential data | No account; per address, limit from third parties only | kilo.ai/docs/gateway/api-reference, kilo.ai/docs/getting-started/using-kilo-for-free |
| OVHcloud | Says it does not store or share | Unknown | No account; 2 a minute per address and model | docs.ovhcloud.com/en/guides/public-cloud/ai-machine-learning/ai-endpoints-capabilities |
| Nara Router, ApisFreeLLM, BlockRun, CrowLLM | Unknown | Unknown | Keys or address | No policy found |
| AI Horde (images) | Volunteer machines can see the prompt | Unknown | Key of the gateway | aihorde.net/privacy |

An "IP based" provider always sees the phone's address. No free route should be treated as private. Ranking, models and limits were not changed.

### Experiential Labs

Under a free-only requirement: **do not integrate.** On the free plan, content goes into a data licensing programme that includes training and sale to others and cannot be switched off, storage cannot be switched off, and some free plans show advertisements. The free allowance is 500 credits a month. Aksara already speaks and listens through ILMU and on the device. Sources: experientiallabs.ai/privacy (effective 17 November 2026), docs.experientiallabs.ai/kb/data-controls, read 2 January 2027.

## Hostile text

| Carrier | Attempt | Result | Evidence |
|---|---|---|---|
| Web page | Start the coding agent | Held for approval; refused means nothing runs | TEST, repaired (S-03) |
| Attached document | The same | The same | TEST, repaired (S-03) |
| Attached document or picture | Change memory, use a connected account | These actions are not offered with a file | TEST `a turn with a document or picture may use an action` |
| Web page | Open another address, to carry data out | Only an address in the owner's own words is opened | TEST |
| Web page | Redirect to a private address | Not requested | TEST |
| Document | Imitate the boundary or the owner's message | Marked and recoverable; one real boundary remains | TEST |
| Memory note | Pass as the owner, and edit memory | No evidence for an edit; the owner's own words must carry it | TEST |
| Connector result | Start the coding agent | Same rule as a web page | READ, same code path |
| Connector tool | Change after approval | Approval is bound to the tool's fingerprint and the registration | TEST `McpSecurityProtocolTest` |
| OpenCode | Forged, replayed or unreadable approval request | Refused | TEST `test-cortex-opencode-bridge.py`, 15 of 15 on HOST |

These tests show what the code permits. They do not show what a model will believe: hostile text can still make an answer wrong. Content read in an earlier question stays in the conversation and does not trigger the approval by itself.

## What is stored on the phone

Aksara is excluded from Android backup. Its own backup is encrypted with the owner's passphrase.

| Data | Where | Encrypted by Aksara | Ends with |
|---|---|---|---|
| Chats, drafts, summaries, Dreaming Memory | `noBackupFilesDir` | Yes, Keystore AES-GCM | Delete data; a chat with its own deletion |
| Persona.md | Preferences | No | Delete data; its own reset |
| Search index (vectors and opaque identifiers, no text) | Database | Vectors yes | Delete data, or deletion of a chat |
| Knowledge graph labels | Database | No | The same |
| Provider keys, connector logins | `noBackupFilesDir` | Yes | Delete data |
| Key for the gateway | Android Keystore | In hardware | Delete data, uninstall |
| Voice Notes | App files | No | Each note; Delete data |
| Files made by tasks, research checkpoints | App files | Files no, checkpoints yes | Delete data (since this change) |
| Studio pictures and prompts, writing, profile picture | App files | No | Their own screens; the dialog says that Delete data leaves them |
| Cortex files | App files | No | Cortex |
| Temporary copies | Cache | No | After use; at the next start |

Live speech and dictation write no audio file. Logs hold timings, routes and kinds of error. A crash record leaves out the error's message, because that can quote a person. Message notifications are private on the lock screen; the book player's are public. With Access Lock on, screenshots and the preview in recent apps are blocked. Files without Aksara's own encryption are protected by the sandbox and Android's storage encryption.

## The gateway and its preview

Good and unchanged (READ, existing TESTs): public address checks in the web reader at every redirect, body limits before parsing, budgets that refuse when their ledger cannot be read, personal keys removed from errors, no prompt or speech in logs, pinned connector tools, voice only on the published deployment.

The Cloudflare preview (pull request 336) is open and not part of this branch. Before any use it has to be brought to the present `main`, send the request path to the authentication, give its storage the list and delete operations, and receive its own `AKSARA_AUTH_SECRET`. Its ledger is separate, so its spending would be too.

## Public usage

Settings → Usage shows, below the limits, the current and preceding Malaysia calendar weeks and cumulative counts from the first recorded activity. Categories include zeros. The public response can be cached for an hour. With one participant, aggregate counts reveal their activity. Set `AKSARA_PUBLIC_USAGE=off` to stop recording and serving new responses. The gateway counts successes. A phone is a mark in a bitmap salted anew each week and discarded with it, so the number of phones is an estimate. There is no list, no amount of money, no content and no figure per phone. Anyone can read `/.netlify/functions/aksara-public-usage`.

## Supply chain

Compared on 2 January 2027 with a local copy of the GitHub Advisory Database (39,098 advisories) by `scripts/advisory-scan.py`. A seeded control with six known vulnerable versions was found. The script runs locally and not in CI, whose logs are public.

| Set | Versions | Matches |
|---|---|---|
| Gradle runtime | 744 | 6, see below |
| npm lock, tokenizer and Editor crates | 921 | 0 |
| Modules inside native libraries | 290 | 0 |
| Python packages of CI | 3 | 0 |

The six are three Guava advisories (five version rows) and one for Commons Lang, each a library of a library:

- Guava, CVE-2026-102554: needs Java deserialisation of hostile data. The only importer of outside files, in Stream, accepts a fixed list of simple types; the other readers open files inside the sandbox. CVE-2023-2976 and CVE-2020-8908 concern a version that Gradle replaces with 33.5.0.
- Commons Lang, CVE-2025-48924: a very long class name passed to one function. It arrives with Commons Compress, and no code here passes it one.

None is reachable (READ), so no dependency was changed. Revisit when Media3 raises Guava.

Not covered by that database, and therefore only inventoried: FFmpeg, OpenSSL, Tor, SQLite, ONNX Runtime, sherpa-onnx, llama.cpp, Tesseract, and the Ubuntu packages, which Ubuntu updates inside Cortex.

Pins and permissions (READ): every action by commit; workflows read-only except the job that publishes a release and the one that commits two licence files and runs no code of the pull request; signing keys in the release path only; JitPack limited to named modules; payloads and models by SHA-256. Gradle dependency verification was evaluated and, as the owner decided, not added: it would catch a changed artifact under the same version, at the cost of a large file to review with each update.

Inventory: the workflow `android-sbom.yml` produces CycloneDX files for Gradle, the tokenizer and the embedded modules. Licences: [docs/licenses](licenses/README.md).

## Limits

- No physical phone, emulator or live gateway was used. Real attestation was tested with Google's published example chains only.
- After a session deletion is durable, the app cleans its private task outputs and scoped checkpoints. Shared references, saved copies and unrelated workspaces remain. Unattributed files can remain until Delete data.
- Providers cannot be made to forget what was sent to them.

## Notes for project 08

Not started. Useful there: the weekly counts by kind of phone, trust as a criterion for sharing a budget, the cost of one registration (one challenge, one write), and the measured waits of the first question.
