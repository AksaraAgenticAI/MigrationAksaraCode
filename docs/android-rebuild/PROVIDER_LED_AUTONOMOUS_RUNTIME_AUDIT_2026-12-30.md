# Provider-led Autonomous runtime audit — 30 December 2026

Baseline: `main` at `433e2f17450567ccfd4229ee9527ef2350987d29`. Evidence: repository source and the owner's device screenshots of a ten-chapter novel request that produced a 2,363-byte, three-page DOCX. No live provider call, APK test, or proof of the installed APK's source revision is claimed.

## End-to-end result

The selected provider proposes `task.run`, its mode and the complete objective; Android validates the offered action. `auto` delegates the deliverable type to a model. The native service owns cancellation, journal, route and artifacts. For eligible PDF/DOCX/text/report generation the existing section writer used to ask for about 300 words **or less** per section, accept an unbounded short `CONTENT` answer, and verify only nonempty, distinct whole sections plus a continuity note. DOCX export verified its ZIP/XML bytes. It could therefore label a valid file as ready even when the prose failed the request. The observed example is a content-quality failure, not proof of a transport deadline.

This branch keeps provider choice of format and plan. The provider now returns section briefs, an overall word target and chapter count. Android checks the explicitly named chapter minimum, recorded target and distinct numbered chapter headings before export; it asks the same recorded task route for additional sections if the draft is short. The plan and completed-section count are surfaced in the existing native audit. The existing 40-section, 100,000-character, same-route, Stop, journal and pending-request protections remain.

## Adjacent runtime paths inspected

| Path | Verified completion check | Remaining semantic limit |
| --- | --- | --- |
| PDF | Rendered PDF and page count, including an explicit requested page count | Page count does not prove the requested argument, story or facts. |
| DOCX | ZIP entries and main document bytes match generated content | Valid Office XML does not prove literary quality. |
| CSV / XLSX | Nonempty rectangular rows; XLSX package entries | Cells may still be incomplete or factually wrong. |
| PPTX | Slide schema and package entries; one to sixty slides | The slide count and bullets do not prove coverage or accuracy. |
| HTML / JSON | Required structure or parseable JSON | Requested content and factual claims are not independently checked. |
| Project ZIP | DAG dependencies, per-artifact SHA-256 receipts and partial manifest | `fullEvidence` denotes a completed artifact step, not external proof of its quality. |
| Image, video, audio and paid media | Local file and format/size checks, provider receipts and bounded recovery where applicable | No general aesthetic or semantic quality verifier; uncertain paid outcomes must not be replayed. |
| Code / Cortex agent | Python source is explicitly marked unexecuted; agent execution has bounded import and test evidence | Exit status, file existence and imported results are not a general proof that the user's software objective was met. |

These are distinct contracts. A universal minimum word count, forced format or second provider deciding for every artifact would misclassify valid work and could change cost or disclosure. The concrete repaired fault is the long-document writer's fixed short section plan and false completion. Structural verification remains a prerequisite in the other paths; provider-led acceptance for a specific kind needs its own evidence and scoped design.

## Verification and limitations

- Local Shared Brain and Main Chat contract tests: 31/31 pass after syncing generated copies.
- Forge registry validation and Global UI source audit: pass, zero violations.
- Android Gradle unit tests: attempted; wrapper could not reach `services.gradle.org` from this environment. CI compilation and `ContinuityTest` remain required.
- No live ILMU call or model quality benchmark was run. A provider can still propose an inadequate target or repetitive prose; a saved file is not certified literary quality. The owner should repeat the ten-chapter test with a matching production APK and inspect the task phase/route audit before judging the model.
