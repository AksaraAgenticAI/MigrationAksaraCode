package my.aksara.nativeapp.feature.chat

/**
 * Main Chat draft composition. Appended speech or shared text is never truncated: a silent cut
 * would drop the newest recognized words. The only limit is the gateway question contract
 * (aksara-native-chat rejects questions longer than this), surfaced before sending instead.
 */
internal object ComposerDraft{
    const val MAX_CHARS=32_000
    fun append(draft:String,text:String,separator:String):String=
        listOf(draft.trimEnd(),text).filter{it.isNotBlank()}.joinToString(separator)
    fun overLimit(draft:String):Boolean=draft.length>MAX_CHARS
}
