package com.camerakt.app

import android.graphics.ColorMatrix

/** Colour looks shown live on the preview and applied to saved photos. */
enum class PhotoFilter(val label: String, val matrix: ColorMatrix?) {
    NONE("Original", null),
    VIVID("Vivid", saturation(1.35f).then(tone(1.08f, 1.08f, 1.08f, -8f))),
    WARM("Warm", tone(1.10f, 1.02f, 0.88f, 0f)),
    COOL("Cool", tone(0.90f, 1.0f, 1.12f, 0f)),
    MONO("Mono", saturation(0f)),
    NOIR("Noir", saturation(0f).then(tone(1.35f, 1.35f, 1.35f, -40f))),
    SEPIA("Sepia", saturation(0f).then(tone(1.10f, 0.95f, 0.75f, 8f))),
    VINTAGE("Vintage", saturation(0.7f).then(tone(1.02f, 0.95f, 0.85f, 18f))),
    FADE("Fade", saturation(0.8f).then(tone(0.85f, 0.85f, 0.85f, 30f)))
}

private fun saturation(value: Float) = ColorMatrix().apply { setSaturation(value) }

/** Scales each channel, then adds the same offset to all three. */
private fun tone(r: Float, g: Float, b: Float, lift: Float) = ColorMatrix(
    floatArrayOf(
        r, 0f, 0f, 0f, lift,
        0f, g, 0f, 0f, lift,
        0f, 0f, b, 0f, lift,
        0f, 0f, 0f, 1f, 0f
    )
)

private fun ColorMatrix.then(next: ColorMatrix) = also { it.postConcat(next) }
