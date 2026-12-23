package my.aksara.nativeapp.core.network

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import my.aksara.nativeapp.BuildConfig

/** Netlify is the production backend; no automatic Cloudflare fallback. */
object BackendRoutes {
    const val PRODUCTION = "https://aksara-native-gateway.netlify.app"
    const val CHAT = "/.netlify/functions/bilik-antara"
    const val STREAM = "/.netlify/functions/bilik-antara-stream"
    const val NATIVE_CHAT = "/.netlify/functions/aksara-native-chat"
    const val NATIVE_STREAM = "/.netlify/functions/aksara-native-stream"
    const val NATIVE_MCP = "/.netlify/functions/aksara-native-mcp"
    fun resolve(path:String,nativeCore:Boolean):String = if(!nativeCore)path else when(path){
        CHAT -> NATIVE_CHAT
        STREAM -> NATIVE_STREAM
        else -> path
    }
    const val LIVE_TOKEN = "/.netlify/functions/bilik-antara-live-token"
    const val LARGE_UPLOAD = "/.netlify/functions/aksara-large-upload"
    const val STUDIO_IMAGE = "/.netlify/functions/studio-image"
    const val STUDIO_ENHANCE = "/.netlify/functions/studio-enhance"
    val configuredOrigin: String get() = BuildConfig.API_ORIGIN
    val nativeGatewayOrigin: String get() = BuildConfig.NATIVE_API_ORIGIN
}
object BackendNetworkErrors {
    fun transportFailed(error: Throwable): Boolean {
        var cause: Throwable? = error
        repeat(8) {
            if(cause==null)return false
            if(cause is UnknownHostException || cause is ConnectException ||
                cause is NoRouteToHostException || cause is SocketTimeoutException)return true
            cause=cause?.cause
        }
        return false
    }
    /** The request was certainly never delivered. A timeout alone is not proof of that; [Dispatch] tells which kind it was. */
    fun neverConnected(error: Throwable): Boolean =
        generateSequence(error){it.cause}.take(8).any{it is NeverSentException||it is UnknownHostException||it is ConnectException||it is NoRouteToHostException}
    fun translate(error: Throwable, origin: String): Throwable {
        if(error is ApiFailure || !transportFailed(error))return error
        val host=runCatching{java.net.URI(origin).host}.getOrNull()?:"production backend"
        return IOException("Backend unreachable ("+host+"). Check the internet connection or DNS and try again.",error)
    }
}
