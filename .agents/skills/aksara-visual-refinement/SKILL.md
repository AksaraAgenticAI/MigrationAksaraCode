---
name: aksara-visual-refinement
description: Refine authorized Aksara Android UI, Sara mascot and motion, Dynamic Island and native Live Activity using founder-approved references. Use for visual changes, visual regression review, and design-to-code handoff; preserve working engineering and existing shared design infrastructure.
---

# Aksara Visual Refinement

## Authority and scope

Read [AGENTS.md](../../../AGENTS.md), the [Global UI Design Contract](../../../docs/GLOBAL_UI_DESIGN_CONTRACT.md), [Forge Constitution](../../../forge/CONSTITUTION.md), and [UI/device playbook](../../../forge/skills/ui-device/SKILL.md). Use the existing [Engineering Orchestrator](../aksara-engineering-orchestrator/SKILL.md) for execution, token economy and verification handoff. These remain authoritative; this skill adds an operational visual workflow, not a new policy engine or a runtime dependency.

Use the latest explicit founder-approved reference for the authorized surface. Treat concept previews, suggested token values and unapproved mockups as proposals, not permission to redesign. Where references conflict with locked policy or native constraints, preserve the working baseline, document the deviation and seek approval only for the unresolved design decision. Continue independent authorized work.

## Visual freeze and baseline

1. Resolve the actual PR, branch, HEAD and pending work. Preserve concurrent changes; never force-push or reset another agent's work.
2. Identify the existing component, owner, shared tokens, and affected routes. Record the baseline with available theme-specific visual evidence and the approved reference. Inspect relevant source, not just old screenshots.
3. Limit the diff to authorized presentation and essential integration. Do not rebuild intelligence, routing, memory, permissions, notification owners or navigation merely to polish UI.
4. Reuse approved Liquid Glass optics, Liquid Glass Focus, AksaraMotion/Spring Motion, typography, semantic colors, icon registry and wallpaper. No hard white glass outlines, gold, unauthorized blue/indigo, emoji icon substitutes, redundant headings, excessive empty space or unrelated redesign. Keep native Light/Dark and default wallpaper behavior intact.
5. Verify unchanged adjacent and shared surfaces when modifying a common component. Do not change the canonical design contract or weaken its tests without explicit owner approval.

## Sara visual and motion workflow

Use the existing shared-intelligence entrypoint and native mascot as the baseline; preserve the rounded pink shell, dark visor, expressive eyes and minimal mouth unless the founder explicitly approves a new identity. Pink is a Sara-specific identity accent, not a global theme replacement. Use exact dimensions, palette and timing from the currently approved reference; do not treat proposed values as permanent tokens.

Review all nine lifecycle states: Idle, Listening, Thinking, Working, Speaking, Completed, Sleeping, Error and Greeting. Differentiate expressions and transitions while keeping consistent geometry at all sizes. Reuse existing native animation infrastructure. Breathing, blinking, thinking pulse, working feedback, greeting, completion and touch response must remain subtle and coherent. Use real microphone or playback amplitude only when exposed by existing owners; otherwise use truthful phase-driven motion and document the gap. Never simulate activity or progress in production. Respect reduced motion, accessibility, visibility, backgrounding, resource constraints and cleanup. Do not introduce a decorative service or heavy animation dependency.

Use the existing profile, research, task, schedule and activity capabilities for any explicitly approved Sara interface shortcuts. Hide or omit unsupported actions rather than shipping placeholders. Preserve the composer, navigation, keyboard and attachment contracts.

## Dynamic Island and native Live Activity

Reuse the existing runtime bus, Dynamic Island, Unified Notification Engine, channels and execution owners. Preserve the global 14sp Dynamic Island text policy, real timers, existing cancellation treatment and navigation continuity. No duplicate status engine or parallel foreground service.

Keep Cortex neutral and Sara pink, with contextual titles, measured progress or a truthful indeterminate state, and owner-backed actions. Follow native Android and OEM notification constraints. Do not fake blur, elapsed time, completion, progress or animated notification support. Preserve privacy, foreground-service lifecycle and existing cancellation behavior.

## Verification and handoff

Run the existing Forge plan for actual changed paths; use the UI/device playbook and required Android Source Checks. Reuse the existing Sara motion/state and instrumentation tests and visual CI when applicable. Check Light/Dark, wallpaper, compact/large layouts, focus, keyboard, touch targets, accessibility, motion cleanup, cancellation, and shared component regressions as relevant.

Record reference-versus-result findings with exact HEAD. Separate source-level preview, compilation, emulator rendering, motion recordings and physical-device acceptance. Do not claim a runtime screenshot or pass from static source checks. Report unavailable verification, visual deviations, changed files and next action. No repeated CI polling after the orchestrator's handoff boundary.

Complete → Consolidate → Verify → Report. Founder visual approval and required gates precede merge. Keep an active draft PR draft unless explicitly authorized otherwise.

## Existing domain skills (reuse, do not duplicate)

Use Forge's existing registry and relevant playbooks for Android and Cortex runtime/security, memory and provider intelligence, research/product, root audit and verification. The engineering orchestrator handles cross-domain execution. This skill is repository development guidance only; do not bundle it into the APK, register it as a user-facing assistant capability, or add a new CI/release pipeline.
