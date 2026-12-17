#include "aksara_local_engine.h"
#include <cstdio>
#include <string>
#include <iostream>
#include <chrono>
using aksara::local::Engine;
using aksara::local::Status;

int main(int argc, char** argv) {
    // Synthetic memory quality evaluation only. No application or JNI changes.
    // Model bytes are verified by the calling evaluator before this mode runs.
    if (argc == 3 && (std::string(argv[1]) == "--memory-eval" ||
                      std::string(argv[1]) == "--memory-eval-qwen-nonthinking")) {
        const bool nonthinking = std::string(argv[1]) == "--memory-eval-qwen-nonthinking";
        Engine model;
        std::atomic_bool stop{false};
        using Clock = std::chrono::steady_clock;
        const auto start = Clock::now();
        const auto status = model.load(argv[2], 2048, 2, stop);
        const auto load_ms = std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-start).count();
        std::cout << "MEMORY_LOAD\t" << static_cast<int>(status) << '\t' << load_ms << std::endl;
        if (status != Status::ok) return 17;
        std::string prompt;
        while (std::getline(std::cin, prompt)) {
            const auto begin = Clock::now();
            // Evaluation only, for the pinned Qwen3.5 control. Reproduce the
            // single-user non-thinking form of its upstream Jinja template.
            // No arbitrary user input or production routing uses this mode.
            const auto formatted = nonthinking
                ? "<|im_start|>user\n" + prompt + "<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
                : prompt;
            const auto out = model.generate(formatted, 128, 0.f, stop, 2, {}, !nonthinking);
            const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now()-begin).count();
            std::cout << "MEMORY_CASE\t" << static_cast<int>(out.status) << '\t'
                      << out.prompt_tokens << '\t' << out.generated_tokens << '\t' << elapsed << '\t';
            static const char hex[] = "0123456789abcdef";
            for (unsigned char c : out.text) std::cout << hex[c >> 4] << hex[c & 15];
            std::cout << std::endl;
        }
        model.unload();
        return 0;
    }
    Engine engine;
    std::atomic_bool stop{false};
    if (engine.generate("hello", 16, 0.f, stop).status != Status::model_not_loaded) return 1;
    if (engine.load("relative.gguf", 512, 2, stop) != Status::invalid_model) return 2;
    if (engine.load("/nonexistent/aksara-fixture.gguf", 512, 2, stop) != Status::invalid_model) return 3;
    if (engine.load("/nonexistent/aksara-fixture.gguf", 4096, 2, stop) != Status::invalid_model) return 4;
    stop.store(true);
    if (engine.load("/nonexistent/aksara-fixture.gguf", 512, 2, stop) != Status::cancelled) return 5;
    if (engine.generate("hello", 16, 0.f, stop).status != Status::cancelled) return 6;
    stop.store(false);
    engine.unload();
    if (engine.generate("hello", 16, 0.f, stop).status != Status::model_not_loaded) return 7;
    std::puts("Native lifecycle/invalid input smoke passed; no weights used.");
    if (argc == 1) return 0;
    // Explicit owner-supplied and externally verified GGUF plus user prompt.
    // This optional test is not run by the default weight-free CI job.
    if (argc != 3) return 8;
    if (engine.load(argv[1], 512, 2, stop) != Status::ok) return 9;
    if (engine.generate(argv[2], 513, 0.f, stop).status != Status::invalid_request) return 10;
    for (int i = 0; i < 2; ++i) {
        std::string streamed;
        bool context_seen = false, prefill_complete = false, decoding_seen = false;
        int reported_prompt = 0, reported_output = 0;
        auto out = engine.generate(argv[2], 32, 0.f, stop, 2,
            [&](const char* bytes, size_t count) {
                streamed.append(bytes, count);
                return true;
            }, true, [&](aksara::local::Stage stage, int input, int processed) {
                if (stage == aksara::local::Stage::context) { context_seen = true; reported_prompt = input; }
                if (stage == aksara::local::Stage::prefill && input > 0 && input == processed) prefill_complete = true;
                if (stage == aksara::local::Stage::decode) { decoding_seen = true; reported_output = processed; }
            });
        if (!context_seen || !prefill_complete || !decoding_seen ||
            reported_prompt != out.prompt_tokens || reported_output != out.generated_tokens) return 18;
        if (out.status != Status::ok || out.prompt_tokens <= 0 || out.generated_tokens <= 0 ||
            out.generated_tokens > 32 || out.text.empty() || streamed != out.text) {
            std::fprintf(stderr, "Inference contract failed: status=%d prompt=%d generated=%d bytes=%zu stream_bytes=%zu\n",
                         static_cast<int>(out.status), out.prompt_tokens, out.generated_tokens,
                         out.text.size(), streamed.size());
            return 11;
        }
        std::printf("Real inference pass %d: prompt=%d generated=%d bytes=%zu\n",
                    i + 1, out.prompt_tokens, out.generated_tokens, out.text.size());
    }
    int pieces = 0;
    auto cancelled = engine.generate(argv[2], 32, 0.f, stop, 2,
        [&](const char*, size_t) { ++pieces; return false; }, true);
    if (pieces != 1 || cancelled.status != Status::cancelled) return 13;
    auto recovered = engine.generate(argv[2], 32, 0.f, stop, 2, {}, true);
    if (recovered.status != Status::ok || recovered.generated_tokens <= 0) return 14;
    engine.unload();
    if (engine.generate(argv[2], 16, 0.f, stop).status != Status::model_not_loaded) return 12;
    if (engine.load(argv[1], 512, 2, stop) != Status::ok) return 15;
    auto reloaded = engine.generate(argv[2], 16, 0.f, stop, 2, {}, true);
    if (reloaded.status != Status::ok || reloaded.generated_tokens <= 0) return 16;
    std::puts("Real model callback cancellation, recovery and reload passed.");
    engine.unload();
    return 0;
}
