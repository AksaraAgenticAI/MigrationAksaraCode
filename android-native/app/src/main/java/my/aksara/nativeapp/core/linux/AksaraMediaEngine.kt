package my.aksara.nativeapp.core.linux

import android.content.Context
import android.net.Uri
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import my.aksara.nativeapp.BuildConfig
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
        val cortex=BuildConfig.CORTEX_PREVIEW
        require(if(cortex) CortexAgentRuntime.installed(context) else AksaraLinuxRuntime.installed(context)){"Pasang Aksara Linux dahulu."}
        val root=if(cortex) CortexAgentRuntime.root(context) else AksaraLinuxRuntime.rootfs(context)
        val ffmpeg=File(root,"usr/bin/ffmpeg")
        require(ffmpeg.isFile){"FFmpeg belum tersedia dalam Linux."}
        val workspace=if(cortex) CortexAgentRuntime.workspace(context) else AksaraLinuxRuntime.workspace(context)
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
            }?:error("Media tidak boleh dibaca.")
            val arguments=mutableListOf("/usr/bin/ffmpeg","-nostdin","-hide_banner","-loglevel","error","-protocol_whitelist","file,pipe",
                "-format_whitelist","mov,matroska,webm,mp3,wav,ogg,flac,aac","-threads","2","-i","input",
                "-t",seconds.toString(),"-fs",WorkspaceOperations.MAX_BYTES.toString())
            if(mode==Mode.AUDIO_WAV)arguments.addAll(listOf("-vn","-ac","2","-ar","44100","-c:a","pcm_s16le"))
            else arguments.addAll(listOf("-map","0:v:0","-map","0:a?","-c","copy"))
            arguments.add(output.name)
            val builder=if(cortex) CortexAgentRuntime.builder(context,folder,arguments) else {
                val l2s=File(root,".l2s")
                require(!Files.isSymbolicLink(l2s.toPath())&&(l2s.isDirectory||l2s.mkdirs()))
                Os.chmod(l2s.absolutePath,0x1c0)
                val prefix=listOf(AksaraLinuxRuntime.proot(context).absolutePath,"-0","--kill-on-exit","--link2symlink","-r",root.absolutePath,
                    "-b","/dev","-b","/proc","-b","/sys","-b",workspace.absolutePath+":/workspace","-w","/workspace/"+id)
                ProcessBuilder(prefix+arguments).directory(workspace).apply { environment().apply{
                clear();put("HOME","/root");put("PATH","/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
                put("LANG","C.UTF-8");put("PROOT_LOADER",AksaraLinuxRuntime.loader(context).absolutePath)
                put("PROOT_NO_SECCOMP","1");put("PROOT_TMP_DIR",context.cacheDir.absolutePath)
                put("PROOT_L2S_DIR",l2s.absolutePath);put("TMPDIR","/tmp")
                } }
            }
            val running=builder.redirectErrorStream(true).redirectOutput(log).start();process=running
            require(running.waitFor(120,TimeUnit.SECONDS)){"FFmpeg timeout."}
            require(running.exitValue()==0&&output.isFile&&output.length() in 1..WorkspaceOperations.MAX_BYTES){"FFmpeg gagal atau format tidak disokong."}
            success=true
            Result(output,folder)
        }finally{
            process?.let{if(it.isAlive)it.destroyForcibly()}
            input.delete();log.delete()
            if(!success){output.delete();folder.delete()}
        }
    }
}
