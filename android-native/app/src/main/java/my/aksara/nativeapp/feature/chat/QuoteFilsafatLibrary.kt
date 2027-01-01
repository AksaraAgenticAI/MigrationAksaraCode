package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.card.*
import my.aksara.nativeapp.feature.library.*

/** Shelf order of the eight sourced categories, each with its own drawn motif and cloth. */
private val wisdomShelves=listOf(
    Triple("Stoicism",EditorialMotif.COLUMNS,0xFF5E5A50),
    Triple("Existentialism",EditorialMotif.HORIZON,0xFF5A2A2C),
    Triple("Absurdism",EditorialMotif.SPIRAL,0xFF6B5424),
    Triple("Islamic Philosophy",EditorialMotif.STAR,0xFF1F5145),
    Triple("Eastern Philosophy",EditorialMotif.ENSO,0xFF4C5A2C),
    Triple("Classical Philosophy",EditorialMotif.MEANDER,0xFF8A4B33),
    Triple("Modern Philosophy",EditorialMotif.PRISM,0xFF303030),
    Triple("Philosophy of Love",EditorialMotif.ORBITS,0xFF9A4A4E)
)

/** One of the packaged quotes, changing with the calendar day; never generated text. */
internal fun quoteOfDay(count:Int,epochDay:Long):Int = if(count<=0)-1 else Math.floorMod(epochDay*131L+17L,count.toLong()).toInt()

@Composable private fun WisdomShelf(name:String,motif:EditorialMotif,cloth:Long,onClick:()->Unit){
    Box(Modifier.fillMaxWidth().height(132.dp).aksaraBouncyClick(onClick=onClick).clip(RoundedCornerShape(20.dp)).background(Color(cloth))){
        Canvas(Modifier.matchParentSize()){
            drawEditorialMotif(motif,Color(0xFFF1E9DC).copy(alpha=.42f),Offset(size.width*.8f,size.height*.42f),minOf(size.width*.3f,size.height*.44f))
            drawRect(Brush.verticalGradient(.35f to Color.Transparent,1f to Color.Black.copy(alpha=.34f)))
        }
        AksaraText(name,Modifier.align(Alignment.BottomStart).padding(14.dp),size=15f,line=19f,weight=650,color=Color(0xFFF7F0E6))
    }
}

@Composable private fun WisdomQuote(quote:PhilosophyQuote,enabled:Boolean,onCard:(PhilosophyQuote)->Unit,onSelect:(String)->Unit){
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=enabled){onSelect(quote.question)},radius=22.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraText(quote.translation,size=17f,line=25.5f,color=AksaraUnifiedGlass.primary,family=FontFamily.Serif,readable=true)
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)){
                    AksaraText(quote.author,size=12f,line=17f,weight=600,color=AksaraUnifiedGlass.primary)
                    AksaraText(quote.work,size=11f,line=16f,color=AksaraUnifiedGlass.secondary)
                }
                EditorialAction("image",uiLabel("Make a picture card","Buat kad gambar"),{onCard(quote)})
            }
        }
    }
}

/** The quotation of the day on its own picture; the picture grows with a long one. */
@Composable private fun TodaysReflection(quote:PhilosophyQuote?,minHeight:androidx.compose.ui.unit.Dp,enabled:Boolean,onCard:(PhilosophyQuote)->Unit,onSelect:(String)->Unit){
    val ink=Color(0xFFF7F0E6)
    Box(Modifier.fillMaxWidth().heightIn(min=minHeight).aksaraBouncyClick(enabled=enabled&&quote!=null){quote?.let{onSelect(it.question)}}.clip(RoundedCornerShape(24.dp))){
        FirstLightArtwork(Modifier.matchParentSize())
        if(quote!=null)Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(18.dp)){
            AksaraText(uiLabel("Today's Reflection","Renungan Hari Ini"),size=16f,line=22f,weight=650,color=ink)
            // Leaves the sky and the sun clear above the words.
            Spacer(Modifier.height(minHeight*.36f))
            AksaraText(quote.translation,Modifier.reflectionReveal(quote.translation),size=20f,line=28f,color=ink,family=FontFamily.Serif,readable=true)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    AksaraText(quote.author,size=12.5f,line=17f,weight=600,color=ink)
                    AksaraText(quote.work,size=11.5f,line=16f,color=ink.copy(alpha=.85f))
                }
                EditorialAction("image",uiLabel("Make a picture card","Buat kad gambar"),{onCard(quote)},ink=ink)
            }
        }
    }
}

