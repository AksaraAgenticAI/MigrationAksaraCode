package my.aksara.nativeapp.feature.chat

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * A CSV or TSV file as a request carries it. A model cannot add up rows that it never received, and is unreliable with
 * the ones that it did, so everything that needs the whole table is calculated here from every row. When the file is
 * too long, whole rows from its start go with it, and the request says how many of how many they are.
 */
internal class DocumentTable private constructor(
    private val text: String, private val columns: List<Column>, private val headed: Boolean,
    /** Where each record ends, the header included. Rows inside quotes do not end a record. */
    private val ends: IntArray, private val uneven: Int, private val blank: Int) {

    val rows get() = ends.size - if (headed) 1 else 0

    internal class Column(val name: String) {
        var empty = 0; var filled = 0
        private var numeric = true
        private var sum = BigDecimal.ZERO; private var min: BigDecimal? = null; private var max: BigDecimal? = null
        fun add(cell: String) {
            if (cell.isEmpty()) { empty++; return }
            filled++
            if (!numeric) return
            val value = number(cell) ?: run { numeric = false; return }
            sum += value; min = min?.min(value) ?: value; max = max?.max(value) ?: value
        }
        fun described(): String {
            val state = "\"$name\": $filled filled, $empty empty"
            if (!numeric || filled == 0) return state
            val mean = sum.divide(BigDecimal(filled), MathContext.DECIMAL128)
            val exact = mean.multiply(BigDecimal(filled)).compareTo(sum) == 0
            return state + ", sum ${plain(sum)}, mean ${plain(mean, exact)}, min ${plain(min!!)}, max ${plain(max!!)}"
        }
        /**
         * Written so that a calculated figure cannot be taken for a card or account number, which would keep the file on
         * the phone. A figure that is not the exact one says so.
         */
        private fun plain(value: BigDecimal, exact: Boolean = true): String {
            val short = if (value.scale() > MAX_DIGITS) value.setScale(MAX_DIGITS, RoundingMode.HALF_EVEN) else value
            return digits(short) + if (exact && short.compareTo(value) == 0) "" else " (rounded)"
        }
        private fun digits(short: BigDecimal): String {
            if (short.signum() == 0) return "0"
            val text = short.stripTrailingZeros().toPlainString()
            return if (short.precision() - short.scale() <= MAX_DIGITS) text
                else text.substringBefore('.').reversed().chunked(3).joinToString(",").reversed().replace("-,", "-") + if ('.' in text) "." + text.substringAfter('.') else ""
        }
    }

    private fun profile(sent: Int) = buildString {
        append(MARKER).append(": ").append(rows).append(" rows, ").append(columns.size).append(" columns. ")
        if (sent < rows) append("Only the first ").append(sent).append(" rows follow; ").append(rows - sent)
            .append(" rows are not included. The figures below cover all ").append(rows).append(" rows; a total of the rows that follow would be wrong.")
        else append("The figures below and the rows that follow are complete.")
        if (!headed) append(" The file has no line of column names.")
        if (blank > 0) append(' ').append(blank).append(" of the rows have only empty cells.")
        if (uneven > 0) append(' ').append(uneven).append(" rows have a different number of cells and are not part of the figures.")
        append("]\n")
        columns.take(MAX_COLUMNS).forEach { append(it.described()).append('\n') }
        if (columns.size > MAX_COLUMNS) append(columns.size - MAX_COLUMNS).append(" more columns have no figures here.\n")
        append('\n')
    }

    /** At most [maxChars]: the figures of the whole table, then as many complete rows as fit. */
    fun render(maxChars: Int): String {
        val whole = profile(rows)
        if (whole.length + text.length <= maxChars) return whole + text
        // Everything that was read fits, only the figures do not: a complete table needs no excerpt.
        if (text.length <= maxChars) return text
        val room = maxChars - profile(0).length - DIGITS
        val fit = ends.count { it <= room }
        val sent = (fit - if (headed) 1 else 0).coerceAtLeast(0)
        return profile(sent) + if (fit == 0) "" else text.substring(0, ends[fit - 1])
    }

    companion object {
        /** The gateway recognises this and does not calculate again from the rows that follow. */
        const val MARKER = "[Table calculated on the phone from the whole file"
        private const val MAX_COLUMNS = 30
        /** The number of rows sent is known only after the text that states it. */
        private const val DIGITS = 40
        /** Longer than this it is the number of a card, an account or a record. Its smallest and largest are nobody's business. */
        private const val MAX_DIGITS = 12
        private val NUMBER = Regex("[+-]?(?:\\d{1,$MAX_DIGITS}(?:\\.\\d{1,30})?|\\.\\d{1,30})")
        private val BREAKS = Regex("[\\p{Cntrl}\"]+")

        fun named(name: String) = name.endsWith(".csv", true) || name.endsWith(".tsv", true)
        private fun number(cell: String) = if (NUMBER.matches(cell)) BigDecimal(cell) else null

        /** Null when this is not a table that can be read without guessing, for example when a quote is never closed. */
        fun read(source: String, tabs: Boolean): DocumentTable? {
            val text = source.removePrefix("\uFEFF")
            val delimiter = if (tabs) '\t' else delimiter(text)
            val ends = ArrayList<Int>()
            var columns: List<Column> = emptyList(); var headed = false; var uneven = 0; var blank = 0
            fun take(cells: List<String>, end: Int, quotes: Boolean) {
                val empty = cells.all(String::isEmpty)
                // A line with nothing on it is no record. One with separators or quotes is, however empty its cells are;
                // only before the column names it is mere spacing.
                if (empty && (ends.isEmpty() || cells.size == 1 && !quotes)) return
                if (ends.isEmpty()) {
                    headed = cells.none { number(it) != null }
                    columns = cells.mapIndexed { i, cell -> Column(if (headed) cell.replace(BREAKS, " ").trim().take(80) else "column ${i + 1}") }
                }
                val names = ends.isEmpty() && headed
                ends += end
                if (names) return
                if (empty) blank++
                if (cells.size != columns.size) uneven++ else cells.forEachIndexed { i, cell -> columns[i].add(cell) }
            }
            var cells = ArrayList<String>(); val cell = StringBuilder(); var quoted = false; var quotes = false; var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted -> if (c != '"') cell.append(c) else if (text.getOrNull(i + 1) == '"') { cell.append('"'); i++ } else quoted = false
                    c == '"' && cell.isBlank() -> { cell.setLength(0); quoted = true; quotes = true }
                    c == delimiter -> { cells += cell.toString().trim(); cell.setLength(0) }
                    c == '\n' || c == '\r' -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        cells += cell.toString().trim(); cell.setLength(0)
                        take(cells, i + 1, quotes); cells = ArrayList(); quotes = false
                    }
                    else -> cell.append(c)
                }
                i++
            }
            if (quoted) return null
            if (cell.isNotEmpty() || cells.isNotEmpty() || quotes) { cells += cell.toString().trim(); take(cells, text.length, quotes) }
            if (ends.isEmpty()) return null
            return DocumentTable(text, columns, headed, ends.toIntArray(), uneven, blank)
        }

        /** The sign that separates the most cells in the first record. */
        private fun delimiter(text: String): Char {
            val counts = linkedMapOf(',' to 0, ';' to 0, '\t' to 0, '|' to 0)
            var quoted = false
            for (c in text) {
                if (c == '"') quoted = !quoted
                else if (!quoted && (c == '\n' || c == '\r')) { if (counts.values.any { it > 0 }) break }
                else if (!quoted) counts.computeIfPresent(c) { _, n -> n + 1 }
            }
            return counts.maxBy { it.value }.key
        }

        /** The start of a table that could not be read as one, with a plain statement that nothing was calculated. */
        fun unread(text: String, maxChars: Int): String {
            if (text.length <= maxChars) return text
            val note = "[This table could not be calculated on the phone, and only its first part follows. Totals of the whole table are not known.]\n\n"
            return note + text.take(maxChars - note.length).let { it.substringBeforeLast('\n', it) }
        }
    }
}

