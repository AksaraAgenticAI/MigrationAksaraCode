package my.aksara.nativeapp.feature.chat

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.delay

/** Runtime evidence only. The final provider is not a live routing event. */
internal object AdaptiveMotionEvidence {
    fun confirmedProvider(state: ChatState): String? =
        ProviderIdentity.normalize(if(state.busy) state.nativeTrace?.takeIf{it.outcome=="done"}?.provider else state.lastProvider)
            ?.takeIf{it in ProviderConnectionStatus.expected}
    fun activity(state: ChatState): String = when {
        state.providerRefreshing -> "Checking providers"
        state.busy -> ChatResponseLifecycle.label(state.responsePhase).ifBlank{"Processing request"}
        else -> "Routing Mode · Auto"
    }
}

/** Decorative motion only; membership is determined by current gateway evidence. */
internal object AdaptiveOrbitMotion {
    fun onlineIds(statuses: Map<String,String>): List<String> =
        ProviderConnectionStatus.expected.filter { statuses[it].equals("online", ignoreCase=true) }

    fun select(online: List<String>, random: Random): List<String> =
        online.shuffled(random).take(random.nextInt(3,7).coerceAtMost(online.size))

    fun excursion(progress: Float, index: Int): Float {
        if(index !in 0..5) return 0f
        val local = ((progress-index*.04f)/.76f).coerceIn(0f,1f)
        if(local<=0f || local>=1f) return 0f
        return sin(local*Math.PI).toFloat().pow(2)
    }

    // Stable assignment: four nodes on ring zero, three on each remaining ring.
    fun ring(index: Int): Int = index % 3
    fun tilt(index: Int): Float = ring(index)*60f-60f
    fun nodeAngle(index: Int, phase: Float): Double {
        val ring = ring(index)
        val count = if(ring==0) 4 else 3
        val direction = if(ring==1) -1 else 1
        return ((index/3).toDouble()/count + ring*.13 + direction*phase)*2*Math.PI
    }

    fun ellipsePoint(rx: Float, ry: Float, tilt: Float, angle: Double): Offset {
        val rotation = tilt*Math.PI/180.0
        val x = rx*cos(angle)
        val y = ry*sin(angle)
        return Offset((x*cos(rotation)-y*sin(rotation)).toFloat(),
            (x*sin(rotation)+y*cos(rotation)).toFloat())
    }

    // Maximum radius along a ray with a reserved glow margin.
    fun safeRadius(x: Float, y: Float, width: Float, height: Float,
        dx: Float, dy: Float, margin: Float): Float {
        val horizontal = when {
            dx > .0001f -> (width-margin-x)/dx
            dx < -.0001f -> (margin-x)/dx
            else -> Float.POSITIVE_INFINITY
        }
        val vertical = when {
            dy > .0001f -> (height-margin-y)/dy
            dy < -.0001f -> (margin-y)/dy
            else -> Float.POSITIVE_INFINITY
        }
        return min(horizontal,vertical).coerceAtLeast(0f)
    }
}

