package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.util.AtomicFile
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.atomic.AtomicBoolean

/** Keeps the last Camera Vision failure locally so users can share it without ADB. */
internal object CameraVisionDiagnostics {
    private val installed=AtomicBoolean(false)
    @Volatile private var cameraSessionActive=false

    fun install(context:Context) {
        if(!installed.compareAndSet(false,true))return
        val app=context.applicationContext
        val previous=Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread,error ->
            if(cameraSessionActive)write(app,"Uncaught Camera Vision crash",thread.name,error)
            previous?.uncaughtException(thread,error)
        }
    }

    fun beginSession(){cameraSessionActive=true}
    fun endSession(){cameraSessionActive=false}

    fun recordHandled(context:Context,stage:String,error:Throwable) {
        write(context.applicationContext,stage,Thread.currentThread().name,error)
    }

    fun read(context:Context):String? = runCatching {
        val file=AtomicFile(java.io.File(context.applicationContext.filesDir,"camera-vision/last-crash.txt"))
        if(!file.baseFile.isFile)null else file.baseFile.readText().take(24_000)
    }.getOrNull()

    private fun write(context:Context,stage:String,thread:String,error:Throwable) {
        runCatching {
            val folder=java.io.File(context.filesDir,"camera-vision").apply{mkdirs()}
            val target=AtomicFile(java.io.File(folder,"last-crash.txt"))
            val trace=StringWriter().also{writer->error.printStackTrace(PrintWriter(writer))}
            val text=buildString {
                appendLine("Aksara Camera Vision diagnostic")
                appendLine("Stage: "+stage)
                appendLine("Thread: "+thread)
                appendLine("Time: "+System.currentTimeMillis())
                appendLine()
                append(trace.toString())
            }.take(24_000)
            val stream=target.startWrite()
            try {
                stream.write(text.toByteArray(Charsets.UTF_8))
                target.finishWrite(stream)
            } catch(failure:Throwable) {
                target.failWrite(stream)
                throw failure
            }
        }
    }
}
