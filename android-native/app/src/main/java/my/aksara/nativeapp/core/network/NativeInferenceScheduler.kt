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
    val activeCount=active.asStateFlow()
    @Volatile private var budget:()->Int={2}
    fun configure(resourceBudget:()->Int){budget=resourceBudget}
    private fun limit()=runCatching{budget().coerceIn(1,2)}.getOrDefault(1)
    suspend fun <T> run(block:suspend ()->T):T {
        while(true){
            currentCoroutineContext().ensureActive()
            val capacity=limit()
            val admitted=synchronized(lock){
                if(active.value<capacity){active.value=active.value+1;true}else false
            }
            if(admitted)break
            active.first{it<capacity}
        }
        try{
            currentCoroutineContext().ensureActive()
            return block()
        }finally{
            synchronized(lock){active.value=(active.value-1).coerceAtLeast(0)}
        }
    }
}
