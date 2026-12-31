package my.aksara.nativeapp.feature.explore

import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import my.aksara.nativeapp.feature.today.TodayRepository
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.platform.DocxTextExtractor
import my.aksara.nativeapp.core.platform.DocxWriter
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraGlobalSelector
import my.aksara.nativeapp.feature.dashboard.dashboardModule
import my.aksara.nativeapp.feature.studio.StudioEditor
import my.aksara.nativeapp.feature.writing.*
import java.io.File

@Composable private fun Action(en:String,ms:String,enabled:Boolean=true,run:()->Unit){
    AksaraButton(uiLabel(en,ms),run,Modifier.fillMaxWidth(),enabled=enabled)
}

@Composable private fun Field(value:String,label:String,lines:Int=1,change:(String)->Unit){
    AksaraText(label,weight=600)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp){
        BasicTextField(value,change,Modifier.fillMaxWidth().padding(12.dp).semantics{contentDescription=label},
            minLines=lines,maxLines=if(lines==1)1 else 14,singleLine=lines==1,
            textStyle=AksaraTypography.style(15f,22f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),
            cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
    }
}

private class Work(private val scope:CoroutineScope,private val failed:String,private val done:String){
    var busy by mutableStateOf(false)
    var message by mutableStateOf("")
    private var job:Job?=null
    fun cancel(){job?.cancel()}
    fun run(block:suspend ()->Unit){
        if(busy)return
        busy=true
        message=""
        job=scope.launch {
            try{block();if(message.isEmpty())message=done}
            catch(e:CancellationException){throw e}
            catch(_:Exception){message=failed}
            finally{busy=false}
        }
    }
}

@Composable internal fun ExploreApp(initial:String,reply:()->String,compose:(String)->Unit,speak:(String)->Unit,sendClassroom:(String)->Boolean,replyFor:(String)->String,chatReady:Boolean,onClose:()->Unit){
    val scope=rememberCoroutineScope()
    val failure=uiLabel("Could not complete this action. Check the source and try again.","Tindakan gagal. Semak sumber dan cuba lagi.")
    val done=uiLabel("Done","Selesai")
    val work=remember(scope){Work(scope,failure,done)}
    var page by remember(initial){mutableStateOf(initial)}
    var office by remember{mutableStateOf(OfficeDraft())}
    var study by remember{mutableStateOf("")}
    fun send(to:String,text:String){
        if(to=="office")office=if(page in setOf("world","learning")&&'\t' in text)
            runCatching{OfficeDraft.grid(OfficeGrid.parse(text))}.getOrElse{OfficeDraft(body=text)}
            else OfficeDraft(body=text) else study=text
        work.message=""
        page=to
    }
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,expanded=true){
        Column(Modifier.fillMaxSize().imePadding().padding(16.dp)){
            AksaraDialogHeader(requireNotNull(dashboardModule(page)).primary,onClose)
            if(work.busy)Action("Cancel","Batal"){work.cancel()}
            if(work.message.isNotBlank())AksaraText(work.message)
            key(page){
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp)){
                    if(page=="office"){
                        Action("Import last Chat answer","Import jawapan Chat terakhir",!work.busy){
                            work.run{send(page,reply().also{require(it.isNotBlank())})}
                        }
                    }
                    when(page){
                        "office"->Office(work,office,{office=it},compose,reply){send("learning",it)}
                        "learning"->Learning(work,study,{study=it},compose,speak,reply,sendClassroom,replyFor,chatReady){send("office",it)}
                        "world"->World(work,compose,{send("learning",it)}){send("office",it)}
                        "video"->Video(work,compose,reply){send("office",it)}
                    }
                }
            }
        }
    }
}

@Composable private fun Sources(work:Work,accept:(String)->Unit,acceptDraft:((OfficeDraft)->Unit)?=null){
    val context=LocalContext.current
    var drafts by remember{mutableStateOf<List<WritingDocument>>(emptyList())}
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null)work.run{
            val draft=withContext(Dispatchers.IO){
                val resolver=context.contentResolver
                val bytes=ExploreStore.bytes(requireNotNull(resolver.openInputStream(uri)),3_600_000)
                if(bytes.size>=2&&bytes[0]==80.toByte()&&bytes[1]==75.toByte())
                    OfficeFiles.readDraft(bytes)?:OfficeDraft(body=DocxTextExtractor.extract(bytes,1_000_000))
                else {
                    val name=resolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0).orEmpty() else ""}.orEmpty().lowercase(java.util.Locale.ROOT)
                    val mime=resolver.getType(uri).orEmpty()
                    val text=when {
                        bytes.size>=2&&bytes[0]==0xff.toByte()&&bytes[1]==0xfe.toByte()->bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16LE)
                        bytes.size>=2&&bytes[0]==0xfe.toByte()&&bytes[1]==0xff.toByte()->bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16BE)
                        else->bytes.decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF")
                    }
                    when{
                        name.endsWith(".csv")||mime=="text/csv"->OfficeDraft.grid(OfficeGrid.csv(text){ensureActive()})
                        name.endsWith(".tsv")||mime=="text/tab-separated-values"->OfficeDraft.grid(OfficeGrid.parse(text,check={ensureActive()}))
                        else->OfficeDraft(body=text)
                    }
                }
            }
            if(acceptDraft!=null)acceptDraft(draft) else accept(draft.asText())
        }
    }
    Action("Open DOCX, XLSX, PPTX or text","Buka DOCX, XLSX, PPTX atau teks",!work.busy){picker.launch(arrayOf(DocxWriter.MIME,"text/*","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","application/vnd.openxmlformats-officedocument.presentationml.presentation"))}
    Action("Typewriter drafts","Draf Typewriter",!work.busy){
        work.run{drafts=WritingDrafts.read(context).documents.filterNot{it.poem}}
    }
    drafts.forEach{draft->
        val title=draft.displayTitle(uiLabel("Untitled","Tanpa tajuk"))
        AksaraButton(title,{val text=WritingText.plain(draft.sheets);if(acceptDraft!=null)acceptDraft(OfficeDraft(body=text)) else accept(text);drafts=emptyList()},Modifier.fillMaxWidth())
    }
}

@Composable private fun Save(work:Work,id:String,text:String,accept:(String)->Unit){
    val context=LocalContext.current
    Action("Save or replace local copy","Simpan atau ganti salinan setempat",!work.busy&&text.isNotBlank()){
        work.run{withContext(Dispatchers.IO){ExploreStore.save(context,id,text)}}
    }
    Action("Open saved copy","Buka salinan tersimpan",!work.busy){
        work.run{accept(withContext(Dispatchers.IO){ExploreStore.read(context,id)}.also{require(it.isNotBlank())})}
    }
}

