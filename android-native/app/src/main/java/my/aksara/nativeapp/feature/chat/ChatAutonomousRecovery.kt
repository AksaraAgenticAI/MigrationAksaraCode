package my.aksara.nativeapp.feature.chat

import android.app.Application
import my.aksara.nativeapp.core.storage.Message

/** Reconstructs terminal autonomous receipts without changing archive ownership. */
internal object ChatAutonomousRecovery {
    fun recover(context:Application,messages:List<Message>):List<Message> = messages.map{m->
        if(m.role!="assistant"||(!m.incomplete&&m.text.isNotBlank()))m else {
            val status=AutonomousMediaService.receipt(context,m.id)
            val artifact=if(status!=null)AutonomousArtifacts.lookup(context,m.id)else null
            if(artifact!=null){
                val detail=if(artifact.kind==AutonomousCore.Kind.ZIP)AutonomousWorkspace.bundleSummary(artifact.file)+"\n" else ""
                m.copy(text="**Aksara Autonomous · hasil tersedia**\n\n"+artifact.file.name+" · "+artifact.file.length()+" bytes\n"+detail+"Gunakan Save atau Share.",incomplete=false,provider="aksara_local",model="autonomous-workspace-v15",toolsUsed=listOf("autonomous.artifact"))
            }else if(status in setOf("failed","cancelled","interrupted","complete","recoverable","unknown","recovered")){
                val hint=AutonomousMediaService.resumeHint(context,m.id)
                m.copy(text="Autonomous · "+status+"\nID: "+m.id+
                    (hint?.let{"\nResume: "+it}?: "\nSemak /agent status atau /agent projects untuk checkpoint."),
                    incomplete=false,provider="aksara_local",model="autonomous-workspace-v15")
            }else m
        }
    }
}
