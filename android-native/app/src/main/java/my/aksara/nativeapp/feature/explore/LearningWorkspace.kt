package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.platform.DocxTextExtractor
import my.aksara.nativeapp.core.platform.DocxWriter
import my.aksara.nativeapp.feature.writing.WritingDocument
import my.aksara.nativeapp.feature.writing.WritingDrafts
import my.aksara.nativeapp.feature.writing.WritingText

private enum class StudyPanel { LESSON, CLASSROOM, QUIZ, BOARD, LAB }

@Composable private fun StudyTool(en:String,ms:String,icon:String?=null,enabled:Boolean=true,run:()->Unit){
    AksaraButton(uiLabel(en,ms),run,icon=icon,height=38.dp,radius=17.dp,enabled=enabled,size=13f)
}
@Composable private fun StudyTools(content:@Composable RowScope.()->Unit){
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}
@Composable private fun StudyInput(value:String,label:String,modifier:Modifier=Modifier,lines:Int=1,change:(String)->Unit){
    AksaraGlassSurface(modifier.fillMaxWidth(),radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        BasicTextField(value,change,Modifier.fillMaxWidth().padding(12.dp).semantics{contentDescription=label},singleLine=lines==1,
            minLines=lines,maxLines=if(lines==1)1 else 12,
            textStyle=aksaraResolvedTextStyle(15f,22f,400,AksaraUnifiedGlass.primary),
            cursorBrush=SolidColor(uiTextColor(AksaraUnifiedGlass.primary)),decorationBox={inner->
                Box{if(value.isEmpty())AksaraText(label,color=AksaraUnifiedGlass.secondary,size=15f);inner()}
            })
    }
}
@Composable private fun StudyProgress(done:Int,total:Int){
    val fraction=if(total==0)0f else (done.toFloat()/total).coerceIn(0f,1f)
    Box(Modifier.fillMaxWidth().height(4.dp).background(AksaraUnifiedGlass.primary.copy(alpha=.12f))){
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(AksaraUnifiedGlass.primary))
    }
}

private fun importedStudy(context:Context,uri:Uri):String{
    ExploreStore.requireDocumentUri(uri)
    val resolver=context.contentResolver
    val bytes=ExploreStore.bytes(requireNotNull(resolver.openInputStream(uri)),3_600_000)
    return if(bytes.size>=2&&bytes[0]==80.toByte()&&bytes[1]==75.toByte())
        OfficeFiles.readDraft(bytes)?.asText()?:DocxTextExtractor.extract(bytes,1_000_000)
    else when{
        bytes.size>=2&&bytes[0]==0xff.toByte()&&bytes[1]==0xfe.toByte()->bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16LE)
        bytes.size>=2&&bytes[0]==0xfe.toByte()&&bytes[1]==0xff.toByte()->bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16BE)
        else->bytes.decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF")
    }
}

/** Mobile workspace with the library separate from lesson content; contextual panels share one
 * selected lesson and preserve its independent classroom, quiz, reading, and whiteboard state. */
