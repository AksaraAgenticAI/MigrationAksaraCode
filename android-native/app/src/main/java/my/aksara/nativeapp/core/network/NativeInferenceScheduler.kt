package my.aksara.nativeapp.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Admission only: existing work is never interrupted when resource pressure increases.
 *
 * Two independent lanes. The compute lane (at most two slots) guards CPU/memory-bound local work such
 * as the on-device model. The network lane guards cloud I/O, which uses no meaningful device compute,
 * so a long cloud or media request can no longer starve local inference or another chat turn.
 */
internal object NativeInferenceScheduler {
    private val lock=Any()
    private val active=MutableStateFlow(0)
    private val changed=MutableStateFlow(0L)
    private var foregroundWaiting=0
    private fun signal(){changed.value=changed.value+1}
    val activeCount=active.asStateFlow()
    private val networkSlots=Semaphore(NETWORK_LIMIT)
    private val networkActive=MutableStateFlow(0)
    /** Compute plus network work in flight; background work yields while this is non-zero. */
    val busyCount=combine(active,networkActive){compute,network->compute+network}
    val busy:Boolean get()=active.value+networkActive.value>0
    @Volatile private var budget:()->Int={2}
    fun configure(resourceBudget:()->Int){synchronized(lock){budget=resourceBudget;signal()}}
    private fun limit()=runCatching{budget().coerceIn(1,2)}.getOrDefault(1)
    suspend fun <T> run(block:suspend ()->T):T = admit(true,block)
    suspend fun <T> runMaintenance(block:suspend ()->T):T = admit(false,block)
    /** Cloud I/O lane: bounded, never consumes a compute slot. */
    suspend fun <T> runNetwork(block:suspend ()->T):T = networkSlots.withPermit{
        networkActive.value=networkActive.value+1
        try{block()}finally{networkActive.value=(networkActive.value-1).coerceAtLeast(0)}
    }
    /** Background cloud work (summaries, reflections, embeddings) never holds more than two network slots. */
    suspend fun <T> runNetworkMaintenance(block:suspend ()->T):T = maintenanceSlots.withPermit{runNetwork(block)}
    private val maintenanceSlots=Semaphore(MAINTENANCE_NETWORK_LIMIT)
    private const val NETWORK_LIMIT=6
    private const val MAINTENANCE_NETWORK_LIMIT=2
    private suspend fun <T> admit(foreground:Boolean,block:suspend ()->T):T {
        var admitted=false
        if(foreground)synchronized(lock){foregroundWaiting++;signal()}
        try{
            while(!admitted){
                currentCoroutineContext().ensureActive()
                val capacity=limit()
                val version=synchronized(lock){
                    if(active.value<capacity&&(foreground||foregroundWaiting==0)){
                        active.value=active.value+1
                        admitted=true
                    }
                    changed.value
                }
                if(!admitted)changed.first{it!=version}
            }
        }finally{
            if(foreground)synchronized(lock){foregroundWaiting--;signal()}
        }
        try{
            currentCoroutineContext().ensureActive()
            return block()
        }finally{
            synchronized(lock){active.value=(active.value-1).coerceAtLeast(0);signal()}
        }
    }
}
