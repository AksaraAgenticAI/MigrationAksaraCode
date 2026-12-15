# Deep Regex & Restriction Audit — PR 208

16 December 2026 (MYT). Source review and implementation only. The owner handles verification, CI, Netlify and physical testing. No deployment or merge is authorized in this batch.

## Findings and implementation

| Finding | Source | Change / disposition |
|---|---|---|
| Single freshness words, e.g. "sekarang", "current", "google", could classify ordinary conversation as research. Failed search could then replace the answer. | NativeRequestPolicy.kt; NativeCognitivePlan.kt; aksara-native-chat.js | Require explicit search phrasing or a public freshness inquiry. Personal statements and incidental vendor mentions are not automatic research. Revalidate the intent at the gateway even for older clients. Failed research remains honest about absence of evidence. |
| Overlapping client and ChatGPT public-web keyword gates | ChatGptPlanRouting.kt | Reuse the client's research plan rather than applying an additional search-verb gate. Actual documented model admission, sensitivity, private context and no-browse constraints still apply. |
| Inconsistent web denial phrases | NativeCognitivePlan.kt; aksara-native-intent.js | Align common Malay/English explicit no-search phrases; retain deny precedence. |
| Merely mentioning an HTTPS URL, or using generic verbs with a historical URL, could preempt normal chat. | NativeRequestPolicy.kt; NativeCognitivePlan.kt; aksara-native-chat.js | Require a standalone URL or URL-reading request, and a web-specific follow-up before historical URL routing. Existing public URL/SSRF validation remains authoritative. Ambiguous requests can remain ordinary chat. |
| Incidental "ringkas", sentence counts or "objek JSON" could force short/structured output. | NativeCognitivePlan.kt | Narrow to recognizable output requests; preserve explicit brevity and JSON requests. |
| Code execution keyword matching did not distinguish teaching and negated execution requests. | aksara-native-provider-potential.js | Recognize direct execution requests or an explicit create-and-run sequence; reject explanation-only and no-execution instructions. Preserve tool enablement and execution receipt requirements. |
| First-person durable residence corrections using "sekarang" could miss the fast path; a temporary location could look permanent. | AksaraMemoryProfile.kt | Recognize scoped current/moved residence statements in Malay and English; reject transient values in non-explicit location capture and corresponding fact-topic detection. Semantic extraction and validation remain authoritative for other phrasing. |
| Legacy plan flags could activate public search from an incidental keyword. | aksara-native-chat.js | Require actual research intent as well as existing request flags, privacy, context and consent conditions. Keep research guidance for genuine requests even if the actual search is unavailable. |

Commits: 46892faa and 87005c11, followed by this audit handoff. Regression fixtures added in NativeGatewayContractTest.kt, AksaraMemoryProfileTest.kt and gateway/tests/aksara-native-gateway.test.cjs; not executed. A concurrent license-only commit c5eba696 was preserved, and the initial patch was reapplied without force-push after verifying there were no overlapping file changes.

## Confirmed remaining implementation constraints (not fixed by removing regex)

- **Selected Skills + ChatGPT:** ChatViewModel.planAdmitted requires !hasPlugin; planAttachment also excludes hasPlugin. OfficialSkillLibrary already loads and integrity-checks SKILL.md, but selected guide data is not admitted by ChatGPT plan input. Correct via existing provider-neutral skill delivery, trust separation and retry binding; do not simply remove the condition or pretend tool execution. Preserve 64 KB UTF-8 budget, checksum and path validation. The exact physical-test route needs runtime evidence.
- **Native media:** NativeRequestPolicy and gateway validation pin native-media consent to Gemini where no other compatible wire is admitted. PersonalProviderCatalog has named media adapters and separate capability discovery for some image/video/audio catalogues. PersonalMediaWire validates real endpoint parameters, output and receipts. Extend adapter capability parity where supported; do not remove MIME, byte, quota, cost or capability checks or send media to text-only models.
- **Semantic native actions:** SemanticNativeActions uses explicit vetoes, typed-action matching and observation cues. Some natural wording may not qualify for the fast path; model proposals remain non-authorizing. The actual media and tool capability dispatch audit must determine when a safe semantic route is supported rather than bypassing its validation.
- **ChatGPT model admission:** documentedModels is a fixed enhanced-capability catalogue. Unknown model slugs remain on verified text only. Account entitlement and capability verification are needed before expanding admission; never infer functionality from model names.
- **Memory:** AksaraMemoryProfile synthesisPrompt already accepts ordinary source-grounded assertions independently of the fast parser. Other fast-path transient and grammatical filters remain conservative. NativeMemoryIntegrity consolidates exact marker/topic keys, so historical aliases such as residence/location may remain separate. Canonical migration, conflict resolution, deletion/tombstones, and context injection require the dedicated memory audit.
- **Output limits:** NativeCognitivePlan and aksara-adaptive-mesh.js use bounded output budgets. The incidental formatting restriction is addressed, but increasing model token limits safely requires provider/quota-aware streaming work; no free-tier ceilings changed here.
- **Documents and MCP:** current document budget, private archive, attachment, connector consent and bounded request/receipt validators are not interchangeable with keyword hints. Document chunking, compatible tool schemas, OAuth persistence and continuation are separate Phase B work.
- **Local/runtime routes:** explicit command parsers and engineering receipt identity checks are necessary for real execution; no Workstation/Cortex changes.

## Boundaries retained

No removal of protected-material/credential handling, context-sharing consent, attachment admission, connector authorization, URL/SSRF validation, native tool permission checks, billing/zero-price checks, runtime flags, evidence validation, explicit no-search or no-execution instructions. Provider authorization remains independent of intent. No blanket regex removal.

## Remaining acceptance

Regression fixtures cover examples, not all natural language. The lightweight Malay/English hints are deliberately not a general semantic classifier; ambiguous phrasing may still rely on the existing model path, whose availability varies by provider. Full repository-wide regex inventory and end-to-end runtime verification are not claimed. Continue with the locked intelligence and lifecycle audits; retain all acceptance checkboxes until evidence exists.


## Follow-up: provider-neutral media and selected Skills

- 74ed6dd1: native Adaptive media admission now considers OpenRouter for compatible inline audio, video, PDF and mixed media rather than pinning all non-image attachments to Gemini. Discover a current free model whose input modalities cover the entire request, pin its identity, disable alternate model fallback and select native PDF parsing. Preserve MIME/byte bounds, sharing consent and provider-owned receipt isolation. Buffer raw media results until the complete wire acknowledgement and model identity are checked; an accepted wire count is not proof of semantic understanding.
- 641f7f2d: BYOK OpenRouter can carry compatible typed raw media with exact selected-model metadata admission; existing Gemini adapter also accepts the extended inline wire. Preserve selected account/model, billing authorization and buffered response identity checks. Do not switch paid models silently.
- 01a69268: selected official Skill reference data can accompany ordinary ChatGPT turns and compatible attachments. Keep the selected guide out of developer instructions, grant no new tools or external file access, preserve the context byte bound and separate public research/native/catalogue tool routes. Adaptive fallback remains subject to context-sharing consent. Retry binding and physical execution still require verification.

Gemini-specific upload receipts remain bound to their original provider. Other providers must have real compatible adapters and model capability metadata before they may receive raw media. Generation adapters are distinct from analysis inputs; universal generation parity is not claimed. Fixed enhanced ChatGPT capability admission, memory alias migration, and provider-aware output budgets remain open. Added regression fixtures without executing tests. No CI inspection, deployment, compilation, or merge.
