package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The pages under Dreaming Memory. A page is a plain string so that Settings can keep it across a rotation. */
internal object MemoryPages {
    const val HOME="summary"
    const val ABOUT="about"
    const val HISTORY="history"
    private const val GROUP="group:"
    private const val ENTRY="entry:"
    fun group(group:MemoryBook.Group)=GROUP+group.name
    fun entry(group:MemoryBook.Group,line:String)=ENTRY+group.name+":"+line
    fun groupOf(page:String)=MemoryBook.Group.entries.firstOrNull{
        it.name==if(page.startsWith(ENTRY))page.removePrefix(ENTRY).substringBefore(':') else page.removePrefix(GROUP)}
    fun lineOf(page:String)=page.takeIf{it.startsWith(ENTRY)}?.removePrefix(ENTRY)?.substringAfter(':')
    fun parent(page:String)=when{page==HOME->"";page.startsWith(ENTRY)->GROUP+page.removePrefix(ENTRY).substringBefore(':');else->HOME}
    @Composable fun title(page:String)=when{
        page==ABOUT->uiLabel("About Me","Tentang Aku")
        page==HISTORY->uiLabel("Dream History","Sejarah Dreaming")
        page==HOME->"Dreaming Memory"
        page.startsWith(ENTRY)->uiLabel("Memory","Memori")
        else->groupOf(page)?.let{groupTitle(it)}?:"Dreaming Memory"
    }
}

@Composable private fun groupTitle(group:MemoryBook.Group)=when(group){
    MemoryBook.Group.FACTS->uiLabel("Facts and Preferences","Fakta dan Pilihan")
    MemoryBook.Group.PROJECTS->uiLabel("Projects","Projek")
    MemoryBook.Group.KNOWLEDGE->uiLabel("Knowledge","Pengetahuan")
    MemoryBook.Group.DECISIONS->uiLabel("Decisions and Research","Keputusan dan Kajian")
    MemoryBook.Group.DISAGREE->uiLabel("Answers That Disagree","Jawapan Bercanggah")
    MemoryBook.Group.SKILLS->uiLabel("Aksara Skills","Kemahiran Aksara")
}
private fun groupIcon(group:MemoryBook.Group)=when(group){
    MemoryBook.Group.FACTS->"memory"
    MemoryBook.Group.PROJECTS->"chat-module"
    MemoryBook.Group.KNOWLEDGE->"documents"
    MemoryBook.Group.DECISIONS->"research"
    MemoryBook.Group.DISAGREE->"warning"
    MemoryBook.Group.SKILLS->"skills"
}
/** Known topics in the app's language; anything else is shown as it was written. */
@Composable private fun topicLabel(topic:String):String {
    val label=mapOf("identiti" to uiLabel("Name","Nama"),"panggilan" to uiLabel("Called","Panggilan"),"bahasa" to uiLabel("Language","Bahasa"),
        "gaya jawapan" to uiLabel("Answer style","Gaya jawapan"),"peranan" to uiLabel("Work","Kerja"),"projek utama" to uiLabel("Main project","Projek utama"),
        "projek peribadi" to uiLabel("Personal project","Projek peribadi"),"umur" to uiLabel("Age","Umur"),"lokasi" to uiLabel("Location","Lokasi"),
        "tempat kerja" to uiLabel("Workplace","Tempat kerja"),"tempat asal" to uiLabel("Place of origin","Tempat asal"),
        "penulisan" to uiLabel("Writing","Penulisan"),"tentang aku" to uiLabel("About Me","Tentang Aku"))[NativeMemoryIntegrity.topicKey(topic)]
    return when{label!=null->label;topic.startsWith("Minat",true)->uiLabel("Interest","Minat");else->topic.replace('_',' ').replaceFirstChar{it.uppercase()}}
}
@Composable private fun moment(at:Long,withTime:Boolean=true):String {
    val locale=Locale.forLanguageTag(uiLabel("en","ms-MY"))
    return if(at<=0)"" else SimpleDateFormat(if(withTime)"d MMM, h:mm a" else "d MMM yyyy",locale).format(Date(at))
}

