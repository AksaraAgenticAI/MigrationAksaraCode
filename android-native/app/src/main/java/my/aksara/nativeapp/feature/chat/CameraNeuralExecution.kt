package my.aksara.nativeapp.feature.chat

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtException
import ai.onnxruntime.OrtSession
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Provider attempts, not proof of hardware execution. ORT may partition unsupported ops to CPU. */
internal object CameraNeuralExecution {
    private enum class Backend { NNAPI, XNNPACK, CPU }

    suspend fun <T> run(environment: OrtEnvironment, model: ByteArray, work: suspend (OrtSession) -> T): T {
        var last: Throwable? = null
        for (backend in Backend.entries) {
            currentCoroutineContext().ensureActive()
            try {
                OrtSession.SessionOptions().use { options ->
                    when (backend) {
                        Backend.NNAPI -> {
                            options.setIntraOpNumThreads(2)
                            options.addNnapi()
                        }
                        Backend.XNNPACK -> {
                            options.setIntraOpNumThreads(1)
                            options.addConfigEntry("session.intra_op.allow_spinning","0")
                            options.addXnnpack(mapOf("intra_op_num_threads" to "2"))
                        }
                        Backend.CPU -> options.setIntraOpNumThreads(2)
                    }
                    environment.createSession(model,options).use { session ->
                        Log.i("CameraNeural","Requested provider: ${backend.name}")
                        return work(session)
                    }
                }
            } catch (failure: OrtException) {
                last = failure
                Log.w("CameraNeural","Provider attempt failed: ${backend.name}")
            } catch (failure: LinkageError) {
                last = failure
                Log.w("CameraNeural","Provider unavailable: ${backend.name}")
            }
        }
        throw IllegalStateException("Neural inference unavailable",last)
    }
}
