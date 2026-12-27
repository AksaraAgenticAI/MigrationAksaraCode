package my.aksara.nativeapp.core.linux

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * One Terminal, one input. Where a line goes is decided from evidence, never from how it reads:
 *
 * 1. A running program, or a shell that has not reported, always receives the input.
 * 2. Bash could not start the first command (no such program, function, alias or keyword): a task.
 * 3. Bash could start every command, and every word is accounted for: it is Bash or command-line syntax, names an
 *    existing file, stands inside a closed script construct, or the program itself recognises it here (its own Bash
 *    completion, looked up by [CortexCommandEvidence]): shell input.
 * 4. Some word is accounted for by nothing. The text may be a command with a new name (`mkdir notes`) or an
 *    instruction (`make the button blue`), and no local rule can tell which. The answer is [Target.ASK]: the AI
 *    provider interprets it ([CortexIntentReader]) or the user chooses. It never runs on its own.
 *
 * No wording, language, word count or punctuation is involved.
 */
internal object CortexComposerRoute {
    enum class Target { SHELL, TASK, ASK }
    /** A started command with words nothing here accounts for; [open] are their positions in [words] (0 = the name). */
    data class Question(val words:List<String>,val open:List<Int>){
        /** Only plain words are ever handed to completion code; quoting and expansions stay out of it. */
        val plain get()=words.all{plainWord.matches(it)}
    }
    /** ASK with [questions] becomes SHELL once every open word is accounted for; ASK without any cannot. */
    data class Decision(val target:Target,val questions:List<Question> = emptyList()){
        /** [known] holds (question, position) pairs the programs themselves recognised. */
        fun settle(known:Set<Pair<Int,Int>>):Decision{
            if(target!=Target.ASK||questions.isEmpty())return this
            val left=questions.mapIndexed{q,question->question.copy(open=question.open.filterNot{q to it in known})}.filter{it.open.isNotEmpty()}
            return if(left.isEmpty())Decision(Target.SHELL) else Decision(Target.ASK,left)
        }
    }
    private val plainWord=Regex("[\\p{L}\\p{N}_./:=@%+,^-]+")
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
    /** Builtins whose operands are files, directories or commands, so a path is an operand of theirs. */
    private val pathBuiltins=setOf("cd","pushd","source",".","exec","command","builtin")
    /** Builtins that print their operands: any word is a valid operand by definition. */
    private val printing=setOf("echo","printf")
    internal val pathDirs=listOf("usr/local/sbin","usr/local/bin","usr/sbin","usr/bin","sbin","bin")
    private val assignment=Regex("[A-Za-z_][A-Za-z0-9_]*\\+?=.*")

    /** [pid] is the reporting shell's `$$`, so a report left behind by a shell that is gone can be recognised. */
    class ShellState(val idle:Boolean,val names:Set<String>,val cwd:String?=null,val pid:Int?=null,
        /** The last command's exit status and the shell's running background jobs (metadata only). */
        val lastExit:Int?=null,val jobs:Int?=null,
        /** The shell's own PATH: it holds what the user installed for themselves (`~/.local/bin`, `~/.cargo/bin`). */
        val path:String?=null)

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
        val path=lines.firstOrNull()?.takeIf{it.startsWith("path:")}?.removePrefix("path:")
        if(path!=null)lines.removeAt(0)
        return if(idle)ShellState(true,lines.take(4096).toSet(),cwd,pid,lastExit,jobs,path) else ShellState(false,emptySet(),pid=pid)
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

