package my.aksara.nativeapp.core.storage

import java.io.FileNotFoundException
import javax.crypto.AEADBadTagException
import org.json.JSONException

/** What reading a stored record can mean. "Not there", "unusable" and "not now" must never be confused: only the
 * first two may be replaced or removed. A record that cannot be read now is neither, and reading it throws. */
internal sealed interface Stored<out T> {
    data object Missing : Stored<Nothing>
    data object Damaged : Stored<Nothing>
    data class Value<T>(val value: T) : Stored<T>
}
internal fun <T> Stored<T>.orNull(): T? = (this as? Stored.Value)?.value

internal object StoredRead {
    /** The content itself fails authentication or parsing, so reading it again cannot help. */
    fun isDamage(e: Exception) = e is AEADBadTagException || e is JSONException || e is IllegalArgumentException

    /**
     * Reads a record. Any failure that is not damage is tried once more and then thrown. Android reports a file that
     * cannot be opened now, for example because the process has too many files open, with the same exception as a
     * file that does not exist, so [exists] decides which of the two it was.
     */
    fun <T> of(exists: () -> Boolean, read: () -> T): Stored<T> {
        repeat(2) { attempt ->
            if (!exists()) return Stored.Missing
            try { return Stored.Value(read()) }
            catch (e: FileNotFoundException) { if (!exists()) return Stored.Missing; if (attempt == 1) throw e }
            catch (e: Exception) { if (isDamage(e)) return Stored.Damaged; if (attempt == 1) throw e }
        }
        error("unreachable")
    }
}

/**
 * The one record of an answer that is still being written. [read] and [write] are its encrypted file.
 * It is removed only when the archive has taken over its text, or when its content is certainly unusable.
 */
internal class StreamCheckpoint(private val exists: () -> Boolean, private val read: () -> String,
    private val write: (String) -> Unit, private val delete: () -> Unit) {
    private fun stored(): Stored<StreamingCheckpoint> = StoredRead.of(exists) { StreamingCheckpoint.decode(read()) }

    /** Throws when an earlier record cannot be read now: it may hold the only copy of another answer. */
    fun save(message: Message) {
        val previous = stored().orNull()
        if (previous == null || previous.id != message.id || previous.at != message.at ||
            (message.text.length > previous.text.length && message.text.startsWith(previous.text)))
            write(StreamingCheckpoint(message.id, message.at, message.text).encode())
    }
    /** [messages] with the longer text of the interrupted answer. A record that cannot be read now waits for the next start. */
    fun recover(messages: List<Message>): List<Message> {
        val checkpoint = try { stored().orNull() } catch (_: Exception) { null } ?: return messages
        return messages.map { if (checkpoint.appliesTo(it)) it.copy(text = checkpoint.text) else it }
    }
    /** The archive has just been committed with [messages]. */
    fun settle(messages: List<Message>) {
        val stored = try { stored() } catch (_: Exception) { return }
        when (stored) {
            Stored.Missing -> Unit
            Stored.Damaged -> delete()
            is Stored.Value -> if (messages.none { stored.value.appliesTo(it) }) delete()
        }
    }
}
