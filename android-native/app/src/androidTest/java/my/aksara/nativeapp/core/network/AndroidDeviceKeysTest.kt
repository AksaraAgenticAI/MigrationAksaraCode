package my.aksara.nativeapp.core.network

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.KeyFactory
import java.security.KeyStore
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The real Android Keystore: a key that signs, that the app cannot take out, and that is gone when it is deleted. */
@RunWith(AndroidJUnit4::class)
class AndroidDeviceKeysTest {
    private val name = "aksara.device.test"
    @After fun clean() = AndroidDeviceKeys.delete(name)
    @Test fun theKeyStaysInTheKeystore() {
        val made = AndroidDeviceKeys.create(name, "challenge")
        assertEquals(made.id, AndroidDeviceKeys.find(name)?.id)
        val signature = Base64.getUrlDecoder().decode(made.sign("text"))
        assertTrue(Signature.getInstance("SHA256withECDSA").run {
            initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(made.encoded))); update("text".toByteArray()); verify(signature)
        })
        assertNull(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(name, null).encoded)
        assertNotEquals(made.id, AndroidDeviceKeys.create(name, "another").id)
        AndroidDeviceKeys.delete(name); assertNull(AndroidDeviceKeys.find(name))
    }
}