@Composable private fun Office(work:Work,draft:OfficeDraft,change:(OfficeDraft)->Unit,compose:(String)->Unit,reply:()->String,study:(String)->Unit){
    val context=LocalContext.current
    val text=draft.asText()
    fun export(uri:Uri?,format:String){
        if(uri==null)return
        val snapshot=draft
        work.run{OfficeTransfer.export(context,uri,snapshot,format)}
    }
    val document=uiLabel("Document","Dokumen")
    val spreadsheet=uiLabel("Spreadsheet","Hamparan")
    val presentation=uiLabel("Presentation","Pembentangan")
    val modes=listOf(document,spreadsheet,presentation)
    AksaraGlobalSelector(modes,modes[draft.mode.ordinal],enabled=!work.busy){label->
        val next=OfficeMode.entries[modes.indexOf(label)]
        work.run{change(withContext(Dispatchers.Default){draft.switch(next)})}
    }
    Sources(work,{change(OfficeDraft(body=it))},acceptDraft=change)
    AksaraText(uiLabel("New editable copies. Imported sheets use the first worksheet and literal values; complex layouts and formulas are not executed.",
        "Salinan baharu boleh disunting. Hamparan diimport menggunakan helaian pertama dan nilai literal; susun atur kompleks serta formula tidak dijalankan."),size=12f)
    when(draft.mode){
        OfficeMode.DOCUMENT->Field(text,document,8){change(OfficeDraft(body=it))}
        OfficeMode.SPREADSHEET->OfficeSpreadsheet(work,draft,change)
        OfficeMode.PRESENTATION->OfficePresentation(work,draft,change)
    }
    var goal by remember{mutableStateOf("")}
    var proposal by remember{mutableStateOf<Pair<OfficeEditPlan.Request,OfficeDraft>?>(null)}
    Field(goal,uiLabel("AI edit goal","Matlamat suntingan AI")){goal=it}
    AksaraText(uiLabel("Draft sends the current Office content to Chat only when you send the message. Review the suggested copy before applying.",
        "Draf menghantar kandungan Office ke Chat hanya apabila mesej dihantar. Semak cadangan sebelum digunakan."),size=12f)
    if(draft.body.length>60_000)AksaraText(uiLabel("Select a smaller copy for a single reviewed AI edit.","Pilih salinan lebih kecil untuk satu suntingan AI disemak."),size=12f)
    Action("Draft Office edit in Chat","Draf suntingan Office dalam Chat",!work.busy&&goal.isNotBlank()&&draft.body.isNotBlank()&&draft.body.length<=60_000){
        val snapshot=draft;val desired=goal
        work.run{
            val request=OfficeEditPlan.request(snapshot)
            withContext(Dispatchers.IO){ExploreStore.save(context,"office-plan",request.save())}
            compose(OfficeEditPlan.prompt(request,desired))
        }
    }
    Action("Review AI edit from Chat","Semak suntingan AI dari Chat",!work.busy){
        work.run{
            val request=withContext(Dispatchers.IO){OfficeEditPlan.restore(ExploreStore.read(context,"office-plan"))}
            val base=if(draft.body.isEmpty())request.draft else draft
            val raw=reply()
            val suggested=withContext(Dispatchers.Default){OfficeEditPlan.parse(raw,request,base)}
            if(draft.body.isEmpty())change(base)
            proposal=request to suggested
        }
    }
    proposal?.let{(request,suggested)->
        AksaraText(uiLabel("Suggested Office copy","Salinan Office dicadangkan"),weight=600)
        AksaraText(suggested.asText())
        Action("Apply proposed Office edit","Guna cadangan suntingan Office",!work.busy){
            work.run{
                require(OfficeEditPlan.fingerprint(draft)==request.fingerprint)
                change(suggested);proposal=null
                withContext(Dispatchers.IO){ExploreStore.save(context,"office-plan","")}
            }
        }
        Action("Discard Office proposal","Buang cadangan Office",!work.busy){proposal=null}
    }
    val doc=rememberLauncherForActivityResult(CreateDocument(DocxWriter.MIME)){export(it,"docx")}
    val table=rememberLauncherForActivityResult(CreateDocument("text/tab-separated-values")){export(it,"tsv")}
    Action("Save or replace local copy","Simpan atau ganti salinan setempat",!work.busy&&draft.body.isNotBlank()){
        val value=draft.saved();work.run{withContext(Dispatchers.IO){ExploreStore.save(context,"office",value)}}
    }
    Action("Open saved copy","Buka salinan tersimpan",!work.busy){
        work.run{change(withContext(Dispatchers.IO){OfficeDraft.restore(ExploreStore.read(context,"office").also{require(it.isNotBlank())})})}
    }
    Action("Export DOCX","Eksport DOCX",!work.busy&&text.isNotBlank()){doc.launch("Aksara.docx")}
    Action("Export tab-separated table","Eksport jadual tab",!work.busy&&text.isNotBlank()){table.launch("Aksara.tsv")}
    val formats=mapOf("xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "pdf" to "application/pdf","md" to "text/markdown","html" to "text/html")
    formats.forEach{(ext,mime)->key(ext){
        val save=rememberLauncherForActivityResult(CreateDocument(mime)){export(it,ext)}
        Action("Export "+ext.uppercase(),"Eksport "+ext.uppercase(),!work.busy&&text.isNotBlank()){save.launch("Aksara.$ext")}
    }}
    Action("Study in Learning","Belajar dalam Learning",!work.busy&&text.isNotBlank()){study(text)}
}

@Composable private fun OfficeSpreadsheet(work:Work,draft:OfficeDraft,change:(OfficeDraft)->Unit){
    val rows=remember(draft){draft.rows()}
    var startRow by remember{mutableIntStateOf(0)}
    var startCol by remember{mutableIntStateOf(0)}
    var address by remember{mutableStateOf("A1")}
    var value by remember{mutableStateOf("")}
    var header by remember{mutableStateOf(true)}
    val displayedRows=maxOf(rows.size,1)
    val displayedCols=maxOf(rows.maxOfOrNull{it.size}?:1,4)
    AksaraText("${rows.size} × ${rows.maxOfOrNull{it.size}?:0}",weight=600)
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            AksaraText("#",Modifier.width(36.dp))
            for(c in startCol until minOf(startCol+4,OfficeGrid.MAX_COLS))AksaraText(OfficeGrid.columnLabel(c),Modifier.width(100.dp),weight=600)
        }
        for(r in startRow until minOf(startRow+8,maxOf(displayedRows,startRow+1)))Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
            AksaraText((r+1).toString(),Modifier.width(36.dp))
            for(c in startCol until minOf(startCol+4,OfficeGrid.MAX_COLS)){
                val here=rows.getOrNull(r)?.getOrNull(c).orEmpty()
                AksaraButton(here.ifEmpty{"·"},{address=OfficeGrid.columnLabel(c)+(r+1);value=here},Modifier.width(100.dp),height=42.dp,enabled=!work.busy)
            }
        }
    }
    if(startRow>0)Action("Previous rows","Baris sebelumnya"){startRow=(startRow-8).coerceAtLeast(0)}
    if(startRow+8<displayedRows)Action("Next rows","Baris seterusnya"){startRow+=8}
    if(startCol>0)Action("Previous columns","Lajur sebelumnya"){startCol=(startCol-4).coerceAtLeast(0)}
    if(startCol+4<displayedCols)Action("Next columns","Lajur seterusnya"){startCol+=4}
    Field(address,uiLabel("Cell address","Alamat sel")){address=it}
    Action("Load cell","Muat sel",!work.busy){
        work.run{val cell=OfficeGrid.address(address);value=rows.getOrNull(cell.row)?.getOrNull(cell.column).orEmpty();startRow=cell.row/8*8;startCol=cell.column/4*4}
    }
    Field(value,uiLabel("Cell value","Nilai sel"),3){value=it}
    var calculation by remember(value,draft){mutableStateOf("")}
    Action("Calculate numeric preview","Kira pratonton nombor",!work.busy&&value.startsWith("=")){
        work.run{calculation=withContext(Dispatchers.Default){OfficeCalculation.calculate(value,rows)}}
    }
    if(calculation.isNotBlank()){
        AksaraText(calculation,weight=600)
        Action("Use result as literal value","Guna hasil sebagai nilai literal",!work.busy){value=calculation}
    }
    Action("Apply cell","Guna sel",!work.busy){
        work.run{val cell=OfficeGrid.address(address);val input=value;change(withContext(Dispatchers.Default){OfficeDraft.grid(OfficeGrid.edit(rows,cell,input))});startRow=cell.row/8*8;startCol=cell.column/4*4}
    }
    Action(if(header)"First row is header" else "No header",if(header)"Baris pertama ialah pengepala" else "Tiada pengepala"){header=!header}
    Action("Sort selected column A–Z","Isih lajur dipilih A–Z",!work.busy&&rows.size>1){
        work.run{val column=OfficeGrid.address(address).column;val hasHeader=header;change(withContext(Dispatchers.Default){OfficeDraft.grid(OfficeGrid.sort(rows,column,true,hasHeader))})}
    }
    Action("Sort selected column Z–A","Isih lajur dipilih Z–A",!work.busy&&rows.size>1){
        work.run{val column=OfficeGrid.address(address).column;val hasHeader=header;change(withContext(Dispatchers.Default){OfficeDraft.grid(OfficeGrid.sort(rows,column,false,hasHeader))})}
    }
}

