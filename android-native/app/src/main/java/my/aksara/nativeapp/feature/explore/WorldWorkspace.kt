package my.aksara.nativeapp.feature.explore

import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraGlobalSelector
import my.aksara.nativeapp.feature.today.TodayRepository
import org.json.JSONObject
import java.time.Instant
import kotlin.math.*

private val cameraSaver=listSaver<WorldCamera,Any>(
    save={listOf(it.center.lat,it.center.lon,it.zoom,it.globe)},
    restore={WorldCamera(WorldCoordinate(it[0] as Double,it[1] as Double),it[2] as Double,it[3] as Boolean)})

private data class SavedWorldView(val camera:WorldCamera,val days:Int,val quakes:Boolean,val thermal:Boolean,
    val grid:Boolean,val filter:String,val threshold:String,val depth:String,val radius:String,val target:WorldCoordinate?,val targetName:String,
    val eventId:String?,val binKey:String?){
    fun encode()=JSONObject().put("version",1).put("lat",camera.center.lat).put("lon",camera.center.lon)
        .put("zoom",camera.zoom).put("globe",camera.globe).put("days",days).put("quakes",quakes).put("thermal",thermal)
        .put("grid",grid).put("filter",filter).put("threshold",threshold).put("depth",depth).put("radius",radius)
        .put("targetLat",target?.lat?:JSONObject.NULL).put("targetLon",target?.lon?:JSONObject.NULL).put("targetName",targetName)
        .put("eventId",eventId?:JSONObject.NULL).put("binKey",binKey?:JSONObject.NULL).toString()
    companion object{
        fun decode(text:String)=JSONObject(text).let{
            require(it.getInt("version")==1)
            SavedWorldView(WorldCamera(WorldCoordinate(it.getDouble("lat"),it.getDouble("lon")),it.getDouble("zoom"),it.getBoolean("globe")),
                it.getInt("days").also{d->require(d in listOf(1,7,30))},it.getBoolean("quakes"),it.getBoolean("thermal"),
                it.optBoolean("grid",true),it.optString("filter").take(180),it.optString("threshold","2.5").take(180),
                it.optString("depth","All").takeIf{d->d in listOf("All","Shallow","Intermediate","Deep","Unknown")}?: "All",
                it.optString("radius").take(180),if(it.isNull("targetLat")||it.isNull("targetLon"))null else WorldCoordinate(it.getDouble("targetLat"),it.getDouble("targetLon")),
                it.optString("targetName").take(180),
                // Optional IDs keep existing v1 files compatible. They resolve
                // only against already validated private snapshots/cells.
                it.optString("eventId").takeIf{v->v.isNotBlank()&&v.length<=180&&!it.isNull("eventId")},
                it.optString("binKey").takeIf{v->v.isNotBlank()&&v.length<=80&&!it.isNull("binKey")})
        }
    }
}

/** Private presentation state only: source snapshots still use the established atomic Explore stores. */
private object WorldViewStore{
    private fun file(context:android.content.Context)=android.util.AtomicFile(java.io.File(context.noBackupFilesDir,"explore-world-view-v1.json"))
    @Synchronized fun read(context:android.content.Context)=runCatching{SavedWorldView.decode(file(context).readFully().decodeToString())}.getOrNull()
    @Synchronized fun save(context:android.content.Context,value:SavedWorldView){
        val file=file(context);val out=file.startWrite()
        try{out.write(value.encode().toByteArray());file.finishWrite(out)}catch(e:Throwable){file.failWrite(out);throw e}
    }
}

