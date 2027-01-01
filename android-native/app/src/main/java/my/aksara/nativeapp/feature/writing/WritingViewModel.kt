package my.aksara.nativeapp.feature.writing

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class SaveState { SAVED,PENDING,FAILED }

/** One queue for the whole process: a save outlives the screen that asked for it and never overtakes a newer one. */
private object WritingSaves {
    val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    val lock=Mutex()
}

/** Drafts for a backup, through the same queue as the Typewriter's own saves. */
internal object WritingDrafts {
    private fun store(app:Context)=WritingStore(File(app.filesDir,"writing")).also{it.beforeAccess={my.aksara.nativeapp.feature.backup.RestoreRecovery.requireReady()}}
    suspend fun <T> withRestore(app:Context,block:suspend (WritingStore)->T):T = withContext(Dispatchers.IO){
        WritingSaves.lock.withLock{block(store(app))}
    }
    suspend fun read(app:Context):WritingShelf=withContext(Dispatchers.IO){WritingSaves.lock.withLock{store(app).list()}}
    /** A new draft or poem; nothing that exists is touched. */
    suspend fun add(app:Context,title:String,text:String,poem:Boolean):WritingDocument=withRestore(app){store->
        store.create(poem=poem).copy(title=title,sheets=WritingSheets.split(WritingSheet(text))).also(store::save)
    }
    /** Adds first and removes last, so an interruption leaves too many drafts and never too few. */
    suspend fun restore(app:Context,documents:List<WritingDocument>,replace:Boolean)=withRestore(app){it.restore(documents,replace)}
}

internal class WritingViewModel(app:Application,handle:SavedStateHandle):AndroidViewModel(app) {
    private val store=WritingStore(File(app.filesDir,"writing")).also{it.beforeAccess={my.aksara.nativeapp.feature.backup.RestoreRecovery.requireReady()}}
    private val prefs=app.getSharedPreferences("aksara_writing",Context.MODE_PRIVATE)
    var shelf by mutableStateOf<WritingShelf?>(null);private set
    var document by mutableStateOf<WritingDocument?>(null);private set
    var sheet by mutableIntStateOf(0);private set
    var field by mutableStateOf(TextFieldValue());private set
    var saveState by mutableStateOf(SaveState.SAVED);private set
    var problem by mutableStateOf<WritingProblem?>(null)
    /** The last mechanical action, numbered so that two equal keys are two events. */
    var lastKey by mutableStateOf(0 to TypeKey.NONE);private set
    var sound by mutableStateOf(prefs.getBoolean("sound",true));private set
    var haptics by mutableStateOf(prefs.getBoolean("haptics",true));private set
    var noBackspace by mutableStateOf(prefs.getBoolean("no-backspace",false));private set
    private var otherWords by mutableIntStateOf(0)
    private var sheetWords by mutableIntStateOf(0)
    val words get()=otherWords+sheetWords
    private var autosave:Job?=null
    /** The newest unsaved version of each draft, so leaving one and editing another loses neither. */
    private val dirty=java.util.concurrent.ConcurrentHashMap<String,WritingDocument>()

    init {
        // Only the place is kept in saved state; the text itself is on disk, whatever its length.
        handle.setSavedStateProvider("place"){Bundle().apply{
            document?.let{putString("id",it.id);putInt("sheet",sheet);putInt("caret",field.selection.end)}
        }}
        val place=handle.get<Bundle>("place")
        val id=place?.getString("id")
        if(id!=null)open(id,place.getInt("sheet"),place.getInt("caret"))
        refresh()
    }
    fun refresh(){viewModelScope.launch{shelf=withContext(Dispatchers.IO){WritingSaves.lock.withLock{store.list()}}}}
    fun chooseSound(on:Boolean){sound=on;prefs.edit().putBoolean("sound",on).apply()}
    fun chooseHaptics(on:Boolean){haptics=on;prefs.edit().putBoolean("haptics",on).apply()}
    fun chooseNoBackspace(on:Boolean){noBackspace=on;prefs.edit().putBoolean("no-backspace",on).apply()}