@Composable private fun OfficePresentation(work:Work,draft:OfficeDraft,change:(OfficeDraft)->Unit){
    val pages=remember(draft){draft.pages()}
    var current by remember{mutableIntStateOf(0)}
    val index=current.coerceIn(0,maxOf(0,pages.lastIndex))
    AksaraText(uiLabel("Slide","Slaid")+" ${if(pages.isEmpty())0 else index+1} / ${pages.size}",weight=600)
    val limit=uiLabel("Slide or deck exceeds the editable size.","Slaid atau dek melebihi saiz suntingan.")
    if(pages.isNotEmpty()){
        AksaraGlassSurface(Modifier.fillMaxWidth().aspectRatio(16f/9f),radius=12.dp){
            Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.Center){
                AksaraText(pages[index].substringBefore('\n'),size=18f,weight=600)
                val body=pages[index].substringAfter('\n',"")
                if(body.isNotBlank())AksaraText(body,size=14f)
            }
        }
    }
    Field(pages.getOrNull(index).orEmpty(),uiLabel("Slide text","Teks slaid"),6){value->
        runCatching{OfficeDraft.deck(if(pages.isEmpty())listOf(value)else pages.toMutableList().apply{set(index,value)})}.onSuccess(change).onFailure{work.message=limit}
    }
    Action("Add slide","Tambah slaid",!work.busy){work.run{change(OfficeDraft.deck(pages+""));current=pages.size}}
    if(index>0)Action("Previous slide","Slaid sebelumnya"){current=index-1}
    if(index<pages.lastIndex)Action("Next slide","Slaid seterusnya"){current=index+1}
    if(index>0)Action("Move slide up","Naikkan slaid",!work.busy){change(OfficeDraft.deck(pages.toMutableList().apply{add(index-1,removeAt(index))}));current=index-1}
    if(index<pages.lastIndex)Action("Move slide down","Turunkan slaid",!work.busy){change(OfficeDraft.deck(pages.toMutableList().apply{add(index+1,removeAt(index))}));current=index+1}
    if(pages.isNotEmpty())Action("Remove slide","Buang slaid",!work.busy){change(OfficeDraft.deck(pages.filterIndexed{i,_->i!=index}));current=(index-1).coerceAtLeast(0)}
}

@Composable private fun Learning(work:Work,text:String,change:(String)->Unit,compose:(String)->Unit,
    speak:(String)->Unit,reply:()->String,sendClassroom:(String)->Boolean,replyFor:(String)->String,chatReady:Boolean,report:(String)->Unit){
    var attempt by remember{mutableStateOf<StudyAttempt?>(null)}
    val context=LocalContext.current
    val active=attempt
    val latestText by rememberUpdatedState(text)
    if(active==null){
        Action("Resume saved quiz","Sambung kuiz tersimpan",!work.busy){
            work.run{
                val (notes,restored)=withContext(Dispatchers.IO){
                    StudyAttempt.restore(ExploreStore.read(context,"attempt"))
                }
                change(notes)
                attempt=restored
            }
        }
        Action("Import last Chat answer","Import jawapan Chat terakhir",!work.busy){
            work.run{change(reply().also{require(it.isNotBlank())})}
        }
        Sources(work,change)
        Action("Open saved Office document","Buka dokumen Office tersimpan",!work.busy){
            work.run{change(withContext(Dispatchers.IO){OfficeDraft.restore(ExploreStore.read(context,"office")).asText()}.also{require(it.isNotBlank())})}
        }
        Field(text,uiLabel("Topic, notes or question :: answer pairs","Topik, nota atau pasangan soalan :: jawapan"),6,change)
        Save(work,"learning",text,change)
        val request=uiLabel(
            "Teach the topic below in short lessons. Give an example and a worked explanation. Then write five distinct questions, one per line as question :: answer, with distinct short answers. No tables or code blocks.",
            "Ajar topik di bawah dalam pelajaran pendek. Beri contoh dan huraikan langkah penyelesaian. Kemudian tulis lima soalan berbeza, satu per baris dalam format soalan :: jawapan dengan jawapan pendek yang berbeza. Elakkan jadual dan blok kod.")
        Action("Draft course request in Chat","Draf permintaan kursus dalam Chat",!work.busy&&text.isNotBlank()){
            compose(request+"\n"+text)
        }
        ClassroomPanel(work,text,sendClassroom,replyFor,chatReady,speak,report)
        if(text.isNotBlank())Course(work,text,speak,report)
        val hint=uiLabel("Use two different note lines or unique questions with at least two different answers.",
            "Guna dua baris nota berbeza atau soalan unik dengan sekurang-kurangnya dua jawapan berbeza.")
        Action("Start quiz","Mula kuiz",!work.busy&&text.isNotBlank()){
            work.run{
                try{
                    val next=withContext(Dispatchers.Default){StudyAttempt(LearningMaterial.questions(text))}
                    if(latestText==text)attempt=next
                }catch(e:IllegalArgumentException){work.message=hint}
            }
        }
    }else{
        val missed=remember(active){active.missed}
        val n=active.answers.size
        val q=active.current
        DisposableEffect(active){onDispose{speak("")}}
        AksaraText(uiLabel("Round","Pusingan")+" ${active.round}   ·   $n / ${active.order.size}")
        if(n>0)AksaraText(uiLabel("Score","Skor")+"  ${n-missed.size} / $n",weight=600)
        if(q!=null){
            AksaraText(q.prompt,size=18f,weight=600)
            q.options.forEach{(key,value)->
                AksaraText("$key   $value",Modifier.fillMaxWidth().aksaraBouncyClick(enabled=!work.busy){
                    if(attempt===active){attempt=active.answer(key);work.message=""}
                }.padding(12.dp))
            }
            Action("Listen to question and options","Dengar soalan dan pilihan"){
                speak(q.prompt+"\n"+q.options.entries.joinToString("\n"){it.key+". "+it.value})
            }
            Action("Stop reading","Henti bacaan"){speak("")}
        }else{
            if(missed.isEmpty())AksaraText(uiLabel("All answers correct","Semua jawapan betul"),weight=600)
            else Action("Retry missed questions","Ulang soalan yang salah",!work.busy){
                attempt=active.retry()
                work.message=""
            }
            Action("Send results to Office","Hantar keputusan ke Office",!work.busy){
                report(ExploreEngines.table(listOf(listOf("Question","Answer","Key"))+active.answers.indices.map(active::result)))
            }
        }
        Action("Save or replace quiz progress","Simpan atau ganti kemajuan kuiz",!work.busy){
            work.run{withContext(Dispatchers.IO){ExploreStore.save(context,"attempt",active.save(text))}}
        }
        Action("Return to notes","Kembali ke nota",!work.busy){attempt=null;work.message=""}
        if(q==null&&missed.isNotEmpty()){
            val intro=uiLabel("Explain this mistake step by step, then ask a similar question.",
                "Terangkan kesilapan ini langkah demi langkah, kemudian tanya soalan yang serupa.")
            val mine=uiLabel("Your answer","Jawapan kau")
            val correct=uiLabel("Answer key","Skema jawapan")
            for(i in missed){
                val (question,answer,key)=active.result(i)
                val review="$question\n$mine — $answer\n$correct — $key"
                AksaraText(review)
                Action("Draft a question in Chat","Draf soalan dalam Chat",!work.busy){compose(intro+"\n"+review)}
            }
        }
    }
}

