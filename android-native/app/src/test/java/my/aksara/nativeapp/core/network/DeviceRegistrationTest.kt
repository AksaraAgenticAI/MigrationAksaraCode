package my.aksara.nativeapp.core.network

import android.content.SharedPreferences
import java.io.File
import java.lang.reflect.Proxy
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** A phone without Android: preferences in memory, keys in software, and a gateway that checks every signature. */
internal object DeviceRegistrationFixture {
    fun verified(key: String, text: String, signature: String) = Signature.getInstance("SHA256withECDSA").run {
        initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getUrlDecoder().decode(key))))
        update(text.toByteArray()); verify(Base64.getUrlDecoder().decode(signature))
    }
    fun preferences(values: MutableMap<String, Any>): SharedPreferences {
        fun <T> proxy(type: Class<T>, call: (String, Array<Any?>) -> Any?): T = type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, a -> call(m.name, a ?: emptyArray()) })!!
        return proxy(SharedPreferences::class.java) { name, a ->
            if (name != "edit") return@proxy values[a[0]] ?: a[1]
            val edits = linkedMapOf<String, Any?>(); lateinit var editor: SharedPreferences.Editor
            editor = proxy(SharedPreferences.Editor::class.java) { action, b ->
                when {
                    action == "remove" -> { edits[b[0] as String] = null; editor }
                    action.startsWith("put") -> { edits[b[0] as String] = b[1]; editor }
                    else -> { edits.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }; if (action == "commit") true else null }
                }
            }
            editor
        }
    }
    class Keys : DeviceKeys {
        val made = mutableMapOf<String, DeviceKeys.Key>()
        override fun find(name: String) = made[name]
        override fun create(name: String, challenge: String): DeviceKeys.Key {
            val pair = DeviceProof.sessionKey()
            return DeviceKeys.Key(name, pair.public.encoded, emptyList()) { DeviceProof.sign(pair.private, it) }.also { made[name] = it }
        }
        override fun delete(name: String) { made.remove(name) }
    }
    /** Checks every signature the way the gateway does, and keeps the state of each device. */
    class Gateway {
        var time = 1_798_800_000L; val states = mutableMapOf<String, String>(); val actions = mutableListOf<String>(); var lose: String? = null
        fun answer(body: JSONObject): DeviceRegistration.Reply? {
            val action = body.getString("action").also(actions::add)
            fun reply(status: Int, vararg fields: Pair<String, Any>) = DeviceRegistration.Reply(status, JSONObject().put("mode", "enforce").put("serverTime", time).apply { fields.forEach { put(it.first, it.second) } })
            fun id(name: String) = DeviceProof.hash(Base64.getUrlDecoder().decode(body.getString(name)))
            if (action == "challenge") return reply(200, "challenge" to "c.$time")
            val parts = when (action) {
                "enroll" -> listOf(body.getString("challenge"), id("key"), id("session"))
                "renew" -> listOf(body.getLong("at").toString(), id("key"), id("session"))
                "rotate" -> listOf(body.getString("challenge"), id("key"), id("nextKey"), id("session"))
                else -> listOf(body.getLong("at").toString(), id("key"))
            }
            val text = DeviceProof.statement(action, *parts.toTypedArray())
            assertTrue(action, verified(body.getString("key"), text, body.getString("signature")))
            if (action == "renew" || action == "revoke") if (kotlin.math.abs(body.getLong("at") - time) > 600) return reply(401, "code" to "DEVICE_CLOCK")
            var device = id("key")
            if (action == "enroll") states[device] = "active"
            when (states[device]) { null -> return reply(404, "code" to "DEVICE_UNKNOWN"); "active" -> Unit; else -> return reply(403, "code" to "DEVICE_REVOKED") }
            if (action == "revoke") { states[device] = "revoked"; return reply(200, "revoked" to true) }
            if (action == "rotate") {
                assertTrue(verified(body.getString("nextKey"), text, body.getString("nextSignature")))
                states[device] = "rotated"; device = id("nextKey"); states[device] = "active"
            }
            if (lose == action) { lose = null; return null }
            return reply(200, "token" to "v2.$device.${actions.size}", "expiresInSeconds" to 3600)
        }
    }
}

class DeviceRegistrationTest {
    private fun verified(key: String, text: String, signature: String) = DeviceRegistrationFixture.verified(key, text, signature)
    private val contract = JSONObject(listOf("../../contracts/aksara-device-proof.json", "contracts/aksara-device-proof.json")
        .map(::File).first(File::isFile).readText())
    private val values = mutableMapOf<String, Any>(); private val keys = DeviceRegistrationFixture.Keys(); private val gateway = DeviceRegistrationFixture.Gateway(); private var clock = 50L
    private fun registration(send: (JSONObject) -> DeviceRegistration.Reply? = gateway::answer) = DeviceRegistration(DeviceRegistrationFixture.preferences(values), keys, { clock }, send)
    private fun DeviceRegistration.Outcome.session() = (this as DeviceRegistration.Outcome.Ready).session
    private fun pass(seconds: Long) { clock += seconds; gateway.time += seconds }

