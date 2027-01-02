# Unified Brain and gateway installation identity

Bisik is part of the always-on Shared Brain identity and a retrievable product section, not an independent model/provider. Sara remains a separate voice character; Cortex retains its Linux identity. [Branding contract](BISIK_BRANDING.md).

## Canonical Brain
- Source of truth: `contracts/aksara-brain.json` (revision, product identity, always-on `core`, `persona`, retrievable `knowledge` sections).
- `node scripts/sync-aksara-brain.cjs` writes the byte-identical generated copies used at runtime:
  `gateway/netlify/functions/lib/aksara-brain.generated.json` and `android-native/app/src/main/assets/aksara-brain.json`.
  `--check` fails CI when either is stale or when changelog or test-history text is present.
- Prompt shape: `core` is always sent and includes a compact map of the whole product, so a question with no selected
  section still describes all of Aksara rather than one module. Detailed sections are sent only when selected for the request
  from the versioned catalogue. After the initial four lexical matches, additional sections must cover another query subject. Semantic matches retain their similarity thresholds. Android and the gateway render unique selected sections in full. BYOK reserves their actual length. Local inference fits complete sections into its available UTF-8 budget.
- Prompt order, on the gateway (`native-prompt.js`) and on Android (`NativePromptAssembler`): what is the same for every question
  comes first (core, persona, fixed rules, action instructions), then product knowledge and the rules of this question, and the
  clock last. Providers with prefix caching, ILMU among them, reuse only the identical beginning. Do not put text that depends on
  the question before the fixed part.
- The user's own words close the turn under `[Mesej pengguna]`. Memory, summary, documents and results come before them as labelled
  reference. A message without reference material travels alone. Reference and message share one user turn, because not every
  provider accepts two in a row: the boundary is text, not a separate role. Labels inside saved or attached text get one `~` after
  the bracket (removing one gives the original, and the provider is told), and
  typed actions on memory accept a value only in words of the message itself.
- A memory change (`memory.manage`) has one rule on both sides: a new value is the owner's own word from this message. Which saved
  entry it belongs to may be the model's choice ("aku dah pindah, skrg duduk Ipoh" names none). The app accepts only one that exists.
  A deletion must be named in the message. None of that is consent: unless the app reads the same change from the message by itself, it
  shows the owner the exact change (entry, old value, new value) and writes only what they allow (`OwnerMemoryChange`). Every deletion is
  shown. The answer ends with a native receipt of what was stored, also when the model took no memory action or its action was refused.
  The reading beside an answer and the later background reading keep every known entry (`keepKnown`): they add new ones, and a change they
  read in the open conversation goes to the same card. Until a message is read, the Inspector shows its memory change as pending.
  A fact is taken from a sentence without a model only when its wording states it; the rest waits for the model or the background reading.
- E5 scores of short texts all lie between about 0.77 and 0.85. Product sections are selected by how far they lead the median section
  (`UnifiedContextEngine.leadingSections`). Saved facts are only ordered by score, and the room for memory decides: every level that
  left out half of them also lost needed ones. A fact is not recited because the prompt says so, not because it was withheld.
- A per-turn control token closes the action instructions, so the text before it repeats.
- Selection (`AksaraBrain.select`) fuses the local E5 ranking with a lexical BM25 ranking. Either is sufficient, so a cold E5
  engine never removes knowledge. The gateway runs the same BM25 ranking when Android supplies no usable ids. An explicit empty
  list is honoured; a list containing only unknown ids counts as no selection.
- When the `overview` section ranks first the question is about the whole product: the overview is followed by at most one
  section per `domain`.
- Every section has `domain`, `title`, a bilingual `gist` used only for retrieval, and `text`, the only part sent to a model.
- Routes: Adaptive (gateway), BYOK (`PersonalInferenceSession`), on-device
  (`LocalChatRoute`, one section when the window allows) and voice (core plus the `aksara_product_knowledge` function).
- `contracts/aksara-brain-retrieval.json` holds bilingual questions with hand-written expectations and generated rankings.
  Node and JVM tests run the same file, so Android and gateway ranking cannot drift.
