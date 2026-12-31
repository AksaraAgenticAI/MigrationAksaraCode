package my.aksara.nativeapp.feature.explore

import org.json.JSONObject
import kotlin.math.roundToLong
import java.time.Instant

// Kotlin adaptations, original source paths and modifications in EXPLORE_PORTS.md.
internal object ExploreEngines {
    // OpenReel dynamic-trim: the right boundary is exclusive. Preview the frame before it.
    fun edgeMs(edge:Long,right:Boolean,fps:Double):Long {
        val rate=if(fps.isFinite()&&fps>0)fps else 30.0
        return (edge-if(right)(1000.0/rate).roundToLong() else 0L).coerceAtLeast(0L)
    }

    // GenOffice clipboard-tsv and csv-formula-guard. Preserve newlines inside quoted fields.
    private val call=Regex("[A-Za-z_][A-Za-z0-9_.]*\\(")
    fun field(raw:String):String {
        val value=raw.replace("\r\n","\n").replace('\r','\n')
        val v=value.trimStart(' ')
        val risky=v.startsWith('=')||v.startsWith('\t')||
            (v.isNotEmpty()&&v.first() in "@+-"&&(call.containsMatchIn(v)||('|' in v&&'!' in v)))
        val safe=if(risky)"'"+value else value
        return if(safe.any{it in "\t\n\""})"\""+safe.replace("\"","\"\"")+"\"" else safe
    }
    fun table(rows:List<List<String>>)=rows.joinToString("\n"){row->row.joinToString("\t",transform=::field)}

    // OpenMAIC grading: a saved key can be an exact option value or a unique label.
    data class Question(val prompt:String,val options:Map<String,String>,val key:List<String>){
        fun correct(choice:List<String>):Boolean {
            val expected=key.map{answer->
                if(answer in options)answer else options.entries.singleOrNull{it.value==answer}?.key?:return false
            }
            return expected.isNotEmpty()&&choice.sorted()==expected.sorted()
        }
    }
    fun quiz(source:String):List<Question>{
        val lines=source.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.distinct().toList()
        val cards=lines.mapNotNull{line->
            val parts=line.split('\t',limit=2)
            if(parts.size==2&&parts.all{it.isNotBlank()})parts[0] to parts[1] else null
        }
        val pairs=if(cards.size>=2)cards else lines.mapIndexed{i,line->
            val words=line.split(Regex("\\s+"))
            val blank=words.indices.maxBy{words[it].length}
            val prompt=words.mapIndexed{j,word->if(j==blank)"____" else word}.joinToString(" ")
            ("#"+(i+1)+"  "+prompt) to words[blank]
        }
        val answers=pairs.map{it.second}.distinct()
        require(answers.size>=2)
        val indices=answers.withIndex().associate{it.value to it.index}
        return pairs.mapIndexed{i,(prompt,answer)->
            val start=indices.getValue(answer)
            val choices=List(minOf(4,answers.size)){answers[(start+it)%answers.size]}.shuffled(kotlin.random.Random(i))
            val options=choices.mapIndexed{j,value->('A'+j).toString() to value}.toMap()
            Question(prompt,options,listOf(options.entries.single{it.value==answer}.key))
        }
    }

    // God's Eye View USGS source and records: validate the complete replacement before publication.
    data class Event(val place:String,val lat:Double,val lon:Double,val mag:Double,val time:Long?,val depth:Double?=null,val id:String=""){
        fun row()=listOf(time?.let{Instant.ofEpochMilli(it).toString()}.orEmpty(),place,mag.toString(),lat.toString(),lon.toString(),depth?.toString().orEmpty(),WorldSnapshot.depthBand(depth))
    }
    fun earthquakes(raw:String):List<Event>{
        val rows=JSONObject(raw).getJSONArray("features")
        require(rows.length()<=50_000)
        val ids=hashSetOf<String>()
        return buildList<Event>{
            for(i in 0 until rows.length()){
                val f=rows.getJSONObject(i)
                val geom=f.getJSONObject("geometry")
                require(geom.optString("type","Point")=="Point")
                val c=geom.getJSONArray("coordinates")
                val lon=(c.get(0) as Number).toDouble()
                val lat=(c.get(1) as Number).toDouble()
                require(lon in -180.0..180.0&&lat in -90.0..90.0)
                val depth=if(c.isNull(2))null else (c.get(2) as Number).toDouble().also{require(it.isFinite())}
                val p=f.getJSONObject("properties")
                if(p.isNull("mag"))continue
                val mag=(p.get("mag") as Number).toDouble()
                require(mag.isFinite()&&mag<=10)
                if(mag<2.5||p.optString("type","earthquake")!="earthquake")continue
                val time=if(p.isNull("time"))null else (p.get("time") as Number).toDouble().takeIf{it.isFinite()&&it>=0&&it<=253402300799999.0}?.toLong()
                val usgsId=if(f.isNull("id"))"" else f.getString("id")
                val base=usgsId.ifBlank{"event-$time:$lon:$lat:$depth:$mag"}
                val id=if(usgsId.isBlank()&&base in ids)"$base:${i+1}" else base
                require(ids.add(id))
                add(Event(p.optString("place").ifBlank{"$lat, $lon"},lat,lon,mag,time,depth,id))
            }
        }.sortedWith(compareByDescending<Event>{it.time?:Long.MIN_VALUE}.thenBy{it.id})
    }

