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