@Composable private fun ClassroomPanel(work:Work,topic:String,send:(String)->Boolean,replyFor:(String)->String,
    chatReady:Boolean,speak:(String)->Unit,report:(String)->Unit){
    val context=LocalContext.current
    val currentSend by rememberUpdatedState(send)
    var classroom by remember{mutableStateOf<Classroom?>(null)}
    var shown by remember{mutableStateOf(false)}
    Action("AI classroom","Bilik darjah AI"){shown=!shown}
    if(!shown)return
    val active=classroom
    suspend fun persist(next:Classroom){
        withContext(Dispatchers.IO){ExploreStore.save(context,"classroom",next.save())}
        classroom=next
    }
    if(active==null){
        Action("Resume classroom","Sambung bilik darjah",!work.busy){
            work.run{classroom=withContext(Dispatchers.IO){Classroom.restore(ExploreStore.read(context,"classroom"))}}
        }
        Action("Start or replace classroom","Mula atau ganti bilik darjah",!work.busy&&topic.isNotBlank()){
            work.run{persist(Classroom(topic))}
        }
        return
    }
    AksaraText(uiLabel("Round","Pusingan")+" "+active.round+" · "+active.stage.name,weight=600)
    AksaraText(active.topic)
    if(active.teacher.isNotBlank()){
        AksaraText(uiLabel("AI Teacher","Guru AI"),weight=600)
        AksaraText(active.teacher)
        Action("Listen to teacher","Dengar guru"){speak(active.teacher)}
        AksaraText(active.question,weight=600)
    }
    if(active.learner.isNotBlank()){
        AksaraText(uiLabel("Your response","Jawapan kau"),weight=600)
        AksaraText(active.learner)
    }
    if(active.peer.isNotBlank()){
        AksaraText(uiLabel("AI Peer","Rakan AI"),weight=600)
        AksaraText(active.peer)
        Action("Listen to peer","Dengar rakan"){speak(active.peer)}
    }
    if(active.recap.isNotBlank()){
        AksaraText(uiLabel("AI Assessment","Penilaian AI"),weight=600)
        AksaraText(active.recap)
        AksaraText(uiLabel("Next lesson","Pelajaran berikutnya")+": "+active.nextTopic)
        Action("Listen to assessment","Dengar penilaian"){speak(active.recap)}
    }
    DisposableEffect(Unit){onDispose{speak("")}}
    when(active.stage){
        Classroom.Stage.LEARNER->{
            var answer by remember(active.round){mutableStateOf("")}
            Field(answer,uiLabel("Your reasoning","Alasan kau"),4){answer=it}
            Action("Submit your response","Hantar jawapan kau",!work.busy&&answer.isNotBlank()){
                work.run{persist(active.submit(answer))}
            }
        }
        Classroom.Stage.COMPLETE->Action("Start next adaptive lesson","Mulakan pelajaran adaptif berikutnya",!work.busy){
            work.run{persist(active.next())}
        }
        else->{
            val response=if(active.token.isEmpty())"" else replyFor(active.prompt())
            AksaraText(uiLabel("Each role sends the current topic and completed classroom turns through Chat. No automatic submission.",
                "Setiap peranan menghantar topik dan respons kelas melalui Chat. Tiada penghantaran automatik."),size=12f)
            if(active.token.isNotEmpty()&&response.isNotBlank()){
                Action("Accept completed role response","Terima respons peranan lengkap",!work.busy){
                    work.run{persist(active.receive(response))}
                }
            }else{
                Action(if(active.token.isEmpty())"Send role to Chat" else "Retry role in Chat",
                    if(active.token.isEmpty())"Hantar peranan ke Chat" else "Cuba semula peranan dalam Chat",
                    !work.busy&&chatReady){
                    work.run{
                        val next=active.request()
                        persist(next)
                        require(currentSend(next.prompt()))
                    }
                }
                if(active.token.isNotEmpty())AksaraText(uiLabel("Waiting for a matching completed Chat response","Menunggu respons Chat lengkap yang sepadan"))
                if(!chatReady)AksaraText(uiLabel("Wait for Chat or clear an unsent draft and attachments.","Tunggu Chat atau kosongkan draf dan lampiran belum dihantar."),size=12f)
            }
        }
    }
    Action("Send classroom record to Office","Hantar rekod kelas ke Office",!work.busy){report(active.summary())}
    Action("Close classroom","Tutup bilik darjah",!work.busy){classroom=null;speak("")}
}

