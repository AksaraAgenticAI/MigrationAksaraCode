package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.library.EditorialHeader

/** A refresh that was asked for, on whichever page: the Dynamic Island says so while it runs, and briefly when it failed. */
internal object PageRefresh {
    const val MODULE="page.refresh"
    private val refreshes=Refreshes({NativeRuntimeBus.publish(MODULE,it)}){NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.REFRESH_FAILED)}
    /** Reads everything that was asked for at the same time; each says whether it came back new. */
    suspend fun run(vararg reads:suspend()->Boolean)=refreshes.run(*reads)
}
/** Running until the last read of the last refresh is over, and failed when any part of one was not new. */
internal class Refreshes(private val status:(String)->Unit,private val failed:()->Unit) {
    private val running=AtomicInteger()
    suspend fun run(vararg reads:suspend()->Boolean) {
        if(running.incrementAndGet()==1)status("running")
        val fresh=try { coroutineScope{reads.map{read->async{read()}}.awaitAll()}.all{it} } finally { if(running.decrementAndGet()==0)status("ok") }
        if(!fresh)failed()
    }
}

/** The scrolling part of a page under its header: it dissolves behind the header, and a pull at the top refreshes it. */
@Composable internal fun ColumnScope.RefreshScroll(
    scroll:ScrollState,enabled:Boolean,onRefresh:()->Unit,above:Dp,below:Dp,bottom:Dp,spacing:Dp,
    padding:Dp=0.dp,bars:Boolean=true,content:@Composable ColumnScope.()->Unit
) {
    val room=remember{EdgeRoom()}
    val inScreen=rememberScrollEdge(room,above,below,topSoft=14.dp,dissolve=DISSOLVE,bottomDissolve=58.dp)
    val density=androidx.compose.ui.platform.LocalDensity.current
    // Inside a card the content ends at the card, not at the edge of the screen.
    val edge=if(bars)inScreen else with(density){ScrollEdge(room.above.toDp()+above,room.below.toDp()+below,14.dp,26.dp,DISSOLVE)}
    val beyond=remember(scroll){scroll.beyond()}
    val pull=rememberPullRefresh(enabled,onRefresh)
    Box(Modifier.weight(1f,fill=false).fillMaxWidth().edgeRoom(room)) {
        Column(Modifier.reachOut(edge.top,edge.bottom).fillMaxWidth().pullToRefresh(pull,enabled,onRefresh).scrollEdge(edge,beyond)
            .testTag("page-scroll").verticalScroll(scroll).then(pull.moved).padding(start=padding,end=padding,top=edge.top,bottom=edge.bottom+bottom),
            verticalArrangement=Arrangement.spacedBy(spacing),content=content)
    }
}
/** The title of a page has no glass of its own, so what passes behind it is gone before it reaches the words and the arrow. */
private val DISSOLVE=30.dp

/** One open page over the wallpaper, inside [AksaraGlassModal]: its header, and groups that scroll under it. */
@Composable internal fun RefreshPage(title:String,onBack:()->Unit,scroll:ScrollState,enabled:Boolean,onRefresh:()->Unit,
    closeModal:Boolean=true,content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal=6.dp)) {
        EditorialHeader(title,onBack,closeModal=closeModal,ink=AksaraThemeState.foreground)
        val island=LocalWorkspaceIslandHeight.current
        RefreshScroll(scroll,enabled,onRefresh,above=if(island>0.dp)island+4.dp else 0.dp,below=AksaraOpenPageEnd,bottom=12.dp,
            spacing=AksaraSpacing.pageGroupGap,content=content)
    }
}
