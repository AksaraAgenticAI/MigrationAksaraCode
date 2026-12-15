package my.aksara.nativeapp.feature.chat

/** Bounded action/object intent. No inferred edits, downloads or attachment access. */
internal object StudioIntent {
    private val create = Regex(
        """^(?:(?:tolong|please|cuba|boleh(?:kah)?(?: kau)?|can you|could you|aku nak(?: kau)?|saya mahu)\s+)*(?:jana|hasilkan|buat(?:kan)?|generate|create|draw|render|lukis(?:kan)?|visualisasi(?:kan)?)\s+(?:(?:satu|sebuah|an?|one|new)\s+)?(?:imej|image|gambar|picture|photo|foto|ilustrasi|illustration|artwork|visual)(?:\s*:\s*|\s+)(?:(?:tentang|bertema|bergambar|of|depicting)\s+)?(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val desire = Regex(
        """^(?:aku nak|saya mahu|i want)\s+(?:(?:satu|sebuah|an?|one|new)\s+)?(?:imej|image|gambar|picture|foto|photo|ilustrasi|illustration)\s+(?:(?:tentang|of)\s+)?(.+)$""",RegexOption.IGNORE_CASE
    )
    private val draw = Regex(
        """^(?:(?:tolong|please|cuba|boleh(?:kah)?(?: kau)?|can you|could you)\s+)*(?:lukis(?:kan)?|draw)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val nonCreation = Regex(
        """^(?:prompt|arahan|tutorial|panduan|cara|how to|code|kod|skrip|script|command|perintah|semula|again|tadi|tersebut|itu|tu|ini|this|that|the same|daripada (?:fail|lampiran)|from (?:the )?(?:file|attachment))(?:\s|:|$)""",
        RegexOption.IGNORE_CASE
    )
    fun explicitRepeat(question: String): Boolean =
        Regex("""^(?:jana semula|hasilkan semula|buat semula|regenerate|generate again)(?:\s+(?:imej|image|gambar|picture))?(?:\s+(?:tadi|tu|itu|again))?[!.]?$""",RegexOption.IGNORE_CASE).matches(question.trim()) &&
            Regex("""\b(?:imej|image|gambar|picture)\b""",RegexOption.IGNORE_CASE).containsMatchIn(question)
    /** Non-destructive visual guidance. Keep the original request; respect explicit framing. */
    fun visualPrompt(prompt: String): String {
        val garment = Regex("""\b(?:bergaun|gaun|dress|gown|pakaian|outfit)\b""",RegexOption.IGNORE_CASE).containsMatchIn(prompt)
        val framing = Regex("""\b(?:close.up|headshot|portrait|potret|wajah|muka|full.body|full.length|seluruh badan|separuh badan|pinggang|waist)\b""",RegexOption.IGNORE_CASE).containsMatchIn(prompt)
        return if(garment && !framing && prompt.length <= 400) prompt + ". Show the requested garment clearly, with enough framing to see its design." else prompt
    }
    fun prompt(question: String): String? = prompt(question,500)
    internal fun prompt(question: String,maxLength:Int): String? {
        val text = question.trim()
        if(text.length !in 1..maxLength || text.contains('\n') || text.contains('\r')) return null
        val courtesy = Regex("""^(?:boleh(?:kah)?|can you|could you)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)
        if(text.endsWith("?") && !courtesy) return null
        val input = if(courtesy) text.trimEnd('?').trimEnd() else text
        val match = create.matchEntire(input) ?: desire.matchEntire(input) ?: draw.matchEntire(input) ?: return null
        val subject = match.groupValues[1].trim()
        if(Regex("""^(?:(?:an?|satu|sebuah)\s+)?(?:imej|image|gambar|picture|foto|photo|ilustrasi|illustration)$""",RegexOption.IGNORE_CASE).matches(subject)) return null
        if(subject.isBlank() || subject.contains('?') || nonCreation.containsMatchIn(subject)) return null
        if(Regex("""\b(?:prompt untuk|prompt for|cara menjana|how to generate)\b""",RegexOption.IGNORE_CASE).containsMatchIn(subject)) return null
        return subject
    }
}