/** The text of every attached document in one request, each between its own marks. */
internal object AttachedDocuments {
    private const val OPEN = "[DOKUMEN: "
    private const val CLOSE = "\n[TAMAT DOKUMEN]"
    private val section = Regex("\\[DOKUMEN: ([^\\n]*)]\\n(.*?)\\n\\[TAMAT DOKUMEN](?=\\n\\n\\[DOKUMEN: |\\z)", RegexOption.DOT_MATCHES_ALL)

    fun join(documents: List<Pair<String, String>>) = documents.joinToString("\n\n") { (name, text) -> OPEN + name.replace('\n', ' ') + "]\n" + text + CLOSE }

    /** The documents of [whole] with their names, or null when it was not put together by [join]. */
    private fun parts(whole: String): List<Pair<String, String>>? {
        val found = section.findAll(whole).map { it.groupValues[1] to it.groupValues[2] }.toList()
        return found.takeIf { it.isNotEmpty() && join(it) == whole }
    }

    /**
     * [whole] within [maxChars]. A table is calculated from all of its rows. What does not fit is shortened inside its
     * own document, tables by whole rows and other text by [excerpt], so one long file cannot push out another.
     */
    suspend fun forRequest(whole: String, name: String, maxChars: Int, excerpt: suspend (text: String, name: String, maxChars: Int) -> String): String {
        val parts = parts(whole) ?: listOf(name to whole)
        val marks = whole.length - parts.sumOf { it.second.length }
        if (parts.none { DocumentTable.named(it.first) }) return if (whole.length <= maxChars) whole else excerpt(whole, name, maxChars)
        val tables = parts.map { (title, text) -> if (DocumentTable.named(title)) DocumentTable.read(text, title.endsWith(".tsv", true)) else null }
        val wanted = parts.mapIndexed { i, (_, text) -> tables[i]?.render(Int.MAX_VALUE)?.length ?: text.length }
        val rooms = shares(wanted, maxChars - marks)
        val fitted = parts.mapIndexed { i, (title, text) ->
            title to (tables[i]?.render(rooms[i]) ?: when {
                text.length <= rooms[i] -> text
                DocumentTable.named(title) -> DocumentTable.unread(text, rooms[i])
                else -> excerpt(text, title, rooms[i])
            })
        }
        return if (marks == 0) fitted.single().second else join(fitted)
    }

    /** Everyone gets what they want or an equal part; what the short ones leave goes to the long ones. */
    fun shares(wanted: List<Int>, room: Int): List<Int> {
        val given = IntArray(wanted.size)
        var left = room; var open = wanted.indices.sortedBy { wanted[it] }
        while (open.isNotEmpty()) {
            val next = open.first()
            given[next] = minOf(wanted[next], left / open.size); left -= given[next]; open = open.drop(1)
        }
        return given.toList()
    }
}
