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
    val shutterMin: Long, val shutterMax: Long, val summary: String
)

/** Direct Camera2 access through CameraX; never opens a second camera device. */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
internal object CameraSensorControl {
    fun profile(info: CameraInfo): CameraSensorProfile {
        val c = Camera2CameraInfo.from(info)
        val caps = c.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES).orEmpty()
        val iso = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val duration = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val size = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val lenses = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS).orEmpty()
        val manual = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps &&
            iso != null && duration != null && duration.lower > 0
        val upper = maxOf(duration?.lower ?: 1L, minOf(duration?.upper ?: 1L, 1_000_000_000L))
        val summary = buildString {
            if (size != null) append("%.1f MP".format(size.width.toLong()*size.height/1_000_000.0))
            if (lenses.isNotEmpty()) { if (isNotEmpty()) append("   "); append(lenses.joinToString(" / ") { "%.1f mm".format(it) }) }
        }
        return CameraSensorProfile(manual, iso?.lower ?: 100, iso?.upper ?: 100,
            (duration?.lower ?: 1L).coerceAtLeast(1L), upper, summary)
    }
    fun apply(camera: Camera, iso: Int, shutterNs: Long): ListenableFuture<Void> {
        val p = profile(camera.cameraInfo)
        require(p.manual && iso in p.isoMin..p.isoMax && shutterNs in p.shutterMin..p.shutterMax)
        val options = CaptureRequestOptions.Builder()
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, shutterNs)
            .build()
        return Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(options)
    }
    fun auto(camera: Camera): ListenableFuture<Void> =
        Camera2CameraControl.from(camera.cameraControl).clearCaptureRequestOptions()
}
