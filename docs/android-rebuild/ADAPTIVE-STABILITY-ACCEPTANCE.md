# Adaptive AI stability refinement — implementation disposition
Owner directed: enable eligible additions, otherwise remove them from this PR. No placeholder provider rows, adapters, or icon assets for unaccepted additions. Existing providers and Studio remain unchanged except for the documented APIsFreeLLM alternate-domain recovery.

## Retained
- APIsFreeLLM: documented keyless alternate domain https://api.freeapillm.com/v1/chat/completions, model free-ai; same adapter, identity and cooldown, existing free fallback switch. Alternate attempts only for native standalone non-private text after DNS/connection rejection or explicit HTTP 502 without retry-after. No quota/auth/timeout retries; no private notes, history, media, tools or cross-review sent to the alternate domain. No separate quota claim.
- Actual live inference cannot be verified here: direct external DNS failed. Do not label alternate endpoint verified or operational until an actual successful response is recorded.

## Removed from PR, not from existing product
- OVHcloud chat, Pollinations Classic chat, GrexLabs: documented anonymous routes, but live inference and required official local vector marks were not established here. Existing Cortex/Studio OVH integrations untouched.
- LLMFaucet: upstream permission/selection not established.
- Kavel and Pollinations Classic Studio: Kavel anonymous production-use requirements, stable queue/cancellation and rights not established; Classic public URL prompts create privacy concerns. Existing Studio model pipeline restored; no new UI.
- Agent-Reach, Awesome Free Models and WorldClaw remain rejected.

## Product identity and device feedback
Shared Brain V14, bundled local/Voice/Cortex knowledge, README, Bridge, About and Forge contract reflect Adaptive AI rather than a fixed count. Quote attribution renders author and linked Source only; original work metadata is retained. Explicit memory and IME corrections remain in scope.
Repository description/topics mutation unavailable through the current connector. CI, Forge execution and physical tests explicitly excluded from this implementation round. No production deployment or live acceptance claimed.
