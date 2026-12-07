package my.aksara.nativeapp.feature.chat

internal data class CameraTrackBox(val left: Float,val top: Float,val right: Float,val bottom: Float) {
    val valid: Boolean get() = listOf(left,top,right,bottom).all { it.isFinite() } && right>left && bottom>top
    fun overlap(other: CameraTrackBox): Float {
        if (!valid || !other.valid) return 0f
        val w=(minOf(right,other.right)-maxOf(left,other.left)).coerceAtLeast(0f)
        val h=(minOf(bottom,other.bottom)-maxOf(top,other.top)).coerceAtLeast(0f)
        val intersection=w*h
        val union=(right-left)*(bottom-top)+(other.right-other.left)*(other.bottom-other.top)-intersection
        return if(union>0f) intersection/union else 0f
    }
}
internal data class CameraTrackDetection(val label: String,val box: CameraTrackBox,val confidence: Float)
internal data class CameraTrack(val id: Int,val label: String,val box: CameraTrackBox,val misses: Int=0)

/** Session-local greedy IoU association. IDs are anonymous, short-lived, not identity. */
internal class CameraRegionTracker {
    private var nextId=1
    private var tracks=emptyList<CameraTrack>()
    fun update(detections: List<CameraTrackDetection>): List<CameraTrack> {
        val remaining=tracks.toMutableList()
        val current=mutableListOf<CameraTrack>()
        for(d in detections.filter { it.box.valid && it.confidence.isFinite() }.sortedByDescending { it.confidence }.take(8)) {
            val match=remaining.filter { it.label==d.label }.maxByOrNull { it.box.overlap(d.box) }
            if(match!=null && match.box.overlap(d.box)>=0.25f) {
                remaining.remove(match)
                current.add(match.copy(box=d.box,misses=0))
            } else current.add(CameraTrack(nextId++,d.label,d.box))
        }
        tracks=current+remaining.map { it.copy(misses=it.misses+1) }.filter { it.misses<=2 }
        return current
    }
}