- One question can name several features. A term that a chosen section already covers counts for little when the next section
  is chosen, so each named feature gets its own section within the same limits. Both rankers implement this.
- The core states the difference between features that are easily confused, because BYOK and small context windows may receive
  the core alone. It also tells the model to say it is unsure about an unknown Aksara feature, not to deny it.
- Ranking orders reference text. It never gates a capability, and there is no second product corpus.

### Adding, renaming or removing a feature
Do these in the same pull request as the code:
1. Edit the section that owns the feature in `contracts/aksara-brain.json`, or add one. Describe what the source does, not what
   is planned. Put the words people use for it, in Malay and English, in `gist`.
2. Add, rename or remove its row in `contracts/aksara-brain-features.json`: name, owning section, source files, and `core` when
   the always-on map must name it. A removed feature moves to `retired.names` and is described in the `retired-features` section.
3. Add at least two natural questions to `contracts/aksara-brain-retrieval.json` with the section you expect. Write expectations
   by hand; `ranked` is generated.
4. Raise `revision` and the `AKSARA SHARED BRAIN V…` marker, then run `node scripts/sync-aksara-brain.cjs`.
5. Run `node --test tests/aksara-knowledge-sync.test.cjs` and the JVM test `AksaraBrainTest`.

The test reads the provider list, the order of Settings, the ILMU model for each kind of work, AI Models rows, dashboard entries, wallpapers, thinking modes, attachments and connectors from the
source, so a change on those screens fails until the Brain follows. A feature with no such list is covered by its inventory row:
the test fails when its source file disappears, its section stops naming it, or no question retrieves that section. It cannot
notice a new feature inside an existing package that nobody adds to the inventory; reviewers must ask for the row.

## Installation identity (operator-funded gateway)
- Each phone registers by itself with a key of its Android Keystore and gets access for one hour. Requests carry it as
  `X-Aksara-Installation`, with a proof for that one request in `X-Aksara-Proof`. Endpoint: `POST /.netlify/functions/aksara-installation`
  (`challenge`, `enroll`, `renew`, `rotate`, `revoke`, `operator`; a request without an action still returns the older token until its end).
  The texts both sides sign are in `contracts/aksara-device-proof.json`.
- Environment: `AKSARA_AUTH_SECRET` (at least 32 characters) is required in production. Without it the production build stops, and a
  running gateway answers protected routes with 503. `AKSARA_AUTH_MODE` is `observe` (default), `enforce` or `off`; an unknown mode counts as
  `enforce`. `AKSARA_AUTH_LEGACY=deny` ends the older tokens. From 1 May 2027 both are ignored: only registered phones are served.
- Phases, operator steps, rotation, rollback and what attestation proves: [AKSARA_SENTINEL.md](AKSARA_SENTINEL.md).
- Shared guard: active automatically when `AKSARA_V5_REDIS_REST_URL` is set (`AKSARA_V5_GLOBAL_GUARD=false` opts out).
  `AKSARA_V5_PER_MINUTE` and the optional `AKSARA_V5_PER_DAY` apply per installation, falling back to IP.
- Studio quota and `STUDIO_MAX_LEASES` (default 2, max 16) use the same identity.

## Gateway environment: Studio salt and attribution origin

- `STUDIO_HASH_SALT` (required for Studio image/enhance quota; at least 16 characters, random, not a provider credential). Studio quota no longer falls back to `CLOUDFLARE_API_TOKEN`; without the salt the quota reservation fails closed with HTTP 503. **Deployment:** set it in the Netlify site environment before deploying this version. Changing or first setting it starts a fresh daily allowance for every installation once (counters are keyed by the salted hash).
- `ALLOWED_ORIGIN` is now also the default for the OpenRouter attribution `HTTP-Referer` and the BilikAntara research `User-Agent`; there is no personal domain in code. `OPENROUTER_REFERER` still overrides the referer.

## Release order for a new Brain revision

