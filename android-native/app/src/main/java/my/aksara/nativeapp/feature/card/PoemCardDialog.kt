package my.aksara.nativeapp.feature.card

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlobalSelector
import my.aksara.nativeapp.feature.library.EditorialChoice

/** Turns a poem, a quotation or a page from the Typewriter into pictures. Everything happens on the phone. */
@Composable internal fun PoemCardDialog(content:CardContent,onDismiss:()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var background by rememberSaveable{mutableStateOf(CardBackground.PAINTING)}
    var shape by rememberSaveable{mutableStateOf(CardShape.STORY)}
    var stanza by rememberSaveable{mutableIntStateOf(-1)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf<String?>(null)}
    var failed by remember{mutableStateOf(false)}
    val stanzas=remember(content){PoemCards.stanzas(content.body)}
    val cards by produceState<CardSet?>(null,content,background,shape,stanza){
        value=withContext(Dispatchers.Default){PoemCardPicture.compose(content,background,shape,stanza.takeIf{it>=0})}
    }
    val couldNot=uiLabel("The picture could not be made. Your words are unchanged.","Gambar tidak dapat dibuat. Tulisan anda tidak berubah.")
    val saved=uiLabel("Saved in Pictures/AKSARA.","Disimpan dalam Pictures/AKSARA.")
    fun run(done:String?,work:suspend(CardSet)->Unit){
        val set=cards?:return
        if(busy||set.pages.isEmpty())return
        busy=true;message=null
        scope.launch{
            try{work(set);failed=false;message=done}catch(e:CancellationException){throw e}catch(_:Exception){failed=true;message=couldNot}finally{busy=false}
        }
    }
    AksaraNativeGlassDialog(onDismiss){
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(10.dp)){
                AksaraDialogHeader(uiLabel("Picture card","Kad gambar"),onDismiss)
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    CardPreview(cards)
                    EditorialChoice(listOf(CardBackground.PAINTING.name to uiLabel("Painting","Lukisan"),CardBackground.KITTENS.name to uiLabel("Kittens","Kucing"),
                        CardBackground.MIST.name to uiLabel("Mist","Kabus")),background.name,!busy){background=CardBackground.valueOf(it);message=null}
                    EditorialChoice(listOf(CardShape.STORY.name to "Story 9:16",CardShape.POST.name to "Post 1:1"),shape.name,!busy){shape=CardShape.valueOf(it);message=null}
                    if(stanzas.size in 2..40){
                        val all=uiLabel("Whole text","Semua");val one=uiLabel("Stanza ","Rangkap ")
                        AksaraGlobalSelector(listOf(all)+stanzas.indices.map{one+(it+1)},if(stanza<0)all else one+(stanza+1),!busy,horizontalScroll=true){label->
                            stanza=if(label==all)-1 else label.removePrefix(one).toInt()-1;message=null
                        }
                    }
                    if(cards?.more==true)AksaraText(uiLabel("Only the first ${PoemCards.MOST} cards are made. For the whole text, share it as a PDF.","Hanya ${PoemCards.MOST} kad pertama dibuat. Untuk seluruh teks, kongsi sebagai PDF."),
                        size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
                    message?.let{AksaraText(it,Modifier.semantics{liveRegion=LiveRegionMode.Polite},size=12.5f,line=18f,color=if(failed)AksaraSemanticColour.error else AksaraUnifiedGlass.primary)}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    // While a new choice is being laid out the old card is still on screen; it must not be the one that is saved.
                    val ready=!busy&&cards?.let{it.pages.isNotEmpty()&&it.background==background&&it.shape==shape&&it.stanza==stanza.takeIf{n->n>=0}}==true
                    AksaraButton(uiLabel("Save","Simpan"),{run(saved){PoemCardPicture.save(context,it)}},Modifier.weight(1f).testTag("card-save"),height=46.dp,enabled=ready)
                    AksaraButton(uiLabel("Share","Kongsi"),{run(null){context.startActivity(PoemCardPicture.share(context,it))}},Modifier.weight(1f).testTag("card-share"),height=46.dp,enabled=ready)
                }
            }
        }
    }
}

@Composable private fun CardPreview(cards:CardSet?) {
    val context=LocalContext.current
    // The box keeps its size while a new set is prepared, so the controls below never jump.
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
        val count=cards?.pages?.size?:0
        val pager=rememberPagerState{maxOf(count,1)}
        LaunchedEffect(cards){if(pager.currentPage!=0)pager.scrollToPage(0)}
        HorizontalPager(pager,Modifier.fillMaxWidth().height(360.dp).testTag("card-preview"),pageSpacing=12.dp){page->
            val picture by produceState<Bitmap?>(null,cards,page){
                val set=cards
                value=if(set==null||page !in set.pages.indices)null else withContext(Dispatchers.Default){runCatching{PoemCardPicture.draw(context,set,page,540)}.getOrNull()}
            }
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                picture?.let{Image(it.asImageBitmap(),cards?.pages?.getOrNull(page),Modifier.aspectRatio(it.width/it.height.toFloat(),matchHeightConstraintsFirst=it.height>it.width).clip(RoundedCornerShape(16.dp)))}
            }
        }
        AksaraText(if(count>1)uiLabel("Card ${pager.currentPage+1} of $count","Kad ${pager.currentPage+1} daripada $count") else " ",size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
    }
}
