package my.aksara.nativeapp.core.linux

import android.app.Application
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import com.termux.terminal.TerminalSession
import kotlinx.coroutines.*
import java.io.File

/**
 * The one input of the Terminal workspace: decides whether a line belongs to the shell or to an engineering agent, and
 * holds it when nothing here can tell yet. Sessions, drafts and agents stay owned by the view model.
 */
internal class CortexComposer(private val vm:CortexPreviewViewModel,private val app:Application,private val scope:CoroutineScope) {
    /** Who owns the Terminal at this moment, from the shell's own report and the kernel. */
    private class ShellView(val root:java.io.File,val state:CortexComposerRoute.ShellState?,val shellPid:Int)
    private fun shellView(terminal:TerminalSession):ShellView{
        val root=org.cortex.terminal.runtime.Environment.getCortexRoot(app).canonicalFile
        val report=CortexComposerRoute.readState(root)
        if(report?.idle==true)lastIdleShell=report
        val alive={pid:Int->java.io.File("/proc/$pid").exists()}
        val pid=CortexComposerRoute.liveShellPid(report,lastIdleShell,terminal.pid,alive)
        val owns=CortexComposerRoute.shellOwnsTerminal(java.io.File("/proc"),terminal.pid,pid)
        return ShellView(root,CortexComposerRoute.effectiveState(report,lastIdleShell,owns,alive),pid)
    }
    /**
     * One input for the Terminal. A line the idle shell could not start (see [CortexComposerRoute]) is a task:
     * it runs on the engineering agents in the environment the Terminal is in (a registered local project when
     * the shell's working directory is inside it, otherwise the shell's directory). Returns false when the line is
     * shell input, or when it is held ([composerHeld]) because nothing here can tell yet.
     * [asTask] is the answer when the text could be either; it still never overrides a running program.
     */
    internal fun routeComposer(line:String,asTask:Boolean=false):Boolean{
        // Enter again on a line that is still being looked up does not start a second lookup.
        if(!asTask&&interpretation?.isActive==true&&interpretedLine==line)return false
        dropInterpretation()
        val view=shellView(vm.composerTerminal()?:return false)
        val root=view.root;val state=view.state
        val own by lazy(LazyThreadSafetyMode.NONE){CortexComposerRoute.userPath(root,state?.path,CortexAgentRuntime.rootAliases(app))}
        val decision=CortexComposerRoute.route(line,state,true,exists(view)){CortexComposerRoute.onGuestPath(root,it){own}}
        if(decision.target==CortexComposerRoute.Target.SHELL&&!(asTask&&state?.idle==true))return false
        if(decision.target==CortexComposerRoute.Target.ASK&&!asTask){
            if(line.trim() !in confirmedCommands)interpret(line,state?.cwd,decision)
            return false
        }
        if(line.length>CortexNativeAgentController.MAX_PROMPT){composerNotice=ComposerHold.TOO_LONG;return false}
        // From here the line is not something the shell can start: it never falls through to Bash.
        val local=state?.cwd?.let{cwd->vm.ssh.profiles.firstOrNull{!it.remote&&CortexComposerRoute.within(cwd,CortexComposerRoute.localPath(it.label))}}
        if(vm.status=="Ready"&&local!=null&&!vm.ssh.taskLocked){
            vm.ssh.select(local)
            vm.automaticEngineering=true
            vm.ssh.review(vm.selectedSlot,line,true,vm::sshReady)
            return true
        }
        // The task runs in the directory the shell is actually in (kernel cwd, else the shell's own report).
        val place=CortexWorkingDirectory.resolve(java.io.File("/proc"),view.shellPid,root,state?.cwd,
            CortexAgentRuntime.rootAliases(app))
        if(place is CortexWorkingDirectory.Result.Unavailable){
            directoryIssue=place
            composerNotice=ComposerHold.DIRECTORY_UNAVAILABLE
            return false
        }
        val directory=(place as CortexWorkingDirectory.Result.Ready).host.path
        if(vm.status=="Ready"&&vm.submitTask(line,directory))return true
        composerNotice=if(vm.lastTaskSlot?.let{vm.nativeAgents.isBusy(it)||vm.nativeAgents.queueRunning(it)}==true||vm.nativeAgents.activeSlots().isNotEmpty())
            ComposerHold.TASK_RUNNING else ComposerHold.AGENT_NOT_READY
        return false
    }
    private fun exists(view:ShellView):(String)->Boolean{
        val folder by lazy{view.state?.cwd?.let{CortexWorkingDirectory.fromGuest(view.root,it,CortexAgentRuntime.rootAliases(app))} as? CortexWorkingDirectory.Result.Ready}
        return {word->folder?.let{java.nio.file.Files.exists(java.io.File(it.host,word).toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)}==true}
    }
    private var interpretation:Job?=null
    private var interpretedLine=""
    /** The user's own "Run in Terminal" answers in this session; the same line is not asked about twice. */
    private val confirmedCommands=LinkedHashSet<String>()
    /** The selected AI provider is reading the held line; the user can answer first. */
    internal var interpreting by mutableStateOf(false)
        private set
    /** The composer keeps its text: it is being looked up, or the notice explains why nothing ran. */
    internal val composerHeld:Boolean get()=composerNotice!=null||interpretation?.isActive==true
    /** Editing, answering, interrupting or closing the Terminal ends a pending interpretation. */
    internal fun dropInterpretation(){interpretation?.cancel();interpretation=null;interpreting=false;composerNotice=null}
    /**
     * Settles a line local syntax cannot: first the programs named on it (their completion, no network), then one
     * request to the selected AI provider with the choice already on screen. Without a clear answer the user decides.
     */
    private fun interpret(line:String,cwd:String?,decision:CortexComposerRoute.Decision){
        interpretedLine=line
        interpretation=scope.launch{
            val target=CortexComposerRoute.resolve(decision,
                known={if(cwd==null)emptySet() else CortexCommandEvidence.known(app,cwd,it)},
                held={composerNotice=ComposerHold.SHELL_OR_TASK;interpreting=CortexIntentReader.available(app,line)},
                provider={if(interpreting&&vm.mainDraft==line)CortexIntentReader.read(app,line,it) else null})
            interpreting=false
            // The text, the workspace and the shell must still be what the answer was about.
            if(vm.mainDraft!=line||vm.composerTerminal()==null)return@launch
            interpretation=null
            when(target){
                CortexComposerRoute.Target.SHELL->if(shellView(vm.composerTerminal()?:return@launch).state?.idle==true)runComposerLine(line)
                    else composerNotice=ComposerHold.SHELL_OR_TASK
                CortexComposerRoute.Target.TASK->if(routeComposer(line,asTask=true))vm.mainDraft="" else if(composerNotice==null)composerNotice=ComposerHold.SHELL_OR_TASK
                CortexComposerRoute.Target.ASK->Unit
            }
        }
    }
    /** Runs a line that a button composed, where the user sees it. False when a program, or nothing known, has the Terminal. */
    internal fun runAtPrompt(line:String):Boolean{
        val terminal=vm.composerTerminal()?:return false
        if(shellView(terminal).state?.idle!=true)return false
        vm.showTerminalView();vm.submit(line)
        return true
    }
    private fun runComposerLine(line:String){composerNotice=null;vm.mainDraft="";vm.showTerminalView();vm.submit(line)}
    /** The user's answer "Run in Terminal". */
    internal fun confirmCommand(line:String){
        dropInterpretation()
        confirmedCommands+=line.trim()
        if(confirmedCommands.size>200)confirmedCommands.remove(confirmedCommands.first())
        runComposerLine(line)
    }
    /** Why the last composer line was kept instead of running; cleared on the next routed line. */
    internal enum class ComposerHold { TASK_RUNNING, AGENT_NOT_READY, DIRECTORY_UNAVAILABLE, SHELL_OR_TASK, TOO_LONG }
    internal var composerNotice by mutableStateOf<ComposerHold?>(null)
    /** Why the Terminal directory cannot host a task; shown with DIRECTORY_UNAVAILABLE. */
    internal var directoryIssue by mutableStateOf<CortexWorkingDirectory.Result.Unavailable?>(null)
    
    private var lastIdleShell:CortexComposerRoute.ShellState?=null
}
