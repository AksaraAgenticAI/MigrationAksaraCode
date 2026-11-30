package my.aksara.nativeapp.core.linux

/** Credential transfer. Never passed in command arguments, preferences, prompts or history.
 * OpenCode uses a standalone process; Hermes uses its own official profile secret store. */
internal class CortexAgentCredential(val variable:String,private val secret:String) {
    init {
        require(CortexAgentProviders.isCredentialVariable(variable))
        require(secret.matches(Regex("[A-Za-z0-9._~+/=:-]{8,2048}")))
    }
    fun applyTo(env:MutableMap<String,String>){env[variable]=secret;env["AKSARA_NATIVE_PROVIDER_ENV"]="1"}
    fun redact(value:String):String=value.replace(secret,"<redacted>")
    fun writeHermesPayload(stream:java.io.OutputStream,provider:String,model:String){
        stream.write(org.json.JSONObject().put("variable",variable).put("key",secret).put("provider",provider).put("model",model).toString().toByteArray(Charsets.UTF_8))
    }
    override fun toString()="[Session credential]"
}
internal object CortexAgentProviders {
    // Presets selected from the Hermes pinned catalog; account availability is verified separately.
    private data class Preset(val variable:String,val model:String)
    private val hermes=linkedMapOf(
        "openrouter" to Preset("OPENROUTER_API_KEY","openrouter/free"),
        "nvidia" to Preset("NVIDIA_API_KEY","nvidia/nemotron-3-super-120b-a12b"),
        "gemini" to Preset("GOOGLE_API_KEY","gemini-3.8-flash"),
        "anthropic" to Preset("ANTHROPIC_API_KEY","claude-sonnet-4-6"),
        "openai-api" to Preset("OPENAI_API_KEY","gpt-5.4-mini"),
        "deepseek" to Preset("DEEPSEEK_API_KEY","deepseek-flash"),
        "zai" to Preset("GLM_API_KEY","glm-5.3-flash"),
        "xai" to Preset("XAI_API_KEY","grok-4.6"),
        "kimi-coding" to Preset("KIMI_API_KEY","kimi-k2.7-code"),
        "kimi-coding-cn" to Preset("KIMI_CN_API_KEY","kimi-k2.7-code"),
        "minimax" to Preset("MINIMAX_API_KEY","MiniMax-M2.7"),
        "minimax-cn" to Preset("MINIMAX_CN_API_KEY","MiniMax-M2.7"),
        "alibaba" to Preset("DASHSCOPE_API_KEY","qwen3.6-flash"),
        "alibaba-coding-plan" to Preset("ALIBABA_CODING_PLAN_API_KEY","qwen3.7-plus"),
        "stepfun" to Preset("STEPFUN_API_KEY","step-3.7-flash"),
        "arcee" to Preset("ARCEEAI_API_KEY","trinity-mini"),
        "gmi" to Preset("GMI_API_KEY","google/gemini-3.1-flash-lite-preview"),
        "xiaomi" to Preset("XIAOMI_API_KEY","mimo-v2.6-flash"),
        "tencent-tokenhub" to Preset("TOKENHUB_API_KEY","hy3"),
        "tencent-tokenplan" to Preset("TOKENPLAN_API_KEY","hy3"),
        "huggingface" to Preset("HF_TOKEN","Qwen/Qwen3.5-35B-A3B"),
        "ai-gateway" to Preset("AI_GATEWAY_API_KEY","moonshotai/kimi-k2.6"),
        "opencode-zen" to Preset("OPENCODE_ZEN_API_KEY","big-pickle"),
        "opencode-go" to Preset("OPENCODE_GO_API_KEY","kimi-k2.6"),
        "kilocode" to Preset("KILOCODE_API_KEY","anthropic/claude-sonnet-4.6"),
        "fireworks" to Preset("FIREWORKS_API_KEY","accounts/fireworks/models/glm-5p2"),
        "novita" to Preset("NOVITA_API_KEY","moonshotai/kimi-k2.5"),
        "ollama-cloud" to Preset("OLLAMA_API_KEY","nemotron-3-nano:30b")
    )
    fun ids(slot:CortexSlot):List<String> = when(slot){
        CortexSlot.OPENCODE->listOf("openrouter","anthropic")
        CortexSlot.HERMES->hermes.keys.toList()
        else->emptyList()
    }
    fun variable(slot:CortexSlot,provider:String):String? =
        if(provider in ids(slot))hermes[provider]?.variable else null
    fun defaultModel(slot:CortexSlot,provider:String):String =
        when(slot){
            CortexSlot.HERMES->hermes[provider]?.model.orEmpty()
            CortexSlot.OPENCODE->when(provider){
                "openrouter"->"openrouter/openrouter/free"
                "anthropic"->"anthropic/claude-sonnet-4-6"
                else->""
            }
            else->""
        }
    fun isCredentialVariable(variable:String):Boolean = hermes.values.any{it.variable==variable}
}
