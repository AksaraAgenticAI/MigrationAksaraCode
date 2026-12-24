package my.aksara.nativeapp

import android.Manifest
import android.app.Application
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import my.aksara.nativeapp.core.network.ChatApi
import my.aksara.nativeapp.core.network.PublicInferenceEngine
import my.aksara.nativeapp.core.network.PublicInferenceWire
import my.aksara.nativeapp.core.network.PublicModelDirectory
import my.aksara.nativeapp.core.network.PublicProviderHealth
import my.aksara.nativeapp.feature.chat.AksaraApp
import my.aksara.nativeapp.feature.chat.ChatRuntimeOwner
import my.aksara.nativeapp.feature.chat.ChatViewModel
import org.junit.Assert.assertTrue

/**
 * Opens the app's own chat model and waits until it has read the saved sessions. The app has one for the whole process;
 * a test that uses its own has two. The first question starts [ChatRuntimeOwner]'s through the foreground service, and while
 * that one reads the folder it clears unfinished files, among them the question the other is just saving.
 */
internal fun settleProcessChat(){
    val instrumentation=InstrumentationRegistry.getInstrumentation()
    lateinit var own:ChatViewModel
    instrumentation.runOnMainSync{own=ChatRuntimeOwner.model(instrumentation.targetContext.applicationContext as Application)}
    val end=SystemClock.uptimeMillis()+60_000
    while(!own.state.value.loaded){
        if(SystemClock.uptimeMillis()>end)throw AssertionError("The app's own chat never read the saved sessions")
        SystemClock.sleep(50)
    }
}

/** Clearing [store] ends the chat model as Android does, which also releases its embedding model. */
internal fun chatIn(store:ViewModelStore,make:()->ChatViewModel):ChatViewModel=
    ViewModelProvider(store,viewModelFactory{initializer{make()}})[ChatViewModel::class.java]

/** The whole app in the test window, with a scripted far end, used as a person uses it. */
internal class AppOnScreen:AutoCloseable {
    val instrumentation=InstrumentationRegistry.getInstrumentation()
    val device:UiDevice=UiDevice.getInstance(instrumentation)
    val app get()=instrumentation.targetContext.applicationContext as Application
    val marker="ujian"+java.lang.Long.toString(System.currentTimeMillis(),36)
    val server=ScriptedInferenceServer(marker)
    private val chats=ViewModelStore()
    lateinit var vm:ChatViewModel
    lateinit var screen:ActivityScenario<VisualTestActivity>
    val dp get()=app.resources.displayMetrics.density
    val composer:BySelector=By.desc("Write a message to Aksara")