@Composable internal fun QuoteFilsafatLibrary(onClose:()->Unit,enabled:Boolean,onSelect:(String)->Unit){
    val context=LocalContext.current.applicationContext
    var search by rememberSaveable{mutableStateOf("")}
    var category by rememberSaveable{mutableStateOf<String?>(null)}
    val asked=ExploreLaunch.words[my.aksara.nativeapp.feature.dashboard.DashboardModules.PHILOSOPHY_ROUTE]
    LaunchedEffect(asked){
        if(asked!=null){
            category=null;search=asked
            ExploreLaunch.words.remove(my.aksara.nativeapp.feature.dashboard.DashboardModules.PHILOSOPHY_ROUTE)
        }
    }
    val quotes by produceState<List<PhilosophyQuote>?>(null,context){
        value=try{withContext(Dispatchers.IO){loadPhilosophyQuotes(context)}}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    var card by remember{mutableStateOf<PhilosophyQuote?>(null)}
    val groups=remember(quotes){quotes.orEmpty().groupBy{it.category}}
    val visible=remember(quotes,search,category){quotes.orEmpty().filter{(category==null||it.category==category)&&(search.isBlank()||listOf(it.author,it.work,it.translation).any{v->v.contains(search,true)})}}
    val today=remember{java.time.LocalDate.now().toEpochDay()}
    fun back(){if(category!=null){category=null;search=""}else onClose()}
    AksaraGlassModal(onClose={back()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent,expanded=true){
        BackHandler(enabled=category!=null&&my.aksara.nativeapp.core.design.LocalFluidPage.current?.live!=false){back()}
        Column(Modifier.fillMaxSize()){
            EditorialHeader(category?:"Words of Wisdom",{back()},Modifier.padding(horizontal=8.dp),closeModal=category==null)
            BoxWithConstraints(Modifier.fillMaxSize()){
                val shelves=category==null&&search.isBlank()
                val columns=if(shelves)(maxWidth.value/165f).toInt().coerceIn(1,4) else readingColumns(maxWidth.value)
                val heroHeight=editorialHeroHeight(maxWidth.value-32f,maxHeight.value).dp
                val list=rememberSaveable(category,saver=LazyGridState.Saver){LazyGridState()}
                LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),
                    horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    if(shelves){
                        // Present before the quotations are read: an item added above the first visible one would open scrolled out of view.
                        item(key="day",span={GridItemSpan(maxLineSpan)}){TodaysReflection(quotes?.getOrNull(quoteOfDay(quotes.orEmpty().size,today)),heroHeight,enabled,{card=it},onSelect)}
                    }
                    item(key="search",span={GridItemSpan(maxLineSpan)}){AksaraGlobalSearchField(search,{search=it},contentDescription="Search quotes")}
                    if(shelves){
                        item(key="shelves",span={GridItemSpan(maxLineSpan)}){EditorialSection(uiLabel("Schools of thought","Aliran pemikiran"),Modifier.padding(top=8.dp))}
                        items(wisdomShelves.filter{it.first in groups},key={it.first}){(name,motif,cloth)->WisdomShelf(name,motif,cloth){category=name}}
                    }else items(visible,key={it.question}){quote->WisdomQuote(quote,enabled,{card=it},onSelect)}
                    if(quotes==null)item(key="loading",span={GridItemSpan(maxLineSpan)}){AksaraText(uiLabel("Loading…","Memuatkan…"),size=13f,color=AksaraUnifiedGlass.secondary)}
                    else if(visible.isEmpty())item(key="empty",span={GridItemSpan(maxLineSpan)}){AksaraText(uiLabel("No quotes available","Tiada petikan tersedia"),size=13f,color=AksaraUnifiedGlass.secondary)}
                }
            }
        }
        card?.let{quote->PoemCardDialog(quote.card()){card=null}}
    }
}

/** The quotation as printed, with its author and work; the drawing is that of its school of thought. */
internal fun PhilosophyQuote.card():CardContent {
    val shelf=wisdomShelves.firstOrNull{it.first==category}
    return CardContent(translation,credit=listOf(author,work).filter{it.isNotBlank()}.joinToString("\n"),
        art=if(shelf==null)CardArt.Writing else CardArt.Wisdom(shelf.second,shelf.third))
}

