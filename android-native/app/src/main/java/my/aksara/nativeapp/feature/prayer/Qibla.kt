package my.aksara.nativeapp.feature.prayer

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.asin
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.AksaraPermissions
import my.aksara.nativeapp.AksaraWidgetSnapshot
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.feature.today.todayLocation

/** Directions are degrees clockwise from true north, along the shortest way over the globe. */
internal object QiblaMath {
    const val KAABA_LATITUDE=21.4225
    const val KAABA_LONGITUDE=39.8262
    private const val EARTH_KM=6371.0
    fun bearing(latitude:Double,longitude:Double):Double {
        val from=Math.toRadians(latitude);val to=Math.toRadians(KAABA_LATITUDE);val turn=Math.toRadians(KAABA_LONGITUDE-longitude)
        return (Math.toDegrees(atan2(sin(turn)*cos(to),cos(from)*sin(to)-sin(from)*cos(to)*cos(turn)))+360.0)%360.0
    }
    fun distanceKm(latitude:Double,longitude:Double):Double {
        val from=Math.toRadians(latitude);val to=Math.toRadians(KAABA_LATITUDE)
        val a=sin((to-from)/2).let{it*it}+cos(from)*cos(to)*sin(Math.toRadians(KAABA_LONGITUDE-longitude)/2).let{it*it}
        return 2*EARTH_KM*asin(sqrt(a))
    }
    /** From where the phone points to the qibla: negative is to the left. */
    fun turn(heading:Float,bearing:Float):Float=((bearing-heading+540f)%360f+360f)%360f-180f
}

/** Facing begins within three degrees and ends beyond seven, so a trembling hand does not flicker between the two. */
internal class QiblaFacing { var facing=false;private set
    fun update(turn:Float):Boolean {facing=if(facing)abs(turn)<7f else abs(turn)<3f;return facing}
}

/** The compass of the phone: smoothed, corrected to true north for the place, and only while the page is in sight. */
private class QiblaCompass(private val sensors:SensorManager?,private val rotationOf:()->Int):SensorEventListener {
    private val sensor=sensors?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.takeIf{sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)!=null}
    val available=sensor!=null
    var declination=0f
    var heading by mutableFloatStateOf(Float.NaN);private set
    var weak by mutableStateOf(false);private set
    private val matrix=FloatArray(9);private val turned=FloatArray(9);private val angles=FloatArray(3)
    fun start(){sensor?.let{sensors?.registerListener(this,it,SensorManager.SENSOR_DELAY_GAME)}}
    fun stop(){sensors?.unregisterListener(this)}
    override fun onSensorChanged(event:SensorEvent){
        SensorManager.getRotationMatrixFromVector(matrix,event.values)
        val (x,y)=when(rotationOf()){
            Surface.ROTATION_90->SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180->SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270->SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else->SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        if(!SensorManager.remapCoordinateSystem(matrix,x,y,turned))return
        SensorManager.getOrientation(turned,angles)
        val now=Math.toDegrees(angles[0].toDouble()).toFloat()+declination
        heading=if(heading.isNaN())now else heading+QiblaMath.turn(heading,now)*.16f
        weak=event.accuracy<SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int){weak=accuracy<SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM}
}

