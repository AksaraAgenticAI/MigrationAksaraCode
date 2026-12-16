#include <jni.h>
#include "c-api.h"

extern "C" JNIEXPORT jstring JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeOnnxRuntimeVersion(
    JNIEnv *env, jobject) {
    const char *version = SherpaOnnxGetOnnxruntimeVersionStr();
    return env->NewStringUTF(version == nullptr ? "unknown" : version);
}

