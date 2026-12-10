#include "whisper_core.h"
#include <fstream>
#include <iostream>
#include <vector>
#include <cstdint>
#include <chrono>
#include <algorithm>
int main(int argc,char** argv){
    if(argc!=4)return 2;
    std::ifstream input(argv[2],std::ios::binary);
    std::vector<float> pcm;
    int16_t sample;
    while(input.read(reinterpret_cast<char*>(&sample),sizeof(sample))){
        if(pcm.size()>=16000*60)return 3;
        pcm.push_back(sample/32768.0f);
    }
    try{
        auto start=std::chrono::steady_clock::now();
        auto text=aksara_whisper_transcribe(argv[1],pcm.data(),pcm.size(),argv[3],2,[]{return false;});
        if(text.empty())return 4;
        std::cout<<text<<std::endl;
        std::cerr<<"elapsed_ms="<<std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now()-start).count()<<std::endl;
        // A second request cancelled before model loading must not produce text.
        try{aksara_whisper_transcribe(argv[1],pcm.data(),pcm.size(),argv[3],2,[]{return true;});return 5;}
        catch(const std::exception&){}
    }catch(const std::exception& e){std::cerr<<e.what()<<std::endl;return 6;}
    return 0;
}
