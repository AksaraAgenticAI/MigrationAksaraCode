package my.aksara.nativeapp.core.storage

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.AksaraGlobalSearchField
import my.aksara.nativeapp.core.design.uiLabel
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

@Composable internal fun ArtifactTextPreview(name:String,raw:String){
    var query by remember(name){mutableStateOf("")}
    var numbers by remember(name){mutableStateOf(false)}
    var structuredView by remember(name){mutableStateOf(true)}
    val ext=name.substringAfterLast('.',"").lowercase()
    val table=remember(name,raw){if(ext=="csv")runCatching{ArtifactStructuredData.csv(raw)}.getOrNull() else null}
    val tree=remember(name,raw){if(ext in setOf("json","ipynb"))runCatching{ArtifactStructuredData.json(raw)}.getOrNull() else null}
    val code=remember(name){name.substringAfterLast('.',"").lowercase() in setOf("py","sh","bash","js","ts","kt","java","c","cpp","rs","go","sql","json","ipynb","html","htm","css","xml","yaml","yml","toml")}
    val text=remember(name,raw){ArtifactReadPreview.structured(name,raw)}
    val display=remember(text,numbers){if(numbers)text.lineSequence().take(8000).mapIndexed{i,line->(i+1).toString().padStart(4)+"  "+line}.joinToString("\n") else text}
    val styled=remember(display,query,code){
        buildAnnotatedString{
            append(display)
            if(code){
                val token=Regex("""\b(?:def|class|return|import|from|if|else|elif|for|while|try|except|finally|fun|val|var|const|let|function|public|private|SELECT|FROM|WHERE|true|false|null|None|True|False|async|await|fn|struct)\b""")
                token.findAll(display).take(8000).forEach{addStyle(SpanStyle(color=Color(0xFFE5B96F)),it.range.first,it.range.last+1)}
            }
            if(query.isNotBlank()){
                var at=0;var hits=0
                while(hits<2000){val found=display.indexOf(query,at,ignoreCase=true);if(found<0)break
                    addStyle(SpanStyle(background=Color(0xFF695321),color=Color.White),found,found+query.length);at=found+query.length;hits++}
            }
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(table!=null||tree!=null){
            TextButton(onClick={structuredView=!structuredView}){Text(if(structuredView)"View Source" else if(table!=null)"Data Grid" else "JSON Tree",fontSize=11.sp)}
            if(structuredView){
                if(table!=null)ArtifactCsvGrid(table) else tree?.let{ArtifactJsonTree(it)}
                return@Column
            }
        }
        AksaraGlobalSearchField(query,{query=it},contentDescription="Find in preview",maxLength=120)
        Row{TextButton(onClick={numbers=!numbers}){Text(if(numbers)"Hide line numbers" else "Line numbers",fontSize=11.sp)}
            if(query.isNotBlank())Text(if(text.contains(query,true))"Match found" else "No match",fontSize=11.sp)}
        SelectionContainer{Text(styled,fontFamily=FontFamily.Monospace,fontSize=11.sp,modifier=Modifier.heightIn(max=240.dp).verticalScroll(rememberScrollState()))}
    }
}

@Composable internal fun ArtifactStaticHtml(raw:String, previewModifier:Modifier=Modifier.fillMaxWidth().height(260.dp)){
    var interactive by remember(raw){mutableStateOf(false)}
    Column{
    TextButton(onClick={interactive=!interactive}){Text(if(interactive)uiLabel("Stop interactive preview","Hentikan pratonton interaktif") else uiLabel("Enable local interactivity","Aktifkan interaksi setempat"),fontSize=11.sp)}
    if(interactive)Text(uiLabel("Local scripts enabled; network and file access blocked.","Skrip setempat aktif; akses rangkaian dan fail disekat."),fontSize=10.sp)
    key(raw,interactive){AndroidView(factory={ctx->WebView(ctx).apply{
        settings.javaScriptEnabled=false
        if(interactive)settings.javaScriptEnabled=true
        settings.allowFileAccess=false
        settings.allowContentAccess=false
        settings.blockNetworkLoads=true
        settings.domStorageEnabled=false
        settings.javaScriptCanOpenWindowsAutomatically=false
        settings.setSupportMultipleWindows(false)
        settings.setGeolocationEnabled(false)
        settings.mediaPlaybackRequiresUserGesture=true
        webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=true
        }
        settings.allowFileAccessFromFileURLs=false
        settings.allowUniversalAccessFromFileURLs=false
        val scripts=if(interactive)" script-src 'unsafe-inline';" else ""
        loadDataWithBaseURL(null,"<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none';"+scripts+" style-src 'unsafe-inline'; img-src data:; form-action 'none'; base-uri 'none'\">"+raw,"text/html","UTF-8",null)
    }},modifier=previewModifier,onRelease={it.stopLoading();it.destroy()})}
    }
}

