# Camera Vision Ultimate release audit and comparison protocol

This is a source-level audit record, not device QA or release approval.

## Evidence
- Source checks passed on head 8308ab3. Its build log reached the four pinned camera preparation tasks (ONNX 3x, EfficientDet, ESRGAN, LibRaw), then Kotlin compilation failed on experimental CameraX opt-ins and primitive arrays.
- Commit c0eb828 corrects those errors and the strict CycloneDX parser's malformed upstream OpenCV organization field. Metadata-only repair is isolated to the SBOM workflow; the runtime AAR version is unchanged.
- The latest compilation, JVM tests, SBOM, release packaging, runtime model tests and device QA must pass before merge readiness can be asserted.

## Release gates
1. Compile/unit tests including focus fusion, bracket, tracking, neural layout and benchmark math.
2. Verify AAR/ABI contents, all pinned model hashes, raw JNI symbol, 16 KiB alignment, native license/source bundle; inspect both Cortex and ordinary APK.
3. Camera permission denial/regrant, background/resume, rotate, rapid lens/mode changes, external activity, shutter before stream, stop/cancel, no stale callback or resource leak.
4. Test supported and unsupported OEM extensions, RAW, RAW+JPEG, Ultra HDR, high-speed/slow-motion, manual controls, video stabilization. Record actual output metadata; never infer FPS or RAW from a label.
5. Process a known test image with every effect. Verify original preserved, cancel and retry, model errors and thermal/memory guards. Test LibRaw on actual device DNG and unsupported compressed samples.
6. Verify manual-only visual references, deletion, attachment cap, no automatic upload/identity index. Verify local live object mode starts off, stops on close and handles native/model failure.
7. Check ARCore optional runtime missing/unsupported/installed and anchor behavior. Compare measured distances against tape measure; report error, not accuracy guarantees.
8. Test Cinematic Focus on audio/no-audio and portrait/landscape video; cancellation, lost subject, output duration/audio/rotation.
9. Source audit must additionally examine all camera state transitions, file handoff and application background behavior; this checklist does not close those gates.

## Aksara vs GCam
Use the same physical phone, scene, lens/framing, exposure target and comparable output resolution. Capture at least five repeats under daylight, backlight, low light, moving subject, fine texture and macro. Use tripod for static tests. Record ISO/shutter, resolution, file size, capture latency, processing latency, device temperature, battery delta. Compare clipped highlights, shadow detail, noise, color target error and motion artifacts; blind review at matched resolution. The Camera review's Benchmark action compares descriptive brightness/contrast/clipping/detail and inspection time for two chosen images. It is not capture latency, calibrated SNR, or a quality ranking. No GCam performance conclusion before device data.

## Deferred or not equivalent
NCNN 20260526 Android Vulkan and Real-ESRGAN x4plus model have a pinned build/JNI path. Require actual SDK build, APK packaging, model inference and GPU-device execution proof.
Halide 21.0.0 now has a pinned host SDK and vectorized Android AOT detail pipeline. Require actual generated archive, JNI link, numerical test and measured speedup.
Cinematic Focus uses tracked elliptical focus region. Depth Focus and Depth Map now use sampled dense relative depth from Depth Anything V2 Small and temporal interpolation; not metric depth, real-time capture or a dedicated temporal depth model. Validate orientation, frame alignment, flicker and memory.

## Root audit findings and enforced checks (2026-12-08 MYT)
- Observed red head b0ea44f: Halide host generator unsigned literal ambiguous; construct UInt32 alpha via typed 255 and shift. Native SDK downloads/extraction reached host compiler, not Android JNI link. Source checks passed.
- NCNN graph blob parsing checks named outputs structurally; build fails if NCNN_VULKAN absent. Float32 output contract enforced; half-packed inference disabled to prevent reinterpretation. Device instrumentation probes actual Vulkan device and runs model, skipped explicitly if unsupported. No claim every operator runs on GPU.
- Depth accepts single-plane tensor layouts only, uses one float buffer, handles constant frames, replaces legacy GL_LUMINANCE with RGBA, retains thermal guard and clip cap. Host CI executes actual packaged model and checks finite nonconstant output. This does not validate Android video export.
- APK audit verifies pinned model digests, NCNN blob names, ARM64 and shipped x86_64 JNI symbols and ELF PT_LOAD alignment; physical Halide constant-color/odd-width and Vulkan tests provided.
- Media3 chooses track types based on actual audio metadata; high-speed bind failure returns to Video; local reference directory exceptions handled.
- Remaining gates: camera transitions, attachment handoff, native runtime performance, Vulkan driver/thermal, orientation and temporal flicker, real Android exports, RAW corpus, ARCore and GCam. Host tests cannot close device gates.

