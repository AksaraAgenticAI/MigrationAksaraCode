package my.aksara.nativeapp.feature.explore

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.platform.DocxTextExtractor
import my.aksara.nativeapp.core.platform.DocxWriter
import my.aksara.nativeapp.feature.writing.WritingDocument
import my.aksara.nativeapp.feature.writing.WritingDrafts
import my.aksara.nativeapp.feature.writing.WritingText

/** Dedicated native editors. Quick actions stay in toolbars; file/AI panels open on demand. */
@Composable internal fun OfficeWorkspace(work:Work,draft:OfficeDraft,change:(OfficeDraft)->Unit,
    compose:(String)->Unit,reply:()->String,study:(String)->Unit){
    val context=LocalContext.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val labels=listOf(uiLabel("Document","Dokumen"),uiLabel("Spreadsheet","Hamparan"),uiLabel("Presentation","Pembentangan"))
    var menu by remember{mutableStateOf("")}
    var drafts by remember{mutableStateOf<List<WritingDocument>>(emptyList())}
    var goal by remember{mutableStateOf("")}
    var proposal by remember{mutableStateOf<Pair<OfficeEditPlan.Request,OfficeDraft>?>(null)}
    val modeCache=remember{mutableMapOf<OfficeMode,OfficeDraft>()}
    SideEffect{modeCache[draft.mode]=draft}
    val invalid=uiLabel("Editing limit or invalid value.","Had suntingan atau nilai tidak sah.")
    val latest by rememberUpdatedState(draft)
    fun edit(action:()->OfficeDraft){runCatching(action).onSuccess(change).onFailure{work.message=invalid}}
    fun save(){
        val snapshot=latest.saved()
        work.run{withContext(Dispatchers.IO){ExploreStore.save(context,"office",snapshot)}}
    }
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null)work.run{change(withContext(Dispatchers.IO){readOfficeSource(context,uri)});menu=""}
    }
    fun export(uri:Uri?,format:String){
        if(uri==null)return
        val snapshot=latest
        work.run{OfficeTransfer.export(context,uri,snapshot,format)}
    }
    val formats=listOf("docx" to DocxWriter.MIME,"xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation","pdf" to "application/pdf",
        "tsv" to "text/tab-separated-values","md" to "text/markdown","html" to "text/html")
    val launchers=formats.map{(ext,mime)->key(ext){rememberLauncherForActivityResult(CreateDocument(mime)){export(it,ext)}}}
    Column(Modifier.fillMaxSize().testTag("office-workspace"),verticalArrangement=Arrangement.spacedBy(8.dp)){
        // Full, natural-width mode labels are horizontally scrollable, never squeezed into ellipses.
        OfficeToolbar {
            labels.forEachIndexed{i,label->OfficeTool(label,selected=draft.mode.ordinal==i,enabled=!work.busy){
                if(draft.mode.ordinal!=i){focus.clearFocus();keyboard?.hide();work.run{
                    val next=OfficeMode.entries[i]
                    change(modeCache[next]?:OfficeDraft(mode=next));menu="";proposal=null
                }}
            }}
        }
        OfficeToolbar {
            OfficeTool(uiLabel("Files","Fail"),"folder",selected=menu=="file",enabled=!work.busy){focus.clearFocus();keyboard?.hide();menu=if(menu=="file")"" else "file"}
            OfficeTool(uiLabel("Save","Simpan"),"save",enabled=!work.busy){save()}
            OfficeTool(uiLabel("AI","AI"),"brain",selected=menu=="ai",enabled=!work.busy){focus.clearFocus();keyboard?.hide();menu=if(menu=="ai")"" else "ai"}
            OfficeTool(uiLabel("Study","Belajar"),"book",enabled=!work.busy&&draft.asText().isNotBlank()){study(draft.asText())}
        }
        if(menu=="file"){
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                OfficeTool(uiLabel("Open file","Buka fail"),"folder",enabled=!work.busy){
                    picker.launch(arrayOf(DocxWriter.MIME,"text/*",formats[1].second,formats[2].second))
                }
                OfficeTool(uiLabel("Open saved copy","Buka salinan tersimpan"),"file-text",enabled=!work.busy){
                    work.run{change(withContext(Dispatchers.IO){OfficeDraft.restore(ExploreStore.read(context,"office").also{require(it.isNotBlank())})});menu=""}
                }
                OfficeTool(uiLabel("Import last Chat answer","Import jawapan Chat terakhir"),"copy",enabled=!work.busy){
                    work.run{change(OfficeDraft(body=reply().also{require(it.isNotBlank())}));menu=""}
                }
                OfficeTool(uiLabel("Typewriter drafts","Draf Typewriter"),"edit",enabled=!work.busy){work.run{drafts=WritingDrafts.read(context).documents.filterNot{it.poem}}}
                drafts.forEach{item->OfficeTool(item.displayTitle(uiLabel("Untitled","Tanpa tajuk"))){change(OfficeDraft(body=WritingText.plain(item.sheets)));drafts=emptyList();menu=""}}
                HorizontalDividerOffice()
                AksaraText(uiLabel("Convert current copy","Tukar salinan semasa"),weight=600)
                OfficeToolbar{OfficeMode.entries.filter{it!=draft.mode}.forEach{mode->OfficeTool(labels[mode.ordinal],enabled=!work.busy&&draft.body.isNotBlank()){work.run{change(withContext(Dispatchers.Default){draft.switch(mode)});menu=""}}}}
                HorizontalDividerOffice()
                AksaraText(uiLabel("Export copy","Eksport salinan"),weight=600)
                // Actual system CreateDocument destinations. All seven original formats are retained.
                formats.chunked(3).forEachIndexed{row,items->
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){items.forEachIndexed{column,(ext,_)->
                        OfficeTool(ext.uppercase(),"download",enabled=!work.busy&&draft.body.isNotBlank()){
                            launchers[row*3+column].launch("Aksara.$ext")
                        }
                    }}
                }
                AksaraText(uiLabel("Text-table export uses the active sheet; XLSX includes the workbook.","Eksport jadual teks menggunakan helaian aktif; XLSX merangkumi buku kerja."),size=11f,color=AksaraUnifiedGlass.secondary)
            }
        }else if(menu=="ai"){
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText(uiLabel("Edit with Aksara","Sunting dengan Aksara"),weight=650)
                OfficeInput(goal,{goal=it},uiLabel("Edit goal","Matlamat suntingan"),Modifier.fillMaxWidth().heightIn(min=64.dp),singleLine=false)
                OfficeTool(uiLabel("Draft in Chat","Draf dalam Chat"),"send",enabled=!work.busy&&goal.isNotBlank()&&draft.body.isNotBlank()&&draft.body.length<=60_000){
                    val snap=draft;val desired=goal
                    work.run{val request=OfficeEditPlan.request(snap);withContext(Dispatchers.IO){ExploreStore.save(context,"office-plan",request.save())};compose(OfficeEditPlan.prompt(request,desired))}
                }
                OfficeTool(uiLabel("Review reply","Semak jawapan"),"edit",enabled=!work.busy){
                    work.run{
                        val req=withContext(Dispatchers.IO){OfficeEditPlan.restore(ExploreStore.read(context,"office-plan"))}
                        val base=if(draft.body.isEmpty())req.draft else draft
                        val raw=reply();val suggested=withContext(Dispatchers.Default){OfficeEditPlan.parse(raw,req,base)}
                        if(draft.body.isEmpty())change(base)
                        proposal=req to suggested
                    }
                }
                proposal?.let{(req,suggested)->
                    AksaraText(uiLabel("Suggested copy","Salinan dicadangkan"),weight=600)
                    AksaraText(suggested.asText())
                    OfficeToolbar{
                        OfficeTool(uiLabel("Apply","Guna"),enabled=!work.busy){work.run{require(OfficeEditPlan.fingerprint(draft)==req.fingerprint);change(suggested);proposal=null;withContext(Dispatchers.IO){ExploreStore.save(context,"office-plan","")};menu=""}}
                        OfficeTool(uiLabel("Discard","Buang")){proposal=null}
                    }
                }
            }
        }else {
            Box(Modifier.fillMaxWidth().weight(1f)){
                key(draft.mode){
                    when(draft.mode){
                        OfficeMode.DOCUMENT->OfficeDocumentCanvas(draft,work.busy){action->edit(action)}
                        OfficeMode.SPREADSHEET->OfficeSheetCanvas(draft,work){action->edit(action)}
                        OfficeMode.PRESENTATION->OfficeSlideCanvas(draft,work.busy){action->edit(action)}
                    }
                }
            }
        }
    }
}
private suspend fun readOfficeSource(context:android.content.Context,uri:Uri):OfficeDraft{
    val resolver=context.contentResolver
    val bytes=ExploreStore.bytes(requireNotNull(resolver.openInputStream(uri)),3_600_000)
    if(bytes.size>=2&&bytes[0]==80.toByte()&&bytes[1]==75.toByte())
        return OfficeFiles.readDraft(bytes)?:OfficeDraft(body=DocxTextExtractor.extract(bytes,1_000_000))
    val name=resolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0).orEmpty() else ""}.orEmpty().lowercase(java.util.Locale.ROOT)
    val mime=resolver.getType(uri).orEmpty()
    val text=when {
        bytes.size>=2&&bytes[0]==0xff.toByte()&&bytes[1]==0xfe.toByte()->bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16LE)
        bytes.size>=2&&bytes[0]==0xfe.toByte()&&bytes[1]==0xff.toByte()->bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16BE)
        else->bytes.decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF")
    }
    val coroutine=kotlin.coroutines.coroutineContext
    return when{
        name.endsWith(".csv")||mime=="text/csv"->OfficeDraft.grid(OfficeGrid.csv(text){coroutine.ensureActive()})
        name.endsWith(".tsv")||mime=="text/tab-separated-values"->OfficeDraft.grid(OfficeGrid.parse(text,check={coroutine.ensureActive()}))
        else->OfficeDraft(body=text.also{require(it.length<=OfficeGrid.MAX_CHARS)})
    }
}
@Composable private fun OfficeToolbar(content:@Composable RowScope.()->Unit){
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically,content=content)
}
@Composable private fun OfficeTool(label:String,icon:String?=null,selected:Boolean=false,enabled:Boolean=true,action:()->Unit){
    // Selected ink is a global token; no color local to Office.
    AksaraButton(label,action,modifier=if(selected)Modifier.border(1.dp,AksaraUnifiedGlass.secondary.copy(alpha=.6f),androidx.compose.foundation.shape.RoundedCornerShape(13.dp)) else Modifier,icon=icon,size=12f,height=44.dp,enabled=enabled,navigationInk=true,
        contentColor=if(selected)uiIconAccent() else uiTextColor(AksaraUnifiedGlass.primary))
}
@Composable private fun HorizontalDividerOffice(){
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(AksaraUnifiedGlass.secondary.copy(alpha=.2f)))
}
@Composable private fun OfficeInput(text:String,change:(String)->Unit,label:String,modifier:Modifier=Modifier,singleLine:Boolean=true){
    AksaraGlassSurface(modifier,radius=10.dp,role=LiquidGlassRole.Content){
        BasicTextField(text,change,Modifier.fillMaxWidth().padding(8.dp).semantics{contentDescription=label},
            singleLine=singleLine,textStyle=aksaraResolvedTextStyle(14f,20f,400,AksaraUnifiedGlass.primary),
            cursorBrush=SolidColor(uiTextColor(AksaraUnifiedGlass.primary)),decorationBox={inner->Box{if(text.isEmpty())AksaraText(label,color=AksaraUnifiedGlass.secondary,size=13f);inner()}})
    }
}
private fun OfficeAlign.textAlign()=when(this){OfficeAlign.LEFT->TextAlign.Start;OfficeAlign.CENTER->TextAlign.Center;OfficeAlign.RIGHT->TextAlign.End}