    /** [exists] answers for a bare word relative to the shell's working directory. */
    fun route(line:String,state:ShellState?,taskAvailable:Boolean,exists:(String)->Boolean={false},onPath:(String)->Boolean):Decision {
        if(!taskAvailable||state==null||!state.idle)return Decision(Target.SHELL)
        val trimmed=line.trim()
        // An empty Enter and a lone keyword or builtin (`done`, `fi`, `jobs`) stay shell input.
        if(trimmed.isEmpty()||trimmed in shellWords)return Decision(Target.SHELL)
        fun syntax(word:String)=word.isEmpty()||word in shellWords||word in state.names||
            word[0] in "\$`~-"||word[0]=='!'&&word.length>1||'/' in word||assignment.matches(word)
        val word=firstWord(trimmed)
        // A program name followed by text Bash cannot read as one complete line (an unterminated quote such as the
        // apostrophe in prose) would leave the shell waiting for continuation input: it is not a shell command.
        if('\n' !in trimmed&&!syntax(word)&&!(onPath(word)&&complete(trimmed)))return Decision(Target.TASK)
        val shell=CortexShellText.read(trimmed)
        fun starts(raw:String):Boolean{
            val name=raw.replace(Regex("[\\\\'\"]"),"")
            return name in shell.functions||name in shellWords||name in state.names||
                name.startsWith("$")||name.startsWith("`")||name.startsWith("!")||
                name.startsWith("/")||name.startsWith("./")||name.startsWith("../")||name.startsWith("~/")||
                name.isNotEmpty()&&!name.startsWith("-")&&(if('/' in name)exists(name) else onPath(name))
        }
        val commands=shell.started
        if(commands.isEmpty())return Decision(when{
            // Comments start nothing: there is no command here for Bash to run.
            commentsOnly(trimmed)->Target.TASK
            shell.complete->Target.SHELL
            else->Target.ASK
        })
        if(!starts(commands.first().name))return Decision(Target.TASK)
        if(!shell.complete||!commands.all{starts(it.name)})return Decision(Target.ASK)
        if(trimmed.startsWith("#!"))return Decision(Target.SHELL)
        val questions=commands.mapNotNull{command->
            val open=open(command,exists)
            if(open.isEmpty())null else Question(listOf(command.name)+command.arguments,open.map{it+1})
        }
        return if(questions.isEmpty())Decision(Target.SHELL) else Decision(Target.ASK,questions)
    }
    /**
     * Settles a held line: the programs' own answer first, the provider only for what they leave open. [held] runs
     * before the provider is asked, so the user can always answer first. No verdict (null) leaves it with the user.
     */
    suspend fun resolve(decision:Decision,known:suspend (List<Question>)->Set<Pair<Int,Int>>,held:()->Unit,
        provider:suspend (List<Question>)->Target?):Target{
        val local=if(decision.questions.isEmpty())decision else decision.settle(known(decision.questions))
        if(local.target!=Target.ASK)return local.target
        held()
        return provider(local.questions)?:Target.ASK
    }
    private fun commentsOnly(text:String)=text.lines().all{it.isBlank()||it.trimStart().startsWith("#")}

    /** The arguments that neither syntax nor the file system accounts for. */
    private fun open(command:CortexShellText.Command,exists:(String)->Boolean):List<Int>{
        if(command.enclosed||command.name in printing||command.name=="["&&command.arguments.lastOrNull()=="]")return emptyList()
        val paths=command.name !in shellWords||command.name in pathBuiltins
        return command.arguments.indices.filterNot{i->
            val word=command.arguments[i]
            syntaxOperand(word)||i>0&&option.matches(command.arguments[i-1])||paths&&(pathOperand(word)||exists(word))
        }
    }
    private val option=Regex("-[^-].*|--[^-].*",RegexOption.DOT_MATCHES_ALL)
    private val number=Regex("[0-9]+(?:[.:,][0-9]+)*%?")
    /**
     * Written forms that exist only on a command line: options (the word after one is its value), quoted strings,
     * expansions, globs, braces, escapes, assignments, numbers and job or format references.
     */
    private fun syntaxOperand(word:String):Boolean = word[0] in "-'\"%+"||word.any{it in "\$`*[{\\="}||number.matches(word)
    /** Written forms of a path, file name with extension, URL or `user@host:path`. */
    private fun pathOperand(word:String):Boolean = word=="."||word==".."||word[0]=='~'||'/' in word||
        (1 until word.lastIndex).any{word[it] in ".:@"&&word[it-1].isLetterOrDigit()&&word[it+1].isLetterOrDigit()}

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

    /** The directories of the shell's [path] that exist inside the guest root. */
    fun userPath(root:File,path:String?,aliases:List<File> = emptyList()):List<File> =
        path.orEmpty().split(':').filter{it.startsWith("/")}.distinct().take(64)
            .mapNotNull{(CortexWorkingDirectory.fromPath(root,it,aliases) as? CortexWorkingDirectory.Result.Ready)?.host}

    /** Executable lookup in the guest root and the shell's [own] directories, without following a symlink out of it. */
    fun onGuestPath(root:File,word:String,own:()->List<File> = {emptyList()}):Boolean{
        if(word=="."||word==".."||word.any{it.isISOControl()})return true
        return pathDirs.any{dir->Files.exists(File(File(root,dir),word).toPath(),LinkOption.NOFOLLOW_LINKS)}||
            own().any{dir->File(dir,word).let{Files.isSymbolicLink(it.toPath())||it.isFile&&it.canExecute()}}
    }

    fun readState(root:File):ShellState?=runCatching{
        val file=File(root,STATE)
        if(!Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)||file.length()>MAX_STATE)return null
        parseState(Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS).use{it.readNBytes(MAX_STATE.toInt()).toString(Charsets.UTF_8)})
    }.getOrNull()
}