    fun fall(height:String,gravity:String):List<List<String>>{
        val h=height.toDoubleOrNull()?:return emptyList()
        val g=gravity.toDoubleOrNull()?:return emptyList()
        if(!h.isFinite()||!g.isFinite()||h<=0||g<=0)return emptyList()
        val duration=kotlin.math.sqrt(2*h/g)
        if(!duration.isFinite()||!(duration*g).isFinite())return emptyList()
        return (0..20).map{i->
            val t=duration*(i/20.0)
            listOf(t,if(i==20)0.0 else h-.5*g*t*t,g*t).map{String.format(java.util.Locale.ROOT,"%.3f",it)}
        }
    }
    fun globe(lat:Double,lon:Double,center:Double,tilt:Double):Pair<Float,Float>?{
        val phi=Math.toRadians(lat)
        val delta=Math.toRadians(lon-center)
        val angle=Math.toRadians(tilt)
        val x=kotlin.math.cos(phi)*kotlin.math.sin(delta)
        val y=kotlin.math.sin(phi)
        val z=kotlin.math.cos(phi)*kotlin.math.cos(delta)
        if(y*kotlin.math.sin(angle)+z*kotlin.math.cos(angle)<0)return null
        return x.toFloat() to (z*kotlin.math.sin(angle)-y*kotlin.math.cos(angle)).toFloat()
    }
}

/** A course from Chat can include both prose and an answer bank. Keep the bank off the slides. */
internal object LearningMaterial {
    private fun lines(text:String)=text.lineSequence().map{it.trim()}
        .filter{it.isNotEmpty()&&!it.startsWith("```")}.map{
            if('\t' !in it)it.replace(" :: ","\t") else it
        }.toList()

    fun pages(text:String):List<String>{
        val rows=lines(text)
        val prose=rows.filterNot{it.contains('\t')}
        return OfficeFiles.lessons(prose.ifEmpty{rows.map{it.substringBefore('\t')}}.joinToString("\n"))
    }

    fun questions(text:String):List<ExploreEngines.Question>{
        val rows=lines(text)
        val cards=rows.filter{'\t' in it}
        if(cards.isNotEmpty()){
            val distinct=cards.distinct()
            require(distinct.map{it.substringBefore('\t')}.distinct().size==distinct.size)
            require(distinct.map{it.substringAfter('\t')}.distinct().size>=2)
            return ExploreEngines.quiz(distinct.joinToString("\n"))
        }
        return ExploreEngines.quiz(rows.joinToString("\n"))
    }
}

internal data class StudyAttempt(
    val bank:List<ExploreEngines.Question>,
    val order:List<Int> = bank.indices.toList(),
    val answers:List<String> = emptyList(),
    val round:Int=1
){
    init{
        require(order.isNotEmpty()&&round>0&&answers.size<=order.size)
        require(order.all{it in bank.indices}&&order.distinct().size==order.size)
        require(answers.indices.all{answers[it] in bank[order[it]].options})
    }
    val current get()=order.getOrNull(answers.size)?.let{bank[it]}
    val missed get()=answers.indices.filterNot{bank[order[it]].correct(listOf(answers[it]))}
    fun answer(key:String):StudyAttempt{
        require(key in requireNotNull(current).options)
        return copy(answers=answers+key)
    }
    fun retry():StudyAttempt{
        require(current==null&&missed.isNotEmpty())
        return StudyAttempt(bank,missed.map{order[it]},round=round+1)
    }
    fun result(i:Int):List<String>{
        val q=bank[order[i]]
        return listOf(q.prompt,q.options.getValue(answers[i]),q.options.getValue(q.key.single()))
    }
    fun save(source:String):String=JSONObject().put("version",1).put("source",source)
        .put("round",round).put("order",org.json.JSONArray(order))
        .put("answers",org.json.JSONArray(answers.mapIndexed{i,k->bank[order[i]].options.getValue(k)})).toString()
    companion object {
        fun restore(raw:String):Pair<String,StudyAttempt>{
            val saved=JSONObject(raw)
            require(saved.getInt("version")==1)
            val source=saved.getString("source")
            val bank=LearningMaterial.questions(source)
            val ids=saved.getJSONArray("order")
            val order=List(ids.length()){ids.getInt(it)}
            val choices=saved.getJSONArray("answers")
            require(choices.length()<=order.size)
            val answers=List(choices.length()){i->
                bank[order[i]].options.entries.single{it.value==choices.getString(i)}.key
            }
            return source to StudyAttempt(bank,order,answers,saved.getInt("round"))
        }
    }
}
