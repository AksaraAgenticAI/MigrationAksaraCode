package my.aksara.nativeapp

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

internal data class NativeLaunch(val target:String="chat",val text:String="",val uris:List<Uri> = emptyList(),val id:String=UUID.randomUUID().toString(),val focusComposer:Boolean=false)

internal object NativeEntry {
    private const val TARGET="aksara_destination"
    private val targets=setOf("chat","today","linux","voice","settings")
    fun intent(context:Context,target:String)=Intent(context,MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW).putExtra(TARGET,target).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    @Suppress("DEPRECATION")
    fun parse(intent:Intent?):NativeLaunch? {
        if(intent==null)return null
        if(intent.action==Intent.ACTION_SEND||intent.action==Intent.ACTION_SEND_MULTIPLE){
            val text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.take(16000).orEmpty()
            val streams=if(intent.action==Intent.ACTION_SEND_MULTIPLE)
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            val clip=intent.clipData
            val uris=(streams+(0 until minOf(clip?.itemCount?:0,4)).mapNotNull{clip?.getItemAt(it)?.uri})
                .filter{it.scheme=="content"}.distinct().take(4)
            return if(text.isBlank()&&uris.isEmpty())null else NativeLaunch(text=text,uris=uris)
        }
        return intent.getStringExtra(TARGET)?.takeIf{it in targets}?.let{NativeLaunch(target=it)}
    }
    fun shortcuts(context:Context){
        val manager=context.getSystemService(ShortcutManager::class.java)?:return
        manager.setDynamicShortcuts(listOf("chat" to "Chat Aksara","voice" to "Voice Live","linux" to "Aksara Linux","today" to "Aksara Today")
            .take(manager.maxShortcutCountPerActivity).map{(target,label)->
                ShortcutInfo.Builder(context,"aksara_"+target).setShortLabel(label)
                    .setIcon(Icon.createWithResource(context,R.drawable.aksara_icon_transparent))
                    .setIntent(intent(context,target)).build()
            })
    }
}

class AksaraQuickTile : TileService(){
    override fun onStartListening(){
        super.onStartListening()
        qsTile?.apply{label="Aksara A.I.";state=Tile.STATE_INACTIVE;updateTile()}
    }
    @Suppress("DEPRECATION")
    override fun onClick(){
        super.onClick()
        val target=NativeEntry.intent(this,"chat")
        if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,51,target,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        else startActivityAndCollapse(target)
    }
}