@Composable
internal fun AksaraMemoryContent(state:ChatState,page:String,onPage:(String)->Unit,onMemory:(Boolean,String)->Unit){
    val entries=remember(state.loaded,state.memoryEnabled,state.memoryNotes,state.learning.factStamps){
        if(state.loaded&&state.memoryEnabled)MemoryBook.entries(state.memoryNotes,state.learning.factStamps) else emptyList()}
    val editable=state.loaded&&!state.busy&&state.memoryEnabled
    val save={notes:String->onMemory(state.memoryEnabled,notes)}
    val line=MemoryPages.lineOf(page)
    val group=MemoryPages.groupOf(page)
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
        when{
            page==MemoryPages.ABOUT->AboutMe(state,editable,save){onPage(MemoryPages.HOME)}
            page==MemoryPages.HISTORY->DreamHistory(state)
            line!=null->{
                val entry=entries.firstOrNull{it.line==line}
                if(entry!=null)MemoryDetail(state,entry,entries,editable,save,onDone={onPage(MemoryPages.parent(page))})
                // Changed or forgotten meanwhile, by a chat or on another page.
                else LaunchedEffect(line,state.loaded){if(state.loaded)onPage(MemoryPages.parent(page))}
            }
            group!=null->MemoryList(state,group,MemoryBook.of(entries,group),onPage)
            else->DreamingHome(state,entries,onPage)
        }
    }
}

@Composable private fun DreamingHome(state:ChatState,entries:List<MemoryBook.Entry>,onPage:(String)->Unit){
    val runtime by NativeRuntimeBus.state.collectAsState()
    val reading=runtime.latest["dreaming.memory"]?.status=="running"
    val last=state.learning.dreams.lastOrNull()
    AksaraSettingsCluster(readable=true){
        Column(Modifier.fillMaxWidth().padding(vertical=14.dp),horizontalAlignment=Alignment.CenterHorizontally){
            AksaraIcon("dreaming-memory",Modifier.size(46.dp),AksaraUnifiedGlass.primary,navigationInk=true)
            Spacer(Modifier.height(6.dp))
            AksaraText(when{!state.loaded->uiLabel("Loading memory","Memuatkan memori");!state.memoryEnabled->uiLabel("Off","Mati")
                reading->uiLabel("Dreaming","Sedang Dreaming");else->uiLabel("Resting","Sedang Rehat")},size=21f,line=27f,weight=650,family=AksaraTypography.heading)
            if(state.memoryEnabled)AksaraText(if(last==null)uiLabel("No dream yet","Belum pernah Dreaming") else uiLabel("Last dream ","Dreaming terakhir ")+moment(last.at),size=13f,line=18f)
            if(state.memoryEnabled)Row(Modifier.fillMaxWidth().padding(vertical=12.dp)){
                DreamCount(entries.count{it.dream==null},uiLabel("About you","Tentang kau"),Modifier.weight(1f))
                DreamCount(entries.count{it.dream!=null},uiLabel("From answers","Dari jawapan"),Modifier.weight(1f))
                DreamCount(state.learning.pendingSources,uiLabel("Waiting","Menunggu"),Modifier.weight(1f))
            }
            AksaraText(if(state.memoryEnabled)uiLabel("When the app is open and quiet, Aksara reads finished chats and keeps what is useful. The memory is stored on this phone; relevant parts go to the AI provider you use.",
                    "Masa app terbuka dan senyap, Aksara baca chat yang dah siap dan simpan yang berguna. Memori disimpan dalam telefon ini; bahagian berkaitan dihantar ke provider AI yang kau guna.")
                else uiLabel("Turn Memory on under Chat to use it.","Hidupkan Memori di bawah Chat untuk guna."),size=13f,line=19f,textAlign=TextAlign.Center)
        }
    }
    if(!state.loaded||!state.memoryEnabled)return
    AksaraSettingsCluster {
        val known=listOf(MemoryBook.Field.CALLED,MemoryBook.Field.NAME).firstNotNullOfOrNull{MemoryBook.read(state.memoryNotes,it).takeIf(String::isNotBlank)}
        AksaraSettingsRow(uiLabel("About Me","Tentang Aku"),"account",{onPage(MemoryPages.ABOUT)},
            value=listOfNotNull(known,MemoryBook.read(state.memoryNotes,MemoryBook.Field.LANGUAGE).takeIf{it.isNotBlank()}).joinToString(" · ").ifBlank{uiLabel("Name, language, answer style","Nama, bahasa, gaya jawapan")})
    }
    val groups=MemoryBook.Group.entries.map{it to MemoryBook.of(entries,it)}.filter{it.second.isNotEmpty()}
    if(groups.isNotEmpty()){
        AksaraGroupLabelStart(uiLabel("What Aksara Remembers","Apa Aksara Ingat"))
        AksaraSettingsCluster {
            groups.forEach{(group,rows)->
                AksaraSettingsAlignedRow(groupTitle(group),{onPage(MemoryPages.group(group))},
                    value=when(group){MemoryBook.Group.KNOWLEDGE,MemoryBook.Group.DECISIONS->uiLabel("From AI answers","Dari jawapan AI");MemoryBook.Group.DISAGREE->uiLabel("Pick the right one","Pilih yang betul");else->null},
                    trailing={AksaraText(rows.size.toString(),size=14f,weight=600)}){AksaraIcon(groupIcon(group),Modifier.size(21.dp),AksaraColors.foregroundInk)}
            }
        }
    }
    AksaraSettingsCluster {
        AksaraSettingsRow(uiLabel("Dream History","Sejarah Dreaming"),"history",{onPage(MemoryPages.HISTORY)},value=last?.let{dreamResult(it)})
    }
}
@Composable private fun AksaraGroupLabelStart(text:String)=Box(Modifier.fillMaxWidth()){AksaraGroupLabel(text)}
@Composable private fun DreamCount(count:Int,label:String,modifier:Modifier){
    Column(modifier.semantics(mergeDescendants=true){},horizontalAlignment=Alignment.CenterHorizontally){
        AksaraText(count.toString(),size=22f,line=27f,weight=650,family=AksaraTypography.heading)
        AksaraText(label,size=12f,line=17f,textAlign=TextAlign.Center)
    }
}
@Composable private fun dreamResult(dream:my.aksara.nativeapp.core.storage.DreamRecord)=listOf(
    dream.read.toString()+uiLabel(" read"," dibaca"),dream.learned.toString()+uiLabel(" learned"," dipelajari"),dream.changed.toString()+uiLabel(" changed"," diubah"))
    .filterNot{it.startsWith("0 ")}.joinToString(" · ").ifBlank{uiLabel("Nothing new","Tiada yang baharu")}

