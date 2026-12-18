package my.aksara.nativeapp.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** Admission only: existing work is never interrupted when resource pressure increases. */
internal object NativeInferenceScheduler {
    private val lock=Any()
    private val active=MutableStateFlow(0)
    private val changed=MutableStateFlow(0L)
    private var foregroundWaiting=0
    private fun signal(){changed.value=changed.value+1}
    val activeCount=active.asStateFlow()
    @Volatile private var budget:()->Int={2}
    fun configure(resourceBudget:()->Int){synchronized(lock){budget=resourceBudget;signal()}}
    private fun limit()=runCatching{budget().coerceIn(1,2)}.getOrDefault(1)
    suspend fun <T> run(block:suspend ()->T):T = admit(true,block)
    suspend fun <T> runMaintenance(block:suspend ()->T):T = admit(false,block)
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
