#include <jni.h>
#include "c-api.h"

extern "C" JNIEXPORT jstring JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeOnnxRuntimeVersion(
    JNIEnv *env, jobject) {
    const char *version = SherpaOnnxGetOnnxruntimeVersionStr();
    return env->NewStringUTF(version == nullptr ? "unknown" : version);
}

#include <memory>
#include <string>
#include <vector>
#include <fstream>

// Evaluation bridge only. App admission never enables the unreviewed Qwen archive.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_my_aksara_engine_speechlocal_SherpaOnnxNative_nativeTranscribeQwen(
    JNIEnv* env, jobject, jstring root, jfloatArray audio, jint threads) {
    if(!root||!audio||threads<1||threads>4)return nullptr;
    auto count=env->GetArrayLength(audio);
    if(count<1600||count>16000*30)return nullptr;
    try{
        const char* raw=env->GetStringUTFChars(root,nullptr);
        if(!raw)return nullptr;
        std::string dir(raw);env->ReleaseStringUTFChars(root,raw);
        const std::string frontend=dir+"/conv_frontend.onnx",encoder=dir+"/encoder.int8.onnx",
            decoder=dir+"/decoder.int8.onnx",tokenizer=dir+"/tokenizer";
        for(auto* name:{&frontend,&encoder,&decoder})if(!std::ifstream(*name).good())return nullptr;
        SherpaOnnxOfflineRecognizerConfig config{};
        config.feat_config.sample_rate=16000;
        config.feat_config.feature_dim=80;
        config.model_config.provider="cpu";
        config.model_config.num_threads=threads;
        // Qwen uses its tokenizer directory; the upstream model has no tokens.txt.
        config.model_config.tokens="";
        for(const auto* leaf:{"merges.txt","tokenizer_config.json","vocab.json"})
            if(!std::ifstream(tokenizer+"/"+leaf).good())return nullptr;
        config.model_config.qwen3_asr.conv_frontend=frontend.c_str();
        config.model_config.qwen3_asr.encoder=encoder.c_str();
        config.model_config.qwen3_asr.decoder=decoder.c_str();
        config.model_config.qwen3_asr.tokenizer=tokenizer.c_str();
        config.model_config.qwen3_asr.max_total_len=512;
        config.model_config.qwen3_asr.max_new_tokens=128;
        config.model_config.qwen3_asr.temperature=0.000001f;
        config.model_config.qwen3_asr.top_p=0.8f;
        config.model_config.qwen3_asr.seed=42;
        config.decoding_method="greedy_search";
        std::unique_ptr<const SherpaOnnxOfflineRecognizer,decltype(&SherpaOnnxDestroyOfflineRecognizer)> rec(SherpaOnnxCreateOfflineRecognizer(&config),SherpaOnnxDestroyOfflineRecognizer);
        if(!rec)return nullptr;
        std::unique_ptr<const SherpaOnnxOfflineStream,decltype(&SherpaOnnxDestroyOfflineStream)> stream(SherpaOnnxCreateOfflineStream(rec.get()),SherpaOnnxDestroyOfflineStream);
        if(!stream)return nullptr;
        std::vector<float> samples(count);env->GetFloatArrayRegion(audio,0,count,samples.data());
        if(env->ExceptionCheck())return nullptr;
        SherpaOnnxAcceptWaveformOffline(stream.get(),16000,samples.data(),count);
        SherpaOnnxDecodeOfflineStream(rec.get(),stream.get());
        std::unique_ptr<const SherpaOnnxOfflineRecognizerResult,decltype(&SherpaOnnxDestroyOfflineRecognizerResult)> result(SherpaOnnxGetOfflineStreamResult(stream.get()),SherpaOnnxDestroyOfflineRecognizerResult);
        if(!result||!result->text)return nullptr;
        const std::string text(result->text);
        if(text.empty()||text.size()>80000)return nullptr;
        auto bytes=env->NewByteArray(static_cast<jsize>(text.size()));
        if(bytes)env->SetByteArrayRegion(bytes,0,static_cast<jsize>(text.size()),reinterpret_cast<const jbyte*>(text.data()));
        return bytes;
    }catch(...){return nullptr;}
}
