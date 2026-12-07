package my.aksara.engine.runtime

import android.content.*
import android.os.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class RuntimeClient(context:Context) {
    private val context=context.applicationContext
    companion object {
        // All in-app callers share the isolated service; do not overlap sessions.
        private val executionGate=Mutex()
        private val sequence=AtomicInteger(0)
    }

    // Bound admission, service binding and execution, including a missing
    // ServiceConnection callback. The service retains its own six-second watchdog.
    suspend fun execute(language:String,code:String):String = withTimeout(15_000L) {
        executionGate.withLock {
            withContext(Dispatchers.Main.immediate) { executeBound(language,code) }
        }
    }

    private suspend fun executeBound(language:String,code:String):String = suspendCancellableCoroutine { continuation ->
        val id=sequence.updateAndGet { if(it==Int.MAX_VALUE)1 else it+1 }
        val main=Handler(Looper.getMainLooper())
        var remote:Messenger?=null
        var bound=false
        lateinit var connection:ServiceConnection
        fun unbind(){if(bound){bound=false;runCatching{context.unbindService(connection)}}}
        val reply=Messenger(Handler(Looper.getMainLooper()){message ->
            if(message.what!=1 || message.arg1!=id)return@Handler false
            unbind()
            if(continuation.isActive){val error=message.data.getString("error");if(error!=null)continuation.resumeWithException(IllegalStateException(error)) else continuation.resume(message.data.getString("output").orEmpty())}
            true
        })
        connection=object:ServiceConnection{
            override fun onServiceConnected(name:ComponentName,binder:IBinder){
                if(!continuation.isActive){unbind();return}
                remote=Messenger(binder)
                try{remote!!.send(Message.obtain(null,1,id,0).apply {replyTo=reply;data=Bundle().apply{putString("language",language);putString("code",code)}})}
                catch(e:Exception){unbind();if(continuation.isActive)continuation.resumeWithException(e)}
            }
            override fun onServiceDisconnected(name:ComponentName){unbind();if(continuation.isActive)continuation.resumeWithException(IllegalStateException("Runtime terputus."))}
            override fun onBindingDied(name:ComponentName){onServiceDisconnected(name)}
            override fun onNullBinding(name:ComponentName){onServiceDisconnected(name)}
        }
        continuation.invokeOnCancellation {
            val cleanup=Runnable{runCatching{remote?.send(Message.obtain(null,2,id,0).apply{replyTo=reply})};unbind()}
            if(Looper.myLooper()==Looper.getMainLooper())cleanup.run() else main.post(cleanup)
        }
        if(!continuation.isActive)return@suspendCancellableCoroutine
        try {
            bound=context.bindService(Intent(context,RuntimeService::class.java),connection,Context.BIND_AUTO_CREATE)
            if(!bound&&continuation.isActive)continuation.resumeWithException(IllegalStateException("Runtime tidak dapat dimulakan."))
        }catch(e:Exception){unbind();if(continuation.isActive)continuation.resumeWithException(e)}
    }
}
