# Aksara Camera Vision Ultimate upstream inventory

Bundled through pinned Gradle artifacts: OpenCV 4.12.0 (Apache-2.0, https://github.com/opencv/opencv), ZXing Core 3.5.4 (Apache-2.0, https://github.com/zxing/zxing), CameraX 1.5.3 (Apache-2.0). Existing ONNX Runtime Android is reused.

Neural model: ONNX Model Zoo super-resolution-10 (sub-pixel CNN), model card declares Apache-2.0. Upstream https://huggingface.co/onnxmodelzoo/super-resolution-10/tree/395472c4b6b92f788357237983d83fd913cfe7e3; immutable revision 395472c4b6b92f788357237983d83fd913cfe7e3; SHA-256 85f36ff88cc504a24af5e0602148bc56a8aa09a58eca8c0da2756f3e8186035e. Build verifies the hash and embeds the asset; runtime verifies again. Model inference is not Real-ESRGAN, does not recover guaranteed ground truth, and is currently limited to low-resolution photos. Full upstream asset/license review and Android device benchmarks remain pending.

Real-ESRGAN (https://github.com/xinntao/Real-ESRGAN), NCNN Vulkan, Halide, LibRaw, MediaPipe, ARCore, further ONNX models: researched candidates only, not bundled or claimed operational.

MediaPipe Tasks Vision 0.10.32 (Apache-2.0), EfficientDet-Lite0 INT8 model (Apache-2.0 per https://huggingface.co/litert-community/MediaPipe-ObjectDetector-EfficientDet-Lite0), 4,602,795 bytes, SHA-256 0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb. Google upstream version 1 path, exact hash required during build and runtime. Offline object detection on selected still images only; no live tracking or AR claim. Packaging and runtime unverified.

Real-ESRGAN-General-x4v3, Qualcomm ONNX export, BSD-3-Clause (https://huggingface.co/qualcomm/Real-ESRGAN-General-x4v3/blob/fe119b62b7cb27c3fa5fd3d992122f8e5a3a52c4/Real-ESRGAN-General-x4v3.onnx). SHA-256 bea98dff749104082449888501454b85a05ace135c89249599caec7ef2dace23. 128px tiles, CPU ORT, model tensor layout checked. AI Restore retains input dimensions up to 8MP by downsampling the model output per tile; AI 4x caps input at 0.75 MP. No claim of GPU/NPU or ground-truth restoration. Upstream model and license packaging still require CI and device validation.

ARCore Android SDK 1.51.0, optional device-dependent spatial mode using local tracking, plane/depth hit tests and two-point anchor distance. Google Play Services for AR is required and may prompt installation; not a fully standalone offline runtime. SDK terms: https://developers.google.com/ar/terms. No cloud anchors, no persistent spatial map. Physical validation required.
