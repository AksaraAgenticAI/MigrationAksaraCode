package my.aksara.nativeapp.core.linux

/** Session-only credential. Never passed in command arguments, preferences, prompts or history. */
internal class CortexAgentCredential(val variable:String,private val secret:String) {
    init {
        require(variable in setOf("OPENROUTER_API_KEY","ANTHROPIC_API_KEY","NVIDIA_API_KEY"))
        require(secret.matches(Regex("[A-Za-z0-9._~+/=:-]{8,2048}")))
    }
    fun applyTo(env:MutableMap<String,String>){env[variable]=secret;env["AKSARA_NATIVE_PROVIDER_ENV"]="1"}
    fun redact(value:String):String=value.replace(secret,"<redacted>")
    override fun toString()="[Session credential]"
}
internal object CortexAgentProviders {
    fun ids(slot:CortexSlot):List<String> = when(slot){
        CortexSlot.OPENCODE->listOf("openrouter","anthropic")
        CortexSlot.HERMES->listOf("nvidia","openrouter","anthropic")
        else->emptyList()
    }
    fun variable(slot:CortexSlot,provider:String):String? {
        if(provider !in ids(slot))return null
        return when(provider){"openrouter"->"OPENROUTER_API_KEY";"anthropic"->"ANTHROPIC_API_KEY";"nvidia"->"NVIDIA_API_KEY";else->null}
    }
}
