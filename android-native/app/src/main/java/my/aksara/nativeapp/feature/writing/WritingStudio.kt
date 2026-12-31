package my.aksara.nativeapp.feature.writing

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.card.CardContent
import my.aksara.nativeapp.feature.card.PoemCardDialog
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.library.EditorialAction
import my.aksara.nativeapp.feature.library.EditorialHeader

private val monoRegular=FontFamily(my.aksara.nativeapp.core.design.KeptFont(R.font.jetbrains_mono_regular))
private val monoBold=FontFamily(my.aksara.nativeapp.core.design.KeptFont(R.font.jetbrains_mono_semibold))
internal fun writingFamily(face:TypeFace):FontFamily = when(face){
    TypeFace.MONO->monoRegular;TypeFace.MONO_BOLD->monoBold;TypeFace.GROTESK->AksaraTypography.heading;TypeFace.SANS->AksaraTypography.body
    TypeFace.HUMANIST->FluidityTypography.literaryDialog;TypeFace.SERIF->FontFamily.Serif
}
internal fun writingStyle(document:WritingDocument)=TextStyle(color=Color(document.inkColor),fontFamily=writingFamily(document.face),
    fontSize=document.size.sp,lineHeight=(document.size*1.62f).sp,fontWeight=if(document.face==TypeFace.MONO_BOLD)FontWeight.SemiBold else FontWeight.Normal)

internal fun DrawScope.drawPaper(style:PaperStyle,step:Float,offset:Float=0f) {
    drawRect(Color(style.paper))
    val rule=Color(style.rule);val thin=1.dp.toPx()*.8f
    when(style){
        PaperStyle.RULED,PaperStyle.GRID->if(step>4f){
            var y=offset;while(y<size.height){if(y>=0f)drawLine(rule,Offset(0f,y),Offset(size.width,y),thin);y+=step}
            if(style==PaperStyle.GRID){var x=step;while(x<size.width){drawLine(rule,Offset(x,0f),Offset(x,size.height),thin);x+=step}}
        }
        PaperStyle.LAID,PaperStyle.KRAFT->{
            // Close-set lines read as the texture of the sheet, not as ruling.
            val gap=5.dp.toPx();var y=gap;while(y<size.height){drawLine(rule.copy(alpha=.5f),Offset(0f,y),Offset(size.width,y),thin*.6f);y+=gap}
        }
        else->Unit
    }
}

/** Entry point: the shelf of drafts, or the machine with one document in it. */
@Composable internal fun WritingStudio(onClose:()->Unit) {
    val model=viewModel<WritingViewModel>()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP){model.flush()}
    // A restored backup may have changed the shelf while this screen was closed.
    LaunchedEffect(Unit){model.refresh()}
    val document=model.document
    var renaming by rememberSaveable{mutableStateOf<String?>(null)}
    var deleting by rememberSaveable{mutableStateOf<String?>(null)}
    var exporting by rememberSaveable{mutableStateOf(false)}
    var card by remember{mutableStateOf<WritingDocument?>(null)}
    val context=LocalContext.current
    val untitled=uiLabel("Untitled","Tanpa tajuk")
    fun named(id:String?)=(if(document?.id==id)document else model.shelf?.documents?.firstOrNull{it.id==id})
    fun leave(){if(model.document!=null)model.close() else onClose()}
    AksaraGlassModal(onClose={leave()},preferredHeight=Dp.Unspecified,expanded=true){
        BackHandler(enabled=document!=null&&my.aksara.nativeapp.core.design.LocalFluidPage.current?.live!=false){leave()}
        if(document==null)WritingShelfView(model,untitled,onClose,onRename={renaming=it},onDelete={deleting=it})
        else TypewriterEditor(model,document,untitled,onBack={leave()},onRename={renaming=document.id},onExport={model.flush();exporting=true})
    }
    renaming?.let{id->named(id)?.let{target->RenameDialog(target.title,target.displayTitle(untitled),{renaming=null}){model.rename(id,it);renaming=null}}}
    deleting?.let{id->named(id)?.let{target->
        AksaraGlassAlertDialog({deleting=null},title={AksaraText(uiLabel("Delete this draft?","Padam draf ini?"),size=17f,weight=600)},
            text={AksaraText("“"+target.displayTitle(untitled)+"” "+uiLabel("will be removed from this phone. This cannot be undone.","akan dipadam daripada telefon ini. Tindakan ini tidak boleh dibatalkan."),size=14f,line=21f)},
            confirmButton={AksaraButton(uiLabel("Delete","Padam"),{model.delete(id);deleting=null},Modifier.padding(start=8.dp),contentColor=AksaraSemanticColour.error)},
            dismissButton={AksaraButton(uiLabel("Cancel","Batal"),{deleting=null})})
    }}
    if(exporting&&document!=null)ExportDialog(model,document,document.displayTitle(untitled),onCard={exporting=false;card=document}){exporting=false}
    card?.let{page->PoemCardDialog(remember(page){CardContent(WritingText.plain(page.sheets),page.title,face=WritingExport.typeface(context,page.face))}){card=null}}
    WritingProblemDialog(model)
}

