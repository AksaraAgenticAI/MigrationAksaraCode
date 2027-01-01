package my.aksara.nativeapp.feature.backup

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.feature.chat.ChatViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BackupRestoreTest {
    @get:Rule val compose=createAndroidComposeRule<VisualTestActivity>()
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val phrase="kucing oren suka hujan"

    /** The real owner, the real encrypted stores and the phone's own key derivation, from file to file. */
    @Test fun conversationsAndMemoryComeBackMergedOrReplaced()=runBlocking {
        // The app's own chat has to finish reading first, or its later save would land on top of this test's.
        my.aksara.nativeapp.settleProcessChat()
        val store=SessionStore(context);val memory=SessionContextStore(context)
        val chats=store.loadSnapshot();val notes=memory.load();val marks=store.readSessionMarks()
        val file=File(context.cacheDir,"backup-test.aksara")
        val a=UUID.randomUUID().toString();val b=UUID.randomUUID().toString()
        val starters=listOf("aksara-starter-random-thoughts-v1","aksara-starter-crazy-ideas-v1","aksara-starter-welcome-v1")
        suspend fun owner():ChatViewModel=ChatViewModel(context.applicationContext as Application).also{vm->withTimeout(20_000){vm.state.first{it.loaded}}}
        try{
            store.save(listOf(Message(a,"user","soalan lama",1000),Message(a+"r","assistant","jawapan lama",1001)),listOf(a))
            memory.save(SavedConversationContext(memoryNotes="[Pengetahuan pengguna] bandar kelahiran => Ipoh"))
            store.writeSessionMarks(SessionMarks(listOf(a),mapOf(a to "Nama lama")))
            val source=owner()
            val saved=store.loadSnapshot()
            assertEquals(listOf(a,a+"r")+starters,saved.messages.map{it.id})
            assertEquals(listOf(a)+starters,saved.sessionStarts)
            assertFalse(source.backup.isEmpty())
            source.backup.write(Uri.fromFile(file),setOf(BackupPart.CHAT,BackupPart.MEMORY),phrase)
            assertFalse(String(file.readBytes(),Charsets.ISO_8859_1).contains("lama"))

            store.save(listOf(Message(b,"user","soalan baharu",2000)),listOf(b))
            memory.save(SavedConversationContext(memoryNotes="[Pengetahuan pengguna] minuman => kopi"))
            store.clearSessionMarks()
            val vm=owner()
            val beforeRestore=store.loadSnapshot()
            val beforeMemory=memory.load()
            val beforeMarks=store.readSessionMarks()
            assertEquals(listOf(b)+starters,beforeRestore.messages.map{it.id})
            val refused=runCatching{vm.backup.open(Uri.fromFile(file),"kata laluan yang salah")}.exceptionOrNull()
            assertEquals(BackupProblem.WRONG_PASSPHRASE,(refused as BackupException).problem)
            assertEquals(beforeRestore,store.loadSnapshot())
            assertEquals(beforeMemory,memory.load())
            assertEquals(beforeMarks,store.readSessionMarks())

            val opened=vm.backup.open(Uri.fromFile(file),phrase)
            assertEquals(listOf(2,1,1,1),opened.content.sessionSizes)
            assertTrue(vm.backup.restore(opened,replace=false))
            val merged=store.loadSnapshot()
            assertEquals(saved.messages.take(2)+beforeRestore.messages,merged.messages)
            assertEquals(listOf(a,b)+starters,merged.sessionStarts)
            assertEquals(merged.messages,vm.state.value.archive)
            assertEquals(merged.sessionStarts,vm.state.value.sessionStarts)
            val mergedMarks=store.readSessionMarks()!!
            assertEquals("Nama lama",mergedMarks.titles[a])
            assertEquals(starters.take(2)+a,mergedMarks.pinned)
            assertEquals("Welcome to Aksara",mergedMarks.titles[starters.last()])
            assertTrue(memory.load().memoryNotes.let{"Ipoh" in it&&"kopi" in it})

            assertTrue(vm.backup.restore(opened,replace=true))
            assertEquals(saved,store.loadSnapshot())
            assertEquals(saved.messages,vm.state.value.archive)
            assertEquals(saved.sessionStarts,vm.state.value.sessionStarts)
            assertTrue(memory.load().memoryNotes.let{"Ipoh" in it&&"kopi" !in it})
            opened.close();assertFalse(opened.sealed.exists())
        }finally{
            file.delete();store.save(chats.messages,chats.sessionStarts);memory.save(notes)
            if(marks==null)store.clearSessionMarks() else store.writeSessionMarks(marks)
        }
    }

    private class Fake(val empty:Boolean):BackupActions {
        var restored:Boolean?=null
        override suspend fun inventory()=BackupInventory(128,342,17,0,3,1_000_000)
        override suspend fun isEmpty()=empty
        override suspend fun write(target:Uri,parts:Set<BackupPart>,passphrase:String)=Unit
        override suspend fun open(source:Uri,passphrase:String):OpenedBackup {
            if(passphrase!="betul betul betul")throw BackupException(BackupProblem.WRONG_PASSPHRASE)
            return OpenedBackup(BackupContent(0,setOf(BackupPart.CHAT),listOf(listOf(Message("a","user","x")))).preview(),File("/none"),BackupKey.create(passphrase,1))
        }
        override suspend fun restore(backup:OpenedBackup,replace:Boolean):Boolean {restored=replace;return true}
    }
    @Test fun theFileIsSavedOnlyWithTheSameLongPassphraseTwice() {
        compose.setContent{BackupMakeDialog(Fake(false)){}}
        compose.waitUntil(10_000){runCatching{compose.onNodeWithTag("backup-continue").assertIsEnabled()}.isSuccess}
        compose.onNodeWithTag("backup-continue").performScrollTo().performClick()
        compose.onNodeWithTag("backup-passphrase").performTextInput(phrase)
        compose.onNodeWithTag("backup-save").assertIsNotEnabled()
        compose.onNodeWithTag("backup-passphrase-again").performScrollTo().performTextInput(phrase)
        compose.onNodeWithTag("backup-save").assertIsEnabled()
    }
    @Test fun aWrongPassphraseIsSaidAndChangesNothing() {
        val fake=Fake(false)
        compose.setContent{BackupRestoreDialog(fake,Uri.EMPTY){}}
        compose.onNodeWithTag("restore-passphrase").performTextInput("salah")
        compose.onNodeWithTag("restore-open").performClick()
        compose.waitUntil(10_000){runCatching{compose.onNodeWithText("The passphrase is wrong, or the file is damaged. Nothing was changed.").assertExists()}.isSuccess}
        assertNull(fake.restored)
    }
    @Test fun replacingAsksOnceMoreWhenThisPhoneHasSomething() {
        val fake=Fake(false)
        compose.setContent{BackupRestoreDialog(fake,Uri.EMPTY){}}
        compose.onNodeWithTag("restore-passphrase").performTextInput("betul betul betul")
        compose.onNodeWithTag("restore-open").performClick()
        compose.waitUntil(10_000){runCatching{compose.onNodeWithText("Replace all").assertExists()}.isSuccess}
        compose.onNodeWithText("Replace all").performScrollTo().performClick()
        compose.onNodeWithTag("restore-apply").performScrollTo().performClick()
        compose.waitUntil(10_000){runCatching{compose.onNodeWithText("Replace").assertExists()}.isSuccess}
        assertNull(fake.restored)
        compose.onNodeWithTag("restore-apply").performScrollTo().performClick()
        compose.waitUntil(10_000){fake.restored==true}
    }
}