The release job on `main` compares the live gateway's `identityRevision` with `REVISION` in this repository and stops when they differ. The credential-free health response exposes only the stable release version fields and an unavailable, empty catalogue schema alongside the existing minimal provider status. Detailed provider diagnostics, catalogue fetches and synthetic probes still require a verified installation. The release contract check does not consume provider quota.

1. Merge. Netlify builds the production gateway from `main` (base directory `gateway`) when that directory changed.
2. Wait until the production deploy of the merge commit is Published. A deploy preview or branch deploy does not count.
3. Run `AKSARA_REQUIRE_NATIVE_REVISION=5 node scripts/verify-native-gateway.cjs --contract-only` on the merged commit; it checks the revision without calling a provider. Without `--contract-only` it also sends two synthetic requests that use provider quota.
4. Let the release job run. If it stopped at "Verify deployed gateway contract before publication", re-run that job after step 3 passes; never edit the check.

An older APK keeps working against a newer gateway: section ids the gateway no longer has are ignored and it ranks the sections itself. To roll back, republish the previous production deploy in Netlify; a release then stays blocked until the revisions match again.

## ILMU (trial)
ILMU answers first for everybody. Most of it is paid from the owner's credit; a part uses the monthly tokens of the owner's Claw Free plan. The owner decided on 27 December 2026 that no device needs a token, a login or
any other setup.

- This is an open paid route, not a secured one. Whoever uses Aksara, or finds the gateway's address, can spend the credit. What
  bounds the loss are the daily, weekly and monthly limits below, the number of requests at once and the gateway's ordinary rate limits.
- Netlify variables: `ILMU_API_KEY` (the key from the ILMU console). Optional: `ILMU_DAILY_LIMIT_MYR` (default 20), `ILMU_DAILY_LIMIT_PER_IP_MYR` (default 20),
  `ILMU_WEEKLY_LIMIT_MYR` (default 50, Monday to Sunday in Malaysia time), `ILMU_MONTHLY_LIMIT_MYR` (default 80) and
  `ILMU_MAX_CONCURRENT` (answers at once, default 6), `ILMU_MAX_CONCURRENT_ASR` (open microphones, default 12, at most two for one installation), `ILMU_MAX_CONCURRENT_TTS` (default 6), `AKSARA_STREAM_LIMIT_SECONDS` (default 30, at most 60: how long Netlify lets the streaming function run. Netlify documents 60, but on 2026-12-27 it ended this site's at 30; raise it only once a longer answer is seen to arrive). Set them for Production only. A deploy must follow a change.
- The key stays on the gateway. A caller cannot send an ILMU key of its own, and the app holds none.
- Two pools, one key. The key has to belong to the ILMU account that holds the Claw plan. The plan serves `ilmu-nemo-nano` and is never charged
  in ringgit; the credit serves the other two models. Which is asked first (`modelsFor`):

  | Work | First | When that pool is empty |
  |---|---|---|
  | Quick Thinking, Autonomous, Deep Reasoning | `ilmu-glm-5.3-flash` (credit) | plan |
  | Inner steps with JSON or forced tools, connector tasks | plan | `ilmu-mini-v3.3` (credit) |
  | Pictures | as without the plan | plan |
  | Project steps | `ilmu-mini-v3.3` | plan |

  A pool is empty when one of Aksara's limits is reached (credit only) or ILMU answers `402`, `billing.no_allocation` or `billing.token_quota_exhausted`; for the
  plan also `403` or `404` with a code that names the model, an account without it. The code is read from the header or the body. Only then is the other pool asked, once, before any answer exists. A rate limit, an outage or a
  rejected key never leads to the other model: ILMU as a whole rests, and Free Fallback answers. The plan is tried again after an hour, the credit after 15 minutes.
  The plan's model thinks only from effort `medium` up, so inner steps get its direct answer and a question in Quick Thinking is sent to it with `medium`.
  Free Fallback comes after both, for every kind of work (owner, 2026-12-27). A project that moved to the plan does not go back; an app from before this change cannot record the move, so its running project goes on with Free Fallback.
  Measured through the deployed gateway on 2026-12-28, few samples: without thinking the plan's model answered in 0.6 to 1.7 seconds, but got 2 of 3 sums and 2 of 2 logic
  questions wrong, missed a remembered allergy, and sent none of 6 app actions, twice claiming that it had. `ilmu-glm-5.3-flash` at `medium` took 3 to 12 seconds, was right on each of these questions
  (asked once each) and sent the picture action. The plan's model with `medium`, and its inner steps, have not been measured.
- The app asks the gateway first while ILMU can answer. While it rests, or when the gateway has no key, the app chooses between
  the gateway and the public endpoints by measurement, exactly as it does without ILMU.
- `lib/aksara-ilmu.js` owns the models, request shape, prices and ledger. ILMU is first in the route order; the rest of Adaptive follows. A refusal before output (402, 429, 5xx, authentication) falls back.
  One question has several steps; once ILMU gave it nothing, none of the later steps asks or pays ILMU again. After
  visible output or an uncertain tool action nothing is repeated.
- What Aksara does on its own (conversation summary, reflection, memory proposals) never uses ILMU: the app does not offer it, and the
  gateway removes it from such a request. Its credit is for questions.
- ILMU is the main provider, not a dependency. After a refusal it rests, and questions go straight to Free Fallback without asking
  it again: 15 minutes for an empty balance or a used-up quota, at most 15 minutes at a time for
  Aksara's daily, weekly and monthly limits, so a raised limit or a new day is noticed by itself, a minute (or the time ILMU
  names) for a rate limit, five minutes for a rejected key, and for an outage 15 seconds, then one minute,
  then five minutes while ILMU stays silent. That count is in the ledger, so no other phone waits for a silent ILMU; five minutes is the
  most, and one answer clears it. Afterwards the next question tries it first again; nobody has to do anything.
  The phone keeps the remaining wait and returns it, so a restarted gateway respects it too, for Chat and for the Cortex composer. Verified with fixtures only
  (`gateway/tests/aksara-ilmu.test.cjs`, `PublicInferenceEngineTest`), not against the live service.
