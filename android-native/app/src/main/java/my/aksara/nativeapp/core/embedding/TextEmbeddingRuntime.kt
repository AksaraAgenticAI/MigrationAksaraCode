package my.aksara.nativeapp.core.embedding

import java.io.Closeable

/** Narrow contract so context orchestration can be tested without loading ONNX or native code. */
internal interface TextEmbeddingRuntime : Closeable {
    fun embed(text: String, purpose: EmbeddingPurpose = EmbeddingPurpose.PASSAGE): FloatArray
    override fun close() = Unit
}
