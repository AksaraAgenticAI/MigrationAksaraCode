# PR 362 · Codex handover for Claude

2 January 2027, MYT. Owner approved A–F and push to the existing draft branch. Base `376fd6d`, Claude checkpoint `8f082a5`. No merge, production change, gateway deploy, signing or release. See the PR description for the published tip and ongoing checks.

## Change history

| Commit | Change | Evidence |
|---|---|---|
| `36f6cf0` | Scheduled the missing advisory-scan.test.cjs and installed both extracted CI loaders with mode 755. The previous copies had no execute bit. | Source inventory went green. The runner went from zero checks to 96 passes and a tmux failure. |
| `75ebfb1` | Replaced an EOF-prone script input with a real PTY. Require attachment, kill the client, then verify the same shell variable. | 97 passed on ARM64 (job 165086231675) — see below for the later run. |
| `0fb796b` | Agent policy, Usage, migration visibility and session cleanup, including tests. | [98 passed on ARM64](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/53307612053/job/165087310147), zero skipped. [Source check](https://github.com/AksaraAgenticAI/MigrationAksaraCode/actions/runs/53307611990/job/165087411343) passed, 64 source suites scheduled exactly once and 483 gateway checks passed. |
| This handover | Shared Brain 74, generated Android and gateway copies, ranking fixture, guides, phone QA and exact MYT rollover test. | Local checks below. Check the new HEAD in Actions separately. |

## Decisions and limits

- **A.** Count from the first phone. Display recorded successes this week, last week and cumulative, including zero categories. Malaysia Monday boundary, phone estimate only. Publication is public and cached for up to one hour. One participant's activity can be inferred. No IDs, prompts, costs or device breakdown. The off switch remains. Already discarded records cannot be recovered.
- **B.** The bridge checks current permission identity and complete tool input. Ordinary project edits and exact local inspections can proceed. Git inspection also checks local metadata. Compound shell commands, outside paths, sensitive patterns and unknown inputs retain review subject to existing personal permissions. No automatic persistent grants. The ARM64 agent fixture verified ls without a card, rejection, outside access, normal editing and Stop. CortexAgentRuntime.kt explicitly provides compatibility without a security sandbox. No verified trusted sandbox was found for automatic project scripts. Build and test commands therefore use existing owner grants or ask. Do not infer isolation from a working directory. Chat media.play and media.control use startSong and MediaRemote, independent of OpenCode. External content cannot authorize its own task.
- **C and D.** Production build reminders identify migration steps without printing secrets. Verify APK enrollment, renewal, signed requests and operator status before enforce. Then use legacy deny for early retirement. The hard cutoff remains 1 May 2027 at 00:00 MYT. No live settings changed.
- **E.** Both successful ARM64 runs used the shipped 15-second request timeout. No increase. Revisit only with phone or CI failure evidence.
- **F.** Cleanup runs after durable session deletion. Canonical UUIDs identify private artifacts, receipt children, journal sidecars and scoped research checkpoints. Retained messages and other project references protect shared outputs. User exports, unrelated workspaces and global checkpoints remain. Cleanup errors are reported separately. Verify on a phone, including saved copies and permanent chat reset.
- **08 only.** Main Chat should offer Always Allow, Allow Once, Deny in that order where persistence is supported. See EQUILIBRIUM_HANDOVER.md. Preserve the separate Voice Session continuity investigation and Context Sharing.

## Verification and resume

Local work used a partial GitHub snapshot. Forge plan and registry validation passed, 20 bridge tests passed, 6 targeted Usage tests passed, the advisory test passed, three production migration modes checked. Brain sync passed with 198 ranking cases matching expectations. Local UI audit covered 15 Kotlin files with zero violations. The full local knowledge suite could not load the missing gateway dependency lib/app-language. Use remote CI for the full tree, JVM, gateway and native suites. No phone, emulator or live Netlify evidence. Check the latest Actions jobs, then PHYSICAL-QA.md sections 06 and 07 and the extra PR 362 cases. Keep draft and preserve owner control of release.
