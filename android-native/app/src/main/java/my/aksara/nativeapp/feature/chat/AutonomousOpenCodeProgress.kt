package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/** Bounded upstream JSON evidence. No raw commands, paths, or tool output are emitted. */
internal class OpenCodeOutcomeUnverified:IllegalStateException("OpenCode outcome unverified: terminal step or tool completion missing. Inspect the workspace before retrying.")

internal class AutonomousOpenCodeProgress {
    private var offset=0L
    private val pending=mutableMapOf<String,String>()
    private var terminal=false
    private var fatal=false
    private val answer=StringBuilder()
    internal fun finalText():String=answer.toString().trim()
    internal fun complete():Boolean=terminal&&!fatal&&pending.isEmpty()
    fun drain(file:File,emit:(String,String)->Unit,final:Boolean=false){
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
                if(!ended&&!final){offset=start;break}
                offset=end
                val j=runCatching{JSONObject(String(line.toByteArray(Charsets.ISO_8859_1),Charsets.UTF_8))}.getOrNull()?:continue
                accept(j,emit)
            }
        }
    }
    internal fun accept(j:JSONObject,emit:(String,String)->Unit){
        val part=j.optJSONObject("part")
        when(j.optString("type")){
            "step_start"->{terminal=false;emit("autonomous.agent.response","running")}
            "text"->{
                val text=part?.optString("text").orEmpty()
                if(text.length+answer.length>100_000)fatal=true else answer.append(text)
                emit("autonomous.agent.response","returned")
            }
            "tool_use"->{
                val key=when(part?.optString("tool")?.lowercase(java.util.Locale.ROOT)){
                    "bash","shell","terminal"->"autonomous.agent.shell"
                    "read","write","edit","glob","grep","apply_patch"->"autonomous.agent.files"
                    else->"autonomous.agent.tool"
                }
                val call=part?.optString("callID").orEmpty().ifBlank{part?.optString("id").orEmpty()}
                val state=part?.optJSONObject("state")?.optString("status")
                if(call.isBlank()){
                    // Never let an unidentified terminal tool record clear another call.
                    if(state in setOf("pending","running"))fatal=true
                    emit(key,if(state=="error")"unavailable" else "partial")
                    return
                }
                when(state){
                    "pending","running"->{pending[call]=key;terminal=false;emit(key,"running")}
                    "completed","error"->{
                        pending.remove(call)
                        emit(key,if(key in pending.values)"running" else if(state=="error")"unavailable" else "returned")
                    }
                }
            }
            "step_finish"->{
                val reason=part?.optString("reason").orEmpty()
                terminal=EngineeringRoutePolicy.completedOpenCodeStep(reason)
                if(reason in setOf("error","length","content-filter"))fatal=true
                if(terminal)emit("autonomous.agent.response","returned")
            }
            "error"->{fatal=true;terminal=false;emit("autonomous.agent.response","unavailable")}
        }
    }
    fun finish(emit:(String,String)->Unit){
        // Incomplete tool events are not treated as success just because the process exited.
        pending.values.toSet().forEach{emit(it,"partial")}
    }
}
