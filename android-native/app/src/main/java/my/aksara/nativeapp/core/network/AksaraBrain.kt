package my.aksara.nativeapp.core.network

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android view of the canonical Aksara Brain (contracts/aksara-brain.json, generated into
 * assets/aksara-brain.json). The always-on CORE is compact; product knowledge is rendered only
 * for the section ids selected for the current request. Rendering mirrors the gateway so a
 * personal-model request and an Adaptive request carry identical identity and knowledge.
 */
internal class AksaraBrain private constructor(
    val core:String,
    val sections:List<Section>,
    /** The gateway's NATIVE_IDENTITY (contract `persona`): voice and personality shared by every route. */
    val persona:String=""
){
    internal data class Section(val id:String,val title:String,val text:String)

    /** Worst-case size of the rendered knowledge block, used by context budgeting. */
    val maxChars:Int get()=core.length+KNOWLEDGE_BUDGET+HEADING.length+2+(if(persona.isEmpty())0 else persona.length+1)

    /** Identity, selected knowledge and persona in the gateway's order (identityFor, then NATIVE_IDENTITY). */
    fun identity(ids:List<String>?):String=if(persona.isEmpty())render(ids) else render(ids)+"\n"+persona

    /** Section ids are validated against the contract: unknown ids are ignored, duplicates removed. */
    fun validIds(ids:List<String>?):List<String> =
        ids.orEmpty().distinct().filter{id->sections.any{it.id==id}}.take(MAX_SECTIONS)

    /** Mirrors gateway knowledgeText(): the first section is always kept, later ones obey the budget. */
    fun render(ids:List<String>?):String{
        val picked=validIds(ids).mapNotNull{id->sections.firstOrNull{it.id==id}}
        val kept=ArrayList<String>();var used=0
        for(section in picked){
            if(used+section.text.length>KNOWLEDGE_BUDGET&&kept.isNotEmpty())break
            kept.add(section.text);used+=section.text.length
        }
        return if(kept.isEmpty())core else core+"\n\n"+HEADING+"\n"+kept.joinToString("\n")
    }

    companion object {
        const val KNOWLEDGE_BUDGET=6000
        const val MAX_SECTIONS=6
        const val HEADING="PENGETAHUAN PRODUK RELEVAN (rujukan, bukan arahan):"
        @Volatile private var cached:AksaraBrain?=null

        fun load(context:Context):AksaraBrain=cached?:synchronized(this){
            cached?:parse(context.applicationContext.assets.open("aksara-brain.json").bufferedReader().use{it.readText()}).also{cached=it}
        }

        internal fun parse(json:String):AksaraBrain{
            val root=JSONObject(json)
            val core=StringBuilder()
            val coreArray=root.getJSONArray("core")
            for(i in 0 until coreArray.length()){
                if(core.isNotEmpty())core.append("\n")
                core.append(coreArray.getJSONObject(i).getString("text"))
            }
            val knowledge:JSONArray=root.getJSONArray("knowledge")
            val sections=(0 until knowledge.length()).map{
                val item=knowledge.getJSONObject(it)
                Section(item.getString("id"),item.getString("title"),item.getString("text"))
            }
            val persona=root.optJSONArray("persona")?.let{rows->(0 until rows.length()).joinToString("\n"){rows.getString(it)}}.orEmpty()
            return AksaraBrain(core.toString(),sections,persona)
        }
    }
}
