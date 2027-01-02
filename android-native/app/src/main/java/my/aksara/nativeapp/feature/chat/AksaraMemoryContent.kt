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
    private const val DREAM="dream:"
    fun dream(at:Long)=DREAM+at
    fun dreamOf(page:String)=page.takeIf{it.startsWith(DREAM)}?.removePrefix(DREAM)?.toLongOrNull()
    /** The same note, opened from a dream: back leads to that dream. */
    fun entry(group:MemoryBook.Group,line:String,dream:Long)=ENTRY+group.name+"@"+dream+":"+line
    fun group(group:MemoryBook.Group)=GROUP+group.name
    fun entry(group:MemoryBook.Group,line:String)=ENTRY+group.name+":"+line
    fun groupOf(page:String)=MemoryBook.Group.entries.firstOrNull{
        it.name==if(page.startsWith(ENTRY))page.removePrefix(ENTRY).substringBefore(':').substringBefore('@') else page.removePrefix(GROUP)}
    fun lineOf(page:String)=page.takeIf{it.startsWith(ENTRY)}?.removePrefix(ENTRY)?.substringAfter(':')
    fun parent(page:String)=when{
        page==HOME->""
        page.startsWith(ENTRY)->page.removePrefix(ENTRY).substringBefore(':').let{if('@' in it)DREAM+it.substringAfter('@') else GROUP+it}
        page.startsWith(DREAM)->HISTORY
        else->HOME
    }
    @Composable fun title(page:String)=when{
        page==ABOUT->uiLabel("About Me","Tentang Aku")
        page==HISTORY->uiLabel("Dream History","Sejarah Dreaming")
        page==HOME->"Dreaming Memory"
        dreamOf(page)!=null->moment(dreamOf(page)!!)
        page.startsWith(ENTRY)->uiLabel("Memory","Memori")
        else->groupOf(page)?.let{groupTitle(it)}?:"Dreaming Memory"
    }
}

@Composable private fun groupTitle(group:MemoryBook.Group)=when(group){
    MemoryBook.Group.FACTS->uiLabel("Facts and Preferences","Fakta dan Pilihan")
    MemoryBook.Group.PEOPLE->uiLabel("People","Orang")
    MemoryBook.Group.PROJECTS->uiLabel("Projects","Projek")
    MemoryBook.Group.KNOWLEDGE->uiLabel("Knowledge","Pengetahuan")
    MemoryBook.Group.DECISIONS->uiLabel("Decisions and Research","Keputusan dan Kajian")
    MemoryBook.Group.IDEAS->uiLabel("Ideas","Idea")
    MemoryBook.Group.DISAGREE->uiLabel("Answers That Disagree","Jawapan Bercanggah")
    MemoryBook.Group.SKILLS->uiLabel("Aksara Skills","Kemahiran Aksara")
}
private fun groupIcon(group:MemoryBook.Group)=when(group){
    MemoryBook.Group.FACTS->"memory"
    MemoryBook.Group.PEOPLE->"account"
    MemoryBook.Group.PROJECTS->"chat-module"
    MemoryBook.Group.KNOWLEDGE->"documents"
    MemoryBook.Group.DECISIONS->"research"
    MemoryBook.Group.IDEAS->"idea"
    MemoryBook.Group.DISAGREE->"warning"
    MemoryBook.Group.SKILLS->"skills"
}
/** Known topics in the app's language; anything else is shown as it was written. */
@Composable private fun topicLabel(topic:String):String {
    val label=mapOf("identiti" to uiLabel("Name","Nama"),"panggilan" to uiLabel("Called","Panggilan"),"bahasa" to uiLabel("Language","Bahasa"),
        "gaya jawapan" to uiLabel("Answer style","Gaya jawapan"),"peranan" to uiLabel("Work","Kerja"),"projek utama" to uiLabel("Main project","Projek utama"),
        "projek peribadi" to uiLabel("Personal project","Projek peribadi"),"umur" to uiLabel("Age","Umur"),"tarikh lahir" to uiLabel("Birth date","Tarikh lahir"),"lokasi" to uiLabel("Location","Lokasi"),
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
            page==MemoryPages.HISTORY->DreamHistory(state,onPage)
            MemoryPages.dreamOf(page)!=null->{
                val dream=state.learning.dreams.firstOrNull{it.at==MemoryPages.dreamOf(page)}
                if(dream!=null)DreamDetail(dream,entries,onPage)
                // A reading that goes on belongs to the same dream, which then has a newer time.
                else LaunchedEffect(page,state.loaded){if(state.loaded)onPage(MemoryPages.HISTORY)}
            }
            line!=null&&entries.any{it.line==line&&it.person!=null}->
                PersonDetail(state,entries.first{it.line==line},editable,save){onPage(MemoryPages.parent(page))}
            line!=null->{
                val entry=entries.firstOrNull{it.line==line}
                if(entry!=null)MemoryDetail(state,entry,entries,editable,save,onDone={onPage(MemoryPages.parent(page))})
                // Changed or forgotten meanwhile, by a chat or on another page.
                else LaunchedEffect(line,state.loaded){if(state.loaded)onPage(MemoryPages.parent(page))}
            }
            group!=null->MemoryList(state,group,MemoryBook.of(entries,group),onPage)
            else->DreamingHome(state,entries,onPage,onMemory)
        }
    }
}

