package my.aksara.nativeapp.core.linux

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*

/** One folder directly in ~/projects. [git] says only that Git keeps something there; the rest comes from Git itself. */
internal data class CortexProjectFolder(val name:String,val changed:Long,val git:Boolean)
/** [changes] is -1 when Git would not read the folder. */
internal data class CortexProjectState(val branch:String,val changes:Int)

internal object CortexProjectFolders {
    const val LIMIT=100
    private val plain=Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*")
    private val repository=Regex("(?:https://github\\.com/|git@github\\.com:)?([A-Za-z0-9][A-Za-z0-9-]{0,38})/([A-Za-z0-9_.-]{1,100}?)(?:\\.git)?/?")

    /** Newest first. Links are left out: what they point at is not in this folder. */
    fun list(projects:File):List<CortexProjectFolder> {
        if(Files.isSymbolicLink(projects.toPath()))return emptyList()
        return projects.listFiles().orEmpty().filter{!it.name.startsWith(".")&&!Files.isSymbolicLink(it.toPath())&&it.isDirectory}.map{folder->
            val git=File(folder,".git")
            CortexProjectFolder(folder.name,maxOf(folder.lastModified(),File(git,"logs/HEAD").lastModified()),git.exists())
        }.sortedWith(compareByDescending<CortexProjectFolder>{it.changed}.thenBy{it.name}).take(LIMIT)
    }
    fun states(lines:List<String>,names:List<String>):Map<String,CortexProjectState> = lines.mapNotNull{line->
        val row=line.split('\t');if(row.size!=3)return@mapNotNull null
        val name=row[0].toIntOrNull()?.let(names::getOrNull)?:return@mapNotNull null
        name to CortexProjectState(row[1],row[2].toIntOrNull()?:-1)
    }.toMap()

    private fun quoted(name:String)=if(plain.matches(name))name else "'"+name.replace("'","'\\''")+"'"
    fun open(name:String)="cd ~/projects/"+quoted(name)
    fun validName(name:String)=name.isNotBlank()&&name.length<=80&&name.trim()==name&&!name.startsWith(".")&&!name.startsWith("-")&&'/' !in name&&name.none(Char::isISOControl)
    fun create(name:String)="mkdir -p ~/projects/"+quoted(name)+" && "+open(name)
    /** OWNER/REPOSITORY or its address on GitHub; null for anything else. */
    fun clone(text:String):String? {
        val (owner,name)=repository.matchEntire(text.trim())?.destructured?:return null
        if(name=="."||name==".."||name.startsWith("-"))return null
        return "mkdir -p ~/projects && cd ~/projects && git clone https://github.com/$owner/$name.git && cd "+quoted(name)
    }
}

internal enum class ServerPage { TERMINAL,TASK,FILES }
private enum class NewProject { FOLDER,CLONE }

