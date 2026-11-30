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
    fun isCredentialVariable(variable:String):Boolean = variable in openCodeCredentials.values
}
