package my.aksara.nativeapp.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Validate before replacing active routing. Failure/cancellation leaves the prior snapshot intact.
 * The injected probe keeps this transition deterministic in offline tests. */
internal object ChatGptPlanTransition {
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