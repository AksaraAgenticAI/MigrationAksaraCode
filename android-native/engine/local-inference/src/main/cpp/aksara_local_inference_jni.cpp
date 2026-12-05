#include <jni.h>
#include <llama.h>

extern "C" JNIEXPORT jstring JNICALL
Java_my_aksara_engine_localinference_LlamaCppNative_nativeSystemInfo(JNIEnv *env, jobject) {
    const char *info = llama_print_system_info();
    return env->NewStringUTF(info == nullptr ? "llama.cpp system information unavailable" : info);
}
