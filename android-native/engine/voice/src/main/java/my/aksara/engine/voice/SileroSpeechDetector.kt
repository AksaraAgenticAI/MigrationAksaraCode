package my.aksara.engine.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** Silero VAD 6.3 on the phone, one thread, no network. Its memory of the previous windows lives here. */
class SileroSpeechDetector(model:ByteArray):SpeechProbability {
    private val environment=OrtEnvironment.getEnvironment()
    private val session=OrtSession.SessionOptions().use{options->
        options.setIntraOpNumThreads(1);options.setInterOpNumThreads(1)
        environment.createSession(model,options)
    }
    private val sound=floats(CONTEXT+SpeechGate.WINDOW)
    private val memory=floats(2*128)
    private val context=FloatArray(CONTEXT)
    private val carried=FloatArray(2*128)
    private val input=OnnxTensor.createTensor(environment,sound,longArrayOf(1,(CONTEXT+SpeechGate.WINDOW).toLong()))
    private val state=OnnxTensor.createTensor(environment,memory,longArrayOf(2,1,128))
    private val rate=OnnxTensor.createTensor(environment,LongBuffer.wrap(longArrayOf(16_000L)),longArrayOf())
    private val inputs=mapOf("input" to input,"state" to state,"sr" to rate)
    private var closed=false

    @Synchronized override fun of(window:FloatArray):Float {
        if(closed)return 0f
        sound.clear();sound.put(context);sound.put(window);sound.rewind()
        memory.clear();memory.put(carried);memory.rewind()
        window.copyInto(context,0,SpeechGate.WINDOW-CONTEXT,SpeechGate.WINDOW)
        return session.run(inputs).use{result->
            (result[1] as OnnxTensor).floatBuffer.get(carried)
            (result[0] as OnnxTensor).floatBuffer.get(0)
        }
    }
    @Synchronized override fun reset(){context.fill(0f);carried.fill(0f)}
    @Synchronized override fun close(){
        if(closed)return
        closed=true
        input.close();state.close();rate.close();session.close()
    }
    companion object {
        const val ASSET="speech/silero-vad/silero_vad_16k_op15.onnx"
        private const val CONTEXT=64
        private fun floats(count:Int):FloatBuffer=ByteBuffer.allocateDirect(count*4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    }
}
