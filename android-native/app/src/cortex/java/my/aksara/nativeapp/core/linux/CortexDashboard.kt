package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.dashboard.*

/** The Explore Cortex cards in display order. A route is the workspace dialog the card opens. Keyboard is in Settings too. */
internal val cortexHubModules=listOf(
    DashboardModule("cortex-ssh","SSH","Remote Access","ssh",route="SSH",artwork=R.drawable.dashboard_ssh),
    DashboardModule("cortex-github","GitHub","Repositories","github",route="GitHub",artwork=R.drawable.dashboard_github),
    DashboardModule("cortex-packages","Packages","Tools & Software","package",route="Packages",artwork=R.drawable.dashboard_packages),
    DashboardModule("cortex-doctor","Doctor","Runtime Health","diagnostics",route="Doctor",artwork=R.drawable.dashboard_doctor),
    DashboardModule("cortex-keyboard","Keyboard","Extra Keys","keyboard",route="Settings:Keyboard",artwork=R.drawable.dashboard_keyboard),
    DashboardModule("cortex-storage","Storage","Space & Cleanup","storage",route="Storage",artwork=R.drawable.dashboard_storage)
)
/** Between the cards and the tutorials, as Main Chat's reading rows are: label, logo and the Settings page it opens. */
internal val cortexHubShortcuts=listOf(
    Triple("Ubuntu",R.drawable.dashboard_ubuntu,"Settings:Ubuntu"),
    Triple("OpenCode",R.drawable.dashboard_opencode,"Settings:OpenCode")
)
internal fun isCortexHubPage(dialog:String)=
    dialog=="Tutorial Library"||cortexHubModules.any{it.route==dialog}||cortexHubShortcuts.any{it.third==dialog}

/** The Dashboard of the Cortex workspace: the Hub where Main Chat has its apps, tutorials where it has its chats. */
@Composable internal fun CortexDashboard(scroll:LazyGridState,onClose:()->Unit,onOpen:(String)->Unit,onTutorials:(String)->Unit) {
    val context=LocalContext.current
    val english=uiLabel("en","ms")=="en"
    val subjects by produceState(emptyList<String>(),context,english){
        value=withContext(Dispatchers.IO){cortexTutorialCatalogue(context,english).map{it.category}.distinct()}
    }
    DashboardFrame(active=true,onClose=onClose) { columns,_->
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val fit=dashboardTitleFit(cortexHubModules,maxWidth,columns)
            val heights=dashboardCardHeights(cortexHubModules,maxWidth,columns,fit)
            val fullRow:LazyGridItemSpanScope.()->GridItemSpan={GridItemSpan(maxLineSpan)}
            LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize().testTag("cortex-dashboard-grid"),state=scroll,
                contentPadding=PaddingValues(start=DashboardLayout.PADDING.dp,end=DashboardLayout.PADDING.dp,top=14.dp,bottom=12.dp),
                horizontalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp),verticalArrangement=Arrangement.spacedBy(DashboardLayout.GAP.dp)) {
                item("heading",span=fullRow){DashboardHeading("Explore Cortex")}
                itemsIndexed(cortexHubModules,key={_,it->it.id},contentType={_,_->"module"}){index,module->
                    DashboardCard(module,heights[index],fit){module.route?.let(onOpen)}
                }
                item("shortcuts",span=fullRow){
                    Column(Modifier.fillMaxWidth().padding(top=6.dp)) {
                        cortexHubShortcuts.forEach{(label,artwork,page)->DashboardShortcut(label,artwork){onOpen(page)}}
                        DashboardDivider(Modifier.padding(top=6.dp))
                    }
                }
                item("tutorials",span=fullRow){
                    Column(Modifier.fillMaxWidth()) {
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
        DashboardDivider(Modifier.padding(horizontal=DashboardLayout.PADDING.dp))
        AksaraButton(uiLabel("Search Tutorials","Cari Tutorial"),{onTutorials("")},
            Modifier.fillMaxWidth().padding(horizontal=DashboardLayout.PADDING.dp,vertical=10.dp).testTag("cortex-dashboard-search"),
            icon="search",height=46.dp,size=13f,radius=999.dp,contentColor=AksaraUnifiedGlass.primary)
    }
}
