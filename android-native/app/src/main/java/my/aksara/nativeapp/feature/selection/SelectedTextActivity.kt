package my.aksara.nativeapp.feature.selection

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import my.aksara.nativeapp.AksaraIdentity
import my.aksara.nativeapp.MainActivity

/**
 * "Aksara" in the text-selection menu of other apps. It receives only the selected text, sends nothing until a task is
 * chosen, keeps nothing afterwards and never opens the chat history.
 */
class SelectedTextActivity:ComponentActivity() {
    private var authentication:CancellationSignal?=null
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val text=intent?.takeIf{it.action==Intent.ACTION_PROCESS_TEXT}?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
        if(text.isBlank()){finish();return}
        val editable=!intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY,false)
        enableEdgeToEdge()
        setContent {
            SelectedTextSheet(text,editable,locked=AksaraIdentity.vaultEnabled(this),onUnlock=::unlock,onClose=::finish,
                onReplace={setResult(Activity.RESULT_OK,Intent().putExtra(Intent.EXTRA_PROCESS_TEXT,it));finish()},
                onChat=::openChat)
        }
    }
    private fun unlock(success:()->Unit,failure:(String)->Unit) {
        if(authentication!=null)return
        if(!AksaraIdentity.available(this)){failure("");return}
        val signal=CancellationSignal()
        authentication=signal
        try{AksaraIdentity.confirm(this,signal,{authentication=null;success()},{authentication=null;failure(it)})}
        catch(_:Exception){authentication=null;failure("")}
    }
    /** The shared-text entry of Chat: the draft waits in the composer and is not sent. */
    private fun openChat(draft:String) {
        startActivity(Intent(this,MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,draft).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
    override fun onDestroy(){authentication?.cancel();authentication=null;super.onDestroy()}
}
