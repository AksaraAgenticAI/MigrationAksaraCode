package my.aksara.nativeapp.core.storage

/** Vector-index boundary shared by the encrypted SQLite implementation and deterministic tests. */
internal data class VectorMatch(val sourceIdHash: String, val similarity: Float)

internal interface VectorIndex {
    fun upsert(sourceId: String, modelVersion: String, vector: FloatArray)
    /** As [upsert], also remembering [content], an opaque digest of the text the vector was made from. */
    fun upsert(sourceId: String, modelVersion: String, vector: FloatArray, content: String) = upsert(sourceId, modelVersion, vector)
    /** Source hash to content digest of every stored row; the digest is empty when none was given. */
    fun contents(modelVersion: String): Map<String, String> = emptyMap()
    fun deleteHashes(sourceHashes: Collection<String>): Int = 0
    /**
     * Whether a row is missing or its vector can never be read again, so that its source has to be embedded anew.
     * A key store or database that does not answer now is not damage. A readable vector is kept ready for the next search.
     */
    fun damaged(sourceHash: String, modelVersion: String): Boolean = false
    /** One stored vector, or null when it is not there or cannot be read. */
    fun vector(sourceId: String, modelVersion: String): FloatArray? = null
    fun search(query: FloatArray, modelVersion: String, limit: Int = 5): List<VectorMatch>
    fun deleteSource(sourceId: String): Int
    /** Removes the vectors of every other model. What is kept stays ready for the next search. */
    fun retainModelVersions(modelVersions: Set<String>): Int
    fun clear(): Int
}