@Composable internal fun QiblaPage() {
    val context=LocalContext.current;val view=LocalView.current
    // A place of the last month is near enough for a direction, so the dial is there at once and a fresh one follows.
    var place by remember{mutableStateOf(AksaraWidgetSnapshot.place(context,System.currentTimeMillis(),30L*24*60*60_000L))}
    var looked by remember{mutableStateOf(false)}
    var attempt by remember{mutableIntStateOf(0)}
    LaunchedEffect(attempt){
        looked=false
        if(attempt==0||AksaraPermissions.request(context,AksaraPermission.LOCATION,explicit=true))
            todayLocation(context)?.let{place=it}
        looked=true
    }
    val found=place
    if(found==null){
        AksaraSettingsCluster(readable=true){
            if(!looked)AksaraSettingsLine(uiLabel("Finding your place…","Mencari lokasi…"),"location",null)
            else AksaraSettingsLine(uiLabel("Your place is needed","Lokasi diperlukan"),"location",uiLabel("The direction depends on where you stand. Only an approximate place is used, on this phone.","Arah bergantung pada tempat kau berdiri. Hanya lokasi anggaran digunakan, dalam telefon ini."))
        }
        if(looked)AksaraButton(uiLabel("Allow Location","Benarkan Lokasi"),{attempt++},Modifier.fillMaxWidth(),icon="location",height=50.dp,size=14f)
        return
    }
    val bearing=remember(found){QiblaMath.bearing(found.latitude,found.longitude).toFloat()}
    val distance=remember(found){QiblaMath.distanceKm(found.latitude,found.longitude).roundToInt()}
    val compass=remember{QiblaCompass(context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager){view.display?.rotation?:Surface.ROTATION_0}}
    LaunchedEffect(compass,found){compass.declination=GeomagneticField(found.latitude.toFloat(),found.longitude.toFloat(),found.altitude.toFloat(),System.currentTimeMillis()).declination}
    LifecycleResumeEffect(compass){compass.start();onPauseOrDispose{compass.stop()}}
    val state=remember{QiblaFacing()}
    // -1 left, 0 facing, 1 right, null while there is no heading. The words change only when this does.
    var side by remember{mutableStateOf<Int?>(null)}
    LaunchedEffect(compass,bearing){
        snapshotFlow{compass.heading}.collect{heading->
            if(heading.isNaN())return@collect
            val turn=QiblaMath.turn(heading,bearing);val before=side
            side=if(state.update(turn))0 else if(turn<0)-1 else 1
            if(side==0&&before!=null&&before!=0)AksaraHaptics.play(view,AksaraHapticEvent.CONFIRM)
        }
    }
    val heading={if(compass.heading.isNaN())0f else compass.heading}
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
        QiblaDial(bearing,heading,Modifier.padding(vertical=8.dp).widthIn(max=340.dp).fillMaxWidth(.88f).aspectRatio(1f))
        AksaraSettingsCluster(readable=true){Column(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
            AksaraText(when{
                !compass.available->"${bearing.roundToInt()}°"
                side==0->uiLabel("Facing the qibla","Tepat menghadap kiblat")
                side==-1->uiLabel("Turn a little to the left","Pusing sikit ke kiri")
                side==1->uiLabel("Turn a little to the right","Pusing sikit ke kanan")
                else->uiLabel("Reading the compass…","Membaca kompas…")
            },size=24f,line=30f,weight=700,textAlign=TextAlign.Center)
            val far="%,d".format(distance)
            AksaraText(if(compass.available)uiLabel("${bearing.roundToInt()}° from north, about $far km to the Kaaba","${bearing.roundToInt()}° dari utara, lebih kurang $far km ke Kaabah")
                else uiLabel("from north, about $far km to the Kaaba","dari utara, lebih kurang $far km ke Kaabah"),size=14f,line=19f,weight=500,textAlign=TextAlign.Center)
        }}
        if(!compass.available)AksaraSettingsCluster(readable=true){
            AksaraSettingsLine(uiLabel("No compass in this phone","Telefon ini tiada kompas"),"info",uiLabel("The dial shows north at the top. Find north with another compass, then follow the angle.","Dail menunjukkan utara di atas. Cari utara dengan kompas lain, kemudian ikut sudutnya."))
        } else if(compass.weak)AksaraSettingsCluster(readable=true){
            AksaraSettingsLine(uiLabel("Compass is not precise","Kompas kurang tepat"),"refresh",uiLabel("Move the phone in a figure 8, away from iron and magnets.","Gerakkan telefon membentuk angka 8, jauh dari besi dan magnet."))
        }
    }
}

/** A glass dial that stays with the earth while the phone turns. The nib of Aksara's quill points at the Kaaba. */
@Composable private fun QiblaDial(bearing:Float,heading:()->Float,modifier:Modifier) {
    val ink=uiTextColor(AksaraUnifiedGlass.primary);val onBlack=!AksaraThemeState.isDefault&&!AksaraThemeState.isLight
    BoxWithConstraints(modifier.clearAndSetSemantics{},contentAlignment=Alignment.Center){
        val radius=maxWidth/2
        AksaraGlassSurface(Modifier.fillMaxSize(),radius=radius,border=Color.Transparent,readable=true){
            Box(Modifier.fillMaxSize().graphicsLayer{rotationZ=-heading()},contentAlignment=Alignment.Center){
                Canvas(Modifier.fillMaxSize()){
                    for(mark in 0 until 72)rotate(mark*5f){
                        val quarter=mark%18==0;val third=mark%6==0
                        drawLine(ink.copy(alpha=if(quarter)1f else if(third).8f else .5f),Offset(center.x,size.height*.07f),Offset(center.x,size.height*(if(quarter).13f else if(third).105f else .09f)),
                            (if(quarter)3.dp else 1.5.dp).toPx(),StrokeCap.Round)
                    }
                    rotate(bearing){
                        val side=size.width*.085f;val left=center.x-side/2;val top=size.height*.10f
                        drawRoundRect(Color(0xFF17140F),Offset(left,top),Size(side,side),CornerRadius(side*.08f))
                        // On black the cube would be lost; there its edges carry the ink.
                        if(onBlack)drawRoundRect(ink,Offset(left,top),Size(side,side),CornerRadius(side*.08f),style=Stroke(1.dp.toPx()))
                        drawRect(Color.White.copy(alpha=.92f),Offset(left,top+side*.24f),Size(side,side*.09f))
                    }
                }
                listOf(uiLabel("N","U"),uiLabel("E","T"),uiLabel("S","S"),uiLabel("W","B")).forEachIndexed{index,letter->
                    val angle=Math.toRadians(index*90.0)
                    AksaraText(letter,Modifier.offset(x=radius*(.62f*sin(angle).toFloat()),y=radius*(-.62f*cos(angle).toFloat())).graphicsLayer{rotationZ=heading()},size=18f,line=22f,weight=700)
                }
                Image(painterResource(R.drawable.aksara_quill),null,Modifier.fillMaxSize(.60f).graphicsLayer{rotationZ=bearing})
            }
        }
    }
}