    @Test fun theGatewayAndThePhoneSignTheSameTexts() {
        val r = contract.getJSONObject("request"); val text = r.getString("statement")
        assertEquals(text, DeviceProof.requestStatement(r.getString("method"), r.getString("path"), r.getString("token"), r.getString("at").toLong(), r.getString("nonce"), r.getString("body").toByteArray()))
        contract.getJSONArray("signatures").let { rows -> for (i in 0 until rows.length()) rows.getJSONObject(i).let { assertTrue(it.getString("madeBy"), verified(it.getString("key"), text, it.getString("signature"))) } }
        contract.getJSONArray("statements").let { rows -> assertEquals(4, rows.length()); for (i in 0 until rows.length()) rows.getJSONObject(i).let { row ->
            val parts = row.getJSONArray("parts"); assertEquals(row.getString("statement"), DeviceProof.statement(row.getString("action"), *Array(parts.length(), parts::getString)))
        } }
    }
    @Test fun aPhoneRegistersOnceAndThenOnlyRenews() {
        val first = registration().connect().session(); pass(3000); val second = registration().connect().session()
        assertEquals(listOf("challenge", "enroll"), gateway.actions.take(2)); assertTrue(gateway.actions.drop(2).let { it.isNotEmpty() && it.all("renew"::equals) })
        assertNotEquals(first.token, second.token); assertEquals(1, gateway.states.size)
        assertEquals(gateway.time, second.now()); assertTrue(second.fresh(600)); pass(3600); assertFalse(second.fresh())
    }
    @Test fun everyRequestIsSignedAnewForItsOwnBody() {
        val session = registration().connect().session()
        val request = Request.Builder().url("https://gateway.test/api/aksara-native-stream?x=1").post("{\"a\":1}".toRequestBody()).build()
        val proofs = List(2) { DeviceRegistration.signed(request, session) }.map { signed ->
            assertEquals(session.token, signed.header(InstallationToken.HEADER))
            val (version, key, at, nonce, signature) = signed.header(DeviceProof.HEADER)!!.split(".")
            assertEquals("p1", version)
            assertTrue(verified(key, DeviceProof.requestStatement("POST", "/api/aksara-native-stream", session.token, at.toLong(), nonce, "{\"a\":1}".toByteArray()), signature))
            nonce
        }
        assertEquals(2, proofs.toSet().size)
    }
    @Test fun theKeyIsReplacedTwiceAYearAndALostAnswerLosesNothing() {
        registration().connect(); val old = gateway.states.keys.single()
        pass(DeviceRegistration.ROTATE_SECONDS + 10); gateway.lose = "rotate"
        assertTrue(registration().connect() is DeviceRegistration.Outcome.Ready) // The renewed access of the old key is still an answer.
        assertEquals("rotated", gateway.states[old]); assertEquals(2, keys.made.size)
        // No network in the middle of finding the new key is not the end of this phone.
        var refused = false
        assertSame(DeviceRegistration.Outcome.Failed, registration { if (refused) null else gateway.answer(it).also { reply -> refused = reply?.status == 403 } }.connect())
        val found = registration().connect().session()
        assertEquals(gateway.states.entries.single { it.value == "active" }.key, found.token.split(".")[1]); assertEquals(1, keys.made.size)
    }
    @Test fun anEndedPhoneDoesNotRegisterItselfAgainAndCanBeRestored() {
        registration().connect(); val device = gateway.states.keys.single(); gateway.states[device] = "revoked"
        repeat(2) { assertSame(DeviceRegistration.Outcome.Ended, registration().connect()) }
        assertEquals(1, gateway.actions.count { it == "enroll" })
        gateway.states[device] = "active"; assertTrue(registration().connect() is DeviceRegistration.Outcome.Ready)
    }
    @Test fun aGatewayThatForgotThePhoneGetsANewKey() {
        registration().connect(); val device = gateway.states.keys.single(); gateway.states.clear()
        registration().connect().session(); assertNotEquals(device, gateway.states.keys.single())
    }
    @Test fun deletingEndsTheKeyAndRemovesItEvenWithoutNetwork() {
        val first = registration(); first.connect(); assertTrue(first.erase())
        assertEquals("revoked", gateway.states.values.single()); assertTrue(keys.made.isEmpty() && values.isEmpty())
        registration().connect().session(); assertFalse(registration { null }.erase()); assertTrue(keys.made.isEmpty() && values.isEmpty())
    }
    @Test fun anOlderGatewayStillAnswersWithItsOwnToken() {
        val reply = { body: JSONObject -> DeviceRegistration.Reply(200, body) }
        assertEquals("v1.a.b.c", (registration { reply(JSONObject().put("mode", "enforce").put("token", "v1.a.b.c")) }.connect() as DeviceRegistration.Outcome.Older).token)
        assertNull((registration { reply(JSONObject().put("mode", "off")) }.connect() as DeviceRegistration.Outcome.Older).token)
        assertSame(DeviceRegistration.Outcome.Failed, registration { null }.connect()); assertTrue(keys.made.isEmpty())
    }
}
