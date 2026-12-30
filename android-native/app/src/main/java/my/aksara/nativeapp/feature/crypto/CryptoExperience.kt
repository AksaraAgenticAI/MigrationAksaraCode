package my.aksara.nativeapp.feature.crypto

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraGlobalSelector
import my.aksara.nativeapp.feature.chat.WorkspacePointerOrigin
import my.aksara.nativeapp.feature.chat.PageRefresh
import my.aksara.nativeapp.feature.chat.RefreshPage
import my.aksara.nativeapp.feature.dashboard.openInBrowser
import my.aksara.nativeapp.feature.today.*

/** Keeps what was read across rotation. Prices, history and their limits stay with the Dashboard's repositories. */
internal class CryptoViewModel:ViewModel() {
    var quotes by mutableStateOf<Map<String,TodayMarketQuote>?>(null)
    /** Set only while the prices shown are old ones. */
    var staleSince by mutableStateOf<Long?>(null)
    val history=mutableStateMapOf<CryptoRange,TodayFeed<List<CryptoPrice>>>()
    var news by mutableStateOf<List<CryptoHeadline>?>(null)
    var newsAsked by mutableStateOf(false)

    /** Whether prices and news both came back new. */
    suspend fun load(context:Context,force:Boolean):Boolean {
        var priced=false;var read=false
        coroutineScope {
            launch {
                val market=TodayMarketQuotes(context).quotes(force)
                priced=market.quotes.isNotEmpty()&&!market.cached
                // CoinGecko is asked first; the three coins of Today have a second source.
                val spare=if("BTC" in market.quotes)emptyMap() else TodayRepository(context).crypto().value.orEmpty()
                    .associate{it.symbol to TodayMarketQuote(it.symbol,it.usd,it.change24h,null)}
                quotes=spare+market.quotes
                staleSince=market.checkedAt.takeIf{market.quotes.isNotEmpty()&&System.currentTimeMillis()-it>STALE_MS}
            }
            launch{val asked=System.currentTimeMillis();news=CryptoNews.latest(force);newsAsked=true;read=CryptoNews.readSince(asked)}
        }
        return priced&&read
    }
    /** Whether the history came back new. */
    suspend fun chart(context:Context,range:CryptoRange,force:Boolean):Boolean {
        val feed=TodayDetailRepository(context).btcHistory(range,force)
        history[range]=feed
        return feed.freshness==TodayFreshness.LIVE
    }
    private companion object { const val STALE_MS=30*60_000L }
}

private val muted get()=AksaraUnifiedGlass.secondary
private val malaysia=ZoneId.of("Asia/Kuala_Lumpur")

@Composable private fun CryptoGroup(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) =
    AksaraGlassSurface(Modifier.fillMaxWidth().then(modifier),radius=28.dp,border=Color.Transparent,refractionScale=.7f,readable=true) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
@Composable private fun GroupTitle(text:String) =
    AksaraText(text,Modifier.semantics{heading()},size=13f,line=17f,weight=600,color=muted)

@Composable internal fun CoinLogo(symbol:String,size:Dp) {
    val logo=coinLogo(symbol)
    if(logo==null)AksaraIcon("crypto-market",Modifier.size(size),AksaraUnifiedGlass.primary)
    else Image(painterResource(logo),null,Modifier.size(size),colorFilter=ColorFilter.tint(AksaraUnifiedGlass.primary))
}

