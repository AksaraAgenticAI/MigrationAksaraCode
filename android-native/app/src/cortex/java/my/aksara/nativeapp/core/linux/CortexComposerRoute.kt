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
 * Several lines are read the same way, by their shell structure ([CortexShellText]): a script whose every command
 * can start runs in the shell, text whose first command cannot start is a task, and a mix of both is asked about.
 * A command that can start but whose arguments read as a sentence is asked about too, on one line or several.
 * No wording, language or keyword list is involved.
 */
internal object CortexComposerRoute {
    enum class Target { SHELL, TASK, ASK }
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

    /** [pid] is the reporting shell's `$$`, so a report left behind by a shell that is gone can be recognised. */
    class ShellState(val idle:Boolean,val names:Set<String>,val cwd:String?=null,val pid:Int?=null,
        /** The last command's exit status and the shell's running background jobs (metadata only). */
        val lastExit:Int?=null,val jobs:Int?=null)

    /** The shell's own report, or null when it has not reported (older rootfs, shell not started). */
    fun parseState(text:String):ShellState?{
        val lines=text.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toMutableList()
        val idle=when(lines.removeFirstOrNull()){"idle"->true;"busy"->false;else->return null}
        val pid=lines.firstOrNull()?.takeIf{it.startsWith("pid:")}?.removePrefix("pid:")?.toIntOrNull()?.takeIf{it>0}
        if(lines.firstOrNull()?.startsWith("pid:")==true)lines.removeAt(0)
        fun number(key:String):Int?{
            val value=lines.firstOrNull()?.takeIf{it.startsWith(key)}?.removePrefix(key)?:return null
            lines.removeAt(0)
            return value.toIntOrNull()?.takeIf{it in 0..65535}
        }
        val lastExit=number("exit:")
        val jobs=number("jobs:")
        val cwd=lines.firstOrNull()?.takeIf{it.startsWith("cwd:/")}?.removePrefix("cwd:")
        if(cwd!=null)lines.removeAt(0)
        return if(idle)ShellState(true,lines.take(4096).toSet(),cwd,pid,lastExit,jobs) else ShellState(false,emptySet(),pid=pid)
    }

    /**
     * The kernel's view of who owns the terminal: true when the foreground process group of the PTY is the
     * interactive shell's own group (it waits at its prompt), false when another job (editor, REPL, build, nested
     * shell) owns it, null when /proc cannot answer. Read from `/proc/<pid>/stat` (pgrp and tpgid fields).
     */
    fun shellOwnsTerminal(proc:java.io.File,leaderPid:Int,shellPid:Int?):Boolean?{
        fun fields(pid:Int):List<String>?=runCatching{
            val stat=java.io.File(proc,"$pid/stat").readText()
            stat.substring(stat.lastIndexOf(')')+2).trim().split(' ')
        }.getOrNull()
        if(leaderPid<=0)return null
        val tpgid=fields(leaderPid)?.getOrNull(5)?.toIntOrNull()?.takeIf{it>0}?:return null
        val group=fields(shellPid?.takeIf{it>0}?:leaderPid)?.getOrNull(2)?.toIntOrNull()?.takeIf{it>0}?:return null
        return tpgid==group
    }

    /**
     * Combines the shell's report with the kernel's: a running job always keeps the input, even when the report
     * says idle. A `busy` report written by a shell that no longer exists (session restarted, `exec`, crash) is
     * stale and must not capture later input; the last idle report of the live shell is used instead. A busy report
     * from the live shell whose own group owns the terminal (a builtin such as `read` waiting) stays busy.
     */
    fun effectiveState(report:ShellState?,lastIdle:ShellState?,ownsTerminal:Boolean?,alive:(Int)->Boolean):ShellState?{
        if(ownsTerminal==false)return ShellState(false,emptySet(),pid=report?.pid)
        if(report==null||report.idle||ownsTerminal==null)return report
        val stale=report.pid==null||!alive(report.pid)||lastIdle?.pid?.let{it!=report.pid&&alive(it)}==true
        if(!stale)return report
        return lastIdle?.takeIf{it.pid==null||alive(it.pid)}?:ShellState(true,emptySet())
    }

    /** The interactive shell to ask the kernel about: the reporting shell while it lives, else the session leader. */
    fun liveShellPid(report:ShellState?,lastIdle:ShellState?,leaderPid:Int,alive:(Int)->Boolean):Int =
        listOfNotNull(report?.pid,lastIdle?.pid).firstOrNull(alive)?:leaderPid

    fun firstWord(line:String):String = line.trimStart().takeWhile{!it.isWhitespace()&&it !in ";|&<>()"}

    fun route(line:String,state:ShellState?,taskAvailable:Boolean,onPath:(String)->Boolean):Target {
        if(!taskAvailable||state==null||!state.idle)return Target.SHELL
        val trimmed=line.trim()
        // An empty Enter and anything starting with shell syntax stay shell input.
        if(trimmed.isEmpty())return Target.SHELL
        if('\n' in trimmed)return routeLines(trimmed,state,onPath)
        val word=firstWord(trimmed)
        if(word.isEmpty()||word in shellWords||word in state.names||'/' in word||'$' in word||'`' in word||
            word.startsWith("~")||word.startsWith("-")||assignment.matches(word))
            return if(word in shellWords&&sentence(CortexShellText.read(trimmed),state))Target.ASK else Target.SHELL
        // A program name followed by text Bash cannot read as one complete line (an unterminated quote such as the
        // apostrophe in prose) would leave the shell waiting for continuation input: it is not a shell command.
        return if(onPath(word)&&complete(trimmed)){if(sentence(CortexShellText.read(trimmed),state))Target.ASK else Target.SHELL}
            else Target.TASK
    }
    /** `echo` and `printf` take running text by design, and what the user defined takes what the user gives it. */
    private fun sentence(shell:CortexShellText,state:ShellState):Boolean =
        shell.started.any{it.sentence&&it.name !in printing&&it.name !in state.names&&it.name !in shell.functions}
    private val printing=setOf("echo","printf")

    private fun routeLines(text:String,state:ShellState,onPath:(String)->Boolean):Target {
        val shell=CortexShellText.read(text)
        fun starts(raw:String):Boolean{
            val word=raw.replace(Regex("[\\\\'\"]"),"")
            return word in shell.functions||word in shellWords||word in state.names||word.startsWith("$")||word.startsWith("`")||
                word.startsWith("~/")||word.startsWith("/")||word.startsWith("./")||word.startsWith("../")||
                word.isNotEmpty()&&!word.startsWith("-")&&'/' !in word&&onPath(word)||
                // A relative script path; prose such as "and/or" at worst leads to the question, never to execution.
                '/' in word&&!word.startsWith("-")
        }
        val first=shell.commands.firstOrNull()?:return if(shell.complete)Target.SHELL else Target.ASK
        return when{
            !starts(first)->Target.TASK
            shell.complete&&shell.commands.all(::starts)&&!sentence(shell,state)->Target.SHELL
            else->Target.ASK
        }
    }

    /** Bash quoting only: false when a single-line input ends inside a single or double quote or after `\`. */
    fun complete(line:String):Boolean{
        var single=false;var double=false;var i=0
        while(i<line.length){
            val c=line[i]
            when{
                single->if(c=='\'')single=false
                c=='\\'->{if(i==line.lastIndex)return false;i++}
                double->if(c=='"')double=false
                c=='\''->single=true
                c=='"'->double=true
                c=='#'&&(i==0||line[i-1].isWhitespace())->return true
            }
            i++
        }
        return !single&&!double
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
