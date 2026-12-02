package my.aksara.nativeapp.feature.chat

import android.content.Context
import org.json.JSONArray

internal data class LocalJourneyEntry(val question:String,val answer:String,val group:String)

internal fun localJourneyNext(rows:List<LocalJourneyEntry>,index:Int):String? {
    val current=rows.getOrNull(index)?:return null
    if(current.group=="legacy")return null
    return rows.getOrNull(index+1)?.takeIf{it.group==current.group}?.question
}

internal fun loadLocalJourneys(context:Context,cortex:Boolean):List<LocalJourneyEntry> {
    fun read(name:String)=JSONArray(context.assets.open(name).bufferedReader().use{it.readText()})
    val identity=read(if(cortex)"cortex-journey.json" else "journey.json")
    val entries=mutableListOf<LocalJourneyEntry>()
    for(i in 0 until identity.length()) {
        val row=identity.getJSONObject(i)
        entries+=LocalJourneyEntry(row.getString("question"),row.getString("answer"),if(i<30)"identity" else "legacy")
    }
    val quotes=read("philosophy-journey.json")
    for(i in 0 until quotes.length()) {
        val row=quotes.getJSONObject(i)
        val author=row.getString("author")
        val title=if(i==0)"Quote Filsafat" else "Quote Filsafat "+(i+1)+" · "+author
        entries+=LocalJourneyEntry(title,"“"+row.getString("translation")+"”\n\n"+author+" · "+row.getString("work")+", "+row.getString("section")+"\nTerjemahan Bahasa Melayu\n"+row.getString("url"),"philosophy")
    }
    val poems=read("karya-index.json")
    var index=0
    for(i in 0 until poems.length()) {
        val row=poems.getJSONObject(i)
        val title=row.getString("title")
        if(title.equals("ANTARA CAHAYA DAN GELAP",ignoreCase=true))continue
        val lines=row.getJSONArray("lines")
        val body=(0 until lines.length()).joinToString("\n"){lines.getString(it)}
        entries+=LocalJourneyEntry(if(index==0)"Puisi Gaya Bebas" else "Puisi Gaya Bebas "+(index+1)+" · "+title,
            "Puisi Gaya Bebas\n\n"+title+"\n\n"+body+"\n\nShaiful Ridhwan","poetry")
        index++
    }
    return entries
}