- Chat, selected text and the Cortex composer's question use this route. The OpenCode agent inside Cortex keeps its own
  provider and key, and does not use ILMU.
- The ledger is a compare-and-swap record in Netlify Blobs per Malaysian calendar month. A reservation is made before a request
  and replaced by the cost computed from the reported usage, even when that is higher. Text and output are reserved at an upper
  bound; pictures and PDFs at an estimate, so the last request before the limit can pass it. Nothing is sent after that. A request
  cut off without a usage report counts at its reservation. If the ledger cannot be read within 2.5 seconds, nothing is sent and Free
  Fallback answers. The answer goes out before the ledger is written; until it is written the reservation counts.
  The app closes the connection at the final frame, so the write is handed to Netlify's `context.waitUntil`. How long Netlify honours that after a disconnect has not been measured on the live site. If the write is lost,
  the reservation stays for two minutes and then counts as spent in full: the ledger can only be too high.
- A connector task stays with one provider from beginning to end. ILMU is chosen for it only if the ledger shows room for this caller and
  ILMU has not reported an empty balance or a rejected key. If ILMU still refuses its first request, before any connector action, the app picks
  another provider and asks the owner again with that provider's name. After an action the model never changes.
- A project step uses ILMU too and keeps its model. When ILMU never answers a step (no credit, limit, no key, outage), that step goes on with Free
  Fallback in the same request, and the project records and keeps the model that took over. No other provider can be replaced this way.
  When the gateway has no free answer for that step either, the phone asks a public provider that suits long work.
- Thinking Mode selects the depth, and between the pools the model, wherever the owner asks: Chat with or without pictures, selected text
  (effort `low`, `medium`, which ILMU rounds up to `high`, and `high`). Deep Research is always deep; a short
  verdict of the Cortex composer always uses the lowest. The fast paid model does
  the steps of a project: a file must be complete within one request, and on 2026-12-27 the same four-page report took 8 seconds on the fast
  model and did not finish on the reasoning model. Thinking Mode still guides the plan and content of a project, on every provider. A question
  keeps the mode it was sent with; Retry, Edit and Regenerate use the mode that is chosen then.
