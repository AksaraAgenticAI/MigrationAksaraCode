package my.aksara.nativeapp.feature.sara

import java.util.Locale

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
        fun shape(c: Char) = when (c.lowercaseChar()) { 'a', 'á', 'à' -> 0; 'i', 'y', 'í' -> 1; 'u', 'w', 'ú' -> 2; 'e', 'é', 'è', 'ê' -> 3; 'o', 'ó' -> 4; else -> -1 }
    }
}