@Composable
internal fun WorldWorkspace(compose:(String)->Unit,learn:(String)->Unit,report:(String)->Unit){
    val context=LocalContext.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val scope=rememberCoroutineScope()
    var camera by rememberSaveable(stateSaver=cameraSaver){mutableStateOf(WorldCamera())}
    var days by rememberSaveable{mutableIntStateOf(1)}
    var quakeOn by rememberSaveable{mutableStateOf(true)}
    var thermalOn by rememberSaveable{mutableStateOf(false)}
    var gridOn by rememberSaveable{mutableStateOf(true)}
    var filter by rememberSaveable{mutableStateOf("")}
    var threshold by rememberSaveable{mutableStateOf("2.5")}
    var depth by rememberSaveable{mutableStateOf("All")}
    var radius by rememberSaveable{mutableStateOf("")}
    var panel by rememberSaveable{mutableStateOf("")}
    var query by rememberSaveable{mutableStateOf("")}
    var selectedEventId by rememberSaveable{mutableStateOf<String?>(null)}
    var selectedBinKey by rememberSaveable{mutableStateOf<String?>(null)}
    var targetLat by rememberSaveable{mutableStateOf<Double?>(null)}
    var targetLon by rememberSaveable{mutableStateOf<Double?>(null)}
    var targetName by rememberSaveable{mutableStateOf("")}
    var coordinateInput by rememberSaveable{mutableStateOf("")}
    val target=targetLat?.let{a->targetLon?.let{b->WorldCoordinate(a,b)}}
    var snapshot by remember{mutableStateOf<WorldSnapshot?>(null)}
    var thermal by remember{mutableStateOf<WorldThermal?>(null)}
    var land by remember{mutableStateOf<List<List<WorldLand.Point>>>(emptyList())}
    var places by remember{mutableStateOf<List<WorldPlaces.Place>>(emptyList())}
    var ready by remember{mutableStateOf(false)}
    var restoredView by rememberSaveable{mutableStateOf(false)}
    var dataNotice by remember{mutableStateOf("")}
    var task by remember{mutableStateOf<Job?>(null)}
    var busyLabel by remember{mutableStateOf("")}
    var weather by remember{mutableStateOf<Pair<WorldCoordinate,String>?>(null)}
    var now by remember{mutableLongStateOf(System.currentTimeMillis())}
    val busy=busyLabel.isNotBlank()
    val failure=uiLabel("Action failed. Saved data retained.","Tindakan gagal. Data tersimpan dikekalkan.")
    val refreshing=uiLabel("Refreshing USGS…","Memuat semula USGS…")
    val importing=uiLabel("Importing FIRMS…","Mengimport FIRMS…")
    val checkingWeather=uiLabel("Checking weather…","Menyemak cuaca…")
    val preparingReport=uiLabel("Preparing report…","Menyediakan laporan…")
    fun run(label:String,action:suspend ()->Unit){
        if(busyLabel.isNotBlank())return
        busyLabel=label;dataNotice=""
        task=scope.launch {
            try{action()}catch(e:CancellationException){throw e}
            catch(_:Exception){dataNotice=failure}
            finally{busyLabel="";task=null}
        }
    }
    fun choose(point:WorldCoordinate,name:String="",center:Boolean=false){
        targetLat=point.lat;targetLon=point.lon;targetName=name;selectedEventId=null;selectedBinKey=null
        coordinateInput=String.format(java.util.Locale.ROOT,"%.5f, %.5f",point.lat,point.lon)
        if(center)camera=camera.copy(center=point)
        focus.clearFocus();keyboard?.hide();panel="inspect"
    }
    LaunchedEffect(Unit){
        val saved=withContext(Dispatchers.IO){WorldViewStore.read(context)}
        if(saved!=null&&!restoredView){
            camera=saved.camera;days=saved.days;quakeOn=saved.quakes;thermalOn=saved.thermal
            gridOn=saved.grid;filter=saved.filter;threshold=saved.threshold;depth=saved.depth;radius=saved.radius
            targetLat=saved.target?.lat;targetLon=saved.target?.lon;targetName=saved.targetName
            selectedEventId=saved.eventId;selectedBinKey=saved.binKey
            coordinateInput=saved.target?.let{String.format(java.util.Locale.ROOT,"%.5f, %.5f",it.lat,it.lon)}.orEmpty()
        }
        restoredView=true
        // A broken optional geography asset must not prevent access to saved
        // observations, coordinates and the other available sources.
        land=withContext(Dispatchers.IO){runCatching{context.assets.open("world/ne_110m_land.geojson").bufferedReader().use{WorldLand.rings(it.readText())}}.getOrDefault(emptyList())}
        places=withContext(Dispatchers.IO){runCatching{context.assets.open("world/populated_places.json").bufferedReader().use{WorldPlaces.parse(it.readText())}}.getOrDefault(emptyList())}
        snapshot=withContext(Dispatchers.IO){runCatching{WorldSnapshot.restore(ExploreStore.read(context,"events")).also{it.events}}.getOrNull()}
        thermal=withContext(Dispatchers.IO){runCatching{WorldThermal.restore(ExploreStore.read(context,"thermal"))}.getOrNull()}
        ready=true
    }
    LaunchedEffect(ready){
        if(!ready)return@LaunchedEffect
        snapshotFlow{SavedWorldView(camera,days,quakeOn,thermalOn,gridOn,filter,threshold,depth,radius,
            targetLat?.let{a->targetLon?.let{b->WorldCoordinate(a,b)}},targetName,selectedEventId,selectedBinKey)}.collectLatest{
            delay(180)
            withContext(Dispatchers.IO){runCatching{WorldViewStore.save(context,it)}}
        }
    }
    LaunchedEffect(Unit){while(true){now=System.currentTimeMillis();delay(60_000)}}
    val selectedSnapshot=snapshot
    val min=threshold.toDoubleOrNull()?.takeIf{it in 2.5..10.0}
    val maxRadius=radius.toDoubleOrNull()?.takeIf{it in 1.0..20_050.0}
    val valid=min!=null&&(radius.isBlank()||maxRadius!=null)
    val rows=remember(selectedSnapshot,days,filter,min,depth,radius,maxRadius,target){
        if(selectedSnapshot==null||!valid)emptyList() else {
            val limit=selectedSnapshot.fetchedAt-minOf(days,selectedSnapshot.days)*86_400_000L
            WorldSnapshot.select(selectedSnapshot.events.filter{(it.time?:Long.MIN_VALUE)>=limit},filter,requireNotNull(min),depth,
                target?.lat,target?.lon,maxRadius)
        }
    }
    // A radius without a selected point must not turn into an unintended worldwide filter.
    val filtersValid=valid&&(radius.isBlank()||target!=null)
    val visibleRows=if(filtersValid)rows else emptyList()
    val selectedEvent=visibleRows.firstOrNull{it.id==selectedEventId}
    val selectedBin=thermal?.bins?.firstOrNull{"${it.lat},${it.lon}"==selectedBinKey}
    val thermalBins=if(thermalOn)thermal?.bins.orEmpty() else emptyList()
    // The offline pack is 7,342 records. Search and sort only while the
    // panel is open, on the existing cancellable worker dispatcher.
    var placeResults by remember{mutableStateOf<List<WorldPlaces.Place>>(emptyList())}
    var eventResults by remember{mutableStateOf<List<ExploreEngines.Event>>(emptyList())}
    LaunchedEffect(panel,query,places,selectedSnapshot){
        placeResults=emptyList();eventResults=emptyList()
        if(panel!="search"||query.isBlank())return@LaunchedEffect
        delay(90)
        val result=withContext(Dispatchers.Default){
            WorldPlaces.search(places,query) to selectedSnapshot?.events.orEmpty().asSequence()
                .filter{it.place.contains(query.trim(),true)}.take(5).toList()
        }
        placeResults=result.first;eventResults=result.second
    }
    val coordinates=remember(query){WorldCoordinates.parse(query)}
    var nearby by remember{mutableStateOf<WorldPlaces.Place?>(null)}
    LaunchedEffect(camera.center,camera.zoom,places){
        delay(180)
        nearby=withContext(Dispatchers.Default){WorldPlaces.near(places,camera.center,(700.0/camera.zoom).coerceAtLeast(60.0))}
    }
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null)run(importing){
            thermal=withContext(Dispatchers.IO){
                val bytes=ExploreStore.bytes(requireNotNull(context.contentResolver.openInputStream(ExploreStore.requireDocumentUri(uri))),8_000_000)
                WorldThermal.parse(bytes.decodeToString(throwOnInvalidSequence=true),System.currentTimeMillis()){ensureActive()}.also{
                    ensureActive();ExploreStore.save(context,"thermal",it.save())
                }
            };thermalOn=true;panel=""
        }
    }
    fun refresh(){
        val period=days
        run(refreshing){
            snapshot=withContext(Dispatchers.IO){
                val raw=ExploreStore.snapshot(period)
                ensureActive()
                WorldSnapshot(System.currentTimeMillis(),period,raw).also{
                    it.events;ensureActive();ExploreStore.save(context,"events",it.save())
                }
            }
            selectedEventId=null;quakeOn=true;now=System.currentTimeMillis()
        }
    }
    fun checkWeather(){
        val point=target?:camera.center
        run(checkingWeather){
            val location=Location("World").apply{latitude=point.lat;longitude=point.lon}
            val feed=withContext(Dispatchers.IO){TodayRepository(context).weather(location)}
            val value=requireNotNull(feed.value)
            weather=point to ("Open-Meteo · "+feed.freshness.name+" · "+(feed.updatedAt?.let{Instant.ofEpochMilli(it)}?:"—")+
                "\n"+point.label()+"\n${value.celsius} °C · ${value.windKmh} km/h")
            panel="inspect"
        }
    }
    val analysisPrompt=uiLabel("Analyze the selected USGS earthquake observations. Distinguish observations from inference; do not predict future earthquakes. Explain geography, depth, magnitude and missing or stale data.",
        "Analisis pemerhatian gempa USGS terpilih. Bezakan pemerhatian dan inferens; jangan ramal gempa akan datang. Huraikan geografi, kedalaman, magnitud dan data hilang atau lapuk.")
    val thermalPrompt=uiLabel("Explain this user-imported NASA FIRMS aggregated thermal anomaly dataset. Distinguish anomalies from confirmed fires and note limitations.",
        "Terangkan anomali haba agregat NASA FIRMS diimport pengguna. Bezakan anomali dan kebakaran disahkan serta batasan.")
    fun togglePanel(next:String){
        focus.clearFocus();keyboard?.hide();panel=if(panel==next)"" else next
    }
    BackHandler(panel.isNotBlank()){togglePanel(panel)}
    Column(Modifier.fillMaxSize().testTag("world-workspace"),verticalArrangement=Arrangement.spacedBy(6.dp)){
        val periods=listOf(uiLabel("24 hours","24 jam"),uiLabel("7 days","7 hari"),uiLabel("30 days","30 hari"))
        val coverage=listOf(1,7,30)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Box(Modifier.weight(1f)){
                AksaraGlobalSelector(periods,periods[coverage.indexOf(days)],enabled=!busy){days=coverage[periods.indexOf(it)]}
            }
            WorldTool("more",uiLabel("World options","Pilihan World"),panel=="options"){togglePanel("options")}
        }
        Box(Modifier.fillMaxWidth().weight(1f).testTag("world-map-viewport")){
            WorldCanvas(camera,land,if(quakeOn)visibleRows else emptyList(),thermalBins,gridOn,target,selectedEventId,
                onCamera={camera=it},onPick={point,event,bin->
                    if(event!=null){
                        choose(WorldCoordinate(event.lat,event.lon),event.place)
                        selectedEventId=event.id;panel=""
                    }else if(bin!=null){
                        // Only the imported five-degree cell, never individual observations.
                        choose(WorldCoordinate(bin.lat+2.5,bin.lon+2.5),"NASA FIRMS")
                        selectedBinKey="${bin.lat},${bin.lon}";panel=""
                    }else if(point!=null){choose(point);panel=""}
                },modifier=Modifier.fillMaxSize())
            if(land.isEmpty())AksaraText(if(ready)uiLabel("Land data unavailable","Data daratan tidak tersedia")else uiLabel("Loading map…","Memuat peta…"),
                Modifier.align(Alignment.Center),size=12f)
            // Two zoom actions in one shared surface; the globe gets the remaining
            // viewport. Reset/map/filters are intentionally secondary controls.
            if(panel.isBlank())AksaraGlassSurface(Modifier.align(Alignment.TopEnd).padding(5.dp).width(46.dp),
                radius=24.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
                Column(Modifier.fillMaxWidth()){
                    WorldZoomAction("add",uiLabel("Zoom in","Zum masuk"),camera.zoom<8){camera=camera.magnified(1.45f)}
                    WorldZoomAction("remove",uiLabel("Zoom out","Zum keluar"),camera.zoom>1){camera=camera.magnified(1/1.45f)}
                }
            }
            if(panel.isNotBlank()){
                AksaraGlassSurface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max=300.dp).testTag("world-panel"),
                    radius=16.dp,role=LiquidGlassRole.Floating){
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            AksaraText(when(panel){
                                "search"->uiLabel("Location","Lokasi");"layers"->uiLabel("Layers","Lapisan");"filters"->uiLabel("Filters","Penapis")
                                "events"->uiLabel("Events","Peristiwa");"options"->uiLabel("World options","Pilihan World")
                                "locate"->uiLabel("Locate","Lokasi");else->uiLabel("Inspect","Periksa")
                            },Modifier.weight(1f),weight=650)
                            WorldTool("close",uiLabel("Close panel","Tutup panel")){panel="";focus.clearFocus();keyboard?.hide()}
                        }
                        when(panel){
                            "options"->{
                                AksaraButton(uiLabel("Refresh from USGS","Muat semula daripada USGS"),
                                    {panel="";refresh()},icon="refresh",enabled=!busy&&ready,modifier=Modifier.fillMaxWidth())
                                AksaraButton(uiLabel("Event list and share","Senarai dan kongsi peristiwa"),
                                    {panel="events"},icon="events",modifier=Modifier.fillMaxWidth())
                                AksaraButton(uiLabel("Filters","Penapis"),{panel="filters"},icon="tune",modifier=Modifier.fillMaxWidth())
                                AksaraButton(if(camera.globe)uiLabel("Flat map","Peta rata")else uiLabel("Globe","Glob"),
                                    {camera=camera.copy(globe=!camera.globe);panel=""},icon=if(camera.globe)"grid" else "globe",modifier=Modifier.fillMaxWidth())
                                AksaraButton(uiLabel("Reset zoom","Set semula zum"),{camera=camera.reset();panel=""},icon="location",modifier=Modifier.fillMaxWidth())
                            }
                            "locate"->{
                                // Locate uses an explicitly selected coordinate or the current
                                // map centre. It never invokes the device location service.
                                val point=target?:camera.center
                                AksaraText(targetName.ifBlank{point.label()},weight=650)
                                AksaraText(point.label(),size=12f,color=AksaraUnifiedGlass.secondary)
                                AksaraButton(uiLabel("Centre selected point","Pusatkan titik terpilih"),{
                                    camera=camera.copy(center=point);panel=""
                                },icon="location",modifier=Modifier.fillMaxWidth())
                                AksaraButton(uiLabel("Use map centre","Guna pusat peta"),{choose(camera.center);panel=""},icon="location",modifier=Modifier.fillMaxWidth())
                                WorldField(coordinateInput,uiLabel("Manual coordinates","Koordinat manual"),"world-locate-coordinates"){coordinateInput=it}
                                AksaraButton(uiLabel("Go to coordinates","Ke koordinat"),{WorldCoordinates.parse(coordinateInput)?.let{choose(it,center=true)}},
                                    height=42.dp,enabled=WorldCoordinates.parse(coordinateInput)!=null,icon="location",modifier=Modifier.fillMaxWidth())
                                AksaraButton(uiLabel("Reset zoom","Set semula zum"),{camera=camera.reset();panel=""},modifier=Modifier.fillMaxWidth())
                            }
                            "search"->{
                                WorldField(query,uiLabel("City, coordinates, or saved earthquake","Bandar, koordinat, atau gempa tersimpan"),"world-location-query"){query=it}
                                coordinates?.let{p->WorldRow(p.label(),uiLabel("Coordinates","Koordinat")){choose(p,center=true)}}
                                placeResults.forEach{place->WorldRow(place.name,place.point.label()){choose(place.point,place.name,true)}}
                                eventResults.forEach{event->WorldRow(event.place,"M${event.mag} · USGS"){
                                    choose(WorldCoordinate(event.lat,event.lon),event.place,true);selectedEventId=event.id
                                }}
                                if(query.isNotBlank()&&coordinates==null&&placeResults.isEmpty()&&eventResults.isEmpty())
                                    AksaraText(uiLabel("No offline match","Tiada padanan luar talian"),size=12f)
                                AksaraText(if(ready&&places.isEmpty())uiLabel("Offline city index unavailable","Indeks bandar luar talian tidak tersedia")
                                    else uiLabel("Offline city index · Natural Earth","Indeks bandar luar talian · Natural Earth"),size=10f)
                            }
                            "layers"->{
                                WorldToggle(uiLabel("Earthquakes","Gempa bumi"),quakeOn){quakeOn=!quakeOn}
                                AksaraText(selectedSnapshot?.let{it.status(now)}?:uiLabel("No cached USGS snapshot","Tiada rekod USGS"),size=11f)
                                WorldToggle(uiLabel("Thermal anomalies · 5° cells","Anomali haba · petak 5°"),thermalOn){thermalOn=!thermalOn}
                                AksaraButton(uiLabel("Import FIRMS CSV","Import CSV FIRMS"),{picker.launch(arrayOf("text/csv","text/plain","application/octet-stream"))},
                                    icon="upload",height=42.dp,enabled=!busy)
                                thermal?.let{
                                    AksaraText(it.status(),size=11f)
                                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                        AksaraButton("Office",{run(preparingReport){report(withContext(Dispatchers.Default){it.table()})}},enabled=!busy,icon="documents")
                                        AksaraButton("Chat",{compose(thermalPrompt+"\n"+it.status()+"\n"+it.table(50))},enabled=!busy,icon="chat-module")
                                    }
                                }
                                WorldToggle(uiLabel("Coordinate grid","Grid koordinat"),gridOn){gridOn=!gridOn}
                            }
                            "filters"->{
                                WorldField(filter,uiLabel("Earthquake place filter","Tapis lokasi gempa"),"world-place-filter"){filter=it}
                                WorldField(threshold,uiLabel("Minimum magnitude (2.5–10)","Magnitud minimum (2.5–10)"),"world-magnitude"){threshold=it}
                                val options=listOf("All","Shallow","Intermediate","Deep","Unknown")
                                AksaraGlobalSelector(options,depth,enabled=!busy,horizontalScroll=true){depth=it}
                                WorldField(radius,uiLabel("Radius km, empty = worldwide","Radius km, kosong = seluruh dunia"),"world-radius"){radius=it}
                                AksaraButton(uiLabel("Use map centre","Guna pusat peta"),{choose(camera.center);panel="filters"},height=42.dp,icon="location")
                                if(!filtersValid)AksaraText(uiLabel("Enter valid values and select a centre for radius filtering.","Masukkan nilai sah dan pilih pusat untuk penapis radius."),size=12f)
                                AksaraButton(uiLabel("Clear filters","Kosongkan penapis"),{filter="";threshold="2.5";depth="All";radius=""},height=42.dp)
                            }
                            "events"->{
                                AksaraText("${visibleRows.size} · USGS",weight=600,size=12f)
                                selectedSnapshot?.let{active->
                                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                        AksaraButton("Office",{run(preparingReport){report(withContext(Dispatchers.Default){active.table(visibleRows,now)})}},height=42.dp,icon="documents",enabled=filtersValid&&!busy)
                                        AksaraButton("Learning",{learn(active.status(now)+"\n"+visibleRows.take(150).joinToString("\n"){it.place+" ("+it.row().first()+")\t"+it.lat+", "+it.lon})},
                                            height=42.dp,icon="book",enabled=filtersValid&&visibleRows.size>=2&&!busy)
                                    }
                                    AksaraButton(uiLabel("Analyze in Chat","Analisis dalam Chat"),{compose(analysisPrompt+"\n"+active.table(visibleRows.take(150),now))},icon="chat-module",enabled=filtersValid&&!busy)
                                }
                                var limit by remember(visibleRows){mutableIntStateOf(16)}
                                visibleRows.take(limit).forEach{event->WorldRow("M${event.mag} · "+event.place,event.row().first()){
                                    choose(WorldCoordinate(event.lat,event.lon),event.place,true);selectedEventId=event.id
                                }}
                                if(limit<visibleRows.size)AksaraButton(uiLabel("More","Lagi"),{limit+=16},height=42.dp)
                            }
                            else->{
                                val point=target?:camera.center
                                if(targetName.isNotBlank())AksaraText(targetName,weight=650)
                                AksaraText(point.label(),size=13f)
                                selectedEvent?.let{event->
                                    AksaraText("M${event.mag} · "+(event.depth?.let{"$it km"}?:"—")+" · "+WorldSnapshot.depthBand(event.depth),size=15f,weight=600)
                                    AksaraText(event.time?.let{Instant.ofEpochMilli(it).toString()}?:"—",size=12f)
                                    AksaraText(selectedSnapshot?.status(now).orEmpty(),size=11f)
                                }
                                selectedBin?.let{bin->
                                    AksaraText("${bin.count} · ${bin.lat} to ${bin.lat+5}°, ${bin.lon} to ${bin.lon+5}°",weight=600)
                                    AksaraText(uiLabel("Thermal anomalies, not confirmed fires.","Anomali haba, bukan kebakaran disahkan."),size=12f)
                                }
                                WorldField(coordinateInput,uiLabel("Manual coordinates","Koordinat manual"),"world-coordinates"){coordinateInput=it}
                                AksaraButton(uiLabel("Go to coordinates","Ke koordinat"),{WorldCoordinates.parse(coordinateInput)?.let{choose(it,center=true)}},
                                    height=42.dp,enabled=WorldCoordinates.parse(coordinateInput)!=null,icon="location")
                                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                    AksaraButton(uiLabel("Weather","Cuaca"),{checkWeather()},height=42.dp,enabled=!busy,icon="weather")
                                    AksaraButton(uiLabel("Centre","Pusat"),{camera=camera.copy(center=point)},height=42.dp,icon="location")
                                }
                                weather?.takeIf{it.first==point}?.let{
                                    AksaraText(it.second,size=12f)
                                    AksaraButton("Office",{report(it.second)},icon="documents",height=42.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
        // The card shows actual selected observations/coordinates, with feed
        // freshness kept separate from event time. Never imply a city is a quake.
        if(panel.isBlank())AksaraGlassSurface(Modifier.fillMaxWidth().testTag("world-summary").aksaraMotionClick{panel="inspect"},
            radius=18.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f)){
                    val title=selectedEvent?.place?:targetName.takeIf{it.isNotBlank()}?:nearby?.name?:camera.center.label()
                    AksaraText(title,size=15f,line=19f,weight=650,maxLines=2)
                    val chosenEvent=selectedEvent
                    val bin=selectedBin
                    val detail=when{
                        chosenEvent!=null->listOfNotNull(chosenEvent.time?.let{Instant.ofEpochMilli(it).toString()},
                            chosenEvent.depth?.let{"${it} km"}, "USGS").joinToString(" · ")
                        bin!=null->"FIRMS · ${bin.count} · 5°"
                        else->(target?:camera.center).label()
                    }
                    AksaraText(detail,size=11f,line=15f,color=AksaraUnifiedGlass.secondary,maxLines=2)
                    AksaraText(selectedSnapshot?.let{
                        val age=it.age(now)
                        "USGS · ${visibleRows.size} · "+if(age>=60)uiLabel("stale ${age}m","lapuk ${age}m")else uiLabel("cached ${age}m","simpan ${age}m")
                    }?:uiLabel("USGS · no snapshot","USGS · tiada rekod"),size=11f,line=15f)
                    if(selectedSnapshot!=null&&days>selectedSnapshot.days)AksaraText(uiLabel("Only ${selectedSnapshot.days}d cached; refresh for full range","Hanya ${selectedSnapshot.days}h disimpan; muat semula"),size=10f,line=13f)
                    if(thermalOn&&thermal!=null)AksaraText("FIRMS · ${thermalBins.size} cells",size=10f,line=13f)
                    AksaraText("Natural Earth · ${(camera.zoom*100).roundToInt()}%",size=10f,line=13f,color=AksaraUnifiedGlass.secondary)
                }
                selectedEvent?.let{event->
                    Box(Modifier.background(AksaraThemeState.selectedSurface,androidx.compose.foundation.shape.RoundedCornerShape(20.dp)).padding(horizontal=12.dp,vertical=7.dp)){
                        AksaraText("M ${event.mag}",weight=700,size=13f,maxLines=1)
                    }
                }
            }
        }
        if(busy||dataNotice.isNotBlank())Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){
            AksaraText(if(busy)busyLabel else dataNotice,Modifier.weight(1f),size=11f,maxLines=2)
            if(busy)WorldTool("close",uiLabel("Cancel","Batal")){task?.cancel()}
        }
        // A single compact shared toolbar, with semantic selected state driven by
        // the actual open panel (no extra navigation or local appearance system).
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=30.dp,role=LiquidGlassRole.Content,border=Color.Transparent){
            Row(Modifier.fillMaxWidth().padding(3.dp),verticalAlignment=Alignment.CenterVertically){
                WorldBottomAction("search",uiLabel("Search","Cari"),uiLabel("Find location","Cari lokasi"),panel=="search",Modifier.weight(1f)){
                    togglePanel("search")
                }
                WorldBottomAction("layers",uiLabel("Layers","Lapisan"),uiLabel("Layers","Lapisan"),panel=="layers",Modifier.weight(1f)){
                    togglePanel("layers")
                }
                WorldBottomAction("location",uiLabel("Locate","Lokasi"),uiLabel("Locate","Lokasi"),panel=="locate",Modifier.weight(1f)){
                    togglePanel("locate")
                }
                WorldBottomAction("info",uiLabel("Inspect","Periksa"),uiLabel("Inspect view","Periksa pandangan"),panel=="inspect",Modifier.weight(1f)){
                    togglePanel("inspect")
                }
            }
        }

    }
}

