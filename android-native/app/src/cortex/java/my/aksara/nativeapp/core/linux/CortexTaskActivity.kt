package my.aksara.nativeapp.core.linux

import org.json.JSONObject

/**
 * What the agent is doing, read from the structured tool event the engine actually emitted: the tool's name and,
 * for a shell tool, the program it started. It never reads the prompt or the reply, and never implies success.
 */
internal enum class CortexActivityKind(val english:String,val malay:String) {
    WAITING("Starting agent","Memulakan agent"),
    THINKING("Working on the reply","Menyediakan jawapan"),
    RETRY("Provider did not answer, trying again","Provider tidak menjawab, mencuba semula"),
    APPROVAL("Waiting for your approval","Menunggu kelulusan anda"),
    INSPECT("Inspecting project files","Memeriksa fail projek"),
    READ("Reading source code","Membaca kod sumber"),
    WRITE("Editing files","Menyunting fail"),
    PREPARE("Preparing workspace","Menyediakan ruang kerja"),
    INSTALL("Installing dependencies","Memasang kebergantungan"),
    COMPILE("Compiling application","Mengompil aplikasi"),
    TEST("Running tests","Menjalankan ujian"),
    VERIFY("Verifying results","Mengesahkan hasil"),
    DATABASE("Working with the database","Mengendalikan pangkalan data"),
    MEDIA("Processing media","Memproses media"),
    VERSION_CONTROL("Working with Git","Mengendalikan Git"),
    NETWORK("Fetching from the network","Mengambil dari rangkaian"),
    PROGRAM("Running a program","Menjalankan program"),
    COMMAND("Running a command","Menjalankan arahan"),
    PLAN("Updating the plan","Mengemas kini rancangan"),
    TOOL("Using a tool","Menggunakan alat");

    companion object {
        private val tools=mapOf(
            "read" to READ,"read_file" to READ,"list" to INSPECT,"ls" to INSPECT,"glob" to INSPECT,"grep" to INSPECT,"search_files" to INSPECT,
            "write" to WRITE,"write_file" to WRITE,"edit" to WRITE,"multiedit" to WRITE,"patch" to WRITE,"apply_patch" to WRITE,
            "webfetch" to NETWORK,"websearch" to NETWORK,"web_search" to NETWORK,"web_extract" to NETWORK,
            "todowrite" to PLAN,"todoread" to PLAN,"todo" to PLAN,"execute_code" to PROGRAM)
        private val programs=buildMap {
            for(p in listOf("ls","find","tree","du","rg","grep","wc"))put(p,INSPECT)
            for(p in listOf("cat","head","tail","sed","less","awk"))put(p,READ)
            for(p in listOf("mkdir","cp","mv","touch","chmod","ln","tar","unzip"))put(p,PREPARE)
            for(p in listOf("apt","apt-get","pip","pip3","uv"))put(p,INSTALL)
            for(p in listOf("gcc","g++","cc","c++","clang","clang++","rustc","javac","make","cmake","ninja","tsc","ld"))put(p,COMPILE)
            for(p in listOf("pytest","ctest","jest","vitest"))put(p,TEST)
            for(p in listOf("test","[","diff","cmp","stat","file","sha256sum","md5sum","readelf","ffprobe"))put(p,VERIFY)
            put("sqlite3",DATABASE);put("ffmpeg",MEDIA);put("git",VERSION_CONTROL);put("gh",VERSION_CONTROL)
            for(p in listOf("curl","wget"))put(p,NETWORK)
            for(p in listOf("python","python3","node","bash","sh","java","deno","ruby","perl"))put(p,PROGRAM)
        }
        private val subcommands=mapOf("test" to TEST,"build" to COMPILE,"check" to COMPILE,"install" to INSTALL,"ci" to INSTALL,"add" to INSTALL)
        private val packageTools=setOf("npm","pnpm","yarn","cargo","go","gradle","gradlew","mvn","bun")

        fun of(tool:String,command:String=""):CortexActivityKind {
            if(command.isNotBlank())return ofCommand(command)
            return tools[tool.lowercase(java.util.Locale.ROOT)]?:if(tool.lowercase(java.util.Locale.ROOT) in setOf("bash","terminal","shell"))COMMAND else TOOL
        }
        /** The first program that does work: `cd dir && CC=x make` is described by `make`. */
        private fun ofCommand(command:String):CortexActivityKind {
            for(part in command.split("&&","||",";","\n","|")) {
                val words=part.trim().split(Regex("\\s+")).filter{it.isNotEmpty()}
                    .dropWhile{Regex("[A-Za-z_][A-Za-z0-9_]*=.*").matches(it)||it in setOf("sudo","env","time","timeout","nohup","exec")||it.toDoubleOrNull()!=null}
                val program=words.firstOrNull()?.trimStart('(')?.substringAfterLast('/')?:continue
                if(program in setOf("cd","set","export","echo","printf","source",".","true","pwd","#"))continue
                if(program in packageTools)return words.drop(1).firstNotNullOfOrNull{subcommands[it]}?:PROGRAM
                if(program.startsWith("python")&&words.getOrNull(1)=="-m")return when(words.getOrNull(2)){"pytest","unittest"->TEST;"pip","venv"->INSTALL;else->PROGRAM}
                return programs[program]?:if(part.trim().startsWith("./")||words.first().startsWith("/"))PROGRAM else COMMAND
            }
            return COMMAND
        }
    }
}

