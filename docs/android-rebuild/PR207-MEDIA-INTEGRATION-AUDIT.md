# PR 207 media integration audit (2026-12-15)

Scope: source review of the Android BYOK media discovery, routing, request/response wire, artifact reuse and dispatch path, and separation from the legacy/native gateway provider router. Not a repository-wide verification; no CI, Android build, paid provider execution or physical test was performed in this pass.

## Findings addressed
- OpenRouter audio model discovery previously omitted music. Dedicated filtered catalogue, Lyria chat-completions SSE adapter, and MP3 artifact path are now connected.
- The saved compatible model previously bypassed discovery. Natural media requests now compare candidates within the authorized provider without persisting a changed chat model; explicit commands retain their original route.
- Catalogue variants with identical model IDs could lose media metadata in discovery. Media-specific rows now take precedence in the automatic route. The manual one-row-per-ID settings catalogue still needs review.
- Video duration, resolution and aspect ratio are now checked against advertised lists, including before dispatch; high-quality requests can prioritize a documented resolution. Audio voice selection uses the advertised speech voice list.
- Full-length music must not be routed automatically to the clip model. OpenRouter published music prices inform the short/full choice.
- Comparable flat image prices are optional metadata, queried only for compatible candidates. Unknown pricing is not represented as zero. Endpoint pricing with different units, extra charges, conditions or different endpoint prices is left unknown. No automatic paid test request.
- Recheck credential/access identity after asynchronous discovery and quote lookup. Existing single dispatch/approval and artifact handling remain in place; the shared gateway is not changed.

## Remaining verification and work
- Independent media-quality benchmark integration, per-task comparable estimates for variable-unit images/video/speech/transcription, and equivalent evidence across other authorized providers are not complete. Technical resolution is not a subjective quality score.
- Verify manual settings catalogue variant preservation and all remaining changed files, including memory, inline tools, Adaptive/Hybrid and gateway interactions.
- New contract fixtures are unexecuted. Build, CI, provider credentials, billing, device playback and recovery remain unverified.

## API contracts
- https://openrouter.ai/docs/api/api-reference/images/list-endpoints-for-an-image-model
- https://openrouter.ai/docs/api/api-reference/video-generation/list-videos-models
- https://openrouter.ai/docs/api/api-reference/benchmarks/list-benchmarks