@Composable private fun DreamHistory(state:ChatState){
    AksaraSettingsCluster(readable=true){
        if(state.learning.dreams.isEmpty())AksaraSettingsLine(uiLabel("No dream yet","Belum pernah Dreaming"),"history",uiLabel("The first appears after a finished chat, when the app is quiet.","Yang pertama muncul selepas chat siap, masa app senyap."))
        state.learning.dreams.asReversed().forEach{AksaraSettingsLine(moment(it.at),"dreaming-memory",dreamResult(it))}
    }
}

@Composable private fun MemoryList(state:ChatState,group:MemoryBook.Group,entries:List<MemoryBook.Entry>,onPage:(String)->Unit){
    @Composable fun cluster(rows:List<MemoryBook.Entry>)=AksaraSettingsCluster(readable=true){
        rows.forEach{entry->
            val about=when{
                entry.dream?.conflict==true->listOf(uiLabel("Another answer disagrees","Jawapan lain bercanggah"),moment(entry.at,false))
                entry.dream!=null->listOf(uiLabel("From an AI answer","Dari jawapan AI"),moment(entry.at,false))
                else->listOf(if(entry.topic.isBlank())uiLabel("Note","Nota") else topicLabel(entry.topic),moment(entry.at,false),
                    if(entry.changes>0)uiLabel("changed ${entry.changes}×","diubah ${entry.changes}×") else "")
            }.filter{it.isNotBlank()}.joinToString(" · ")
            Row(Modifier.fillMaxWidth().heightIn(min=50.dp).aksaraBouncyClick{onPage(MemoryPages.entry(group,entry.line))}.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
                AksaraIcon(if(entry.typed)"edit" else groupIcon(group),Modifier.size(21.dp),AksaraColors.foregroundInk)
                Column(Modifier.weight(1f)){
                    AksaraText(entry.text,size=14f,line=20f,weight=550,maxLines=3,overflow=TextOverflow.Ellipsis)
                    AksaraText(about,size=12f,line=17f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
    val (typed,learned)=entries.partition{it.typed}
    if(typed.isNotEmpty()){AksaraGroupLabelStart(uiLabel("You Wrote This","Kau Tulis Sendiri"));cluster(typed)}
    if(learned.isNotEmpty()){
        if(typed.isNotEmpty())AksaraGroupLabelStart(uiLabel("From Your Chats","Dari Chat Kau"))
        cluster(learned)
    }
    if(entries.isEmpty())AksaraSettingsCluster{AksaraSettingsLine(uiLabel("Nothing here yet","Belum ada apa-apa"),groupIcon(group),null)}
    if(group==MemoryBook.Group.FACTS&&state.learning.pendingSources>0)AksaraSettingsCluster{
        AksaraSettingsLine(state.learning.pendingSources.toString()+uiLabel(" waiting"," menunggu"),"clock",uiLabel("Read the next time the app is quiet","Dibaca bila app senyap nanti"))
    }
}

@Composable private fun MemoryDetail(state:ChatState,entry:MemoryBook.Entry,entries:List<MemoryBook.Entry>,editable:Boolean,save:(String)->Unit,onDone:()->Unit){
    var editing by rememberSaveable(entry.line){mutableStateOf(false)}
    var draft by rememberSaveable(entry.line){mutableStateOf(entry.text)}
    var refused by remember(entry.line){mutableStateOf(false)}
    var confirming by remember(entry.line){mutableStateOf(false)}
    AksaraSettingsCluster(readable=true){
        Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            if(editing){
                MemoryField(if(entry.topic.isBlank())uiLabel("Note","Nota") else topicLabel(entry.topic),draft,lines=6,enabled=editable){draft=it;refused=false}
                if(refused)MemoryRefused()
            }else AksaraText(entry.text,size=16f,line=23f,weight=550)
        }
    }
    val dream=entry.dream
    if(!editing)AksaraSettingsCluster(readable=true){
        if(dream==null){
            AksaraSettingsLine(if(entry.topic.isBlank())uiLabel("Note","Nota") else topicLabel(entry.topic),groupIcon(entry.group),
                listOf(if(entry.typed)uiLabel("You wrote this","Kau tulis sendiri") else uiLabel("From your chats","Dari chat kau"),moment(entry.at)).filter{it.isNotBlank()}.joinToString(" · "))
            if(entry.changes>0)AksaraSettingsLine(uiLabel("Changed ${entry.changes}×","Diubah ${entry.changes}×"),"history",uiLabel("The newest one is used","Yang terbaru digunakan"))
        }else{
            val asked=remember(dream.source,state.archive.size){state.archive.indexOfFirst{it.id==dream.source}.let{at->state.archive.getOrNull(at-1)?.takeIf{it.role=="user"}?.text}}
            val shared=remember(entry.line,state.archive.size,state.learning.factStamps){DreamingKnowledge.shareableSources(entry.line,state.archive,state.learning.factStamps).isNotEmpty()}
            AksaraSettingsLine(uiLabel("From an AI answer","Dari jawapan AI"),"chat-module",listOfNotNull(moment(entry.at),asked?.let{uiLabel("you asked: ","kau tanya: ")+it.lineSequence().first().take(120)}).joinToString(" · "))
            AksaraSettingsLine(uiLabel("Not checked","Belum disahkan"),"info",if(dream.kind==DreamingKnowledge.Kind.FICTION)uiLabel("Part of a story, not a fact","Sebahagian cerita, bukan fakta") else uiLabel("An AI said this. It is not a confirmed fact.","AI yang kata. Ia bukan fakta yang disahkan."))
            AksaraSettingsLine(if(shared)uiLabel("Used in answers","Digunakan dalam jawapan") else uiLabel("Stays on this phone","Kekal dalam telefon ini"),if(shared)"memory" else "lock",
                if(shared)uiLabel("When a question is about it","Bila soalan berkaitan") else uiLabel("Its chat was private, deleted or corrected","Chat asalnya peribadi, dipadam atau dibetulkan"))
        }
    }
    val rivals=MemoryBook.rivals(entries,entry)
    if(rivals.isNotEmpty()&&!editing){
        AksaraGroupLabelStart(uiLabel("Another Answer Disagrees","Jawapan Lain Bercanggah"))
        rivals.forEach{rival->AksaraSettingsCluster(readable=true){Column(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText(rival.text,size=14f,line=20f)
            AksaraButton(uiLabel("Keep This One","Simpan Yang Ini"),{save(MemoryBook.keep(state.memoryNotes,rival));onDone()},Modifier.fillMaxWidth(),enabled=editable)
        }}}
        AksaraButton(uiLabel("Keep the First","Simpan Yang Pertama"),{save(MemoryBook.keep(state.memoryNotes,entry));onDone()},Modifier.fillMaxWidth(),enabled=editable)
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        if(editing){
            AksaraButton(uiLabel("Cancel","Batal"),{draft=entry.text;refused=false;editing=false},Modifier.weight(1f))
            AksaraButton(uiLabel("Save","Simpan"),{
                val next=MemoryBook.correct(state.memoryNotes,entry,draft)
                if(next==null)refused=true else{save(next);onDone()}
            },Modifier.weight(1f),enabled=editable&&draft.isNotBlank()&&draft!=entry.text)
        }else{
            // A skill is learned and approved with its own checks; here it can only be forgotten.
            if(entry.group!=MemoryBook.Group.SKILLS)AksaraButton(uiLabel("Correct","Betulkan"),{editing=true},Modifier.weight(1f),icon="edit",enabled=editable)
            AksaraButton(uiLabel("Forget","Lupakan"),{confirming=true},Modifier.weight(1f),icon="trash",enabled=editable,contentColor=AksaraSemanticColour.error)
        }
    }
    if(confirming)AksaraConfirmDialog("Forget This","Lupakan Ini",uiLabel("Aksara forgets this and does not learn it again from older chats.","Aksara lupakan ini dan tak belajar semula daripada chat lama."),
        uiLabel("Forget","Lupakan"),{confirming=false},{confirming=false;save(MemoryBook.forget(state.memoryNotes,entry));onDone()},destructive=true)
}

@Composable private fun AboutMe(state:ChatState,editable:Boolean,save:(String)->Unit,onDone:()->Unit){
    // What was typed stays while a dream adds to memory underneath; only touched fields are written.
    val first=rememberSaveable(state.loaded){ArrayList(MemoryBook.Field.entries.map{MemoryBook.read(state.memoryNotes,it)})}
    var typed by rememberSaveable(state.loaded){mutableStateOf(ArrayList(first))}
    var refused by remember{mutableStateOf(emptySet<MemoryBook.Field>())}
    val touched=MemoryBook.Field.entries.filter{typed[it.ordinal].trim()!=first[it.ordinal]}
    @Composable fun field(field:MemoryBook.Field,label:String,lines:Int=1){
        MemoryField(label,typed[field.ordinal],lines,editable){value->typed=ArrayList(typed).also{it[field.ordinal]=value};refused=refused-field}
        if(field in refused)MemoryRefused()
    }
    @Composable fun section(title:String,content:@Composable ColumnScope.()->Unit){
        AksaraGroupLabelStart(title)
        AksaraSettingsCluster(readable=true){Column(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)}
    }
    section(uiLabel("Always Used","Sentiasa Digunakan")){
        field(MemoryBook.Field.NAME,uiLabel("Name","Nama"))
        field(MemoryBook.Field.CALLED,uiLabel("What Aksara calls you","Aksara panggil kau apa"))
        field(MemoryBook.Field.LANGUAGE,uiLabel("Language","Bahasa"))
        field(MemoryBook.Field.STYLE,uiLabel("Answer style","Gaya jawapan"),2)
    }
    section(uiLabel("Used When It Matters","Digunakan Bila Berkaitan")){
        field(MemoryBook.Field.WORK,uiLabel("Work","Kerja"))
        field(MemoryBook.Field.PROJECT,uiLabel("Main project","Projek utama"),2)
        field(MemoryBook.Field.AGE,uiLabel("Age","Umur"))
        field(MemoryBook.Field.LOCATION,uiLabel("Location","Lokasi"))
        field(MemoryBook.Field.INTERESTS,uiLabel("Interests, separated by commas","Minat, asingkan dengan koma"),2)
        field(MemoryBook.Field.OTHER,uiLabel("Anything else","Apa-apa lagi"),4)
    }
    AksaraSettingsCluster(readable=true){
        AksaraSettingsLine(uiLabel("Every field is optional","Semua ruang pilihan"),"info",
            uiLabel("What Aksara calls you, or your name if that is empty, goes to the AI provider in every chat that uses memory. Keep passwords out.",
                "Panggilan kau, atau nama kalau ia kosong, dihantar ke provider AI dalam setiap chat yang guna memori. Jangan letak kata laluan."))
    }
    AksaraButton(uiLabel("Save","Simpan"),{
        val (notes,rejected)=MemoryBook.write(state.memoryNotes,touched.associateWith{typed[it.ordinal]})
        refused=rejected
        if(rejected.isEmpty()){save(notes);onDone()}
    },Modifier.fillMaxWidth(),enabled=editable&&touched.isNotEmpty())
}

@Composable private fun MemoryRefused()=AksaraText(uiLabel("Not saved. Memory keeps no passwords, private numbers or links.","Belum disimpan. Memori tak simpan kata laluan, nombor peribadi atau pautan."),size=12f,line=17f,color=AksaraSemanticColour.error)
@Composable private fun MemoryField(label:String,value:String,lines:Int,enabled:Boolean,onValue:(String)->Unit){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(3.dp)){
        AksaraText(label,size=12f,line=17f,weight=550)
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=Color.Transparent,role=LiquidGlassRole.Row){
            BasicTextField(value,{onValue(it.take(MemoryBook.MAX_VALUE))},Modifier.fillMaxWidth().heightIn(min=44.dp).padding(horizontal=12.dp,vertical=12.dp).semantics{contentDescription=label},
                enabled=enabled,singleLine=lines==1,maxLines=lines,textStyle=AksaraTypography.style(14f,20f,color=uiTextColor(AksaraUnifiedGlass.primary)),cursorBrush=SolidColor(uiAccent()))
        }
    }
}
