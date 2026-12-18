# Provider capability freedom — PR 245 continuation

Baseline: main be1caec7bcb1c9b014d259b4a7a708935bc85e3d. Owner-approved scopes 05 and 06 are in the existing camera/music PR #245, not a separate PR. Camera/media engine, global Liquid Glass and Dynamic Island anomaly remain untouched by this batch. Codex multimedia modernization remains #244.

## Confirmed defects
- Native and gateway lexical research classifiers could reject contextual retries; research task downgraded to general before provider reasoning.
- Gateway accepted the first nonempty inference reply even when the requested external research had no tool receipt.
- Old Brave/Tavily adapters were still reachable, despite disabled defaults; URL validation was coupled to Tavily.
- History/memory presence was treated as privateContext and blocked public tool offering even when authorized inference context was present.

## Persisted implementation
- Delete retired Brave/Tavily runtime adapters and budget module; move HTTPS validation intact to aksara-public-url.js, preserve native reader DNS/SSRF defenses. Remove active environment/health entries. Historical migration-manifest references remain historical, not runtime dependencies; old archived evidence labels remain readable.
- Modern ordinary Adaptive chat uses typed provider intent instead of Native keyword-derived task/domain/format/automatic skills. Existing explicit user thinking mode retained. Legacy clients and explicit internal protocols retain compatibility behavior.
- Public research query resolved by provider from current request and authorized user history, with previous research receipt carried as context; no keyword match required to authorize typed research. Actual search requests isolated from memory, documents and conversation history. Credential/private-value checks retained; explicit no-web opt-out retained. 
- Eligible configured search routes attempted using actual existing capability declarations and runtime ranking. Gemini grounding and Groq browser search can return verified tool receipts; OpenRouter paid-search permission remains explicit owner opt-in and successful receipt support is not established. Text without evidence cannot complete research. A chat-only provider can synthesize evidence acquired by a separate tool provider. Research provider/attempts surfaced in existing audit metadata. Preserve grounded evidence when synthesis fails.
- Provider-selected sandbox execution and calculator calls accepted on modern Adaptive semantic path. Actual tool execution receipt required before accepting result. No arbitrary shell, credentials or permission bypass.
- Regression fixtures cover contextual search, query privacy, neutral modern request planning, typed execution and provider capability fallback. Earlier gateway/source checks passed, latest HEAD checks required. Live provider execution and physical verification not claimed.

## Unfinished scope 06 (do not close)
Repository-wide replacement of remaining semantic heuristics across legacy NativeRuntimePlanner, SemanticNativeActions, PersonalToolSelection/BYOK, ChatGPT Plan, Hybrid/local, attachment and memory continuity, automatic Skills, image/media intents, connector and MCP orchestration. Replace each active semantic gate with provider-led typed proposals and real authorization/receipt ownership, not blanket removal of safety checks. Named BYOK paid access, direct model contracts, user-selected provider and data-sharing scope must be retained. The entire provider catalogue is not certified and unimplemented upstream tool contracts must not be invented. Legacy compatibility regex and user explicit opt-out still exist; do not claim zero regex or all-provider parity.

Environment: direct git checkout failed DNS (Could not resolve host github.com); connector editing and CI are available. Forge local whole-repository audit cannot run without checkout. No merge or deployment authorized. Verify actual latest CI and production gateway plus APK on device. Reproduce original two research turns; check research provider/attempts and source receipts; also verify memory continuity, ordinary chat in all thinking modes, and code/function execution. If actual upstream capability is unavailable, surface precise status and retain existing authorization. 
