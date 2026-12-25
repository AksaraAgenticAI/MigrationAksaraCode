package my.aksara.nativeapp.feature.library

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.backgroundUiLabel
import my.aksara.nativeapp.feature.chat.*

/** The sentences of a book, in reading order, each with its paragraph and its place there. */
internal fun bookPieces(blocks:List<ReadingBlock>,locale:java.util.Locale):List<SpokenPiece> =
    blocks.flatMapIndexed{index,block->SpokenText.pieces(readingItalics(block.text).text,locale,index,block.verse,block.heading)}

/** The place in the downloaded file at which a sentence starts. */
internal fun bookPosition(blocks:List<ReadingBlock>,piece:SpokenPiece):Int {
    val block=blocks.getOrNull(piece.block)?:return 0
    val shown=readingItalics(block.text).length.coerceAtLeast(1)
    return block.start+((block.end-block.start).toLong()*piece.from/shown).toInt()
}
/** The sentence that [position] is in. */
internal fun bookPieceAt(blocks:List<ReadingBlock>,pieces:List<SpokenPiece>,position:Int):Int {
    if(pieces.isEmpty())return 0
    var low=0;var high=pieces.size
    while(low<high){val middle=(low+high)/2;if(bookPosition(blocks,pieces[middle])<=position)low=middle+1 else high=middle}
    return (low-1).coerceAtLeast(0)
}

