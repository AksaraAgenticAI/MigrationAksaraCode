package my.aksara.nativeapp.feature.chat

import android.app.Application
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.storage.Message

/** The models that mark a reply as the outcome of an autonomous task: answered live, or restored after a restart. */
internal object AutonomousTaskMessage {
    const val RESTORED="autonomous-workspace-v15"
    val models=setOf(RESTORED,ChatAutonomousTurn.MODEL)
}

/** Reconstructs terminal autonomous receipts without changing archive ownership. */
internal object ChatAutonomousRecovery {
    fun recover(context:Application,messages:List<Message>):List<Message> = messages.map{m->
        if(m.role!="assistant"||(!m.incomplete&&m.text.isNotBlank()))m else {
            val status=AutonomousMediaService.receipt(context,m.id)
            val artifact=if(status!=null)AutonomousArtifacts.lookup(context,m.id)else null
            if(artifact!=null){
                val detail=if(artifact.kind==AutonomousCore.Kind.ZIP)AutonomousWorkspace.bundleSummary(artifact.file)+"\n" else ""
                m.copy(text=appText("**Aksara Autonomous · result ready**\n\n","**Aksara Autonomous · hasil tersedia**\n\n")+artifact.file.name+" · "+artifact.file.length()+" bytes\n"+detail+appText("Use Save or Share.","Gunakan Save atau Share."),incomplete=false,provider="aksara_local",model=AutonomousTaskMessage.RESTORED,toolsUsed=listOf("autonomous.artifact"))
            }else if(status in setOf("failed","cancelled","interrupted","complete","recoverable","unknown","recovered")){
                m.copy(text="Autonomous · "+status+"\nID: "+m.id,
                    incomplete=false,provider="aksara_local",model=AutonomousTaskMessage.RESTORED)
            }else m
        }
    }
}