@Composable internal fun LearningWorkspace(work:Work,text:String,change:(String)->Unit,compose:(String)->Unit,
    speak:(String)->Unit,reply:()->String,sendClassroom:(String)->Boolean,replyFor:(String)->String,
    chatReady:Boolean,report:(String)->Unit){
    val context=LocalContext.current
    val focus=LocalFocusManager.current
    val workspaceScope=rememberCoroutineScope()
    var library by remember{mutableStateOf<LearningLibrary?>(null)}
    var inLesson by remember{mutableStateOf(false)}
    var panel by remember{mutableStateOf(StudyPanel.LESSON)}
    var editor by remember{mutableStateOf(false)}
    var imports by remember{mutableStateOf(false)}
    var manage by remember{mutableStateOf(false)}
    var editingNotes by remember{mutableStateOf(false)}
    var noteDraft by remember{mutableStateOf("")}
    var confirmRemove by remember{mutableStateOf(false)}
    var drafts by remember{mutableStateOf<List<WritingDocument>>(emptyList())}
    var title by remember{mutableStateOf("")}
    var notes by remember{mutableStateOf("")}
    val libraryFailure=uiLabel("Could not open the saved library","Pustaka tersimpan tidak dapat dibuka")
    val projectionWarning=uiLabel("Library saved; selected copy will be repaired on reopening.","Pustaka disimpan; salinan terpilih akan dipulihkan apabila dibuka semula.")
    var loadError by remember{mutableStateOf(false)}
    val latestChange by rememberUpdatedState(change)
    val latestText by rememberUpdatedState(text)
    suspend fun persist(next:LearningLibrary){
        currentCoroutineContext().ensureActive()
        var projectionReady:Boolean?=null
        try{
            // The disk commit itself is indivisible. Cancellation on return may
            // prevent normal continuation but must not roll a live view back.
            withContext(Dispatchers.IO+NonCancellable){projectionReady=LearningLibraryStore.save(context,next)}
        }finally{
            val committed=projectionReady
            if(committed!=null&&workspaceScope.isActive){
                library=next
                // A cancelled action can outlive this page's navigation state.
                // Never publish a stale parent draft callback after cancellation/disposal.
                if(currentCoroutineContext().isActive)latestChange(next.active?.material.orEmpty())
                work.message=if(committed)"" else projectionWarning
            }
        }
    }
    suspend fun open(next:LearningLibrary){
        // Opening the already selected lesson changes navigation, not persisted course data.
        if(next!=library)persist(next) else latestChange(next.active?.material.orEmpty())
        inLesson=true;editor=false;imports=false;drafts=emptyList();panel=StudyPanel.LESSON
    }
    LaunchedEffect(context){
        try{
            val opened=withContext(Dispatchers.IO){LearningLibraryStore.openForWorkspace(context)}
            // A cross-app handoff is an explicit import; plain reopening lands in the library.
            val supplied=latestText
            val loaded=opened.library
            library=loaded
            if(!opened.projectionReady)work.message=projectionWarning
            if(supplied.isNotBlank())open(loaded.import(supplied))
        }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){loadError=true}
    }
    DisposableEffect(Unit){onDispose{speak("")}}
    val current=library
    BackHandler(enabled=inLesson||editor||imports||manage||editingNotes||drafts.isNotEmpty()){
        if(!work.busy){speak("");when{
            confirmRemove->confirmRemove=false
            editingNotes->editingNotes=false
            manage->manage=false
            drafts.isNotEmpty()->drafts=emptyList()
            imports->imports=false
            editor->editor=false
            else->inLesson=false
        }}
    }
    fun import(source:String){
        if(current!=null)work.run{open(current.import(source))}
    }
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null&&current!=null)work.run{
            open(current.import(withContext(Dispatchers.IO){importedStudy(context,uri)}))
        }
    }
    if(current==null){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
            if(loadError)AksaraText(libraryFailure)else AksaraText(uiLabel("Loading library","Memuatkan pustaka"))
        }
        return
    }
    Column(Modifier.fillMaxSize().testTag("learning-workspace"),verticalArrangement=Arrangement.spacedBy(10.dp)){
        if(editor){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                StudyTool("Library","Pustaka","book",!work.busy){editor=false}
                StudyTool("Create lesson","Cipta pelajaran",enabled=!work.busy&&notes.isNotBlank()){
                    work.run{open(current.import(notes,title))}
                }
            }
            StudyInput(title,uiLabel("Lesson title","Tajuk pelajaran")){title=it.take(160)}
            StudyInput(notes,uiLabel("Lesson notes or question :: answer pairs","Nota pelajaran atau pasangan soalan :: jawapan"),
                modifier=Modifier.weight(1f),lines=8){notes=it.take(1_000_000)}
            return@Column
        }
        if(imports||drafts.isNotEmpty()){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                StudyTool("Back","Kembali",enabled=!work.busy){if(drafts.isNotEmpty())drafts=emptyList() else imports=false}
                AksaraText(uiLabel("Import material","Import bahan"),Modifier.padding(start=12.dp),size=18f,weight=600)
            }
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(drafts.isNotEmpty())items(drafts){draft->
                    StudyImportRow(draft.displayTitle(uiLabel("Untitled","Tanpa tajuk")),"book",!work.busy){
                        import(WritingText.plain(draft.sheets))
                    }
                }else{
                    item{StudyImportRow(uiLabel("From file","Daripada fail"),"folder",!work.busy){
                        picker.launch(arrayOf(DocxWriter.MIME,"text/*","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.openxmlformats-officedocument.presentationml.presentation"))
                    }}
                    item{StudyImportRow(uiLabel("Latest Chat answer","Jawapan Chat terakhir"),"new-message",!work.busy){work.run{open(current.import(reply()))}}}
                    item{StudyImportRow(uiLabel("Saved Office document","Dokumen Office tersimpan"),"book",!work.busy){
                        work.run{open(current.import(withContext(Dispatchers.IO){OfficeDraft.restore(ExploreStore.read(context,"office")).asText()}))}
                    }}
                    item{StudyImportRow(uiLabel("Typewriter drafts","Draf Typewriter"),"pencil",!work.busy){
                        work.run{drafts=withContext(Dispatchers.IO){WritingDrafts.read(context).documents.filterNot{it.poem}}}
                    }}
                }
            }
            return@Column
        }
        val active=current.active
        if(!inLesson||active==null){
            var query by remember{mutableStateOf("")}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraText(uiLabel("Library","Pustaka"),Modifier.weight(1f),size=21f,weight=650)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    StudyTool("New","Baharu","edit",!work.busy){title="";notes="";editor=true}
                    StudyTool("Import","Import","folder",!work.busy){imports=true}
                }
            }
            StudyInput(query,uiLabel("Search lessons","Cari pelajaran")){query=it}
            val matches=remember(current,query){current.lessons.filter{it.title.contains(query,true)||it.material.contains(query,true)}}
            if(matches.isEmpty()){
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
                    AksaraText(uiLabel(if(current.lessons.isEmpty())"No saved lessons" else "No matching lessons",
                        if(current.lessons.isEmpty())"Tiada pelajaran tersimpan" else "Tiada pelajaran sepadan"),color=AksaraUnifiedGlass.secondary)
                }
            }else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                items(matches,key={it.id}){lesson->
                    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=!work.busy){
                        work.run{open(current.select(lesson.id))}
                    }.testTag("learning-lesson-card"),radius=18.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                AksaraIcon("book",Modifier.size(26.dp))
                                Column(Modifier.weight(1f)){
                                    AksaraText(lesson.title,size=17f,weight=600)
                                    AksaraText("${lesson.visited.size} / ${lesson.pages.size} "+uiLabel("pages","halaman"),size=12f,color=AksaraUnifiedGlass.secondary)
                                }
                            }
                            StudyProgress(lesson.visited.size,lesson.pages.size)
                        }
                    }
                }
            }
            return@Column
        }
        fun update(next:LearningLesson){work.run{persist(current.update(next))}}
        if(manage){
            if(confirmRemove){
                AksaraText(uiLabel("Remove this saved lesson and its progress?","Buang pelajaran tersimpan dan kemajuannya?"),size=18f,weight=600)
                StudyTools{
                    StudyTool("Cancel","Batal",enabled=!work.busy){confirmRemove=false}
                    StudyTool("Remove lesson","Buang pelajaran","trash",!work.busy){
                        work.run{persist(current.remove(active.id));confirmRemove=false;manage=false;inLesson=false}
                    }
                }
            }else{
                AksaraText(uiLabel("Manage lesson","Urus pelajaran"),size=18f,weight=600)
                StudyInput(title,uiLabel("Lesson title","Tajuk pelajaran")){title=it.take(160)}
                StudyTools{
                    StudyTool("Cancel","Batal",enabled=!work.busy){manage=false}
                    StudyTool("Save","Simpan",enabled=!work.busy&&title.isNotBlank()){
                        work.run{persist(current.update(active.copy(title=title.trim())));manage=false}
                    }
                    StudyTool("Remove","Buang","trash",!work.busy){confirmRemove=true}
                }
            }
            return@Column
        }
        if(editingNotes){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                AksaraText(uiLabel("Notes","Nota"),size=20f,weight=650)
                StudyTool("Cancel","Batal",enabled=!work.busy){focus.clearFocus();editingNotes=false}
                StudyTool("Save","Simpan",enabled=!work.busy){
                    focus.clearFocus()
                    work.run{persist(current.update(active.copy(personalNotes=noteDraft)));editingNotes=false}
                }
            }
            AksaraText(active.title,size=14f,color=AksaraUnifiedGlass.secondary)
            StudyInput(noteDraft,uiLabel("Personal notes","Nota peribadi"),modifier=Modifier.weight(1f),lines=8){noteDraft=it.take(120_000)}
            StudyTool("Office","Office","file-text",!work.busy&&noteDraft.isNotBlank()){report(active.title+"\n"+noteDraft)}
            return@Column
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                AksaraText(active.title,size=18f,weight=650,maxLines=2)
                AksaraText(uiLabel("Pages completed","Halaman selesai")+" ${active.visited.size} / ${active.pages.size}",size=12f,color=AksaraUnifiedGlass.secondary)
            }
            AksaraButton("",{title=active.title;manage=true},icon="more",height=44.dp,enabled=!work.busy,
                modifier=Modifier.semantics{contentDescription="Manage lesson"})
        }
        StudyPanelSelector(panel,!work.busy){speak("");panel=it}

        key(active.id,panel){
            Box(Modifier.weight(1f).fillMaxWidth()){
                when(panel){
                    StudyPanel.LESSON->LessonReading(active,work.busy,::update,speak){panel=StudyPanel.QUIZ}
                    StudyPanel.CLASSROOM->LessonClassroom(active,work,::update,{next->persist(current.update(next))},sendClassroom,replyFor,chatReady,speak)
                    StudyPanel.QUIZ->LessonQuiz(active,work,::update,{next->persist(current.update(next))},speak,compose,report)
                    StudyPanel.BOARD->LessonBoard(active,work.busy,::update)
                    StudyPanel.LAB->LessonLab(active,work.busy,::update,report)
                }
            }
        }
        AksaraGlassSurface(Modifier.fillMaxWidth().testTag("learning-actions"),radius=24.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically){
                StudyAction("Library","Pustaka","book",!work.busy){inLesson=false;speak("")}
                StudyAction("Notes","Nota","pencil",!work.busy){speak("");noteDraft=active.personalNotes;editingNotes=true}
                StudyAction("Ask AI","Tanya AI","brain",!work.busy){
                    // Draft only; never attach notes or the full private library implicitly.
                    compose("Explain this lesson with a worked example and write five distinct question :: answer pairs.\n"+active.pages[active.page])
                }
                StudyAction("Office","Office","file-text",!work.busy){
                    val content=when(panel){
                        StudyPanel.CLASSROOM->active.classroom.takeIf{it.isNotBlank()}?.let{Classroom.restore(it).summary()}
                        StudyPanel.LAB->active.inquiry.takeIf{it.isNotBlank()}?.let{Inquiry.restore(it).summary()}
                        else->null
                    }
                    report(content?:active.pages.joinToString("\n"))
                }
            }
        }
    }
}

