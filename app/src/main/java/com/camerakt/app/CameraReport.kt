package com.camerakt.app

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics as C
import android.hardware.camera2.CameraManager
import android.os.Build

/** Lists what Android tells third-party apps about each camera. */
fun cameraReport(context: Context): String {
    val manager = context.getSystemService(CameraManager::class.java)
    val out = StringBuilder("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n")
    for (id in manager.cameraIdList) {
        val c = manager.getCameraCharacteristics(id)
        val facing = when (c.get(C.LENS_FACING)) {
            C.LENS_FACING_FRONT -> "front"
            C.LENS_FACING_BACK -> "back"
            else -> "external"
        }
        val level = when (c.get(C.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            C.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
            C.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            C.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            C.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            else -> "other"
        }
        val jpeg = c.get(C.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
        val caps = c.get(C.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
        out.append("\nCamera $id ($facing)\n")
        out.append("  Level: $level\n")
        out.append("  Largest JPEG: $jpeg\n")
        out.append("  Focal length mm: ${c.get(C.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.joinToString()}\n")
        out.append("  Aperture: ${c.get(C.LENS_INFO_AVAILABLE_APERTURES)?.joinToString()}\n")
        out.append("  ISO: ${c.get(C.SENSOR_INFO_SENSITIVITY_RANGE)}\n")
        out.append("  Exposure ns: ${c.get(C.SENSOR_INFO_EXPOSURE_TIME_RANGE)}\n")
        out.append("  Manual sensor: ${C.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps}\n")
        out.append("  RAW: ${C.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps}\n")
        out.append("  Physical lenses: ${c.physicalCameraIds.joinToString().ifEmpty { "none" }}\n")
    }
    return out.toString()
}
