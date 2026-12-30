package com.example

import com.example.data.SignalType
import com.example.scanner.PixelRect
import com.example.scanner.ScreenCandleAnalyzer
import com.example.scanner.ScreenScanResult
import com.example.scanner.SignalStabilizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCandleAnalyzerTest {

    private val w = 320
    private val h = 480
    private val bg = 0xFF0B0F16.toInt()
    private val green = 0xFF00E676.toInt()
    private val red = 0xFFFF3B5C.toInt()

    private fun blankFrame(): IntArray = IntArray(w * h) { bg }

    private fun fillRect(pixels: IntArray, left: Int, top: Int, right: Int, bottom: Int, color: Int) {
        for (y in top.coerceAtLeast(0)..bottom.coerceAtMost(h - 1)) {
            val row = y * w
            for (x in left.coerceAtLeast(0)..right.coerceAtMost(w - 1)) {
                pixels[row + x] = color
            }
        }
    }

    @Test
    fun blankDarkScreen_returnsWaitWithNoChart() {
        val result = ScreenCandleAnalyzer.analyze(blankFrame(), w, h, nowMillis = 1_000L)
        assertEquals(SignalType.WAIT, result.signal)
        assertEquals("NO CHART", result.trendLabel)
        assertEquals(0, result.candleColumnsDetected)
    }

    @Test
    fun strongGreenUptrend_returnsUpSignal() {
        val pixels = blankFrame()
        // Draw 16 rising green candles across the chart viewport
        for (i in 0 until 16) {
            val x = 28 + i * 13
            val bottom = 340 - i * 12
            val top = bottom - 26
            fillRect(pixels, x, top, x + 7, bottom, green)
        }
        val result = ScreenCandleAnalyzer.analyze(pixels, w, h, nowMillis = 2_000L)
        assertEquals(SignalType.BUY, result.signal)
        assertTrue("Expected confidence >= 65 but was ${result.score}", result.score >= 65)
        assertTrue("Expected bullishPct > bearishPct", result.bullishPct > result.bearishPct)
        assertTrue(result.candleColumnsDetected >= 10)
    }

    @Test
    fun strongRedDowntrend_returnsDownSignal() {
        val pixels = blankFrame()
        // Draw 16 falling red candles across the chart viewport
        for (i in 0 until 16) {
            val x = 28 + i * 13
            val top = 110 + i * 12
            val bottom = top + 26
            fillRect(pixels, x, top, x + 7, bottom, red)
        }
        val result = ScreenCandleAnalyzer.analyze(pixels, w, h, nowMillis = 3_000L)
        assertEquals(SignalType.SELL, result.signal)
        assertTrue("Expected confidence >= 65 but was ${result.score}", result.score >= 65)
        assertTrue("Expected bearishPct > bullishPct", result.bearishPct > result.bullishPct)
    }

    @Test
    fun excludeRect_ignoresOverlayBadgePixels() {
        val pixels = blankFrame()
        // Draw a big bright green overlay box only inside the excluded region
        fillRect(pixels, 30, 120, 220, 240, green)
        val result = ScreenCandleAnalyzer.analyze(
            argbPixels = pixels,
            width = w,
            height = h,
            excludeRect = PixelRect(25, 115, 225, 245),
            nowMillis = 4_000L,
        )
        assertEquals(SignalType.WAIT, result.signal)
        assertEquals("NO CHART", result.trendLabel)
        assertEquals(0, result.candleColumnsDetected)
    }

    @Test
    fun sidewaysMixedCandles_returnsWait() {
        val pixels = blankFrame()
        for (i in 0 until 16) {
            val x = 28 + i * 13
            val isGreen = i % 2 == 0
            val top = if (isGreen) 205 else 210
            val bottom = top + 28
            fillRect(pixels, x, top, x + 7, bottom, if (isGreen) green else red)
        }
        val result = ScreenCandleAnalyzer.analyze(pixels, w, h, nowMillis = 5_000L)
        assertEquals(SignalType.WAIT, result.signal)
    }

    @Test
    fun signalStabilizer_requiresConsecutiveFramesToFlip() {
        val stabilizer = SignalStabilizer(confirmFrames = 2)
        val up = ScreenScanResult(signal = SignalType.BUY, score = 80, trendLabel = "STRONG UP", statusMessage = "CALL")
        val down = ScreenScanResult(signal = SignalType.SELL, score = 80, trendLabel = "STRONG DOWN", statusMessage = "PUT")

        // First UP frame confirms pending only -> still WAIT
        assertEquals(SignalType.WAIT, stabilizer.smooth(up).signal)
        // Second consecutive UP frame promotes to UP
        assertEquals(SignalType.BUY, stabilizer.smooth(up).signal)
        // Single noisy DOWN frame keeps UP
        assertEquals(SignalType.BUY, stabilizer.smooth(down).signal)
        // Second consecutive DOWN frame flips to DOWN
        assertEquals(SignalType.SELL, stabilizer.smooth(down).signal)
        // No chart immediately resets to WAIT
        val noChart = ScreenScanResult(signal = SignalType.WAIT, trendLabel = "NO CHART", statusMessage = "Open chart screen")
        assertEquals(SignalType.WAIT, stabilizer.smooth(noChart).signal)
    }

    @Test
    fun horizontalRedErrorBanner_returnsNoChartWait() {
        val pixels = blankFrame()
        // Replicate the wide red "Invalid API Key" banner seen on Settings screen
        fillRect(pixels, 12, 145, 305, 178, red)
        val result = ScreenCandleAnalyzer.analyze(pixels, w, h, nowMillis = 6_000L)
        assertEquals(SignalType.WAIT, result.signal)
        assertEquals("NO CHART", result.trendLabel)
        assertEquals(0, result.candleColumnsDetected)
    }

    @Test
    fun hollowRedCardBorder_returnsNoChartWait() {
        val pixels = blankFrame()
        // Replicate a wide red-bordered Settings alert box (thin top/bottom + vertical edges)
        fillRect(pixels, 16, 150, 300, 154, red)
        fillRect(pixels, 16, 186, 300, 190, red)
        fillRect(pixels, 16, 150, 19, 190, red)
        fillRect(pixels, 297, 150, 300, 190, red)
        val result = ScreenCandleAnalyzer.analyze(pixels, w, h, nowMillis = 7_000L)
        assertEquals(SignalType.WAIT, result.signal)
        assertEquals("NO CHART", result.trendLabel)
    }

    @Test
    fun solidGreenWideButton_returnsNoChartWait() {
        val pixels = blankFrame()
        // Replicate a full-width green CTA button inside the chart viewport
        fillRect(pixels, 20, 290, 290, 330, green)
        val result = ScreenCandleAnalyzer.analyze(pixels, w, h, nowMillis = 8_000L)
        assertEquals(SignalType.WAIT, result.signal)
        assertEquals("NO CHART", result.trendLabel)
        assertEquals(0, result.candleColumnsDetected)
    }
}