/** Entry point: an open page over the wallpaper, like Weather. Prices and news only; nothing here buys, sells or advises. */
@Composable internal fun CryptoExperience(onClose:()->Unit) {
    val context=LocalContext.current.applicationContext
    val model=viewModel<CryptoViewModel>()
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var range by rememberSaveable{mutableStateOf(CryptoRange.DAY)}
    var shown by rememberSaveable{mutableStateOf<String?>(null)}
    var refresh by remember{mutableIntStateOf(0)}
    var served by remember{mutableIntStateOf(0)}
    var clock by remember{mutableStateOf(Instant.now())}
    // Each source keeps its own refresh interval, so this tick costs nothing while data is fresh.
    LaunchedEffect(refresh,lifecycle){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            while(true){
                clock=Instant.now()
                val force=refresh>served;served=refresh
                if(force)PageRefresh.run({model.load(context,true)},{model.chart(context,range,true)}) else model.load(context,false)
                delay(TodayRefreshCoordinator.ACTIVE_TICK_MS)
            }
        }
    }
    LaunchedEffect(range,lifecycle){
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            while(true){
                model.chart(context,range,false)
                delay(TodayRefreshCoordinator.ACTIVE_TICK_MS)
            }
        }
    }
    // Market and News are pages of this page: each grows out of its card, follows the back gesture and goes back into it.
    val scope=rememberCoroutineScope()
    val pages=remember{FluidPages(scope)}
    val motion=aksaraMotionAllowed()
    val place=remember{arrayOf(Offset.Zero)}
    remember(shown){pages.present(shown,shown,flows=true,returning=false,origin=WorkspacePointerOrigin.recent()?.minus(place[0]))}
    // One that was open before a rotation is simply there.
    val moves=remember{booleanArrayOf(shown==null)}
    LaunchedEffect(shown,motion){pages.move(motion&&moves[0]);moves[0]=true}
    fluidityBackProgress(enabled=shown!=null,animated=motion,pages=pages,onBack={shown=null})
    val scroll=rememberScrollState()
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,open=true){
        Box(Modifier.onPlaced{place[0]=it.positionInRoot()}) {
            Box(Modifier.graphicsLayer{alpha=1f-FluidMotion.cover(pages.focus.value)}.then(if(shown!=null)Modifier.clearAndSetSemantics{} else Modifier)) {
                RefreshPage(uiLabel("Crypto","Kripto"),onClose,scroll,enabled=shown==null,onRefresh={refresh++}) {
                    BitcoinCard(model,range){range=it}
                    MarketCard(model.quotes){shown=MARKET}
                    NewsCard(model,clock){shown=NEWS}
                }
            }
            pages.pages.forEach{page->key(page.family){
                FluidPageFrame(pages,page,still=false,onReopen={shown=page.kind}) {
                    // The page under it takes no touch.
                    Box(Modifier.fillMaxSize().pointerInput(Unit){detectTapGestures{}}) {
                        if(page.kind==MARKET)RefreshPage(uiLabel("Market","Pasaran"),{shown=null},rememberScrollState(),enabled=page.live,onRefresh={refresh++},closeModal=false){AllCoins(model.quotes)}
                        else RefreshPage(uiLabel("News","Berita"),{shown=null},rememberScrollState(),enabled=page.live,onRefresh={refresh++},closeModal=false){AllNews(model,clock)}
                    }
                }
            }}
        }
    }
}
private const val MARKET="market"
private const val NEWS="news"

@Composable private fun BitcoinCard(model:CryptoViewModel,range:CryptoRange,onRange:(CryptoRange)->Unit)=CryptoGroup {
    val quote=model.quotes?.get("BTC")
    val feed=model.history[range]
    val prices=feed?.value
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        CoinLogo("BTC",30.dp)
        AksaraText("Bitcoin",Modifier.weight(1f),size=16f,line=20f,weight=650)
        quote?.myr?.let{AksaraText(ringgit(it),size=13f,line=17f,weight=600,tabularNums=true)}
    }
    Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        AksaraText(quote?.let{dollars(it.usd)}?:"—",size=36f,line=42f,weight=650,tabularNums=true,maxLines=1,softWrap=false)
        val change=if(range==CryptoRange.DAY)quote?.change24h else prices?.let(::changeOver)
        if(change!=null)CryptoChangeText(change,Modifier.padding(bottom=6.dp),size=13f)
    }
    if(model.quotes?.isEmpty()==true)AksaraText(uiLabel("Prices are unavailable right now.","Harga tidak tersedia sekarang."),size=11.5f,line=16f,color=muted)
    model.staleSince?.let{AksaraText(uiLabel("Prices from ","Harga pada ")+moment(it,CryptoRange.WEEK,shownLocale()),size=11f,line=15f,color=AksaraSemanticColour.warning)}
    if(prices!=null)PriceChart(prices,range)
    else Box(Modifier.fillMaxWidth().height(CHART_HEIGHT+24.dp),contentAlignment=Alignment.Center) {
        AksaraText(if(feed==null)uiLabel("Loading the chart…","Memuatkan graf…") else uiLabel("Price history is unavailable right now.","Sejarah harga tidak tersedia sekarang."),size=11.5f,line=16f,color=muted)
    }
    AksaraGlobalSelector(CryptoRange.entries.map{it.label},range.label){label->onRange(CryptoRange.entries.first{it.label==label})}
}