@Composable private fun WorldZoomAction(icon:String,label:String,enabled:Boolean,onClick:()->Unit){
    Box(Modifier.fillMaxWidth().height(44.dp).aksaraMotionClick(enabled=enabled,onClick=onClick)
        .semantics{contentDescription=label},contentAlignment=Alignment.Center){
        AksaraIcon(icon,Modifier.size(20.dp),if(enabled)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
    }
}

@Composable private fun WorldBottomAction(icon:String,label:String,description:String,selected:Boolean,modifier:Modifier,onClick:()->Unit){
    Box(modifier.heightIn(min=52.dp).aksaraMotionClick(selected=selected,onClick=onClick)
        .semantics{contentDescription=description},contentAlignment=Alignment.Center){
        if(selected)AksaraSelectionLens(Modifier.matchParentSize(),24.dp,AksaraThemeState.selectedSurface)
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
            AksaraIcon(icon,Modifier.size(20.dp),AksaraUnifiedGlass.primary)
            AksaraText(label,size=11f,line=14f,weight=if(selected)650 else 500,maxLines=1)
        }
    }
}

@Composable private fun WorldTool(icon:String,label:String,selected:Boolean=false,enabled:Boolean=true,onClick:()->Unit){
    AksaraGlassSurface(Modifier.size(44.dp).clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .semantics{contentDescription=label},radius=13.dp,role=LiquidGlassRole.Floating){
        AksaraIcon(icon,Modifier.align(Alignment.Center).size(21.dp),if(selected)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
        if(selected)Box(Modifier.align(Alignment.BottomCenter).padding(bottom=4.dp).size(12.dp,2.dp)
            .background(AksaraUnifiedGlass.primary))
    }
}
@Composable private fun WorldToggle(label:String,enabled:Boolean,toggle:()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=44.dp).toggleable(value=enabled,role=Role.Checkbox,onValueChange={toggle()})
        .semantics{stateDescription=if(enabled)"On" else "Off"},verticalAlignment=Alignment.CenterVertically){
        AksaraText(label,Modifier.weight(1f),weight=550,size=13f)
        AksaraIcon(if(enabled)"confirm" else "add",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
    }
}
@Composable private fun WorldField(value:String,label:String,tag:String,change:(String)->Unit){
    AksaraText(label,size=11f,weight=550)
    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
        BasicTextField(value,{change(it.take(180))},Modifier.fillMaxWidth().padding(10.dp).testTag(tag)
            .semantics{contentDescription=label},singleLine=true,
            textStyle=aksaraResolvedTextStyle(14f,20f,400,AksaraUnifiedGlass.primary),
            cursorBrush=SolidColor(AksaraUnifiedGlass.primary))
    }
}
@Composable private fun WorldRow(title:String,detail:String,click:()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=42.dp).clickable(onClick=click,role=Role.Button).padding(vertical=3.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraIcon("location",Modifier.size(18.dp),AksaraUnifiedGlass.primary)
        Column(Modifier.weight(1f)){AksaraText(title,weight=550,size=13f);AksaraText(detail,size=11f,color=AksaraUnifiedGlass.secondary)}
    }
}

