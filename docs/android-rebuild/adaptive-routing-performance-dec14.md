# Aksara Adaptive Routing & Intelligence Performance Refinement
Baseline cb827cd8a620576e8e358b8d49429583a6466195; separate from memory PR #193.
- Remove name-based native provider priors, previous-reply affinity and special native OpenRouter backup tier. Existing runtime ranks admitted providers by observations, with neutral unknown score, rotating cold ties and bounded unmeasured exploration using normal requests. No additional model call.
- Preserve existing capability, free-tier, explicit user-selected routes and consent checks. Protected context with sharing disabled remains restricted under existing policy; do not silently disclose memory/history. Legacy Web and internal specialized operations retain their own contracts.
- Report actual fallback, admission, intent and gateway timing; persist per-message provider-reported token usage in encrypted storage. Unknown stays unknown.
- Existing Android ModelCapabilityProfiler remains read-only; gateway evidence and capability gates remain authoritative. No full task/model-specific quality ranking claimed.
- Regression tests authored; local Gradle/Forge and production/device results not verified. No latency reduction claimed without measurements. No Sara or Askesis changes.
- Nara model-specific capability choices remain separate from vendor ranking. Pinned tool exchanges validate the exact admitted model without re-selection; updated cooldown fixture accounts for ordinary-request exploration.
