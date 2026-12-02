package my.aksara.nativeapp.feature.chat

import android.content.Context
import org.json.JSONArray

/** Read-only index; protected literary UI and write policy are unchanged. */
internal data class PoemSearchHit(val id:Int,val title:String)
internal fun searchPackagedPoems(context:Context,query:String):List<PoemSearchHit> {
    val term=query.trim().take(160)
    if(term.isBlank())return emptyList()
    return runCatching {
        val rows=JSONArray(context.assets.open("karya-index.json").bufferedReader().use{it.readText()})
        (0 until rows.length()).asSequence().mapNotNull { index ->
            val row=rows.optJSONObject(index)?:return@mapNotNull null
            val title=row.optString("title")
            val id=row.optInt("id",-1)
            if(id<0||title.isBlank()||title.equals("ANTARA CAHAYA DAN GELAP",true))return@mapNotNull null
            val lines=row.optJSONArray("lines")?:JSONArray()
            if(title.contains(term,true)||(0 until lines.length()).any{lines.optString(it).contains(term,true)})PoemSearchHit(id,title) else null
        }.distinctBy{it.id}.take(40).toList()
    }.getOrDefault(emptyList())
}
