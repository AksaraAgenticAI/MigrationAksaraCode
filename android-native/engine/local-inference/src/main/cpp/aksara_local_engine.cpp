#include "aksara_local_engine.h"
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <vector>

namespace aksara::local {
namespace {
constexpr int min_context = 512;
constexpr int max_context = 2048;
constexpr int max_prompt_bytes = 16384;
constexpr int max_output_bytes = 65536;
constexpr int max_tokens = 512;
std::once_flag backend_once;

bool aborted(void* data) {
    return static_cast<std::atomic_bool*>(data)->load(std::memory_order_relaxed);
}
bool loading(float, void* data) { return !aborted(data); }
Output fail(Status status) {
    Output out;
    out.status = status;
    return out;
}
}

Status Engine::load(const std::string& path, int context_tokens, int threads, std::atomic_bool& stop) {
    if (aborted(&stop)) return Status::cancelled;
    if (path.empty() || path.front() != '/' || path.find('\0') != std::string::npos ||
        context_tokens < min_context || context_tokens > max_context || threads < 1 || threads > 4)
        return Status::invalid_model;

    // Do not double-allocate two models during replacement. The caller validates
    // artifact provenance, SHA-256 and memory admission before reaching this boundary.
    unload();
    try {
        std::call_once(backend_once, [] { llama_backend_init(); });
        auto params = llama_model_default_params();
        params.n_gpu_layers = 0;
        // Keep the pinned backend's allocation policy; its public model parameters
        // do not expose mmap/mlock switches. Explicit unload remains authoritative.
        params.progress_callback = loading;
        params.progress_callback_user_data = &stop;
        Model next(llama_model_load_from_file(path.c_str(), params), llama_model_free);
        if (aborted(&stop)) return Status::cancelled;
        if (!next || llama_model_has_encoder(next.get()) || !llama_model_has_decoder(next.get()) ||
            !llama_model_get_vocab(next.get()) ||
            llama_model_n_ctx_train(next.get()) < context_tokens)
            return Status::invalid_model;
        model_ = std::move(next);
        context_tokens_ = context_tokens;
        threads_ = threads;
        return Status::ok;
    } catch (...) {
        return Status::runtime_error;
    }
}

Output Engine::generate(const std::string& prompt, int max_output_tokens, float temperature,
                        std::atomic_bool& stop, int threads,
                        const std::function<bool(const char*, size_t)>& on_piece, bool chat_template,
                        const std::function<void(Stage, int, int)>& on_progress) {
    if (aborted(&stop)) return fail(Status::cancelled);
    if (!model_) return fail(Status::model_not_loaded);
    if (prompt.empty() || prompt.size() > max_prompt_bytes || prompt.find('\0') != std::string::npos ||
        max_output_tokens < 1 || max_output_tokens > max_tokens ||
        !std::isfinite(temperature) || temperature < 0.f || temperature > 2.f)
        return fail(Status::invalid_request);
    try {
        if (on_progress) on_progress(Stage::tokenize, 0, 0);
        std::string formatted = prompt;
        if (chat_template) {
            const char* tmpl = llama_model_chat_template(model_.get(), nullptr);
            if (!tmpl || !*tmpl) return fail(Status::invalid_request);
            // The pinned llama_chat_apply_template supports a fixed set of formats,
            // not arbitrary Jinja. Gemma 4 canonical text-only, single-user-turn
            // formatting is explicitly supported here (no tools/system/vision).
            // The tokenizer adds BOS itself; don't inject a second BOS.
            char architecture[32]{};
            const int arch_length = llama_model_meta_val_str(model_.get(), "general.architecture",
                                                              architecture, sizeof(architecture));
            const std::string model_template(tmpl);
            if (arch_length == 6 && std::string(architecture) == "gemma4") {
                if (model_template.find("Google Gemma 4 Canonical Chat Template") == std::string::npos ||
                    model_template.find("<|turn>") == std::string::npos ||
                    model_template.find("<turn|>") == std::string::npos ||
                    !llama_vocab_get_add_bos(llama_model_get_vocab(model_.get())))
                    return fail(Status::invalid_request);
                const auto start = prompt.find_first_not_of(" \t\r\n");
                if (start == std::string::npos) return fail(Status::invalid_request);
                const auto end = prompt.find_last_not_of(" \t\r\n");
                formatted = "<|turn>user\n" + prompt.substr(start, end - start + 1) +
                            "<turn|>\n<|turn>model\n";
                if (formatted.size() > max_prompt_bytes) return fail(Status::invalid_request);
            } else {
                const llama_chat_message message{"user", prompt.c_str()};
                std::vector<char> buffer(max_prompt_bytes + 1);
                const int length = llama_chat_apply_template(tmpl, &message, 1, true, buffer.data(), static_cast<int32_t>(buffer.size()));
                if (length <= 0 || length > max_prompt_bytes) return fail(Status::invalid_request);
                formatted.assign(buffer.data(), static_cast<size_t>(length));
            }
        }
        const auto* vocab = llama_model_get_vocab(model_.get());
        std::vector<llama_token> tokens(static_cast<size_t>(context_tokens_));
        const int count = llama_tokenize(vocab, formatted.data(), static_cast<int32_t>(formatted.size()),
                                        tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
        if (count <= 0 || count > context_tokens_ - max_output_tokens)
            return fail(Status::invalid_request);
        if (aborted(&stop)) return fail(Status::cancelled);

        if (on_progress) on_progress(Stage::context, count, 0);
        // A new context per request: no implicit continuation or cross-session KV state.
        auto params = llama_context_default_params();
        params.n_ctx = static_cast<uint32_t>(context_tokens_);
        params.n_batch = static_cast<uint32_t>(std::min(context_tokens_, 128));
        params.n_ubatch = params.n_batch;
        const int actual_threads = threads == 0 ? threads_ : std::min(threads, threads_);
        if (actual_threads < 1 || actual_threads > 4) return fail(Status::invalid_request);
        params.n_threads = actual_threads;
        params.n_threads_batch = actual_threads;
        params.offload_kqv = false;
        params.op_offload = false;
        params.abort_callback = aborted;
        params.abort_callback_data = &stop;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(
            llama_init_from_model(model_.get(), params), llama_free);
        if (aborted(&stop)) return fail(Status::cancelled);
        if (!ctx || llama_n_ctx(ctx.get()) < static_cast<uint32_t>(count + max_output_tokens))
            return fail(Status::runtime_error);
        const auto batch_size = std::min<int>(128, static_cast<int>(llama_n_batch(ctx.get())));
        if (batch_size < 1) return fail(Status::runtime_error);
        if (on_progress) on_progress(Stage::prefill, count, 0);
        for (int pos = 0; pos < count; pos += batch_size) {
            if (aborted(&stop)) return fail(Status::cancelled);
            const auto batch = llama_batch_get_one(tokens.data() + pos, std::min(batch_size, count - pos));
            if (llama_decode(ctx.get(), batch) != 0)
                return fail(aborted(&stop) ? Status::cancelled : Status::runtime_error);
            if (on_progress) on_progress(Stage::prefill, count, std::min(pos + batch_size, count));
        }
        if (on_progress) on_progress(Stage::decode, count, 0);
        using Sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>;
        Sampler sampler(temperature == 0.f ? llama_sampler_init_greedy()
            : llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        if (!sampler) return fail(Status::runtime_error);
        if (temperature > 0.f) {
            auto* temp = llama_sampler_init_temp(temperature);
            auto* dist = llama_sampler_init_dist(LLAMA_DEFAULT_SEED);
            if (!temp || !dist) {
                if (temp) llama_sampler_free(temp);
                if (dist) llama_sampler_free(dist);
                return fail(Status::runtime_error);
            }
            llama_sampler_chain_add(sampler.get(), temp);
            llama_sampler_chain_add(sampler.get(), dist);
        }

        Output out;
        out.prompt_tokens = count;
        std::vector<char> piece(256);
        for (int i = 0; i < max_output_tokens; ++i) {
            if (aborted(&stop)) return fail(Status::cancelled);
            llama_token token = llama_sampler_sample(sampler.get(), ctx.get(), -1);
            if (token < 0) return fail(Status::runtime_error);
            if (llama_vocab_is_eog(vocab, token)) break;
            int size = llama_token_to_piece(vocab, token, piece.data(), static_cast<int32_t>(piece.size()), 0, false);
            if (size < 0) {
                if (size < -max_output_bytes) return fail(Status::runtime_error);
                piece.resize(static_cast<size_t>(-size));
                size = llama_token_to_piece(vocab, token, piece.data(), static_cast<int32_t>(piece.size()), 0, false);
            }
            if (size < 0 || static_cast<size_t>(size) > piece.size() ||
                out.text.size() + static_cast<size_t>(size) > max_output_bytes)
                return fail(Status::runtime_error);
            out.text.append(piece.data(), static_cast<size_t>(size));
            ++out.generated_tokens;
            if (on_progress) on_progress(Stage::decode, count, out.generated_tokens);
            if (size > 0 && on_piece && !on_piece(piece.data(), static_cast<size_t>(size)))
                return fail(Status::cancelled);
            if (i + 1 < max_output_tokens &&
                llama_decode(ctx.get(), llama_batch_get_one(&token, 1)) != 0)
                return fail(aborted(&stop) ? Status::cancelled : Status::runtime_error);
        }
        if (aborted(&stop)) return fail(Status::cancelled);
        out.status = Status::ok;
        return out;
    } catch (...) {
        return fail(Status::runtime_error);
    }
}

void Engine::unload() noexcept {
    model_.reset();
    context_tokens_ = 0;
    threads_ = 0;
}
}
