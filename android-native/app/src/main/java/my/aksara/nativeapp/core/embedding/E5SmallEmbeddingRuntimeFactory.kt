package my.aksara.nativeapp.core.embedding

import android.content.Context
import java.io.File

/**
 * Creates the E5 runtime only when both verified artifacts already exist in app-private storage.
 * It never downloads, extracts, or loads model assets during construction or app startup.
 */
internal object E5SmallEmbeddingRuntimeFactory {
    /** Metadata check only. The runtime still verifies both hashes before loading. */
    fun installed(context: Context): Boolean = files(context) != null

    private fun files(context: Context): Pair<File, File>? {
        val directory = File(
            context.noBackupFilesDir,
            "aksara/embedding/e5-small/${E5SmallModelManifest.REVISION}"
        )
        val model = File(directory, E5SmallModelManifest.MODEL_FILE)
        val tokenizer = File(directory, E5SmallModelManifest.TOKENIZER_FILE)
        if (!model.isFile || !tokenizer.isFile) return null
        if (model.length() !in 1..E5SmallModelManifest.MODEL_MAX_BYTES) return null
        if (tokenizer.length() !in 1..E5SmallModelManifest.TOKENIZER_MAX_BYTES) return null
        return model to tokenizer
    }

    fun createIfInstalled(context: Context): OnnxTextEmbeddingRuntime? {
        val (model, tokenizer) = files(context) ?: return null
        val tokenizerAdapter = HfJsonEmbeddingTokenizer(tokenizer, E5SmallModelManifest.TOKENIZER_SHA256)
        return OnnxTextEmbeddingRuntime(
            modelFile = model,
            tokenizer = tokenizerAdapter,
            modelRevision = E5SmallModelManifest.MODEL_VERSION,
            expectedModelSha256 = E5SmallModelManifest.MODEL_SHA256,
            expectedDimensions = E5SmallModelManifest.DIMENSIONS
        )
    }
}
