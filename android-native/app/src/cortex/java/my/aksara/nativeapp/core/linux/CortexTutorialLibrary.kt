package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** The tutorials of one subject, or the one tutorial that [initial] names. [onOpen] opens the place a tutorial is about. */
@Composable
internal fun CortexTutorialLibrary(initial:String="",onOpen:(CortexTutorialPlace)->Unit) {
    val english=uiLabel("en","ms")=="en"
    val direct=remember(initial){CortexTutorials.find(initial)}
    var query by rememberSaveable(initial) { mutableStateOf("") }
    var selected by rememberSaveable(initial) { mutableStateOf(direct?.id) }
    val matches=remember(query,english,initial){
        CortexTutorials.search(query,english).filter{query.isNotBlank()||direct!=null||initial.isEmpty()||it.category.text(english)==initial}
    }
    val tutorial=selected?.let(CortexTutorials::find)
    // Back leaves the tutorial first when it was chosen in this list.
    androidx.activity.compose.BackHandler(enabled=tutorial!=null&&direct==null){selected=null}
    if(tutorial!=null)CortexTutorialPage(tutorial,english,onOpen)
    else Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        CortexSearchField(query,{query=it})
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            items(matches,key={it.id}){CortexTutorialRow(it,english){selected=it.id}}
            if(matches.isEmpty()) item { AksaraText(uiLabel("No matching tutorials.","Tiada tutorial sepadan."),Modifier.padding(12.dp),size=12f,color=AksaraUnifiedGlass.secondary) }
        }
    }
}

@Composable
internal fun CortexTutorialRow(tutorial:CortexTutorial,english:Boolean,onClick:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick).testTag("tutorial-"+tutorial.id),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            AksaraText(tutorial.category.text(english),size=10.5f,line=14f,weight=600,color=uiTextColor(AksaraUnifiedGlass.primary))
            AksaraText(tutorial.title.text(english),size=13.5f,line=18f,weight=600,color=AksaraUnifiedGlass.primary)
            AksaraText(tutorial.introduction.text(english),size=11.5f,line=16f,weight=500,color=AksaraUnifiedGlass.secondary,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CortexTutorialPage(tutorial:CortexTutorial,english:Boolean,onOpen:(CortexTutorialPlace)->Unit) {
    val context=LocalContext.current
    var copied by remember(tutorial.id) { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        AksaraText(tutorial.title.text(english),size=16f,line=21f,weight=600,color=AksaraUnifiedGlass.primary)
        AksaraText(tutorial.introduction.text(english),size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            items(tutorial.steps.size) { index ->
                val step=tutorial.steps[index]
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        AksaraText("${index+1}. "+step.text.text(english),size=12.5f,line=18f,weight=550,color=AksaraUnifiedGlass.primary)
                        if(step.command.isNotBlank()) {
                            AksaraText(step.command,size=11.5f,line=17f,family=FluidityTypography.mono,color=AksaraUnifiedGlass.primary)
                            AksaraButton(if(copied==index)uiLabel("Copied","Disalin") else uiLabel("Copy command","Salin arahan"),
                                {CortexClipboardHistory.copy(context,tutorial.title.text(english),step.command,persist=true);copied=index},icon="copy",height=36.dp,size=11.5f)
                        }
                    }
                }
            }
            item("trouble") {
                Column(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    AksaraText(uiLabel("If it fails","Kalau gagal"),size=12f,line=16f,weight=600,color=uiTextColor(AksaraUnifiedGlass.primary))
                    AksaraText(tutorial.trouble.text(english),size=12f,line=17f,color=AksaraUnifiedGlass.primary)
                }
            }
        }
        AksaraButton(uiLabel("Open ","Buka ")+tutorial.place.label,{onOpen(tutorial.place)},Modifier.fillMaxWidth().testTag("tutorial-open"),height=44.dp,size=13f,radius=999.dp)
    }
}
