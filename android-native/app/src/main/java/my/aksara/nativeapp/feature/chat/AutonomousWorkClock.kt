package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A task has two budgets: its working time, and the time it waits for the owner's approval. The second does not use up
 * the first. Together they stay within the six hours Android allows a foreground service of this kind.
 */
internal class AutonomousWorkClock(private val limitMs:Long,private val now:()->Long){
    private val start=now()
    private var waited=0L
    private var since:Long?=null
    @Synchronized fun step(step:String,state:String){
        if(step!="autonomous.approval")return
        if(state=="running"){if(since==null)since=now()}
        else since?.let{waited+=now()-it;since=null}
    }
    /** Working time left. After [APPROVAL_LIMIT_MS] of waiting it runs on, also while a question is open. */
    @Synchronized fun remainingMs():Long=limitMs-(now()-start)+(waited+(since?.let{now()-it}?:0L)).coerceAtMost(APPROVAL_LIMIT_MS)
    suspend fun <T> limit(message:String,block:suspend()->T):T=coroutineScope{
        val running=async{block()}
        while(!running.isCompleted){
            val left=remainingMs()
            if(left<=0){running.cancelAndJoin();error(message)}
            withTimeoutOrNull(left.coerceAtMost(30_000L)){running.join()}
        }
        running.await()
    }
    companion object{const val APPROVAL_LIMIT_MS=4L*60*60*1000}
}

/** True once a condition has held without a break for [limitMs]. */
internal class SustainedCondition(private val limitMs:Long){
    private var since:Long?=null
    fun held(present:Boolean,now:Long):Boolean{
        if(!present){since=null;return false}
        val from=since?:now.also{since=it}
        return now-from>=limitMs
    }
}