@Composable internal fun WritingProblemDialog(model:WritingViewModel) {
    model.problem?.let{problem->
        AksaraGlassAlertDialog({model.problem=null},title={AksaraText(uiLabel("Not completed","Tidak selesai"),size=17f,weight=600)},
            text={AksaraText(when(problem){
                WritingProblem.OPEN->uiLabel("This draft could not be opened. Its file has been left as it is.","Draf ini tidak dapat dibuka. Failnya dibiarkan seperti sedia ada.")
                WritingProblem.STORAGE->uiLabel("The change could not be written to storage. Free some space and try again.","Perubahan tidak dapat disimpan. Kosongkan sedikit ruang dan cuba lagi.")
                WritingProblem.EXPORT->uiLabel("The file could not be created. Your draft is unchanged.","Fail tidak dapat dihasilkan. Draf anda tidak berubah.")
            },size=14f,line=21f)},confirmButton={AksaraButton(uiLabel("OK","OK"),{model.problem=null})})
    }
}

@Composable private fun WritingShelfView(model:WritingViewModel,untitled:String,onClose:()->Unit,onRename:(String)->Unit,onDelete:(String)->Unit) {
    // The poems stand in the Library.
    val shelf=remember(model.shelf){model.shelf?.let{it.copy(documents=it.documents.filterNot(WritingDocument::poem))}}
    val locale=if(uiLabel("en","ms")=="en")Locale.ENGLISH else Locale.forLanguageTag("ms-MY")
    val copySuffix=uiLabel(" copy"," salinan")
    Column(Modifier.fillMaxSize()){
        EditorialHeader(uiLabel("Writing","Penulisan"),onClose,Modifier.padding(horizontal=8.dp),closeModal=true){
            EditorialAction("add",uiLabel("New draft","Draf baharu"),{model.create()})
        }
        BoxWithConstraints(Modifier.fillMaxSize()){
            val columns=(maxWidth.value/178f).toInt().coerceIn(1,6)
            LazyVerticalGrid(GridCells.Fixed(columns),Modifier.fillMaxSize(),contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),
                horizontalArrangement=Arrangement.spacedBy(14.dp),verticalArrangement=Arrangement.spacedBy(18.dp)){
                if(shelf!=null&&shelf.unreadable>0)item(key="unreadable",span={GridItemSpan(maxLineSpan)}){
                    AksaraText(uiLabel("${shelf.unreadable} draft file(s) could not be read. They have been left untouched.","${shelf.unreadable} fail draf tidak dapat dibaca. Fail itu tidak diubah."),size=13f,line=19f,color=AksaraSemanticColour.warning)
                }
                if(shelf==null)item(key="loading",span={GridItemSpan(maxLineSpan)}){AksaraText(uiLabel("Loading…","Memuatkan…"),color=AksaraUnifiedGlass.secondary)}
                else if(shelf.documents.isEmpty())item(key="empty",span={GridItemSpan(maxLineSpan)}){
                    Column(Modifier.fillMaxWidth().padding(vertical=48.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp)){
                        AksaraIcon("typewriter",Modifier.size(56.dp),AksaraUnifiedGlass.primary)
                        AksaraText(uiLabel("A clean sheet is waiting","Sehelai kertas kosong sedang menanti"),size=19f,line=26f,weight=600,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        AksaraButton(uiLabel("Start writing","Mula menulis"),{model.create()},Modifier.widthIn(min=200.dp),size=14f,height=50.dp)
                    }
                }
                else items(shelf.documents,key={it.id}){draft->
                    val title=draft.displayTitle(untitled)
                    var menu by remember{mutableStateOf(false)}
                    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Box(Modifier.fillMaxWidth().aspectRatio(.78f).aksaraBouncyClick{model.open(draft.id)}.clip(RoundedCornerShape(10.dp)).semantics(mergeDescendants=true){contentDescription=title}){
                            Canvas(Modifier.matchParentSize()){drawPaper(draft.paper,18.dp.toPx(),24.dp.toPx())}
                            val opening=remember(draft){WritingText.clean(draft.sheets.first()).take(420)}
                            BasicText(opening,Modifier.fillMaxSize().padding(14.dp),style=writingStyle(draft).copy(fontSize=10.sp,lineHeight=14.sp),overflow=TextOverflow.Clip)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f)){
                                AksaraText(title,size=14f,line=19f,weight=600,maxLines=1,overflow=TextOverflow.Ellipsis)
                                val count=remember(draft){WritingText.words(draft.sheets)}
                                AksaraText("$count "+uiLabel("words","perkataan")+" · "+Instant.ofEpochMilli(draft.updated).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM",locale)),
                                    size=11f,line=16f,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            EditorialAction("more",uiLabel("Options for ","Pilihan untuk ")+title,{menu=true})
                        }
                    }
                    if(menu)AksaraNativeGlassDialog({menu=false}){MenuSurface(title,{menu=false}){
                        MenuRow("pencil",uiLabel("Rename","Namakan semula")){menu=false;onRename(draft.id)}
                        MenuRow("copy",uiLabel("Duplicate","Buat salinan")){menu=false;model.duplicate(draft.id,title+copySuffix)}
                        MenuRow("trash",uiLabel("Delete","Padam"),AksaraSemanticColour.error){menu=false;onDelete(draft.id)}
                    }}
                }
            }
        }
    }
}

