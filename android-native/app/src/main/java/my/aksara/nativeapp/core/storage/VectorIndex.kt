package my.aksara.nativeapp.core.storage

/** Vector-index boundary shared by the encrypted SQLite implementation and deterministic tests. */
internal data class VectorMatch(val sourceIdHash: String, val similarity: Float)

internal interface VectorIndex {
    fun upsert(sourceId: String, modelVersion: String, vector: FloatArray)
    fun search(query: FloatArray, modelVersion: String, limit: Int = 5): List<VectorMatch>
    fun deleteSource(sourceId: String): Int
    fun retainModelVersion(modelVersion: String): Int
    fun clear(): Int
}