@Composable private fun OfficeDocumentCanvas(draft:OfficeDraft,busy:Boolean,change:(()->OfficeDraft)->Unit){
    var selected by remember{mutableIntStateOf(0)}
    val paragraphs=remember(draft.body){draft.paragraphs()}
    val index=selected.coerceIn(0,paragraphs.lastIndex)
    val style=draft.style(index)
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    Column(Modifier.fillMaxSize().testTag("office-document"),verticalArrangement=Arrangement.spacedBy(6.dp)){
        OfficeToolbar {
            OfficeTool(uiLabel("Paragraph","Perenggan"),selected=style.kind==OfficeParagraphKind.BODY,enabled=!busy){change{draft.withStyle(index,style.copy(kind=OfficeParagraphKind.BODY))}}
            OfficeTool(uiLabel("Heading","Tajuk"),selected=style.kind==OfficeParagraphKind.HEADING,enabled=!busy){change{draft.withStyle(index,style.copy(kind=OfficeParagraphKind.HEADING))}}
            OfficeTool(uiLabel("Bold","Tebal"),selected=style.bold,enabled=!busy){change{draft.withStyle(index,style.copy(bold=!style.bold))}}
            OfficeTool(uiLabel("Italic","Italik"),selected=style.italic,enabled=!busy){change{draft.withStyle(index,style.copy(italic=!style.italic))}}
            OfficeTool(uiLabel("Bullets","Bullet"),selected=style.kind==OfficeParagraphKind.BULLET,enabled=!busy){change{draft.withStyle(index,style.copy(kind=OfficeParagraphKind.BULLET))}}
            OfficeTool(uiLabel("Numbered","Nombor"),selected=style.kind==OfficeParagraphKind.NUMBERED,enabled=!busy){change{draft.withStyle(index,style.copy(kind=OfficeParagraphKind.NUMBERED))}}
        }
        OfficeToolbar {
            OfficeAlign.entries.forEach{align->OfficeTool(when(align){OfficeAlign.LEFT->uiLabel("Left","Kiri");OfficeAlign.CENTER->uiLabel("Center","Tengah");OfficeAlign.RIGHT->uiLabel("Right","Kanan")},selected=style.align==align,enabled=!busy){change{draft.withStyle(index,style.copy(align=align))}}}
            OfficeTool(uiLabel("Spacing","Jarak")+" "+OfficeParagraphStyle.lineScale[style.spacing],enabled=!busy){change{draft.withStyle(index,style.copy(spacing=(style.spacing+1)%6))}}
            OfficeTool(uiLabel("Add paragraph","Tambah perenggan"),enabled=!busy){change{draft.addParagraph(index)};selected=index+1;scope.launch{list.animateScrollToItem(selected)}}
        }
        AksaraGlassSurface(Modifier.fillMaxWidth().weight(1f),radius=10.dp,role=LiquidGlassRole.Content){
            LazyColumn(Modifier.fillMaxSize().testTag("office-document-canvas"),state=list,contentPadding=PaddingValues(18.dp)){
                itemsIndexed(paragraphs){i,value->
                    val p=draft.style(i)
                    val size=if(p.kind==OfficeParagraphKind.HEADING)23f else 16f
                    val weight=if(p.bold||p.kind==OfficeParagraphKind.HEADING)650 else 400
                    Row(Modifier.fillMaxWidth().padding(bottom=(OfficeParagraphStyle.afterTwips[p.spacing]/20f).dp),verticalAlignment=Alignment.Top){
                        if(p.kind==OfficeParagraphKind.BULLET||p.kind==OfficeParagraphKind.NUMBERED)
                            AksaraText(if(p.kind==OfficeParagraphKind.BULLET)"•" else "${i+1}.",Modifier.padding(end=8.dp),size=size)
                        BasicTextField(value,{next->
                            if(!busy)change{draft.withParagraph(i,next.replace("\r\n","\n").replace('\r','\n'))}
                        },Modifier.weight(1f).onFocusChanged{if(it.isFocused)selected=i}.testTag("office-paragraph-$i")
                            .padding(vertical=3.dp),
                            enabled=!busy,textStyle=aksaraResolvedTextStyle(size,size*OfficeParagraphStyle.lineScale[p.spacing]*1.35f,weight,AksaraUnifiedGlass.primary,textAlign=p.align.textAlign())
                                .copy(fontStyle=if(p.italic)FontStyle.Italic else FontStyle.Normal),
                            cursorBrush=SolidColor(uiTextColor(AksaraUnifiedGlass.primary)),
                            decorationBox={inner->Box(Modifier.fillMaxWidth().heightIn(min=28.dp)){if(value.isEmpty()&&i==0)AksaraText(uiLabel("Start writing","Mula menulis"),color=AksaraUnifiedGlass.secondary);inner()}})
                    }
                }
            }
        }
        AksaraText(uiLabel("Paragraph","Perenggan")+" ${index+1} / ${paragraphs.size}",size=11f,color=AksaraUnifiedGlass.secondary)
    }
}