@Composable private fun StudyPanelSelector(panel:StudyPanel,enabled:Boolean,select:(StudyPanel)->Unit){
    AksaraGlassSurface(Modifier.fillMaxWidth().testTag("learning-panel-nav"),radius=24.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Row(Modifier.fillMaxWidth().padding(3.dp).selectableGroup(),verticalAlignment=Alignment.CenterVertically){
            StudyPanel.entries.forEach{tab->
                val label=when(tab){
                    StudyPanel.LESSON->uiLabel("Lesson","Pelajaran")
                    StudyPanel.CLASSROOM->uiLabel("Classroom","Kelas")
                    StudyPanel.QUIZ->uiLabel("Quiz","Kuiz")
                    StudyPanel.BOARD->uiLabel("Board","Papan")
                    StudyPanel.LAB->uiLabel("Lab","Makmal")
                }
                val selectedTab=panel==tab
                Box(Modifier.weight(if(tab==StudyPanel.CLASSROOM)1.45f else 1f)
                    .heightIn(min=44.dp)
                    .testTag("learning-tab-${tab.name.lowercase()}")
                    .background(if(selectedTab)AksaraThemeState.selectedSurface else Color.Transparent,RoundedCornerShape(22.dp))
                    .aksaraMotionClick(enabled=enabled,selected=selectedTab){select(tab)},
                    contentAlignment=Alignment.Center){
                    AksaraText(label,Modifier.padding(horizontal=2.dp,vertical=6.dp),size=12f,line=15f,
                        maxLines=2,textAlign=TextAlign.Center,weight=if(selectedTab)650 else 500)
                }
            }
        }
    }
}
@Composable private fun RowScope.StudyAction(en:String,ms:String,icon:String,enabled:Boolean,run:()->Unit){
    Column(Modifier.weight(1f).heightIn(min=56.dp).semantics{role=Role.Button}
        .aksaraBouncyClick(enabled=enabled,onClick=run).padding(vertical=8.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp,Alignment.CenterVertically)){
        AksaraIcon(icon,Modifier.size(21.dp))
        AksaraText(uiLabel(en,ms),size=11f,line=14f,maxLines=2,textAlign=TextAlign.Center)
    }
}