/** Folders in ~/projects and the SSH servers. It asks Git and shows the answer; every action runs in the open Terminal. */
@Composable internal fun CortexProjectsPanel(vm:CortexPreviewViewModel,onTerminal:(String)->Unit,onFiles:(String)->Unit,onServer:(CortexProject,ServerPage)->Unit,onStarted:()->Unit) {
    val context=LocalContext.current.applicationContext
    var folders by remember{mutableStateOf<List<CortexProjectFolder>?>(null)}
    var states by remember{mutableStateOf(emptyMap<String,CortexProjectState>())}
    var asked by remember{mutableStateOf(false)}
    var open by remember{mutableStateOf<String?>(null)}
    var making by remember{mutableStateOf<NewProject?>(null)}
    var task by remember{mutableStateOf<String?>(null)}
    var changes by remember{mutableStateOf<String?>(null)}
    val resume=CortexResumeTick()
    LaunchedEffect(resume) {
        if(vm.ssh.profiles.isEmpty())vm.ssh.refresh()
        val home=CortexPreviewRuntime.home(context)
        val found=withContext(Dispatchers.IO){CortexProjectFolders.list(File(home,"projects"))}
        folders=found;asked=false
        val names=found.filter{it.git}.map{it.name}
        try {if(names.isNotEmpty())CortexPanelProbe.projects(context,names.map{guestPath(context,it)}){states=states+CortexProjectFolders.states(it,names)}}
        catch(e:CancellationException){throw e}catch(_:Exception){}
        asked=true
    }
    ProjectText(uiLabel("Folders in ~/projects and servers you added in SSH.","Folder dalam ~/projects dan server yang anda tambah dalam SSH."))
    if(vm.ssh.notice.isNotBlank())ProjectText(vm.ssh.notice)
    val list=folders
    if(list!=null&&list.isEmpty()&&vm.ssh.profiles.none{it.remote})ProjectText(uiLabel("No projects yet. Make a folder or get one from GitHub.","Belum ada projek. Buat folder atau ambil dari GitHub."))
    val day=remember{DateFormat.getDateInstance(DateFormat.MEDIUM)}
    list.orEmpty().forEach{folder->key(folder.name){
        val state=states[folder.name]
        val count=when{
            !folder.git->""
            state==null->if(asked)uiLabel("Unknown","Tidak diketahui") else "…"
            state.changes<0->uiLabel("Unknown","Tidak diketahui")
            state.changes==0->uiLabel("No changes","Tiada perubahan")
            state.changes==1->uiLabel("1 change","1 perubahan")
            else->uiLabel("${state.changes} changes","${state.changes} perubahan")
        }
        val detail=listOf(if(!folder.git)uiLabel("Not a Git repository","Bukan repository Git") else state?.branch.orEmpty(),day.format(Date(folder.changed))).filter{it.isNotEmpty()}.joinToString(" · ")
        ProjectRow(folder.name,detail,count,open==folder.name,{open=if(open==folder.name)null else folder.name}) {
            ProjectActions(listOf(
                Triple("terminal","Terminal"){onTerminal(CortexProjectFolders.open(folder.name))},
                Triple("pencil",uiLabel("New Task","Tugasan Baru")){task=folder.name},
                Triple("cortex-folder",uiLabel("Files","Fail")){onFiles("projects/"+folder.name)})+
                if(folder.git)listOf(Triple("git-branch",uiLabel("Changes","Perubahan")){changes=folder.name}) else emptyList())
        }
    }}
    vm.ssh.profiles.filter{it.remote}.forEach{target->key(target.revision){
        val id="ssh:"+target.revision
        ProjectRow(target.name,uiLabel("SSH · checked on opening","SSH · disemak semasa dibuka"),"",open==id,{open=if(open==id)null else id}) {
            ProjectActions(listOf(
                Triple("terminal","Terminal"){onServer(target,ServerPage.TERMINAL)},
                Triple("pencil",uiLabel("New Task","Tugasan Baru")){onServer(target,ServerPage.TASK)},
                Triple("cortex-folder",uiLabel("Files & Changes","Fail & Perubahan")){onServer(target,ServerPage.FILES)}))
        }
    }}
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        AksaraButton(uiLabel("New Folder","Folder Baru"),{making=NewProject.FOLDER},Modifier.weight(1f).testTag("projects-new"),height=44.dp,size=12.5f)
        AksaraButton(uiLabel("Clone from GitHub","Clone dari GitHub"),{making=NewProject.CLONE},Modifier.weight(1f).testTag("projects-clone"),height=44.dp,size=12.5f)
    }
    ProjectText(uiLabel("Changes come from Git itself. This page never commits, sends or deletes.","Perubahan datang daripada Git sendiri. Halaman ini tidak pernah commit, hantar atau padam."))

    making?.let{kind->
        val folder=kind==NewProject.FOLDER
        ProjectPrompt(if(folder)uiLabel("New Folder","Folder Baru") else uiLabel("Clone from GitHub","Clone dari GitHub"),
            if(folder)uiLabel("Folder name","Nama folder") else "OWNER/REPOSITORY",
            if(folder)uiLabel("It is made in ~/projects, in the Terminal.","Ia dibuat dalam ~/projects, melalui Terminal.") else uiLabel("The Terminal shows the download. A private repository needs GitHub connected first.","Terminal tunjuk muat turunnya. Repository peribadi perlukan GitHub disambung dahulu."),
            if(folder)uiLabel("Create","Buat") else "Clone",single=true,
            valid={if(folder)CortexProjectFolders.validName(it)&&list.orEmpty().none{had->had.name==it} else CortexProjectFolders.clone(it)!=null},onDismiss={making=null}) {
            making=null
            onTerminal(if(folder)CortexProjectFolders.create(it) else CortexProjectFolders.clone(it)!!)
            true
        }
    }
    task?.let{name->
        ProjectPrompt(uiLabel("New Task","Tugasan Baru")+" · "+name,uiLabel("What should be done?","Apa yang perlu dibuat?"),
            uiLabel("An agent works in this folder and may change its files.","Agen bekerja dalam folder ini dan boleh mengubah failnya."),uiLabel("Start","Mula"),single=false,
            valid={it.isNotBlank()&&it.length<=CortexNativeAgentController.MAX_PROMPT},onDismiss={task=null}) {prompt->
            val root=org.cortex.terminal.runtime.Environment.getCortexRoot(context)
            val place=CortexWorkingDirectory.recheck(File(CortexPreviewRuntime.home(context).canonicalFile,"projects/$name"),root,CortexAgentRuntime.rootAliases(context))
            if(place !is CortexWorkingDirectory.Result.Ready||vm.ssh.taskLocked)return@ProjectPrompt false
            vm.chooseSsh(null);vm.selectSlot(CortexSlot.MAIN)
            vm.submitTask(prompt.trim(),place.host.path).also{if(it){task=null;onStarted()}}
        }
    }
    changes?.let{name->
        val text by produceState<List<String>?>(null,name){
            value=try {CortexPanelProbe.changes(context,guestPath(context,name)).let{it.lines+listOfNotNull(it.stopped)}}
                catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
        }
        CortexModal(uiLabel("Changes","Perubahan"),onClose={changes=null}) {
            val lines=text
            ProjectText(name)
            if(lines==null)ProjectText(uiLabel("Reading…","Membaca…"))
            else if(lines.all{it.isBlank()})ProjectText(uiLabel("Git gave no answer.","Git tidak memberi jawapan."))
            else SelectionContainer {
                val added=AksaraSemanticColour.success;val removed=AksaraSemanticColour.error
                BasicText(remember(lines,added,removed){diffText(lines,added,removed)},Modifier.horizontalScroll(rememberScrollState()),
                    style=AksaraTypography.style(11.5f,16.5f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.mono),softWrap=false)
            }
        }
    }
}