@Composable internal fun ArtifactAnimatedGif(file:File){
    var drawable by remember(file){mutableStateOf<Drawable?>(null)}
    var failed by remember(file){mutableStateOf(false)}
    LaunchedEffect(file){
        if(Build.VERSION.SDK_INT<28){failed=true;return@LaunchedEffect}
        try{
            drawable=withContext(Dispatchers.IO){
                require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)&&file.length() in 1..(16L*1024*1024))
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)){decoder,info,_->
                    val width=info.size.width;val height=info.size.height
                    require(width>0&&height>0&&width.toLong()*height<=16_000_000L)
                    val scale=minOf(1f,720f/maxOf(width,height))
                    decoder.setTargetSize((width*scale).toInt().coerceAtLeast(1),(height*scale).toInt().coerceAtLeast(1))
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    if(failed)Text("GIF preview unavailable. Use Open With.",fontSize=11.sp)
    else drawable?.let{d->AndroidView(factory={ctx->android.widget.ImageView(ctx).apply{scaleType=android.widget.ImageView.ScaleType.FIT_CENTER;setImageDrawable(d);if(Build.VERSION.SDK_INT>=28)(d as? AnimatedImageDrawable)?.start()}},modifier=Modifier.fillMaxWidth().height(240.dp),onRelease={if(Build.VERSION.SDK_INT>=28)(d as? AnimatedImageDrawable)?.stop();it.setImageDrawable(null)})}?:Text("Loading GIF…",fontSize=11.sp)
}

@Composable private fun ArtifactCsvGrid(rows:List<List<String>>){
    var page by remember(rows){mutableIntStateOf(0)}
    val pages=(rows.size+24)/25
    Column{
        Row{TextButton(onClick={page--},enabled=page>0){Text("Previous")};Text("Page "+(page+1)+"/"+pages,fontSize=11.sp);TextButton(onClick={page++},enabled=page+1<pages){Text("Next")}}
        Column(Modifier.heightIn(max=260.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())){
            rows.drop(page*25).take(25).forEachIndexed{idx,row->
                Row{Text((page*25+idx+1).toString(),modifier=Modifier.width(40.dp).padding(4.dp),fontSize=10.sp)
                    row.forEach{value->SelectionContainer{Text(value,modifier=Modifier.width(120.dp).padding(4.dp),fontSize=11.sp,maxLines=4)}}}
                HorizontalDivider()
            }
        }
        Text("Read-only · "+rows.size+" rows",fontSize=10.sp)
    }
}
@Composable private fun ArtifactJsonTree(nodes:List<ArtifactStructuredData.Node>){
    var closed by remember(nodes){mutableStateOf(setOf<String>())}
    var query by remember(nodes){mutableStateOf("")}
    var page by remember(nodes,query,closed){mutableIntStateOf(0)}
    val visible=remember(nodes,closed,query){nodes.filter{n->closed.none{n.path.startsWith(it+"/")}&&(query.isBlank()||n.label.contains(query,true)||n.value.contains(query,true))}}
    Column{
        AksaraGlobalSearchField(query,{query=it},contentDescription="Search tree",maxLength=120)
        Row{TextButton(onClick={page--},enabled=page>0){Text("Previous")};TextButton(onClick={page++},enabled=(page+1)*80<visible.size){Text("Next")}}
        Column(Modifier.heightIn(max=250.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())){
            visible.drop(page*80).take(80).forEach{n->
                Row(Modifier.padding(start=(n.depth.coerceAtMost(12)*10).dp)){
                    if(n.branch)TextButton(onClick={closed=if(n.path in closed)closed-n.path else closed+n.path}){Text(if(n.path in closed)"+" else "−",fontSize=12.sp)}
                    SelectionContainer{Text(n.label+": "+n.value, fontFamily=FontFamily.Monospace,fontSize=11.sp,modifier=Modifier.padding(4.dp))}
                }
            }
        }
        Text("Read-only · "+visible.size+" visible nodes",fontSize=10.sp)
    }
}
