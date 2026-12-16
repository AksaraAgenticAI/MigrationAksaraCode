package my.aksara.nativeapp.core.network

/** The credential-capable providers in the existing Adaptive Free Fallback route. */
internal object AdaptiveCredentialProviders {
    // All registered chat candidates, in the existing compatibility order.
    // APIsFreeLLM has a gateway-owned route, not a personal credential adapter.
    val chatIds=setOf("gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter")
    val ids=chatIds-"apisfreellm"
    fun valid(provider:String,key:String,accountId:String=""):Boolean =
        provider in ids&&PersonalProviderCatalog.validKey(key)&&
            (if(provider=="workers_ai")accountId.matches(Regex("[a-fA-F0-9]{32}")) else accountId.isEmpty())
}