    fun create(poem:Boolean=false){
        val made=store.create(shelf?.documents?.firstOrNull{it.poem==poem},poem)
        show(made,0,0);persist(made,now=true)
    }
    fun open(id:String,at:Int=-1,caret:Int=-1){viewModelScope.launch{
        val loaded=runCatching{withContext(Dispatchers.IO){WritingSaves.lock.withLock{store.load(id)}}}.getOrElse{problem=WritingProblem.OPEN;return@launch}
        val index=if(at in loaded.sheets.indices)at else loaded.sheets.lastIndex
        show(loaded,index,if(caret>=0)caret else loaded.sheets[index].text.length)
    }}
    private fun show(next:WritingDocument,index:Int,caret:Int){
        document=next;saveState=SaveState.SAVED
        turn(index,caret)
    }
    private fun turn(index:Int,caret:Int){
        val page=document?.sheets?.getOrNull(index)?:return
        sheet=index;field=TextFieldValue(page.text,TextRange(caret.coerceIn(0,page.text.length)))
        otherWords=document!!.sheets.filterIndexed{i,_->i!=index}.let(WritingText::words)
        sheetWords=WritingText.words(WritingText.clean(page))
    }
    fun turnTo(index:Int){if(index!=sheet)turn(index,document?.sheets?.getOrNull(index)?.text?.length?:0)}
    fun insertSheet(){
        val current=document?:return
        val sheets=current.sheets.toMutableList();val here=sheets[sheet]
        // The text that flowed on from this sheet still follows it, now with a deliberate break.
        sheets[sheet]=here.copy(flows=false);sheets.add(sheet+1,WritingSheet(flows=false))
        change(current.copy(sheets=sheets));turn(sheet+1,0)
        lastKey=lastKey.first+1 to TypeKey.RETURN
    }
    fun removeEmptySheet(){
        val current=document?:return
        if(current.sheets.size<2||current.sheets[sheet].text.isNotEmpty())return
        val next=(sheet-1).coerceAtLeast(0)
        change(current.copy(sheets=current.sheets.filterIndexed{i,_->i!=sheet}))
        turn(next,document!!.sheets[next].text.length)
    }

    fun edit(proposed:TextFieldValue,composes:Boolean){
        val current=document?:return;val page=current.sheets[sheet]
        if(proposed.text==field.text){field=proposed;return}
        val typed=typeOnPage(field.text,page.strikes,proposed.text,proposed.selection.start,proposed.selection.end,noBackspace,
            if(composes)field.composition?.takeIf{!it.collapsed}?.let{it.min until it.max} else null)
        val release=noBackspace&&!composes
        val value=if(typed.altered||release)TextFieldValue(typed.text,TextRange(typed.selectionStart,typed.selectionEnd)) else proposed
        lastKey=lastKey.first+1 to typed.key
        val sheets=current.sheets.toMutableList().also{it[sheet]=page.copy(text=typed.text,strikes=typed.strikes)}
        // A keyboard that is mid-composition is left alone until it finishes or the sheet is well past full.
        val full=typed.text.length>WritingSheets.CAPACITY&&(value.composition==null||typed.text.length>WritingSheets.CAPACITY+400)
        if(full){
            val place=WritingSheets.settle(sheets,sheet,value.selection.end)
            change(current.copy(sheets=place.sheets));turn(place.index,place.caret)
        }else{
            field=value;sheetWords=WritingText.words(WritingText.clean(sheets[sheet]))
            change(current.copy(sheets=sheets))
        }
    }
    fun restyle(paper:PaperStyle?=null,ink:InkStyle?=null,face:TypeFace?=null,size:Int?=null){
        val current=document?:return
        change(current.copy(paper=paper?:current.paper,ink=ink?:current.ink,face=face?:current.face,size=(size?:current.size).coerceIn(12,30)))
    }
    private fun change(next:WritingDocument){
        val stamped=next.copy(updated=System.currentTimeMillis())
        document=stamped;persist(stamped,now=false)
    }
    private fun persist(next:WritingDocument,now:Boolean){
        dirty[next.id]=next;saveState=SaveState.PENDING
        autosave?.cancel()
        if(now){flush();return}
        autosave=viewModelScope.launch{delay(500);flush()}
    }
    /** Called when typing pauses, when the screen stops and when the document closes. */
    fun flush():Job? {
        autosave?.cancel()
        if(dirty.isEmpty())return null
        return WritingSaves.scope.launch{
            val failed=WritingSaves.lock.withLock{
                dirty.values.toList().count{latest->runCatching{store.save(latest)}.onSuccess{dirty.remove(latest.id,latest)}.isFailure}
            }
            withContext(Dispatchers.Main){
                saveState=if(failed>0)SaveState.FAILED else if(dirty.isEmpty())SaveState.SAVED else SaveState.PENDING
                // With the draft closed there is no status line left to say so.
                if(failed>0&&document==null)problem=WritingProblem.STORAGE
            }
        }
    }
    fun close(){
        val saving=flush()
        document=null;field=TextFieldValue()
        // The shelf is read after the last save, so it never shows the draft as it was before.
        viewModelScope.launch{saving?.join();refresh()}
    }
    override fun onCleared(){flush()}

    fun rename(id:String,title:String){
        val clean=title.replace('\n',' ').trim().take(120)
        val open=document
        if(open?.id==id){change(open.copy(title=clean));flush();return}
        background{store.save(store.load(id).copy(title=clean))}
    }
    fun duplicate(id:String,title:String)=background{store.duplicate(id,title)}
    fun delete(id:String){
        dirty.remove(id)
        if(document?.id==id){autosave?.cancel();document=null}
        background{store.delete(id)}
    }
    private fun background(work:()->Unit){viewModelScope.launch{
        val done=withContext(Dispatchers.IO){WritingSaves.lock.withLock{runCatching(work)}}
        if(done.isFailure)problem=WritingProblem.STORAGE
        refresh()
    }}
}
internal enum class WritingProblem { OPEN,STORAGE,EXPORT }
