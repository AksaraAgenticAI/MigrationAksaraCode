#pragma once
#include <string>
#include <cstddef>
#include <functional>
std::string aksara_whisper_transcribe(const char* model, const float* pcm, size_t samples, const char* language, int threads, const std::function<bool()>& cancelled);
