package my.aksara.nativeapp.core.linux

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import my.aksara.nativeapp.feature.chat.WorkspaceOperations
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Fixed-argument FFmpeg jobs in the existing Linux userland, never a generated shell command.
 * Inputs and outputs are private staged copies. No URI or source filename becomes an argument. */
internal object AksaraMediaEngine {
    enum class Mode { AUDIO_WAV, VIDEO_CLIP }
    data class Result(val file:File,val folder:File)
    suspend fun process(context:Context,uri:Uri,mode:Mode,seconds:Int):Result=runInterruptible(Dispatchers.IO){
        require(seconds in 1..300)
        require(CortexAgentRuntime.installed(context)){"Pasang Aksara Linux dahulu."}
        val root=CortexAgentRuntime.root(context)
        val ffmpeg=File(root,"usr/bin/ffmpeg")
        require(ffmpeg.isFile){"FFmpeg is not available in Linux yet."}
        val workspace=CortexAgentRuntime.workspace(context)
        require(!Files.isSymbolicLink(workspace.toPath()))
        val id="media-"+UUID.randomUUID().toString()
        val folder=File(workspace,id)
        require(folder.mkdir())
        val input=File(folder,"input")
        val output=File(folder,if(mode==Mode.AUDIO_WAV)"output.wav" else "output.mp4")
        val log=File(folder,"ffmpeg.log")
        var success=false
        var process:java.lang.Process?=null
        try{
            context.contentResolver.openInputStream(uri)?.use{source->
                input.outputStream().use{WorkspaceOperations.copyBounded(source,it)}
            }?:error("Media could not be read.")
            val arguments=mutableListOf("/usr/bin/ffmpeg","-nostdin","-hide_banner","-loglevel","error","-protocol_whitelist","file,pipe",
                "-format_whitelist","mov,matroska,webm,mp3,wav,ogg,flac,aac","-threads","2","-i","input",
                "-t",seconds.toString(),"-fs",WorkspaceOperations.MAX_BYTES.toString())
            if(mode==Mode.AUDIO_WAV)arguments.addAll(listOf("-vn","-ac","2","-ar","44100","-c:a","pcm_s16le"))
            else arguments.addAll(listOf("-map","0:v:0","-map","0:a?","-c","copy"))
            arguments.add(output.name)
            val builder=CortexAgentRuntime.builder(context,folder,arguments)
            val running=builder.redirectErrorStream(true).redirectOutput(log).start();process=running
            require(running.waitFor(120,TimeUnit.SECONDS)){"FFmpeg timeout."}
            require(running.exitValue()==0&&output.isFile&&output.length() in 1..WorkspaceOperations.MAX_BYTES){"FFmpeg failed or the format is not supported."}
            success=true
            Result(output,folder)
        }finally{
            process?.let{if(it.isAlive)it.destroyForcibly()}
            input.delete();log.delete()
            if(!success){output.delete();folder.delete()}
        }
    }
}
