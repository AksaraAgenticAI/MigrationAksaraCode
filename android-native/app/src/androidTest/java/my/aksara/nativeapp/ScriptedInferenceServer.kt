package my.aksara.nativeapp

import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONArray
import org.json.JSONObject

/**
 * Every address the app asks, answered inside this process over a real TLS connection. A test decides when each byte
 * of an answer is sent and when the connection ends, so nothing depends on how fast the device is.
 */
internal class ScriptedInferenceServer(private val marker:String):Closeable {
    /** One question that reached a provider. The connection stays open until the test ends it. */
    class Exchange(val route:String,val body:JSONObject,private val socket:SSLSocket){
        private fun chunk(text:String){
            val bytes=text.toByteArray()
            socket.outputStream.run{write((Integer.toHexString(bytes.size)+"\r\n").toByteArray());write(bytes);write("\r\n".toByteArray());flush()}
        }
        private var open=false
        private fun head(type:String){open=true;socket.outputStream.write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n".toByteArray())}
        fun delta(text:String){
            if(!open)head(if(route==GATEWAY)"application/x-ndjson" else "text/event-stream")
            if(route==GATEWAY)chunk(JSONObject().put("type","delta").put("text",text).toString()+"\n")
            else chunk("data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("delta",JSONObject().put("content",text))))+"\n\n")
        }
        fun finish(reply:String){
            chunk(if(route==GATEWAY)JSONObject().put("type","done").put("nativeProtocol",1).put("reply",reply).put("provider","scripted").put("model","scripted/model").toString()+"\n"
                else "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
            socket.outputStream.run{write("0\r\n\r\n".toByteArray());flush()};socket.close()
        }
        fun answer(text:String){delta(text);finish(text)}
        /** The provider turns the question down before answering any of it. */
        fun refuse(status:Int){socket.outputStream.run{write("HTTP/1.1 $status Refused\r\nContent-Type: application/json\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray());flush()};socket.close()}
        /** The connection ends without the end of the response. */
        fun drop()=socket.close()
        /** Waits until the app has closed its side: a stopped answer no longer costs the provider anything. */
        fun abandoned():Boolean{
            socket.soTimeout=30_000
            return try{socket.inputStream.read()<0}catch(e:java.net.SocketTimeoutException){false}catch(_:IOException){true}
        }
    }
    private val identity=HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
    private val listener=(HandshakeCertificates.Builder().heldCertificate(identity).build().sslContext().serverSocketFactory
        .createServerSocket(0,50,InetAddress.getByName("127.0.0.1")) as SSLServerSocket)
    private val exchanges=LinkedBlockingQueue<Exchange>()
    /** Every question that ended with [marker], in order, by route. */
    val asked=CopyOnWriteArrayList<String>()
    /** While true no connection can be opened, as in flight mode. */
    @Volatile var offline=false
    /** What the background reader of memory answers. Null while it cannot be reached. */
    @Volatile var reading:String?=null

    private val sockets=object:SocketFactory(){
        override fun createSocket():Socket=object:Socket(){override fun connect(target:SocketAddress,timeout:Int){
            if(offline)throw ConnectException("offline")
            super.connect(InetSocketAddress("127.0.0.1",listener.localPort),timeout)}}
        private fun no():Nothing=throw UnsupportedOperationException()
        override fun createSocket(host:String?,port:Int)=no()
        override fun createSocket(host:String?,port:Int,local:InetAddress?,localPort:Int)=no()
        override fun createSocket(host:InetAddress?,port:Int)=no()
        override fun createSocket(host:InetAddress?,port:Int,local:InetAddress?,localPort:Int)=no()
    }
    /** Sends every request here, whatever its address; the first path segment names the route it was meant for. */
    fun client(route:(String)->String):OkHttpClient{
        val trust=HandshakeCertificates.Builder().addTrustedCertificate(identity.certificate).build()
        return OkHttpClient.Builder().socketFactory(sockets).sslSocketFactory(trust.sslSocketFactory(),trust.trustManager)
            .proxy(java.net.Proxy.NO_PROXY).protocols(listOf(okhttp3.Protocol.HTTP_1_1)).connectionPool(okhttp3.ConnectionPool(0,1,TimeUnit.SECONDS))
            .retryOnConnectionFailure(false)
            // The app's own patience: OkHttp's default of ten seconds would end an answer a test is still looking at.
            .readTimeout(my.aksara.nativeapp.core.network.ChatTransportBudget.CALL_TIMEOUT_SECONDS,TimeUnit.SECONDS)
            .addInterceptor{chain->
                val url=chain.request().url
                chain.proceed(chain.request().newBuilder().url("https://localhost:${listener.localPort}/"+route(url.host)+url.encodedPath).build())
            }.build()
    }
    init{
        thread(isDaemon=true,name="scripted-inference"){runCatching{while(true){val socket=listener.accept() as SSLSocket
            thread(isDaemon=true){runCatching{serve(socket)}}}}}
    }
    private fun serve(socket:SSLSocket){
        val input=socket.inputStream
        fun line()=buildString{while(true){val c=input.read();if(c<0||c=='\n'.code)break;if(c!='\r'.code)append(c.toChar())}}
        val path=line().split(' ')[1]
        var length=0
        while(true){val header=line();if(header.isEmpty())break;if(header.startsWith("Content-Length:",true))length=header.substringAfter(':').trim().toInt()}
        val body=ByteArray(length).also{var at=0;while(at<length){val n=input.read(it,at,length-at);if(n<0)return;at+=n}}.toString(Charsets.UTF_8)
        reading?.takeIf{path.startsWith("/$GATEWAY/")&&runCatching{JSONObject(body).optBoolean("nativeSynthesis")}.getOrDefault(false)}?.let{
            val reply=JSONObject().put("nativeProtocol",1).put("reply",it).put("provider","scripted").put("direct",true).toString().toByteArray()
            socket.outputStream.run{write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${reply.size}\r\nConnection: close\r\n\r\n".toByteArray());write(reply);flush()}
            socket.close();return
        }
        // Status reads, catalogues and background work are not the conversation under test.
        val question=runCatching{JSONObject(body)}.getOrNull()?.takeIf{asks(it).endsWith(marker)}
        if(question==null){
            // A refusal would pause the provider for the question that follows; the gateway only reports its status.
            if(!path.startsWith("/$GATEWAY/")&&body.contains("\"messages\"")){Exchange(path.trim('/').substringBefore('/'),JSONObject(),socket).answer("OK");return}
            socket.outputStream.run{write("HTTP/1.1 503 Unavailable\r\nContent-Type: application/json\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray());flush()}
            socket.close();return
        }
        val route=path.trim('/').substringBefore('/')
        asked+=route;exchanges.put(Exchange(route,question,socket))
    }
    /** What the owner typed, without the context a direct request carries after it. Memory work quotes the same words inside a longer instruction of its own. */
    private fun asks(body:JSONObject):String{
        val turns=body.optJSONArray("messages")
        val text=if(turns!=null&&body.optBoolean("stream"))turns.optJSONObject(turns.length()-1)?.optString("content").orEmpty() else body.optString("question")
        return text.substringBefore("\n\n[Context data").trim().takeIf{it.length<200}.orEmpty()
    }
    fun next(seconds:Long=90):Exchange=exchanges.poll(seconds,TimeUnit.SECONDS)?:throw AssertionError("No question arrived; asked so far: $asked")
    fun nothingWaiting()=exchanges.isEmpty()
    override fun close(){runCatching{listener.close()}}
    companion object{const val GATEWAY="gateway"}
}
