package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.*

@Composable internal fun QuoteFilsafatLibrary(onClose:()->Unit,enabled:Boolean,onSelect:(String)->Unit){
    val context=LocalContext.current.applicationContext
    var search by remember{mutableStateOf("")}
    var author by remember{mutableStateOf<String?>(null)}
    val quotes by produceState<List<PhilosophyQuote>?>(null,context){
        value=try{withContext(Dispatchers.IO){loadPhilosophyQuotes(context)}}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    val groups=remember(quotes){quotes.orEmpty().groupBy{it.author}}
    val visible=remember(quotes,search,author){quotes.orEmpty().filter{(author==null||it.author==author)&&(search.isBlank()||listOf(it.author,it.work,it.translation).any{v->v.contains(search,true)})}}
    AksaraGlassModal(onClose=onClose,preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(author?:"Quote Filsafat",if(author!=null)({author=null}) else onClose)
            AksaraText(if(quotes==null)"Loading..." else "${quotes.orEmpty().size} Quotes",size=11f,color=AksaraUnifiedGlass.secondary)
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,border=Color.Transparent){
                BasicTextField(search,{search=it.take(160)},Modifier.fillMaxWidth().padding(10.dp),textStyle=AksaraTypography.style(12f,18f),cursorBrush=SolidColor(AksaraUnifiedGlass.primary),decorationBox={inner->Box{if(search.isBlank())AksaraText("Search...",size=12f,color=AksaraUnifiedGlass.secondary);inner()}})
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(author==null&&search.isBlank()){
                    items(groups.keys.toList(),key={it}){name->AksaraButton(name+" · "+groups.getValue(name).size,{author=name},Modifier.fillMaxWidth(),height=40.dp)}
                }else{
                    items(visible,key={it.question}){quote->
                        AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=enabled){onSelect(quote.question)},radius=16.dp,border=Color.Transparent){
                            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                AksaraText(quote.translation,size=13f,line=19f)
                                AksaraText(quote.author+" · "+quote.work,size=10f,color=AksaraUnifiedGlass.secondary)
                            }
                        }
                    }
                }
                if(quotes!=null&&visible.isEmpty())item{AksaraText("No quotes available",size=12f,color=AksaraUnifiedGlass.secondary)}
            }
        }
    }
}