@Composable private fun DreamingHome(state:ChatState,entries:List<MemoryBook.Entry>,onPage:(String)->Unit,onMemory:(Boolean,String)->Unit){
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
                DreamCount(entries.count{it.dream==null||it.idea},uiLabel("About you","Tentang kau"),Modifier.weight(1f))
                DreamCount(entries.count{it.dream!=null&&!it.idea},uiLabel("From answers","Dari jawapan"),Modifier.weight(1f))
                DreamCount(state.learning.pendingSources,uiLabel("Waiting","Menunggu"),Modifier.weight(1f))
            }
        }
    }
    AksaraSettingsCluster {
        AksaraSettingsSwitch(uiLabel("Memory","Memori"),state.memoryEnabled,{onMemory(it,state.memoryNotes)},state.loaded&&!state.busy,"memory")
        if(state.loaded&&state.memoryEnabled)AksaraSettingsRow(uiLabel("About Me","Tentang Aku"),"account",{onPage(MemoryPages.ABOUT)})
    }
    if(!state.loaded||!state.memoryEnabled)return
    val groups=MemoryBook.Group.entries.map{it to MemoryBook.of(entries,it)}.filter{it.second.isNotEmpty()}
    if(groups.isNotEmpty()){
        AksaraGroupLabelStart(uiLabel("What Aksara Remembers","Apa Aksara Ingat"))
        AksaraSettingsCluster {
            groups.forEach{(group,rows)->
                AksaraSettingsAlignedRow(groupTitle(group),{onPage(MemoryPages.group(group))},
                    trailing={AksaraText(rows.size.toString(),size=14f,weight=600)}){AksaraIcon(groupIcon(group),Modifier.size(21.dp),AksaraColors.foregroundInk)}
            }
        }
    }
    AksaraSettingsCluster {
        AksaraSettingsRow(uiLabel("Dream History","Sejarah Dreaming"),"history",{onPage(MemoryPages.HISTORY)})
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

private const val LIST_STEP=60
@Composable private fun MoreRows(left:Int,onMore:()->Unit){
    if(left>0)AksaraSettingsRow(uiLabel("Show more","Tunjuk lagi")+" · "+left,"add",onMore)
}
@Composable private fun DreamHistory(state:ChatState,onPage:(String)->Unit){
    AksaraSettingsCluster {
        if(state.learning.dreams.isEmpty())AksaraSettingsLine(uiLabel("No dream yet","Belum pernah Dreaming"),"history",uiLabel("The first appears after a finished chat, when the app is quiet.","Yang pertama muncul selepas chat siap, masa app senyap."))
        var shown by rememberSaveable{mutableStateOf(LIST_STEP)}
        state.learning.dreams.asReversed().take(shown).forEach{dream->AksaraSettingsRow(moment(dream.at),"dreaming-memory",{onPage(MemoryPages.dream(dream.at))})}
        MoreRows(state.learning.dreams.size-shown){shown+=LIST_STEP}
    }
}

/** What one dream learned and changed, as long as it still says that. Each opens its own page, where it is corrected or forgotten. */
@Composable private fun DreamDetail(dream:my.aksara.nativeapp.core.storage.DreamRecord,entries:List<MemoryBook.Entry>,onPage:(String)->Unit){
    val added=dream.added?.let{MemoryBook.find(entries,it,dream.at).same};val revised=dream.revised?.let{MemoryBook.find(entries,it,dream.at).same}
    val gone=(dream.added.orEmpty().size-added.orEmpty().size)+(dream.revised.orEmpty().size-revised.orEmpty().size)
    AksaraSettingsCluster(readable=true){
        AksaraSettingsLine(dreamResult(dream),"dreaming-memory",when{
            added==null->uiLabel("What it learned was not noted in this version yet.","Apa yang dipelajari belum dicatat dalam versi ini.")
            gone>0->uiLabel("$gone of them were changed or forgotten since.","$gone daripadanya telah diubah atau dilupakan.")
            else->null})
    }
    @Composable fun rows(title:String,notes:List<MemoryBook.Entry>?){
        if(notes.isNullOrEmpty())return
        AksaraGroupLabelStart(title)
        AksaraSettingsCluster(readable=true){notes.forEach{entry->MemoryTitle(entry,entry.group){onPage(MemoryPages.entry(entry.group,entry.line,dream.at))}}}
    }
    rows(uiLabel("Learned","Dipelajari"),added)
    rows(uiLabel("Changed","Diubah"),revised)
}
@Composable private fun MemoryTitle(entry:MemoryBook.Entry,group:MemoryBook.Group,onClick:()->Unit)=
    Row(Modifier.fillMaxWidth().heightIn(min=50.dp).aksaraBouncyClick(onClick=onClick).padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
        AksaraIcon(groupIcon(group),Modifier.size(21.dp),AksaraColors.foregroundInk)
        AksaraText(entry.text,Modifier.weight(1f),size=14f,line=20f,weight=550,maxLines=3,overflow=TextOverflow.Ellipsis)
    }

@Composable private fun PersonDetail(state:ChatState,entry:MemoryBook.Entry,editable:Boolean,save:(String)->Unit,onDone:()->Unit){
    val person=entry.person?:return
    var editing by rememberSaveable(entry.line){mutableStateOf(false)}
    var typed by rememberSaveable(entry.line){mutableStateOf(arrayListOf(person.name,person.relation,person.age.filter{it.isDigit()},person.place,person.more.joinToString("\n")))}
    var refused by remember(entry.line){mutableStateOf(false)}
    var confirming by remember(entry.line){mutableStateOf(false)}
    val labels=listOf(uiLabel("Name","Nama"),uiLabel("Relation","Hubungan"),uiLabel("Age","Umur"),uiLabel("Location","Lokasi"),uiLabel("Anything else","Apa-apa lagi"))
    AksaraSettingsCluster(readable=true){
        if(editing)Column(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            labels.forEachIndexed{i,label->MemoryField(label,typed[i],if(i==labels.lastIndex)4 else 1,editable){value->typed=ArrayList(typed).also{it[i]=value};refused=false}}
            if(refused)MemoryRefused()
        }else{
            Column(Modifier.fillMaxWidth().padding(vertical=10.dp)){AksaraText(person.name,size=18f,line=25f,weight=600,family=AksaraTypography.heading)}
            listOf(person.relation to "account",person.age to "calendar",person.place to "location").forEachIndexed{i,(value,icon)->
                if(value.isNotBlank())AksaraSettingsLine(value,icon,labels[i+1])}
            person.more.forEach{AksaraSettingsLine(it,"memory",null)}
        }
    }
    if(!editing)AksaraSettingsCluster(readable=true){
        AksaraSettingsLine(if(entry.typed)uiLabel("You wrote this","Kau tulis sendiri") else uiLabel("From your chats","Dari chat kau"),"chat-module",moment(entry.at).ifBlank{null})
        AksaraSettingsLine(uiLabel("Used only when you ask about ${person.name}","Digunakan bila kau tanya pasal ${person.name} sahaja"),"lock",uiLabel("Only then does it go to the AI provider.","Masa itu sahaja ia dihantar ke provider AI."))
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        if(editing){
            AksaraButton(uiLabel("Cancel","Batal"),{refused=false;editing=false},Modifier.weight(1f))
            AksaraButton(uiLabel("Save","Simpan"),{
                val next=MemoryBook.correctPerson(state.memoryNotes,entry,KnownPerson(typed[0],typed[1],typed[2],typed[3],typed[4].lines()))
                if(next==null)refused=true else{save(next);onDone()}
            },Modifier.weight(1f),enabled=editable&&typed[0].isNotBlank())
        }else{
            AksaraButton(uiLabel("Correct","Betulkan"),{editing=true},Modifier.weight(1f),icon="edit",enabled=editable)
            AksaraButton(uiLabel("Forget","Lupakan"),{confirming=true},Modifier.weight(1f),icon="trash",enabled=editable,contentColor=AksaraSemanticColour.error)
        }
    }
    if(confirming)ForgetDialog({confirming=false}){confirming=false;save(MemoryBook.forget(state.memoryNotes,entry));onDone()}
}
@Composable private fun ForgetDialog(onCancel:()->Unit,onForget:()->Unit)=
    AksaraConfirmDialog("Forget This","Lupakan Ini",uiLabel("Aksara forgets this and does not learn it again from older chats.","Aksara lupakan ini dan tak belajar semula daripada chat lama."),
        uiLabel("Forget","Lupakan"),onCancel,onForget,destructive=true)

/** The name of a topic in the language of the app, or null for a note without one. */
@Composable internal fun subjectLabel(id:String?)=id?.let(MemoryMeaning::subject)?.let{uiLabel(it.english,it.malay)}

@Composable private fun MemoryList(state:ChatState,group:MemoryBook.Group,entries:List<MemoryBook.Entry>,onPage:(String)->Unit){
    // The page draws every row it holds, so a long list is opened piece by piece.
    @Composable fun cluster(rows:List<MemoryBook.Entry>)=AksaraSettingsCluster(readable=true){
        var shown by rememberSaveable(group){mutableStateOf(LIST_STEP)}
        rows.take(shown).forEach{entry->
            // A person is a name here; the rest is on their page.
            if(entry.person!=null){MemoryTitle(entry,group){onPage(MemoryPages.entry(group,entry.line))};return@forEach}
            val about=when{
                entry.idea->listOf(uiLabel("Your idea","Idea kau"),moment(entry.at,false))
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
        MoreRows(rows.size-shown){shown+=LIST_STEP}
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
            val asked=remember(dream.source,state.archive.size){state.archive.indexOfFirst{it.id==dream.source}.let{at->state.archive.getOrNull(if(entry.idea)at else at-1)?.takeIf{it.role=="user"}?.text}}
            val shared=remember(entry.line,state.archive.size,state.learning.factStamps){DreamingKnowledge.shareableSources(entry.line,state.archive,state.learning.factStamps).isNotEmpty()}
            if(entry.idea)AksaraSettingsLine(uiLabel("You said this in a chat","Kau cakap dalam chat"),"chat-module",moment(entry.at))
            else AksaraSettingsLine(uiLabel("From an AI answer","Dari jawapan AI"),"chat-module",listOfNotNull(moment(entry.at),asked?.let{uiLabel("you asked: ","kau tanya: ")+it.lineSequence().first().take(120)}).joinToString(" · "))
            if(entry.idea)AksaraSettingsLine(uiLabel("An idea","Satu idea"),"info",uiLabel("Not a fact and not a decision","Bukan fakta dan bukan keputusan"))
            else AksaraSettingsLine(uiLabel("Not checked","Belum disahkan"),"info",if(dream.kind==DreamingKnowledge.Kind.FICTION)uiLabel("Part of a story, not a fact","Sebahagian cerita, bukan fakta") else uiLabel("An AI said this. It is not a confirmed fact.","AI yang kata. Ia bukan fakta yang disahkan."))
            AksaraSettingsLine(if(shared)uiLabel("Used in answers","Digunakan dalam jawapan") else uiLabel("Stays on this phone","Kekal dalam telefon ini"),if(shared)"memory" else "lock",
                if(shared)uiLabel("When a question is about it","Bila soalan berkaitan") else uiLabel("Its chat was private, deleted or corrected","Chat asalnya peribadi, dipadam atau dibetulkan"))
        }
        subjectLabel(state.learning.topics[MemoryBook.subjectRef(entry)])?.let{AksaraSettingsLine(it,"graph",uiLabel("Topic","Topik"))}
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
    if(confirming)ForgetDialog({confirming=false}){confirming=false;save(MemoryBook.forget(state.memoryNotes,entry));onDone()}
}

@Composable private fun AboutMe(state:ChatState,editable:Boolean,save:(String)->Unit,onDone:()->Unit){
    // What was typed stays while a dream adds to memory underneath; only touched fields are written.
    val first=rememberSaveable(state.loaded){ArrayList(MemoryBook.Field.entries.map{MemoryBook.read(state.memoryNotes,it)})}
    var typed by rememberSaveable(state.loaded){mutableStateOf(ArrayList(first))}
    var refused by remember{mutableStateOf(emptySet<MemoryBook.Field>())}
    val touched=MemoryBook.Field.entries.filter{typed[it.ordinal].trim()!=first[it.ordinal]}
    @Composable fun field(field:MemoryBook.Field,label:String,lines:Int=1){
        MemoryField(label,typed[field.ordinal],lines,editable){value->typed=ArrayList(typed).also{it[field.ordinal]=value};refused=refused-field}
        if(field in refused){if(field==MemoryBook.Field.BIRTH)AksaraText(uiLabel("Not saved. Write it like 14/3/1995.","Belum disimpan. Tulis macam 14/3/1995."),size=12f,line=17f,color=AksaraSemanticColour.error) else MemoryRefused()}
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
        field(MemoryBook.Field.BIRTH,uiLabel("Birth date","Tarikh lahir"))
        // A birth date says the age, and keeps saying it right.
        if(typed[MemoryBook.Field.BIRTH.ordinal].isBlank())field(MemoryBook.Field.AGE,uiLabel("Age","Umur"))
        field(MemoryBook.Field.LOCATION,uiLabel("Location","Lokasi"))
        field(MemoryBook.Field.INTERESTS,uiLabel("Interests, separated by commas","Minat, asingkan dengan koma"),2)
        field(MemoryBook.Field.OTHER,uiLabel("Anything else","Apa-apa lagi"),4)
    }
    AksaraSettingsCluster(readable=true){
        AksaraSettingsLine(uiLabel("Every field is optional","Semua ruang pilihan"),"info",
            uiLabel("What Aksara calls you, or your name if that is empty, goes to the AI provider in every chat that uses memory. Your birth date stays on this phone; only your age is sent. Keep passwords out.",
                "Panggilan kau, atau nama kalau ia kosong, dihantar ke provider AI dalam setiap chat yang guna memori. Tarikh lahir kekal dalam telefon ini; umur sahaja yang dihantar. Jangan letak kata laluan."))
    }
    AksaraButton(uiLabel("Save","Simpan"),{
        val (notes,rejected)=MemoryBook.write(state.memoryNotes,touched.filterNot{it==MemoryBook.Field.AGE&&typed[MemoryBook.Field.BIRTH.ordinal].isNotBlank()}.associateWith{typed[it.ordinal]})
        refused=rejected
        if(rejected.isEmpty()){save(notes);onDone()}
    },Modifier.fillMaxWidth(),enabled=editable&&touched.isNotEmpty())
}

@Composable private fun MemoryRefused()=AksaraText(uiLabel("Not saved. Memory keeps no passwords, private numbers or links.","Belum disimpan. Memori tak simpan kata laluan, nombor peribadi atau pautan."),size=12f,line=17f,color=AksaraSemanticColour.error)
@Composable private fun MemoryField(label:String,value:String,lines:Int,enabled:Boolean,onValue:(String)->Unit){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(3.dp)){
        AksaraText(label,size=12f,line=17f,weight=550)
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,border=Color.Transparent,role=LiquidGlassRole.Row){
            BasicTextField(value,onValue,Modifier.fillMaxWidth().heightIn(min=44.dp).padding(horizontal=12.dp,vertical=12.dp).semantics{contentDescription=label},
                enabled=enabled,singleLine=lines==1,maxLines=lines,textStyle=AksaraTypography.style(14f,20f,color=uiTextColor(AksaraUnifiedGlass.primary)),cursorBrush=SolidColor(uiAccent()))
        }
    }
}