@Composable private fun OfficeSheetCanvas(draft:OfficeDraft,work:Work,change:(()->OfficeDraft)->Unit){
    val rows=remember(draft.body){draft.rows()}
    val sheet=draft.sheets()[draft.activeSheet]
    var address by remember(draft.activeSheet,sheet.name){mutableStateOf("A1")}
    var selected by remember(draft.activeSheet,sheet.name){mutableStateOf(OfficeGrid.Cell(0,0))}
    var value by remember(draft.activeSheet,sheet.name){mutableStateOf(rows.firstOrNull()?.firstOrNull().orEmpty())}
    var calculation by remember(value,draft.body){mutableStateOf("")}
    var header by remember{mutableStateOf(true)}
    var managing by remember{mutableStateOf(false)}
    var name by remember(sheet.name){mutableStateOf(sheet.name)}
    var confirmRemove by remember{mutableStateOf(false)}
    val list=rememberLazyListState()
    val scroll=rememberScrollState()
    val scope=rememberCoroutineScope()
    val key=OfficeGrid.columnLabel(selected.column)+(selected.row+1)
    val format=sheet.formats[key]?:OfficeCellStyle()
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val rowCount=maxOf(25,rows.size+5,selected.row+1).coerceAtMost(OfficeGrid.MAX_ROWS)
    val colCount=maxOf(6,(rows.maxOfOrNull{it.size}?:0)+2,selected.column+1).coerceAtMost(OfficeGrid.MAX_COLS)
    val cellWidth=104.dp
    val rowWidth=42.dp
    val density=androidx.compose.ui.platform.LocalDensity.current
    var pendingJump by remember{mutableStateOf<OfficeGrid.Cell?>(null)}
    LaunchedEffect(pendingJump,rowCount,colCount){val p=pendingJump?:return@LaunchedEffect;withFrameNanos{};list.scrollToItem(p.row);scroll.scrollTo(with(density){(cellWidth*p.column).roundToPx()});pendingJump=null}
    LaunchedEffect(draft.body){value=rows.getOrNull(selected.row)?.getOrNull(selected.column).orEmpty()}
    fun select(cell:OfficeGrid.Cell){
        selected=cell;address=OfficeGrid.columnLabel(cell.column)+(cell.row+1);value=rows.getOrNull(cell.row)?.getOrNull(cell.column).orEmpty()
    }
    fun setFormat(next:OfficeCellStyle){
        change{draft.editRows(OfficeGrid.edit(rows,selected,rows.getOrNull(selected.row)?.getOrNull(selected.column).orEmpty()),
            if(next==OfficeCellStyle())sheet.formats-key else sheet.formats+(key to next))}
    }
    Column(Modifier.fillMaxSize().testTag("office-sheet"),verticalArrangement=Arrangement.spacedBy(5.dp)){
        OfficeToolbar{
            draft.sheets().forEachIndexed{i,s->OfficeTool(s.name,selected=draft.activeSheet==i,enabled=!work.busy){change{draft.selectSheet(i)}}}
            OfficeTool(uiLabel("+ Sheet","+ Helaian"),enabled=!work.busy&&draft.sheets().size<OfficeWorkspaceModel.MAX_SHEETS){change{draft.insertSheet()}}
            OfficeTool(uiLabel("Manage","Urus"),"more",selected=managing,enabled=!work.busy){managing=!managing}
        }
        if(managing){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                OfficeInput(name,{name=it},uiLabel("Sheet name","Nama helaian"),Modifier.weight(1f))
                OfficeTool(uiLabel("Rename","Namakan")){change{draft.renameSheet(name)}}
            }
            OfficeToolbar{
                OfficeTool(uiLabel("Move left","Ke kiri"),enabled=draft.activeSheet>0){change{draft.moveSheet(draft.activeSheet-1)}}
                OfficeTool(uiLabel("Move right","Ke kanan"),enabled=draft.activeSheet<draft.sheets().lastIndex){change{draft.moveSheet(draft.activeSheet+1)}}
                OfficeTool(if(confirmRemove)uiLabel("Confirm removal","Sahkan buang") else uiLabel("Remove sheet","Buang helaian"),enabled=draft.sheets().size>1){
                    if(confirmRemove){change{draft.removeSheet()};confirmRemove=false;managing=false}else confirmRemove=true
                }
                if(confirmRemove)OfficeTool(uiLabel("Cancel","Batal")){confirmRemove=false}
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
            OfficeInput(address,{address=it.uppercase().take(12)},"A1",Modifier.width(73.dp).testTag("office-cell-address"))
            OfficeTool(uiLabel("Go","Pergi"),enabled=!work.busy){
                runCatching{OfficeGrid.address(address)}.onSuccess{cell->select(cell);pendingJump=cell}
            }
            OfficeInput(value,{value=it},uiLabel("Formula or value","Formula atau nilai"),Modifier.weight(1f).testTag("office-formula-bar"))
            OfficeTool(uiLabel("Apply","Guna"),enabled=!work.busy){change{draft.editRows(OfficeGrid.edit(rows,selected,value))};focus.clearFocus();keyboard?.hide()}
        }
        OfficeToolbar{
            OfficeTool(uiLabel("Calculate","Kira"),enabled=!work.busy&&value.startsWith("=")){val input=value;work.run{calculation=withContext(Dispatchers.Default){OfficeCalculation.calculate(input,rows)}}}
            if(calculation.isNotBlank()){
                AksaraText(calculation,weight=600)
                OfficeTool(uiLabel("Use result","Guna hasil")){value=calculation}
            }
            OfficeTool(uiLabel("Bold","Tebal"),selected=format.bold,enabled=!work.busy){setFormat(format.copy(bold=!format.bold))}
            OfficeAlign.entries.forEach{a->OfficeTool(when(a){OfficeAlign.LEFT->uiLabel("Left","Kiri");OfficeAlign.CENTER->uiLabel("Center","Tengah");OfficeAlign.RIGHT->uiLabel("Right","Kanan")},selected=format.align==a,enabled=!work.busy){setFormat(format.copy(align=a))}}
            OfficeTool(if(header)uiLabel("Header on","Pengepala aktif") else uiLabel("Header off","Pengepala mati"),enabled=!work.busy){header=!header}
            OfficeTool("A–Z",enabled=!work.busy&&rows.size>1){work.run{val next=withContext(Dispatchers.Default){draft.sortedSheet(selected.column,true,header)};change{next}}}
            OfficeTool("Z–A",enabled=!work.busy&&rows.size>1){work.run{val next=withContext(Dispatchers.Default){draft.sortedSheet(selected.column,false,header)};change{next}}}
        }
        AksaraGlassSurface(Modifier.fillMaxWidth().weight(1f),radius=10.dp,role=LiquidGlassRole.Content){
            Box(Modifier.fillMaxSize().horizontalScroll(scroll).testTag("office-sheet-grid")){
                Column(Modifier.width(rowWidth+cellWidth*colCount).fillMaxHeight()){
                    Row(Modifier.height(34.dp),verticalAlignment=Alignment.CenterVertically){
                        OfficeGridCell("#",Modifier.width(rowWidth).fillMaxHeight(),true,false){}
                        repeat(colCount){c->OfficeGridCell(OfficeGrid.columnLabel(c),Modifier.width(cellWidth).fillMaxHeight(),true,c==selected.column){}}
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list){
                        items(rowCount){r->
                            Row(Modifier.height(42.dp)){
                                OfficeGridCell((r+1).toString(),Modifier.width(rowWidth).fillMaxHeight(),true,r==selected.row){}
                                repeat(colCount){c->
                                    val cell=OfficeGrid.Cell(r,c);val at=OfficeGrid.columnLabel(c)+(r+1);val f=sheet.formats[at]?:OfficeCellStyle()
                                    OfficeGridCell(rows.getOrNull(r)?.getOrNull(c).orEmpty(),Modifier.width(cellWidth).fillMaxHeight().testTag("office-cell-$at"),
                                        f.bold,cell==selected,f.align.textAlign()){if(!work.busy)select(cell)}
                                }
                            }
                        }
                    }
                }
            }
        }
        AksaraText("$key   ·   ${rows.size} × ${rows.maxOfOrNull{it.size}?:0}",size=11f,color=AksaraUnifiedGlass.secondary)
    }
}
@Composable private fun OfficeGridCell(text:String,modifier:Modifier,bold:Boolean,selected:Boolean,align:TextAlign=TextAlign.Start,onClick:()->Unit){
    val ink=AksaraUnifiedGlass.primary
    Box(modifier.border(if(selected)1.5.dp else .5.dp,if(selected)uiIconAccent() else AksaraUnifiedGlass.secondary.copy(alpha=.24f))
        .background(if(selected)AksaraUnifiedGlass.secondary.copy(alpha=.13f) else androidx.compose.ui.graphics.Color.Transparent)
        .clickable(onClick=onClick).padding(horizontal=6.dp),contentAlignment=Alignment.CenterStart){
        AksaraText(text,Modifier.fillMaxWidth(),size=13f,weight=if(bold)650 else 400,color=ink,maxLines=1,overflow=TextOverflow.Ellipsis,textAlign=align)
    }
}

