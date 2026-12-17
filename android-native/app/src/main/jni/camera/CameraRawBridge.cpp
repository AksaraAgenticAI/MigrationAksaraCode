#include <jni.h>
#include <libraw/libraw.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <limits>
#include <stdexcept>
#include <vector>

namespace {
void fail(JNIEnv* env, const char* message) {
    if (!env->ExceptionCheck()) {
        jclass cls = env->FindClass("java/lang/IllegalStateException");
        if (cls) env->ThrowNew(cls, message);
    }
}
void check(int code) {
    if (code != LIBRAW_SUCCESS) throw std::runtime_error(libraw_strerror(code));
}
}

extern "C" JNIEXPORT jintArray JNICALL
Java_my_aksara_nativeapp_feature_chat_CameraRawDeveloper_decodeNative(
    JNIEnv* env, jobject, jstring path, jfloat ev, jboolean cameraWb, jlong workingBytes, jlong javaBytes) {
    if (!path || workingBytes <= 0 || javaBytes <= 0 || !std::isfinite(ev) || ev < -2.0f || ev > 2.0f) {
        fail(env,"Invalid RAW parameters"); return nullptr;
    }
    try {
        LibRaw processor;
        const char* filename = env->GetStringUTFChars(path,nullptr);
        if (!filename) return nullptr;
        int opened;
        try { opened = processor.open_file(filename); }
        catch (...) { env->ReleaseStringUTFChars(path,filename); throw; }
        env->ReleaseStringUTFChars(path,filename);
        check(opened);
        const auto& sizes = processor.imgdata.sizes;
        uint64_t rawPixels = uint64_t(sizes.raw_width)*sizes.raw_height;
        // Full-size unpack, demosaic, RGB output, JNI array and bitmap may coexist.
        // Reject based on the measured working set, not a fixed sensor megapixel class.
        constexpr uint64_t reserve = 64ULL*1024*1024;
        if (!rawPixels || rawPixels > (uint64_t(std::numeric_limits<jsize>::max())-2)/4 ||
            rawPixels*64 + reserve > uint64_t(workingBytes) ||
            (rawPixels+2)*4 > uint64_t(javaBytes))
            throw std::runtime_error("Insufficient memory for full-resolution RAW");
        auto& params = processor.imgdata.params;
        params.half_size = 0;
        params.output_bps = 8;
        params.output_color = 1;
        params.use_camera_wb = cameraWb ? 1 : 0;
        params.use_auto_wb = cameraWb ? 0 : 1;
        params.no_auto_bright = 1;
        params.exp_correc = 1;
        params.exp_shift = std::pow(2.0f, ev);
        check(processor.unpack());
        check(processor.dcraw_process());
        int err = 0;
        auto clear = [](libraw_processed_image_t* p) { if (p) LibRaw::dcraw_clear_mem(p); };
        std::unique_ptr<libraw_processed_image_t,decltype(clear)> image(processor.dcraw_make_mem_image(&err),clear);
        check(err);
        if (!image || image->type != LIBRAW_IMAGE_BITMAP || image->bits != 8 || image->colors != 3)
            throw std::runtime_error("Unsupported developed RAW output");
        uint64_t count = uint64_t(image->width)*image->height;
        if (!count || count > (uint64_t(std::numeric_limits<jsize>::max())-2)/4 ||
            count*64 + reserve > uint64_t(workingBytes) ||
            (count+2)*4 > uint64_t(javaBytes) || image->data_size < count*3)
            throw std::runtime_error("Developed RAW exceeds available memory or array bounds");
        jintArray result = env->NewIntArray(static_cast<jsize>(count+2));
        if (!result) return nullptr;
        const jint header[] = {image->width,image->height};
        env->SetIntArrayRegion(result,0,2,header);
        std::vector<jint> row(image->width);
        for (unsigned y=0; y<image->height; ++y) {
            const auto* src = image->data + uint64_t(y)*image->width*3;
            for (unsigned x=0; x<image->width; ++x)
                row[x] = static_cast<jint>(0xff000000u | uint32_t(src[x*3])<<16 | uint32_t(src[x*3+1])<<8 | uint32_t(src[x*3+2]));
            env->SetIntArrayRegion(result,2+y*image->width,image->width,row.data());
            if (env->ExceptionCheck()) return nullptr;
        }
        return result;
    } catch (const std::exception& e) { fail(env,e.what()); }
      catch (...) { fail(env,"RAW development failed"); }
    return nullptr;
}
