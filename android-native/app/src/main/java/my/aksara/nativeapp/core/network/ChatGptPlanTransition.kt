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

    /** A new account can be staged without silently replacing the active route.
     * Reauthorization preserves the selected model preference, never its activation. */
    fun authorized(before:ChatGptPlanVault.Snapshot,candidate:ChatGptPlanTrial.Session,selectAccount:Boolean):ChatGptPlanVault.Snapshot {
        if(!selectAccount&&before.active!=null&&before.selected!=candidate.clientId)return before.stage(candidate)
        val preferred=before.model.takeIf{before.selected==candidate.clientId}.orEmpty()
        val reason=when {
            !candidate.permitted->"Plan usage disabled"
            preferred.isNotBlank()||before.enabled||before.blocked.isNotBlank()->"Model not verified"
            else->""
        }
        return before.replace(candidate,preferred,false,reason)
    }
    fun authorizationCatalogue(before:ChatGptPlanVault.Snapshot,candidate:ChatGptPlanTrial.Session):ChatGptPlanVault.Snapshot =
        if(before.selected==candidate.clientId)refresh(before,candidate) else before.stage(candidate)

    fun terminalRefresh(before:ChatGptPlanVault.Snapshot):ChatGptPlanVault.Snapshot {
        val active=requireNotNull(before.active)
        return before.replace(active.signedOut(),before.model,false,
            if(before.enabled||before.blocked.isNotBlank()||before.model.isNotBlank())"Sign in again" else "")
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