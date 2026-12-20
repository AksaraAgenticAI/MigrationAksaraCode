# Provider-first action contract (post PR #258 repair)

Baseline: `bd00cc6` (merge of PR #258). Scope: Main Chat execution pipeline on Android
(Adaptive gateway route and personal BYOK route) and the Native Gateway intent/stream layer.

## Principle

The selected provider is the intelligence. It understands the request, decides whether an
application action is needed, and composes the final answer. Aksara validates typed proposals,
enforces owner switches and consent, executes the action and returns the result to **the same
provider conversation**. Aksara never answers in the provider's place with a raw tool receipt
when the result is a read the provider may see.

## Wire protocols (both routes)

| Provider capability | Protocol |
| --- | --- |
| Native function calling (OpenAI-compatible, Anthropic Messages, Gemini) | One real function per offered action (personal) or the unified `aksara_propose_native_action` function (Adaptive). |
| Text only | Compatibility frame: `[[AKSARA_ACTION_<turn nonce>]]{json}`. |

Common rules:

1. A model may write a short visible preface before its proposal ("Baik, aku semak JAKIM…").
   This is normal model behaviour and is **not** a broken stream.
2. Any `[[AKSARA_ACTION_` token outside a Markdown code fence, whatever its nonce or position, is
   control metadata: it and everything after it are never rendered, persisted or replayed. Only
   this turn's nonce followed by one valid JSON object becomes a proposal.
3. A turn may carry several function calls (parallel calls, up to 8 per turn). Each keeps its
   provider call id; invalid or unauthorized calls stay in the turn and receive an honest
   "not executed" result. A call identical to one already executed this turn (same action,
   prompt and arguments) is answered from the earlier result and never executed twice; the
   same action with different arguments (a comparison) runs. A compatibility frame must hold
   exactly one JSON object; anything after it other than an identical repeated frame (a
   conflicting marker, cancellation text, malformed tail) makes the proposal invalid and
   nothing runs.
4. Results return to the proposing provider, which composes the answer:
   - personal native calls: provider-native tool-result continuation (existing);
   - personal compatibility frame: text continuation with results as data (new);
   - Adaptive: `nativeResults` readback (rows `{id, action, prompt?, content | withheld, error?}`)
     to the same recipient for public live facts and read-only device inventory. Executed read
     types stay offered, so multi-step reasoning and comparisons continue; the bound is the
     gateway result envelope (16 results), an 8-round loop guard, the deadline and consent.
   - Personal routes: each continuation consumes one call of the owner's `maxCalls` allowance;
     the provider may keep proposing while the allowance lasts (the compatibility frame gets a
     fresh nonce per round). Generated assets, tasks and memory changes do not round-trip.
6. Results that the provider continues from keep the executed metadata: `studioImageId`,
   sources, evidence links, tools used and audit survive into the composed answer on both routes.
5. Side-effect actions (media, task, connector, memory) keep their own approval paths and receipts;
   connector output, workspace files, Studio history and memory never enter readback.

## Root causes repaired

| Device symptom | Root cause | Repair |
| --- | --- | --- |
| `AKSARA_ACTION` marker and JSON visible in chat | Gateway text proposal only recognised the marker at the very start of a reply; any preface made the whole reply (marker + JSON) stream as text. | Gateway scanner mirrors Android `NativeActionFrame`: marker anywhere outside fences, partial-prefix holding, stale nonces hidden. Android also filters the Adaptive stream and strips control tokens from stored assistant history. |
| Image works in Studio, fails in Chat | (a) Unified stream rejected `text → function call` with 502, the common Gemini/OpenAI pattern. (b) Chat hard-coded the Schnell engine and refused under device memory pressure, unlike Studio. | Preface + call is a valid proposal on gateway and Android. Chat uses the owner's Studio engine and settings (Klein default; Horde queue replaced by Klein in a chat turn); no device-memory veto for a cloud call. |
| Fabricated prayer times | Live facts with a named place were answered by a raw gateway lookup, and nothing told the model that live facts must come from the offered action. | Modern clients execute live facts on device and the provider composes from the JAKIM/Open-Meteo result. Both protocols carry the same live-grounding rule. |
| "No internet access" | Personal system prompt said "if no current evidence is attached, explain that limit", independent of what the turn offered. | Grounding now reflects actual offered capability; gateway removes web actions from the schema when the owner switched Web Search off. |
| Interrupted streaming | Same as image (b): any preface before a call became `STREAM_INTERRUPTED`. | As above. |
| Inconsistent identity | BYOK requests carried the Brain core but not the persona that Adaptive requests carry. | `AksaraBrain.identity()` renders core, knowledge and persona in the gateway order for personal routes. |
| Raw tool results | Readback covered only four reads; the compatibility frame had no continuation. | Readback extended; compatibility-frame continuation added. |

## Keyword gates removed

- `AutonomousCore.semanticPlan` IMAGE veto (model decision overruled by a word list).
- `AutonomousWorkspace.plan` Studio IMAGE step veto.

Explicit command grammar (`/agent …`, `pindah kemahiran:`, `diagnostik linux:`) is retained: it is
user-typed syntax, not intent inference.

## Not changed (deliberately)

- Owner consent boundaries: personal `web.search` still needs the saved public-research grant;
  Adaptive readback still requires Adaptive context-sharing consent at each step.
- Provider-hosted web search (Anthropic `web_search_20250305`, Gemini `google_search`, OpenAI
  `web_search_options` on search models) is used on personal routes when Web Search is on and
  Public Research is granted, on ordinary chat without private context. Support is negotiated
  without a preflight: a pre-inference HTTP 400 drops the feature and retries the turn once; only
  a successful degraded retry records the provider/model as incompatible (per device, 7 days).
  Function calling uses the same negotiation. Searches are billed to the owner's key.

## Studio settings in Chat

Chat uses the owner's Studio engine, ratio and quality. A ratio stated in the request (`aspect`,
closed set 1:1, 4:5, 9:16, 16:9, 3:2) wins on engines that support it; on fixed 1:1 engines the
owner's engine is kept and the reply says why the ratio differs. Horde is no longer replaced.

## Known limitations

- Adaptive readback replays results as data in a new gateway request, not as native
  `tool_result` messages (the gateway is stateless); Gemini thought signatures are not preserved.
- In a batch mixing device and gateway-executed calls, the gateway-run calls are reported as
  not executed to the provider.
- OpenAI hosted search is limited to Chat Completions search models (no Responses API route).

## Device verification required

Physical-device testing remains owner-reserved. Minimum matrix:

1. Adaptive (Gemini, an OpenAI-compatible provider, a text-only provider): "lukis kucing oren"
   → image in chat, no marker, no interruption.
2. "waktu solat Shah Alam esok" and "waktu solat hari ini" (device location) → JAKIM times composed
   by the provider, source shown.
3. "berita terkini tentang X" with Web Search ON and OFF → search used / honest "not enabled".
4. BYOK with and without function calling: same three prompts; identity question "siapa kau?".
5. Old conversation containing a leaked marker → marker no longer displayed or replayed.