@Composable private fun StudyImportRow(label:String,icon:String,enabled:Boolean,run:()->Unit){
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=enabled,onClick=run),role=LiquidGlassRole.Row,radius=15.dp,border=Color.Transparent){
        Row(Modifier.fillMaxWidth().padding(14.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
            AksaraIcon(icon,Modifier.size(24.dp));AksaraText(label,size=16f)
        }
    }
}
@Composable private fun LessonReading(lesson:LearningLesson,busy:Boolean,update:(LearningLesson)->Unit,speak:(String)->Unit,
    quiz:()->Unit){
    var directory by remember{mutableStateOf(false)}
    val page=lesson.pages[lesson.page]
    DisposableEffect(lesson.page){onDispose{speak("")}}
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){
        StudyTools{
            StudyTool("Contents","Kandungan","book",!busy){directory=!directory}
            StudyTool("Listen","Dengar","headphones"){speak(page)}
            StudyTool("Stop","Henti","pause"){speak("")}
        }
        if(directory){
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(lesson.pages.indices.toList()){index->
                    StudyImportRow("${index+1}. ${lesson.pages[index].take(100)}",if(index in lesson.visited)"book" else "folder",!busy){
                        update(lesson.jump(index));directory=false
                    }
                }
            }
        }else{
            AksaraGlassSurface(Modifier.weight(1f).fillMaxWidth().testTag("learning-lesson-canvas"),radius=18.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(18.dp)){
                    AksaraText("${lesson.page+1} / ${lesson.pages.size}",size=12f,color=AksaraUnifiedGlass.secondary)
                    AksaraText(page,size=21f,line=32f)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                StudyTool("Previous","Sebelum",enabled=!busy&&lesson.page>0){update(lesson.jump(lesson.page-1))}
                StudyTool(if(lesson.page==lesson.pages.lastIndex)"Complete" else "Next",
                    if(lesson.page==lesson.pages.lastIndex)"Selesai" else "Seterusnya",enabled=!busy&&(!lesson.completed||lesson.page<lesson.pages.lastIndex)){
                    update(lesson.completePage())
                }
            }
            if(lesson.completed){
                val attempt by produceState<StudyAttempt?>(null,lesson.quiz){value=if(lesson.quiz.isBlank())null else withContext(Dispatchers.Default){StudyAttempt.restore(lesson.quiz).second}}
                AksaraText(uiLabel("Reading complete","Bacaan selesai"),weight=600)
                StudyTools{
                    val restoredAttempt=attempt
                    learningEndActions(restoredAttempt==null||restoredAttempt.current!=null,restoredAttempt?.let{it.current==null&&it.missed.isNotEmpty()}==true).forEach{action->
                        when(action){
                            LearningEndAction.QUIZ->StudyTool("Take quiz","Ambil kuiz"){quiz()}
                            LearningEndAction.REVIEW->StudyTool("Review mistakes","Semak kesilapan"){quiz()}
                            LearningEndAction.RESTART->StudyTool("Read again","Baca semula",enabled=!busy){update(lesson.restartReading())}
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun LessonClassroom(lesson:LearningLesson,work:Work,update:(LearningLesson)->Unit,
    persist:suspend(LearningLesson)->Unit,send:(String)->Boolean,replyFor:(String)->String,chatReady:Boolean,
    speak:(String)->Unit){
    val active=remember(lesson.classroom){lesson.classroom.takeIf{it.isNotBlank()}?.let{Classroom.restore(it)}}
    val latestSend by rememberUpdatedState(send)
    val current=active
    if(current==null){
        Column(Modifier.fillMaxSize().testTag("learning-classroom"),verticalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraText(uiLabel("AI Classroom","Bilik darjah AI"),size=22f,weight=600)
            AksaraGlassSurface(Modifier.weight(1f).fillMaxWidth(),radius=18.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
                Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    AksaraIcon("brain",Modifier.size(32.dp))
                    AksaraText(lesson.pages[lesson.page],size=18f,line=26f)
                }
            }
            // The selected scene is the contextual prompt. The full private library is not uploaded.
            StudyTool("Open classroom","Buka bilik darjah",enabled=!work.busy){
                update(lesson.copy(classroom=Classroom(lesson.title+"\n"+lesson.pages[lesson.page]).save()))
            }
        }
        return
    }
    fun commit(next:Classroom){update(lesson.copy(classroom=next.save()))}
    Column(Modifier.fillMaxSize().testTag("learning-classroom"),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            AksaraText(uiLabel("Round","Pusingan")+" ${current.round}",size=16f,weight=600)
            AksaraText(when(current.stage){
                Classroom.Stage.TEACHER->uiLabel("Teacher","Guru")
                Classroom.Stage.LEARNER->uiLabel("Your turn","Giliran kau")
                Classroom.Stage.PEER->uiLabel("Peer","Rakan")
                Classroom.Stage.RECAP->uiLabel("Assessment","Penilaian")
                Classroom.Stage.COMPLETE->uiLabel("Complete","Selesai")
            },size=13f,weight=550)
        }
        StudyProgress(current.stage.ordinal,Classroom.Stage.COMPLETE.ordinal)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
            item{AksaraText(current.topic,weight=600,size=16f)}
            if(current.teacher.isNotBlank())item{StudyTurn(uiLabel("AI Teacher","Guru AI"),"book",current.teacher){speak(current.teacher)}
                AksaraText(current.question,Modifier.padding(12.dp),weight=600,size=16f)}
            if(current.learner.isNotBlank())item{StudyTurn(uiLabel("Your reasoning","Alasan kau"),"pencil",current.learner,null)}
            if(current.peer.isNotBlank())item{StudyTurn(uiLabel("AI Peer","Rakan AI"),"brain",current.peer){speak(current.peer)}}
            if(current.recap.isNotBlank())item{
                StudyTurn(uiLabel("AI Assessment","Penilaian AI"),"book",current.recap){speak(current.recap)}
                AksaraText(uiLabel("Next lesson","Pelajaran berikutnya")+": "+current.nextTopic,Modifier.padding(top=8.dp),weight=600)
            }
        }
        when(current.stage){
            Classroom.Stage.LEARNER->{
                var answer by remember(current.round){mutableStateOf("")}
                StudyInput(answer,uiLabel("Your reasoning","Alasan kau"),lines=3){answer=it.take(12_000)}
                StudyTools{
                    StudyTool("Submit","Hantar","send",!work.busy&&answer.isNotBlank()){commit(current.submit(answer))}
                }
            }
            Classroom.Stage.COMPLETE->StudyTools{
                StudyTool("Next lesson","Pelajaran seterusnya",enabled=!work.busy){commit(current.next())}
            }
            else->{
                val response=if(current.token.isEmpty())"" else replyFor(current.prompt())
                if(response.isNotBlank())StudyTool("Accept completed response","Terima respons lengkap",enabled=!work.busy){
                    work.run{persist(lesson.copy(classroom=current.receive(response).save()))}
                }else{
                    if(current.token.isNotBlank())AksaraText(uiLabel("Waiting for matching Chat response","Menunggu respons Chat yang sepadan"),size=12f,color=AksaraUnifiedGlass.secondary)
                    if(!chatReady&&current.token.isEmpty())AksaraText(uiLabel("Chat is not ready","Chat belum sedia"),size=12f,color=AksaraUnifiedGlass.secondary)
                    StudyTool(if(current.token.isBlank())"Send to Chat" else "Retry in Chat",
                        if(current.token.isBlank())"Hantar ke Chat" else "Cuba lagi dalam Chat","send",!work.busy&&chatReady){
                        work.run{
                            val next=current.request()
                            persist(lesson.copy(classroom=next.save()))
                            require(latestSend(next.prompt()))
                        }
                    }
                }
            }
        }
        StudyTools{
            StudyTool("Stop reading","Henti bacaan","pause"){speak("")}
        }
    }
}
@Composable private fun StudyTurn(role:String,icon:String,body:String,listen:(()->Unit)?){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraIcon(icon,Modifier.size(20.dp));AksaraText(role,Modifier.weight(1f),weight=650,size=14f)
                if(listen!=null)StudyTool("Listen","Dengar","headphones",run=listen)
            }
            AksaraText(body,size=16f,line=23f)
        }
    }
}