@Composable private fun World(work:Work,compose:(String)->Unit,learn:(String)->Unit,report:(String)->Unit){
    val context=LocalContext.current
    var snapshot by remember{mutableStateOf<WorldSnapshot?>(null)}
    var days by remember{mutableIntStateOf(1)}
    var filter by remember{mutableStateOf("")}
    var threshold by remember{mutableStateOf("2.5")}
    var depth by remember{mutableStateOf("All")}
    var radius by remember{mutableStateOf("")}
    var globe by remember{mutableStateOf(true)}
    var lat by remember{mutableStateOf("3.139")}
    var lon by remember{mutableStateOf("101.687")}
    var weather by remember(lat,lon){mutableStateOf("")}
    var land by remember{mutableStateOf<List<List<WorldLand.Point>>>(emptyList())}
    LaunchedEffect(Unit){
        land=withContext(Dispatchers.IO){context.assets.open("world/ne_110m_land.geojson").bufferedReader().use{WorldLand.rings(it.readText())}}
    }
    val active=snapshot
    val validThreshold=threshold.toDoubleOrNull()?.takeIf{it in 2.5..10.0}
    val validRadius=radius.toDoubleOrNull()?.takeIf{it in 1.0..20_050.0}
    val centerLat=lat.toDoubleOrNull()?.takeIf{it in -90.0..90.0}
    val centerLon=lon.toDoubleOrNull()?.takeIf{it in -180.0..180.0}
    val filterValid=validThreshold!=null&&(radius.isBlank()||(validRadius!=null&&centerLat!=null&&centerLon!=null))
    val rows=remember(active,filter,threshold,depth,radius,lat,lon){
        if(active==null||!filterValid)emptyList() else WorldSnapshot.select(active.events,filter,requireNotNull(validThreshold),depth,centerLat,centerLon,validRadius)
    }
    var visible by remember(rows){mutableIntStateOf(12)}
    AksaraText(uiLabel("USGS earthquakes · M2.5+","Gempa USGS · M2.5+"),weight=600)
    val dayLabels=listOf(uiLabel("24 hours","24 jam"),uiLabel("7 days","7 hari"),uiLabel("30 days","30 hari"))
    val coverage=listOf(1,7,30)
    AksaraGlobalSelector(dayLabels,dayLabels[coverage.indexOf(days)],enabled=!work.busy){days=coverage[dayLabels.indexOf(it)]}
    Action("Open offline snapshot","Buka rekod luar talian",!work.busy){
        work.run{
            val saved=withContext(Dispatchers.IO){
                WorldSnapshot.restore(ExploreStore.read(context,"events")).also{it.events}
            }
            snapshot=saved
            if(saved.days in coverage)days=saved.days
        }
    }
    Action("Refresh from USGS","Muat semula daripada USGS",!work.busy){
        val selectedDays=days
        work.run{
            val next=withContext(Dispatchers.IO){
                val data=ExploreStore.snapshot(selectedDays)
                ensureActive()
                WorldSnapshot(System.currentTimeMillis(),selectedDays,data).also{
                    it.events
                    ensureActive()
                    ExploreStore.save(context,"events",it.save())
                }
            }
            snapshot=next
        }
    }
    Field(lat,uiLabel("Latitude","Latitud")){lat=it}
    Field(lon,uiLabel("Longitude","Longitud")){lon=it}
    if(active==null&&land.isNotEmpty())Globe(emptyList(),centerLat,centerLon,land)
    if(active!=null){
        AksaraText(active.status(System.currentTimeMillis())+" · ${rows.size} / ${active.events.size}")
        Field(filter,uiLabel("Filter by place","Tapis lokasi")){filter=it}
        Field(threshold,uiLabel("Minimum magnitude","Magnitud minimum")){threshold=it}
        Field(radius,uiLabel("Radius km (blank = worldwide)","Radius km (kosong = seluruh dunia)")){radius=it}
        val depthOptions=listOf("All","Shallow","Intermediate","Deep","Unknown")
        AksaraGlobalSelector(depthOptions,depth,enabled=!work.busy,horizontalScroll=true){depth=it}
        if(!filterValid)AksaraText(uiLabel("Enter valid magnitude, radius and coordinates.","Masukkan magnitud, radius dan koordinat sah."))
        val ink=uiTextColor(AksaraUnifiedGlass.primary)
        Action("Globe / flat map","Glob / peta rata"){globe=!globe}
        if(globe)Globe(rows,centerLat,centerLon,land)
        else Canvas(Modifier.fillMaxWidth().aspectRatio(2f)){
            fun point(a:Double,b:Double)=Offset(((b+180)*size.width/360).toFloat(),((90-a)*size.height/180).toFloat())
            for(i in 0..12)drawLine(ink.copy(alpha=.2f),Offset(size.width*i/12,0f),Offset(size.width*i/12,size.height))
            for(i in 0..6)drawLine(ink.copy(alpha=.2f),Offset(0f,size.height*i/6),Offset(size.width,size.height*i/6))
            land.forEach{ring->ring.zipWithNext().forEach{(a,b)->
                if(kotlin.math.abs(a.lon-b.lon)<=180)drawLine(ink.copy(alpha=.4f),point(a.lat,a.lon),point(b.lat,b.lon),1.dp.toPx())
            }}
            rows.forEach{e->drawCircle(ink,e.mag.toFloat().dp.toPx(),point(e.lat,e.lon))}
        }
        AksaraText("Natural Earth 1:110m · USGS",size=12f)
        Action("Send table to Office","Hantar jadual ke Office",!work.busy&&filterValid){
            work.run{val table=withContext(Dispatchers.Default){active.table(rows,System.currentTimeMillis())};report(table)}
        }
        Action("Study locations in Learning","Belajar lokasi dalam Learning",!work.busy&&rows.size>=2){
            learn(active.status(System.currentTimeMillis())+"\n"+rows.take(150).joinToString("\n"){it.place+" ("+it.row().first()+")\t"+it.lat+", "+it.lon})
        }
        val analyze=uiLabel("Analyze the selected USGS earthquake observations. Distinguish observations from inference; do not predict future earthquakes. Explain geography, depth and magnitude and identify missing or stale data.",
            "Analisis pemerhatian gempa USGS terpilih. Bezakan pemerhatian dan inferens; jangan ramal gempa akan datang. Huraikan geografi, kedalaman dan magnitud, serta data hilang atau lapuk.")
        Action("Analyze selected data in Chat","Analisis data terpilih dalam Chat",!work.busy&&filterValid){
            compose(analyze+"\n"+active.status(System.currentTimeMillis())+"\n"+active.table(rows.take(150),System.currentTimeMillis()))
        }
        if(rows.isEmpty())AksaraText(uiLabel("No matching records in this snapshot","Tiada rekod sepadan dalam rekod ini"))
        rows.take(visible).forEach{e->
            AksaraText("M${e.mag}  ·  ${e.place}",Modifier.fillMaxWidth().aksaraBouncyClick{
                lat=e.lat.toString();lon=e.lon.toString()
            }.padding(vertical=10.dp),weight=600)
            AksaraText("${e.row().first()}  ·  ${e.lat}, ${e.lon} · "+(e.depth?.let{"$it km"}?:"—")+" · "+WorldSnapshot.depthBand(e.depth),size=12f)
        }
        if(visible<rows.size)Action("More","Lagi"){visible+=12}
    }
    Action("Check weather via Open-Meteo","Semak cuaca melalui Open-Meteo",!work.busy&&centerLat!=null&&centerLon!=null){
        val a=lat;val b=lon
        work.run{
            val location=android.location.Location("World").apply{
                latitude=a.toDouble().also{require(it in -90.0..90.0)}
                longitude=b.toDouble().also{require(it in -180.0..180.0)}
            }
            val feed=withContext(Dispatchers.IO){TodayRepository(context).weather(location)}
            val w=requireNotNull(feed.value)
            weather="Open-Meteo · "+feed.freshness.name+" · "+(feed.updatedAt?.let{java.time.Instant.ofEpochMilli(it)}?:"—")+
                "\n$a, $b\n${w.celsius} °C · ${w.windKmh} km/h"
        }
    }
    if(weather.isNotBlank()){
        AksaraText(weather)
        Action("Send weather to Office","Hantar cuaca ke Office"){report(weather)}
    }
    ThermalLayer(work,land,compose,report)
}

@Composable private fun ThermalLayer(work:Work,land:List<List<WorldLand.Point>>,compose:(String)->Unit,report:(String)->Unit){
    val context=LocalContext.current
    var thermal by remember{mutableStateOf<WorldThermal?>(null)}
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null)work.run{
            val imported=withContext(Dispatchers.IO){
                val bytes=ExploreStore.bytes(requireNotNull(context.contentResolver.openInputStream(uri)),8_000_000)
                val next=WorldThermal.parse(bytes.decodeToString(throwOnInvalidSequence=true),System.currentTimeMillis()){ensureActive()}
                ensureActive()
                ExploreStore.save(context,"thermal",next.save())
                next
            }
            thermal=imported
        }
    }
    AksaraText(uiLabel("NASA FIRMS · thermal anomalies","NASA FIRMS · anomali haba"),weight=600)
    Action("Import FIRMS CSV","Import CSV FIRMS",!work.busy){picker.launch(arrayOf("text/csv","text/plain","application/octet-stream"))}
    Action("Open saved thermal layer","Buka lapisan haba tersimpan",!work.busy){
        work.run{thermal=withContext(Dispatchers.IO){WorldThermal.restore(ExploreStore.read(context,"thermal"))}}
    }
    val active=thermal?:return
    AksaraText(active.status(),size=12f)
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    Canvas(Modifier.fillMaxWidth().aspectRatio(2f)){
        fun point(a:Double,b:Double)=Offset(((b+180)*size.width/360).toFloat(),((90-a)*size.height/180).toFloat())
        land.forEach{ring->for(i in 1 until ring.size){
            val a=ring[i-1];val b=ring[i]
            if(kotlin.math.abs(a.lon-b.lon)<=180)drawLine(ink.copy(alpha=.4f),point(a.lat,a.lon),point(b.lat,b.lon),1.dp.toPx())
        }}
        val max=active.bins.maxOfOrNull{it.count}?.coerceAtLeast(1)?:1
        active.bins.forEach{bin->
            val opacity=(.2f+.65f*kotlin.math.sqrt(bin.count.toFloat()/max)).coerceIn(0f,1f)
            drawRect(ink.copy(alpha=opacity),point(bin.lat+5.0,bin.lon.toDouble()),androidx.compose.ui.geometry.Size(size.width*5/360,size.height*5/180))
        }
    }
    Action("Send thermal summary to Office","Hantar ringkasan haba ke Office",!work.busy){
        work.run{report(withContext(Dispatchers.Default){active.table()})}
    }
    val prompt=uiLabel("Explain this user-imported NASA FIRMS aggregated thermal anomaly dataset. Clearly distinguish anomalies from confirmed fires and note limitations.",
        "Terangkan set anomali haba agregat NASA FIRMS yang diimport pengguna. Bezakan anomali dan kebakaran disahkan serta keterbatasannya.")
    Action("Analyze thermal summary in Chat","Analisis ringkasan haba dalam Chat",!work.busy){compose(prompt+"\n"+active.status()+"\n"+active.table(50))}
}

