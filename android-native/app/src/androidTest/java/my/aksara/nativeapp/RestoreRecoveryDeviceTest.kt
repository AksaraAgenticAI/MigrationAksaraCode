package my.aksara.nativeapp

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.backup.*
import my.aksara.nativeapp.feature.voice.VoiceNoteStore
import my.aksara.nativeapp.feature.writing.*
import org.junit.Assert.*
import org.junit.Test

/** Real Android AtomicFile, Keystore and production store readers/writers.
 * All data is synthetic in a separate cache subtree and pref namespace; never
 * replace the owner's canonical files, history or settings. JVM crash tests
 * separately cover process termination; this suite covers the Android adapter. */
class RestoreRecoveryDeviceTest {
    @Test fun restartedJournalRestoresEveryActualStoreIncludingMissingPreferenceKeys()=runBlocking(Dispatchers.IO) {
        val app=InstrumentationRegistry.getInstrumentation().targetContext
        val token=UUID.randomUUID().toString()
        val home=File(app.cacheDir,"restore-device-$token").apply{check(mkdirs())}
        val prefNames=mutableSetOf<String>()
        val context=object:ContextWrapper(app) {
            override fun getFilesDir()=File(home,"files").apply{mkdirs()}
            override fun getNoBackupFilesDir()=File(home,"private").apply{mkdirs()}
            override fun getSharedPreferences(name:String,mode:Int):SharedPreferences {
                val scoped="restore-test-$token-$name";prefNames.add(scoped)
                return app.getSharedPreferences(scoped,mode)
            }
        }
        fun prefs(name:String)=context.getSharedPreferences(name,Context.MODE_PRIVATE)
        try {
            val store=SessionStore(context);val memory=SessionContextStore(context);val pending=PendingDraftStore(context)
            val old=Message("old","user","synthetic old chat",100)
            val oldMemory=SavedConversationContext(memoryNotes="synthetic old memory")
            val oldPending=listOf(PendingDraft("old","synthetic old draft",100))
            val oldMarks=SessionMarks(listOf("old"),mapOf("old" to "Old title"))
            val oldWorkspace=WorkspaceCheckpoint.capture(listOf(old),"old composer",0,0,true)
            store.save(listOf(old),listOf("old"));memory.save(oldMemory);pending.save(oldPending)
            store.writeSessionMarks(oldMarks);store.writeWorkspaceCheckpoint(oldWorkspace)
            val writing=WritingStore(File(context.filesDir,"writing"))
            val oldWriting=writing.create().copy(title="Old writing",sheets=listOf(WritingSheet("old page")))
            writing.save(oldWriting)
            val voice=VoiceNoteStore(context)
            val source=File(home,"synthetic-audio").apply{writeBytes(ByteArray(65537){it.toByte()})}
            val oldVoice=voice.save("old transcript",source)
            val oldAudio=voice.audio(oldVoice)!!.readBytes()
            val picture=File(context.filesDir,"aksara_wallpaper.jpg").apply{writeBytes(byteArrayOf(1,2,3,4))}
            check(prefs("aksara_appearance_v1").edit().putString("theme","light").putString("accent","79B9EF").commit())
            val undoSettings=BackupSettings.undoSnapshot(store=::prefs)
            val journal=RestoreRecovery.journal(context)
            journal.lock().use {
                journal.prepare(RestoreRecovery.targetIds(BackupPart.entries.toSet(),true),undoSettings)
                store.save(listOf(Message("new","user","new chat",200)),listOf("new"))
                memory.save(SavedConversationContext(memoryNotes="new memory"));pending.save(emptyList())
                store.clearSessionMarks();store.clearWorkspaceCheckpoint()
                writing.delete(oldWriting.id);writing.save(writing.create().copy(title="New writing"))
                voice.delete(oldVoice);voice.save("new transcript",null)
                picture.writeBytes(byteArrayOf(9,9))
                BackupSettings.write(mapOf("aksara_appearance_v1" to mapOf("theme" to "dark","language" to "ms")),::prefs)
            }
            // A fresh adapter reopens the durable Keystore-sealed manifest. No
            // original transaction object, ephemeral file key or passphrase is reused.
            val recovered=RestoreRecovery.journal(context)
            recovered.lock().use{recovered.rollback{BackupSettings.undo(it,::prefs)}}
            val fresh=SessionStore(context)
            assertEquals(listOf(old),fresh.loadSnapshot().messages)
            assertEquals(listOf("old"),fresh.loadSnapshot().sessionStarts)
            assertEquals(oldMemory,SessionContextStore(context).load())
            assertEquals(oldPending,PendingDraftStore(context).load())
            assertEquals(oldMarks,fresh.readSessionMarks())
            assertEquals(oldWorkspace,fresh.readWorkspaceCheckpoint())
            assertEquals(listOf(oldWriting),WritingStore(File(context.filesDir,"writing")).list().documents)
            assertEquals(listOf(oldVoice),VoiceNoteStore(context).list())
            assertArrayEquals(oldAudio,VoiceNoteStore(context).audio(oldVoice)!!.readBytes())
            assertArrayEquals(byteArrayOf(1,2,3,4),picture.readBytes())
            assertEquals("light",prefs("aksara_appearance_v1").getString("theme",null))
            assertEquals("79B9EF",prefs("aksara_appearance_v1").getString("accent",null))
            assertFalse(prefs("aksara_appearance_v1").contains("language"))
            assertFalse(recovered.pending)
        } finally {
            prefNames.forEach{app.deleteSharedPreferences(it)}
            home.deleteRecursively()
        }
    }
}