### Attachment privacy audit
- Camera handoff now uses the same explicit remote-file consent as the picker. The shared reader independently rejects large upload without approval, including size/metadata changes after selection. Camera prompts are published only after the attachment transaction commits. Chat accepts the handoff before CameraVision releases its ownership. Temporary files under the exact camera cache FileProvider root are removed after read, failure or canceled approval; persistent reference images and other provider URIs are never deleted by this path. Device UI/concurrency tests remain required.


## Performance & Experience Revolution — 18 Dec 2026
Owner-approved single PR. Base main: 0c2a86cde1108a055e6111c48c9276c23b2a5ef2.

- Camera chrome: fixed tint/role independent of luminance; existing shared Haze retained. Preview readback is still on Main by CameraX contract, but scaling moves to Default; frame ownership and lifecycle cancellation remain bounded.
- Compact Effects/Focus/Controls and Pro panels; monochrome switch/slider treatment; centered mode rail. All controls remain reachable. Device screenshots and runtime recording still required.
- One upright analysis bitmap per frame shared by face/depth/object analysis; asynchronous depth receives its own owned bitmap. Depth estimator reuses direct input, output and central focus buffers. Existing NNAPI/XNNPACK/CPU, Vulkan and Halide paths preserved; no claim of speedup without measurements.
- Enhance, Mono and Document retain full decoded dimensions and use row-local histogram/kernel buffers. Memory admission uses measured available memory minus system threshold, not fixed 8 MP output. Added equivalence JVM test; physical fidelity, latency and memory remain unverified.
- Packaging verifier covers all pinned neural models including super-resolution-10, LibRaw source hash, required LibRaw notices, NCNN graph, JNI symbols and ELF alignment. The Cortex QA artifact/release now includes payload-verification evidence; ordinary source CI retains actual host depth inference.
- Review of pinned inventory: CameraX 1.5.3, CameraX Media3 effect 1.0.0-alpha04, Media3 1.11.1, OpenCV 4.12.0, MediaPipe 0.10.32, ORT 1.31.1, ZXing 3.5.4, ARCore 1.51.0, LibRaw 0.21.5, NCNN 20260526 and Halide 21.0.0. No upstream version changes claimed: live upstream verification unavailable in this session. Retain validated pins rather than guess versions.
- Outstanding quality constraints: advanced neural output, OpenCV/subject processing, RAW development, burst/exposure fusion, depth clip duration and driver-specific acceleration still need full-resolution/working-set review and physical validation. Do not label these as unrestricted or benchmarked.
- No physical FPS, shutter latency, memory, temperature, dropped-frame or image-quality result asserted. Existing device comparison protocol remains mandatory.


## Codex takeover checkpoint — 18 Dec 2026
The owner explicitly defers dependency version modernization to Codex. Keep all current library pins and model hashes unchanged in this batch.

Source implementation after the previous checkpoint:
- Full-resolution decode for original-size photo edits, filters, OpenCV, subject effects, burst/HDR fusion, neural 3x/4x, ESRGAN Restore, Vulkan and Halide. Working-set estimates use available memory minus system threshold, output dimensions, scale and conservative algorithm scratch; no fixed output megapixel quota in those paths. Analysis previews remain bounded; they are not final output.
- Native RAW: full-size demosaic, measured native and Java heap budget passed through JNI; same source file confinement and EV contract; retain original DNG. Device verification of demosaic, heap budget, color and cancellation still required.
- Halide: one-pixel halo tiling preserves repeat-edge kernel without allocating whole-image JNI arrays. Neural input direct buffers and row reuse. Depth shader upload buffer reuse; logarithmic timeline lookup, fixed cadence retained for long video.
- Cinematic and depth post-export no longer truncate supported clip duration or force 720p. Reject encoder output with changed display dimensions or missing source audio; source remains intact. Existing SDR tone mapping is still required by current effect shaders. No lossless/HDR or frame-rate parity claim.
- Live capture size budget uses filesystem available space less a 128 MiB reserve; a storage-limit stop is surfaced. No fixed 512 MiB capture quota. Actual device/storage conditions may change.
- Added source/JVM regression contracts for working-set arithmetic, full-resolution paths, timeline cadence, native RAW, output dimension check and Halide tile offsets.

Limitations: estimates are conservative, not measured allocation guarantees. Full-resolution output can fail explicitly under actual memory/thermal/codec limits; no silent downsampling. Review on-device allocation and per-model scratch estimates, JNI cancellation, HDR/SDR semantics, long-duration export and native output quality. Full Android CI, Forge, real APK payload and paired physical benchmarks remain required. Web/upstream validation and dependency modernization belong to the next Codex session. No new versions or external binary downloads introduced by this checkpoint.
