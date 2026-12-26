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

/** Something that is read aloud until its end: a book or a reply. One of them speaks at a time; the other waits. */
internal interface ReadAloud {
    val active:Boolean
    val title:String
    fun subtitle(malay:Boolean):String
    val piece:Int
    val paused:Boolean
    val playing:Boolean get()=active&&!paused
    fun percent():Int
    fun pauseOrResume(context:Context)
    /** From any thread. */
    fun pause()
    fun skip(sentences:Int)
    fun stop()
    /** For the Dynamic Island. */
    fun activity(malay:Boolean):WorkspaceActivity?
}

/** The book being read aloud. One for the app, so it goes on while the reader is closed and the screen is off. */
internal object BookListener:ReadAloud {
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
    override val piece:Int get()=voice?.piece?:0
    override val paused:Boolean get()=voice?.paused!=false
    override val active:Boolean get()=book!=null
    override val title:String get()=book?.title?:"Aksara"
    override fun subtitle(malay:Boolean):String=book?.let{it.chapter(piece).ifBlank{it.author}}.orEmpty()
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
            }finally{
                // Another book may have been asked for meanwhile; its mark is not this one's to clear.
                if(opening===coroutineContext[Job])preparing=null
            }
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
    override fun pauseOrResume(context:Context){
        val engine=voice?:return
        if(engine.paused){engine.resume();if(!engine.paused)BookListenService.start(context.applicationContext)} else engine.pause()
    }
    override fun pause(){val now=voice?:return;scope.launch{now.pause()}}
    override fun skip(sentences:Int){voice?.moveTo(piece+sentences)}
    fun moveTo(index:Int){voice?.moveTo(index)}
    fun nextSpeed(context:Context):Float=ListenSpeed.next(context).also{voice?.speedChanged()}
    /** Counts from now; the sentence being read then is finished first. */
    fun sleep(minutes:Int){sleepMinutes=minutes;sleepAt=if(minutes==0)0L else SystemClock.elapsedRealtime()+minutes*60_000L}
    override fun stop(){opening?.cancel();voice?.stop();close()}

    override fun activity(malay:Boolean):WorkspaceActivity? {
        val now=book?:return null
        val chapter=now.chapter(piece)
        return WorkspaceActivity(LABEL,(if(paused)"Paused" else "Playing")+" · "+now.title,UnifiedNotificationEngine.Identity.AKSARA,module="gutenberg",
            media=IslandMedia(now.title,listOf(chapter.ifBlank{now.author},"${percent()}%").filter{it.isNotBlank()}.joinToString(" · "),playing=!paused,canPrevious=true,canNext=true,canStop=true))
    }
    override fun percent():Int=book?.let{((piece+1)*100L/it.pieces.size.coerceAtLeast(1)).toInt()}?:0
    const val LABEL="Book"
}

/**
 * Keeps a book or a reply audible with the screen off, and is its control on the lock screen and for a headset.
 * It is in the foreground only while something is read; what waits leaves a notification that can be swiped away.
 */
class BookListenService:Service() {
    companion object {
        /** What speaks, or else what waits. */
        private val now:ReadAloud? get()=listOf(ReplyListener,BookListener).let{all->all.firstOrNull{it.playing}?:all.firstOrNull{it.active}}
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
        UnifiedNotificationEngine.ensureChannel(this,CHANNEL,"Aksara · "+backgroundUiLabel(this,"Reading aloud","Baca kuat"),NotificationManager.IMPORTANCE_LOW)
        awake=getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"aksara:book")?.apply{setReferenceCounted(false)}
        session=MediaSession(this,"AksaraBook").apply{
            setCallback(object:MediaSession.Callback(){
                override fun onPlay(){now?.let{if(it.paused)it.pauseOrResume(this@BookListenService)}}
                override fun onPause(){now?.pause()}
                override fun onSkipToNext(){now?.skip(1)}
                override fun onSkipToPrevious(){now?.skip(-1)}
                override fun onStop(){now?.stop()}
            })
            isActive=true
        }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        // Android asks for this at every start, also when there is nothing to read any more.
        runCatching{startForeground(NOTIFICATION_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)}
        when(intent?.action){
            TOGGLE->now?.pauseOrResume(this)
            BACK->now?.skip(-1)
            NEXT->now?.skip(1)
            STOP->now?.stop()
        }
        if(now==null){finish();return START_NOT_STICKY}
        if(!watching){watching=true;watch()}
        show()
        return START_NOT_STICKY
    }
    private fun watch(){
        scope.launch{snapshotFlow{Triple(now,now?.paused,now?.percent())}.distinctUntilChanged().collect{if(it.first==null)finish() else show()}}
        // The voice speaks in another process, so this one may sleep between two sentences without this.
        scope.launch{snapshotFlow{(now?.playing==true) to now?.piece}.collect{(playing,_)->if(playing)awake?.acquire(5*60_000L) else release()}}
    }
    private val malay get()=backgroundUiLabel(this,"en","ms")=="ms"
    private fun release(){awake?.let{if(it.isHeld)it.release()}}
    private fun show(){
        val read=now?:return
        session?.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,read.title).putString(MediaMetadata.METADATA_KEY_ARTIST,read.subtitle(malay)).build())
        session?.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP)
            .setState(if(read.paused)PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING,PlaybackState.PLAYBACK_POSITION_UNKNOWN,1f).build())
        if(read.paused){
            stopForeground(STOP_FOREGROUND_DETACH)
            UnifiedNotificationEngine.notify(this,NOTIFICATION_ID,notification())
        }else runCatching{startForeground(NOTIFICATION_ID,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)}
    }
    private fun command(action:String,code:Int)=PendingIntent.getForegroundService(this,code,Intent(this,BookListenService::class.java).setAction(action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun notification():Notification {
        val read=now;val paused=read?.paused!=false
        fun action(icon:Int,label:String,intent:PendingIntent)=Notification.Action.Builder(Icon.createWithResource(this,icon),label,intent).build()
        val open=PendingIntent.getActivity(this,0,Intent(this,my.aksara.nativeapp.MainActivity::class.java).addFlags(my.aksara.look.AksaraHome.KEEP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.aksara_runtime_status)
            .setContentTitle(read?.title?:"Aksara").setContentText(read?.subtitle(malay).orEmpty())
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(true).setShowWhen(false).setOngoing(!paused).setCategory(Notification.CATEGORY_TRANSPORT)
            .setContentIntent(open)
            // Only a notification that is swiped away reaches this: the reading ends; a book keeps its place.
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
        for(read in listOf(BookListener,ReplyListener))if(read.playing)read.pause()
        super.onDestroy()
    }
}