@Composable private fun MenuSurface(title:String,onBack:()->Unit,content:@Composable ColumnScope.()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(4.dp)){
            AksaraDialogHeader(title,onBack);content()
        }
    }
}
@Composable private fun MenuRow(icon:String,label:String,color:Color=AksaraUnifiedGlass.primary,enabled:Boolean=true,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).aksaraBouncyClick(enabled=enabled,onClick=onClick).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
        AksaraIcon(icon,Modifier.size(20.dp),color);AksaraText(label,size=15f,line=21f,weight=500,color=color)
    }
}

@Composable internal fun RenameDialog(title:String,hint:String,onDismiss:()->Unit,onSave:(String)->Unit) {
    var name by rememberSaveable{mutableStateOf(title)}
    val label=uiLabel("Title","Tajuk")
    AksaraGlassAlertDialog(onDismiss,title={AksaraText(uiLabel("Rename","Namakan semula"),size=17f,weight=600)},text={
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=52.dp),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            BasicTextField(name,{name=it.take(120)},Modifier.fillMaxWidth().padding(14.dp).semantics{contentDescription=label},singleLine=true,
                textStyle=AksaraTypography.style(15f,22f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(AksaraUnifiedGlass.primary),
                decorationBox={inner->Box{if(name.isEmpty())AksaraText(hint,size=15f,line=22f,color=AksaraUnifiedGlass.muted,maxLines=1,overflow=TextOverflow.Ellipsis);inner()}})
        }
    },confirmButton={AksaraButton(uiLabel("Save","Simpan"),{onSave(name)},Modifier.padding(start=8.dp))},dismissButton={AksaraButton(uiLabel("Cancel","Batal"),onDismiss)})
}

@Composable private fun ExportDialog(model:WritingViewModel,document:WritingDocument,title:String,onCard:()->Unit,onDone:()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    fun run(work:suspend()->Unit){
        if(busy)return
        busy=true
        scope.launch{
            NativeRuntimeBus.publish("writing.export","running")
            try{work();onDone()}catch(e:CancellationException){throw e}catch(_:Exception){model.problem=WritingProblem.EXPORT;onDone()}finally{busy=false;NativeRuntimeBus.publish("writing.export","idle")}
        }
    }
    fun save(format:WritingFormat,target:Uri?){if(target!=null)run{WritingExport.save(context,document,format,target)}}
    val saveText=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(WritingFormat.TEXT.mime)){save(WritingFormat.TEXT,it)}
    val savePdf=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(WritingFormat.PDF.mime)){save(WritingFormat.PDF,it)}
    val saveDocx=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(WritingFormat.DOCX.mime)){save(WritingFormat.DOCX,it)}
    fun share(format:WritingFormat)=run{context.startActivity(WritingExport.share(context,document,format,title))}
    AksaraNativeGlassDialog(onDone){MenuSurface(uiLabel("Share and export","Kongsi dan eksport"),onDone){
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(4.dp)){
            MenuRow("share",uiLabel("Share as text","Kongsi sebagai teks"),enabled=!busy){share(WritingFormat.TEXT)}
            MenuRow("share",uiLabel("Share as PDF","Kongsi sebagai PDF"),enabled=!busy){share(WritingFormat.PDF)}
            MenuRow("share",uiLabel("Share as DOCX","Kongsi sebagai DOCX"),enabled=!busy){share(WritingFormat.DOCX)}
            MenuRow("image",uiLabel("Make a picture card","Buat kad gambar"),enabled=!busy&&WritingText.plain(document.sheets).isNotBlank(),onClick=onCard)
            MenuRow("file-text",uiLabel("Save a text file","Simpan fail teks"),enabled=!busy){runCatching{saveText.launch(exportFileName(title,WritingFormat.TEXT))}.onFailure{model.problem=WritingProblem.EXPORT}}
            MenuRow("documents",uiLabel("Save a PDF","Simpan PDF"),enabled=!busy){runCatching{savePdf.launch(exportFileName(title,WritingFormat.PDF))}.onFailure{model.problem=WritingProblem.EXPORT}}
            MenuRow("documents",uiLabel("Save a DOCX","Simpan DOCX"),enabled=!busy){runCatching{saveDocx.launch(exportFileName(title,WritingFormat.DOCX))}.onFailure{model.problem=WritingProblem.EXPORT}}
            if(document.sheets.any{it.strikes.isNotEmpty()})AksaraText(uiLabel("Text and DOCX leave out what you struck over. The PDF keeps it, as on paper.","Fail teks dan DOCX tidak memasukkan huruf yang ditindih. PDF mengekalkannya seperti di atas kertas."),
                Modifier.padding(horizontal=10.dp,vertical=6.dp),size=12f,line=18f,color=AksaraUnifiedGlass.secondary)
        }
    }}
}
