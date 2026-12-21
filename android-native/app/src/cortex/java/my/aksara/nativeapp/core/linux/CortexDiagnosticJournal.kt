package my.aksara.nativeapp.core.linux

import java.io.File
import java.io.RandomAccessFile

/** Private, bounded diagnostic history. Prompts, assistant text and tool payloads stay out. */
internal class CortexDiagnosticJournal(private val directory:File,private val id:String) {
    init { require(id in setOf("opencode","hermes","installer")) }
    private val file get()=File(directory,"$id.log")
    @Synchronized fun append(message:String) {
        runCatching {
            check(directory.isDirectory||directory.mkdirs())
            if(file.length()>1024*1024) {
                val previous=File(directory,"$id.previous.log")
                check(!previous.exists()||previous.delete())
                check(file.renameTo(previous))
            }
            file.appendText("${System.currentTimeMillis()}\t${message.take(64000)}\n",Charsets.UTF_8)
        }
    }
    @Synchronized fun tail():List<String> = runCatching {
        if(!file.isFile) return@runCatching emptyList()
        RandomAccessFile(file,"r").use { input ->
            val offset=(input.length()-96*1024).coerceAtLeast(0)
            input.seek(offset)
            val bytes=ByteArray((input.length()-offset).toInt()).also{input.readFully(it)}
            val lines=String(bytes,Charsets.UTF_8).lines()
            (if(offset>0)lines.drop(1) else lines).filter{it.isNotBlank()}.takeLast(1000)
        }
    }.getOrDefault(emptyList())
}
