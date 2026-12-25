package my.aksara.nativeapp.feature.backup

import android.net.Uri
import java.io.File

/** What this phone could put in a backup now. */
internal data class BackupInventory(val chats:Int,val notes:Int,val drafts:Int,val unreadableDrafts:Int,val voiceNotes:Int,val voiceBytes:Long)

/** A backup that has been read to its end. [sealed] is an encrypted copy in the cache, for the recordings and pictures. */
internal class OpenedBackup(val content:BackupContent,internal val sealed:File,internal val key:BackupKey) { fun close(){sealed.delete()} }

/** What the screen asks of the owner of the data. */
internal interface BackupActions {
    suspend fun inventory():BackupInventory
    suspend fun isEmpty():Boolean
    suspend fun write(target:Uri,parts:Set<BackupPart>,passphrase:String)
    suspend fun open(source:Uri,passphrase:String):OpenedBackup
    suspend fun restore(backup:OpenedBackup,replace:Boolean):Boolean
}
