package my.aksara.nativeapp.core.network

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Recovery advice only; never automatically replays an inference or tool action. */
internal object ChatFailurePolicy {
    fun retrySeconds(header:String?,nowMs:Long=System.currentTimeMillis()):Long? {
        val value=header?.trim()?.takeIf{it.isNotEmpty()}?:return null
        value.toLongOrNull()?.let{return it.takeIf{n->n>0}?.coerceAtMost(86400)}
        return runCatching{
            val date=ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            val remaining=date-nowMs
            if(remaining<=0)null else ((remaining.coerceAtMost(86_400_000)+999)/1000)
        }.getOrNull()
    }
    fun recovery(status:Int?):String=when(status){
        402->"The provider reports insufficient credit. Check billing or use Adaptive."
        429->"The provider rate limit was reached. Wait before retrying."
        401,403->"Check the gateway configuration or permissions."
        503,502,504->"The gateway or provider is unavailable. Any partial text is kept."
        else->"The request is not repeated automatically; tap Retry if needed."
    }
}
