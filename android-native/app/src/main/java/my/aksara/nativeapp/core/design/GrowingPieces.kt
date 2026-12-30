package my.aksara.nativeapp.core.design

/** What reaches over an empty line: definitions of links, mathematics, and HTML that does not end there. */
private val reachesFurther=Regex("""(?im)^ {0,3}\[[^\]\n]+]:|<(?:pre|script|style|textarea|!--)""")
private val listMarker=Regex("""^\s*(?:[-+*]|\d{1,9}[.)])(?:\s|$)""")
/** A line that is still being written and may yet become a list. */
private val undecided=Regex("""^(?:[-+*]{1,2}|\d{1,9}[.)]?)$""")

/**
 * An append-aware partitioner for a growing Markdown text. Complete lines are
 * scanned only once; an unfinished line is deliberately speculative until
 * its newline arrives. Earlier paragraphs can be rejoined by a future
 * reference definition, math delimiter or multiline HTML, so the original
 * conservative whole-text fallback remains in force.
 *
 * The source is still the authoritative immutable String. An unexpected
 * replacement (including table/code segmentation changes) resets this cursor.
 * No mutable result escapes, and the cursor retains no older source versions.
 */
internal class GrowingPiecesCursor {
    private data class Scan(
        var start: Int = 0,
        var end: Int = 0,
        var afterEmpty: Boolean = false,
        var list: Boolean = false,
        var fence: String? = null
    )

    private var previous = ""
    private var result: List<String> = listOf("")
    private var cursor = 0
    private var scan = Scan()
    private val closed = ArrayList<String>()
    private var whole = false

    // Deterministic diagnostic for tests; excludes the immutable-prefix check.
    internal var scannedChars: Long = 0L
        private set
    // Only boundaries established by complete lines, never speculative EOF splits.
    internal val settledCount get()=closed.size
    internal val settledEnd get()=scan.start

    fun split(source: String): List<String> {
        if (source == previous) return result
        if (!source.startsWith(previous)) reset()
        val suffix = source.substring(cursor)
        scannedChars += suffix.length
        // Each cross-block sentinel is contained within a line. Start with
        // the last unfinished line so fragmented delimiters are detected.
        if (!whole) whole = chatMathCandidate(suffix) || reachesFurther.containsMatchIn(suffix)
        if (whole) {
            // Once admitted, appending cannot invalidate a sentinel; only a
            // replacement can. Do not keep the redundant split paragraphs.
            closed.clear()
            cursor = source.length
            previous = source
            return listOf(source).also { result = it }
        }

        while (cursor < source.length) {
            val stop = source.indexOf('\n',cursor).takeIf { it >= 0 } ?: break
            consumeLine(source,cursor,stop,false,scan,closed)
            cursor = stop + 1
        }
        val tentative = scan.copy()
        val pieces = ArrayList<String>(closed.size + 2)
        pieces.addAll(closed)
        if (cursor < source.length) consumeLine(source,cursor,source.length,true,tentative,pieces)
        pieces.add(source.substring(tentative.start))
        previous = source
        return pieces.also { result = it }
    }

    private fun reset() {
        previous = ""
        result = listOf("")
        cursor = 0
        scan = Scan()
        closed.clear()
        whole = false
    }

    private fun consumeLine(source: String, at: Int, stop: Int, atEnd: Boolean, state: Scan, pieces: MutableList<String>) {
        val line = source.substring(at,stop).removeSuffix("\r")
        val code = state.fence
        if (line.isBlank()) {
            if (code == null) state.afterEmpty = true
        } else {
            val body = line.trimStart()
            if (code != null) {
                if (body.startsWith(code) && body.trimEnd().all { it == code[0] }) state.fence = null
            } else {
                val marked = listMarker.containsMatchIn(line)
                if (state.afterEmpty && state.end > state.start && !line[0].isWhitespace() &&
                    !(marked && state.list) && !(atEnd && undecided.matches(line.trimEnd()))) {
                    pieces += source.substring(state.start,state.end)
                    state.start = at
                    state.list = false
                }
                if (marked) state.list = true
                if (body.startsWith("```") || body.startsWith("~~~")) state.fence = body.takeWhile { it == body[0] }
            }
            state.afterEmpty = false
            state.end = at + line.length
        }
    }
}

/** Same conservative partition for callers that have no existing cursor. */
internal fun growingPieces(source: String): List<String> = GrowingPiecesCursor().split(source)
