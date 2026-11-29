package my.aksara.nativeapp.core.storage

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Bounded, read-only parsing. Oversized/invalid data falls back to source preview. */
internal object ArtifactStructuredData {
    fun csv(raw:String):List<List<String>>{
        require(raw.length<=256*1024&&!raw.contains("\n[Preview limited to"))
        val rows=mutableListOf<List<String>>()
        val row=mutableListOf<String>()
        val cell=StringBuilder()
        var quoted=false
        var closed=false
        var i=0
        fun push(){require(row.size<64);row.add(cell.toString());cell.clear();closed=false}
        fun end(){push();require(rows.size<500);rows.add(row.toList());row.clear()}
        while(i<raw.length){
            val c=raw[i++]
            if(quoted){
                if(c=='"'){
                    if(i<raw.length&&raw[i]=='"'){cell.append('"');i++}else{quoted=false;closed=true}
                }else cell.append(c)
            }else when(c){
                '"'->{require(cell.isEmpty()&&!closed);quoted=true}
                ','->push()
                '\n'->end()
                '\r'->{if(i<raw.length&&raw[i]=='\n')i++;end()}
                else->{require(!closed);cell.append(c)}
            }
        }
        require(!quoted)
        if(row.isNotEmpty()||cell.isNotEmpty()||closed)end()
        require(rows.isNotEmpty())
        return rows
    }
    data class Node(val path:String,val label:String,val value:String,val depth:Int,val branch:Boolean)
    fun json(raw:String):List<Node>{
        require(raw.length<=256*1024&&!raw.contains("\n[Preview limited to"))
        val parser=JSONTokener(raw);val root=parser.nextValue();require(parser.nextClean()==0.toChar())
        val out=mutableListOf<Node>()
        fun walk(path:String,label:String,v:Any?,depth:Int){
            require(depth<=24&&out.size<3000)
            when(v){
                is JSONObject->{out.add(Node(path,label,"{"+v.length()+"}",depth,true));v.keys().forEach{key->walk(path+"/"+key.replace("~","~0").replace("/","~1"),key,v.opt(key),depth+1)}}
                is JSONArray->{out.add(Node(path,label,"["+v.length()+"]",depth,true));for(i in 0 until v.length())walk(path+"/"+i,i.toString(),v.opt(i),depth+1)}
                else->out.add(Node(path,label,if(v==null||v==JSONObject.NULL)"null" else v.toString(),depth,false))
            }
        }
        walk("$","root",root,0);return out
    }
}
