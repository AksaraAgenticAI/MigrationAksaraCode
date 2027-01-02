package my.aksara.nativeapp.core.network

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Why a chat turn ended without a complete answer. For the log, the tests and the choice of label; it carries no
 * text of the question or the answer.
 */
enum class InferenceFailure{
    /** The provider refused: access, payment, an unknown model or a request it does not accept. */
    PROVIDER_REJECTED,RATE_LIMITED,UNSUPPORTED,
    /** The request never left the device completely. */
    CONNECTION,
    /** The gateway or the provider's own server reported a failure. */
    GATEWAY,PROVIDER_FAILED,
    /** HTTP success and nothing usable in it. */
    EMPTY_ANSWER,MALFORMED,
    /** The connection ended, or nothing more arrived, after the request was delivered. */
    INTERRUPTED,TIMEOUT,
    CANCELLED,
    /** Every eligible route was tried or is waiting. */
    EXHAUSTED;

    /** The connection itself failed, as opposed to a provider that answered with a failure. */
    val transport get()=this==CONNECTION||this==INTERRUPTED

    companion object{
        internal fun of(error:Throwable):InferenceFailure=when(error){
            is kotlinx.coroutines.CancellationException->CANCELLED
            is RoutesExhausted->EXHAUSTED
            is AnswerInterrupted->INTERRUPTED
            is RouteRefused->when(error.reason){
                "unreachable"->CONNECTION
                "empty_answer"->EMPTY_ANSWER
                "malformed"->MALFORMED
                PublicInferenceWire.SILENT->TIMEOUT
                "too_large"->UNSUPPORTED
                "local_allowance","rate_limit"->RATE_LIMITED
                else->status(error.status,PROVIDER_FAILED)
            }
            is ApiFailure->when(error.interruption){"timeout"->TIMEOUT;"upstream"->INTERRUPTED;"empty"->EMPTY_ANSWER;else->status(error.status,GATEWAY)}
            is java.net.SocketTimeoutException->TIMEOUT
            is org.json.JSONException->MALFORMED
            else->when{
                BackendNetworkErrors.neverConnected(error)->CONNECTION
                error.cause!=null&&error.cause!==error->of(error.cause!!)
                else->INTERRUPTED
            }
        }
        private fun status(code:Int?,server:InferenceFailure)=when(code){
            null->CONNECTION
            429->RATE_LIMITED
            413,415,422->UNSUPPORTED
            408,504->TIMEOUT
            in 400..499->PROVIDER_REJECTED
            else->server
        }
    }
}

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
