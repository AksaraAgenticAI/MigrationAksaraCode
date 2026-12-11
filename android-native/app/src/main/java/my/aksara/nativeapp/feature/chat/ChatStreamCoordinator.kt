package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.storage.Message

/** Lossless frame batching and periodic persistence in the request's existing scope. */
internal class ChatStreamCoordinator(
    private val mutable: MutableStateFlow<ChatState>,
    private val assistantId: String,
    private val streamInterval: () -> Long,
    private val isCurrentRequest: () -> Boolean,
    private val saveCheckpoint: suspend (Message) -> Unit,
    private val elapsedMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val resourceDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val pending = StreamDeltaBuffer { slice ->
        mutable.update { value ->
            val index = value.messages.indexOfLast { it.id == assistantId }
            if (index < 0) value else {
                val updated = value.messages.toMutableList()
                updated[index] = updated[index].copy(text = updated[index].text + slice)
                value.copy(messages = updated)
            }
        }
    }

    // A conflated signal schedules rendering, not token storage. All text stays in
    // the lossless buffer on the existing owning request coroutine.
    private val renderSignal = Channel<Unit>(Channel.CONFLATED)

    fun append(text: String) {
        if (text.isEmpty()) return
        pending.append(text)
        renderSignal.trySend(Unit)
    }

    fun flush() {
        renderSignal.tryReceive()
        pending.flush()
    }

    fun startRenderer(scope: CoroutineScope): Job = scope.launch {
        var sampleAt=Long.MIN_VALUE
        var interval=32L
        for (signal in renderSignal) {
            val now=elapsedMs()
            if(sampleAt==Long.MIN_VALUE||now-sampleAt>=2000L){
                interval=withContext(resourceDispatcher){streamInterval()}
                sampleAt=now
            }
            delay(interval)
            flush()
        }
    }

    fun startCheckpoint(scope: CoroutineScope): Job = scope.launch {
        var savedChars=0
        while(isActive){
            delay(5000)
            if(!isCurrentRequest())break
            flush() // Include all received text in the durable checkpoint.
            val current=mutable.value.messages.lastOrNull{it.id==assistantId}
            if(current!=null&&current.incomplete&&current.text.length>savedChars){
                try{saveCheckpoint(current);savedChars=current.text.length}
                catch(e:CancellationException){throw e}catch(_:Exception){} // final save retains visible text
            }
        }
    }
}
