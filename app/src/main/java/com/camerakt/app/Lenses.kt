package com.camerakt.app

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import java.util.Locale

/** A rear sensor the user can choose. A null id means the default main camera. */
class Lens(val id: String?, val name: String, val detail: String)

/** Describes rear sensors from what each one reports. Copies of the main camera are skipped. */
@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
fun rearLenses(provider: ProcessCameraProvider): List<Lens> {
    val main = CameraSelector.DEFAULT_BACK_CAMERA.filter(provider.availableCameraInfos).firstOrNull()
        ?: return emptyList()
    val mainId = Camera2CameraInfo.from(main).cameraId
    val seen = mutableSetOf<String>()
    return provider.availableCameraInfos
        .filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        .map { Camera2CameraInfo.from(it) }
        .sortedBy { if (it.cameraId == mainId) -1 else it.cameraId.toIntOrNull() ?: Int.MAX_VALUE }
        .mapNotNull { info ->
            val focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.firstOrNull() ?: return@mapNotNull null
            val size = info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                ?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width * it.height }
                ?: return@mapNotNull null
            val megapixels = size.width * size.height / 1_000_000f
            // Small cameras can look alike but differ, so only larger ones are de-duplicated.
            if (megapixels > 3 && !seen.add("$focal/$size")) return@mapNotNull null
            val detail = String.format(Locale.US, "%.1f MP, %.2f mm", megapixels, focal)
            when {
                info.cameraId == mainId -> Lens(null, "Main", detail)
                megapixels < 3 -> Lens(info.cameraId, "Extra ${info.cameraId}", "$detail, purpose not reported")
                focal < 2.5f -> Lens(info.cameraId, "Ultrawide", detail)
                else -> Lens(info.cameraId, "Camera ${info.cameraId}", detail)
            }
        }
}