private fun guestPath(context:Context,name:String):String =
    CortexPreviewRuntime.agentPath(context,File(CortexPreviewRuntime.home(context),"projects/$name").absolutePath)

internal fun diffText(lines:List<String>,added:Color,removed:Color)=buildAnnotatedString {
    var body=false
    lines.forEachIndexed{index,line->
        if(index>0)append('\n')
        if(line.startsWith("diff --git "))body=false else if(line.startsWith("@@"))body=true
        val colour=if(!body)null else if(line.startsWith("+"))added else if(line.startsWith("-"))removed else null
        val from=length;append(line)
        if(colour!=null)addStyle(SpanStyle(color=colour),from,length)
    }
}

@Composable private fun ProjectText(text:String)=AksaraText(text,Modifier.padding(horizontal=2.dp),size=11.5f,line=16f,color=AksaraUnifiedGlass.secondary)

@Composable private fun ProjectRow(name:String,detail:String,side:String,open:Boolean,onClick:()->Unit,actions:@Composable ()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().testTag("project-$name"),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick).padding(horizontal=12.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
                AksaraIcon("cortex-folder",Modifier.size(18.dp),AksaraUnifiedGlass.primary)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)) {
                    AksaraText(name,size=13.5f,line=18f,weight=600,color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
                    AksaraText(detail,size=11f,line=15f,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if(side.isNotEmpty())AksaraText(side,size=11f,line=15f,weight=600,color=AksaraUnifiedGlass.primary,maxLines=1)
            }
            if(open)Box(Modifier.padding(start=10.dp,end=10.dp,bottom=10.dp)){actions()}
        }
    }
}
@Composable private fun ProjectActions(actions:List<Triple<String,String,()->Unit>>) {
    Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
        actions.chunked(2).forEach{pair->Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            pair.forEach{(_,label,run)->AksaraButton(label,run,Modifier.weight(1f),height=40.dp,size=12f)}
        }}
    }
}

/** [onDone] returns false when it could not start; the text then stays. */
@Composable private fun ProjectPrompt(title:String,hint:String,note:String,action:String,single:Boolean,valid:(String)->Boolean,onDismiss:()->Unit,onDone:(String)->Boolean) {
    var text by remember{mutableStateOf("")}
    var refused by remember{mutableStateOf(false)}
    AksaraGlassAlertDialog(onDismiss,title={AksaraText(title,size=17f,weight=600,maxLines=1,overflow=TextOverflow.Ellipsis)},text={
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
            AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=if(single)50.dp else 96.dp,max=220.dp),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                BasicTextField(text,{text=it;refused=false},Modifier.fillMaxWidth().padding(14.dp).testTag("projects-field").semantics{contentDescription=hint},singleLine=single,
                    textStyle=AksaraTypography.style(14f,20f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(AksaraUnifiedGlass.primary),
                    decorationBox={inner->Box{if(text.isEmpty())AksaraText(hint,size=14f,line=20f,color=AksaraUnifiedGlass.muted);inner()}})
            }
            AksaraText(if(refused)uiLabel("Not started. Another task is running, or no agent is ready. Open OpenCode to check.","Belum dimulakan. Tugasan lain sedang berjalan, atau tiada agen yang sedia. Buka OpenCode untuk semak.") else note,
                size=12f,line=17f,color=if(refused)AksaraSemanticColour.error else AksaraUnifiedGlass.secondary)
        }
    },confirmButton={AksaraButton(action,{refused=!onDone(text)},Modifier.padding(start=8.dp),enabled=valid(text))},
        dismissButton={AksaraButton(uiLabel("Cancel","Batal"),onDismiss)})
}
