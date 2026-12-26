package my.aksara.nativeapp.feature.sara

import java.util.Locale
import kotlin.math.ceil
import my.aksara.nativeapp.feature.chat.LyricLine
import my.aksara.nativeapp.feature.chat.lineAt

/** The mood of a sentence, found from its words on the phone itself. Uncertain text is calm: a wrong smile is worse than none. */
internal object SaraFeeling {
    private val words = mapOf(
        Mood.HAPPY to setOf("tahniah", "syabas", "hebat", "bagus", "gembira", "seronok", "suka", "terima kasih", "haha", "hehe", "cantik", "comel", "berjaya", "selamat pagi", "selamat datang", "hai", "helo", "congratulations", "great", "wonderful", "happy", "love", "thank you", "thanks", "lovely", "awesome", "excellent", "hello", "welcome", "glad", "enjoy", "delicious", "sedap"),
        Mood.SAD to setOf("maaf", "sedih", "malangnya", "takziah", "kecewa", "gagal", "kehilangan", "sakit", "rindu", "sorry", "sad", "unfortunately", "condolences", "disappointed", "failed", "loss", "painful", "miss you", "lonely", "sunyi"),
        Mood.SURPRISED to setOf("wah", "wow", "terkejut", "tak sangka", "biar betul", "eh", "luar biasa", "ajaib", "surprising", "surprised", "unbelievable", "incredible", "amazing", "really?", "no way"))
    private val not = setOf("tak", "tidak", "bukan", "jangan", "not", "never", "no", "don't", "isn't")
    fun of(text: String): Mood {
        val clean = " " + text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}'?]+"), " ").trim() + " "
        val found = words.mapValues { (_, all) -> all.sumOf { w ->
            var n = 0; var i = clean.indexOf(" $w ")
            while (i >= 0) { if (clean.substring(0, i).substringAfterLast(' ') !in not) n++; i = clean.indexOf(" $w ", i + 1) }
            n
        } }
        val best = found.maxBy { it.value }
        return if (best.value == 0 || found.count { it.value == best.value } > 1) Mood.CALM else best.key
    }
}

/**
 * The mouth for a sentence that Android's own voice reads. That voice gives no sound to measure, but it does tell which
 * word it is at, and the letters tell the vowels: Malay is written as it is spoken, and English is near enough for lips.
 */
internal class SaraReading(val text: String, private val speed: Float) {
    /** When each letter is said, in seconds from the start, at an ordinary pace. */
    private val times = FloatArray(text.length + 1).also { t ->
        for (i in text.indices) t[i + 1] = t[i] + when { text[i] in ".!?;:" -> .28f; text[i] == ',' -> .18f; text[i].isWhitespace() -> .045f; shape(text[i]) >= 0 -> .105f; text[i].isLetter() -> .05f; text[i].isDigit() -> .32f; else -> .02f } / speed
    }
    @Volatile private var shift = 0f; @Volatile private var started = -1f
    val mood by lazy { SaraFeeling.of(text) }
    val length get() = times.last()
    /** How many letters have been said at [now]. */
    fun letters(now: Float): Int { val t = now - started + shift; return if (started < 0 || t < 0) 0 else times.binarySearch(t).let { if (it >= 0) it else -it - 1 }.coerceAtMost(text.length) }
    /** The same, between two letters as well, and back: when the voice is at [letter]. */
    fun reached(now: Float): Float { val t = now - started + shift; if (started < 0 || t <= 0) return 0f; if (t >= times.last()) return text.length.toFloat()
        val i = times.binarySearch(t).let { if (it >= 0) it else -it - 2 }; return i + (t - times[i]) / (times[i + 1] - times[i]) }
    fun at(letter: Float): Float { val i = letter.toInt().coerceIn(0, text.length); return if (i == text.length) times.last() else times[i] + (times[i + 1] - times[i]) * (letter - i) }
    fun start() = start(seconds())
    fun word(at: Int) = word(at, seconds())
    fun mouth(out: FloatArray) = mouth(seconds(), out)
    fun start(now: Float) { started = now; shift = 0f }
    /** The voice says it is at this letter now. */
    fun word(at: Int, now: Float) { if (started < 0) started = now; shift = times[at.coerceIn(0, text.length)] - (now - started) }
    /** Writes the mouth at [now] and answers how open it is. */
    fun mouth(now: Float, out: FloatArray): Float {
        out.fill(0f); if (started < 0) return 0f
        val t = now - started + shift
        if (t < 0 || t >= times.last()) return 0f
        var i = times.binarySearch(t).let { if (it >= 0) it else -it - 2 }.coerceIn(text.indices)
        val s = shape(text[i])
        if (s >= 0) { out[s] = 1f; return 1f }
        if (!text[i].isLetter()) { if (text[i].isDigit()) { out[(t * 6).toInt().mod(5)] = .7f; return .7f }; return 0f }
        // Lips meet for b, m and p; other consonants keep half of the vowel that follows.
        if (text[i].lowercaseChar() in "bmp") return 0f
        while (++i < text.length && text[i].isLetter()) { val next = shape(text[i]); if (next >= 0) { out[next] = .4f; return .4f } }
        return 0f
    }
    companion object {
        private val epoch = System.nanoTime()
        private fun seconds() = (System.nanoTime() - epoch) / 1e9f
        fun shape(c: Char) = when (c.lowercaseChar()) { 'a', 'á', 'à' -> 0; 'i', 'y', 'í' -> 1; 'u', 'w', 'ú' -> 2; 'e', 'é', 'è', 'ê' -> 3; 'o', 'ó' -> 4
            // Another script does not show its vowels to this table; each of its letters still opens the mouth, in a shape of its own.
            else -> if (c.code >= 0x370 && c.isLetter()) c.code % 5 else -1 }
    }
}

