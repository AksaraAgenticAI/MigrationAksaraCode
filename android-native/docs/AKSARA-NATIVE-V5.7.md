# Combined V5.5–V5.7
- V5.5: explicit episodic retrieval from encrypted session archive; local recall and explicitly requested Gemini-only context. New correction-to-quarantined-draft command and format audit feedback.
- V5.6: bounded CSV/TSV profile, missing values and numerical summaries; existing multimodal inference receives explicit transcription guidance. Research checkpoint preserves evidence edges. Quote presence and similar-text numerical conflict candidate checks are deterministic signals, not entailment. Explicit bundled ML Kit Latin OCR in Explorer supports selected local images and the first three PDF pages (22 MiB limit); no cloud inference for this action. Accuracy and native dependency packaging require physical QA. No independent fact verification is claimed.
- V5.7: local runtime/workspace/PTy snapshots, allowlisted expiring Linux diagnostic suggestions (clipboard only; no automatic shell execution), typed ephemeral activity counters, Voice relevance selection and native BM default.
- Existing V5.4 modules, Full Alpine packaging, memory and fallback defaults retained. No Task Engine, no Novel/Library changes, no production Web change.
- Pending: live provider/voice/device/OCR QA and independent entailment verification. Do not treat prompt rules as validated model capability.

Local recall/diagnostic turns are removed from subsequent cloud/voice history. Explicit episodic reference remains Gemini-only. Research checkpoints retain evidence links and counts.

OCR dependency: https://developers.google.com/ml-kit/vision/text-recognition/v2/android (bundled Latin model 16.0.1). Full APK may grow slightly. No automatic OCR or remote upload.
