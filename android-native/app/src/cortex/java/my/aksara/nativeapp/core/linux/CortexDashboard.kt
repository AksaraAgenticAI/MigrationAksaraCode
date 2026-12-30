package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.dashboard.*

/** The Explore Cortex cards in display order. A route is the workspace dialog the card opens. A
 * "Settings:" route is a page of Cortex Settings, which keeps its own entry. */
private val cortexDestinations=listOf(
    DashboardModule("cortex-ubuntu","Ubuntu","Native ELF Loader","terminal",route="Settings:Ubuntu",artwork=R.drawable.dashboard_ubuntu),
    DashboardModule("cortex-opencode","OpenCode","Coding Agent","code",route="Settings:OpenCode",artwork=R.drawable.dashboard_opencode),
    DashboardModule("cortex-github","GitHub","Repositories","github",route="GitHub",artwork=R.drawable.dashboard_github),
    DashboardModule("cortex-projects","Projects","Code & Changes","cortex-folder",route="Projects",artwork=R.drawable.dashboard_projects),
    DashboardModule("cortex-ssh","SSH","Remote Access","ssh",route="SSH",artwork=R.drawable.dashboard_ssh),
    DashboardModule("cortex-keyboard","Keyboard","Extra Keys","keyboard",route="Settings:Keyboard",artwork=R.drawable.dashboard_keyboard),
    DashboardModule("cortex-doctor","Doctor","Runtime Health","diagnostics",route="Doctor",artwork=R.drawable.dashboard_doctor),
    DashboardModule("cortex-backup","Backup","Save & Restore","archive",route="Backup",artwork=R.drawable.dashboard_backup),
    DashboardModule("cortex-packages","Packages","Tools & Software","package",route="Packages",artwork=R.drawable.dashboard_packages),
    DashboardModule("cortex-storage","Storage","Space & Cleanup","storage",route="Storage",artwork=R.drawable.dashboard_storage)
)
internal val cortexHubModules=cortexDestinations.distinctBy{it.category}
internal fun isCortexHubPage(dialog:String)=
    dialog=="Tutorial Library"||cortexDestinations.any{it.route==dialog}

/**
 * The Dashboard of the Cortex workspace: the Hub where Main Chat has its apps, tutorials where it has its chats.
 * [onTutorials] receives a subject, or the id of one tutorial; [search] is null while the search pill rests.
 */
@Composable internal fun CortexDashboard(scroll:LazyGridState,search:String?,onSearch:(String?)->Unit,onClose:()->Unit,onOpen:(String)->Unit,onTutorials:(String)->Unit) {
    val english=uiLabel("en","ms")=="en"
    val subjects=remember(english){CortexTutorials.all.map{it.category.text(english)}.distinct()}
    var category by remember{mutableStateOf<String?>(null)}
    DashboardFrame(active=true,onClose=onClose,dialogOpen=category!=null,dialog={
        category?.let { title->
            ExploreMenu(title,cortexDestinations,{category=null}){module->module.route?.let(onOpen)}
        }
    }) { columns,_->
        DashboardSearchPill(uiLabel("Search Tutorials","Cari Tutorial"),search,onSearch,"cortex-dashboard-search",
            Modifier.padding(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=12.dp,bottom=4.dp))
        val query=search.orEmpty()
        if(query.isNotBlank())TutorialResults(query,english,onTutorials)
        else DashboardScroll { edge->
            val beyond=remember(scroll){scroll.beyond()}
            val fit=dashboardTitleFit(cortexHubModules,maxWidth,columns)
            val heights=dashboardCardHeights(cortexHubModules,maxWidth,columns,fit)
            val fullRow:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
            LazyVerticalGrid(GridCells.Fixed(columns),Modifier.reachOut(edge.top,edge.bottom).fillMaxSize().scrollEdge(edge,beyond).testTag("cortex-dashboard-grid"),state=scroll,
                contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=edge.top+14.dp,bottom=edge.bottom+12.dp),
                horizontalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp),verticalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp)) {
                item("heading",span=fullRow){DashboardHeading("Explore Cortex")}
                itemsIndexed(cortexHubModules,key={_,it->it.id},contentType={_,_->"module"}){index,module->
                    DashboardCard(module,heights[index],fit){category=module.category}
                }
                item("tutorials",span=fullRow){
                    Column(Modifier.fillMaxWidth()) {
                        DashboardDivider(Modifier.padding(top=6.dp))
                        DashboardSection("Tutorial")
                    }
                }
                items(subjects,key={"tutorial-"+it},span={GridItemSpan(maxLineSpan)},contentType={"tutorial"}){subject->
                    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).aksaraBouncyClick{onTutorials(subject)}.padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        AksaraText(subject,Modifier.weight(1f),size=13.5f,line=18f,weight=500,color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable private fun ColumnScope.TutorialResults(query:String,english:Boolean,onTutorials:(String)->Unit) {
    val matches=remember(query,english){CortexTutorials.search(query,english)}
    val list=rememberLazyListState()
    val beyond=remember(list){list.beyond()}
    DashboardScroll{edge->LazyColumn(Modifier.reachOut(edge.top,edge.bottom).fillMaxSize().scrollEdge(edge,beyond).testTag("tutorial-search-results"),list,contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=edge.top+8.dp,bottom=edge.bottom+12.dp),
        verticalArrangement=Arrangement.spacedBy(7.dp)) {
        items(matches,key={it.id}){CortexTutorialRow(it,english){onTutorials(it.id)}}
        if(matches.isEmpty())item("none"){AksaraText(uiLabel("No matching tutorials.","Tiada tutorial sepadan."),Modifier.padding(4.dp),size=12f,color=AksaraUnifiedGlass.secondary)}
    }}
}
