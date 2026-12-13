package my.aksara.nativeapp.feature.chat

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.mcp.McpIntegrationService
import my.aksara.nativeapp.core.mcp.StreamableMcpClient
import org.json.JSONObject
import java.time.LocalDate

/** Direct user-approved, read-only Google Tasks MCP projection. No provider prompt or raw task persistence. */
internal object SaraTaskProjection {
    const val SERVER="connector-tasks"
    const val TOOL="list_tasks"
    const val TTL_MS=5*60_000L
    data class Summary(val due:Int,val overdue:Int,val complete:Boolean){
        fun ids()=buildList{
            if(due>0)add("sara.day.tasks.due")
            if(overdue>0)add("sara.day.tasks.overdue")
        }
    }
    data class Snapshot(val summary:Summary,val date:LocalDate,val at:Long,val registration:McpIntegrationService.ServerSummary)
    internal fun summarize(pages:List<JSONObject>,today:LocalDate):Summary{
        require(pages.size in 1..3)
        val seen=mutableSetOf<String>()
        var due=0;var overdue=0
        for(page in pages){
            require(!page.has("nextPageToken")||page.opt("nextPageToken") is String)
            require(page.has("tasks")||page.has("nextPageToken")||page.length()==0)
            val tasks=page.optJSONArray("tasks")?:if(!page.has("tasks"))org.json.JSONArray()else error("Invalid task list")
            require(tasks.length()<=100)
            for(i in 0 until tasks.length()){
                val row=tasks.getJSONObject(i)
                val id=row.get("id") as? String?:error("Invalid task ID")
                require(id.isNotBlank())
                for(field in listOf("completed","deleted"))require(!row.has(field)||row.opt(field) is Boolean)
                if(!seen.add(id)||row.optBoolean("completed",false)||row.optBoolean("deleted",false))continue
                // Deadline is distinct from the scheduled work date. Never infer one from the other.
                if(!row.has("deadlineDate"))continue
                val date=LocalDate.parse(row.getString("deadlineDate"))
                if(date==today)due++ else if(date<today)overdue++
            }
        }
        return Summary(due,overdue,pages.last().optString("nextPageToken").isBlank())
    }
    internal fun page(result:StreamableMcpClient.ToolResult):JSONObject{
        require(!result.isError)
        result.structuredContent?.let{require(it.toString().length<=500_000);return it}
        require(result.content.length() in 1..8)
        val candidates=(0 until result.content.length()).mapNotNull{i->
            val item=result.content.optJSONObject(i)?:return@mapNotNull null
            if(item.optString("type")!="text")return@mapNotNull null
            val text=item.optString("text")
            require(text.length<=500_000)
            runCatching{JSONObject(text)}.getOrNull()?.takeIf{it.has("tasks")||it.has("nextPageToken")||it.length()==0}
        }
        return candidates.singleOrNull()?:error("Unrecognized Google Tasks result")
    }
    fun valid(context:Context,snapshot:Snapshot,today:LocalDate=LocalDate.now(),now:Long=android.os.SystemClock.elapsedRealtime()):Boolean{
        if(today!=snapshot.date||now-snapshot.at !in 0..TTL_MS)return false
        return runCatching{McpIntegrationService.get(context).eligibleScopedRead(snapshot.registration,TOOL)}.getOrDefault(false)
    }
    suspend fun read(context:Context,today:LocalDate=LocalDate.now()):Snapshot=withContext(Dispatchers.IO){
        withTimeout(45_000L){
            val service=McpIntegrationService.get(context)
            val registration=service.registrations().singleOrNull{it.id==SERVER}?:error("Connect Google Tasks first.")
            require(service.eligibleScopedRead(registration,TOOL)){"Google Tasks read-only authorization and reviewed list_tasks are required."}
            val tool=service.ensureConnected(SERVER).singleOrNull{it.name==TOOL}?:error("Reviewed task-list tool is unavailable.")
            val pages=mutableListOf<JSONObject>()
            val tokens=mutableSetOf<String>()
            var next=""
            do{
                require(service.eligibleScopedRead(registration,TOOL)){"Google Tasks authorization changed."}
                val args=JSONObject().put("pageSize",100).put("filter",JSONObject().put("state","UNCOMPLETED"))
                if(next.isNotBlank())args.put("pageToken",next)
                val result=service.callTool(SERVER,TOOL,args,userApproved=true,expectedServer=registration,expectedTool=tool)
                val row=page(result)
                require(!row.has("nextPageToken")||row.opt("nextPageToken") is String)
                pages+=row
                next=row.optString("nextPageToken")
                require(next.length<=4096&&(next.isBlank()||tokens.add(next))){"Invalid task pagination"}
            }while(next.isNotBlank()&&pages.size<3)
            require(service.eligibleScopedRead(registration,TOOL)){"Google Tasks authorization changed."}
            Snapshot(summarize(pages,today),today,android.os.SystemClock.elapsedRealtime(),registration)
        }
    }
}