@Composable
internal fun AdaptiveNeuralOverview(state: ChatState, statuses: Map<String,String>,
    gatewayLabel: String, connectionStatus: String) {
    val confirmed = AdaptiveMotionEvidence.confirmedProvider(state)
    val active = state.busy || state.providerRefreshing
    val phase = iconPhase(true, 1200)
    val orbit = iconPhase(true, if(active) 800 else 2400)
    val flow = iconPhase(state.providerRefreshing, 600)
    val drift = iconPhase(true, 3200)
    val onlineIds = AdaptiveOrbitMotion.onlineIds(statuses)
    val motionAllowed = aksaraMotionAllowed()
    val excursionProgress = remember { Animatable(0f) }
    var excursionGroup by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(motionAllowed, onlineIds) {
        excursionGroup = emptyList()
        excursionProgress.snapTo(0f)
        if(!motionAllowed || onlineIds.isEmpty()) return@LaunchedEffect
        val random = Random.Default
        delay(random.nextLong(3000,6001))
        while(true) {
            excursionGroup = AdaptiveOrbitMotion.select(onlineIds,random)
            excursionProgress.snapTo(0f)
            excursionProgress.animateTo(1f,tween(1200,easing=LinearEasing))
            excursionGroup = emptyList()
            delay(random.nextLong(1800,4801))
        }
    }
    val pulse = remember { Animatable(0f) }
    var previousCompleted by remember { mutableIntStateOf(state.completedRequests) }
    LaunchedEffect(state.completedRequests) {
        val completed = state.completedRequests > previousCompleted
        previousCompleted = state.completedRequests
        if(completed && confirmed != null && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            pulse.snapTo(1f)
            pulse.animateTo(0f, tween(420))
        }
    }
    val colors = (ProviderConnectionStatus.expected + "aksara_local").map{if(it=="aksara_local")ProviderStatusPalette.color("ready") else ProviderStatusPalette.color(statuses[it].orEmpty())}
    AksaraGlassSurface(Modifier.fillMaxWidth().height(100.dp),radius=13.dp,blur=4.dp) {
        Row(Modifier.fillMaxSize().padding(horizontal=7.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.weight(1f).height(92.dp)) {
                val gold = AksaraColors.gold
                val u = size.minDimension
                val p = phase.value
                val edge = min(size.width/2f,u*.5f+8.dp.toPx())
                val travel = (size.width-2f*edge).coerceIn(0f,40.dp.toPx())
                val origin = Offset(edge+travel*((1.0-cos(drift.value*2*Math.PI))/2.0).toFloat(),size.height/2f)
                val rx = u*.40f
                val ry = u*.18f
                val resultPulse = pulse.value
                val ids = ProviderConnectionStatus.expected + "aksara_local"
                // Fixed tracks, moving particles: same geometry as the Adaptive AI header.
                for(tilt in listOf(-60f, 0f, 60f)) {
                    rotate(tilt, pivot = origin) {
                        drawOval(gold.copy(alpha=if(active) .65f else .48f),
                            topLeft=Offset(origin.x-rx,origin.y-ry),
                            size=Size(rx*2,ry*2),style=Stroke(width=u*.015f))
                    }
                }
                for(i in ids.indices) {
                    val tilt = AdaptiveOrbitMotion.tilt(i)
                    val a = AdaptiveOrbitMotion.nodeAngle(i,orbit.value)
                    val anchor = origin+AdaptiveOrbitMotion.ellipsePoint(rx,ry,tilt,a)
                    val groupIndex = if(motionAllowed && ids[i] in onlineIds) excursionGroup.indexOf(ids[i]) else -1
                    val amount = AdaptiveOrbitMotion.excursion(excursionProgress.value,groupIndex)
                    val bent = AdaptiveOrbitMotion.ellipsePoint(rx,ry,tilt,
                        a+.24f*amount*(if(i%2==0) 1 else -1))
                    val radius = bent.getDistance()
                    val dx = bent.x/radius
                    val dy = bent.y/radius
                    val maxRadius = AdaptiveOrbitMotion.safeRadius(origin.x,origin.y,size.width,size.height,dx,dy,u*.086f)
                    val desiredExtra = (8+((i*7+groupIndex.coerceAtLeast(0)*3)%11)).dp.toPx()
                    val extra = min(desiredExtra,(maxRadius-radius).coerceAtLeast(0f))*amount
                    val node = origin+Offset((radius+extra)*dx,(radius+extra)*dy)
                    if(extra>.5f) {
                        drawLine(colors[i].copy(alpha=.28f*amount),anchor,node,strokeWidth=u*.025f)
                        drawCircle(colors[i].copy(alpha=.20f*amount),u*.080f,node)
                    }
                    val selected = confirmed==ids[i]
                    if(state.providerRefreshing) {
                        val sweep = (flow.value+i.toFloat()/ids.size)%1f
                        val scanAngle = a - (1f-sweep)*Math.PI/5
                        val dot = origin+AdaptiveOrbitMotion.ellipsePoint(rx,ry,tilt,scanAngle)
                        drawCircle(gold.copy(alpha=.80f),u*.028f,dot)
                    }
                    if(selected) drawCircle(gold.copy(alpha=.2f+.32f*resultPulse),u*.084f,node)
                    drawCircle(colors[i].copy(alpha=.17f),u*.065f,node)
                    drawCircle(colors[i],u*.043f,node)
                }
                val ring = u*(.16f+.15f*p)
                drawCircle(gold.copy(alpha=.16f),u*.25f,origin,style=Stroke(width=u*.01f))
                drawCircle(gold.copy(alpha=.28f),u*.16f,origin,style=Stroke(width=u*.013f))
                drawCircle(gold.copy(alpha=(if(active) .62f else .25f)*(1f-p)),ring,origin,style=Stroke(width=u*.015f))
                if(resultPulse>0f) drawCircle(gold.copy(alpha=resultPulse*.75f),u*(.17f+.15f*(1f-resultPulse)),origin,style=Stroke(width=u*.024f))
                val beat = (.5 + .5 * sin(p*2*Math.PI)).toFloat()
                drawCircle(gold.copy(alpha=.09f+.07f*beat),u*.23f,origin)
                drawCircle(gold.copy(alpha=.18f+.14f*beat),u*.14f,origin)
                drawCircle(gold,u*(.075f+.012f*beat),origin)
            }
            Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(2.dp)){
                AksaraText(AdaptiveMotionEvidence.activity(state),size=10f,line=12f,weight=650,color=AksaraColors.gold)
                AksaraText(gatewayLabel,size=9f,line=11f,color=AksaraColors.muted)
                AksaraText("Status · $connectionStatus",size=10f,line=12f,weight=650,color=ProviderStatusPalette.color(connectionStatus))
                AksaraText("${statuses.values.count{it.equals("online",true)}} Online",size=9f,line=11f,color=ProviderStatusPalette.online)
                AksaraText("${statuses.values.count{it.equals("ready",true)}} Ready",size=9f,line=11f,color=ProviderStatusPalette.ready)
            }
        }
    }
}

@Composable
internal fun AdaptiveProviderGlyph(id: String, status: String, refreshing: Boolean,
    lastProvider: String, busy: Boolean, modifier: Modifier) {
    val selected = !busy && ProviderIdentity.normalize(lastProvider)==id
    // During a probe the ring is neutral gold, not a claimed successful response.
    val phase = iconPhase(refreshing, 600)
    val breathing = iconPhase(status.equals("online",true) && !refreshing, 1800)
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            if(refreshing || selected || status.equals("online",true)) {
                val p = phase.value
                val color = if(refreshing) AksaraColors.gold else ProviderStatusPalette.color(status)
                drawCircle(color.copy(alpha=if(refreshing) .10f+.22f*(1f-p) else if(selected) .21f else .06f+.05f*(.5f+.5f*sin(breathing.value*2*Math.PI).toFloat())),size.minDimension*.49f)
                if(refreshing) drawArc(color.copy(alpha=.8f),p*360f,105f,false,style=Stroke(width=size.minDimension*.055f))
            }
        }
        AksaraIcon(ProviderIdentity.of(id)?.icon?:"network",Modifier.align(Alignment.Center).size(13.dp),AksaraColors.gold)
    }
}
