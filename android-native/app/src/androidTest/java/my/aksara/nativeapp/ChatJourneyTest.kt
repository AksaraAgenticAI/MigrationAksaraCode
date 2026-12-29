package my.aksara.nativeapp

import android.Manifest
import android.app.Application
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.children
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.PublicInferenceEngine
import my.aksara.nativeapp.core.network.PublicInferenceWire
import my.aksara.nativeapp.core.network.PublicModelCheck
import my.aksara.nativeapp.core.network.PublicModelDirectory
import my.aksara.nativeapp.core.network.PublicProviderCatalog
import my.aksara.nativeapp.core.network.PublicProviderHealth
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.AksaraApp
import my.aksara.nativeapp.feature.chat.ChatState
import my.aksara.nativeapp.feature.chat.ChatViewModel
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Stop, lost connections and Retry through the real app: its screen, conversation, storage, routing and transports.
 * Only the far end is scripted ([ScriptedInferenceServer]); no public provider is contacted.
 */
class ChatJourneyTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(instrumentation)
    private val app get()=instrumentation.targetContext.applicationContext as Application
    /** Words of an earlier test return in greetings and memory work, so each test recognises only its own question. */
    private val marker="ujian"+java.lang.Long.toString(System.currentTimeMillis(),36)
    private lateinit var server:ScriptedInferenceServer
    private lateinit var health:PublicProviderHealth
    private var clock:()->Long={System.currentTimeMillis()}
    private val chats=ViewModelStore()
    private lateinit var vm:ChatViewModel
    private lateinit var screen:ActivityScenario<VisualTestActivity>
    private val first="kilo";private val second="blockrun"

    @Before fun start(){
        // The app animates continuously, so waiting for an idle screen would only add its timeout to every step.
        Configurator.getInstance().setWaitForIdleTimeout(0)
        runCatching{instrumentation.uiAutomation.grantRuntimePermission(app.packageName,Manifest.permission.POST_NOTIFICATIONS)}
        server=ScriptedInferenceServer(marker)
    }
    @After fun stop(){
        instrumentation.runOnMainSync{chats.clear()}
        if(::screen.isInitialized)screen.close()
        server.close()
    }
    /** Opens the app with [direct] providers proven and leading, or with the gateway alone. */
    private fun open(direct:Boolean=true){
        val client=server.client{host->PublicProviderCatalog.providers.firstOrNull{it.base.toHttpUrl().host==host||it.alternateBase?.toHttpUrl()?.host==host}?.id?:ScriptedInferenceServer.GATEWAY}
        health=PublicProviderHealth({clock()})
        val ids=if(direct)listOf(first,second) else emptyList()
        val wire=PublicInferenceWire(client)
        val directory=PublicModelDirectory({p->listOf(PublicProviderCatalog.Model("scripted/"+p.id,contextTokens=128_000))},CoroutineScope(Dispatchers.IO))
        val engine=PublicInferenceEngine({_,_,_,_,_->"Aksara"},health,directory,wire,ids.map(PublicProviderCatalog::provider))
        runBlocking{ids.forEach{directory.refresh(PublicProviderCatalog.provider(it))}}
        // Already marked, so the app does not send its own question sheet while a test is running.
        ids.forEach{health.checked(it,"scripted/$it",PublicModelCheck.Result(1.0,true,emptyList()))}
        // Background answers are measured too, in seconds on a slow device. The gaps are wide enough that they never change the order.
        repeat(12){health.success(first,"scripted/$first",100);health.success(second,"scripted/$second",60_000);health.success(PublicProviderHealth.GATEWAY,"m",1_200_000)}
        settleProcessChat()
        instrumentation.runOnMainSync{vm=chatIn(chats){ChatViewModel(app,engine,ChatApi("https://gateway.invalid",client))}}
        state("saved sessions are read"){it.loaded}
        instrumentation.runOnMainSync{assertTrue(vm.clearScreen())}
        state("a new conversation"){it.messages.isEmpty()&&!it.busy}
        screen=ActivityScenario.launch(VisualTestActivity::class.java)
        screen.onActivity{it.setContent{AksaraApp(vm)}}
        see(composer)
    }
    private val composer=By.desc("Write a message to Aksara")
    private val stop=By.desc(Pattern.compile("Stop operation|Hentikan operasi"))
    /** A picture for a person and the texts on screen, which also exist where nothing is drawn. */
    private fun shot(name:String){
        val folder=File(app.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        device.takeScreenshot(folder.resolve("$name.png"));folder.resolve("$name.xml").outputStream().use{device.dumpWindowHierarchy(it)}
    }
    private fun see(what:BySelector,ms:Long=120_000):UiObject2{
        val end=SystemClock.uptimeMillis()+ms
        while(SystemClock.uptimeMillis()<end){
            // Setting the service info also drops UiAutomator's cached tree, which can miss rows added to a list.
            instrumentation.uiAutomation.run{serviceInfo=serviceInfo}
            device.wait(Until.findObject(what),2_000)?.let{return it}
        }
        shot("missing")
        throw AssertionError("Not shown: $what; drawn=${drawn()}; "+vm.state.value.messages.map{it.role+": "+it.text})
    }
    /** What Compose itself says is on screen, to tell an empty screen from an automation problem. */
    private fun drawn():List<String>{
        var texts=emptyList<String>()
        screen.onActivity{activity->
            fun find(view:View):RootForTest?=view as? RootForTest?:(view as? ViewGroup)?.children?.firstNotNullOfOrNull(::find)
            texts=find(activity.window.decorView)?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled=false).orEmpty()
                .flatMap{node->node.config.getOrNull(SemanticsProperties.Text).orEmpty().map{"${it.text} ${node.boundsInRoot}"}}
        }
        return texts
    }
    private fun state(what:String,test:(ChatState)->Boolean):ChatState=try{runBlocking{withTimeout(120_000){vm.state.first(test)}}}
        catch(e:kotlinx.coroutines.TimeoutCancellationException){shot("state");throw AssertionError("Never happened: $what; busy=${vm.state.value.busy}, "+vm.state.value.messages.map{it.role+(if(it.incomplete)" (incomplete)" else "")+": "+it.text}+", asked="+server.asked)}
    private fun ask(text:String){
        see(composer).click()
        see(By.clazz("android.widget.EditText")).text="$text $marker"
        val send=By.desc("Hantar soalan")
        see(send)
        // The button appears while the keyboard still moves the composer. As a person would, tap it once it stands still,
        // and tap again if that missed. A question that went out twice would fail the counts below.
        val deadline=SystemClock.uptimeMillis()+60_000
        while(vm.state.value.messages.none{it.role=="user"&&it.text=="$text $marker"}){
            assertTrue("Not sent: "+situation(),SystemClock.uptimeMillis()<deadline)
            runCatching{
                val button=device.findObject(send)?:return@runCatching
                val place=button.visibleBounds
                SystemClock.sleep(300)
                if(device.findObject(send)?.visibleBounds==place)button.click()
            }
            SystemClock.sleep(1_000)
        }
    }
    private fun situation()=vm.state.value.let{"busy=${it.busy}, error=${it.error}, asked=${server.asked}, "+it.messages.map{m->m.role+": "+m.text}}
    private fun answered(text:String)=state("the answer \"$text\""){!it.busy&&it.messages.lastOrNull()?.let{m->m.role=="assistant"&&!m.incomplete&&m.text==text}==true}.messages
    private fun List<Message>.questions()=filter{it.role=="user"}
    /** The Dynamic Island offers Retry for whatever ended the last answer, with or without visible text. */
    private fun retry(){
        val selector=By.desc(Pattern.compile("Retry|Cuba semula"))
        val before=server.asked.size
        // The recovery island morphs from the streaming island. A cached
        // accessibility node can still point at its previous hit rectangle.
        // Acquire a stable, fresh target before the ONE physical tap. Do
        // not bypass Retry or relax any of the original transport counts.
        see(selector)
        val deadline=SystemClock.uptimeMillis()+30_000
        while(true){
            assertTrue("Retry never became stable: "+situation(),SystemClock.uptimeMillis()<deadline)
            instrumentation.uiAutomation.run{serviceInfo=serviceInfo}
            val bounds=device.findObject(selector)?.visibleBounds
            SystemClock.sleep(350)
            instrumentation.uiAutomation.run{serviceInfo=serviceInfo}
            val current=device.findObject(selector)
            if(bounds!=null&&current!=null&&current.visibleBounds==bounds){current.click();break}
        }
        state("explicit Retry is admitted"){it.busy||server.asked.size>before}
    }

    /** Taps Stop once it stays in place: the Dynamic Island still moves while an answer starts. Taps again only if that missed. */
    private fun halt(){
        see(stop)
        val deadline=SystemClock.uptimeMillis()+60_000
        while(vm.state.value.busy){
            assertTrue("Not stopped: "+situation(),SystemClock.uptimeMillis()<deadline)
            runCatching{
                val button=device.findObject(stop)?:return@runCatching
                val place=button.visibleBounds
                SystemClock.sleep(300)
                if(device.findObject(stop)?.visibleBounds?.contains(place.centerX(),place.centerY())==true)button.click()
            }
            SystemClock.sleep(1_000)
        }
    }

    private fun stopsWhileStreaming(direct:Boolean){
        open(direct)
        ask("Ceritakan tentang awan")
        val running=server.next()
        assertEquals(if(direct)first else ScriptedInferenceServer.GATEWAY,running.route)
        running.delta("Awan terbentuk ")
        running.delta("apabila wap air")
        see(By.textContains("apabila wap air"))
        assertTrue(vm.state.value.busy)
        halt()
        assertTrue("The provider's connection is closed",running.abandoned())
        val kept=state("the turn ends"){!it.busy}.messages
        assertEquals(1,kept.questions().size);assertEquals(2,kept.size)
        kept.last().let{assertTrue(it.incomplete);assertTrue(it.text,it.text.startsWith("Awan terbentuk apabila wap air"))}
        runCatching{running.delta(" menyejuk")}
        // A second question passes through the same conversation, so anything late or repeated would show by now.
        ask("Dan hujan")
        server.next().answer("Hujan ialah titisan air.")
        val after=answered("Hujan ialah titisan air.")
        assertEquals(listOf("user","assistant","user","assistant"),after.map{it.role})
        assertEquals("Nothing arrived after Stop",kept.last().text,after[1].text)
        assertFalse(after[1].text.contains("menyejuk"))
        assertEquals("The stopped question went out once",2,server.asked.size);assertTrue(server.nothingWaiting())
        shot(if(direct)"stop-direct" else "stop-gateway")
    }
    @Test fun stopEndsADirectAnswerAndTheNextQuestionWorks()=stopsWhileStreaming(true)
    @Test fun stopEndsAGatewayAnswerAndTheNextQuestionWorks()=stopsWhileStreaming(false)

    @Test fun aProviderThatRefusesIsReplacedWithoutAskingTheOwner(){
        open()
        ask("Kenapa bulan bersinar")
        server.next().run{assertEquals(first,route);refuse(503)}
        server.next().run{assertEquals(second,route);refuse(503)}
        server.next().run{assertEquals(ScriptedInferenceServer.GATEWAY,route);answer("Bulan memantulkan cahaya matahari.")}
        val after=answered("Bulan memantulkan cahaya matahari.")
        assertEquals(1,after.questions().size);assertEquals(2,after.size)
        assertFalse("Nothing asks for permission to use a provider",device.hasObject(By.text(Pattern.compile("(?i).*(provider access|akses provider|allow|benarkan).*"))))
        shot("replaced")
    }

    @Test fun aConnectionLostWhileAnsweringKeepsTheTextAndRetryAnswersTheSameQuestionOnce(){
        open()
        ask("Kenapa laut masin")
        server.next().run{delta("Laut masin kerana garam");see(By.textContains("kerana garam"));drop()}
        val cut=state("the turn ends"){!it.busy}.messages
        assertTrue(cut.last().incomplete);assertTrue(cut.last().text.startsWith("Laut masin kerana garam"))
        assertEquals("Visible text is never restarted by itself",1,server.asked.size)
        shot("lost-while-answering")
        retry()
        val again=server.next()
        // Tapping again while the retry runs does nothing.
        instrumentation.runOnMainSync{repeat(3){assertFalse(vm.regenerateFrom(vm.state.value.messages.last().id))}}
        again.answer("Garam daripada batu dibawa sungai.")
        val after=answered("Garam daripada batu dibawa sungai.")
        assertEquals(1,after.questions().size);assertEquals(2,after.size)
        assertEquals(cut.questions().single().text,after.questions().single().text)
        assertEquals(2,server.asked.size)
    }
    @Test fun aConnectionLostAfterSendingIsNotRepeatedUntilTheOwnerRetries(){
        open()
        ask("Kenapa daun hijau")
        val lost=server.next()
        // The provider now rests for seconds. A slow device may need longer than that to reach Retry.
        val moment=System.currentTimeMillis();clock={moment}
        lost.drop()
        val failed=state("the turn ends"){!it.busy}
        assertEquals("It may still be running at the provider",listOf(first),server.asked.toList())
        assertTrue(failed.messages.last().incomplete);assertEquals(1,failed.messages.questions().size)
        shot("lost-after-sending")
        retry()
        val other=server.next()
        assertNotEquals("Retry looks elsewhere",first,other.route)
        other.answer("Klorofil memantulkan cahaya hijau.")
        assertEquals(1,answered("Klorofil memantulkan cahaya hijau.").questions().size)
    }
    /** Runs with [notes] as everything the app knows, and gives back afterwards what was there. */
    private fun remembering(notes:String,test:()->Unit){
        settleProcessChat()
        val store=my.aksara.nativeapp.core.storage.SessionContextStore(app)
        val earlier=runBlocking{store.load()}
        runBlocking{store.save(my.aksara.nativeapp.core.storage.SavedConversationContext(memoryNotes=notes))}
        try{test()}finally{instrumentation.runOnMainSync{chats.clear()};runBlocking{store.save(earlier)}}
    }
    /** Where Android has not confirmed the network the app keeps it by itself; otherwise the model answers, here without an action. */
    @Test fun whatTheOwnerAskedToKeepIsStoredWhateverTheModelSays()=remembering(""){
        open(direct=false)
        ask("ingat: motor aku ialah Y15")
        val end=SystemClock.uptimeMillis()+90_000
        while(server.nothingWaiting()&&vm.state.value.busy&&SystemClock.uptimeMillis()<end)SystemClock.sleep(100)
        val asked=!server.nothingWaiting()
        if(asked)server.next().answer("Baik, aku ingat.")
        val done=state("the receipt"){!it.busy&&it.messages.lastOrNull()?.text?.contains(if(asked)"Memory saved: " else "Saved in Aksara's memory")==true}
        assertTrue(done.memoryNotes,"Y15" in done.memoryNotes)
    }
    @Test fun aClaimAboutNothingEndsWithWhatIsTrue()=remembering("[Pengetahuan pengguna] Lokasi => Seremban 2"){
        open(direct=false)
        server.reading="""{"asked":true,"facts":[]}"""
        ask("tukar ingatan kau pasal benda tadi")
        server.next().answer("Dah tukar!")
        val done=state("the receipt"){it.messages.lastOrNull()?.text?.contains("Memory was not changed by this message.")==true}
        assertTrue(done.messages.last().text.startsWith("Dah tukar!"));assertEquals("[Pengetahuan pengguna] Lokasi => Seremban 2",done.memoryNotes.trim())
    }
    @Test fun aClaimedChangeWithoutAnActionIsAskedAboutAndOnlyThenStored()=remembering("[Pengetahuan pengguna] Lokasi => Seremban 2"){
        open(direct=false)
        server.reading="""{"asked":true,"facts":[{"topic":"Location","value":"Ipoh","kind":"fact","evidence":"duduk Ipoh","operation":"update"}]}"""
        ask("eh aku dah pindah, skrg duduk Ipoh. tukar ingatan kau")
        server.next().answer("Dah tukar!")
        see(By.text("Change Memory"));see(By.textContains("Seremban 2 → Ipoh"))
        assertTrue("Nothing is stored before the owner agrees","Seremban 2" in vm.state.value.memoryNotes)
        shot("memory-change")
        SystemClock.sleep(1_000) // the card has finished its entrance
        see(By.text("Approve")).click()
        val done=state("the receipt"){it.messages.lastOrNull()?.text?.contains("Memory updated: ")==true}
        assertTrue(done.memoryNotes,"Lokasi => Ipoh" in done.memoryNotes&&"Seremban" !in done.memoryNotes)
    }

    @Test fun offlineKeepsTheQuestionAndTheAppRecoversWithTheNetwork(){
        open()
        server.offline=true
        ask("Kenapa langit biru")
        val failed=state("the turn ends"){!it.busy&&it.messages.size==2}
        assertEquals("Nothing left the device",emptyList<String>(),server.asked.toList());assertEquals("Kenapa langit biru $marker",failed.messages.questions().single().text)
        assertTrue(failed.messages.last().incomplete)
        shot("offline")
        assertFalse("Nothing keeps trying by itself",vm.state.value.busy)
        // Stop while a retry is still waiting for its answer.
        server.offline=false
        retry()
        val waiting=server.next()
        halt();assertTrue(waiting.abandoned());state("the retry ends"){!it.busy}
        assertEquals(1,server.asked.size)
        retry()
        server.next().answer("Cahaya biru lebih banyak tersebar.")
        val after=answered("Cahaya biru lebih banyak tersebar.")
        assertEquals("One question, however often it was retried",1,after.questions().size);assertEquals(2,after.size)
        // What was said is still there when the app starts again.
        instrumentation.runOnMainSync{chats.clear()};screen.close()
        val before=after.map{it.role to it.text}
        val store=my.aksara.nativeapp.core.storage.SessionStore(app)
        val saved=runBlocking{withTimeout(60_000){store.load()}}.takeLast(2).map{it.role to it.text}
        assertEquals(before,saved)
    }
}
