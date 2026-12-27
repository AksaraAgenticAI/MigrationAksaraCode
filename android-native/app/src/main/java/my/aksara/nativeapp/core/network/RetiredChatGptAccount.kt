package my.aksara.nativeapp.core.network

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore

/** Earlier versions kept a ChatGPT sign-in on this device. Nothing reads it any more, so an update removes it. */
internal object RetiredChatGptAccount {
    private const val KEY="aksara.chatgpt.plan.v1"
    fun erase(context:Context){
        val file=File(context.noBackupFilesDir,"chatgpt-plan-v1.enc")
        if(!file.exists()&&!File(file.path+".bak").exists())return
        KeyStore.getInstance("AndroidKeyStore").apply{load(null)}.run{if(containsAlias(KEY))deleteEntry(KEY)}
        AtomicFile(file).delete()
        check(!file.exists()){"The retired ChatGPT account was not deleted"}
    }
}
