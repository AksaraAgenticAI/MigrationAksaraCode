package my.aksara.nativeapp.core.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Rebuildable semantic index. The encrypted SessionContextStore/SessionStore archives
 * remain canonical; this database contains only opaque source IDs and encrypted vectors.
 * Callers must apply memory/privacy eligibility before inserting a source.
 */
internal class VectorIndexStore(context: Context) : VectorIndex {
    private val appContext = context.applicationContext
    private val helper = IndexDatabase(appContext)
    private val keyAlias = "aksara.vector-index.v1"
    // One Keystore lookup per store instance. Looking the key up per row made every query pay
    // an IPC round trip per stored vector.
    private val secretKey: SecretKey by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { key() }
    private val payloadCipher = VectorPayloadCipher { secretKey }

    /** Decrypted vectors by model and source. Every Keystore decryption is a call into another process, so a
     * search that repeated it for each row grew with the history until it never finished inside its time budget.
     * Bounded: rows that do not fit are decrypted per search, as before. */
    private val decrypted = HashMap<String, HashMap<String, FloatArray>>()
    private var decryptedBytes = 0L
    private val decryptedLimit = (Runtime.getRuntime().maxMemory() / 16).coerceIn(4L shl 20, 32L shl 20)
    private fun remember(modelVersion: String, sourceHash: String, vector: FloatArray) = synchronized(decrypted) {
        val rows = decrypted.getOrPut(modelVersion) { HashMap() }
        val size = vector.size * 4L + ROW_OVERHEAD_BYTES
        if (sourceHash !in rows && decryptedBytes + size <= decryptedLimit) { rows[sourceHash] = vector; decryptedBytes += size }
    }
    private fun remembered(modelVersion: String, sourceHash: String): FloatArray? =
        synchronized(decrypted) { decrypted[modelVersion]?.get(sourceHash) }
    /** Called before the row itself changes, so a search never scores a vector that is gone. */
    private fun forget(sourceHashes: Collection<String>) = synchronized(decrypted) {
        for (rows in decrypted.values) for (hash in sourceHashes) rows.remove(hash)?.let { decryptedBytes -= it.size * 4L + ROW_OVERHEAD_BYTES }
    }
    private fun forgetAll() = synchronized(decrypted) { decrypted.clear(); decryptedBytes = 0 }
    private fun forgetModelsExcept(kept: Set<String>) = synchronized(decrypted) {
        decrypted.keys.filterNot { it in kept }.forEach { model ->
            decrypted.remove(model)?.values?.forEach { decryptedBytes -= it.size * 4L + ROW_OVERHEAD_BYTES }
        }
    }

    override fun upsert(sourceId: String, modelVersion: String, vector: FloatArray) = upsert(sourceId, modelVersion, vector, "")

    override fun upsert(sourceId: String, modelVersion: String, vector: FloatArray, content: String) {
        require(sourceId.isNotBlank() && sourceId.length <= 240)
        require(MODEL_VERSION.matches(modelVersion))
        val normalized = VectorMath.normalized(vector)
        val sourceHash = digest(sourceId)
        val encrypted = payloadCipher.encrypt(encode(normalized), aad(sourceHash, modelVersion))
        val values = ContentValues().apply {
            put("source_id_hash", sourceHash)
            put("model_version", modelVersion)
            put("dimensions", normalized.size)
            put("vector_ciphertext", encrypted)
            put("content_hash", content)
        }
        forget(listOf(sourceHash))
        val inserted = helper.writableDatabase.insertWithOnConflict(
            "vectors", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
        check(inserted != -1L) { "Derived vector index write failed." }
        remember(modelVersion, sourceHash, normalized)
    }

    override fun contents(modelVersion: String): Map<String, String> = helper.readableDatabase.rawQuery(
        "SELECT source_id_hash, content_hash FROM vectors WHERE model_version = ?", arrayOf(modelVersion)
    ).use { cursor -> buildMap(cursor.count) { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) } }

