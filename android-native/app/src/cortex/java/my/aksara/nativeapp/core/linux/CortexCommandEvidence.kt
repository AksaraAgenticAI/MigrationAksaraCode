package my.aksara.nativeapp.core.linux

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Asks the programs on a typed line which of its words they recognise in the shell's directory, through their own Bash
 * completion (`aksara-command-evidence`): `make` answers with the Makefile's targets, `git` with its subcommands and
 * refs, `apt` with package names. The typed command itself never runs. No answer within the limit is no evidence.
 */
internal object CortexCommandEvidence {
    private const val SCRIPT="/usr/local/bin/aksara-command-evidence"
    private const val LIMIT_MS=2_500L
    private const val MAX_WORDS=200

    /** Arguments of the script, or null when there is nothing it may look at. [positions] maps its commands back. */
    fun arguments(questions:List<CortexComposerRoute.Question>):Pair<List<String>,List<Int>>?{
        val positions=questions.indices.filter{questions[it].plain}
        if(positions.isEmpty()||positions.sumOf{questions[it].words.size}>MAX_WORDS)return null
        return positions.flatMap{q->
            val question=questions[q]
            listOf(question.open.joinToString(","),question.words.size.toString())+question.words
        } to positions
    }
    fun parse(output:String,positions:List<Int>):Set<Pair<Int,Int>> = output.lineSequence().mapNotNull{line->
        val row=line.trim().split(' ').mapNotNull{it.toIntOrNull()}
        if(row.size==2)positions.getOrNull(row[0])?.let{it to row[1]} else null
    }.toSet()

    suspend fun known(context:Context,cwd:String,questions:List<CortexComposerRoute.Question>):Set<Pair<Int,Int>>{
        val (arguments,positions)=arguments(questions)?:return emptySet()
        return runInterruptible(Dispatchers.IO){
            val out=File.createTempFile("cortex-evidence-",".txt",context.cacheDir)
            var process:Process?=null
            try{
                val p=CortexAgentRuntime.builder(context,CortexPreviewRuntime.home(context),
                    listOf("bash","-c",CortexPanelProbe.SUPERVISOR,"aksara-evidence-supervisor","bash",SCRIPT,cwd)+arguments)
                    .redirectErrorStream(true).redirectOutput(out).start()
                process=p
                p.outputStream.close()
                p.waitFor(LIMIT_MS,TimeUnit.MILLISECONDS)
                parse(out.inputStream().use{it.readNBytes(8192).toString(Charsets.UTF_8)},positions)
            }catch(e:InterruptedException){throw e}
            catch(_:Exception){emptySet()}
            finally{
                // SIGTERM lets the supervisor end every completion helper; nothing waits for it here.
                process?.takeIf{it.isAlive}?.destroy()
                out.delete()
            }
        }
    }
}
