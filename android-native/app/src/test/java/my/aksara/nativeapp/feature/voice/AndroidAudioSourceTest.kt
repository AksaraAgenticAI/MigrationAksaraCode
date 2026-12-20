package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class AndroidAudioSourceTest {
    private val day = AndroidAudioSource.RECHECK_MS

    @Test fun noVerdictOrOtherBuildKeepsAndroidRecogniser() {
        assertTrue(AndroidAudioSource.supported(null, 0L, "build/a", 1_000L))
        assertTrue(AndroidAudioSource.supported("build/old", 900L, "build/a", 1_000L))
    }

    @Test fun legacyVerdictWithoutTimestampIsReprobed() {
        // Older releases stored a permanent per-build refusal; it must not pin Sherpa forever.
        assertTrue(AndroidAudioSource.supported("build/a", 0L, "build/a", 1_000L))
    }

    @Test fun refusalExpiresAfterRecheckWindow() {
        val at = 10_000L
        assertFalse(AndroidAudioSource.supported("build/a", at, "build/a", at + 1))
        assertFalse(AndroidAudioSource.supported("build/a", at, "build/a", at + day - 1))
        assertTrue(AndroidAudioSource.supported("build/a", at, "build/a", at + day))
        // A clock moved backwards cannot extend the verdict indefinitely.
        assertTrue(AndroidAudioSource.supported("build/a", at, "build/a", at - 1))
    }
}
