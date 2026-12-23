package my.aksara.nativeapp.feature.chat

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import com.google.common.util.concurrent.ListenableFuture

internal data class CameraSensorProfile(
    val manual: Boolean, val isoMin: Int, val isoMax: Int,
    val shutterMin: Long, val shutterMax: Long, val summary: String,
    val focusMax: Float, val whiteBalanceModes: List<Int>
)

/** Direct Camera2 access through CameraX; never opens a second camera device. */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
internal object CameraSensorControl {
    fun profile(info: CameraInfo): CameraSensorProfile {
        val c = Camera2CameraInfo.from(info)
        val caps = c.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        val iso = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val duration = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val size = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val lenses = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS) ?: floatArrayOf()
        val manual = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps &&
            iso != null && duration != null && duration.lower > 0
        val upper = maxOf(duration?.lower ?: 1L, minOf(duration?.upper ?: 1L, 1_000_000_000L))
        val summary = buildString {
            if (size != null) append("%.1f MP".format(size.width.toLong()*size.height/1_000_000.0))
            if (lenses.isNotEmpty()) { if (isNotEmpty()) append("   "); append(lenses.joinToString(" / ") { "%.1f mm".format(it) }) }
        }
        val af = c.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
        val focus = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val wb = c.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: intArrayOf()
        return CameraSensorProfile(manual, iso?.lower ?: 100, iso?.upper ?: 100,
            (duration?.lower ?: 1L).coerceAtLeast(1L), upper, summary,
            if (manual && CaptureRequest.CONTROL_AF_MODE_OFF in af) focus.coerceAtLeast(0f) else 0f,
            wb.filter { it in CameraWhiteBalance.labels.keys })
    }
    fun configure(camera: Camera, iso: Int?, shutterNs: Long?, focus: Float?, wb: Int?): ListenableFuture<Void?> {
        val p = profile(camera.cameraInfo)
        val options = CaptureRequestOptions.Builder()
        require((iso == null) == (shutterNs == null))
        if (iso != null && shutterNs != null) {
            require(p.manual && iso in p.isoMin..p.isoMax && shutterNs in p.shutterMin..p.shutterMax)
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
                .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, shutterNs)
        }
        if (focus != null) {
            require(p.focusMax > 0f && focus in 0f..p.focusMax)
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus)
        }
        if (wb != null) {
            require(wb in p.whiteBalanceModes)
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, wb)
        }
        val control = Camera2CameraControl.from(camera.cameraControl)
        return if (iso == null && focus == null && wb == null) control.clearCaptureRequestOptions()
            else control.setCaptureRequestOptions(options.build())
    }
}

internal object CameraWhiteBalance {
    val labels = linkedMapOf(
        CaptureRequest.CONTROL_AWB_MODE_AUTO to "Auto",
        CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT to "Daylight",
        CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to "Cloudy",
        CaptureRequest.CONTROL_AWB_MODE_SHADE to "Shade",
        CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT to "Tungsten",
        CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT to "Fluorescent",
        CaptureRequest.CONTROL_AWB_MODE_WARM_FLUORESCENT to "Warm",
        CaptureRequest.CONTROL_AWB_MODE_TWILIGHT to "Twilight"
    )
}
