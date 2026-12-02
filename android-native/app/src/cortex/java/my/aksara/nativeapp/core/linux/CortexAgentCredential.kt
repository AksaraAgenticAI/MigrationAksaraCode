package my.aksara.nativeapp.core.linux

/** Credential transfer. Never passed in command arguments, preferences, prompts or history.
 * OpenCode uses a standalone process; Hermes never uses a personal provider credential. */
internal class CortexAgentCredential(val variable:String,private val secret:String) {
    init {
        require(CortexAgentProviders.isCredentialVariable(variable))
        require(secret.matches(Regex("[A-Za-z0-9._~+/=:-]{8,2048}")))
    }
    fun applyTo(env:MutableMap<String,String>){env[variable]=secret;env["AKSARA_NATIVE_PROVIDER_ENV"]="1"}
    fun applyHermes(env:MutableMap<String,String>,provider:String,model:String){env["AKSARA_BYOK_KEY"]=secret;env["AKSARA_BYOK_PROVIDER"]=provider;env["AKSARA_BYOK_MODEL"]=model}
    fun redact(value:String):String=value.replace(secret,"<redacted>")
    override fun toString()="[Session credential]"
}
internal object CortexAgentProviders {
    private val openCodeCredentials=mapOf("openrouter" to "OPENROUTER_API_KEY","anthropic" to "ANTHROPIC_API_KEY")
    fun ids(slot:CortexSlot):List<String> = when(slot){
        CortexSlot.OPENCODE->listOf("openrouter","anthropic")
        CortexSlot.HERMES->emptyList()
        else->emptyList()
    }
    fun variable(slot:CortexSlot,provider:String):String? =
        if(slot==CortexSlot.OPENCODE)openCodeCredentials[provider] else null
    fun defaultModel(slot:CortexSlot,provider:String):String =
        when(slot){
            CortexSlot.HERMES->"aksara-auto-free"
            CortexSlot.OPENCODE->when(provider){
                "openrouter"->"openrouter/openrouter/free"
                "anthropic"->"anthropic/claude-sonnet-4-6"
                else->""
            }
            else->""
        }
    fun isCredentialVariable(variable:String):Boolean = variable in openCodeCredentials.values || variable=="OPENAI_API_KEY"
}
