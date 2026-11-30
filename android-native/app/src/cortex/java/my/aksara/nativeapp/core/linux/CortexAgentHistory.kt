package my.aksara.nativeapp.core.linux

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/** A bounded encrypted display cache, separate from authoritative agent memory.
 * No prompts are replayed from this cache. No credentials, raw logs or tool results are saved. */
internal class CortexAgentHistory(context:Context) {
    private val dir=context.noBackupFilesDir
    private fun file(slot:CortexSlot):AtomicFile {
        require(slot!=CortexSlot.MAIN)
        return AtomicFile(File(dir,"cortex-agent-"+slot.name.lowercase()+"-history.enc"))
    }
    private fun key():SecretKey {
        val alias="aksara.cortex.agent.history.v1"
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        return ks.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    @Synchronized fun load(slot:CortexSlot):List<CortexNativeTurn> {
        val target=file(slot)
        if(!target.baseFile.exists()&&!File(target.baseFile.path+".bak").exists())return emptyList()
        val bytes=target.readFully()
        require(bytes.size in 30..6_000_000 && bytes[0].toInt()==1)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(1,13)))}
        cipher.updateAAD(slot.name.toByteArray(Charsets.UTF_8))
        val arr=JSONArray(String(cipher.doFinal(bytes.copyOfRange(13,bytes.size)),Charsets.UTF_8))
        return (maxOf(0,arr.length()-12) until arr.length()).map { index ->
            val row=arr.getJSONObject(index)
            val workspace=row.getString("workspace")
            val session=row.getString("session")
            require(Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,47}").matches(workspace))
            require(session.isEmpty()||Regex("[A-Za-z0-9_.:-]{1,160}").matches(session))
            CortexNativeTurn(workspace,row.getString("prompt").take(16000),row.getString("answer").take(100000),row.getString("status").take(80),session,
                row.optLong("durationMs",-1).takeIf{it>=0},row.optLong("completedAtMs",-1).takeIf{it>0},
                row.optInt("exitCode",Int.MIN_VALUE).takeUnless{it==Int.MIN_VALUE})
        }
    }
    @Synchronized fun save(slot:CortexSlot,turns:List<CortexNativeTurn>) {
        val payload=JSONArray().apply{turns.takeLast(12).forEach{row->put(JSONObject().put("workspace",row.workspace).put("prompt",row.prompt.take(16000))
            .put("answer",row.answer.take(100000)).put("status",row.status.take(80)).put("session",row.session).put("durationMs",row.durationMs).put("completedAtMs",row.completedAtMs).put("exitCode",row.exitCode))}}.toString()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key())}
        cipher.updateAAD(slot.name.toByteArray(Charsets.UTF_8))
        val bytes=byteArrayOf(1)+cipher.iv+cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        val target=file(slot);val stream=target.startWrite()
        try{stream.write(bytes);target.finishWrite(stream)}catch(e:Exception){target.failWrite(stream);throw e}
    }
    private fun queueFile(slot:CortexSlot):AtomicFile {
        require(slot!=CortexSlot.MAIN)
        return AtomicFile(File(dir,"cortex-agent-"+slot.name.lowercase()+"-queue.enc"))
    }
    // Separate authenticated domain from the history cache; queues contain owner-entered tasks.
    @Synchronized fun loadQueue(slot:CortexSlot):CortexNativeQueue? {
        val target=queueFile(slot)
        if(!target.baseFile.exists()&&!File(target.baseFile.path+".bak").exists())return null
        val bytes=target.readFully()
        require(bytes.size in 30..1_000_000&&bytes[0].toInt()==1)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(1,13)))}
        cipher.updateAAD(("queue:"+slot.name).toByteArray(Charsets.UTF_8))
        return CortexNativeQueue.decode(String(cipher.doFinal(bytes.copyOfRange(13,bytes.size)),Charsets.UTF_8)).recover()
    }
    @Synchronized fun saveQueue(slot:CortexSlot,queue:CortexNativeQueue?) {
        val target=queueFile(slot)
        if(queue==null){target.delete();return}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key())}
        cipher.updateAAD(("queue:"+slot.name).toByteArray(Charsets.UTF_8))
        val bytes=byteArrayOf(1)+cipher.iv+cipher.doFinal(queue.encode().toByteArray(Charsets.UTF_8))
        val stream=target.startWrite()
        try{stream.write(bytes);target.finishWrite(stream)}catch(e:Exception){target.failWrite(stream);throw e}
    }
    @Synchronized fun clear(slot:CortexSlot){file(slot).delete()}
}
