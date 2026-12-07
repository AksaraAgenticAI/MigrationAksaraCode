#include <jni.h>
#include <android/asset_manager_jni.h>
#include <net.h>
#include <gpu.h>
#if !NCNN_VULKAN
#error Camera accelerator must be built with NCNN Vulkan support
#endif
#include <HalideBuffer.h>
#include "aksara_halide_detail.h"
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>
#include <mutex>
namespace {
std::once_flag gpuOnce;
struct Model { ncnn::Net net; };
void fail(JNIEnv* e,const char* m) { if(!e->ExceptionCheck()) e->ThrowNew(e->FindClass("java/lang/IllegalStateException"),m); }
}
extern "C" JNIEXPORT jlong JNICALL
Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_openVulkan(JNIEnv* e,jobject,jobject assets) {
#if NCNN_VULKAN
    try {
        std::call_once(gpuOnce,[]{ncnn::create_gpu_instance();});
        if(ncnn::get_gpu_count()<=0) {fail(e,"No NCNN Vulkan device");return 0;}
        auto model=std::make_unique<Model>();
        model->net.opt.use_vulkan_compute=true;
        model->net.opt.num_threads=2;
        model->net.opt.use_fp16_packed=false;
        model->net.opt.use_fp16_storage=false;
        model->net.opt.use_fp16_arithmetic=false;
        model->net.set_vulkan_device(0);
        AAssetManager* manager=AAssetManager_fromJava(e,assets);
        if(!manager || model->net.load_param(manager,"camera-accelerator/realesrgan-x4plus.param") ||
           model->net.load_model(manager,"camera-accelerator/realesrgan-x4plus.bin")) {
            fail(e,"NCNN model load failed");return 0;
        }
        return reinterpret_cast<jlong>(model.release());
    } catch(...) {fail(e,"NCNN Vulkan initialization failed");}
#else
    fail(e,"NCNN was not built with Vulkan");
#endif
    return 0;
}
extern "C" JNIEXPORT jint JNICALL
Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_vulkanDeviceCount(JNIEnv* e,jobject) {
    try { std::call_once(gpuOnce,[]{ncnn::create_gpu_instance();}); return ncnn::get_gpu_count(); }
    catch(...) { fail(e,"NCNN device enumeration failed"); return 0; }
}
extern "C" JNIEXPORT void JNICALL
Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_closeVulkan(JNIEnv*,jobject,jlong handle) {
    delete reinterpret_cast<Model*>(handle);
}
extern "C" JNIEXPORT jintArray JNICALL
Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_tileVulkan(JNIEnv* e,jobject,jlong handle,jintArray data,jint w,jint h) {
    if(!handle || !data || w<1 || h<1 || w>128 || h>128 || e->GetArrayLength(data)!=w*h) {fail(e,"Invalid NCNN tile");return nullptr;}
    try {
        std::vector<jint> input(w*h);
        e->GetIntArrayRegion(data,0,w*h,input.data());
        if(e->ExceptionCheck())return nullptr;
        std::vector<unsigned char> rgb(w*h*3);
        for(int i=0;i<w*h;i++){uint32_t p=input[i];rgb[i*3]=(p>>16)&255;rgb[i*3+1]=(p>>8)&255;rgb[i*3+2]=p&255;}
        ncnn::Mat in=ncnn::Mat::from_pixels(rgb.data(),ncnn::Mat::PIXEL_RGB,w,h);
        const float norm[]={1.f/255,1.f/255,1.f/255};
        in.substract_mean_normalize(nullptr,norm);
        auto ex=reinterpret_cast<Model*>(handle)->net.create_extractor();
        ncnn::Mat out;
        if(ex.input("data",in)||ex.extract("output",out)||out.w!=4*w||out.h!=4*h||out.c!=3||out.elempack!=1||out.elemsize!=4u) {
            fail(e,"NCNN output contract mismatch");return nullptr;
        }
        int size=out.w*out.h;std::vector<jint> pixels(size);
        const float* red=out.channel(0);const float* green=out.channel(1);const float* blue=out.channel(2);
        auto ch=[](float v){return std::isfinite(v)?uint32_t(std::lround(std::clamp(v,0.f,1.f)*255)):0u;};
        for(int i=0;i<size;i++)pixels[i]=jint(0xff000000u|(ch(red[i])<<16)|(ch(green[i])<<8)|ch(blue[i]));
        jintArray result=e->NewIntArray(size);if(result)e->SetIntArrayRegion(result,0,size,pixels.data());return result;
    }catch(...){fail(e,"NCNN inference failed");return nullptr;}
}
extern "C" JNIEXPORT jintArray JNICALL
Java_my_aksara_nativeapp_feature_chat_CameraAccelerators_halideDetail(JNIEnv* e,jobject,jintArray data,jint w,jint h) {
    if(!data||w<1||h<1||int64_t(w)*h>8000000||e->GetArrayLength(data)!=w*h){fail(e,"Invalid Halide image");return nullptr;}
    try {
        std::vector<uint32_t> in(w*h),out(w*h);
        e->GetIntArrayRegion(data,0,w*h,reinterpret_cast<jint*>(in.data()));if(e->ExceptionCheck())return nullptr;
        Halide::Runtime::Buffer<uint32_t> src(in.data(),w,h),dst(out.data(),w,h);
        if(aksara_halide_detail(src.raw_buffer(),dst.raw_buffer())){fail(e,"Halide pipeline failed");return nullptr;}
        jintArray result=e->NewIntArray(w*h);if(result)e->SetIntArrayRegion(result,0,w*h,reinterpret_cast<jint*>(out.data()));return result;
    }catch(...){fail(e,"Halide pipeline failed");return nullptr;}
}
