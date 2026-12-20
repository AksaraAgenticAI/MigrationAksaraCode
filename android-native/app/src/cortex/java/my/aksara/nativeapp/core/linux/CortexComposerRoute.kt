package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * One Terminal, one input. The main composer line goes to the shell unless the shell itself could not run it:
 * the interactive Bash reports through its prompt hook whether it is waiting at its prompt and which functions and
 * aliases it defines, and Android checks the first word against Bash's own grammar and the guest PATH. A line the
 * shell could not start (no such command) while the shell is idle is an engineering task for the native agents.
 * Anything typed while a program runs in the terminal (editor, REPL, prompt) always goes to that program.
 * No wording, language or keyword list is involved.
 */
internal object CortexComposerRoute {
    enum class Target { SHELL, TASK }
    const val STATE="tmp/aksara-shell-state"
    private const val MAX_STATE=64*1024L
    /** Bash reserved words and builtins (bash 5 grammar), which never live on PATH. */
    internal val shellWords=setOf(
        "!","[[","]]","{","}","case","coproc","do","done","elif","else","esac","fi","for","function","if","in","select",
        "then","time","until","while",".",":","[","alias","bg","bind","break","builtin","caller","cd","command","compgen",
        "complete","compopt","continue","declare","dirs","disown","echo","enable","eval","exec","exit","export","false","fc",
        "fg","getopts","hash","help","history","jobs","kill","let","local","logout","mapfile","popd","printf","pushd","pwd",
        "read","readarray","readonly","return","set","shift","shopt","source","suspend","test","times","trap","true","type",
        "typeset","ulimit","umask","unalias","unset","wait")
    internal val pathDirs=listOf("usr/local/sbin","usr/local/bin","usr/sbin","usr/bin","sbin","bin")
    private val assignment=Regex("[A-Za-z_][A-Za-z0-9_]*\\+?=.*")

    class ShellState(val idle:Boolean,val names:Set<String>,val cwd:String?=null)

    /** The shell's own report, or null when it has not reported (older rootfs, shell not started). */
    fun parseState(text:String):ShellState?{
        val lines=text.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
        return when(lines.firstOrNull()){
            "idle"->{
                val cwd=lines.getOrNull(1)?.takeIf{it.startsWith("cwd:/")}?.removePrefix("cwd:")
                ShellState(true,lines.drop(if(cwd!=null)2 else 1).take(4096).toSet(),cwd)
            }
            "busy"->ShellState(false,emptySet())
            else->null
        }
    }

    fun firstWord(line:String):String = line.trimStart().takeWhile{!it.isWhitespace()&&it !in ";|&<>()"}

    fun route(line:String,state:ShellState?,taskAvailable:Boolean,onPath:(String)->Boolean):Target {
        if(!taskAvailable||state==null||!state.idle)return Target.SHELL
        val trimmed=line.trim()
        // Multi-line input, an empty Enter and anything starting with shell syntax stay shell input.
        if(trimmed.isEmpty()||'\n' in trimmed)return Target.SHELL
        val word=firstWord(trimmed)
        if(word.isEmpty()||word in shellWords||word in state.names||'/' in word||'$' in word||'`' in word||
            word.startsWith("~")||word.startsWith("-")||assignment.matches(word))return Target.SHELL
        return if(onPath(word))Target.SHELL else Target.TASK
    }

    /** A registered local project's directory, from its workspace label `name · local · /path`. */
    fun localPath(label:String):String? = label.substringAfterLast(" · ","").takeIf{it.startsWith("/")}
    fun within(cwd:String,dir:String?):Boolean{
        val base=dir?.trimEnd('/')?.takeIf{it.isNotEmpty()}?:return false
        return cwd==base||cwd.startsWith("$base/")
    }

    /** Executable lookup in the guest root, without following a symlink out of it. */
    fun onGuestPath(root:File,word:String):Boolean{
        if(word=="."||word==".."||word.any{it.isISOControl()})return true
        return pathDirs.any{dir->
            val file=File(File(root,dir),word)
            Files.exists(file.toPath(),LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(file.toPath())
        }
    }

    fun readState(root:File):ShellState?=runCatching{
        val file=File(root,STATE)
        if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)||file.length()>MAX_STATE)return null
        parseState(Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS).use{it.readNBytes(MAX_STATE.toInt()).toString(Charsets.UTF_8)})
    }.getOrNull()
}
