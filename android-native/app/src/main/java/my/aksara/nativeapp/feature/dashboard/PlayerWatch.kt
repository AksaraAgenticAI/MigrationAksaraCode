package my.aksara.nativeapp.feature.dashboard

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * How long the island may rest before it reads again. A player says itself when something changes, so a song that simply
 * goes on is read seldom. Work with a progress, a pause and an end that is shown for a moment have nobody who tells.
 */
internal fun islandRestMs(entries: List<IntegratedEntry>): Long = when {
    entries.isEmpty() -> 2_000L
    entries.all { it.activity.media?.playing == true || it.activity.background } && entries.any { it.session != null } -> 3_000L
    else -> 1_000L
}

/** Hears from the players that are open now. */
private class PlayerWatch(private val context: Context, private val changed: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val open = HashMap<MediaSession.Token, MediaController>()
    private val heard = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
        override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
        override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) = changed()
        // Mochy answers with the words of the song here.
        override fun onExtrasChanged(extras: Bundle?) = changed()
        override fun onSessionDestroyed() = changed()
    }
    fun follow(tokens: Set<MediaSession.Token>) {
        (open.keys - tokens).forEach { open.remove(it)?.unregisterCallback(heard) }
        (tokens - open.keys).forEach { token ->
            runCatching { MediaController(context, token).also { it.registerCallback(heard, main) } }.getOrNull()?.let { open[token] = it }
        }
    }
}

/** Reads what the integrated apps do until it is cancelled: at once when a player changes, else after a rest. */
internal suspend fun followIntegrated(context: Context, inside: String? = null, show: (List<IntegratedEntry>) -> Unit) {
    val signal = Channel<Unit>(Channel.CONFLATED)
    val players = PlayerWatch(context) { signal.trySend(Unit) }
    try {
        while (true) {
            val read = withContext(Dispatchers.Default) { readIntegrated(context, inside) }
            show(read)
            players.follow(read.mapNotNullTo(HashSet()) { it.session })
            // One change of song comes as several reports.
            if (withTimeoutOrNull(islandRestMs(read)) { signal.receive() } != null) delay(120L)
        }
    } finally { players.follow(emptySet()) }
}