/** The book being read aloud. One for the app, so it goes on while the reader is closed and the screen is off. */
internal object BookListener {
    class Listening(val id:Int,val title:String,val author:String,val blocks:List<ReadingBlock>,val pieces:List<SpokenPiece>){
        private val headings=blocks.indices.filter{blocks[it].heading}
        fun chapter(piece:Int):String {
            val block=pieces.getOrNull(piece)?.block?:return ""
            val found=headings.binarySearch(block).let{if(it>=0)it else -it-2}
            return headings.getOrNull(found)?.let{blocks[it].text.replace(Regex("[_\\s]+")," ").trim().removeSuffix(".")}.orEmpty()
        }
    }
    val sleepChoices=listOf(0,15,30,60)
    private const val REST_MS=10*60_000L
    private val scope by lazy{CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)}
    @Volatile private var voice:MessageListenEngine?=null
    private var opening:Job?=null
    private var following:Job?=null
    private var sleepAt=0L

    var book by mutableStateOf<Listening?>(null);private set
    /** A book whose sentences are being found. */
    var preparing by mutableStateOf<Int?>(null);private set
    var sleepMinutes by mutableIntStateOf(0);private set
    val piece:Int get()=voice?.piece?:0
    val paused:Boolean get()=voice?.paused!=false
    val playing:Boolean get()=book!=null&&!paused
    val error:String? get()=voice?.error

    private fun prefs(context:Context)=context.applicationContext.getSharedPreferences("gutenberg_reader",Context.MODE_PRIVATE)

    /** Starts at the sentence last heard when it is on the page now, otherwise at the top of the page. */
    fun start(context:Context,id:Int,title:String,author:String,blocks:List<ReadingBlock>,top:Int,pageEnd:Int){
        val app=context.applicationContext as Application
        opening?.cancel();preparing=id
        opening=scope.launch{
            try{
                val (language,pieces)=withContext(Dispatchers.Default){
                    val middle=blocks.size/3
                    val sample=blocks.subList(middle,(middle+12).coerceAtMost(blocks.size)).joinToString(" "){it.text}
                    val locale=SpokenLanguage.detect(app,sample)?:java.util.Locale.US
                    locale to bookPieces(blocks,locale)
                }
                if(pieces.isEmpty())return@launch
                val heard=prefs(app).getInt("listen-$id",-1)
                val from=withContext(Dispatchers.Default){bookPieceAt(blocks,pieces,if(heard in top..pageEnd)heard else top)}
                val listening=Listening(id,title,author,blocks,pieces)
                val engine=voice?:MessageListenEngine(app,scope,lasting=true).also{voice=it}
                engine.stopAfterSentence={(sleepAt>0L&&SystemClock.elapsedRealtime()>=sleepAt).also{if(it)sleep(0)}}
                // The book before this one must not remember a place of this one.
                following?.cancel()
                engine.read("book-$id",pieces,from,language)
                if(engine.activeId==null){close();return@launch}
                book=listening
                follow(app,engine,listening)
                BookListenService.start(app)
            }finally{preparing=null}
        }
    }
    /** Remembers each sentence, and lets go of a book that ended or was left waiting for long. */
    private fun follow(app:Application,engine:MessageListenEngine,listening:Listening){
        following?.cancel()
        following=scope.launch{
            launch{snapshotFlow{engine.piece}.distinctUntilChanged().collect{at->
                listening.pieces.getOrNull(at)?.let{prefs(app).edit().putInt("listen-${listening.id}",bookPosition(listening.blocks,it)).putInt("position-${listening.id}",bookPosition(listening.blocks,it)).apply()}
            }}
            launch{snapshotFlow{engine.paused}.distinctUntilChanged().collectLatest{waiting->if(waiting){delay(REST_MS);stop()}}}
            snapshotFlow{engine.activeId}.collect{if(it==null)close()}
        }
    }
    private fun close(){
        book=null;sleep(0)
        following?.cancel();following=null
    }
    fun pauseOrResume(context:Context){
        val engine=voice?:return
        if(engine.paused){engine.resume();if(!engine.paused)BookListenService.start(context.applicationContext)} else engine.pause()
    }
    /** From any thread. */
    fun pause(){val now=voice?:return;scope.launch{now.pause()}}
    fun skip(sentences:Int){voice?.moveTo(piece+sentences)}
    fun moveTo(index:Int){voice?.moveTo(index)}
    fun nextSpeed(context:Context):Float=ListenSpeed.next(context).also{voice?.speedChanged()}
    /** Counts from now; the sentence being read then is finished first. */
    fun sleep(minutes:Int){sleepMinutes=minutes;sleepAt=if(minutes==0)0L else SystemClock.elapsedRealtime()+minutes*60_000L}
    fun stop(){opening?.cancel();voice?.stop();close()}

    /** For the Dynamic Island. */
    fun activity():WorkspaceActivity? {
        val now=book?:return null
        val chapter=now.chapter(piece)
        return WorkspaceActivity(LABEL,(if(paused)"Paused" else "Playing")+" · "+now.title,UnifiedNotificationEngine.Identity.AKSARA,module="gutenberg",
            media=IslandMedia(now.title,listOf(chapter.ifBlank{now.author},"${percent()}%").filter{it.isNotBlank()}.joinToString(" · "),playing=!paused,canPrevious=true,canNext=true,canStop=true))
    }
    fun percent():Int=book?.let{((piece+1)*100L/it.pieces.size.coerceAtLeast(1)).toInt()}?:0
    const val LABEL="Book"
}

/**
 * Keeps the book audible with the screen off, and is its control on the lock screen and for a headset.
 * It is in the foreground only while the book is read; a waiting book leaves a notification that can be swiped away.
 */
