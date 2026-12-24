# Aksara Autonomous Workspace — V7–V15 implementation candidate

## Scope implemented
- V7: validated typed dependency graph (1–32 steps), cycle/missing dependency rejection, dependency-aware scheduling and two independent lightweight steps when resource conditions permit; heavyweight research/media steps are serialized.
- V8: private per-project persistent plans, inputs and step receipts; verified artifact IDs, SHA-256, dependency invalidation, resume by project ID, ZIP delivery and project status. Fresh extracted text attachments can be used by native projects; source input is retained in the private checkpoint for explicit resume.
- V9: existing V6 procedural media retained. Explicit advanced video requests can use installed agent tools. Explicit agent project builds may produce audio, images, video, 3D and other supported deliverables; no claim that dependencies are installed or generation quality is guaranteed.
- V10: explicit software-build intent and /agent run project: route into installed OpenCode build or Hermes; build agent is asked to implement, run local tests and report actual results. Native import validates file structure, not correctness of test claims.
- V11: native CSV, JSON, static HTML, XLSX and editable text-based PPTX serializers; existing PDF/DOCX/Markdown/Python/TXT/MP4 retained. Numeric values are typed, CSV formula-like strings are escaped. Scientific computation can use existing explicit Python or agent projects. Native XLSX/PPTX are basic, not advanced Office layout engines; external Office opening must be tested.
- V12: project RESEARCH operation reuses existing DeepResearchEngine's three evidence angles and synthesis, preserves source metadata and marks insufficient evidence partial; no claim that sources independently establish each factual statement.
- V13: explicit /agent run team: invokes Hermes planning, OpenCode building, Hermes local review and one optional scoped OpenCode repair with re-review. Both installed agents required. The reviewer opinion is included in the delivered bundle, not independent proof.
- V14: persisted native project receipts, cancellation, explicit resume and partial results. Up to two hours of foreground project work subject to device/OS constraints. Android service intent redelivery may recover eligible native checkpoints after process death; no automatic replay of agent builds or Studio image requests. Force-stop and OS restrictions cannot be bypassed. Agent working folders stay in Kali, but native DAG resume does not resume arbitrary agent workspaces.
- V15: typed plan → execution → artifact validation → bounded repair/retry → delivery. Native invalid exports can be retried once, team review can request one repair. Verification is structural/evidence-based, not a guarantee of semantic correctness.

## Commands
- /agent buat PDF dan PPTX tentang neuron
- /agent kaji relativiti dan hasilkan PDF serta PPTX
- /agent buat Excel tentang inventori
- /agent project: analisis data lampiran ini, buat Excel dan laporan PDF
- /agent bina aplikasi kalkulator saintifik dan uji semua fungsi
- /agent run project: bina projek HTML CSS JavaScript dengan ujian
- /agent run team: bina kalkulator Python dan uji
- /agent buat video animasi neuron 3D dengan audio
- /agent run media: hasilkan video 10 saat dengan narasi
- /agent projects
- /agent projectresume: UUID
- /agent capabilities
- /agent status

## Safety, durability and constraints
The user's explicit /agent build/media intent authorizes installed agents to attempt the requested work within their own configured permission policy. No model classification can authorize an arbitrary shell action. PRoot is not a security sandbox; permissions, resource/thermal/storage guards and Stop remain. Native text projects send their requested data to the existing gateway; the private checkpoint can contain user-provided extracted text. Binary/media attachments and remote file receipts are not automatically transferred to project agents. Native project bundles contain artifacts and manifest, not raw checkpoint input. ZIP output is a packaging choice for multiple deliverables. Agent export only imports supported non-hidden files under deliverables, rejects symlinks, checks file size/structure, records SHA-256 and does not execute imported files. Filename screening is not a guarantee that file contents contain no secrets. Review bundles before sharing. Dependency and artifact caps are engineering limits, not unlimited execution.

## Background runtime and remaining integrations
- Service-owned execution, independent of Activity/ViewModel observer lifetime. Active /agent task has an ongoing foreground notification (Android notification permission required for status-bar visibility), real step progress, Stop, private lock-screen visibility, completion/partial/failure notification, and tap-to-session routing. Partial wake lock is held only during active work and released on completion or cancellation.
- Native project checkpoint recovery on Android service intent redelivery when eligible. Existing verified artifacts are reused; Studio projects, agent builds, Python and package installs are not automatically replayed. Force-stop, reboot, OS foreground-service quotas, device vendor battery policies, and unavailable network may interrupt work. No always-on idle daemon, no promise of uninterrupted processing. One active project with its own DAG queue; independent multi-project OS queue remains outside this implementation.
- Studio Antara produces a verified PNG artifact. A VIDEO step depending on an IMAGE step uses that image as a composited, gently moving background; no fabricated image. Studio access depends on gateway/provider configuration.
- Runtime skills inventory detects installed binary/module paths. The planner sees actual detections and process-local operation/provider metrics. /agent benchmark providers uses gateway probe metadata; actual autonomous responses record provider-attributed round-trip metrics. This is not an independent quality benchmark of all models or a replacement gateway router.
- /agent run setup: numpy matplotlib (or other supported named runtime skills) performs explicitly authorized APT update/install through Kali. No model-generated shell or automatic package installation without user authorization.
- /agent knowledge shows recorded local project dependency edges, not a semantic knowledge graph of all user data. Failed-step metrics adjust concurrency and inform future plans within the current process; no silent long-term learning or modification of model weights.
- /agent skills, /agent metrics, /agent knowledge, /agent benchmark providers, /agent stop.

## Acceptance tests (device)
1. Start /agent buat video animasi neuron 30 saat, press Home and lock screen. Verify ongoing notification and actual process continuation; unlock and check playable MP4.
2. Start a multi-artifact native project, swipe Activity from Recents (not force-stop), tap notification, verify correct session and ongoing progress. Stop via notification and verify termination and checkpoint.
3. Start a native project, interrupt its process using controlled developer testing; verify OS redelivery only if permitted, and reuse of verified receipts. If no automatic restart, use /agent projectresume: ID. Never replay agent build or setup automatically.
4. Test denied notification permission and later grant permission in Android Settings. FGS may execute even when status-bar notification is suppressed.
5. /agent project: buat imej neuron dan video animasi neuron 10 saat menggunakan imej sebagai latar. Verify both PNG and MP4.
6. /agent skills; /agent benchmark providers; /agent metrics; /agent knowledge. Verify actual metadata and no invented provider scores.
7. /agent run setup: numpy matplotlib; verify APT exit and detection. Test failure, insufficient disk and Stop.

Android Gradle/device tests have not yet been executed for this branch. Agent CLI behavior, actual background behavior on the user's Android device, Office compatibility, native restart, setup, Studio access and resource behavior remain acceptance gates. Adaptive Orbit, Novel, Perpustakaan, Voice and existing layout unchanged except contextual notification permission and Live Execution labels.