- While another provider can still answer, ILMU is left 12 seconds before the end if it has shown nothing and proposed nothing. That
  does not count as a failure of ILMU. An answer after a search or about a picture is shown while it is written, like any other.
- ILMU gives its reasoning model a web search of its own, without a switch. By the owner's decision the model may use it in Chat, with or
  without pictures. It costs RM0.04 each time and the query goes to a search company, so the model is told to search for the public subject only and
  to name the sites it used. ILMU reports neither the search nor its sources: the source list under an answer comes from Aksara's own Web
  Search alone. Steps that must stay with the text they were given (combining research, selected text, the Cortex composer's question) are
  told not to search; that is an instruction, not a guarantee.
- Each request to that model holds room for one search. An input far larger than what was sent is booked as one; several searches in one answer,
  or one beside a picture, are not recognised. The ILMU console shows the real number. The usage of 2026-12-27 (21 requests to this model) holds no search.
- The daily limit is shared by everybody. The limit per IP address (per /64 for IPv6) has the same default, so it only matters
  when it is lower than the shared limit; phones on one Wi-Fi share it. It is a spending limit, not an address list: nobody is
  blocked, and Free Fallback answers. The ledger holds a keyed hash that changes daily, never the address.
- The limits are Aksara's own brake and know nothing about the real balance. Reaching one does not mean that ILMU is
  empty, and ILMU can be empty before the limit is reached; both lead to Free Fallback. To change one, set its
  variable in Netlify to a plain number, for example `15`, and deploy. The amounts follow the published prices; the ILMU console is the bill.
- Stop closes the connection. It is not proof that ILMU stops charging. There is no automatic top-up.
- `X-ILMU-No-Capture: true` is sent with every request.
- When ILMU gives no answer, the function log in Netlify says why: a line `[ilmu] no answer` with the status and reason, without the
  question or the key. `spending_ledger_unavailable` means Aksara itself held the question back, because it could not record the cost.
- For a streaming cutoff, match `requestId` in Android's AksaraChatTiming diagnostics with `[aksara-stream]` in Netlify Functions logs.
  The gateway records ingress, upstream headers, first visible upstream text, first NDJSON delta, terminal reason and cancellation
  where observed. If the Netlify process stops before it writes a terminal record, compare the last event with Android's outcome.
  The trace records timing and route metadata only. It omits prompts, outputs, addresses and credentials.
- A reservation covers the server's inference deadline plus settlement time. The ledger reads the prior month's active reservations
  and weekly contribution across the MYT boundary, including settlements arriving after the next month starts.
- The app and the gateway's status answer show no amounts, only what is left in percent and the seconds until a limit starts again. Today is the tighter of the shared
  limit and the one for the caller's network. The plan's share is what ILMU last reported (`x-ilmu-token-balance`) of 5 million tokens, not a live balance: it is absent until ILMU has reported it and again after 31 days without a report, and 0 once ILMU
  says that it is used up. Requests that are still running count with the amount they hold. The shares come from Aksara's own ledger, which estimates searches and unreported costs; the bill is in the ILMU console. While a limit or an empty balance lasts, the page says that ILMU rests and
  Free Fallback answers, in the language of the app; the status answer also names the reason. The ledger is in Netlify Blobs, the bill in the ILMU console.
- To stop all of ILMU at once, remove `ILMU_API_KEY` and deploy. `ILMU_MONTHLY_LIMIT_MYR` at `0` stops only what is paid; the Claw plan, which costs nothing, still answers.
- The ILMU terms (read on 2026-12-27) allow use inside an app of one's own. They forbid reselling, going around rate limits, and sending large amounts of
  personal data; that is one more reason why summaries, reflection and memory proposals stay on Free Fallback. The owner reads them again before a public release.
