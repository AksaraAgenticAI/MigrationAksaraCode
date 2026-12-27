package my.aksara.nativeapp.core.linux

/** Credential transfer. Never passed in command arguments, preferences, prompts or history.
 * OpenCode receives it in the environment of its own standalone process. */
internal class CortexAgentCredential(val variable:String,private val secret:String) {
    init {
        require(CortexAgentProviders.isCredentialVariable(variable))
        require(secret.matches(Regex("[A-Za-z0-9._~+/=:-]{8,2048}")))
    }
    fun applyTo(env:MutableMap<String,String>){env[variable]=secret;env["AKSARA_NATIVE_PROVIDER_ENV"]="1"}
    fun redact(value:String):String=value.replace(secret,"<redacted>")
    override fun toString()="[Session credential]"
}
/**
 * The providers a personal key can be saved for: the engine's own id, the variable it reads the key from and the address
 * that lists its models. Each was seen to route with only that variable set in the pinned OpenCode; any other provider
 * is set up in the engine's own wizard.
 */
internal data class CortexKeyProvider(val id:String,val name:String,val variable:String,val endpoint:String,val defaultModel:String="")
internal object CortexAgentProviders {
    val all=listOf(
        CortexKeyProvider("openrouter","OpenRouter","OPENROUTER_API_KEY","https://openrouter.ai/api/v1","openrouter/openrouter/free"),
        CortexKeyProvider("anthropic","Anthropic Claude","ANTHROPIC_API_KEY","https://api.anthropic.com/v1","anthropic/claude-sonnet-4-6"),
        CortexKeyProvider("openai","OpenAI","OPENAI_API_KEY","https://api.openai.com/v1"),
        CortexKeyProvider("google","Google Gemini","GOOGLE_GENERATIVE_AI_API_KEY","https://generativelanguage.googleapis.com/v1beta/openai"),
        CortexKeyProvider("mistral","Mistral AI","MISTRAL_API_KEY","https://api.mistral.ai/v1"))
    fun of(id:String):CortexKeyProvider?=all.firstOrNull{it.id==id}
    fun ids(slot:CortexSlot):List<String> = if(slot==CortexSlot.OPENCODE)all.map{it.id} else emptyList()
    fun variable(slot:CortexSlot,provider:String):String? = if(slot==CortexSlot.OPENCODE)of(provider)?.variable else null
    fun defaultModel(slot:CortexSlot,provider:String):String = if(slot==CortexSlot.OPENCODE)of(provider)?.defaultModel.orEmpty() else ""
    fun isCredentialVariable(variable:String):Boolean = all.any{it.variable==variable}
}
