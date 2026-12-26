package my.aksara.nativeapp.core.storage

/** Vector-index boundary shared by the encrypted SQLite implementation and deterministic tests. */
internal data class VectorMatch(val sourceIdHash: String, val similarity: Float)

internal interface VectorIndex {
    fun upsert(sourceId: String, modelVersion: String, vector: FloatArray)
    /** As [upsert], also remembering [content], an opaque digest of the text the vector was made from. */
    fun upsert(sourceId: String, modelVersion: String, vector: FloatArray, content: String) = upsert(sourceId, modelVersion, vector)
    /** Source hash to content digest of every stored vector that can be reused; empty when nothing can be. */
    fun contents(modelVersion: String): Map<String, String> = emptyMap()
    fun deleteHashes(sourceHashes: Collection<String>): Int = 0
    /** Prepares the next search while the device is idle. */
    fun warm(modelVersion: String) = Unit
    fun search(query: FloatArray, modelVersion: String, limit: Int = 5): List<VectorMatch>
    fun deleteSource(sourceId: String): Int
    fun retainModelVersion(modelVersion: String): Int
    fun clear(): Int
}
