package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/** Read complete upstream JSON records only. Never expose raw commands, paths, or output. */
internal class AutonomousOpenCodeProgress {
    private var offset=0L
    private val pending=mutableSetOf<String>()
    fun drain(file:File,emit:(String,String)->Unit){
        if(!file.isFile||file.length()>512_000)return
        RandomAccessFile(file,"r").use{reader->
            reader.seek(offset)
            while(reader.filePointer<reader.length()){
                val start=reader.filePointer
                val line=reader.readLine()?:break
                val end=reader.filePointer
                reader.seek(end-1)
                val ended=reader.read()==10
                reader.seek(end)
                if(!ended){offset=start;break}
                offset=end
                val j=runCatching{JSONObject(String(line.toByteArray(Charsets.ISO_8859_1),Charsets.UTF_8))}.getOrNull()?:continue
                val part=j.optJSONObject("part")
                when(j.optString("type")){
                    "step_start"->set("autonomous.agent.response","running",emit)
                    "text"->set("autonomous.agent.response","returned",emit)
                    "tool_use"->{
                        val key=when(part?.optString("tool")?.lowercase()){
                            "bash","shell","terminal"->"autonomous.agent.shell"
                            "read","write","edit","glob","grep","apply_patch"->"autonomous.agent.files"
                            else->"autonomous.agent.tool"
                        }
                        when(part?.optJSONObject("state")?.optString("status")){
                            "pending","running"->set(key,"running",emit)
                            "completed"->set(key,"returned",emit)
                            "error"->set(key,"unavailable",emit)
                        }
                    }
                    "step_finish"->if(part?.optString("reason")=="stop")set("autonomous.agent.response","returned",emit)
                    "error"->set("autonomous.agent.response","unavailable",emit)
                }
            }
        }
    }
    private fun set(key:String,status:String,emit:(String,String)->Unit){
        if(status=="running")pending.add(key)else pending.remove(key)
        emit(key,status)
    }
    fun finish(emit:(String,String)->Unit){
        // Incomplete tool events are not treated as success just because the process exited.
        pending.toList().forEach{emit(it,"partial")};pending.clear()
    }
}
