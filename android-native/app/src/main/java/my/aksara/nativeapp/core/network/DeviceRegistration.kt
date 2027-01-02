package my.aksara.nativeapp.core.network

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import okhttp3.Request
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject

/**
 * Who this phone is to the Aksara gateway: a key that Android makes inside the phone's secure hardware and never gives out. It is not
 * a login, and nothing about the person or the phone is sent: no name, account, serial number or other identifier of the device.
 *
 * The hardware key vouches once an hour for a session key that lives only in memory. The session key signs every request, which
 * takes well under a millisecond, where the secure chip alone can need several hundred. gateway/netlify/functions/lib/aksara-device.js
 * is the other side; contracts/aksara-device-proof.json holds the texts both of them sign.
 */
internal object DeviceProof {
    const val HEADER = "X-Aksara-Proof"
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    fun encode(bytes: ByteArray): String = encoder.encodeToString(bytes)
    fun hash(bytes: ByteArray): String = encode(MessageDigest.getInstance("SHA-256").digest(bytes))
    fun statement(action: String, vararg parts: String) = (listOf("aksara-$action-1") + parts).joinToString("\n")
    fun requestStatement(method: String, path: String, token: String, at: Long, nonce: String, body: ByteArray) =
        statement("request", method, path, hash(token.toByteArray()), at.toString(), nonce, hash(body))
    fun sign(key: PrivateKey, text: String): String =
        encode(Signature.getInstance("SHA256withECDSA").run { initSign(key); update(text.toByteArray()); sign() })
    fun nonce(): String = encode(ByteArray(16).also(random::nextBytes))
    fun sessionKey(): KeyPair = KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1")); generateKeyPair() }
}

/** The hardware keys, by the name they have on this phone. Two names, so that a new key can take over while the old one still exists. */
internal interface DeviceKeys {
    /** The public key in X.509 form, its certificates, and a way to sign with it. */
    class Key(val name: String, val encoded: ByteArray, val certificates: List<ByteArray>, val sign: (String) -> String) {
        val publicKey get() = DeviceProof.encode(encoded)
        val id get() = DeviceProof.hash(encoded)
    }
    fun find(name: String): Key?
    /** Replaces the key of this name. [challenge] is part of what the hardware certifies. */
    fun create(name: String, challenge: String): Key
    fun delete(name: String)
}

internal object AndroidDeviceKeys : DeviceKeys {
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    override fun find(name: String): DeviceKeys.Key? = runCatching {
        val store = store()
        val key = store.getKey(name, null) as? PrivateKey ?: return null
        val chain = store.getCertificateChain(name).orEmpty().toList()
        DeviceKeys.Key(name, chain.first().publicKey.encoded, chain.map { it.encoded }) { DeviceProof.sign(key, it) }
    }.getOrNull()
    override fun create(name: String, challenge: String): DeviceKeys.Key {
        delete(name)
        // A separate secure chip where there is one, the phone's secure processor otherwise. Some phones refuse to certify a key.
        for ((chip, certified) in listOf(true to true, false to true, false to false)) {
            val made = runCatching {
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
                    initialize(KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256).setIsStrongBoxBacked(chip)
                        .apply { if (certified) setAttestationChallenge(challenge.toByteArray()) }.build())
                    generateKeyPair()
                }
            }
            if (made.isSuccess) find(name)?.let { return it }
            delete(name)
        }
        error("No device key")
    }
    override fun delete(name: String) { runCatching { store().deleteEntry(name) } }
}

