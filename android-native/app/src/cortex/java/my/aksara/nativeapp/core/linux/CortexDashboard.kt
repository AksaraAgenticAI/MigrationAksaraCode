package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.dashboard.*

/** The Explore Cortex cards in display order. A route is the workspace dialog the card opens. A
 * "Settings:" route is a page of Cortex Settings, which keeps its own entry. */
internal val cortexDestinations=listOf(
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
 * The Cortex Dashboard is a documentation index; app launch cards live in Explore.
 * [onTutorials] receives a subject, or the id of one tutorial; [search] is null while the search pill rests.
 */
@Composable internal fun CortexDashboard(scroll:LazyGridState,search:String?,onSearch:(String?)->Unit,onClose:()->Unit,onOpen:(String)->Unit,onTutorials:(String)->Unit) {
    val english=uiLabel("en","ms")=="en"
    DashboardFrame(active=true,onClose=onClose) { columns,_->
        DashboardSearchPill(uiLabel("Search Tutorials","Cari Tutorial"),search,onSearch,"cortex-dashboard-search",
            Modifier.padding(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=12.dp,bottom=4.dp))
        val query=search.orEmpty()
        if(query.isNotBlank())TutorialResults(query,english,onTutorials)
        else DashboardScroll { edge->
            val beyond=remember(scroll){scroll.beyond()}
            val fullRow:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
            LazyVerticalGrid(GridCells.Fixed(columns),Modifier.reachOut(edge.top,edge.bottom).fillMaxSize().scrollEdge(edge,beyond).testTag("cortex-dashboard-grid"),state=scroll,
                contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=edge.top+14.dp,bottom=edge.bottom+12.dp),
                horizontalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                CortexTutorials.index.forEach{group->
                    item("tutorial-group-"+group.heading.en,span=fullRow){
                        TutorialIndexHeading(group.heading.text(english))
                    }
                    items(group.links,key={"tutorial-subject-"+it.subject.en},span={GridItemSpan(maxLineSpan)},contentType={"tutorial"}){link->
                        TutorialIndexRow(link.label.text(english),Modifier.testTag("tutorial-subject-"+link.subject.en)){
                            onTutorials(link.subject.text(english))
                        }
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
        verticalArrangement=Arrangement.spacedBy(2.dp)) {
        matches.groupBy{it.category}.forEach{(subject,lessons)->
            item("tutorial-search-group-"+subject.en){TutorialIndexHeading(subject.text(english))}
            items(lessons,key={it.id}){CortexTutorialRow(it,english){onTutorials(it.id)}}
        }
        if(matches.isEmpty())item("none"){AksaraText(uiLabel("No matching tutorials.","Tiada tutorial sepadan."),Modifier.padding(4.dp),size=12f,color=AksaraUnifiedGlass.secondary)}
    }}
}