/** One tool call: raw command, output and exit code stay available as evidence. */
internal data class CortexToolRecord(val tool:String,val state:String,val command:String="",val exit:Int?=null,val output:String="",val kind:CortexActivityKind=CortexActivityKind.TOOL,val id:String="") {
    val open get()=state !in setOf("completed","Returned","error","Error","Approval / Policy Block")
    /** The engine's own report. A non-zero exit is shown as evidence, not judged as task failure. */
    val failed get()=state in setOf("error","Error","Approval / Policy Block")||exit!=null&&exit!=0
    val text get()=listOfNotNull(command.takeIf{it.isNotBlank()},output.takeIf{it.isNotBlank()}).joinToString("\n")
}

internal object CortexTaskActivity {
    const val MAX_RECORDS=40
    /** An engine reports one call several times (started, called, finished): its call id, or else its name while open, joins them. */
    fun record(records:List<CortexToolRecord>,event:CortexToolRecord):List<CortexToolRecord> {
        val index=if(event.id.isNotEmpty())records.indexOfLast{it.id==event.id&&it.open} else
            records.indexOfLast{it.open&&(it.tool==event.tool||event.tool.isBlank()||event.tool=="tool")}
        if(index<0)return (records+event).takeLast(MAX_RECORDS)
        val old=records[index]
        val merged=old.copy(state=event.state.ifBlank{old.state},command=event.command.ifBlank{old.command},exit=event.exit?:old.exit,
            output=event.output.ifBlank{old.output},kind=if(event.command.isNotBlank()||old.kind==CortexActivityKind.TOOL)event.kind else old.kind)
        return records.toMutableList().also{it[index]=merged}
    }
    /** Consecutive calls of one kind are one line, with how many there were. */
    fun steps(records:List<CortexToolRecord>):List<Pair<CortexActivityKind,Int>> =
        records.fold(emptyList()){steps,record->
            val last=steps.lastOrNull()
            if(last?.first==record.kind)steps.dropLast(1)+(record.kind to last.second+1) else steps+(record.kind to 1)
        }

    private val homePath=Regex("(?<![A-Za-z0-9_.-])/home/[A-Za-z0-9_@%+=:,./-]+")
    /** Paths a tool call named in its structured input; used only to find the project the task worked in. */
    fun paths(input:JSONObject?):List<String> {
        if(input==null)return emptyList()
        val named=listOf("filePath","file_path","path","workdir","cwd").mapNotNull{input.opt(it) as? String}
        val command=(input.opt("command") as? String).orEmpty().take(8000)
        return (named+homePath.findAll(command).map{it.value.trimEnd('.',',',':')}).filter{it.isNotBlank()&&it.length<=1000}.distinct().take(20)
    }
}

/**
 * A finished run has separate facts, never merged into one verdict: the engine's own outcome, its tools' reports,
 * whether a requested file was observed, and how complete the file scan was. Exit 0 proves only the first.
 */
internal object CortexTaskOutcome {
    enum class Deliverable { NONE_REQUESTED, OBSERVED, EXISTING_UNCHANGED, NOT_OBSERVED, SCAN_INCOMPLETE, NO_FILE_CREATED }
    data class Result(val status:String,val deliverable:Deliverable,val formats:Set<String> = emptySet()) {
        /** A queue starts its next task when this one finished. What was seen of its files is shown, not judged. */
        val settled get()=status=="Completed"
        /** File formats the task named that were not seen afterwards. The task may only have read or mentioned them. */
        val unseen get()=if(deliverable in setOf(Deliverable.NOT_OBSERVED,Deliverable.SCAN_INCOMPLETE,Deliverable.NO_FILE_CREATED))formats else emptySet()
    }

    fun deliverable(prompt:String,changed:List<String>,existing:List<String>,toolCalls:Int,scanComplete:Boolean):Pair<Deliverable,Set<String>> {
        val expected=CortexTaskEvidence.expected(prompt)
        if(expected.isEmpty())return Deliverable.NONE_REQUESTED to emptySet()
        val missing=CortexTaskEvidence.missing(prompt,changed)
        if(missing.isEmpty())return Deliverable.OBSERVED to expected
        if(toolCalls==0&&changed.isEmpty())return Deliverable.NO_FILE_CREATED to missing
        val absent=CortexTaskEvidence.missing(prompt,changed+existing)
        return when {
            absent.isEmpty()->Deliverable.EXISTING_UNCHANGED to missing
            !scanComplete->Deliverable.SCAN_INCOMPLETE to absent
            else->Deliverable.NOT_OBSERVED to absent
        }
    }

    fun run(exit:Int,terminal:Boolean,events:Int,answer:String,engineStatus:String,changes:Int,toolsDone:Int,deliverable:Pair<Deliverable,Set<String>>):Result {
        val status=when {
            !terminal&&!(events==0&&exit in setOf(69,75,126,127))->"Outcome Unknown"
            exit!=0->engineStatus
            // The engine settled but said nothing, changed nothing and completed no tool call.
            answer.isBlank()&&changes==0&&toolsDone==0->"Partial / Unverified"
            else->engineStatus
        }
        return Result(status,deliverable.first,deliverable.second)
    }
}