@Composable private fun LessonQuiz(lesson:LearningLesson,work:Work,update:(LearningLesson)->Unit,
    persist:suspend(LearningLesson)->Unit,speak:(String)->Unit,compose:(String)->Unit,report:(String)->Unit){
    val active by produceState<Pair<String,StudyAttempt>?>(null,lesson.quiz){
        value=if(lesson.quiz.isBlank())null else withContext(Dispatchers.Default){lesson.quiz to StudyAttempt.restore(lesson.quiz).second}
    }
    val attempt=active?.takeIf{it.first==lesson.quiz}?.second
    val unavailable=uiLabel("Add two distinct question/answer pairs or note lines","Tambah dua pasangan soalan/jawapan atau baris nota berbeza")
    if(attempt==null){
        Column(Modifier.fillMaxSize().testTag("learning-quiz"),verticalArrangement=Arrangement.spacedBy(10.dp)){
            AksaraText(uiLabel("Quiz","Kuiz"),size=22f,weight=600)
            Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
                AksaraIcon("book",Modifier.size(54.dp),color=AksaraUnifiedGlass.secondary)
            }
            StudyTools{
                StudyTool("Start quiz","Mula kuiz",enabled=!work.busy&&lesson.quiz.isBlank()){
                    work.run{
                        val next=try{withContext(Dispatchers.Default){StudyAttempt(LearningMaterial.questions(lesson.material))}}
                        catch(_:IllegalArgumentException){work.message=unavailable;return@run}
                        persist(lesson.copy(quiz=next.save(lesson.material)))
                    }
                }
                StudyTool("Ask Chat","Tanya Chat","new-message",!work.busy){compose("Create five distinct question :: answer pairs from this learning material.\n"+lesson.pages[lesson.page])}
            }
        }
        return
    }
    val q=attempt.current
    var confirmRetake by remember(lesson.id,attempt.round){mutableStateOf(false)}
    Column(Modifier.fillMaxSize().testTag("learning-quiz"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            AksaraText(uiLabel("Round","Pusingan")+" ${attempt.round}",weight=650)
            AksaraText("${attempt.answers.size} / ${attempt.order.size}")
        }
        StudyProgress(attempt.answers.size,attempt.order.size)
        if(q!=null){
            var selected by remember(attempt.answers.size,attempt.round){mutableStateOf<String?>(null)}
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(9.dp)){
                item{AksaraText(q.prompt,size=22f,weight=650,line=30f)}
                items(q.options.entries.toList(),key={it.key}){(key,value)->
                    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(enabled=!work.busy){selected=key}.testTag("learning-quiz-choice-$key"),
                        radius=16.dp,role=LiquidGlassRole.Row,border=Color.Transparent,surfaceTint=if(selected==key)AksaraThemeState.selectedSurface else null){
                        Row(Modifier.padding(14.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically){
                            AksaraText(key,weight=650,size=16f);AksaraText(value,Modifier.weight(1f),size=16f)
                        }
                    }
                }
            }
            StudyTools{
                StudyTool("Listen","Dengar","headphones"){speak(q.prompt+"\n"+q.options.entries.joinToString("\n"){it.key+". "+it.value})}
                StudyTool("Submit","Hantar","send",!work.busy&&selected!=null){
                    update(lesson.copy(quiz=attempt.answer(requireNotNull(selected)).save(lesson.material)))
                }
            }
        }else{
            val missed=remember(attempt){attempt.missed}
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(10.dp)){
                item{AksaraText("${attempt.answers.size-missed.size} / ${attempt.answers.size}",size=36f,weight=650)
                    AksaraText(uiLabel(if(missed.isEmpty())"All correct" else "Review your mistakes",
                        if(missed.isEmpty())"Semua betul" else "Semak kesilapan"),size=16f)}
                items(missed){index->
                    val (question,answer,key)=attempt.result(index)
                    StudyTurn(uiLabel("Review","Semak"),"book",question+"\n"+uiLabel("Your answer","Jawapan kau")+": "+answer+"\n"+
                        uiLabel("Correct answer","Jawapan betul")+": "+key,null)
                    StudyTools{StudyTool("Ask Chat","Tanya Chat","new-message",!work.busy){compose("Explain this mistake step by step.\nQuestion: $question\nLearner: $answer\nAnswer: $key")}}
                }
            }
            StudyTools{
                if(missed.isNotEmpty())StudyTool("Retry mistakes","Ulang kesilapan","refresh",!work.busy){
                    update(lesson.copy(quiz=attempt.retry().save(lesson.material)))
                }else StudyTool("Retake","Ambil semula","refresh",!work.busy){confirmRetake=true}
                StudyTool("Office","Office",enabled=!work.busy){report(ExploreEngines.table(listOf(listOf("Question","Answer","Key"))+attempt.answers.indices.map(attempt::result)))}
            }
            if(confirmRetake){
                AksaraText(uiLabel("Replace the saved attempt?","Gantikan percubaan tersimpan?"))
                StudyTools{
                    StudyTool("Cancel","Batal"){confirmRetake=false}
                    StudyTool("Start again","Mula semula",enabled=!work.busy){
                        confirmRetake=false;update(lesson.copy(quiz=StudyAttempt(attempt.bank).save(lesson.material)))
                    }
                }
            }
        }
    }
}

