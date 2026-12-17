# On-Device LLM — Experimental Full Performance

Status: owner-approved experiment scope only. No runtime implementation or acceptance yet.

## Physical baseline (17 December 2026)
Qwen 3.5 0.8B, llama.cpp; user prompt “helo”. Model load 4520 ms; first token 214172 ms; available RAM at load 1754 MiB; model-load PSS delta 532 MiB; peak sampled app PSS 1283 MiB; thermal status at load 0; context 2048; 113 input tokens, 10 output tokens; cancelled after roughly 5 minutes; no completed response or measured end-to-end throughput. These are owner screenshot observations, not independently reproduced benchmarks.

## Locked scope
- Maximum performance first, optimization later; experimental default, no additional selector. Retain Qwen 3.5 0.8B and Active/Disable.
- Remove fixed four-thread ceiling and arbitrary RAM/battery/resource-saving gates for explicit local chat; choose CPU concurrency from actual device topology and benchmark maximum vs alternative thread counts. Preserve native allocation failure handling, cancellation, Android/hardware thermal protections and genuine technical constraints.
- Audit ARM64 optimized kernels, compiler flags and runtime feature detection; use supported NEON/DOTPROD/I8MM paths without unsupported instructions. Tune scheduling and prefill/decode batch sizes empirically.
- Evaluate Vulkan/GPU acceleration and offloading on supported hardware/backend; compare CPU-only and GPU runs; do not claim unavailable acceleration.
- Reuse resident model and compatible context/KV cache with correct session isolation, invalidation, disable/unload and cancellation behavior.
- Use native model chat template and selected Thinking Mode correctly, including direct Quick Thinking output; no new semantic regex/keyword gating. Stream actual native output; no silent cloud fallback.
- Extend real telemetry: backend, threads, model load, context initialization, prefill, first token, decode and throughput, RAM and thermal observations. Distinguish partial/cancelled from completed runs.
- Do not change Dreaming Memory behavior, Cortex, Sara, Adaptive, BYOK, Liquid Glass or unrelated UI. Any shared runtime changes must preserve other consumers through regression tests.

## Verification
- Audit actual source and repository instructions before implementation; baseline and compare identical prompts, cold and warm runs, CPU/GPU separately. Record actual device/backend, timings and output correctness. Initial aspirational targets: first token <5s, completed hello <10s, decode 5–15 tokens/s or better; not guaranteed.
- Verify offline ordinary chat and explicit local route, thinking mode, Active/Disable, cancellation/restart, cache/session isolation, memory pressure and repeated turns; no fabricated throughput or completed responses.
- Consolidated source/native tests, Android build and CI; physical owner APK retest required for performance acceptance. Revert experimental changes if unstable; retain a rollback path.
