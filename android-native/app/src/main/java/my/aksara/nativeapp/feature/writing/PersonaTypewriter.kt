package my.aksara.nativeapp.feature.writing

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.core.PersonaProfile
import my.aksara.nativeapp.feature.core.PersonaAbout

/** Same paper/ribbon, key classification and mechanical feedback as Typewriter.
 * No strike-through repair or sheet splitting: Markdown must survive byte-for-byte. */
@Composable internal fun PersonaTypewriter(onBack:()->Unit){
    val context=LocalContext.current
    val view=LocalView.current
    val scope=rememberCoroutineScope()
    val settings=remember(context){context.getSharedPreferences("aksara_writing",android.content.Context.MODE_PRIVATE)}
    var saved by remember{mutableStateOf(PersonaProfile.read(context))}
    var editing by rememberSaveable{mutableStateOf(false)}
    var draft by rememberSaveable(stateSaver=TextFieldValue.Saver){mutableStateOf(TextFieldValue(saved))}
    var error by remember{mutableStateOf(false)}
    var saving by remember{mutableStateOf(false)}
    val doc=remember{WritingDocument("persona",title="Persona.md",size=15)}
    val style=writingStyle(doc)
    val machine=remember(editing){if(editing)TypewriterSound(context) else null}
    DisposableEffect(machine){onDispose{machine?.release()}}
    LaunchedEffect(machine){if(settings.getBoolean("sound",true))machine?.prepare()}
    BackHandler(enabled=editing){if(!saving){editing=false;draft=TextFieldValue(saved);error=false}}
    val scroll=rememberScrollState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Column(Modifier.fillMaxWidth().background(Color(doc.paper.paper)).padding(18.dp)){
            if(editing){
                BasicTextField(draft,{next->
                    if(next.text.length<=PersonaProfile.MAX_LENGTH){
                        val event=typeOnPage(draft.text,emptyList(),next.text,next.selection.start,next.selection.end,false)
                        draft=next
                        if(event.key!=TypeKey.NONE){
                            if(settings.getBoolean("sound",true))machine?.key(event.key)
                            if(settings.getBoolean("haptics",true))AksaraHaptics.play(view,if(event.key==TypeKey.RETURN)AksaraHapticEvent.CONFIRM else AksaraHapticEvent.SLIDER_TICK)
                        }
                        error=false
                    }
                },Modifier.fillMaxWidth(),enabled=!saving,textStyle=style,cursorBrush=SolidColor(Color(doc.inkColor)))
            }else saved.split("\n").forEach{line->
                if(line.startsWith("# "))Text(line.removePrefix("# "),style=style.copy(fontSize=19.sp,fontWeight=FontWeight.Bold))
                else if(line.isEmpty())Spacer(Modifier.height(12.dp))
                else Text(line,style=style)
            }
        }
        PersonaAbout()
        if(error)AksaraText(uiLabel("Could not save. Use 1–6000 characters and remove sensitive values.","Gagal menyimpan. Gunakan 1–6000 aksara tanpa nilai sensitif."),color=AksaraSemanticColour.error,size=12f)
        if(editing){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraButton(uiLabel("Cancel","Batal"),{draft=TextFieldValue(saved);editing=false;error=false},Modifier.weight(1f),enabled=!saving)
                AksaraButton(uiLabel("Save","Simpan"),{
                    val value=draft.text;saving=true
                    scope.launch{
                        val ok=withContext(Dispatchers.IO){runCatching{PersonaProfile.save(context,value)}.getOrDefault(false)}
                        saving=false;error=!ok
                        if(ok){saved=value;editing=false}
                    }
                },Modifier.weight(1f),enabled=!saving)
            }
            AksaraButton(uiLabel("Reset to default","Tetapkan semula"),{draft=TextFieldValue(PersonaProfile.default(context));error=false},Modifier.fillMaxWidth(),enabled=!saving)
        }else AksaraButton(uiLabel("Edit","Edit"),{draft=TextFieldValue(saved);editing=true},Modifier.fillMaxWidth(),icon="pencil")
    }
}
