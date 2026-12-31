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
    data class Event(val place:String,val lat:Double,val lon:Double,val mag:Double,val time:Long){
        fun row()=listOf(Instant.ofEpochMilli(time).toString(),place,mag.toString(),lat.toString(),lon.toString())
    }
    fun earthquakes(raw:String):List<Event>{
        val rows=JSONObject(raw).getJSONArray("features")
        val ids=hashSetOf<String>()
        return buildList<Event>{
            for(i in 0 until rows.length()){
                val f=rows.getJSONObject(i)
                val geom=f.getJSONObject("geometry")
                require(geom.getString("type")=="Point")
                val c=geom.getJSONArray("coordinates")
                val lon=(c.get(0) as Number).toDouble()
                val lat=(c.get(1) as Number).toDouble()
                require(lon in -180.0..180.0&&lat in -90.0..90.0)
                if(!c.isNull(2))require((c.get(2) as Number).toDouble().isFinite())
                val p=f.getJSONObject("properties")
                if(p.isNull("mag"))continue
                val mag=(p.get("mag") as Number).toDouble()
                require(mag.isFinite()&&mag<=10)
                if(mag<2.5||p.optString("type","earthquake")!="earthquake")continue
                val time=(p.get("time") as Number).toLong()
                require(ids.add(f.optString("id").ifBlank{"$time/$lat/$lon/$i"}))
                add(Event(p.optString("place").ifBlank{"$lat, $lon"},lat,lon,mag,time))
            }
        }.sortedByDescending{it.time}
    }
}
