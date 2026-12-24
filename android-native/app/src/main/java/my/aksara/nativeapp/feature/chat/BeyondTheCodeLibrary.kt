package my.aksara.nativeapp.feature.chat

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.library.*

/** The story of Aksara as one short book: a contents page, then chapters read straight through. Nothing here sends a chat turn. */
@Composable internal fun BeyondTheCodeLibrary(onClose:()->Unit){
    val context=LocalContext.current.applicationContext
    var open by rememberSaveable{mutableIntStateOf(-1)}
    val chapters by produceState<List<JourneyChapter>?>(null,context){
        value=try{withContext(Dispatchers.IO){loadJourneyChapters(context)}}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    val contents=rememberSaveable(saver=LazyGridState.Saver){LazyGridState()}
    val chapter=chapters?.getOrNull(open)
    fun back(){if(chapter!=null)open=-1 else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent,expanded=true){
        BackHandler(enabled=chapter!=null){back()}
        Column(Modifier.fillMaxSize()){
            EditorialHeader("Beyond the Code",{back()},Modifier.padding(horizontal=8.dp),closeModal=chapter==null)
            if(chapter!=null)key(open){JourneyReader(chapters.orEmpty(),open){open=it}}
            else JourneyContents(chapters,contents){open=it}
        }
    }
}

@Composable private fun JourneyContents(chapters:List<JourneyChapter>?,state:LazyGridState,onOpen:(Int)->Unit){
    BoxWithConstraints(Modifier.fillMaxSize()){
        val hero=editorialHeroHeight(maxWidth.value,maxHeight.value)
        LazyVerticalGrid(GridCells.Fixed(readingColumns(maxWidth.value)),Modifier.fillMaxSize(),state=state,contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            item(key="hero",span={GridItemSpan(maxLineSpan)}){JourneyHero(chapters.orEmpty().size,Modifier.height(hero.dp))}
            chapters.orEmpty().withIndex().groupBy{it.value.part}.forEach{(part,rows)->
                item(key="part-$part",span={GridItemSpan(maxLineSpan)}){EditorialSection(part,Modifier.padding(top=10.dp))}
                items(rows,key={it.index}){(index,chapter)->
                    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick{onOpen(index)},radius=18.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                            AksaraText((index+1).toString(),Modifier.widthIn(min=30.dp),size=13f,line=20f,weight=600,color=AksaraUnifiedGlass.secondary)
                            AksaraText(chapter.title,Modifier.weight(1f),size=15f,line=20f,weight=600,color=AksaraUnifiedGlass.primary)
                        }
                    }
                }
            }
            if(chapters==null||chapters.isEmpty())item(key="status",span={GridItemSpan(maxLineSpan)}){
                AksaraText(if(chapters==null)uiLabel("Loading…","Memuatkan…") else uiLabel("Content unavailable","Kandungan tidak tersedia"),size=13f,color=AksaraUnifiedGlass.secondary)
            }
        }
    }
}

@Composable private fun JourneyHero(count:Int,modifier:Modifier){
    val resources=LocalContext.current.resources
    val shore by produceState<ImageBitmap?>(null,resources){
        value=withContext(Dispatchers.IO){runCatching{BitmapFactory.decodeResource(resources,R.drawable.the_art_of_returning)?.asImageBitmap()}.getOrNull()}
    }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xFF24484C))){
        shore?.let{Image(it,null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)}
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(.25f to Color.Transparent,1f to Color.Black.copy(alpha=.62f))))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
            AksaraText(uiLabel("The story behind AKSARA","Kisah di sebalik AKSARA"),size=21f,line=27f,weight=650,color=Color(0xFFF7F0E6))
            if(count>0)AksaraText(uiLabel("A small book in $count chapters","Sebuah buku kecil, $count bab"),size=13f,line=18f,color=Color(0xFFF7F0E6).copy(alpha=.88f))
        }
    }
}

@Composable private fun JourneyReader(chapters:List<JourneyChapter>,index:Int,onOpen:(Int)->Unit){
    val chapter=chapters[index]
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=20.dp,end=20.dp,bottom=24.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Column(Modifier.widthIn(max=640.dp).fillMaxWidth()){
            EditorialProgress((index+1f)/chapters.size)
            AksaraText(chapter.part,Modifier.padding(top=22.dp),size=13f,line=18f,weight=600,color=AksaraUnifiedGlass.secondary)
            AksaraText(chapter.title,Modifier.padding(top=3.dp,bottom=16.dp).semantics{heading()},size=27f,line=34f,weight=650,color=AksaraUnifiedGlass.primary)
            FluidityMarkdown(chapter.text,Modifier.fillMaxWidth(),size=16.5f,line=28f,color=AksaraUnifiedGlass.primary)
            Row(Modifier.fillMaxWidth().padding(top=28.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                if(index>0)JourneyTurn(uiLabel("Previous","Sebelumnya"),chapters[index-1].title,Modifier.weight(1f)){onOpen(index-1)} else Spacer(Modifier.weight(1f))
                if(index<chapters.lastIndex)JourneyTurn(uiLabel("Next","Seterusnya"),chapters[index+1].title,Modifier.weight(1f)){onOpen(index+1)} else Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable private fun JourneyTurn(label:String,title:String,modifier:Modifier,onClick:()->Unit){
    AksaraGlassSurface(modifier.aksaraBouncyClick(onClick=onClick),radius=18.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=11.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
            AksaraText(label,size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
            AksaraText(title,size=14f,line=19f,weight=600,color=AksaraUnifiedGlass.primary,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}
