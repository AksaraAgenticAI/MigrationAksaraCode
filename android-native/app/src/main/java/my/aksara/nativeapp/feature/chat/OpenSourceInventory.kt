package my.aksara.nativeapp.feature.chat

import android.content.Context
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One work inside Aksara, as ci/license-rules.json states it. [files] and [bytes] are what the app held of it in the release
 * that was examined, 0 where that was not counted by itself. */
internal data class OpenSourceComponent(val name:String,val origin:String,val license:String,val source:String,val group:String,
    val descriptionEn:String,val descriptionMs:String,val version:String="",val files:Int=0,val bytes:Long=0)
/** Data that Aksara shows and does not contain. */
internal data class DataReference(val name:String,val origin:String,val source:String,val descriptionEn:String,val descriptionMs:String)
internal data class OpenSourceEntry(val name:String,val version:String,val license:String,val inside:String,val source:String="") {
    val detail:String get()=listOf(version,license,inside).filter{it.isNotBlank()}.joinToString(" · ")
}
/** The long lists, each a file of its own that is read only when it is opened. */
internal enum class OpenSourceList(val file:String,val en:String,val ms:String,val aboutEn:String,val aboutMs:String,val ofThisBuild:Boolean) {
    PARTS("parts","Parts of the Apps","Bahagian dalam Aplikasi","Works that the integrated apps are made of.","Karya yang membentuk aplikasi yang diintegrasi.",true),
    LIBRARIES("libraries","Android Libraries","Library Android","Every library that the build put in this app.","Setiap library yang dimasukkan oleh build ini.",true),
    MODULES("modules","Go and Rust Modules","Modul Go dan Rust","Compiled into Editor and Warden.","Dikompil ke dalam Editor dan Warden.",false),
    UBUNTU("ubuntu","Ubuntu Packages","Pakej Ubuntu","Everything in the Linux workstation.","Semua dalam stesen kerja Linux.",false),
    WORKSTATION("workstation","Node.js Packages","Pakej Node.js","Come with the workstation tools.","Datang bersama alat stesen kerja.",false),
}
internal data class OpenSourceInventory(val components:List<OpenSourceComponent>,val references:List<DataReference>,
    val counts:Map<OpenSourceList,Int>,val examined:LocalDate) {
    fun group(id:String)=components.filter{it.group==id}
    val apps:List<OpenSourceComponent> get()=group("apps")

    companion object {
        /** The order of the Journal. The build writes the file; nothing of it is repeated here. */
        val groups=listOf("apps","models","engines","design","workstation")
        private fun <T> JSONArray.map(read:(JSONObject)->T)=(0 until length()).map{read(getJSONObject(it))}
        fun parse(text:String):OpenSourceInventory {
            val file=JSONObject(text);val counts=file.getJSONObject("counts")
            return OpenSourceInventory(
                file.getJSONArray("components").map{OpenSourceComponent(it.getString("name"),it.getString("by"),it.getString("licence"),
                    it.getString("source"),it.getString("group"),it.getString("en"),it.getString("ms"),it.optString("version").takeIf{v->v!="null"}.orEmpty(),it.optInt("files"),it.optLong("bytes"))},
                file.getJSONArray("references").map{DataReference(it.getString("name"),it.getString("by"),it.getString("source"),it.getString("en"),it.getString("ms"))},
                OpenSourceList.entries.associateWith{counts.optInt(it.file)},LocalDate.parse(file.getJSONObject("examined").getString("date")))
        }
        fun entries(text:String)=text.lineSequence().filter{it.isNotBlank()}.map{line->
            val cell=line.split('\t');OpenSourceEntry(cell[0],cell.getOrElse(1){""},cell.getOrElse(2){""},cell.getOrElse(3){""},cell.getOrElse(4){""})}.toList()

        @Volatile private var read:OpenSourceInventory?=null
        private fun Context.file(name:String)=assets.open("open-source/$name").bufferedReader().use{it.readText()}
        suspend fun load(context:Context):OpenSourceInventory=read?:withContext(Dispatchers.IO){parse(context.file("inventory.json")).also{read=it}}
        suspend fun entries(context:Context,list:OpenSourceList):List<OpenSourceEntry> = withContext(Dispatchers.IO){entries(context.file(list.file+".tsv"))}
    }
}