/** One phone's registration: it enrolls, renews every hour, changes its key twice a year and can end itself. */
internal class DeviceRegistration(
    private val prefs: SharedPreferences, private val keys: DeviceKeys, private val elapsedSeconds: () -> Long,
    private val send: (JSONObject) -> Reply?,
) {
    data class Reply(val status: Int, val body: JSONObject)
    class Session(val token: String, val keys: KeyPair, val expiresAt: Long, private val offset: Long, private val elapsedSeconds: () -> Long) {
        fun fresh(margin: Long = 0) = elapsedSeconds() + margin < expiresAt
        /** The gateway's time, so that a wrong clock on the phone changes nothing. */
        fun now() = offset + elapsedSeconds()
    }
    sealed interface Outcome {
        class Ready(val session: Session) : Outcome
        /** A gateway from before registration, or one that has no identity switched on. */
        class Older(val token: String?) : Outcome
        /** The operator ended this phone's access. It is not registered again behind their back, and its key waits in case they restore it. */
        data object Ended : Outcome
        data object Failed : Outcome
    }
    private var offset: Long? = null

    private fun ask(body: JSONObject): Reply? = send(body)?.also { reply ->
        reply.body.optLong("serverTime").takeIf { it > 0 }?.let { offset = it - elapsedSeconds() }
    }
    private fun ready(reply: Reply, session: KeyPair): Outcome {
        val token = reply.body.optString("token")
        if (reply.status != 200 || !token.startsWith("v2.") || token.length > 200) return Outcome.Failed
        return Outcome.Ready(Session(token, session, elapsedSeconds() + reply.body.optLong("expiresInSeconds", 0).coerceIn(0, 86_400),
            offset ?: return Outcome.Failed, elapsedSeconds))
    }

    @Synchronized fun connect(): Outcome {
        val key = prefs.getString(CURRENT, null)?.let(keys::find) ?: return enroll()
        val session = DeviceProof.sessionKey()
        var reply = renew(key, session) ?: return Outcome.Failed
        if (reply.code == "DEVICE_REVOKED") {
            // The answer to a change of key may have been lost after the gateway had made it.
            val next = prefs.getString(NEXT, null)?.let(keys::find)
            if (next != null) {
                reply = renew(next, session) ?: return Outcome.Failed
                if (reply.status == 200) moved(key, next)
            }
        }
        return when {
            reply.code == "DEVICE_UNKNOWN" -> { keys.delete(key.name); prefs.edit().remove(CURRENT).remove(NEXT).apply(); enroll() }
            reply.code == "DEVICE_REVOKED" -> Outcome.Ended
            reply.status == 200 && reply.body.optString("mode") == "off" -> Outcome.Older(null)
            reply.status == 200 && !reply.body.optString("token").startsWith("v2.") -> Outcome.Older(reply.body.optString("token").takeIf(::older))
            else -> ready(reply, session).let { if (it is Outcome.Ready && due()) rotate() ?: it else it }
        }
    }
    private val Reply.code get() = body.optString("code")
    private fun renew(key: DeviceKeys.Key, session: KeyPair): Reply? {
        val public = session.public.encoded
        fun once(): Reply? {
            val at = offset?.plus(elapsedSeconds()) ?: (System.currentTimeMillis() / 1000)
            return ask(JSONObject().put("action", "renew").put("at", at).put("key", key.publicKey).put("session", DeviceProof.encode(public))
                .put("signature", key.sign(DeviceProof.statement("renew", at.toString(), key.id, DeviceProof.hash(public)))))
        }
        val first = once()
        return if (first?.code == "DEVICE_CLOCK") once() else first
    }
    private fun enroll(): Outcome {
        val asked = ask(JSONObject().put("action", "challenge")) ?: return Outcome.Failed
        val challenge = asked.body.optString("challenge")
        if (challenge.isEmpty()) return if (asked.status == 200) Outcome.Older(asked.body.optString("token").takeIf(::older)) else Outcome.Failed
        val name = NAMES[0]
        val session = DeviceProof.sessionKey(); val public = session.public.encoded
        val key = keys.create(name, challenge)
        val reply = ask(JSONObject().put("action", "enroll").put("challenge", challenge).put("key", key.publicKey).put("session", DeviceProof.encode(public))
            .put("attestation", certificates(key)).put("signature", key.sign(DeviceProof.statement("enroll", challenge, key.id, DeviceProof.hash(public))))) ?: return Outcome.Failed
        return ready(reply, session).also { if (it is Outcome.Ready) prefs.edit().putString(CURRENT, name).remove(NEXT).putLong(SINCE, it.session.now()).apply() }
    }
    private fun certificates(key: DeviceKeys.Key) = JSONArray().apply { key.certificates.forEach { put(Base64.getEncoder().encodeToString(it)) } }
    private fun due() = offset?.let { it + elapsedSeconds() - prefs.getLong(SINCE, 0) > ROTATE_SECONDS } == true
    /** A new key that the old one vouches for. Null leaves everything as it was, and the next hour tries again. */
    private fun rotate(): Outcome? = runCatching {
        val old = prefs.getString(CURRENT, null)?.let(keys::find) ?: return null
        val challenge = ask(JSONObject().put("action", "challenge"))?.body?.optString("challenge").orEmpty().ifEmpty { return null }
        val next = keys.create(NAMES.first { it != old.name }, challenge)
        // Written first: after this the phone finds its way back whatever happens to the answer.
        prefs.edit().putString(NEXT, next.name).commit()
        val session = DeviceProof.sessionKey(); val public = session.public.encoded
        val text = DeviceProof.statement("rotate", challenge, old.id, next.id, DeviceProof.hash(public))
        val reply = ask(JSONObject().put("action", "rotate").put("challenge", challenge).put("key", old.publicKey).put("nextKey", next.publicKey)
            .put("session", DeviceProof.encode(public)).put("attestation", certificates(next)).put("signature", old.sign(text)).put("nextSignature", next.sign(text))) ?: return null
        (ready(reply, session) as? Outcome.Ready)?.also { moved(old, next) }
    }.getOrNull()
    private fun moved(old: DeviceKeys.Key, next: DeviceKeys.Key) {
        prefs.edit().putString(CURRENT, next.name).remove(NEXT).putLong(SINCE, offset?.plus(elapsedSeconds()) ?: 0).commit()
        keys.delete(old.name)
    }
    /**
     * The person's own choice: the keys leave this phone whatever happens, and the next use registers it as a new one.
     * True when the gateway also confirmed that the old key is worth nothing any more.
     */
    @Synchronized fun erase(): Boolean = try { runCatching { revoke() }.getOrDefault(false) } finally {
        NAMES.forEach(keys::delete)
        prefs.edit().remove(CURRENT).remove(NEXT).remove(SINCE).commit()
    }
    private fun revoke(): Boolean {
        val key = prefs.getString(CURRENT, null)?.let(keys::find) ?: return false
        fun once(): Reply? {
            val at = offset?.plus(elapsedSeconds()) ?: (System.currentTimeMillis() / 1000)
            return ask(JSONObject().put("action", "revoke").put("at", at).put("key", key.publicKey)
                .put("signature", key.sign(DeviceProof.statement("revoke", at.toString(), key.id))))
        }
        val reply = once()?.let { if (it.code == "DEVICE_CLOCK") once() else it } ?: return false
        return reply.body.optBoolean("revoked") || reply.code == "DEVICE_UNKNOWN"
    }
    companion object {
        private const val CURRENT = "device_key"; private const val NEXT = "device_next_key"
        private const val SINCE = "device_since"
        internal const val ROTATE_SECONDS = 180L * 86_400
        internal val NAMES = listOf("aksara.device.a", "aksara.device.b")
        fun older(token: String) = token.startsWith("v1.") && token.length <= 200
        /** The request with the proof that it comes from this phone, now, with this body. */
        fun signed(request: Request, session: Session): Request {
            val body = request.body?.let { Buffer().also(it::writeTo).readByteArray() } ?: ByteArray(0)
            val at = session.now(); val nonce = DeviceProof.nonce()
            val signature = DeviceProof.sign(session.keys.private, DeviceProof.requestStatement(request.method, request.url.encodedPath, session.token, at, nonce, body))
            return request.newBuilder().header(InstallationToken.HEADER, session.token)
                .header(DeviceProof.HEADER, listOf("p1", DeviceProof.encode(session.keys.public.encoded), at.toString(), nonce, signature).joinToString(".")).build()
        }
    }
}
