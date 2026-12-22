package my.aksara.nativeapp.feature.chat

/** Provider metadata, never inferred from host, a model name or the most recent message. */
data class ProviderVisual(val id: String, val name: String, val icon: String)
object ProviderIdentity {
    private val providers = mapOf(
        "gemini" to ProviderVisual("gemini", "Gemini", "gemini"),
        "groq" to ProviderVisual("groq", "Groq", "groq"),
        "workers_ai" to ProviderVisual("workers_ai", "Cloud Flare", "workers_ai"),
        "openrouter" to ProviderVisual("openrouter", "Open Router", "openrouter"),
        "sealion" to ProviderVisual("sealion", "SEA Lion", "sealion"),
        "crowllm" to ProviderVisual("crowllm", "Crow LLM", "crowllm"),
        "apisfreellm" to ProviderVisual("apisfreellm", "ApisFree LLM", "apisfreellm"),
        "nararouter" to ProviderVisual("nararouter", "Nara Router", "nararouter"),
        "kilo" to ProviderVisual("kilo", "Kilo", "kilo"),
        "ai_horde" to ProviderVisual("ai_horde", "Horde", "ai_horde"),
        "llmfaucet" to ProviderVisual("llmfaucet", "Faucet LLM", "llmfaucet"),
        "ovhcloud" to ProviderVisual("ovhcloud", "OVH Cloud", "ovhcloud"),
        "blockrun" to ProviderVisual("blockrun", "Block Run", "blockrun"),
        "aksara_local" to ProviderVisual("aksara_local", "Aksara Local", "aksara"),
        "chatgpt_plan" to ProviderVisual("chatgpt_plan","ChatGPT (Codex)","chatgpt"),
        "byok_openai" to ProviderVisual("byok_openai", "OpenAI (BYOK)", "chatgpt"),
        "byok_anthropic" to ProviderVisual("byok_anthropic", "Claude (BYOK)", "claude"),
        "byok_gemini" to ProviderVisual("byok_gemini", "Gemini (BYOK)", "gemini"),
        "byok_deepseek" to ProviderVisual("byok_deepseek", "DeepSeek (BYOK)", "deepseek"),
        "byok_openrouter" to ProviderVisual("byok_openrouter", "OpenRouter (BYOK)", "openrouter"),
        "byok_groq" to ProviderVisual("byok_groq", "Groq (BYOK)", "groq"),
        "byok_mistral" to ProviderVisual("byok_mistral", "Mistral AI (BYOK)", "mistral")
    )
    fun normalize(value: String?): String? {
        val id = value?.trim()?.lowercase(java.util.Locale.ROOT)?.take(64)
        return id?.takeIf { it in providers }
    }
    fun of(value: String?): ProviderVisual? = providers[normalize(value)]
    /** Only map a recorded identifier. Unknown or missing provenance must remain unverified. */
    fun displayName(value: String?): String? = of(value)?.name
}
