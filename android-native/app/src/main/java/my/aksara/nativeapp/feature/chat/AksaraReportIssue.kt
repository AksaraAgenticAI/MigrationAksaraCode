package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.InstallationToken
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private data class AksaraReportResponse(val number:Int,val url:String)

private object AksaraReportClient {
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder()
        .connectTimeout(12,TimeUnit.SECONDS).readTimeout(18,TimeUnit.SECONDS)
        .callTimeout(22,TimeUnit.SECONDS).retryOnConnectionFailure(false)
        .addInterceptor(InstallationToken.interceptor)
        .followRedirects(false).build()

    suspend fun submit(category:String,title:String,description:String):AksaraReportResponse =
        withContext(Dispatchers.IO) {
            val payload=JSONObject()
                .put("category",category)
                .put("title",title)
                .put("description",description)
                .put("publicDisclosureConfirmed",true)
            val origin=BackendRoutes.configuredOrigin.trimEnd('/')
            val request=Request.Builder()
                .url(origin+"/.netlify/functions/aksara-report-issue")
                .header("Origin",origin)
                .header("Accept","application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                val body=response.body?.string().orEmpty()
                val json=runCatching{JSONObject(body)}.getOrDefault(JSONObject())
                if(!response.isSuccessful || !json.optBoolean("success")){
                    throw IllegalStateException(json.optString("error").ifBlank{"The report could not be sent. Try again."})
                }
                val url=json.optString("url")
                require(url.startsWith("https://github.com/AksaraAgenticAI/MigrationAksaraCode/issues/")) {
                    appText("The link to the report is not valid.","Pautan laporan tidak sah.")
                }
                AksaraReportResponse(json.optInt("number"),url)
            }
        }
}

@Composable
internal fun AksaraReportIssuePage(){
    val uriHandler=LocalUriHandler.current
    val scope=rememberCoroutineScope()
    var category by rememberSaveable{mutableStateOf("bug")}
    var title by rememberSaveable{mutableStateOf("")}
    var description by rememberSaveable{mutableStateOf("")}
    var submitting by remember{mutableStateOf(false)}
    var warning by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var result by remember{mutableStateOf<AksaraReportResponse?>(null)}

    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.pageGroupGap)){
        val categories=listOf("bug" to "Bug","feature" to "Feature","ui" to "UI","other" to "Other")
        AksaraModeSegments(categories.map{it.second},categories.first{it.first==category}.second,!submitting){label->
            category=categories.first{it.second==label}.first
        }
        ReportInput(title,{title=it},uiLabel("Short title","Tajuk ringkas"),singleLine=true)
        ReportInput(description,{description=it},uiLabel("Describe the issue or suggestion","Terangkan masalah atau cadangan"),singleLine=false)
        AksaraButton(if(submitting)uiLabel("Submitting…","Menghantar…") else uiLabel("Submit","Hantar"),{
            warning=true
        },Modifier.fillMaxWidth(),height=50.dp,size=14f,enabled=!submitting&&result==null&&title.trim().length>=8&&description.trim().length>=20)
        if(error.isNotBlank())AksaraText(error,size=13f,line=18f,color=AksaraSemanticColour.error)
        result?.let{item->
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=22.dp,border=Color.Transparent){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraText(uiLabel("Report submitted","Laporan berjaya dihantar")+" · #${item.number}",size=14f,weight=650,color=AksaraSemanticColour.success)
                    AksaraButton("Open GitHub Issue",{uriHandler.openUri(item.url)},Modifier.fillMaxWidth(),height=44.dp,size=13f)
                }
            }
        }
    }
    if(warning)AksaraConfirmDialog("Public report","Laporan awam",uiLabel("This report will be published publicly. Continue?","Laporan ini akan diterbitkan secara umum. Teruskan?"),
        uiLabel("Submit","Hantar"),{warning=false},{
            submitting=true
            error=""
            scope.launch{
                try{result=AksaraReportClient.submit(category,title.trim(),description.trim())}
                catch(e:Exception){error=e.message?: "The report could not be sent."}
                finally{submitting=false}
            }
        })
}

@Composable
private fun ReportInput(value:String,onValue:(String)->Unit,hint:String,singleLine:Boolean){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=22.dp,border=Color.Transparent,refractionScale=.7f,readable=true){
        Box(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=13.dp)){
            if(value.isEmpty())AksaraText(hint,size=14f,line=21f,color=AksaraUnifiedGlass.secondary)
            BasicTextField(
                value=value,onValueChange={onValue(it.take(if(singleLine)120 else 4000))},
                modifier=Modifier.fillMaxWidth().heightIn(min=if(singleLine)22.dp else 150.dp),
                singleLine=singleLine,
                textStyle=AksaraTypography.style(14f,21f,color=uiTextColor(AksaraUnifiedGlass.primary)),
                cursorBrush=androidx.compose.ui.graphics.SolidColor(AksaraColors.foregroundInk)
            )
        }
    }
}
