#include <jni.h>
#include "whisper_core.h"
#include <vector>
#include <string>
#include <exception>
extern "C" JNIEXPORT jbyteArray JNICALL Java_my_aksara_engine_speechlocal_WhisperNative_nativeTranscribe(JNIEnv* env,jobject,jstring model,jfloatArray input,jstring language,jint threads,jobject cancel){
    if(!model||!input||!language||!cancel)return nullptr;
    const jsize n=env->GetArrayLength(input);
    if(n<1600||n>16000*60)return nullptr;
    try{
        const char* mp=env->GetStringUTFChars(model,nullptr);
        if(!mp)return nullptr;
        std::string path(mp);env->ReleaseStringUTFChars(model,mp);
        const char* lp=env->GetStringUTFChars(language,nullptr);
        if(!lp)return nullptr;
        std::string locale(lp);env->ReleaseStringUTFChars(language,lp);
        std::vector<float> pcm(n);env->GetFloatArrayRegion(input,0,n,pcm.data());
        if(env->ExceptionCheck())return nullptr;
        jclass cls=env->GetObjectClass(cancel);
        if(!cls)return nullptr;
        jmethodID method=env->GetMethodID(cls,"get","()Z");
        if(!method)return nullptr;
        // Only native calling thread may touch JNIEnv. Worker callbacks poll an atomic
        // flag in the pinned upstream API; here callback may run on worker threads,
        // so attach through JavaVM before calling the Java AtomicBoolean.
        JavaVM* vm=nullptr;if(env->GetJavaVM(&vm)!=JNI_OK)return nullptr;
        jobject flag=env->NewGlobalRef(cancel);if(!flag)return nullptr;
        struct Guard{JNIEnv* env;jobject obj;~Guard(){env->DeleteGlobalRef(obj);}} guard{env,flag};
        auto isCancelled=[vm,flag,method](){
            JNIEnv* threadEnv=nullptr;bool attached=false;
            if(vm->GetEnv(reinterpret_cast<void**>(&threadEnv),JNI_VERSION_1_6)!=JNI_OK){
                if(vm->AttachCurrentThread(&threadEnv,nullptr)!=JNI_OK)return true;
                attached=true;
            }
            bool stop=threadEnv->CallBooleanMethod(flag,method)==JNI_TRUE;
            if(threadEnv->ExceptionCheck()){threadEnv->ExceptionClear();stop=true;}
            if(attached)vm->DetachCurrentThread();
            return stop;
        };
        auto result=aksara_whisper_transcribe(path.c_str(),pcm.data(),pcm.size(),locale.c_str(),threads,isCancelled);
        auto bytes=env->NewByteArray(static_cast<jsize>(result.size()));
        if(bytes)env->SetByteArrayRegion(bytes,0,static_cast<jsize>(result.size()),reinterpret_cast<const jbyte*>(result.data()));
        return bytes;
    }catch(const std::exception&){return nullptr;}catch(...){return nullptr;}
}
