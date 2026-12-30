package my.aksara.nativeapp.feature.dive

import org.json.JSONTokener

internal object DiveText {
    fun unsafeControl(c: Char): Boolean = c.isISOControl() || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069' ||
        c == '\u200e' || c == '\u200f' || c == '\u061c'
}

/**
 * One flat typed action per response. Adapted from DroidRun's mobilerun/macro/replay_actions.py
 * (MIT, Copyright 2025 Niels Schmidt; 098842a8b31afbfaab0cde586ae617670f777101), closed _ARGUMENT_MODELS:
 * unknown names and extra arguments are forbidden; values must have their exact types.
 * No replay script or Python runtime. The model cannot supply a generation, approval or OS command.
 */
internal object DivePlanJson {
    private val argumentModels = mapOf(
        "open_app" to setOf("kind", "app"),
        "back" to setOf("kind"),
        "tap" to setOf("kind", "index"),
        "long_press" to setOf("kind", "index"),
        "scroll" to setOf("kind", "index", "direction"),
        "swipe" to setOf("kind", "index", "direction"),
        "type_text" to setOf("kind", "index", "text"),
        "finish" to setOf("kind", "completed", "message", "evidence"),
        "request_visual" to setOf("kind", "reason"),
        "wait" to setOf("kind", "reason"),
    )

    fun parse(raw: String): DivePlan? = runCatching {
        require(raw.length in 2..16384)
        val row = FlatObject(raw).read()
        val kind = row["kind"] as? String ?: error("Missing kind")
        // A legacy finish lacking evidence is decoded as ungrounded, never accepted as proof.
        // It triggers one assessment-only replan rather than allowing another mutation.
        require(row.keys == argumentModels[kind] ||
            kind == "finish" && row.keys == setOf("kind", "completed", "message"))
        fun text(key: String): String = (row[key] as? String)?.takeIf {
            it.isNotBlank() && !it.any(DiveText::unsafeControl)
        } ?: error("Invalid text")
        fun index() = (row["index"] as? Int)?.takeIf { it in 0..79 } ?: error("Invalid index")
        fun direction() = when (text("direction")) {
            "forward" -> DiveDirection.FORWARD
            "backward" -> DiveDirection.BACKWARD
            else -> error("Invalid direction")
        }
        when (kind) {
            "request_visual" -> DivePlan.RequestVisual(text("reason"))
            "wait" -> DivePlan.Wait(text("reason"))
            "finish" -> {
                val refs = if (row.containsKey("evidence")) {
                    val rawRefs = row["evidence"] as? List<*> ?: error("Invalid evidence")
                    rawRefs.map { rawRef ->
                        val value = rawRef as? String ?: error("Invalid reference")
                        val split = value.split(':')
                        require(split.size == 2 && split[1].isNotEmpty() &&
                            split[1].all { it in '0'..'9' } && (split[1].length == 1 || split[1][0] != '0'))
                        val number = split[1].toInt()
                        when (split[0]) {
                            "element" -> DiveEvidenceRef.Element(number.also { require(it in 0..79) })
                            "receipt" -> DiveEvidenceRef.Receipt(number.also { require(it in 1..24) })
                            else -> error("Unknown evidence type")
                        }
                    }.also { require(it.distinct().size == it.size) }
                } else emptyList()
                DivePlan.Finish(row["completed"] as? Boolean ?: error("Invalid result"), text("message"), refs)
            }
            "open_app" -> DivePlan.Action(DiveActionKind.OPEN_APP, app = text("app"))
            "back" -> DivePlan.Action(DiveActionKind.BACK)
            "tap" -> DivePlan.Action(DiveActionKind.TAP, index())
            "long_press" -> DivePlan.Action(DiveActionKind.LONG_PRESS, index())
            "scroll" -> DivePlan.Action(DiveActionKind.SCROLL, index(), direction = direction())
            "swipe" -> DivePlan.Action(DiveActionKind.SWIPE, index(), direction = direction())
            "type_text" -> DivePlan.Action(DiveActionKind.TYPE_TEXT, index(), text = text("text"))
            else -> error("Unsupported action")
        }
    }.getOrNull()

    /** Strict scalar object reader; JSONObject alone accepts duplicate keys on Android. */
    private class FlatObject(private val raw: String) {
        private var at = 0
        private fun space() { while (at < raw.length && raw[at] in " \r\n\t") at++ }
        private fun expect(c: Char) { space(); require(at < raw.length && raw[at++] == c) }
        private fun string(): String {
            space()
            val start = at
            expect('"')
            while (at < raw.length) {
                when (val c = raw[at++]) {
                    '"' -> return JSONTokener(raw.substring(start, at)).nextValue() as String
                    '\\' -> {
                        require(at < raw.length)
                        val escaped = raw[at++]
                        if (escaped == 'u') {
                            repeat(4) {
                                require(at < raw.length && raw[at++].digitToIntOrNull(16) != null)
                            }
                        } else require(escaped in "\\/\"bfnrt")
                    }
                    else -> require(c.code >= 0x20)
                }
            }
            error("Unclosed string")
        }

        private fun stringArray(): List<String> {
            expect('[')
            space()
            if (at < raw.length && raw[at] == ']') { at++; return emptyList() }
            val list = ArrayList<String>()
            while (true) {
                require(list.size < 104) // at most 80 visible elements and 24 step receipts
                list.add(string())
                space(); require(at < raw.length)
                if (raw[at++] == ']') return list
                require(raw[at - 1] == ',')
            }
        }

        private fun value(): Any {
            space(); require(at < raw.length)
            return when (raw[at]) {
                '"' -> string()
                '[' -> stringArray()
                't', 'f' -> {
                    val word = if (raw[at] == 't') "true" else "false"
                    require(raw.startsWith(word, at))
                    at += word.length
                    word == "true"
                }
                in '0'..'9' -> {
                    val start = at++
                    while (at < raw.length && raw[at] in '0'..'9') at++
                    require(at - start == 1 || raw[start] != '0')
                    raw.substring(start, at).toInt()
                }
                else -> error("Unsupported JSON value")
            }
        }
        fun read(): Map<String, Any> {
            expect('{')
            val row = linkedMapOf<String, Any>()
            while (true) {
                val name = string()
                require(row.size < 4 && !row.containsKey(name))
                expect(':')
                row[name] = value()
                space(); require(at < raw.length)
                if (raw[at++] == '}') break
                require(raw[at - 1] == ',')
            }
            space(); require(at == raw.length)
            return row
        }
    }
}