    init {
        // The app animates continuously, so waiting for an idle screen would only add its timeout to every step.
        Configurator.getInstance().setWaitForIdleTimeout(0)
        runCatching{instrumentation.uiAutomation.grantRuntimePermission(app.packageName,Manifest.permission.POST_NOTIFICATIONS)}
    }
    private var keyboardBefore:String?=null
    /** Types with [FixedKeyboard] until [close], so the keyboard exists and has one height on every emulator. */
    fun useFixedKeyboard(){
        val id="${instrumentation.context.packageName}/${FixedKeyboard::class.java.name}"
        keyboardBefore=shell("settings get secure default_input_method").trim()
        shell("settings put secure show_ime_with_hard_keyboard 1")
        until("the test keyboard is chosen",30_000,{shell("ime list -a -s")}){
            shell("ime enable $id");shell("ime set $id")
            shell("settings get secure default_input_method").contains("FixedKeyboard")
        }
    }
    fun open(){
        val client=server.client{ScriptedInferenceServer.GATEWAY}
        val directory=PublicModelDirectory({emptyList()},CoroutineScope(Dispatchers.IO))
        val engine=PublicInferenceEngine({_,_,_,_,_->"Aksara"},PublicProviderHealth(),directory,PublicInferenceWire(client),emptyList())
        settleProcessChat()
        main{vm=chatIn(chats){ChatViewModel(app,engine,ChatApi("https://gateway.invalid",client,nativeCore=true,nativeOrigin="https://gateway.invalid"))}}
        until("saved sessions are read"){vm.state.value.loaded}
        main{assertTrue(vm.clearScreen())}
        show()
    }
    /** A new window over the same conversation, as after the app was closed: every setting is read from storage again. */
    fun show(){
        if(::screen.isInitialized)screen.close()
        screen=ActivityScenario.launch(VisualTestActivity::class.java)
        screen.onActivity{it.setContent{AksaraApp(vm)}}
        see(composer)
    }
    fun <T> main(work:()->T):T{var result:Result<T>?=null;instrumentation.runOnMainSync{result=runCatching(work)};return result!!.getOrThrow()}
    fun shell(command:String):String=shellBytes(command).decodeToString()
    fun shellBytes(command:String):ByteArray=ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use{it.readBytes()}
    fun until(what:String,ms:Long=120_000,detail:()->String={""},test:()->Boolean){
        val end=SystemClock.uptimeMillis()+ms
        while(!test()){
            if(SystemClock.uptimeMillis()>end){shot("missing");throw AssertionError("Never happened: $what ${detail()}")}
            SystemClock.sleep(100)
        }
    }
    fun find(what:BySelector):UiObject2?{
        // Setting the service info also drops UiAutomator's cached tree, which can miss rows added to a list.
        instrumentation.uiAutomation.run{serviceInfo=serviceInfo}
        return device.findObject(what)
    }
    fun see(what:BySelector,ms:Long=120_000):UiObject2{
        val end=SystemClock.uptimeMillis()+ms
        while(SystemClock.uptimeMillis()<end){
            instrumentation.uiAutomation.run{serviceInfo=serviceInfo}
            device.wait(Until.findObject(what),2_000)?.let{return it}
        }
        shot("missing")
        throw AssertionError("Not shown: $what")
    }
    /** Taps [what] until [done]: a control may still be moving when it is first seen. */
    fun tap(what:BySelector,done:()->Boolean){
        val end=SystemClock.uptimeMillis()+120_000
        while(!done()){
            if(SystemClock.uptimeMillis()>end){shot("missing");throw AssertionError("Tapping $what changed nothing")}
            runCatching{find(what)?.click()}
            val next=SystemClock.uptimeMillis()+3_000
            while(!done()&&SystemClock.uptimeMillis()<next)SystemClock.sleep(100)
        }
    }
    /** Asks [text] in Main Chat and returns it as it reached the far end. Only this question counts as sent. */
    fun ask(text:String):ScriptedInferenceServer.Exchange{
        val question="$text $marker"
        val field=By.clazz("android.widget.EditText");val send=By.desc("Hantar soalan")
        tap(composer){find(field)!=null}
        see(field).text=question
        see(send)
        until("the question \"$question\" is sent",detail=::situation){
            // The keyboard still moves the composer at first, so only a button that stands still is tapped.
            if(vm.state.value.messages.none{it.role=="user"&&it.text==question})runCatching{
                val place=find(send)?.visibleBounds
                SystemClock.sleep(300)
                find(send)?.takeIf{it.visibleBounds==place}?.click()
                SystemClock.sleep(700)
            }
            vm.state.value.messages.any{it.role=="user"&&it.text==question}
        }
        return try{server.next()}catch(e:AssertionError){shot("missing");throw AssertionError("${e.message}; ${situation()}")}
    }
    fun situation()=vm.state.value.let{"busy=${it.busy}, error=${it.error}, messages="+it.messages.map{m->m.role+": "+m.text.take(120)}}
    fun <T:View> view(kind:Class<T>):T?{
        fun search(view:View):T?=if(kind.isInstance(view))kind.cast(view) else (view as? ViewGroup)?.children?.firstNotNullOfOrNull(::search)
        var found:T?=null
        screen.onActivity{found=search(it.window.decorView)}
        return found
    }
    fun keyboardHeight():Int{
        var height=0
        screen.onActivity{height=ViewCompat.getRootWindowInsets(it.window.decorView)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom?:0}
        return height
    }
    fun shot(name:String){
        val folder=File(app.getExternalFilesDir(null),"evidence").apply{mkdirs()}
        runCatching{device.takeScreenshot(folder.resolve("$name.png"));folder.resolve("$name.xml").outputStream().use{device.dumpWindowHierarchy(it)}}
    }
    override fun close(){
        keyboardBefore?.let{before->
            shell("ime disable ${instrumentation.context.packageName}/${FixedKeyboard::class.java.name}")
            if('/' in before)shell("ime set $before")
            shell("settings delete secure show_ime_with_hard_keyboard")
        }
        main{chats.clear()}
        if(::screen.isInitialized)screen.close()
        server.close()
    }
}