private val CHART_HEIGHT=120.dp
@Composable private fun shownLocale():Locale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else Locale.forLanguageTag("ms-MY")
private fun moment(at:Long,range:CryptoRange,locale:Locale):String=Instant.ofEpochMilli(at).atZone(malaysia).format(DateTimeFormatter.ofPattern(
    when(range){CryptoRange.DAY->"HH:mm";CryptoRange.WEEK->"d MMM, HH:mm";else->"d MMM yyyy"},locale))

/** Only samples the source sent. A touch or a sideways drag reads one of them; a vertical one still scrolls the page. */
@Composable private fun PriceChart(prices:List<CryptoPrice>,range:CryptoRange) {
    var chosen by remember(prices){mutableStateOf<Int?>(null)}
    val low=remember(prices){prices.minOf{it.usd}};val high=remember(prices){prices.maxOf{it.usd}}
    val ink=AksaraUnifiedGlass.primary
    val lowest=uiLabel("Low ","Rendah ")+dollars(low);val highest=uiLabel("High ","Tinggi ")+dollars(high)
    val locale=shownLocale()
    val described="Bitcoin, ${range.label}. $lowest. $highest."
    Canvas(Modifier.fillMaxWidth().height(CHART_HEIGHT).semantics{
        contentDescription=described
        chosen?.let{stateDescription=moment(prices[it].at,range,locale)+", "+dollars(prices[it].usd)}
        progressBarRangeInfo=ProgressBarRangeInfo((chosen?:prices.lastIndex).toFloat(),0f..prices.lastIndex.toFloat(),(prices.lastIndex-1).coerceAtLeast(0))
        setProgress{target->chosen=target.roundToInt().coerceIn(0,prices.lastIndex);true}
    }.pointerInput(prices){
        fun at(x:Float)=(x/size.width.coerceAtLeast(1)*prices.lastIndex).roundToInt().coerceIn(0,prices.lastIndex)
        awaitEachGesture{
            val down=awaitFirstDown()
            val drag=awaitHorizontalTouchSlopOrCancellation(down.id){change,_->change.consume();chosen=at(change.position.x)}
            if(drag!=null)horizontalDrag(drag.id){change->change.consume();chosen=at(change.position.x)}
            else if(currentEvent.changes.none{it.pressed})chosen=at(down.position.x)
        }
    }) {
        val inset=4.dp.toPx();val span=(high-low).coerceAtLeast(0.000001)
        fun point(index:Int)=Offset(size.width*index/prices.lastIndex,inset+(size.height-2*inset)*(1f-((prices[index].usd-low)/span).toFloat()))
        val line=Path().apply{prices.indices.forEach{index->val p=point(index);if(index==0)moveTo(p.x,p.y) else lineTo(p.x,p.y)}}
        val area=Path().apply{addPath(line);lineTo(size.width,size.height);lineTo(0f,size.height);close()}
        drawPath(area,Brush.verticalGradient(listOf(ink.copy(alpha=.22f),Color.Transparent)))
        drawPath(line,ink,style=Stroke(2.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
        chosen?.let{val p=point(it);drawLine(ink.copy(alpha=.45f),Offset(p.x,0f),Offset(p.x,size.height),1.dp.toPx());drawCircle(ink,4.dp.toPx(),p)}
    }
    val read=chosen?.let(prices::get)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        AksaraText(read?.let{moment(it.at,range,locale)}?:lowest,size=11f,line=15f,weight=600,color=muted,tabularNums=true)
        AksaraText(read?.let{dollars(it.usd)}?:highest,size=11f,line=15f,weight=600,color=if(read==null)muted else ink,tabularNums=true)
    }
}

@Composable private fun MarketCard(quotes:Map<String,TodayMarketQuote>?,onOpen:()->Unit) {
    val label=uiLabel("Market","Pasaran")
    CryptoGroup(Modifier.aksaraBouncyClick(onClick=onOpen).semantics{contentDescription=label}.testTag("crypto-market-card")) {
        GroupTitle(label)
        TodayShariahReference.listed.filter{it.symbol in FIRST}.sortedBy{FIRST.indexOf(it.symbol)}.forEach{CoinRow(it,quotes,null)}
    }
}
private val FIRST=listOf("ETH","SOL","XRP")

/** Every coin, each with its own status: only one on the list of the Securities Commission is called compliant. */
@Composable private fun AllCoins(quotes:Map<String,TodayMarketQuote>?)=CryptoGroup {
    val compliant=uiLabel("Shariah-compliant","Patuh Syariah")
    val unverified=uiLabel("Not verified","Belum disahkan")
    TodayShariahReference.listed.forEach{CoinRow(it,quotes,compliant)}
    TodayShariahReference.unverified.forEach{CoinRow(it,quotes,unverified)}
}

@Composable private fun CoinRow(coin:TodayShariahCoin,quotes:Map<String,TodayMarketQuote>?,status:String?) {
    val quote=quotes?.get(coin.symbol)
    Row(Modifier.fillMaxWidth().heightIn(min=40.dp).semantics(mergeDescendants=true){},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        CoinLogo(coin.symbol,26.dp)
        Column(Modifier.weight(1f)) {
            AksaraText(coin.name,size=14f,line=18f,weight=650,maxLines=1,overflow=TextOverflow.Ellipsis)
            // The old token has no market price; the price of POL is never shown under its name.
            val symbol=if(coin.symbol=="MATIC")uiLabel("MATIC, now POL","MATIC, kini POL") else coin.symbol
            AksaraText(listOfNotNull(symbol,status).joinToString(" · "),size=11f,line=14f,weight=600,color=muted)
        }
        Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(2.dp)) {
            AksaraText(quote?.let{dollars(it.usd)}?:"—",size=14f,line=18f,weight=650,tabularNums=true)
            quote?.change24h?.let{CryptoChangeText(it)}
        }
    }
}

