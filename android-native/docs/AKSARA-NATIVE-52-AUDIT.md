# Native V5.3 — audit of 52 upgrade targets
Source review only; no claim of live QA or model training. Existing foundations must not be duplicated. 
| # | Target | Status after this patch |
|---|---|---|
| 1 | Adaptive routing | Existing runtime; task-aware preference improved |
| 2 | Provider continuity | Added eligible session provider hint |
| 3 | Intelligent recovery | Existing partial checkpoint/manual retry; no automatic resume |
| 4 | Context failover | Existing opt-in policy, protected payloads Gemini-only |
| 5 | Dynamic timeout | Existing reserve, effort-aware alternative window |
| 6 | Runtime isolation | Dedicated route retained; shared infrastructure remains |
| 7 | Intent | Added slang normalization and domain classification, heuristic only |
| 8 | Adaptive reasoning | Existing effort policy extended by domain |
| 9 | Contextual intelligence | Existing retrieval and recent turn compression improved |
| 10 | Self-correction | Existing optional cross-review, not unconditional |
| 11 | Hypothesis | Existing bounded strategy |
| 12 | Metacognition | Existing uncertainty guidance, not calibrated confidence |
| 13 | Language | Added common Malay shorthand aliases |
| 14 | Instruction fidelity | Added bounded format constraints, not guaranteed |
| 15 | Domain | Added five domain prompt policies |
| 16 | Episodic memory | Existing encrypted session history; cross-session retrieval not implemented |
| 17 | Semantic memory | Existing opt-in embedding topic retrieval |
| 18 | Working memory | Existing context/summary, compression strengthened |
| 19 | Consolidation | Existing latest structured note wins |
| 20 | Temporal | Existing timestamps and latest fact priority |
| 21 | Skill evolution | Existing approval, feedback and versioning |
| 22 | Decay | Added modest stale skill ranking penalty, no deletion |
| 23 | Compression | Added bounded last-turn excerpt and summary payload caps |
| 24 | Learning evaluation | Existing contract/benchmark, not IQ |
| 25 | Query decomposition | Existing three research angles |
| 26 | Source intelligence | Existing excerpt ranking; no credibility scoring |
| 27 | Evidence graph | Added source-to-research-angle map; claim-level graph not implemented |
| 28 | Contradiction detection | Existing research prompt; no independent validator |
| 29 | Citation verification | Existing URL alignment, not entailment |
| 30 | Research synthesis | Explicit no new search during synthesis |
| 31 | Freshness | Existing current-intent heuristics; no timestamp verification |
| 32 | Resource governor | Adaptive render cadence and optional summary workload |
| 33 | Request scheduler | Existing chat single active request/research batches; no global scheduler |
| 34 | Streaming | Adaptive render cadence, existing lossless buffer |
| 35 | Cache | Existing bounded public research cache; no private answer cache |
| 36 | Lifecycle | Existing encrypted checkpoint recovery; process death QA pending |
| 37 | Network | Existing transport errors; automatic handover recovery not added |
| 38 | Telemetry | Added volatile safe trace, latency and HTTP |
| 39 | Linux bridge | Existing file bridge; AI command approval/execution not added |
| 40 | Explorer | Added bounded local text profile; no cloud upload |
| 41 | Monitor | Added measured thermal/network alerts and adaptive sampling |
| 42 | Voice continuity | Existing completed voice turns; physical QA pending |
| 43 | Multimodal | Existing attachment paths; no new model capability guaranteed |
| 44 | Capability registry | Existing source catalogue; no universal runtime capability broker |
| 45 | Event bus | Not implemented; avoid shared-state coupling |
| 46 | Architecture inspector | Existing module detail flow now open by default |
| 47 | Provider observatory | Added observed runtime statistics to Android provider detail; persistent/global statistics pending |
| 48 | Intelligence inspector | Added actual request-plan metadata, not hidden reasoning |
| 49 | Memory inspector | Existing notes/laboratory; retrieval explanation not complete |
| 50 | Diagnostics | Added clipboard and TXT export without conversation content |
| 51 | Module registry | Existing source-backed catalogue |
| 52 | UI consistency | Existing unique icon contract retained; device QA pending |
No installation gate, Task Engine, Novel & Library changes or Alpine packaging changes.