/**
 * The words and the mouth for a song. Where the source gives the time of every word, both follow it. Otherwise only the start
 * of each line is known, and the letters are spread over the line: slower than speech, and never so slow that a line lasts
 * through the music after it.
 */
internal class SaraSong(private val lines: List<LyricLine>) {
    private val sung = lines.mapIndexed { i, line ->
        if (line.text.none { it.isLetterOrDigit() }) null else {
            val spoken = SaraReading(line.text, 1f).length; val room = ((lines.getOrNull(i + 1)?.atMs ?: (line.atMs + 8_000)) - line.atMs) / 1000f
            SaraReading(line.text, spoken / minOf(room * .94f, spoken * 2.4f).coerceAtLeast(.2f)).also { it.start(line.atMs / 1000f) }
        }
    }
    /** What the whole song feels like; a face that changes with every line would look nervous. */
    val mood by lazy { SaraFeeling.of(lines.joinToString("\n") { it.text }) }
    /** Whether line [index] has words at all. */
    fun has(index: Int) = sung.getOrNull(index) != null
    /** How many letters of line [index] have been sung at [ms], also a part of one. */
    fun sung(index: Int, ms: Long): Float {
        val line = sung.getOrNull(index) ?: return 0f; val marks = lines[index].marks
        if (marks.isEmpty()) return line.reached(ms / 1000f)
        val i = marks.indexOfLast { it.atMs <= ms }
        if (i < 0) return 0f
        val from = marks[i]; val to = marks.getOrNull(i + 1) ?: return line.text.length.toFloat()
        return from.letter + (to.letter - from.letter) * (ms - from.atMs) / (to.atMs - from.atMs).toFloat()
    }
    /** Whether words are being sung at [ms], and not only played. */
    fun sings(ms: Long): Boolean { val i = lines.lineAt(ms); val line = sung.getOrNull(i) ?: return false
        return ms >= (lines[i].marks.firstOrNull()?.atMs ?: 0L) && sung(i, ms) < line.text.length }
    fun mouth(ms: Long, out: FloatArray): Float { val i = lines.lineAt(ms); val line = sung.getOrNull(i); if (line == null) { out.fill(0f); return 0f }
        return line.mouth(lines[i].atMs / 1000f + line.at(sung(i, ms)), out) }
    /** The letters of line [index] that have been sung, up to the end of a word. */
    fun letters(index: Int, ms: Long): Int { val n = ceil(sung(index, ms)).toInt(); return if (n <= 0) 0 else lines[index].text.indexOfFirstFrom(n - 1) }
    private fun String.indexOfFirstFrom(from: Int): Int { var i = from; while (i < length && !this[i].isWhitespace()) { if (this[i++].code >= 0x2E80) break }; return i }   // Chinese and Japanese put no spaces between words
}
