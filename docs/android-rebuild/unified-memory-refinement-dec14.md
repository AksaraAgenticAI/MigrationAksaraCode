# Aksara Unified Memory Intelligence Refinement
Baseline cb827cd8a620576e8e358b8d49429583a6466195 (merged #192). Physical evidence: compound identity, preferences overwritten, negative preference rejected, Tell Me answers absent, implicit recall rendered raw historical turns.

## Source changes
- Canonical profile: split the observed compound identity; independent preference subject keys and explicit negative preference capture; preserve unrelated notes and existing encrypted storage.
- Tell Me: hold short answers in ephemeral UI state across follow-ups; explicit review and consent for the exact batch; validate and commit atomically through the existing context mutex, learning ledger and encrypted store. Sharing alone is not consent. Both surfaces read the same notes. Rename visible My Story copy to My Memory in presentation; preserve frozen catalogue bytes, IDs and test tags.
- Ordinary recall now continues through existing inference/context selection rather than returning raw archive text. Explicit local archive commands remain available. No automatic archive export or additional provider call. Existing local/Adaptive/BYOK/ChatGPT context paths retained.
- Preference subject revisions use the existing fact-stamp mechanism; same-subject correction and forgetting exclude superseded archive pairs. Any canonical note edit invalidates stale summaries. Preference selection prioritizes relevance and expands bounded preference recall. Memory summary renders preference values without internal subject keys; existing editable raw notes and deletion controls retained.
- Added regression fixtures for observed statements and consented discovery, with disabled-memory and safety checks.

## Evidence and open gates
Connector source edits only. Local checkout blocked by DNS; no Gradle/Android SDK or full Forge execution. New tests are authored, not claimed executed. Required exact-head CI/Forge, physical restart, New Chat/provider switching, model receipt/latency, corrections/deletion and privacy checks remain mandatory. No claim of complete semantic extraction, general atomic parsing, 35-domain runtime certification or model parity. Older overwritten data is not automatically reconstructed from history (avoid resurrecting forgotten facts). No Sara mascot/personality/animation, Askesis, provider contracts or CI policy changes.
