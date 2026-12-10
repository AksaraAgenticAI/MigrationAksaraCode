# Adaptive Intelligence stability refinement — acceptance gates

Owner scope: PR 150. Adaptive AI replaces fixed-count product identity. No new slogan, duplicate memory engine, UI redesign, or Agent-Reach integration.

## Anonymous chat fallback candidates
- OVHcloud: existing anonymous OpenAI-compatible text route; text only, after established routes.
- Pollinations Classic: anonymous chat only after review; enforce 16,000 input characters / 1,500 output tokens, exclude high reasoning.
- GrexLabs: candidate, verify published anonymous terms and upstream selection before activation.
- LLMFaucet: blocked pending an explicitly permitted upstream allowlist; do not route to restricted services.
- FreeAPILLM: alternate endpoint of APIsFreeLLM only; same provider identity, cooldown and request budget. Do not retry quota/auth errors on alternate domain.

All candidate activation flags default off. Never enable on metadata evidence alone; verify service terms, operator approval, privacy, real text responses, model provenance, error handling and cooldown. No paid substitution. Do not send private conversation history or attachments to newly approved anonymous routes. Health and telemetry consumers accept the four new identities; candidates do not degrade the established-provider aggregate. Existing build-time favicon bundler targets official domains, but raster favicon assets are not verified official vector drawable marks; asset approval remains required.

## Studio image fallback implementation (disabled by default)
- Kavel anonymous API: https://kavel.readthedocs.io/ ; asynchronous submit/poll, documented queue delay can exceed current synchronous Studio request budget. Free output may be watermarked and commercial rights are limited. Implemented one stable server wallet, signed six-minute receipt, bounded polling, fixed CDN origin, image validation, watermark evidence and actual provider name. Upstream cancellation is undocumented; stopping the Android job only stops local polling. Only Studio workspace calls opt into fallback; Chat bridge remains unchanged. Activation requires documented permission and `AKSARA_KAVEL_EXPERIMENT_VERIFIED=true` plus a stable internal `AKSARA_STUDIO_QUEUE_SECRET` of at least 32 characters; it is not an external API key. Do not rotate anonymous IDs to evade quotas. No Studio provider icons or extra UI.
- Pollinations Classic image: adapter matches dimensions up to 768×768 area, preserves watermark, validates JPEG and respects rate-limit responses; disabled unless `AKSARA_POLLINATIONS_IMAGE_VERIFIED=true`. Classic uses public URLs and is not suitable for private prompts. No seed-controlled generation, no editing, and no automatic fallback after authentication, moderation, or uncertain network failure.
- Preserve existing OVHcloud image route.

## Verification
- UI: Message title, Search placeholder, adapter icon, centered Captions, compact Guest bubble, IME settles before thinking panel; retain draft and existing themes.
- Memory: bounded explicit notes and named-person details, persisted acknowledgment, unsupported detail disclosure, disabled memory behavior, recall and cross-session physical checks. No new store.
- Product knowledge: compare canonical Shared Brain V14, Android and Voice assets, local knowledge, journeys and gateway. Bridge, capability inventory, About and Forge Constitution updated. Repository description/topics cannot be edited with the available connector; owner-side metadata remains open.
- Run Forge and CI; verify actual device. Do not report acceptance based solely on source commits or synthetic responses.

## External contracts inspected on 2026-12-10
- Pollinations Classic: https://github.com/pollinations/pollinations/blob/master/APIDOCS.md ; metadata at https://text.pollinations.ai/models confirms `openai-fast` as the anonymous route, not reasoning capability.
- Kavel: https://kavel.readthedocs.io/en/latest/sdk/http/ ; https://kavel.readthedocs.io/en/latest/limits/ ; https://hanshs474.gitbook.io/kavel-api/ . Anonymous wallet and IP limits apply, production use is recommended via an account; remain experimental and disabled.
- GrexLabs: https://www.grexlabs.in/free-anonymous-api ; anonymous OpenAI-compatible route supports `auto:free`; verify actual output and terms before enabling.
- LLMFaucet: https://github.com/llmfaucet/llmfaucet ; public documentation lists OpenCode Zen among upstreams; no permitted-only allowlist demonstrated. Remains blocked.
- FreeAPILLM: https://freeapillm.com/ ; documented same-service network, `free-ai` and technical request logs; no separate quota assumed. Gate alternate endpoint and retain existing privacy controls.
No live generation or quota-consuming probe performed; source inspection and mock contracts do not constitute operational acceptance.
