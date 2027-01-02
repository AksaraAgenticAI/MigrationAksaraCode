package my.aksara.nativeapp.core.network

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import my.aksara.nativeapp.BuildConfig

/** The Aksara gateway. Every route lives on this one origin. */
object BackendRoutes {
    const val PRODUCTION = "https://aksara-native-gateway.netlify.app"
    const val CHAT = "/.netlify/functions/aksara-native-chat"
    const val STREAM = "/.netlify/functions/aksara-native-stream"
    internal const val NETLIFY_SERVER_STREAM = "/api/aksara-native-stream"
    internal const val NETLIFY_PREVIEW_STREAM = "/api/aksara-native-stream-preview"
    const val MCP = "/.netlify/functions/aksara-native-mcp"
    const val LARGE_UPLOAD = "/.netlify/functions/aksara-large-upload"
    internal const val PUBLIC_USAGE = "/.netlify/functions/aksara-public-usage"
    const val STUDIO_IMAGE = "/.netlify/functions/studio-image"
    const val STUDIO_ENHANCE = "/.netlify/functions/studio-enhance"
    val configuredOrigin: String get() = BuildConfig.API_ORIGIN

    /** Exactly the configured debug origin, in this site's Deploy Preview namespace.
     * Shared helpers cannot extend a call or forward credentials to arbitrary hosts. */
    internal fun netlifyPreviewOrigin(origin:String,configured:String=configuredOrigin,debug:Boolean=BuildConfig.DEBUG):Boolean {
        if(!debug||origin!=configured)return false
        val prefix="https://deploy-preview-"
        val suffix="--aksara-native-gateway.netlify.app"
        if(!origin.startsWith(prefix)||!origin.endsWith(suffix))return false
        val pr=origin.removePrefix(prefix).removeSuffix(suffix)
        return pr.length in 1..10&&pr[0] in '1'..'9'&&pr.all{it in '0'..'9'}
    }

    internal fun streamPath(origin:String,configured:String=configuredOrigin,
        debug:Boolean=BuildConfig.DEBUG,server:Boolean=BuildConfig.NETLIFY_PREVIEW_SERVER):String =
        when {
            origin==PRODUCTION&&configured==PRODUCTION -> NETLIFY_SERVER_STREAM
            server&&netlifyPreviewOrigin(origin,configured,debug) -> NETLIFY_PREVIEW_STREAM
            else -> STREAM
        }

    internal fun isServerStream(path:String):Boolean =
        path==NETLIFY_SERVER_STREAM||path==NETLIFY_PREVIEW_STREAM

    internal fun streamRuntime(path:String):String = when(path){
        NETLIFY_SERVER_STREAM -> "netlify-server"
        NETLIFY_PREVIEW_STREAM -> "netlify-server-preview"
        else -> "netlify"
    }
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
