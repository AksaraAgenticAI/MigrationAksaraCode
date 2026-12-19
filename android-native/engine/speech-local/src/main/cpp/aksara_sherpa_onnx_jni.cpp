#include <jni.h>
#include "c-api.h"

extern "C" JNIEXPORT jstring JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeOnnxRuntimeVersion(
    JNIEnv *env, jobject) {
    const char *version = SherpaOnnxGetOnnxruntimeVersionStr();
    return env->NewStringUTF(version == nullptr ? "unknown" : version);
}


#include <cstring>
#include <memory>
#include <string>
#include <vector>

namespace {
constexpr int kSampleRate = 16000;
using Recognizer = std::unique_ptr<const SherpaOnnxOnlineRecognizer, decltype(&SherpaOnnxDestroyOnlineRecognizer)>;
using Stream = std::unique_ptr<const SherpaOnnxOnlineStream, decltype(&SherpaOnnxDestroyOnlineStream)>;
struct Session {
  Recognizer recognizer{nullptr, SherpaOnnxDestroyOnlineRecognizer};
  Stream stream{nullptr, SherpaOnnxDestroyOnlineStream};
  std::unique_ptr<const SherpaOnnxVoiceActivityDetector, decltype(&SherpaOnnxDestroyVoiceActivityDetector)>
      vad{nullptr, SherpaOnnxDestroyVoiceActivityDetector};
  bool finished = false;
};
Session *session(jlong handle) { return reinterpret_cast<Session *>(handle); }
}

extern "C" JNIEXPORT jlong JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeOpen(JNIEnv *env, jobject, jstring root) {
  const char *path = env->GetStringUTFChars(root, nullptr);
  if (!path) return 0;
  std::string directory(path);
  env->ReleaseStringUTFChars(root, path);
  try {
    const auto encoder = directory + "/encoder.int8.onnx";
    const auto decoder = directory + "/decoder.int8.onnx";
    const auto joiner = directory + "/joiner.int8.onnx";
    const auto tokens = directory + "/tokens.txt";
    SherpaOnnxOnlineRecognizerConfig config{};
    config.feat_config.sample_rate = kSampleRate;
    config.feat_config.feature_dim = 80;
    config.model_config.transducer.encoder = encoder.c_str();
    config.model_config.transducer.decoder = decoder.c_str();
    config.model_config.transducer.joiner = joiner.c_str();
    config.model_config.tokens = tokens.c_str();
    config.model_config.num_threads = 1;
    config.model_config.provider = "cpu";
    config.decoding_method = "greedy_search";
    // VAD separates utterances; recognition never advances through long idle periods.
    config.enable_endpoint = 0;
    auto owner = std::make_unique<Session>();
    owner->recognizer.reset(SherpaOnnxCreateOnlineRecognizer(&config));
    if (!owner->recognizer) return 0;
    owner->stream.reset(SherpaOnnxCreateOnlineStream(owner->recognizer.get()));
    if (!owner->stream) return 0;
    const auto vad_path = directory + "/silero_vad.onnx";
    SherpaOnnxVadModelConfig vad{};
    vad.silero_vad.model = vad_path.c_str();
    vad.silero_vad.threshold = 0.4f;
    vad.silero_vad.min_silence_duration = 0.80f;
    vad.silero_vad.min_speech_duration = 0.15f;
    vad.silero_vad.window_size = 512;
    vad.silero_vad.max_speech_duration = 45.0f;
    vad.sample_rate = kSampleRate;
    vad.num_threads = 1;
    vad.provider = "cpu";
    owner->vad.reset(SherpaOnnxCreateVoiceActivityDetector(&vad, 60.0f));
    if (!owner->vad) return 0;
    return reinterpret_cast<jlong>(owner.release());
  } catch (...) { return 0; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeFeed(JNIEnv *env, jobject, jlong handle, jfloatArray data, jint count, jboolean finish) {
  auto *s = session(handle);
  if (!s || !s->stream || s->finished || count < 0 || count > env->GetArrayLength(data) || count > 16000) return JNI_FALSE;
  try {
    if (count) {
      std::vector<float> pcm(count);
      env->GetFloatArrayRegion(data, 0, count, pcm.data());
      if (env->ExceptionCheck()) return JNI_FALSE;
      SherpaOnnxOnlineStreamAcceptWaveform(s->stream.get(), kSampleRate, pcm.data(), count);
    }
    if (finish) {
      const float pad[12800]{};
      SherpaOnnxOnlineStreamAcceptWaveform(s->stream.get(), kSampleRate, pad, 12800);
      SherpaOnnxOnlineStreamInputFinished(s->stream.get());
      s->finished = true;
    }
    while (SherpaOnnxIsOnlineStreamReady(s->recognizer.get(), s->stream.get()))
      SherpaOnnxDecodeOnlineStream(s->recognizer.get(), s->stream.get());
    return JNI_TRUE;
  } catch (...) { return JNI_FALSE; }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeText(JNIEnv *env, jobject, jlong handle) {
  auto *s = session(handle);
  if (!s || !s->stream) return nullptr;
  std::unique_ptr<const SherpaOnnxOnlineRecognizerResult, decltype(&SherpaOnnxDestroyOnlineRecognizerResult)>
      result(SherpaOnnxGetOnlineStreamResult(s->recognizer.get(), s->stream.get()), SherpaOnnxDestroyOnlineRecognizerResult);
  if (!result || !result->text) return env->NewByteArray(0);
  auto len = static_cast<jsize>(std::strlen(result->text));
  auto output = env->NewByteArray(len);
  if (output && len) env->SetByteArrayRegion(output, 0, len, reinterpret_cast<const jbyte *>(result->text));
  return output;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeActivity(JNIEnv *env, jobject, jlong handle, jfloatArray data, jint count) {
  auto *s = session(handle);
  if (!s || !s->vad || count < 0 || count > env->GetArrayLength(data) || count > 16000) return -1;
  try {
    std::vector<float> pcm(count);
    env->GetFloatArrayRegion(data, 0, count, pcm.data());
    if (env->ExceptionCheck()) return -1;
    SherpaOnnxVoiceActivityDetectorAcceptWaveform(s->vad.get(), pcm.data(), count);
    int result = SherpaOnnxVoiceActivityDetectorDetected(s->vad.get()) ? 1 : 0;
    while (!SherpaOnnxVoiceActivityDetectorEmpty(s->vad.get())) {
      result |= 2;
      SherpaOnnxVoiceActivityDetectorPop(s->vad.get());
    }
    return result;
  } catch (...) { return -1; }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeReset(JNIEnv *, jobject, jlong handle) {
  auto *s = session(handle);
  if (!s || !s->finished) return JNI_FALSE;
  s->stream.reset(SherpaOnnxCreateOnlineStream(s->recognizer.get()));
  s->finished = false;
  return s->stream ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeClose(JNIEnv *, jobject, jlong handle) {
  delete session(handle);
}