@Composable private fun Globe(events:List<ExploreEngines.Event>,lat:Double?,lon:Double?,land:List<List<WorldLand.Point>>){
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    var meridian by remember(lon){mutableDoubleStateOf(lon?.takeIf{it in -180.0..180.0}?:0.0)}
    var tilt by remember(lat){mutableDoubleStateOf(lat?.takeIf{it in -90.0..90.0}?:0.0)}
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(Unit){
        detectDragGestures{change,delta->
            change.consume()
            meridian-=delta.x*180.0/size.width
            tilt=(tilt+delta.y*180.0/size.height).coerceIn(-90.0,90.0)
        }
    }){
        val r=size.minDimension*.47f
        val origin=Offset(size.width/2,size.height/2)
        fun point(a:Double,b:Double)=ExploreEngines.globe(a,b,meridian,tilt)?.let{origin+Offset(it.first*r,it.second*r)}
        drawCircle(ink.copy(alpha=.07f),r,origin)
        fun grid(points:Iterable<Offset?>){
            var last:Offset?=null
            points.forEach{p->
                if(p!=null)last?.let{drawLine(ink.copy(alpha=.25f),it,p)}
                last=p
            }
        }
        for(i in -75..75 step 15)grid((-180..180 step 4).map{point(i.toDouble(),it.toDouble())})
        for(i in -180 until 180 step 15)grid((-90..90 step 3).map{point(it.toDouble(),i.toDouble())})
        land.forEach{ring->grid(ring.map{point(it.lat,it.lon)})}
        events.forEach{e->point(e.lat,e.lon)?.let{drawCircle(ink,e.mag.toFloat().dp.toPx(),it)}}
        if(lat!=null&&lon!=null)point(lat,lon)?.let{drawCircle(ink,9.dp.toPx(),it,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))}
    }
}

