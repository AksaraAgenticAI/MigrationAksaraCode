package my.aksara.nativeapp.feature.studio

/** Cloud generation policy. LOCAL is retained only to read historical image records. */
internal enum class StudioEngine { CLOUD, LOCAL }
internal enum class StudioPage { GENERATE, GALLERY, HISTORY, SETTINGS }

internal object StudioRules {
    const val MAX_PROMPT = 1200
    const val MAX_SEED = 2147483647L
    val cloudModels = setOf("klein", "schnell", "ovh", "horde")
    val cloudQualities = setOf("fast", "balanced", "detail")
    val cloudRatios = setOf("1:1", "4:5", "9:16", "16:9", "3:2")
    val presets = listOf("none" to "Ikut prompt", "sastera" to "Sastera",
        "langit" to "Langit", "falsafah" to "Falsafah", "cinta" to "Cinta",
        "futuristik" to "Futuristik", "realistic" to "Realistik",
        "illustration" to "Ilustrasi", "minimal" to "Minimal", "fantasy" to "Fantasi")
    fun prompt(value: String): String {
        val clean = value.trim()
        require(clean.length in 4..MAX_PROMPT) { "Prompt mesti 4 hingga 1200 aksara." }
        return clean
    }
    fun seed(raw: String): Long? {
        if (raw.isBlank()) return null
        val number = raw.trim().toLongOrNull()
        require(number != null && number in 0..MAX_SEED) { "Seed mesti antara 0 dan 2147483647." }
        return number
    }
        /**
     * Chat generates with the engine, ratio and quality the owner selected in Studio, under the same engine rules
     * Studio enforces (only Klein takes other ratios; Horde runs at its fixed quality). AI Horde stays Horde: it is
     * a queue the request waits on (bounded and cancellable by Stop), never silently replaced by another engine.
     */
    data class ChatSettings(val model: String, val ratio: String, val quality: String, val note: String? = null)
    /** [requested]: a ratio the user stated in the chat request; it wins over the saved ratio where the engine allows. */
    fun chatSettings(model: String?, ratio: String?, quality: String?, requested: String? = null): ChatSettings {
        val chosen = model?.takeIf { it in cloudModels } ?: "klein"
        val q = if (chosen == "horde") "balanced" else quality?.takeIf { it in cloudQualities } ?: "balanced"
        val asked = requested?.takeIf { it in cloudRatios }
        val r = if (chosen == "klein") asked ?: ratio?.takeIf { it in cloudRatios } ?: "1:1" else "1:1"
        // Not a silent substitution: the owner's engine is kept and the reply says why the ratio differs.
        val note = if (asked != null && asked != r) "Nisbah $asked diminta, tetapi enjin Studio yang dipilih hanya menyokong 1:1. Pilih FLUX.2 Klein dalam Studio untuk nisbah lain." else null
        return ChatSettings(chosen, r, q, note)
    }
    fun cloud(model: String, ratio: String, quality: String, seed: Long?) {
        require(model in cloudModels && ratio in cloudRatios && quality in cloudQualities) { "Tetapan Cloud tidak sah." }
        require(model == "klein" || (ratio == "1:1" && seed == null)) {
            "Schnell, OVH dan Horde hanya menyokong 1:1 tanpa seed."
        }
    }
    fun lightEnhance(prompt: String): String {
        val clean = prompt.trim()
        if (clean.length > 850) return clean
        return clean + "\n\nClear subject, coherent composition, natural depth, consistent lighting and accurate details. Preserve the original intent."
    }
}