    override fun deleteHashes(sourceHashes: Collection<String>): Int {
        forget(sourceHashes)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val removed = sourceHashes.sumOf { db.delete("vectors", "source_id_hash = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
            return removed
        } finally { db.endTransaction() }
    }

    override fun damaged(sourceHash: String, modelVersion: String): Boolean {
        if (remembered(modelVersion, sourceHash) != null) return false
        return try { stored(sourceHash, modelVersion)?.also { remember(modelVersion, sourceHash, it) } == null }
        catch (e: Exception) { StoredRead.isDamage(e) }
    }

    /** Null when the row is not there. Fails as [StoredRead.isDamage] says when its content is unusable. */
    private fun stored(sourceHash: String, modelVersion: String): FloatArray? =
        helper.readableDatabase.rawQuery("SELECT dimensions, vector_ciphertext FROM vectors WHERE source_id_hash = ? AND model_version = ?",
            arrayOf(sourceHash, modelVersion)).use { row ->
            if (!row.moveToFirst()) null
            else VectorMath.decodeStored(decryptRow(row.getBlob(1), sourceHash, modelVersion), row.getInt(0))
        }

    override fun vector(sourceId: String, modelVersion: String): FloatArray? = digest(sourceId).let { hash ->
        remembered(modelVersion, hash) ?: runCatching { stored(hash, modelVersion) }.getOrNull()?.also { remember(modelVersion, hash, it) }
    }

    /** Every readable vector of one model. A row that cannot be decrypted is skipped here; [damaged] has it rebuilt. */
    private inline fun eachRow(modelVersion: String, action: (String, FloatArray) -> Unit) {
        val db = helper.readableDatabase
        db.rawQuery("SELECT source_id_hash, dimensions, vector_ciphertext FROM vectors WHERE model_version = ?", arrayOf(modelVersion)).use { cursor ->
            while (cursor.moveToNext()) {
                val sourceHash = cursor.getString(0)
                // SQLite streams a bounded cursor window; an uncached row no longer opens a second
                // SELECT and cursor window. The cache and full-precision cosine ranking are unchanged.
                val vector = remembered(modelVersion, sourceHash) ?: runCatching {
                    VectorMath.decodeStored(decryptRow(cursor.getBlob(2),sourceHash,modelVersion),cursor.getInt(1))
                }.getOrNull()?.also { remember(modelVersion, sourceHash, it) } ?: continue
                action(sourceHash, vector)
            }
        }
    }

    override fun search(query: FloatArray, modelVersion: String, limit: Int): List<VectorMatch> {
        require(MODEL_VERSION.matches(modelVersion))
        val normalizedQuery = VectorMath.normalized(query)
        val boundedLimit = limit.coerceIn(1,(Runtime.getRuntime().maxMemory()/4096L).coerceIn(1,Int.MAX_VALUE.toLong()).toInt())
        // Keep only the best requested rows while scanning the full eligible index.
        // Decryption remains streaming, and result memory is independent of archive size.
        val matches = java.util.PriorityQueue<VectorMatch>(compareBy{it.similarity})
        eachRow(modelVersion) { sourceHash, stored ->
            if (stored.size == normalizedQuery.size) {
                val score = VectorMath.cosineNormalized(normalizedQuery, stored)
                if (score.isFinite()) {
                    if (matches.size < boundedLimit) matches.add(VectorMatch(sourceHash, score))
                    else if (score > matches.peek().similarity) {
                        matches.poll()
                        matches.add(VectorMatch(sourceHash, score))
                    }
                }
            }
        }
        return matches.sortedByDescending{it.similarity}
    }

    override fun deleteSource(sourceId: String): Int = deleteHashes(listOf(digest(sourceId)))

    override fun retainModelVersions(modelVersions: Set<String>): Int {
        require(modelVersions.isNotEmpty() && modelVersions.all(MODEL_VERSION::matches))
        forgetModelsExcept(modelVersions)
        return helper.writableDatabase.delete("vectors", "model_version NOT IN (" + modelVersions.joinToString(",") { "?" } + ")", modelVersions.toTypedArray())
    }

    override fun clear(): Int = forgetAll().let { helper.writableDatabase.delete("vectors", null, null) }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(keyAlias, null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(
                    keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
            }.generateKey()
    }

    private fun aad(sourceHash: String, modelVersion: String): ByteArray =
        "aksara.vector.v2|$sourceHash|$modelVersion".toByteArray(Charsets.UTF_8)

    /**
     * Rows written before AAD binding remain readable (they are derived data and are rewritten with
     * AAD the next time their source is indexed). A row whose ciphertext was moved to another source
     * or model fails the bound check and is only accepted by the legacy path if it was genuinely legacy.
     */
    private fun decryptRow(payload: ByteArray, sourceHash: String, modelVersion: String): ByteArray =
        try { payloadCipher.decrypt(payload, aad(sourceHash, modelVersion)) }
        catch (_: javax.crypto.AEADBadTagException) { payloadCipher.decrypt(payload) }

    private fun encode(vector: FloatArray): ByteArray =
        ByteBuffer.allocate(vector.size * 4).apply { vector.forEach(::putFloat) }.array()

    private fun digest(value: String): String = VectorMath.sourceHash(value)

    private class IndexDatabase(context: Context) :
        SQLiteOpenHelper(context, "aksara-vector-index-v1.db", null, DATABASE_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE vectors (" +
                    "source_id_hash TEXT PRIMARY KEY NOT NULL," +
                    "model_version TEXT NOT NULL," +
                    "dimensions INTEGER NOT NULL CHECK(dimensions BETWEEN 1 AND 4096)," +
                    "vector_ciphertext BLOB NOT NULL," +
                    "content_hash TEXT NOT NULL DEFAULT '')"
            )
            db.execSQL("CREATE INDEX vectors_model_version ON vectors(model_version)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // The index is derived and safely rebuildable from the encrypted canonical archive.
            // Never migrate unknown vector formats by guessing their embedding model.
            db.execSQL("DROP TABLE IF EXISTS vectors")
            onCreate(db)
        }

        companion object { private const val DATABASE_VERSION = 2 }
    }

    companion object {
        private const val ROW_OVERHEAD_BYTES = 200L
        private val MODEL_VERSION = Regex("[A-Za-z0-9._:-]{1,100}")
    }
}

/** Pure deterministic vector operations, shared by ONNX output and index search. */
internal object VectorMath {
    /** The opaque, stable identifier under which a source id is stored in the derived index. */
    fun sourceHash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).hex()
    /** Existing big-endian storage format; one buffer per vector, not per component. */
    fun decodeStored(bytes: ByteArray, dimensions: Int): FloatArray {
        require(dimensions in 1..4096 && bytes.size == dimensions * 4)
        val buffer = ByteBuffer.wrap(bytes)
        return FloatArray(dimensions) {
            buffer.getFloat().also { value -> require(value.isFinite()) }
        }
    }

    fun normalized(input: FloatArray): FloatArray {
        require(input.isNotEmpty() && input.size <= 4096)
        require(input.all(Float::isFinite))
        var squared = 0.0
        input.forEach { squared += it.toDouble() * it.toDouble() }
        require(squared > 1e-20 && squared.isFinite()) { "Embedding norm is zero or invalid." }
        val norm = kotlin.math.sqrt(squared)
        return FloatArray(input.size) { (input[it] / norm).toFloat() }
    }

    fun cosineNormalized(left: FloatArray, right: FloatArray): Float {
        require(left.isNotEmpty() && left.size == right.size && left.size <= 4096)
        var dot = 0.0
        for (i in left.indices) dot += left[i].toDouble() * right[i].toDouble()
        return dot.toFloat().coerceIn(-1f, 1f)
    }
}
