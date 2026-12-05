package my.aksara.nativeapp.core.embedding

/**
 * Immutable provenance for the selected multilingual E5-Small artifact pair.
 * Build-pinned assets ship in the APK and are copied into app-private storage on first use.
 */
internal object E5SmallModelManifest {
    const val MODEL_ID = "intfloat/multilingual-e5-small"
    const val REVISION = "ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3"
    const val MODEL_FILE = "model_O4.onnx"
    const val MODEL_SHA256 = "4654c156f3e4171abc9c716cdb771bf9116455d15ac1aab364aeeede0e3205b0"
    const val MODEL_DOWNLOAD_URL =
        "https://huggingface.co/intfloat/multilingual-e5-small/resolve/ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3/onnx/model_O4.onnx"

    const val TOKENIZER_FILE = "tokenizer.json"
    const val TOKENIZER_SHA256 = "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"
    const val TOKENIZER_DOWNLOAD_URL =
        "https://huggingface.co/intfloat/multilingual-e5-small/resolve/ccc66d3/onnx/tokenizer.json"

    const val DIMENSIONS = 384
    const val MAX_SEQUENCE_LENGTH = 256
    const val MODEL_MAX_BYTES = 256L * 1024L * 1024L
    const val TOKENIZER_MAX_BYTES = 24L * 1024L * 1024L
    const val LICENSE = "MIT"

    const val MODEL_VERSION = "e5small-ccc66d3bcd826f577e26b9a4072cc5fe3a7ad6a3:4654c156f3e4171a"
}