class BookListenService:Service() {
    companion object {
        private const val CHANNEL="aksara_book"
        private const val NOTIFICATION_ID=33241
        private const val TOGGLE="my.aksara.nativeapp.BOOK_TOGGLE"
        private const val BACK="my.aksara.nativeapp.BOOK_BACK"
        private const val NEXT="my.aksara.nativeapp.BOOK_NEXT"
        private const val STOP="my.aksara.nativeapp.BOOK_STOP"
        internal fun start(context:Context){
            // Android can refuse a start from behind another app; the book is then heard only while it lets Aksara run.
            runCatching{ContextCompat.startForegroundService(context,Intent(context,BookListenService::class.java))}
        }
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var session:MediaSession?=null
    private var awake:PowerManager.WakeLock?=null
    private var watching=false

    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate(){
        super.onCreate()
        UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Aksara · "+backgroundUiLabel(this,"Books","Buku"),NotificationManager.IMPORTANCE_LOW)
        awake=getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"aksara:book")?.apply{setReferenceCounted(false)}
        session=MediaSession(this,"AksaraBook").apply{
            setCallback(object:MediaSession.Callback(){
                override fun onPlay(){if(BookListener.paused)BookListener.pauseOrResume(this@BookListenService)}
                override fun onPause(){BookListener.pause()}
                override fun onSkipToNext(){BookListener.skip(1)}
                override fun onSkipToPrevious(){BookListener.skip(-1)}
                override fun onStop(){BookListener.stop()}
            })
            isActive=true
        }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        // Android asks for this at every start, also when there is nothing to read any more.
        runCatching{startForeground(NOTIFICATION_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)}
        when(intent?.action){
            TOGGLE->BookListener.pauseOrResume(this)
            BACK->BookListener.skip(-1)
            NEXT->BookListener.skip(1)
            STOP->BookListener.stop()
        }
        if(BookListener.book==null){finish();return START_NOT_STICKY}
        if(!watching){watching=true;watch()}
        show()
        return START_NOT_STICKY
    }
    private fun watch(){
        scope.launch{snapshotFlow{Triple(BookListener.book,BookListener.paused,BookListener.percent())}.distinctUntilChanged().collect{if(it.first==null)finish() else show()}}
        // The voice speaks in another process, so this one may sleep between two sentences without this.
        scope.launch{snapshotFlow{BookListener.playing to BookListener.piece}.collect{(playing,_)->if(playing)awake?.acquire(5*60_000L) else release()}}
    }
    private fun release(){awake?.let{if(it.isHeld)it.release()}}
    private fun show(){
        val book=BookListener.book?:return
        session?.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,book.title).putString(MediaMetadata.METADATA_KEY_ARTIST,book.author).build())
        session?.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP)
            .setState(if(BookListener.paused)PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING,PlaybackState.PLAYBACK_POSITION_UNKNOWN,1f).build())
        if(BookListener.paused){
            stopForeground(STOP_FOREGROUND_DETACH)
            UnifiedNotificationEngine.notify(this,NOTIFICATION_ID,notification())
        }else runCatching{startForeground(NOTIFICATION_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)}
    }
    private fun command(action:String,code:Int)=PendingIntent.getForegroundService(this,code,Intent(this,BookListenService::class.java).setAction(action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun notification():Notification {
        val book=BookListener.book;val paused=BookListener.paused
        fun action(icon:Int,label:String,intent:PendingIntent)=Notification.Action.Builder(Icon.createWithResource(this,icon),label,intent).build()
        val open=PendingIntent.getActivity(this,0,Intent(this,my.aksara.nativeapp.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.aksara_runtime_status)
            .setContentTitle(book?.title?:"Aksara").setContentText(book?.let{it.chapter(BookListener.piece).ifBlank{it.author}}.orEmpty())
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setShowWhen(false).setOngoing(!paused).setCategory(Notification.CATEGORY_TRANSPORT)
            .setContentIntent(open)
            // Only a notification that is swiped away reaches this: the book ends, its place is kept.
            .setDeleteIntent(command(STOP,4))
            .addAction(action(R.drawable.aksara_vector_media_previous,backgroundUiLabel(this,"Previous sentence","Ayat sebelumnya"),command(BACK,1)))
            .addAction(if(paused)action(R.drawable.aksara_vector_play,backgroundUiLabel(this,"Play","Main"),command(TOGGLE,2)) else action(R.drawable.aksara_vector_pause,backgroundUiLabel(this,"Pause","Jeda"),command(TOGGLE,2)))
            .addAction(action(R.drawable.aksara_vector_media_next,backgroundUiLabel(this,"Next sentence","Ayat seterusnya"),command(NEXT,3)))
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0,1,2)).build()
    }
    private fun finish(){stopForeground(STOP_FOREGROUND_REMOVE);UnifiedNotificationEngine.cancel(this,NOTIFICATION_ID);stopSelf()}
    override fun onDestroy(){
        scope.cancel();release()
        session?.let{it.isActive=false;it.release()};session=null
        if(BookListener.playing)BookListener.pause()
        super.onDestroy()
    }
}
