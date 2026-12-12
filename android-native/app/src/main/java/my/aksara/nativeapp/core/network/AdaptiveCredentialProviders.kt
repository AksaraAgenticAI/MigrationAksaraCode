package my.aksara.nativeapp.core.network

/** The credential-capable providers in the existing Adaptive Free Fallback route. */
internal object AdaptiveCredentialProviders {
    val ids=setOf("gemini","groq","workers_ai","openrouter","sealion","crowllm","nararouter")
    fun valid(provider:String,key:String,accountId:String=""):Boolean =
        provider in ids&&PersonalProviderCatalog.validKey(key)&&
            (if(provider=="workers_ai")accountId.matches(Regex("[a-fA-F0-9]{32}")) else accountId.isEmpty())
}