@Composable private fun OfficeSlideCanvas(draft:OfficeDraft,busy:Boolean,change:(()->OfficeDraft)->Unit){
    val slides=remember(draft){draft.slides()}
    var current by remember{mutableIntStateOf(0)}
    var selected by remember{mutableIntStateOf(0)}
    var preview by remember{mutableStateOf(false)}
    var remove by remember{mutableStateOf(false)}
    val index=current.coerceIn(0,maxOf(0,slides.lastIndex))
    val objects=slides.getOrNull(index).orEmpty()
    val chosen=selected.coerceIn(0,maxOf(0,objects.lastIndex))
    val active=objects.getOrNull(chosen)
    fun saveObjects(next:List<OfficeSlideObject>){change{OfficeDraft.arrangedDeck(slides.toMutableList().apply{set(index,next)})}}
    fun replace(next:OfficeSlideObject){saveObjects(objects.toMutableList().apply{set(chosen,next)})}
    Column(Modifier.fillMaxSize().testTag("office-presentation"),verticalArrangement=Arrangement.spacedBy(7.dp)){
        OfficeToolbar{
            OfficeTool(uiLabel("+ Slide","+ Slaid"),enabled=!busy&&slides.size<OfficeWorkspaceModel.MAX_SLIDES){change{OfficeDraft.arrangedDeck(slides+listOf(OfficeWorkspaceModel.objects("")))};current=slides.size;selected=0}
            OfficeTool(if(preview)uiLabel("Edit","Sunting") else uiLabel("Preview","Pratonton"),"play",selected=preview,enabled=slides.isNotEmpty()){preview=!preview}
            OfficeTool(uiLabel("Previous","Sebelum"),enabled=index>0){current=index-1;selected=0}
            OfficeTool(uiLabel("Next","Seterusnya"),enabled=index<slides.lastIndex){current=index+1;selected=0}
            if(!preview){
                OfficeTool(uiLabel("Move back","Undur"),enabled=index>0){change{OfficeDraft.arrangedDeck(OfficeWorkspaceModel.move(slides,index,index-1))};current=index-1}
                OfficeTool(uiLabel("Move forward","Maju"),enabled=index<slides.lastIndex){change{OfficeDraft.arrangedDeck(OfficeWorkspaceModel.move(slides,index,index+1))};current=index+1}
                OfficeTool(if(remove)uiLabel("Confirm delete","Sahkan buang") else uiLabel("Delete slide","Buang slaid"),enabled=slides.isNotEmpty()){if(remove){change{OfficeDraft.arrangedDeck(slides.filterIndexed{i,_->i!=index})};remove=false;current=(index-1).coerceAtLeast(0)}else remove=true}
                if(remove)OfficeTool(uiLabel("Cancel","Batal")){remove=false}
            }
        }
        if(slides.isEmpty()){
            Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){
                AksaraText(uiLabel("Add a slide to begin","Tambah slaid untuk bermula"))
            }
        }else{
            Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){
                OfficeSlidePreview(objects,if(preview)-1 else chosen,Modifier.fillMaxWidth().aspectRatio(16f/9f).testTag("office-slide-canvas")){if(!preview)selected=it}
            }
            if(!preview&&active!=null){
                OfficeInput(active.text,{if(!busy&&it.length<=32_767)replace(active.copy(text=it))},uiLabel("Selected text box","Kotak teks dipilih"),Modifier.fillMaxWidth().heightIn(min=40.dp,max=100.dp).testTag("office-slide-object"),singleLine=false)
                OfficeToolbar{
                    OfficeTool(uiLabel("+ Text box","+ Kotak teks"),enabled=!busy&&objects.size<OfficeWorkspaceModel.MAX_OBJECTS){saveObjects(objects+OfficeSlideObject("",160,150,680,180));selected=objects.size}
                    OfficeTool(uiLabel("Bold","Tebal"),selected=active.bold,enabled=!busy){replace(active.copy(bold=!active.bold))}
                    OfficeTool(uiLabel("Left","Kiri"),enabled=!busy){replace(active.shift(-35,0))}
                    OfficeTool(uiLabel("Right","Kanan"),enabled=!busy){replace(active.shift(35,0))}
                    OfficeTool(uiLabel("Up","Atas"),enabled=!busy){replace(active.shift(0,-35))}
                    OfficeTool(uiLabel("Down","Bawah"),enabled=!busy){replace(active.shift(0,35))}
                    OfficeTool(uiLabel("Wider","Lebar"),enabled=!busy){replace(active.resize(40,0))}
                    OfficeTool(uiLabel("Narrower","Sempit"),enabled=!busy){replace(active.resize(-40,0))}
                    OfficeTool(uiLabel("Taller","Tinggi"),enabled=!busy){replace(active.resize(0,40))}
                    OfficeTool(uiLabel("Shorter","Rendah"),enabled=!busy){replace(active.resize(0,-40))}
                    OfficeTool(uiLabel("Remove box","Buang kotak"),enabled=!busy&&objects.size>1){saveObjects(objects.filterIndexed{i,_->i!=chosen});selected=(chosen-1).coerceAtLeast(0)}
                }
            }
            LazyRow(Modifier.fillMaxWidth().testTag("office-slide-thumbnails"),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                itemsIndexed(slides){i,p->
                    Column(Modifier.width(106.dp).clickable{current=i;selected=0},horizontalAlignment=Alignment.CenterHorizontally){
                        OfficeSlidePreview(p,-1,Modifier.fillMaxWidth().aspectRatio(16f/9f).border(if(index==i)1.5.dp else .5.dp,if(index==i)uiIconAccent() else AksaraUnifiedGlass.secondary.copy(alpha=.3f)),thumbnail=true){}
                        AksaraText((i+1).toString(),size=11f)
                    }
                }
            }
        }
    }
}
@Composable private fun OfficeSlidePreview(objects:List<OfficeSlideObject>,selected:Int,modifier:Modifier,thumbnail:Boolean=false,onSelect:(Int)->Unit){
    AksaraGlassSurface(modifier,radius=4.dp,role=LiquidGlassRole.Content){
        BoxWithConstraints(Modifier.fillMaxSize()){
            val w=maxWidth;val h=maxHeight
            objects.forEachIndexed{i,box->
                Box(Modifier.offset(w*(box.x/1000f),h*(box.y/1000f)).width(w*(box.width/1000f)).height(h*(box.height/1000f))
                    .then(if(!thumbnail)Modifier.clickable{onSelect(i)} else Modifier)
                    .then(if(selected==i)Modifier.border(1.dp,uiIconAccent()) else Modifier)
                    .padding(if(thumbnail)1.dp else 3.dp)){
                    AksaraText(box.text.ifEmpty{if(selected==i)uiLabel("Text","Teks") else ""},size=if(thumbnail){if(box.bold)8f else 6f}else if(box.bold)19f else 15f,
                        weight=if(box.bold)650 else 400,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}