@Composable private fun Video(work:Work,compose:(String)->Unit,reply:()->String,report:(String)->Unit){
    val context=LocalContext.current
    var source by remember{mutableStateOf<Uri?>(null)}
    var player by remember{mutableStateOf<VideoView?>(null)}
    var duration by remember{mutableLongStateOf(0L)}
    var start by remember{mutableLongStateOf(0L)}
    var end by remember{mutableLongStateOf(0L)}
    var fps by remember{mutableDoubleStateOf(30.0)}
    var receipt by remember{mutableStateOf("")}
    var cuts by remember{mutableStateOf(emptyList<ClipExport.Cut>())}
    var soundtrack by remember{mutableStateOf<Uri?>(null)}
    var mute by remember{mutableStateOf(false)}
    var precise by remember{mutableStateOf(true)}
    var selected by remember{mutableIntStateOf(-1)}
    var pendingRange by remember{mutableStateOf<Pair<Long,Long>?>(null)}
    var previous by remember{mutableStateOf<List<ClipExport.Cut>?>(null)}
    var editGoal by remember{mutableStateOf("")}
    var proposal by remember{mutableStateOf<List<VideoSlice>?>(null)}
    var previewFile by remember{mutableStateOf<File?>(null)}
    var renderedPlayer by remember{mutableStateOf<VideoView?>(null)}
    fun slices()=cuts.map{VideoSlice(it.source.toString(),it.start,it.end)}
    fun apply(items:List<VideoSlice>){
        previous=cuts
        cuts=items.map{ClipExport.Cut(Uri.parse(it.source),it.start,it.end)}
        selected=-1;receipt="";proposal=null
    }
    fun selectCut(index:Int){
        val cut=cuts[index]
        selected=index
        if(source==cut.source&&duration>=cut.end){
            start=cut.start;end=cut.end;player?.pause();player?.seekTo(start.toInt())
        }else{
            player?.stopPlayback();duration=0;start=0;end=0
            pendingRange=cut.start to cut.end
            source=cut.source;player?.setVideoURI(cut.source)
        }
    }
    suspend fun persistTimeline(timeline:List<ClipExport.Cut>,audio:Uri?,silent:Boolean,accurate:Boolean){
        withContext(Dispatchers.IO){
            val items=org.json.JSONArray()
            timeline.forEach{c->items.put(org.json.JSONObject().put("uri",c.source.toString()).put("start",c.start).put("end",c.end))}
            val data=org.json.JSONObject().put("items",items).put("audio",audio?.toString().orEmpty()).put("mute",silent).put("precise",accurate)
            (timeline.map{it.source}+listOfNotNull(audio)).distinct().forEach{
                context.contentResolver.takePersistableUriPermission(it,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ExploreStore.save(context,"timeline",data.toString())
        }
    }
    val selectAudio=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null){soundtrack=uri;mute=false}
    }
    val bad=uiLabel("Cannot preview this video.","Video ini tidak dapat dipratonton.")
    val pick=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null){
            player?.stopPlayback()
            start=0;duration=0;end=0;receipt="";work.message="";selected=-1;pendingRange=null
            source=uri
            player?.setVideoURI(uri)
        }
    }
    fun render(destination:Uri?,preview:Boolean=false){
        val uri=source?:return
        if(cuts.isEmpty()&&end<=start)return
        val timeline=cuts.ifEmpty{listOf(ClipExport.Cut(uri,start,end))}
        val audio=soundtrack
        val silent=mute
        val accurate=precise
        player?.pause()
        work.run{
            val folder=File(context.cacheDir,"studio-editor")
            val temp=withContext(Dispatchers.IO){folder.mkdirs();File.createTempFile("clip-",".mp4",folder)}
            var handedToEditor=false
            try{
                val result=if(accurate)PreciseVideoExport.write(context,timeline,audio,silent,temp).report()
                    else withContext(Dispatchers.IO){ClipExport.write(context,timeline,audio,silent,temp).report()}
                withContext(Dispatchers.IO){
                    if(destination!=null){
                        requireNotNull(context.contentResolver.openOutputStream(destination,"wt")).use{out->
                            temp.inputStream().use{input->
                                val buffer=ByteArray(65536)
                                while(true){
                                    ensureActive()
                                    val n=input.read(buffer)
                                    if(n<0)break
                                    out.write(buffer,0,n)
                                }
                            }
                        }
                    }
                }
                if(preview){
                    player?.stopPlayback();player=null
                    previewFile=temp;handedToEditor=true
                }else{
                    if(destination==null){StudioEditor.open(context,temp,"video/mp4");handedToEditor=true}
                    receipt=result
                    withContext(Dispatchers.IO){ExploreStore.save(context,"video",result)}
                }
            }finally{if(!handedToEditor)temp.delete()}
        }
    }
    val save=rememberLauncherForActivityResult(CreateDocument("video/mp4")){if(it!=null)render(it)}
    LifecycleEventEffect(Lifecycle.Event.ON_STOP){player?.pause();renderedPlayer?.pause()}
    DisposableEffect(Unit){onDispose{player?.stopPlayback();renderedPlayer?.stopPlayback();previewFile?.delete()}}
    previewFile?.let{file->
        AksaraText(uiLabel("Rendered timeline preview","Pratonton garis masa dirender"),weight=600)
        AndroidView(factory={ctx->VideoView(ctx).also{view->
            renderedPlayer=view;view.setVideoPath(file.path)
            view.setMediaController(android.widget.MediaController(ctx))
            view.setOnErrorListener{_,_,_->work.message=bad;true}
            view.setOnPreparedListener{view.start()}
        }},modifier=Modifier.fillMaxWidth().height(260.dp))
        Action("Back to timeline","Kembali ke garis masa"){
            renderedPlayer?.stopPlayback();renderedPlayer=null
            file.delete();previewFile=null
            if(end>start)pendingRange=start to end
        }
        return
    }
    Action("Open video","Buka video",!work.busy){pick.launch(arrayOf("video/*"))}
    Action("Restore saved timeline","Pulihkan garis masa",!work.busy){
        work.run{
            val saved=withContext(Dispatchers.IO){
                val data=org.json.JSONObject(ExploreStore.read(context,"timeline"))
                val items=data.getJSONArray("items")
                fun uri(value:String):Uri{
                    val u=Uri.parse(value)
                    require(u.scheme=="content"&&context.contentResolver.persistedUriPermissions.any{it.uri==u&&it.isReadPermission})
                    return u
                }
                val restored=List(items.length()){i->
                    val part=items.getJSONObject(i)
                    ClipExport.Cut(uri(part.getString("uri")),part.getLong("start"),part.getLong("end"))
                }
                require(restored.isNotEmpty())
                Pair(Triple(restored,data.optString("audio").takeIf{it.isNotEmpty()}?.let{uri(it)},data.getBoolean("mute")),data.optBoolean("precise",true))
            }
            previous=cuts;cuts=saved.first.first;soundtrack=saved.first.second;mute=saved.first.third;precise=saved.second
            receipt="";proposal=null;selectCut(0)
        }
    }
    if(source!=null){
        AndroidView(factory={ctx->VideoView(ctx).also{view->
            player=view
            view.setOnErrorListener{_,_,_->work.message=bad;true}
            view.setOnPreparedListener{media->
                duration=media.duration.toLong().coerceAtLeast(0)
                val requested=pendingRange
                pendingRange=null
                if(requested!=null&&requested.second<=duration){start=requested.first;end=requested.second}
                else{start=0;end=duration;if(requested!=null)work.message=bad}
                fps=runCatching{media.trackInfo.first{it.trackType==android.media.MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO}.format!!.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toDouble()}.getOrDefault(30.0)
                view.seekTo(start.toInt())
            }
            view.setMediaController(android.widget.MediaController(ctx))
            view.setVideoURI(requireNotNull(source))
        }},modifier=Modifier.fillMaxWidth().height(220.dp))
        AksaraText("$start – $end ms  /  $duration ms",weight=600)
        Action("Mark start here","Tanda mula di sini",!work.busy&&duration>0){
            start=(player?.currentPosition?.toLong()?:0L).coerceIn(0L,end-1)
        }
        Action("Mark end here","Tanda akhir di sini",!work.busy&&duration>0){
            end=(player?.currentPosition?.toLong()?:duration).coerceIn(start+1,duration)
            player?.pause()
            player?.seekTo(ExploreEngines.edgeMs(end,true,fps).toInt())
        }
        Action("Preview cut","Pratonton potongan",!work.busy&&duration>0){
            work.run{
                val video=requireNotNull(player)
                try{
                    video.seekTo(start.toInt())
                    video.start()
                    delay(100)
                    while(video.isPlaying&&video.currentPosition<end)delay(33)
                }finally{video.pause()}
            }
        }
        Action("Reset range","Tetapkan semula julat",!work.busy){start=0;end=duration}
        Action(if(precise)"Render: precise cuts" else "Render: fast keyframe copy",if(precise)"Render: potongan tepat" else "Render: salin bingkai utama",!work.busy){precise=!precise}
        AksaraText(if(precise)uiLabel("Renders selected ranges using Android codecs.","Render julat terpilih menggunakan codec Android.") else uiLabel("Fast copy starts at the previous keyframe; matching codecs required.","Salinan pantas bermula pada bingkai utama sebelumnya; codec mesti sepadan."),size=12f)
        Action("Add cut to timeline","Tambah potongan ke garis masa",!work.busy&&duration>0){
            apply(slices()+VideoSlice(requireNotNull(source).toString(),start,end))
        }
        if(cuts.isNotEmpty()){
            val timeline=slices()
            AksaraText(uiLabel("Timeline","Garis masa")+" · ${VideoTimeline.duration(timeline)} ms",weight=600)
            AksaraText(uiLabel("Only listed cuts are exported.","Hanya potongan tersenarai dieksport."))
            cuts.forEachIndexed{i,c->
                val offset=VideoTimeline.startOf(timeline,i)
                AksaraButton("${if(selected==i)"● " else ""}${i+1} · $offset ms · ${c.start}–${c.end} ms",{selectCut(i)},Modifier.fillMaxWidth(),enabled=!work.busy)
                if(selected==i){
                    val movePlayheadMessage = uiLabel("Move the playhead inside this cut.","Gerakkan playhead ke dalam potongan ini.")
                    Action("Split at playhead","Pisah pada playhead",!work.busy&&duration>0){
                        val time=player?.currentPosition?.toLong()?:0L
                        if(time>c.start&&time<c.end){precise=true;apply(VideoTimeline.split(slices(),i,time))}
                        else work.message=movePlayheadMessage
                    }
                    Action("Replace selected range","Ganti julat dipilih",!work.busy&&duration>0&&end>start&&source==c.source){
                        apply(slices().toMutableList().apply{set(i,VideoSlice(c.source.toString(),start,end))})
                    }
                    if(i>0)Action("Move up","Naikkan",!work.busy){apply(VideoTimeline.move(slices(),i,i-1))}
                    if(i<cuts.lastIndex)Action("Move down","Turunkan",!work.busy){apply(VideoTimeline.move(slices(),i,i+1))}
                    Action("Remove cut","Buang potongan",!work.busy){apply(slices().filterIndexed{j,_->j!=i})}
                }
            }
            Action("Save timeline and retain file access","Simpan garis masa dan kekalkan akses fail",!work.busy){
                val timeline=cuts
                val audio=soundtrack
                val silent=mute
                val accurate=precise
                work.run{persistTimeline(timeline,audio,silent,accurate)}
            }
            Field(editGoal,uiLabel("AI edit goal","Matlamat suntingan AI")){editGoal=it}
            Action("Draft AI edit in Chat","Draf suntingan AI dalam Chat",!work.busy&&editGoal.isNotBlank()){
                val timeline=cuts;val ranges=slices();val audio=soundtrack;val silent=mute;val goal=editGoal
                work.run{
                    val request=VideoEditPlan.request(ranges)
                    persistTimeline(timeline,audio,silent,true)
                    withContext(Dispatchers.IO){ExploreStore.save(context,"video-plan",request.save())}
                    compose(VideoEditPlan.prompt(request,ranges,goal))
                }
            }
            Action("Review AI edit from Chat","Semak suntingan AI dari Chat",!work.busy){
                val answer=reply();val ranges=slices()
                work.run{
                    proposal=withContext(Dispatchers.IO){
                        VideoEditPlan.parse(answer,VideoEditPlan.restore(ExploreStore.read(context,"video-plan")),ranges)
                    }
                }
            }
            proposal?.let{plan->
                AksaraText(uiLabel("Proposed timeline (not applied)","Cadangan garis masa (belum digunakan)"),weight=600)
                plan.forEachIndexed{i,c->
                    val original=timeline.indexOfFirst{it.source==c.source&&c.start>=it.start&&c.end<=it.end}+1
                    AksaraText("${i+1} · Clip $original · ${c.start}–${c.end} ms")
                }
                Action("Apply proposed edit","Guna cadangan suntingan",!work.busy){
                    work.run{withContext(Dispatchers.IO){ExploreStore.save(context,"video-plan","")};precise=true;apply(plan)}
                }
                Action("Discard proposal","Buang cadangan",!work.busy){proposal=null}
            }
        }
        if(previous!=null)Action("Undo timeline edit","Undur suntingan",!work.busy){
            val old=previous;previous=cuts;cuts=requireNotNull(old);selected=-1;receipt="";proposal=null
        }
        Action("Replace audio with AAC","Ganti audio dengan AAC",!work.busy){selectAudio.launch(arrayOf("audio/mp4","audio/aac"))}
        Action("Mute export","Eksport tanpa suara",!work.busy){soundtrack=null;mute=true}
        Action("Use original audio","Guna audio asal",!work.busy){soundtrack=null;mute=false}
        AksaraText(when{
            mute->uiLabel("Muted","Senyap")
            soundtrack!=null->uiLabel("Replacement audio","Audio gantian")
            else->uiLabel("Original audio","Audio asal")
        })
        Action("Preview timeline","Pratonton garis masa",!work.busy&&(cuts.isNotEmpty()||end>start)){render(null,preview=true)}
        Action("Export MP4","Eksport MP4",!work.busy&&(cuts.isNotEmpty()||end>start)){save.launch("Aksara-clip.mp4")}
        if(StudioEditor.available(context))Action("Open cut in Editor","Buka klip dalam Editor",!work.busy&&(cuts.isNotEmpty()||end>start)){render(null)}
        if(receipt.isNotEmpty()){
            AksaraText(receipt)
            Action("Send clip details to Office","Hantar butiran klip ke Office",!work.busy){report(receipt)}
        }
    }
}