@Composable private fun NewsCard(model:CryptoViewModel,now:Instant,onOpen:()->Unit) {
    val label=uiLabel("News","Berita")
    val news=model.news
    CryptoGroup((if(news==null)Modifier else Modifier.aksaraBouncyClick(onClick=onOpen).semantics{contentDescription=label}).testTag("crypto-news-card")) {
        GroupTitle(label)
        if(news==null)NoNews(model) else news.take(4).forEach{Headline(it,now)}
    }
}

@Composable private fun AllNews(model:CryptoViewModel,now:Instant)=CryptoGroup {
    val context=LocalContext.current
    val news=model.news
    if(news==null)NoNews(model) else news.forEach{headline->
        Headline(headline,now,Modifier.aksaraBouncyClick{runCatching{openInBrowser(context,headline.link)}})
    }
}

@Composable private fun NoNews(model:CryptoViewModel) =
    AksaraText(if(model.newsAsked)uiLabel("News is unavailable right now.","Berita tidak tersedia sekarang.") else uiLabel("Loading news…","Memuatkan berita…"),size=11.5f,line=16f,color=muted)

@Composable private fun Headline(headline:CryptoHeadline,now:Instant,modifier:Modifier=Modifier) {
    Column(Modifier.fillMaxWidth().then(modifier).padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
        AksaraText(headline.title,size=14f,line=19f,weight=650,maxLines=2,overflow=TextOverflow.Ellipsis)
        AksaraText(CryptoNews.SOURCE+" · "+headlineAge(headline.at,now),size=11f,line=15f,weight=600,color=muted)
    }
}