@Composable private fun WorldCanvas(camera:WorldCamera,land:List<List<WorldLand.Point>>,events:List<ExploreEngines.Event>,
    thermal:List<WorldThermal.Bin>,grid:Boolean,target:WorldCoordinate?,selected:String?,
    onCamera:(WorldCamera)->Unit,onPick:(WorldCoordinate?,ExploreEngines.Event?,WorldThermal.Bin?)->Unit,modifier:Modifier=Modifier){
    val ink=uiTextColor(AksaraUnifiedGlass.primary)
    val shade=uiTextColor(AksaraUnifiedGlass.secondary)
    val current by rememberUpdatedState(camera)
    val latestEvents by rememberUpdatedState(events)
    val latestBins by rememberUpdatedState(thermal)
    val change by rememberUpdatedState(onCamera)
    val pick by rememberUpdatedState(onPick)
    Canvas(modifier.testTag("world-map-canvas").semantics{contentDescription="Interactive world map"}
        .pointerInput(Unit){
            detectTransformGestures{_,pan,zoom,_->
                change(current.moved(pan.x,pan.y,size.width.toFloat(),size.height.toFloat()).magnified(zoom))
            }
        }.pointerInput(Unit){
            detectTapGestures(onTap={offset->
                val pixel=WorldCamera.Pixel(offset.x,offset.y)
                val w=size.width.toFloat();val h=size.height.toFloat()
                val location=current.unproject(pixel,w,h)
                // Exact visible earthquake hit first, then a coarse thermal cell, then the map coordinate.
                val event=current.nearestEvent(latestEvents,pixel,w,h,22.dp.toPx())
                val cell=location?.let{p->latestBins.firstOrNull{p.lat>=it.lat&&p.lat<=it.lat+5&&p.lon>=it.lon&&p.lon<=it.lon+5}}
                pick(location,event,cell)
            })
        }){
        val w=size.width;val h=size.height
        fun at(lat:Double,lon:Double):Offset?=camera.project(WorldCoordinate(lat,WorldCamera.wrap(lon)),w,h)?.let{Offset(it.x,it.y)}
        fun line(points:Iterable<Offset?>,color:Color,width:Float){
            var last:Offset?=null
            for(point in points){
                if(point!=null)last?.let{if(camera.globe||abs(it.x-point.x)<w*camera.zoom/2)drawLine(color,it,point,width)}
                last=point
            }
        }
        clipRect{
            if(camera.globe){
                val radius=(size.minDimension*.46*camera.zoom).toFloat()
                drawCircle(ink.copy(alpha=.045f),radius,center)
                drawCircle(shade.copy(alpha=.4f),radius,center,style=Stroke(1.dp.toPx()))
            }
            if(grid){
                for(a in -75..75 step 15)line((-180..180 step 4).map{at(a.toDouble(),it.toDouble())},shade.copy(alpha=.2f),.65.dp.toPx())
                for(b in -180 until 180 step 15)line((-90..90 step 4).map{at(it.toDouble(),b.toDouble())},shade.copy(alpha=.2f),.65.dp.toPx())
            }
            land.forEach{ring->line(ring.map{at(it.lat,it.lon)},ink.copy(alpha=.6f),1.dp.toPx())}
            val highest=thermal.maxOfOrNull{it.count}?.coerceAtLeast(1)?:1
            thermal.forEach{bin->
                val corners=listOf(at(bin.lat.toDouble(),bin.lon.toDouble()),at(bin.lat+5.0,bin.lon.toDouble()),
                    at(bin.lat+5.0,bin.lon+5.0),at(bin.lat.toDouble(),bin.lon+5.0))
                if(corners.all{it!=null}){
                    val points=corners.filterNotNull()
                    if(camera.globe||points.maxOf{it.x}-points.minOf{it.x}<w*camera.zoom/2){
                        val path=Path().apply{moveTo(points[0].x,points[0].y);points.drop(1).forEach{lineTo(it.x,it.y)};close()}
                        drawPath(path,ink.copy(alpha=.12f+.45f*sqrt(bin.count.toFloat()/highest)))
                        drawPath(path,ink.copy(alpha=.65f),style=Stroke(.8.dp.toPx()))
                    }
                }
            }
            events.forEach{event->at(event.lat,event.lon)?.let{p->
                if(p.x in -16f..w+16f&&p.y in -16f..h+16f){
                    // Magnitude is encoded by actual marker size, not a false precision heat map.
                    val radius=(2f+event.mag.toFloat()*.8f).dp.toPx()
                    drawCircle(ink.copy(alpha=.35f),radius,p)
                    drawCircle(ink.copy(alpha=.90f),radius,p,style=Stroke(1.dp.toPx()))
                    if(event.id==selected)drawCircle(ink,radius+4.dp.toPx(),p,style=Stroke(2.dp.toPx()))
                }
            }}
            target?.let{at(it.lat,it.lon)?.let{p->
                drawCircle(ink,9.dp.toPx(),p,style=Stroke(2.dp.toPx()))
                drawCircle(ink,3.dp.toPx(),p)
            }}
        }
    }
}