@Composable private fun LessonBoard(lesson:LearningLesson,busy:Boolean,update:(LearningLesson)->Unit){
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    val latestUpdate by rememberUpdatedState(update)
    val latestLesson by rememberUpdatedState(lesson)
    val drawing=remember{mutableStateListOf<LessonPoint>()}
    Column(Modifier.fillMaxSize().testTag("learning-board"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        StudyTools{
            StudyTool("Undo","Buat asal","undo",!busy&&lesson.board.isNotEmpty()){update(lesson.undoStroke())}
            StudyTool("Clear","Kosong","trash",!busy&&lesson.board.isNotEmpty()){update(lesson.clearBoard())}
            StudyTool("Restore","Pulih","refresh",!busy&&lesson.boardBackup.isNotEmpty()){update(lesson.restoreBoard())}
        }
        AksaraGlassSurface(Modifier.fillMaxWidth().aspectRatio(1f/lesson.boardRatio),radius=16.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
            Canvas(Modifier.fillMaxSize().testTag("learning-board-canvas").pointerInput(lesson.id,busy){
                fun point(p:Offset)=LessonPoint((p.x/size.width.coerceAtLeast(1)).coerceIn(0f,1f),
                    (p.y/size.height.coerceAtLeast(1)).coerceIn(0f,1f))
                detectDragGestures(onDragStart={
                    drawing.clear();if(!busy&&latestLesson.board.size<250)drawing.add(point(it))
                },onDragCancel={drawing.clear()},onDragEnd={
                    if(drawing.isNotEmpty()){
                        latestUpdate(latestLesson.addStroke(drawing.toList()))
                    }
                    drawing.clear()
                }){event,_->
                    event.consume()
                    if(drawing.isNotEmpty()&&drawing.size<256)drawing.add(point(event.position))
                }
            }){
                fun draw(stroke:List<LessonPoint>){
                    fun position(p:LessonPoint)=Offset(p.x*size.width,p.y*size.height)
                    if(stroke.size==1)drawCircle(ink,1.5.dp.toPx(),position(stroke.first()))
                    for(i in 1 until stroke.size)drawLine(ink,position(stroke[i-1]),position(stroke[i]),strokeWidth=2.5.dp.toPx())
                }
                lesson.board.forEach(::draw);draw(drawing)
            }
        }
        AksaraText("${lesson.board.size} "+uiLabel("strokes saved","coretan disimpan"),size=12f,color=AksaraUnifiedGlass.secondary)
        if(lesson.board.size>=250)AksaraText(uiLabel("Board full. Clear or undo a stroke.","Papan penuh. Kosongkan atau buat asal coretan."),size=12f)
    }
}

@Composable private fun LessonLab(lesson:LearningLesson,busy:Boolean,update:(LearningLesson)->Unit,report:(String)->Unit){
    val focus=LocalFocusManager.current
    val active=remember(lesson.inquiry){lesson.inquiry.takeIf{it.isNotBlank()}?.let{Inquiry.restore(it)}}
    var height by remember{mutableStateOf("10")}
    var gravity by remember{mutableStateOf("9.81")}
    var input by remember(lesson.inquiry){mutableStateOf("")}
    var index by remember{mutableIntStateOf(0)}
    var running by remember{mutableStateOf(false)}
    var observed by remember{mutableStateOf(false)}
    var confirmReset by remember{mutableStateOf(false)}
    var predicting by remember{mutableStateOf(false)}
    val model=active
    fun commit(next:Inquiry){update(lesson.copy(inquiry=next.save()))}
    Column(Modifier.fillMaxSize().testTag("learning-lab"),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
            AksaraText(lesson.title+" / "+uiLabel("Lesson","Pelajaran")+" ${lesson.page+1} / ${lesson.pages.size}",size=12f,color=AksaraUnifiedGlass.secondary,maxLines=2)
            AksaraText(uiLabel("Free fall","Jatuh bebas"),size=21f,weight=650)
        }
        if(confirmReset){
            AksaraText(uiLabel("Replace this saved inquiry?","Gantikan penyiasatan tersimpan?"),weight=600)
            StudyTools{
                StudyTool("Cancel","Batal"){confirmReset=false}
                StudyTool("New inquiry","Penyiasatan baharu",enabled=!busy){
                    running=false;index=0;observed=false;predicting=false;confirmReset=false
                    height="10";gravity="9.81";input=""
                    update(lesson.copy(inquiry=""))
                }
            }
            return@Column
        }
        if(model==null&&!predicting){
            val initial=remember{ExploreEngines.fall("10","9.81").first()}
            AksaraGlassSurface(Modifier.weight(1f).fillMaxWidth(),radius=18.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    FallReadout(initial,1f)
                    AksaraText(uiLabel("Ideal model · no air resistance","Model ideal · tiada rintangan udara"),size=12f,color=AksaraUnifiedGlass.secondary)
                    AksaraButton(uiLabel("Run experiment","Jalankan eksperimen"),{predicting=true},Modifier.fillMaxWidth(),
                        icon="play",height=48.dp,enabled=!busy)
                }
            }
            return@Column
        }
        if(model==null){
            LazyColumn(Modifier.weight(1f).testTag("learning-lab-predict-scroll"),verticalArrangement=Arrangement.spacedBy(12.dp)){
                item{AksaraText(uiLabel("Predict","Ramal"),weight=600)}
                item{
                    AksaraText(uiLabel("Height (m)","Ketinggian (m)"),size=13f,weight=600)
                    StudyInput(height,uiLabel("Height (m)","Ketinggian (m)")){height=it.take(20)}
                }
                item{
                    AksaraText(uiLabel("Gravity (m/s²)","Graviti (m/s²)"),size=13f,weight=600)
                    StudyInput(gravity,uiLabel("Gravity (m/s²)","Graviti (m/s²)")){gravity=it.take(20)}
                }
                item{StudyInput(input,uiLabel("Which ball lands first? Why?","Bola mana sampai dahulu? Mengapa?"),lines=4){input=it.take(12_000)}}
            }
            val valid=remember(height,gravity){ExploreEngines.fall(height,gravity).isNotEmpty()}
            StudyTools{
                StudyTool("Cancel","Batal",enabled=!busy){
                    focus.clearFocus();height="10";gravity="9.81";input="";predicting=false
                }
                StudyTool("Save prediction","Simpan ramalan",enabled=!busy&&valid&&input.isNotBlank()){
                    focus.clearFocus()
                    commit(Inquiry(height,gravity).predict(input))
                }
            }
            return@Column
        }
        val samples=remember(model.height,model.gravity){ExploreEngines.fall(model.height,model.gravity)}
        val sampleIndex=index.coerceIn(samples.indices)
        val sample=samples[sampleIndex]
        // Equal intervals in the solver's time grid. Use the unrounded analytic trajectory
        // so the initial height remains correct even for very small or very large inputs.
        val elapsed=sampleIndex.toFloat()/samples.lastIndex
        val fraction=1f-elapsed*elapsed
        LaunchedEffect(running,model.height,model.gravity){
            while(running&&index<samples.lastIndex){delay(90);index++}
            if(index==samples.lastIndex){running=false;observed=true}
        }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP){running=false}
        LazyColumn(Modifier.weight(1f).testTag("learning-lab-scroll"),verticalArrangement=Arrangement.spacedBy(10.dp)){
            item{
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=18.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        FallReadout(sample,fraction)
                        AksaraButton(uiLabel(if(running)"Pause" else "Run experiment",if(running)"Jeda" else "Jalankan eksperimen"),{
                            if(index==samples.lastIndex)index=0
                            running=!running
                        },Modifier.fillMaxWidth(),icon=if(running)"pause" else "play",height=48.dp)
                    }
                }
                StudyTools{
                    StudyTool("Replay","Main semula","refresh"){index=0;running=true}
                    StudyTool("New inquiry","Penyiasatan baharu",enabled=!busy){running=false;confirmReset=true}
                }
            }
            item{AksaraText(uiLabel("Prediction","Ramalan"),weight=600);AksaraText(model.prediction)}
            if(model.observed.isBlank())item{
                StudyInput(input,uiLabel("Record an observation","Rekod pemerhatian"),lines=3){input=it.take(12_000)}
                StudyTool("Save observation","Simpan pemerhatian",enabled=!busy&&observed&&input.isNotBlank()){commit(model.observe(input))}
            }else{
                item{AksaraText(uiLabel("Observation","Pemerhatian"),weight=600);AksaraText(model.observed)}
                if(model.explanation.isBlank())item{
                    StudyInput(input,uiLabel("Explain with the readings","Terangkan dengan bacaan"),lines=3){input=it.take(12_000)}
                    StudyTool("Save explanation","Simpan penerangan",enabled=!busy&&input.isNotBlank()){commit(model.explain(input))}
                }else item{
                    AksaraText(uiLabel("Explanation","Penerangan"),weight=600);AksaraText(model.explanation)
                    AksaraText(uiLabel("Ideal model: equal acceleration, no air resistance.","Model ideal: pecutan sama, tiada rintangan udara."),size=13f)
                    AksaraText("h = max(0, h₀ − ½gt²)",size=16f,weight=600)
                }
            }
        }
        if(model.explanation.isNotBlank())StudyTools{
            StudyTool("Office report","Laporan Office",enabled=!busy){report(model.summary())}
            StudyTool("Office data","Data Office",enabled=!busy){report(ExploreEngines.table(listOf(listOf("t (s)","h (m)","v (m/s)"))+samples))}
        }
    }
}


