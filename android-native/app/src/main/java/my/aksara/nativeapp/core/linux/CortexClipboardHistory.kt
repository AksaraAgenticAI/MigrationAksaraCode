package my.aksara.nativeapp.core.linux

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import my.aksara.nativeapp.core.network.NativeSensitiveInput
import org.json.JSONArray

/** Only curated tutorial commands survive process death. Arbitrary terminal/external text stays in RAM. */
internal object CortexClipboardHistory {
    const val LIMIT=100
    private const val MAX_LENGTH=12000
    private val recent=mutableListOf<String>()
    /** What a terminal adds to the shared grammar: a value given to a flag or to a shell variable, but not `$NAME`. */
    private val shellSecret=Regex("""(?i)(?:--(?:[a-z-]+-)?(?:token|password|passwd|secret|api-key)[=\s]+|\b\w*(?:key|token|password|passwd|secret|credentials?)=)["']?(?![-"'${"$"}<\s])[^\s"']+""")
    private fun sensitive(value:String)=NativeSensitiveInput.protectedMaterial(value)||shellSecret.containsMatchIn(value)
    internal fun eligible(value:String):Boolean =
        value.isNotBlank() && value.length<=MAX_LENGTH && !sensitive(value) &&
            value.none{it!='\n'&&it!='\t'&&it!='\r'&&Character.isISOControl(it)}
    @Synchronized fun merge(current:List<String>,saved:List<String>):List<String> {
        val result=(current+recent+saved).filter(::eligible).distinct().take(LIMIT)
        recent.clear()
        recent.addAll(result)
        return result
    }
    @Synchronized fun copy(context:Context,label:String,text:String,persist:Boolean) {
        val manager=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        // Capture the prior eligible clipboard before Android replaces it.
        val previous=runCatching{manager.primaryClip?.let{clip->
            if(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE",false)==true) emptyList()
            else (0 until clip.itemCount).mapNotNull{clip.getItemAt(it).text?.toString()}
        }.orEmpty()}.getOrDefault(emptyList())
        merge(listOf(text)+previous,emptyList())
        if(persist&&eligible(text)){
            val prefs=context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE)
            val saved=runCatching{JSONArray(prefs.getString("clipboard_history","[]")?:"[]")}
                .getOrDefault(JSONArray())
            val items=(listOf(text)+(0 until saved.length()).map{saved.optString(it)}).filter(::eligible).distinct().take(LIMIT)
            prefs.edit().putString("clipboard_history",JSONArray(items).toString()).apply()
        }
        val clip=ClipData.newPlainText(label,text)
        if(!eligible(text)){
            clip.description.extras=android.os.PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        }
        manager.setPrimaryClip(clip)
        my.aksara.nativeapp.core.design.AksaraFeedback.play(context,my.aksara.nativeapp.core.design.AksaraSound.COPY)
    }
    /** Both Chat and Code read the same explicit-copy history. */
    fun read(context:Context):List<String>{
        val manager=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val current=runCatching{manager.primaryClip?.let{clip->
            if(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE",false)==true)emptyList()
            else (0 until clip.itemCount).mapNotNull{clip.getItemAt(it).text?.toString()}
        }.orEmpty()}.getOrDefault(emptyList())
        val saved=runCatching{
            val json=JSONArray(context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE).getString("clipboard_history","[]")?:"[]")
            (0 until json.length()).map{json.optString(it)}
        }.getOrDefault(emptyList())
        return merge(current,saved).map{item->item.filter{it=='\n'||it=='\t'||!Character.isISOControl(it)}}.filter(String::isNotBlank)
    }
    @Synchronized fun clear(){recent.clear()}
    fun clear(context:Context){
        clear()
        context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE).edit().remove("clipboard_history").apply()
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("", ""))
    }
}
