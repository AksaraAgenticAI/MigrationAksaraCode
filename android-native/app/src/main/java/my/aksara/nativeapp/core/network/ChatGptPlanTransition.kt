package my.aksara.nativeapp.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Validate before replacing active routing. Failure/cancellation leaves the prior snapshot intact.
 * The injected probe keeps this transition deterministic in offline tests. */
internal object ChatGptPlanTransition {
    /** Model preference is durable independently of successful inference.
     * Changing it never activates an unverified model or bypasses an account pause. */
    fun select(before:ChatGptPlanVault.Snapshot,candidate:ChatGptPlanTrial.Session,model:String):ChatGptPlanVault.Snapshot {
        require(before.selected==candidate.clientId&&candidate.permitted&&candidate.hasCredentials()&&candidate.models.any{it.slug==model})
        if(before.model==model)return before
        return before.replace(candidate,model,false,before.blocked.ifBlank{"Model not verified"})
    }
    /** Catalog refresh never spends inference quota or silently changes a selected model. */
    fun refresh(before:ChatGptPlanVault.Snapshot,candidate:ChatGptPlanTrial.Session):ChatGptPlanVault.Snapshot {
        require(before.selected==candidate.clientId)
        val exists=before.model.isNotBlank()&&candidate.models.any{it.slug==before.model}
        val retain=before.enabled&&exists&&candidate.permitted&&candidate.hasCredentials()
        val reason=when {
            !candidate.permitted->"Plan usage disabled"
            before.model.isNotBlank()&&!exists->"Selected model unavailable"
            before.blocked=="Selected model unavailable"->"Model not verified"
            else->before.blocked
        }
        return before.replace(candidate,before.model,retain,reason)
    }

    suspend fun validate(
        before:ChatGptPlanVault.Snapshot,candidate:ChatGptPlanTrial.Session,model:String,
        probe:suspend (ChatGptPlanTrial.Session,String)->Unit
    ):ChatGptPlanVault.Snapshot{
        require(candidate.permitted&&candidate.hasCredentials()&&candidate.models.any{it.slug==model})
        currentCoroutineContext().ensureActive()
        probe(candidate,model)
        currentCoroutineContext().ensureActive()
        return before.replace(candidate,model,true,"")
    }
}