@Composable private fun Course(work:Work,text:String,speak:(String)->Unit,report:(String)->Unit){
    val context=LocalContext.current
    var pages by remember(text){mutableStateOf(emptyList<String>())}
    var index by remember(text){mutableIntStateOf(0)}
    var board by remember{mutableStateOf(false)}
    DisposableEffect(text,index){onDispose{speak("")}}
    Action("Open course","Buka kursus",!work.busy){
        work.run{
            val (saved,lessons)=withContext(Dispatchers.IO){
                ExploreStore.read(context,"lesson") to LearningMaterial.pages(text)
            }
            index=if(saved.substringAfter('\n',"")==text)
                saved.substringBefore('\n').toIntOrNull()?.coerceIn(lessons.indices)?:0 else 0
            pages=lessons
        }
    }
    val lesson=pages.getOrNull(index)?:return
    AksaraText("${index+1} / ${pages.size}",weight=600)
    AksaraText(lesson,size=18f)
    Action("Listen via configured voice","Dengar melalui suara pilihan"){speak(lesson)}
    Action("Stop reading","Henti bacaan"){speak("")}
    Action("Previous lesson","Pelajaran sebelumnya",index>0){index--}
    Action("Next lesson","Pelajaran seterusnya",index<pages.lastIndex){index++}
    Action("Save course and position","Simpan kursus dan kedudukan",!work.busy){
        val snapshot="$index\n$text"
        work.run{withContext(Dispatchers.IO){
            ExploreStore.save(context,"lesson",snapshot)
            ExploreStore.save(context,"learning",text)
        }}
    }
    Action("Send slides to Office","Hantar slaid ke Office",!work.busy){report(pages.joinToString("\n"))}
    Action("Whiteboard","Papan tulis"){board=!board}
    if(board){
        val ink=AksaraUnifiedGlass.primary
        val lines=remember{mutableStateListOf<Pair<Offset,Offset>>()}
        Canvas(Modifier.fillMaxWidth().height(240.dp).border(1.dp,ink.copy(alpha=.35f))
            .pointerInput(Unit){detectDragGestures{change,_->
                change.consume()
                lines.add(change.previousPosition to change.position)
            }}){
            lines.forEach{(a,b)->drawLine(ink,a,b,2.dp.toPx())}
        }
        Action("Clear board","Kosongkan papan"){lines.clear()}
    }
    FreeFallInquiry(work,report)
}

@Composable private fun FreeFallInquiry(work:Work,report:(String)->Unit){
    val context=LocalContext.current
    var inquiry by remember{mutableStateOf<Inquiry?>(null)}
    var height by remember{mutableStateOf("10")}
    var gravity by remember{mutableStateOf("9.81")}
    var input by remember{mutableStateOf("")}
    var index by remember{mutableIntStateOf(0)}
    var running by remember{mutableStateOf(false)}
    var viewed by remember{mutableStateOf(false)}
    val active=inquiry
    suspend fun persist(next:Inquiry){
        withContext(Dispatchers.IO){ExploreStore.save(context,"inquiry",next.save())}
        inquiry=next
        input=""
    }
    AksaraText(uiLabel("Free fall · Predict, Observe, Explain","Jatuh bebas · Ramal, Perhati, Terangkan"),weight=600)
    AksaraText(uiLabel("Ideal model: no air resistance; equal starting height and zero initial velocity.",
        "Model ideal: tiada rintangan udara; ketinggian sama dan halaju awal sifar."),size=12f)
    if(active==null){
        Action("Resume inquiry","Sambung penyiasatan",!work.busy){
            work.run{
                inquiry=withContext(Dispatchers.IO){Inquiry.restore(ExploreStore.read(context,"inquiry"))}
                index=0;running=false;viewed=false
            }
        }
        Field(height,uiLabel("Height (m)","Ketinggian (m)")){height=it}
        Field(gravity,uiLabel("Gravity (m/s²)","Graviti (m/s²)")){gravity=it}
        Field(input,uiLabel("Predict and explain which ball lands first","Ramal dan terangkan bola mana sampai dahulu"),3){input=it}
        Action("Save prediction","Simpan ramalan",!work.busy&&input.isNotBlank()){
            work.run{persist(Inquiry(height,gravity).predict(input))}
        }
        return
    }
    AksaraText(uiLabel("Saved prediction","Ramalan tersimpan")+": "+active.prediction)
    val samples=remember(active.height,active.gravity){ExploreEngines.fall(active.height,active.gravity)}
    if(active.prediction.isNotBlank()){
        LaunchedEffect(running,active.height,active.gravity){
            while(running&&index<samples.lastIndex){delay(90);index++}
            if(index==samples.lastIndex){running=false;viewed=true}
        }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP){running=false}
        val ink=uiTextColor(AksaraUnifiedGlass.primary)
        val fraction=(samples[index][1].toDouble()/active.height.toDouble()).coerceIn(0.0,1.0).toFloat()
        Canvas(Modifier.fillMaxWidth().height(160.dp)){
            val floor=size.height-20.dp.toPx()
            val y=20.dp.toPx()+(floor-20.dp.toPx())*(1f-fraction)
            drawLine(ink,Offset(0f,floor+12.dp.toPx()),Offset(size.width,floor+12.dp.toPx()))
            drawCircle(ink,6.dp.toPx(),Offset(size.width*.32f,y))
            drawCircle(ink,11.dp.toPx(),Offset(size.width*.68f,y))
        }
        AksaraText("0.1 kg / 1 kg · "+samples[index].joinToString(" / "))
        Action(if(running)"Pause model" else "Run model",if(running)"Jeda model" else "Jalankan model"){
            if(index==samples.lastIndex)index=0
            running=!running
        }
        Action("Replay","Main semula"){index=0;running=true}
        if(active.observed.isBlank()){
            Field(input,uiLabel("Record an observation using the readings","Rekod pemerhatian menggunakan bacaan"),3){input=it}
            Action("Save observation","Simpan pemerhatian",!work.busy&&viewed&&input.isNotBlank()){
                work.run{persist(active.observe(input))}
            }
        }else{
            AksaraText(uiLabel("Observation","Pemerhatian")+": "+active.observed)
            if(active.explanation.isBlank()){
                Field(input,uiLabel("Explain using your prediction and observation","Terangkan berdasarkan ramalan dan pemerhatian"),3){input=it}
                Action("Save explanation","Simpan penerangan",!work.busy&&input.isNotBlank()){work.run{persist(active.explain(input))}}
            }else{
                AksaraText(active.explanation)
                AksaraText(uiLabel("In the ideal model both masses have the same acceleration; h = max(0, h₀ − ½gt²). This is computed model data, not a physical experiment.",
                    "Dalam model ideal kedua-dua jisim mempunyai pecutan sama; h = max(0, h₀ − ½gt²). Ini data model pengiraan, bukan eksperimen fizikal."))
                Action("Send inquiry to Office","Hantar penyiasatan ke Office"){report(active.summary())}
                Action("Send time, height and speed to Office","Hantar masa, ketinggian dan laju ke Office"){
                    report(ExploreEngines.table(listOf(listOf("t (s)","h (m)","v (m/s)"))+samples))
                }
            }
        }
    }
    Action("Close inquiry","Tutup penyiasatan",!work.busy){running=false;inquiry=null;input="";index=0;viewed=false}
}
