#include "aksara_local_engine.h"
#include <cstdio>
#include <string>
using aksara::local::Engine;
using aksara::local::Status;

int main(int argc, char** argv) {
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
        auto out = engine.generate(argv[2], 32, 0.f, stop, 2,
            [&](const char* bytes, size_t count) {
                streamed.append(bytes, count);
                return true;
            }, true);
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
