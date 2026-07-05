package com.example.snapchat

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Canvas
import android.graphics.Paint

object ImageFilterProcessor {

    fun applyFilter(bitmap: Bitmap, filterType: FilterType): Bitmap {
        val width = bitmap.width
        val height = bitmap.height
        val filteredBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(filteredBitmap)
        val paint = Paint()

        when (filterType) {
            FilterType.NONE -> {
                canvas.drawBitmap(bitmap, 0f, 0f, null)
            }
            FilterType.GRAYSCALE -> {
                val colorMatrix = ColorMatrix().apply {
                    setSaturation(0f)
                }
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.SEPIA -> {
                val colorMatrix = ColorMatrix(floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                ))
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.BRIGHTNESS_HIGH -> {
                val colorMatrix = ColorMatrix(floatArrayOf(
                    1f, 0f, 0f, 0f, 76.5f,  // brightness +0.3 * 255 = +76.5
                    0f, 1f, 0f, 0f, 76.5f,
                    0f, 0f, 1f, 0f, 76.5f,
                    0f, 0f, 0f, 1f, 0f
                ))
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.BRIGHTNESS_LOW -> {
                val colorMatrix = ColorMatrix(floatArrayOf(
                    1f, 0f, 0f, 0f, -76.5f,  // brightness -0.3 * 255 = -76.5
                    0f, 1f, 0f, 0f, -76.5f,
                    0f, 0f, 1f, 0f, -76.5f,
                    0f, 0f, 0f, 1f, 0f
                ))
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.CONTRAST_HIGH -> {
                val contrast = 1.5f
                val translate = (-(0.5f * contrast) + 0.5f) * 255f
                val colorMatrix = ColorMatrix(floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                ))
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.SATURATION_HIGH -> {
                val colorMatrix = ColorMatrix().apply {
                    setSaturation(1.6f)
                }
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.SATURATION_LOW -> {
                val colorMatrix = ColorMatrix().apply {
                    setSaturation(0.3f)
                }
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.WARM -> {
                val colorMatrix = ColorMatrix(floatArrayOf(
                    1.2f, 0f, 0f, 0f, 0f,
                    0f, 1.05f, 0f, 0f, 0f,
                    0f, 0f, 0.9f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                ))
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.COOL -> {
                val colorMatrix = ColorMatrix(floatArrayOf(
                    0.9f, 0f, 0f, 0f, 0f,
                    0f, 1.05f, 0f, 0f, 0f,
                    0f, 0f, 1.2f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                ))
                paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            }
            FilterType.VINTAGE -> {
                // Apply sepia first
                val sepiaMatrix = ColorMatrix(floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                ))

                // Darken slightly
                val darkenMatrix = ColorMatrix(floatArrayOf(
                    0.9f, 0f, 0f, 0f, 0f,
                    0f, 0.9f, 0f, 0f, 0f,
                    0f, 0f, 0.9f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                ))

                sepiaMatrix.postConcat(darkenMatrix)
                paint.colorFilter = ColorMatrixColorFilter(sepiaMatrix)

                // Apply vignette effect manually
                val tempBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val tempCanvas = Canvas(tempBitmap)
                tempCanvas.drawBitmap(bitmap, 0f, 0f, paint)

                // Apply vignette by darkening edges
                applyVignette(tempBitmap, filteredBitmap)
                return filteredBitmap
            }
        }

        return filteredBitmap
    }

    private fun applyVignette(source: Bitmap, destination: Bitmap) {
        val width = source.width
        val height = source.height
        val centerX = width / 2f
        val centerY = height / 2f
        val maxDistance = Math.sqrt((centerX * centerX + centerY * centerY).toDouble()).toFloat()

        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - centerX
                val dy = y - centerY
                val distance = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()

                // Calculate vignette factor (0.4 to 1.0)
                var vignette = 1.0f - (distance / maxDistance) * 1.2f
                vignette = vignette.coerceIn(0.4f, 1.0f)

                val pixel = source.getPixel(x, y)
                val alpha = (pixel shr 24) and 0xff
                val red = ((pixel shr 16) and 0xff) * vignette
                val green = ((pixel shr 8) and 0xff) * vignette
                val blue = (pixel and 0xff) * vignette

                val newPixel = (alpha shl 24) or
                        (red.toInt().coerceIn(0, 255) shl 16) or
                        (green.toInt().coerceIn(0, 255) shl 8) or
                        blue.toInt().coerceIn(0, 255)

                destination.setPixel(x, y, newPixel)
            }
        }
    }
}