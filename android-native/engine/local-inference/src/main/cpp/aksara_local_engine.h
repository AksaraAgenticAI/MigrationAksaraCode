#pragma once
#include <llama.h>
#include <atomic>
#include <functional>
#include <memory>
#include <string>

namespace aksara::local {
enum class Status { ok, invalid_model, model_not_loaded, invalid_request, cancelled, runtime_error };
enum class Stage { tokenize, context, prefill, decode };

struct Output {
    Status status = Status::runtime_error;
    std::string text;
    int prompt_tokens = 0;
    int generated_tokens = 0;
};

// One owner serializes load, generate and unload. Only the caller's atomic stop
// flag may change concurrently. No network, downloads, prompt logging or KV reuse.
class Engine final {
public:
    Engine() = default;
    ~Engine() = default;
    Engine(const Engine&) = delete;
    Engine& operator=(const Engine&) = delete;

    Status load(const std::string& path, int context_tokens, int threads, std::atomic_bool& stop);
    Output generate(const std::string& formatted_prompt, int max_output_tokens,
                    float temperature, std::atomic_bool& stop, int threads = 0,
                    const std::function<bool(const char*, size_t)>& on_piece = {}, bool chat_template = false,
                    const std::function<void(Stage, int, int)>& on_progress = {});
    void unload() noexcept;

private:
    using Model = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
    Model model_{nullptr, llama_model_free};
    int context_tokens_ = 0;
    int threads_ = 0;
};
}
