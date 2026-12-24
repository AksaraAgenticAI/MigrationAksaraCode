package my.aksara.nativeapp.core.design

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.SystemClock
import my.aksara.nativeapp.R

/** The interactions that genuinely benefit from sound. Ordinary taps stay silent; their haptic is enough.
 * A Dashboard card opens a page or an app and sounds like the selector that changes the workspace. */
internal enum class AksaraSound(val resource: Int, val volume: Float) {
    SEND(R.raw.aksara_sfx_send, .7f),
    COMPLETE(R.raw.aksara_sfx_complete, .55f),
    DASHBOARD(R.raw.aksara_sfx_dashboard, .7f),
    DIALOG_OPEN(R.raw.aksara_sfx_dialog_open, .5f),
    DIALOG_CLOSE(R.raw.aksara_sfx_dialog_close, .5f),
    SWITCH(R.raw.aksara_sfx_switch, .65f),
    COPY(R.raw.aksara_sfx_copy, .6f),
    TOGGLE(R.raw.aksara_sfx_toggle, .6f),
    ERROR(R.raw.aksara_sfx_error, .45f),
}

/** Why a sound is not played; pure, so the suppression rules are testable without audio hardware. */
internal object AksaraSoundPolicy {
    const val SAME_SOUND_GAP_MS = 120L
    const val ANY_SOUND_GAP_MS = 45L
    fun allowed(enabled: Boolean, ringerNormal: Boolean, inCall: Boolean, recording: Boolean,
                now: Long, lastSame: Long, lastAny: Long): Boolean =
        enabled && ringerNormal && !inCall && !recording &&
            now - lastSame >= SAME_SOUND_GAP_MS && now - lastAny >= ANY_SOUND_GAP_MS
}

/**
 * Interaction sound and haptic preferences plus one low-latency SoundPool.
 *
 * Sounds use the sonification usage, so they follow the system UI volume, never request audio focus and never pause
 * music or speech. They are skipped in silent/vibrate mode, during calls and while any microphone capture is active
 * (dictation, voice notes, voice chat, recognition, Live Translation), and repeated triggers are coalesced. A clip
 * that has not finished loading is skipped rather than played late.
 */
internal object AksaraFeedback {
    @Volatile var soundEnabled = true
    @Volatile var hapticEnabled = true
    private var pool: SoundPool? = null
    private var audio: AudioManager? = null
    private val ids = IntArray(AksaraSound.entries.size)
    private val loaded = BooleanArray(AksaraSound.entries.size)
    private val lastPlayed = LongArray(AksaraSound.entries.size) { -10_000L }
    private var lastAny = -10_000L

    @Synchronized private fun ensure(context: Context): SoundPool {
        pool?.let { return it }
        val app = context.applicationContext
        audio = app.getSystemService(AudioManager::class.java)
        val created = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        created.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) synchronized(this) { ids.indexOf(sampleId).takeIf { it >= 0 }?.let { loaded[it] = true } }
        }
        AksaraSound.entries.forEach { ids[it.ordinal] = created.load(app, it.resource, 1) }
        pool = created
        return created
    }

    /** Loads the short clips ahead of the first interaction so the first sound is not late. */
    fun prepare(context: Context) { if (soundEnabled) ensure(context) }

    fun play(context: Context, sound: AksaraSound) {
        if (!soundEnabled) return
        val sounds = ensure(context)
        val manager = audio ?: return
        val now = SystemClock.uptimeMillis()
        val recording = runCatching { manager.activeRecordingConfigurations.isNotEmpty() }.getOrDefault(false) ||
            my.aksara.nativeapp.feature.voice.VoiceCaptureOwner.lease.active
        // Any mode other than normal is telephony or communication: ringing, a call, VoIP, call screening or redirect.
        val inCall = manager.mode != AudioManager.MODE_NORMAL
        synchronized(this) {
            if (!AksaraSoundPolicy.allowed(true, manager.ringerMode == AudioManager.RINGER_MODE_NORMAL, inCall, recording,
                    now, lastPlayed[sound.ordinal], lastAny)) return
            if (!loaded[sound.ordinal]) return
            lastPlayed[sound.ordinal] = now; lastAny = now
        }
        sounds.play(ids[sound.ordinal], sound.volume, sound.volume, 1, 0, 1f)
    }

    /** Sound Effect OFF frees the pool; it is rebuilt on the next enabled interaction. */
    @Synchronized fun setSound(enabled: Boolean) {
        soundEnabled = enabled
        if (!enabled) { pool?.release(); pool = null; loaded.fill(false) }
    }
}
