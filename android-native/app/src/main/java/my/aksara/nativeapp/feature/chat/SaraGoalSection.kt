package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.PersonalGoal
import my.aksara.nativeapp.core.storage.PersonalGoalDraft
import my.aksara.nativeapp.core.storage.PersonalGoals

/** A local editor over canonical memory; no automatic goal creation, network call or task execution. */
@Composable internal fun SaraGoalSection(chat:ChatState?,onSave:(PersonalGoalDraft)->Unit,onDelete:(String)->Unit){
    AksaraText(uiLabel("Goals","Matlamat"),size=15f,weight=600)
    if(chat?.loaded!=true||!chat.memoryEnabled){
        AksaraText(uiLabel("Goals are unavailable while memory is disabled or loading.","Matlamat tidak tersedia ketika memori dimatikan atau sedang dimuatkan."),size=11f)
        return
    }
    val saving=chat.goalStatus=="saving"
    val enabled=!saving&&!chat.busy
    var editing by remember{mutableStateOf(false)}
    var id by remember{mutableStateOf<String?>(null)}
    var title by remember{mutableStateOf("")}
    var progress by remember{mutableStateOf("0")}
    var evidence by remember{mutableStateOf("")}
    var reviewDate by remember{mutableStateOf("")}
    var milestoneConfirmed by remember{mutableStateOf(false)}
    var confirmDelete by remember{mutableStateOf<String?>(null)}
    fun begin(goal:PersonalGoal?){
        id=goal?.id;title=goal?.title.orEmpty();progress=(goal?.progress?:0).toString()
        evidence=goal?.evidence.orEmpty();reviewDate=goal?.reviewDate.orEmpty();milestoneConfirmed=false;editing=true;confirmDelete=null
    }
    LaunchedEffect(chat.goalStatus){
        if(chat.goalStatus=="saved"||chat.goalStatus=="deleted"){editing=false;confirmDelete=null}
    }
    chat.personalGoals.forEach{goal->
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp,role=LiquidGlassRole.Row){
            Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                AksaraText(goal.title,size=13f,weight=600)
                AksaraText(goal.progress.toString()+"%",size=12f,color=AksaraUnifiedGlass.secondary)
                if(goal.reviewDate.isNotBlank())AksaraText(uiLabel("Review: ","Semak: ")+goal.reviewDate,size=11f)
                if(goal.evidence.isNotBlank())AksaraText(uiLabel("Your evidence: ","Bukti awak: ")+goal.evidence,size=11f)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton(uiLabel("Edit","Sunting"),{begin(goal)},Modifier.weight(1f),height=36.dp,enabled=enabled)
                    AksaraButton(uiLabel("Delete","Padam"),{confirmDelete=goal.id;editing=false},Modifier.weight(1f),height=36.dp,enabled=enabled)
                }
                if(confirmDelete==goal.id){
                    AksaraText(uiLabel("Delete this saved goal?","Padam matlamat tersimpan ini?"),size=11f)
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        AksaraButton(uiLabel("Cancel","Batal"),{confirmDelete=null},Modifier.weight(1f),height=36.dp)
                        AksaraButton(uiLabel("Confirm delete","Sahkan padam"),{onDelete(goal.id)},Modifier.weight(1f),height=36.dp,enabled=enabled)
                    }
                }
            }
        }
    }
    if(editing){
        GoalInput(uiLabel("Goal","Matlamat"),title,{title=it.take(160);milestoneConfirmed=false},enabled,"goal-title")
        GoalInput(uiLabel("Progress (0–100%)","Kemajuan (0–100%)"),progress,{progress=it.filter{c->c in '0'..'9'}.take(3);milestoneConfirmed=false},enabled,"goal-progress")
        GoalInput(uiLabel("Evidence (required at 100%)","Bukti (wajib pada 100%)"),evidence,{evidence=it.take(500);milestoneConfirmed=false},enabled,"goal-evidence")
        GoalInput(uiLabel("Review date (YYYY-MM-DD, optional)","Tarikh semakan (YYYY-MM-DD, pilihan)"),reviewDate,{reviewDate=it.take(10)},enabled,"goal-review")
        val canMark=(progress.toIntOrNull()?:-1) in 1..99&&evidence.isNotBlank()
        if(canMark)AksaraButton(
            if(milestoneConfirmed)uiLabel("Milestone confirmed · Undo","Pencapaian disahkan · Batal")else uiLabel("Confirm this milestone","Sahkan pencapaian ini"),
            {milestoneConfirmed=!milestoneConfirmed},Modifier.fillMaxWidth(),height=36.dp,enabled=enabled)
        val draft=PersonalGoalDraft(id,title,progress.toIntOrNull()?:-1,evidence,reviewDate,canMark&&milestoneConfirmed)
        AksaraText(uiLabel("Save explicitly to your encrypted local memory. Completion is based on your confirmation.","Simpan secara jelas ke memori setempat tersulit. Penyiapan berdasarkan pengesahan awak."),size=11f)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Cancel","Batal"),{editing=false},Modifier.weight(1f),height=36.dp,enabled=!saving)
            AksaraButton(uiLabel("Save goal","Simpan matlamat"),{onSave(draft)},Modifier.weight(1f).semantics{testTag="sara-goal-save"},height=36.dp,enabled=enabled&&PersonalGoals.validDraft(draft))
        }
    }else AksaraButton(uiLabel("Add goal","Tambah matlamat"),{begin(null)},Modifier.fillMaxWidth().semantics{testTag="sara-goal-add"},height=40.dp,enabled=enabled&&chat.personalGoals.size<PersonalGoals.MAX_GOALS)
    val message=when(chat.goalStatus){
        "saving"->uiLabel("Saving…","Menyimpan…")
        "saved"->uiLabel("Goal saved locally.","Matlamat disimpan setempat.")
        "deleted"->uiLabel("Goal deleted.","Matlamat dipadam.")
        "failed"->uiLabel("Goal could not be saved.","Matlamat tidak dapat disimpan.")
        "invalid"->uiLabel("Check the goal details.","Semak butiran matlamat.")
        "unavailable"->uiLabel("Goal changes are unavailable right now.","Perubahan matlamat belum tersedia.")
        else->""
    }
    if(message.isNotBlank())AksaraText(message,size=11f,color=AksaraUnifiedGlass.secondary)
}

@Composable private fun GoalInput(label:String,value:String,onChange:(String)->Unit,enabled:Boolean,tag:String){
    AksaraText(label,size=11f,color=AksaraUnifiedGlass.secondary)
    AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=40.dp),radius=13.dp,role=LiquidGlassRole.Row){
        BasicTextField(value,onChange,Modifier.fillMaxWidth().padding(10.dp).semantics{testTag=tag},enabled=enabled,
            textStyle=AksaraTypography.style(12f,17f),cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
    }
}
