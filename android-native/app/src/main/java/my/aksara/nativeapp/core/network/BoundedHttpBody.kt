package my.aksara.nativeapp.core.network

import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import my.aksara.nativeapp.core.design.appText
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.ResponseBody

/** Bounds decoded HTTP bytes before materializing a String, including chunked bodies. */
internal fun ResponseBody.boundedText(maxBytes: Int): String {
    require(maxBytes > 0)
    if (contentLength() > maxBytes.toLong()) throw IOException(appText("The response is too large.","Respons melebihi had saiz."))
    val input = source()
    if (input.request(maxBytes.toLong() + 1L)) throw IOException(appText("The response is too large.","Respons melebihi had saiz."))
    return input.readUtf8()
}

internal data class BoundedHttpResponse(val code: Int, val text: String) {
    val isSuccessful: Boolean get() = code in 200..299
}

/** Body ownership remains on the callback, including cancellation during reading. */
internal suspend fun Call.awaitBoundedText(maxBytes: Int): BoundedHttpResponse =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWith(Result.failure(e))
            }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use { r ->
                        BoundedHttpResponse(r.code, r.body?.boundedText(maxBytes).orEmpty())
                    }
                }
                if (continuation.isActive) continuation.resumeWith(result)
            }
        })
    }
