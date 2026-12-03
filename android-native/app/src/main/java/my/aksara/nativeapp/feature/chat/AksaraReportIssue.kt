package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.network.BackendRoutes
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private data class AksaraReportResponse(val number:Int,val url:String)

private object AksaraReportClient {
    private val client=OkHttpClient.Builder()
        .connectTimeout(12,TimeUnit.SECONDS).readTimeout(18,TimeUnit.SECONDS)
        .callTimeout(22,TimeUnit.SECONDS).retryOnConnectionFailure(false)
        .followRedirects(false).build()

    suspend fun submit(category:String,title:String,description:String,includeDiagnostics:Boolean):AksaraReportResponse =
        withContext(Dispatchers.IO) {
            val diagnostics=JSONObject()
            if(includeDiagnostics){
                diagnostics.put("appVersion",BuildConfig.VERSION_NAME)
                diagnostics.put("androidVersion",android.os.Build.VERSION.RELEASE+" · API "+android.os.Build.VERSION.SDK_INT)
                diagnostics.put("deviceModel",android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL)
                diagnostics.put("buildCommit",BuildConfig.SOURCE_COMMIT_SHA)
                diagnostics.put("backendStatus","Native Gateway")
            }
            val payload=JSONObject()
                .put("category",category)
                .put("title",title)
                .put("description",description)
                .put("appVersion",BuildConfig.VERSION_NAME)
                .put("includeDiagnostics",includeDiagnostics)
                .put("diagnostics",diagnostics)
                .put("publicDisclosureConfirmed",true)
            val origin=BackendRoutes.PRODUCTION.trimEnd('/')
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
                    throw IllegalStateException(json.optString("error").ifBlank{"Laporan gagal dihantar. Cuba lagi."})
                }
                val url=json.optString("url")
                require(url.startsWith("https://github.com/AksaraAgenticAI/MigrationAksaraCode/issues/")) {
                    "Pautan laporan tidak sah."
                }
                AksaraReportResponse(json.optInt("number"),url)
            }
        }
}

@Composable
internal fun AksaraReportIssuePage(){
    val context=LocalContext.current
    val uriHandler=LocalUriHandler.current
    val scope=rememberCoroutineScope()
    var category by rememberSaveable{mutableStateOf("bug")}
    var title by rememberSaveable{mutableStateOf("")}
    var description by rememberSaveable{mutableStateOf("")}
    var diagnostics by rememberSaveable{mutableStateOf(false)}
    var submitting by remember{mutableStateOf(false)}
    var warning by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var result by remember{mutableStateOf<AksaraReportResponse?>(null)}

    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)){
        AksaraText("Report a Problem",size=13f,weight=650,color=AksaraColors.gold)
        AksaraText("Laporan akan diterbitkan secara umum dalam GitHub Issues Aksara. Jangan masukkan kata laluan, API key, token, e-mel, nombor telefon atau kandungan perbualan peribadi.",size=10.5f,line=15f,color=AksaraUnifiedGlass.secondary)
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
            listOf("bug" to "Bug","feature" to "Feature","ui" to "UI","other" to "Other").forEach{(key,label)->
                AksaraButton(if(category==key)"✓ $label" else label,{category=key},Modifier.weight(1f),height=32.dp,size=9f)
            }
        }
        ReportInput(title,{title=it},"Tajuk ringkas",singleLine=true)
        ReportInput(description,{description=it},"Terangkan masalah atau cadangan",singleLine=false)
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
            androidx.compose.material3.Checkbox(checked=diagnostics,onCheckedChange={diagnostics=it})
            AksaraText("Sertakan diagnostik asas (pilihan)",size=10.5f)
        }
        AksaraText("Diagnostik hanya merangkumi versi aplikasi, versi Android, model peranti dan status gateway. Sejarah chat tidak dihantar.",size=9.5f,line=14f,color=AksaraUnifiedGlass.secondary)
        AksaraButton(if(submitting)"Menghantar..." else "Review & Submit",{
            warning=true
        },Modifier.fillMaxWidth(),height=38.dp,size=10.5f,enabled=!submitting&&result==null&&title.trim().length>=8&&description.trim().length>=20)
        if(error.isNotBlank())AksaraText(error,size=10f,line=14f,color=AksaraColors.gold)
        result?.let{item->
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraText("Laporan berjaya dihantar · #${item.number}",size=11f,weight=650,color=AksaraColors.gold)
                    AksaraButton("Open GitHub Issue",{uriHandler.openUri(item.url)},Modifier.fillMaxWidth(),height=34.dp,size=10f)
                }
            }
        }
    }
    if(warning){
        AlertDialog(
            onDismissRequest={warning=false},
            title={AksaraText("Laporan awam",size=15f,weight=700)},
            text={AksaraText("Laporan ini akan diterbitkan secara umum di GitHub Issues. Kau dah semak tajuk dan penerangan serta pastikan tiada maklumat peribadi, token, API key atau kandungan chat? Penghantaran hanya berlaku selepas pengesahan ini.",size=12f,line=18f)},
            confirmButton={TextButton(onClick={
                warning=false
                submitting=true
                error=""
                scope.launch{
                    try{result=AksaraReportClient.submit(category,title.trim(),description.trim(),diagnostics)}
                    catch(e:Exception){error=e.message?: "Laporan gagal dihantar."}
                    finally{submitting=false}
                }
            }){AksaraText("Confirm & Submit",size=12f,color=AksaraColors.gold)}},
            dismissButton={TextButton(onClick={warning=false}){AksaraText("Cancel",size=12f)}}
        )
    }
}

@Composable
private fun ReportInput(value:String,onValue:(String)->Unit,hint:String,singleLine:Boolean){
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
        Box(Modifier.fillMaxWidth().padding(horizontal=11.dp,vertical=9.dp)){
            if(value.isEmpty())AksaraText(hint,size=10.5f,color=AksaraUnifiedGlass.secondary)
            BasicTextField(
                value=value,onValueChange={onValue(it.take(if(singleLine)120 else 4000))},
                modifier=Modifier.fillMaxWidth().heightIn(min=if(singleLine)22.dp else 112.dp),
                singleLine=singleLine,
                textStyle=androidx.compose.ui.text.TextStyle(color=AksaraUnifiedGlass.primary,fontSize=12.sp,lineHeight=18.sp),
                cursorBrush=androidx.compose.ui.graphics.SolidColor(AksaraColors.gold)
            )
        }
    }
}
