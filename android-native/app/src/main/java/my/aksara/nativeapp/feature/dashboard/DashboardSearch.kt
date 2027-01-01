package my.aksara.nativeapp.feature.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.SessionMarks
import my.aksara.nativeapp.feature.chat.*

/**
 * The search pill in a Dashboard's fixed controls. [query] is null while it rests with its label in the
 * requested resting position; a tap moves the label to the left and the keyboard opens. The button at its right or Back restores the cards.
 */
@Composable internal fun DashboardSearchPill(label:String,query:String?,onQuery:(String?)->Unit,tag:String,modifier:Modifier=Modifier,height:Dp=46.dp,restingCentered:Boolean=true) {
    val open=query!=null
    val focus=remember{FocusRequester()}
    val focusManager=LocalFocusManager.current
    val moved by animateFloatAsState(if(open)1f else 0f,if(aksaraMotionAllowed())spring(dampingRatio=.9f,stiffness=520f) else snap(),label="search label")
    var labelWidth by remember{mutableIntStateOf(0)}
    BackHandler(enabled=open&&LocalFluidPage.current?.live!=false){onQuery(null)}
    // A page restored with a finished search does not call the keyboard again.
    LaunchedEffect(open){if(open&&query.isNullOrEmpty())focus.requestFocus()}
    val shape=RoundedCornerShape(999.dp)
    val ink=AksaraUnifiedGlass.primary
    AksaraGlassSurface(modifier.fillMaxWidth().height(height).clip(shape)
        .then(if(open)Modifier else Modifier.aksaraBouncyClick{onQuery("")}).testTag(tag),
        radius=999.dp,blur=AksaraGlassTokens.capsuleBlur,border=Color.Transparent,shape=shape,dashboardControlSurface=true) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=14.dp)) {
            val middle=if(restingCentered)((constraints.maxWidth-labelWidth)/2).coerceAtLeast(0) else 0
            Row(Modifier.align(Alignment.CenterStart).offset{IntOffset((middle*(1f-moved)).roundToInt(),0)}.onSizeChanged{labelWidth=it.width},
                horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                AksaraIcon("search",Modifier.size(16.dp),ink)
                AksaraText(if(query.isNullOrEmpty())label else "",size=13f,line=18.2f,weight=500,color=if(open)AksaraUnifiedGlass.secondary else ink,maxLines=1,softWrap=false)
            }
            if(open)Row(Modifier.fillMaxSize().padding(start=22.dp),verticalAlignment=Alignment.CenterVertically) {
                BasicTextField(query.orEmpty(),{onQuery(it.take(ChatSearch.MAX_QUERY))},Modifier.weight(1f).focusRequester(focus).testTag("$tag-field").semantics{contentDescription=label},
                    singleLine=true,textStyle=aksaraResolvedTextStyle(13f,18.2f,500,ink),cursorBrush=SolidColor(ink),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),keyboardActions=KeyboardActions(onSearch={focusManager.clearFocus()}))
                val close=uiLabel("Close search","Tutup carian")
                Box(Modifier.size(34.dp).aksaraBouncyClick{focusManager.clearFocus();onQuery(null)}.testTag("$tag-close").semantics{contentDescription=close},contentAlignment=Alignment.Center) {
                    AksaraIcon("close",Modifier.size(14.dp),ink)
                }
            }
        }
    }
}

/** Results of [query] in the place of the cards. [meaning] returns the hashes of the nearest questions, best first. */
@Composable internal fun ColumnScope.ChatSearchResults(
    query:String,sessions:List<ArchivedConversation>,marks:SessionMarks,enabled:Boolean,
    meaning:suspend(String)->List<String>,onOpen:(ChatSearchHit)->Unit
) {
    var exact by remember{mutableStateOf<List<ChatSearchHit>?>(null)}
    var similar by remember{mutableStateOf(emptyList<ChatSearchHit>())}
    // The words are searched first and the meaning after them: only then is it known that there is nothing.
    var finished by remember{mutableStateOf(false)}
    val searchMeaning by rememberUpdatedState(meaning)
    LaunchedEffect(query,sessions,marks) {
        finished=false
        delay(120)
        val found=withContext(Dispatchers.Default){ChatSearch.exact(sessions,marks,query){ensureActive()}}
        exact=found
        similar=similar.filterNot{old->found.any{it.session.startId==old.session.startId}}
        if(query.trim().length<ChatSearch.MIN_MEANING){similar=emptyList();finished=true;return@LaunchedEffect}
        delay(330)
        val sources=searchMeaning(query.trim())
        similar=withContext(Dispatchers.Default){ChatSearch.similar(sessions,marks,sources,found.mapTo(mutableSetOf()){it.session.startId})}
        finished=true
    }
    val scroll=rememberLazyListState()
    val focusManager=LocalFocusManager.current
    LaunchedEffect(scroll){snapshotFlow{scroll.isScrollInProgress}.collect{if(it)focusManager.clearFocus()}}
    val beyond=remember(scroll){scroll.beyond()}
    DashboardScroll{edge->LazyColumn(Modifier.reachOut(edge.top,edge.bottom).fillMaxSize().scrollEdge(edge,beyond).testTag("chat-search-results"),scroll,
        contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=edge.top+4.dp,bottom=edge.bottom+12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
        val hits=exact
        if(!hits.isNullOrEmpty()) {
            item("exact"){DashboardSection(uiLabel("Exact","Tepat"))}
            items(hits,key={"exact-"+it.session.startId}){ChatSearchRow(it,enabled){onOpen(it)}}
        }
        if(similar.isNotEmpty()) {
            item("similar"){DashboardSection(uiLabel("Similar meaning","Sama maksud"))}
            items(similar,key={"similar-"+it.session.startId}){ChatSearchRow(it,enabled){onOpen(it)}}
        }
        if(finished&&hits.isNullOrEmpty()&&similar.isEmpty())item("none") {
            AksaraText(uiLabel("No matching messages.","Tiada mesej yang sepadan."),Modifier.padding(horizontal=4.dp,vertical=12.dp),size=12f,color=AksaraUnifiedGlass.secondary)
        }
    }}
}

@Composable private fun ChatSearchRow(hit:ChatSearchHit,enabled:Boolean,onOpen:()->Unit) {
    val accent=uiAccent()
    val shown=hit.target
    val day=remember(shown?.at){shown?.let{DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it.at))}.orEmpty()}
    val who=if(hit.messages.isEmpty())"" else if(shown?.role=="user")uiLabel("Me","Aku") else "Aksara"
    val count=if(hit.messages.size>1)uiLabel("${hit.messages.size} matches","${hit.messages.size} padanan") else ""
    // The same soft row as a tutorial that was found.
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=enabled,onClick=onOpen).testTag("chat-search-hit"),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
    Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=11.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
        AksaraText(hit.title,size=13.5f,line=18f,weight=600,color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(hit.excerpt.isNotEmpty()&&hit.excerpt!=hit.title) {
            val text=remember(hit.excerpt,hit.marked,accent){buildAnnotatedString{
                append(hit.excerpt)
                hit.marked?.let{addStyle(SpanStyle(color=accent,fontWeight=FontWeight(700),textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline),it.first,it.last+1)}
            }}
            BasicText(text,style=aksaraResolvedTextStyle(12f,16.5f,500,AksaraUnifiedGlass.secondary),maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        AksaraText(listOf(who,count,day).filter{it.isNotEmpty()}.joinToString(" · "),size=10.5f,line=14f,weight=500,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
    }
}
