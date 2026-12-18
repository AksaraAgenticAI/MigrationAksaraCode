#include <jni.h>
#include <llama.h>

extern "C" JNIEXPORT jstring JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeSystemInfo(JNIEnv *env, jobject) {
    const char *info = llama_print_system_info();
    return env->NewStringUTF(info == nullptr ? "llama.cpp system information unavailable" : info);
}

#include "aksara_local_engine.h"
#include <cstdint>
#include <limits>
#include <mutex>
#include <vector>

namespace {
using aksara::local::Engine;
using aksara::local::Status;
std::mutex ticket_mutex;
std::mutex operation_mutex;
Engine engine;
jlong next_ticket = 0;
jlong active_ticket = 0;
std::atomic_bool stop{false};

bool valid_ticket(jlong ticket) {
    std::lock_guard<std::mutex> lock(ticket_mutex);
    return ticket != 0 && active_ticket == ticket;
}
bool read_bytes(JNIEnv* env, jbyteArray input, int limit, std::string& out) {
    if (!input) return false;
    const auto count = env->GetArrayLength(input);
    if (count < 1 || count > limit) return false;
    out.resize(static_cast<size_t>(count));
    env->GetByteArrayRegion(input, 0, count, reinterpret_cast<jbyte*>(out.data()));
    return !env->ExceptionCheck();
}
jbyteArray encode(JNIEnv* env, const aksara::local::Output& result) {
    std::vector<uint8_t> buffer;
    buffer.reserve(12 + result.text.size());
    auto put = [&](uint32_t n) {
        for (int shift = 24; shift >= 0; shift -= 8) buffer.push_back(static_cast<uint8_t>(n >> shift));
    };
    put(static_cast<uint32_t>(result.status));
    put(static_cast<uint32_t>(result.prompt_tokens));
    put(static_cast<uint32_t>(result.generated_tokens));
    buffer.insert(buffer.end(), result.text.begin(), result.text.end());
    auto bytes = env->NewByteArray(static_cast<jsize>(buffer.size()));
    if (bytes) env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(buffer.size()),
                                      reinterpret_cast<const jbyte*>(buffer.data()));
    return bytes;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeBegin(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(ticket_mutex);
    if (active_ticket != 0 || next_ticket == std::numeric_limits<jlong>::max()) return 0;
    stop.store(false);
    return active_ticket = ++next_ticket;
}

extern "C" JNIEXPORT void JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeCancel(JNIEnv*, jobject, jlong ticket) {
    std::lock_guard<std::mutex> lock(ticket_mutex);
    if (ticket != 0 && ticket == active_ticket) stop.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeEnd(JNIEnv*, jobject, jlong ticket) {
    std::lock_guard<std::mutex> operation(operation_mutex);
    std::lock_guard<std::mutex> lock(ticket_mutex);
    if (ticket != 0 && ticket == active_ticket) active_ticket = 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeLoad(
    JNIEnv* env, jobject, jlong ticket, jbyteArray path, jint context, jint threads) {
    std::lock_guard<std::mutex> operation(operation_mutex);
    if (!valid_ticket(ticket)) return static_cast<jint>(Status::runtime_error);
    try {
        std::string value;
        if (!read_bytes(env, path, 4096, value)) return static_cast<jint>(Status::invalid_model);
        return static_cast<jint>(engine.load(value, context, threads, stop));
    } catch (...) { return static_cast<jint>(Status::runtime_error); }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeGenerate(
    JNIEnv* env, jobject, jlong ticket, jbyteArray prompt, jint max_output, jfloat temperature,
    jint threads, jobject receiver, jboolean chat_template) {
    std::lock_guard<std::mutex> operation(operation_mutex);
    if (!valid_ticket(ticket)) return nullptr;
    try {
        std::string value;
        if (!read_bytes(env, prompt, 16384, value)) return nullptr;
        if (!receiver) return nullptr;
        jclass cls = env->GetObjectClass(receiver);
        if (!cls) return nullptr;
        jmethodID method = env->GetMethodID(cls, "onBytes", "([B)Z");
        jmethodID progress = method ? env->GetMethodID(cls, "onProgress", "(III)V") : nullptr;
        env->DeleteLocalRef(cls);
        if (!method || !progress) return nullptr;
        auto callback = [&](const char* data, size_t count) -> bool {
            if (stop.load() || env->ExceptionCheck() || count == 0 || count > 65536) return false;
            auto bytes = env->NewByteArray(static_cast<jsize>(count));
            if (!bytes) return false;
            env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(count), reinterpret_cast<const jbyte*>(data));
            const bool keep = !env->ExceptionCheck() && env->CallBooleanMethod(receiver, method, bytes) == JNI_TRUE;
            env->DeleteLocalRef(bytes);
            return keep && !env->ExceptionCheck();
        };
        auto progress_callback = [&](aksara::local::Stage stage, int input, int processed) {
            if (!env->ExceptionCheck() && !stop.load())
                env->CallVoidMethod(receiver, progress, static_cast<jint>(stage), static_cast<jint>(input), static_cast<jint>(processed));
        };
        const auto result = engine.generate(value, max_output, temperature, stop, threads, callback, chat_template == JNI_TRUE, progress_callback);
        if (env->ExceptionCheck()) return nullptr;
        return encode(env, result);
    } catch (...) { return nullptr; }
}

extern "C" JNIEXPORT jint JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeUnload(JNIEnv*, jobject, jlong ticket) {
    std::lock_guard<std::mutex> operation(operation_mutex);
    if (!valid_ticket(ticket)) return static_cast<jint>(Status::runtime_error);
    engine.unload();
    return static_cast<jint>(Status::ok);
}
