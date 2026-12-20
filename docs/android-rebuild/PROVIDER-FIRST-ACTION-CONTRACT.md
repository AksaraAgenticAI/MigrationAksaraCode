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
3. Only the first function call of a turn is a proposal; text after a call is withheld.
4. Results return to the proposing provider, which composes the answer:
   - personal native calls: provider-native tool-result continuation (existing);
   - personal compatibility frame: text continuation with results as data (new);
   - Adaptive: `nativeResults` readback to the same recipient for public live facts and read-only
     device inventory (extended).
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
- Provider-hosted web search tools (Anthropic `web_search`, Gemini `google_search`, OpenAI
  Responses `web_search`) are not enabled on personal routes in this change. Their availability
  depends on account/organisation settings and combination rules with function declarations that
  cannot be verified without live keys; enabling them blind could break every chat for an account
  where the tool is disabled. Aksara's own `web.search` action remains the web capability there.

## Device verification required

Physical-device testing remains owner-reserved. Minimum matrix:

1. Adaptive (Gemini, an OpenAI-compatible provider, a text-only provider): "lukis kucing oren"
   → image in chat, no marker, no interruption.
2. "waktu solat Shah Alam esok" and "waktu solat hari ini" (device location) → JAKIM times composed
   by the provider, source shown.
3. "berita terkini tentang X" with Web Search ON and OFF → search used / honest "not enabled".
4. BYOK with and without function calling: same three prompts; identity question "siapa kau?".
5. Old conversation containing a leaked marker → marker no longer displayed or replayed.
