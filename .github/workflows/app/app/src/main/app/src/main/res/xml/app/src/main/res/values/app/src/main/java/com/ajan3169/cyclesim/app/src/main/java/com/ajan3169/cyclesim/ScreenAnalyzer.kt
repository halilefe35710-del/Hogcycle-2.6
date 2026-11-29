package com.ajan3169.cyclesim

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max

data class FrameAnalysisResult(
    val detectedElixir: Float?,
    val detectedThreat: LaneThreat
)

class ScreenAnalyzer {

    private var prevLeftLuma: Float? = null
    private var prevRightLuma: Float? = null

    fun analyze(frame: Bitmap, cal: CalibrationData): FrameAnalysisResult {
        val w = frame.width
        val h = frame.height
        if (w <= 0 || h <= 0) return FrameAnalysisResult(null, LaneThreat.NONE)

        val yPx = (cal.elixirY * h).toInt().coerceIn(0, h - 1)
        val startPx = (cal.elixirStartX * w).toInt().coerceIn(0, w - 1)
        val endPx = (cal.elixirEndX * w).toInt().coerceIn(0, w - 1)

        var filledSamples = 0
        if (endPx > startPx) {
            for (i in 0 until 10) {
                val frac = i / 9f
                val xPx = (startPx + (endPx - startPx) * frac).toInt().coerceIn(0, w - 1)
                val px = frame.getPixel(xPx, yPx)
                if (isElixirColor(px)) {
                    filledSamples++
                }
            }
        }

        val leftLuma = averageRegionLuma(frame, (0.15f * w).toInt(), (0.48f * w).toInt(), (0.25f * h).toInt(), (0.50f * h).toInt())
        val rightLuma = averageRegionLuma(frame, (0.52f * w).toInt(), (0.85f * w).toInt(), (0.25f * h).toInt(), (0.50f * h).toInt())

        val dLeft = prevLeftLuma?.let { abs(leftLuma - it) } ?: 0f
        val dRight = prevRightLuma?.let { abs(rightLuma - it) } ?: 0f
        prevLeftLuma = leftLuma
        prevRightLuma = rightLuma

        val threshold = 6.5f
        val leftActive = dLeft > threshold
        val rightActive = dRight > threshold
        val threat = when {
            leftActive && rightActive -> LaneThreat.BOTH
            leftActive -> LaneThreat.LEFT
            rightActive -> LaneThreat.RIGHT
            else -> LaneThreat.NONE
        }

        return FrameAnalysisResult(
            detectedElixir = filledSamples.toFloat(),
            detectedThreat = threat
        )
    }

    private fun isElixirColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val maxChannel = max(r, max(g, b))
        return maxChannel > 110 && r > g + 25 && b > g + 15
    }

    private fun averageRegionLuma(bmp: Bitmap, x0: Int, x1: Int, y0: Int, y1: Int): Float {
        val sx0 = x0.coerceIn(0, bmp.width - 1)
        val sx1 = x1.coerceIn(sx0 + 1, bmp.width)
        val sy0 = y0.coerceIn(0, bmp.height - 1)
        val sy1 = y1.coerceIn(sy0 + 1, bmp.height)

        var sum = 0f
        var count = 0
        val stepX = max(1, (sx1 - sx0) / 12)
        val stepY = max(1, (sy1 - sy0) / 12)

        var y = sy0
        while (y < sy1) {
            var x = sx0
            while (x < sx1) {
                val px = bmp.getPixel(x, y)
                val luma = 0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)
                sum += luma
                count++
                x += stepX
            }
            y += stepY
        }
        return if (count == 0) 0f else sum / count
    }
}
