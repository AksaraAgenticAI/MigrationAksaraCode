package my.aksara.nativeapp.core.network

/** The credential-capable providers in the existing Adaptive Free Fallback route. */
internal object AdaptiveCredentialProviders {
    // Chat candidates the Native Gateway serves for Android, in the existing compatibility order.
    // Public endpoints (APIsFreeLLM included) are asked by the device itself: see PublicProviderCatalog.
    val chatIds:Set<String> = AdaptiveProviders.all.filter{it.access==AdaptiveProviders.Access.API_KEY}.sortedBy{it.gatewayOrder}.mapTo(LinkedHashSet()){it.id}
    val ids=chatIds
    /** A task saved while the gateway still served APIsFreeLLM keeps its recorded model and can resume. */
    val taskRouteIds=chatIds+"apisfreellm"
    fun valid(provider:String,key:String,accountId:String=""):Boolean =
        provider in ids&&PersonalProviderCatalog.validKey(key)&&
            (if(provider=="workers_ai")accountId.matches(Regex("[a-fA-F0-9]{32}")) else accountId.isEmpty())
}
