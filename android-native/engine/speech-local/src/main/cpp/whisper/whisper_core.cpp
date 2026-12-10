#include "whisper_core.h"
#include "whisper.h"
#include <memory>
#include <stdexcept>
#include <algorithm>
std::string aksara_whisper_transcribe(const char* model,const float* pcm,size_t samples,const char* language,int threads,const std::function<bool()>& cancelled){
    if(!model||!pcm||!language||samples<1600||samples>16000*60||threads<1||threads>4||cancelled()) throw std::runtime_error("Invalid or cancelled speech request");
    auto cp=whisper_context_default_params();
    cp.use_gpu=false;
    std::unique_ptr<whisper_context,decltype(&whisper_free)> context(whisper_init_from_file_with_params(model,cp),whisper_free);
    if(!context||cancelled())throw std::runtime_error("Model unavailable or cancelled");
    auto p=whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads=threads;p.language=language;p.translate=false;p.no_context=true;
    p.print_progress=false;p.print_realtime=false;p.print_timestamps=false;p.print_special=false;
    p.abort_callback=[](void* data)->bool{return (*static_cast<const std::function<bool()>*>(data))();};
    p.abort_callback_user_data=const_cast<void*>(static_cast<const void*>(&cancelled));
    if(whisper_full(context.get(),p,pcm,static_cast<int>(samples))!=0||cancelled())throw std::runtime_error("Speech inference failed or cancelled");
    std::string out;
    for(int i=0;i<whisper_full_n_segments(context.get());i++){
        const char* segment=whisper_full_get_segment_text(context.get(),i);
        if(segment)out+=segment;
        if(out.size()>80000)throw std::runtime_error("Transcript exceeds limit");
    }
    return out;
}