// Same numerical solver drives both the initial preview and the experiment; no illustrative
// fixture or made-up readings. A responsive frame keeps tools and actual readings visible.
@Composable private fun FallReadout(sample:List<String>,fraction:Float){
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    AksaraGlassSurface(Modifier.fillMaxWidth().height(156.dp),radius=16.dp,role=LiquidGlassRole.Row,
        surfaceTint=AksaraThemeState.secondarySurface,border=Color.Transparent){
        Column(Modifier.fillMaxSize().padding(horizontal=12.dp,vertical=6.dp)){
            Canvas(Modifier.fillMaxWidth().weight(1f).testTag("learning-lab-canvas")){
                val ground=size.height-4.dp.toPx()
                val top=14.dp.toPx()
                // Both masses have identical trajectories; each stops at the surface, not through it.
                val small=6.dp.toPx(); val large=11.dp.toPx()
                fun y(radius:Float)=top+(ground-radius-top)*(1f-fraction)
                drawLine(ink.copy(alpha=.45f),Offset(0f,ground),Offset(size.width,ground))
                drawCircle(ink,small,Offset(size.width*.25f,y(small)))
                drawCircle(ink,large,Offset(size.width*.75f,y(large)))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                AksaraText("0.1 kg",Modifier.weight(1f),size=12f,textAlign=TextAlign.Center)
                AksaraText("1 kg",Modifier.weight(1f),size=12f,textAlign=TextAlign.Center)
            }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
        listOf(uiLabel("Time","Masa") to "${sample[0]} s",uiLabel("Height","Tinggi") to "${sample[1]} m",
            uiLabel("Speed","Laju") to "${sample[2]} m/s").forEach{(label,value)->
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                AksaraText(label,size=11f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
                AksaraText(value,size=13f,weight=650,textAlign=TextAlign.Center,maxLines=2)
            }
        }
    }
}
