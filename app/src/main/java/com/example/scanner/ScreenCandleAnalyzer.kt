package com.example.scanner

import com.example.data.SignalType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Axis-aligned pixel rectangle used to mask out the floating overlay itself
 * so its green/red badge never pollutes chart candle detection.
 */
data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
}

data class ScreenScanResult(
    val signal: SignalType = SignalType.WAIT,
    val score: Int = 0,
    val bullishPct: Int = 50,
    val bearishPct: Int = 50,
    val trendLabel: String = "IDLE",
    val candleColumnsDetected: Int = 0,
    val statusMessage: String = "Ready",
    val timestampMillis: Long = System.currentTimeMillis(),
)

/**
 * Pure-Kotlin candlestick pixel analyzer for trading chart screens (Pocket Option,
 * TradingView, IQ Option, MT4/5, etc. — both Real and OTC).
 *
 * Includes strict anti-UI filtering so horizontal banners, alert boxes, card borders,
 * buttons, and text labels are NEVER mistaken for candlesticks.
 *
 * Works entirely on-device without uploading screenshots anywhere.
 */
object ScreenCandleAnalyzer {

    private const val NUM_BUCKETS = 48
    private const val MIN_ACTIVE_COLUMNS = 6
    private const val MIN_COLOR_PIXELS_PER_COLUMN = 3
    private const val MIN_DISTINCT_CANDLE_CLUSTERS = 5

    fun analyze(
        argbPixels: IntArray,
        width: Int,
        height: Int,
        excludeRect: PixelRect? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): ScreenScanResult {
        if (width < 60 || height < 60 || argbPixels.size < width * height) {
            return noChartResult("Waiting for frame", 0, nowMillis)
        }

        // Focus on the central chart viewport, skipping OS status bar, broker header,
        // right-side trade/order panel, and bottom controls.
        val chartLeft = (width * 0.04f).toInt()
        val chartRight = (width * 0.80f).toInt()
        val chartTop = (height * 0.16f).toInt()
        val chartBottom = (height * 0.80f).toInt()
        val chartWidth = chartRight - chartLeft
        val chartHeight = chartBottom - chartTop
        if (chartWidth < 40 || chartHeight < 40) {
            return noChartResult("Chart area too small", 0, nowMillis)
        }

        // Build a compact binary grid (+1 green, -1 red, 0 background/excluded)
        // so we can strip wide horizontal UI stripes (banners, borders, buttons)
        // BEFORE counting candlesticks.
        val stepX = max(1, chartWidth / 180)
        val stepY = max(1, chartHeight / 140)
        val gridW = max(1, (chartWidth + stepX - 1) / stepX)
        val gridH = max(1, (chartHeight + stepY - 1) / stepY)
        val grid = ByteArray(gridW * gridH)

        var gy = 0
        var y = chartTop
        while (y < chartBottom && gy < gridH) {
            val rowOffset = y * width
            val gridRow = gy * gridW
            var gx = 0
            var x = chartLeft
            while (x < chartRight && gx < gridW) {
                if (excludeRect == null || !excludeRect.contains(x, y)) {
                    val color = argbPixels[rowOffset + x]
                    val r = (color ushr 16) and 0xFF
                    val g = (color ushr 8) and 0xFF
                    val b = color and 0xFF
                    grid[gridRow + gx] = classifyCandlePixel(r, g, b).toByte()
                }
                x += stepX
                gx++
            }
            y += stepY
            gy++
        }

        // Pass 1: Reject wide contiguous horizontal runs (UI banners, hollow box borders,
        // buttons, progress bars). A real candlestick body is narrow (<= ~9% of chart width).
        val maxHorizontalRunCells = max(6, (gridW * 0.14f).roundToInt())
        val isUiStripe = BooleanArray(gridW * gridH)
        for (row in 0 until gridH) {
            val rowBase = row * gridW
            var col = 0
            while (col < gridW) {
                val cls = grid[rowBase + col].toInt()
                if (cls == 0) {
                    col++
                    continue
                }
                var end = col + 1
                // Allow a 1-cell gap (e.g. text inside a colored alert banner) to still join the stripe
                while (end < gridW) {
                    val nextCls = grid[rowBase + end].toInt()
                    if (nextCls == cls) {
                        end++
                    } else if (end + 1 < gridW && grid[rowBase + end + 1].toInt() == cls) {
                        end += 2
                    } else {
                        break
                    }
                }
                val runLen = end - col
                if (runLen > maxHorizontalRunCells) {
                    for (k in col until end) {
                        isUiStripe[rowBase + k] = true
                    }
                }
                col = end
            }
        }

        // Pass 2: Also reject any row whose overall colored coverage exceeds 38%
        // (catches text-heavy alert banners broken into multiple short red segments).
        val maxRowColoredCells = (gridW * 0.38f).roundToInt()
        for (row in 0 until gridH) {
            val rowBase = row * gridW
            var rowColored = 0
            for (col in 0 until gridW) {
                if (grid[rowBase + col].toInt() != 0 && !isUiStripe[rowBase + col]) {
                    rowColored++
                }
            }
            if (rowColored > maxRowColoredCells) {
                for (col in 0 until gridW) {
                    isUiStripe[rowBase + col] = true
                }
            }
        }

        // Pass 3: Bucket surviving vertical candle pixels horizontally across the chart.
        val greenCounts = IntArray(NUM_BUCKETS)
        val redCounts = IntArray(NUM_BUCKETS)
        val greenYWeighted = DoubleArray(NUM_BUCKETS)
        val redYWeighted = DoubleArray(NUM_BUCKETS)
        val minGy = IntArray(NUM_BUCKETS) { Int.MAX_VALUE }
        val maxGy = IntArray(NUM_BUCKETS) { Int.MIN_VALUE }

        var totalGreen = 0
        var totalRed = 0

        for (row in 0 until gridH) {
            val rowBase = row * gridW
            for (col in 0 until gridW) {
                val idx = rowBase + col
                if (isUiStripe[idx]) continue
                val cls = grid[idx].toInt()
                if (cls == 0) continue

                val bucket = ((col.toLong() * NUM_BUCKETS) / gridW)
                    .toInt()
                    .coerceIn(0, NUM_BUCKETS - 1)
                if (cls > 0) {
                    greenCounts[bucket]++
                    greenYWeighted[bucket] += row.toDouble()
                    totalGreen++
                } else {
                    redCounts[bucket]++
                    redYWeighted[bucket] += row.toDouble()
                    totalRed++
                }
                if (row < minGy[bucket]) minGy[bucket] = row
                if (row > maxGy[bucket]) maxGy[bucket] = row
            }
        }

        // Build per-bucket candle statistics
        data class BucketStat(
            val index: Int,
            val green: Int,
            val red: Int,
            val normY: Double,     // 0.0 = bottom (low price), 1.0 = top (high price)
            val spanNorm: Double,  // vertical height of pixels in bucket (0..1)
            val isBull: Boolean,
        )

        val activeBuckets = mutableListOf<BucketStat>()
        var globalMinY = Double.MAX_VALUE
        var globalMaxY = Double.MIN_VALUE

        for (i in 0 until NUM_BUCKETS) {
            val g = greenCounts[i]
            val r = redCounts[i]
            val sum = g + r
            if (sum < MIN_COLOR_PIXELS_PER_COLUMN) continue
            val spanCells = (maxGy[i] - minGy[i] + 1).coerceAtLeast(1)
            val spanNorm = spanCells.toDouble() / gridH.toDouble()
            // Ignore ultra-thin horizontal border slivers inside a bucket (e.g., 1px–2px lines)
            if (spanNorm < 0.025) continue

            val avgRow = (greenYWeighted[i] + redYWeighted[i]) / sum.toDouble()
            // Invert Y because screen Y increases downward while price increases upward
            val normY = ((gridH - avgRow) / gridH.toDouble()).coerceIn(0.0, 1.0)
            if (normY < globalMinY) globalMinY = normY
            if (normY > globalMaxY) globalMaxY = normY

            activeBuckets.add(
                BucketStat(
                    index = i,
                    green = g,
                    red = r,
                    normY = normY,
                    spanNorm = spanNorm,
                    isBull = g >= r,
                )
            )
        }

        if (activeBuckets.size < MIN_ACTIVE_COLUMNS || (totalGreen + totalRed) < 40) {
            return noChartResult("No chart detected", activeBuckets.size, nowMillis)
        }

        // Pass 4: Structural geometry verification — distinguish real candlesticks
        // from scattered UI badges, vertical sidebars, or flat alert boxes.
        val yRange = (globalMaxY - globalMinY).coerceAtLeast(0.0)
        val avgSpan = activeBuckets.sumOf { it.spanNorm } / activeBuckets.size.toDouble()
        val spanVariance = activeBuckets.sumOf { (it.spanNorm - avgSpan) * (it.spanNorm - avgSpan) } / activeBuckets.size.toDouble()
        val yMean = activeBuckets.sumOf { it.normY } / activeBuckets.size.toDouble()
        val yVariance = activeBuckets.sumOf { (it.normY - yMean) * (it.normY - yMean) } / activeBuckets.size.toDouble()

        // Count separated vertical clusters (gaps between bars or alternating color candles)
        var distinctClusters = 1
        var hasDarkGap = false
        for (i in 1 until activeBuckets.size) {
            val prev = activeBuckets[i - 1]
            val curr = activeBuckets[i]
            val indexGap = curr.index - prev.index
            if (indexGap > 1) {
                hasDarkGap = true
                distinctClusters++
            } else if (curr.isBull != prev.isBull || abs(curr.normY - prev.normY) >= 0.035) {
                distinctClusters++
            }
        }

        // A real chart must show vertical price movement across distinct bars —
        // NOT a flat horizontal strip at the same Y height.
        val isFlatUiStrip = yRange < 0.09 && yVariance < 0.0012 && spanVariance < 0.001
        val tooFewClusters = distinctClusters < MIN_DISTINCT_CANDLE_CLUSTERS
        // Ensure bars aren't just 100% solid contiguous uniform blocks without chart separation
        val looksLikeSolidBlock = !hasDarkGap && activeBuckets.size >= 14 && yRange < 0.14

        if (isFlatUiStrip || tooFewClusters || looksLikeSolidBlock) {
            return noChartResult("No chart detected", 0, nowMillis)
        }

        // Measure price slope across the visible series (linear regression on normY)
        val n = activeBuckets.size
        val meanX = (n - 1) / 2.0
        val meanY = activeBuckets.sumOf { it.normY } / n.toDouble()
        var num = 0.0
        var den = 0.0
        for (i in 0 until n) {
            val dx = i - meanX
            num += dx * (activeBuckets[i].normY - meanY)
            den += dx * dx
        }
        val slopePerStep = if (den > 0.0) num / den else 0.0
        val overallRise = (slopePerStep * (n - 1)).coerceIn(-1.0, 1.0)

        // Compare recent window vs earlier window (focus on the rightmost candles!)
        val recentCount = max(3, min(8, (n * 0.30).roundToInt()))
        val recent = activeBuckets.takeLast(recentCount)
        val prior = activeBuckets.dropLast(recentCount).ifEmpty { activeBuckets }

        val recentGreen = recent.sumOf { it.green }
        val recentRed = recent.sumOf { it.red }
        val recentTotal = max(1, recentGreen + recentRed)
        val recentBullRatio = recentGreen.toDouble() / recentTotal.toDouble() // 0..1

        val recentAvgY = recent.sumOf { it.normY } / recent.size.toDouble()
        val priorAvgY = prior.sumOf { it.normY } / prior.size.toDouble()
        val shortTermShift = (recentAvgY - priorAvgY).coerceIn(-1.0, 1.0)

        // Last 3 candles momentum & streak
        val lastThree = activeBuckets.takeLast(min(3, activeBuckets.size))
        val lastThreeBullCount = lastThree.count { it.isBull }
        val lastThreeBearCount = lastThree.size - lastThreeBullCount
        val lastBucket = activeBuckets.last()
        val lastTotal = max(1, lastBucket.green + lastBucket.red)
        val lastBullEdge = (lastBucket.green - lastBucket.red).toDouble() / lastTotal.toDouble()

        val colorComponent = (recentBullRatio - 0.5) * 2.0
        val slopeComponent = (overallRise * 2.6).coerceIn(-1.0, 1.0)
        val shiftComponent = (shortTermShift * 3.2).coerceIn(-1.0, 1.0)
        val streakComponent = (lastThreeBullCount - lastThreeBearCount).toDouble() / lastThree.size.toDouble()

        val rawScore =
            0.34 * colorComponent +
                0.28 * shiftComponent +
                0.20 * slopeComponent +
                0.18 * streakComponent * 0.75 +
                0.18 * lastBullEdge * 0.65

        val clampedScore = rawScore.coerceIn(-1.0, 1.0)

        val bullPct = (50.0 + clampedScore * 45.0).roundToInt().coerceIn(5, 95)
        val bearPct = 100 - bullPct
        val confidence = (50.0 + abs(clampedScore) * 46.0).roundToInt().coerceIn(50, 96)

        val signal = when {
            clampedScore >= 0.24 && recentBullRatio >= 0.52 && overallRise >= -0.10 -> SignalType.BUY
            clampedScore <= -0.24 && recentBullRatio <= 0.48 && overallRise <= 0.10 -> SignalType.SELL
            else -> SignalType.WAIT
        }

        val trendLabel = when {
            shortTermShift >= 0.08 && overallRise >= 0.08 -> "STRONG UP"
            shortTermShift <= -0.08 && overallRise <= -0.08 -> "STRONG DOWN"
            signal == SignalType.BUY -> "UP TREND"
            signal == SignalType.SELL -> "DOWN TREND"
            abs(overallRise) < 0.06 -> "SIDEWAYS"
            else -> "MIXED"
        }

        val statusMsg = when (signal) {
            SignalType.BUY -> "CALL • ${activeBuckets.size} bars"
            SignalType.SELL -> "PUT • ${activeBuckets.size} bars"
            SignalType.WAIT -> if (trendLabel == "SIDEWAYS") "Range / Wait" else "Wait clean move"
        }

        return ScreenScanResult(
            signal = signal,
            score = if (signal == SignalType.WAIT) min(confidence, 59) else confidence,
            bullishPct = bullPct,
            bearishPct = bearPct,
            trendLabel = trendLabel,
            candleColumnsDetected = activeBuckets.size,
            statusMessage = statusMsg,
            timestampMillis = nowMillis,
        )
    }

    private fun noChartResult(message: String, bars: Int, nowMillis: Long) = ScreenScanResult(
        signal = SignalType.WAIT,
        score = 0,
        bullishPct = 50,
        bearishPct = 50,
        trendLabel = "NO CHART",
        candleColumnsDetected = bars,
        statusMessage = message,
        timestampMillis = nowMillis,
    )

    /**
     * Classifies a pixel as bullish candle green (+1), bearish candle red (-1), or background/UI (0).
     * Tuned for dark trading terminals (Pocket Option, TradingView, Quotex, MT4/5 dark themes).
     */
    internal fun classifyCandlePixel(r: Int, g: Int, b: Int): Int {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        // Reject dark backgrounds, dim error borders, grays, and low-saturation text/gridlines
        if (maxC < 105 || delta < 48) return 0

        val hue = when (maxC) {
            r -> 60f * (((g - b).toFloat() / delta) % 6f)
            g -> 60f * (((b - r).toFloat() / delta) + 2f)
            else -> 60f * (((r - g).toFloat() / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = delta.toFloat() / maxC.toFloat()
        if (sat < 0.40f) return 0

        // Green/teal candles (Pocket Option green ~120-168°, TradingView teal ~155-175°)
        if (hue in 95f..178f && g > r + 28 && g >= b - 10) {
            return 1
        }
        // Red/coral candles (Pocket Option red ~340-360° or 0-18°)
        if ((hue <= 18f || hue >= 338f) && r > g + 34 && r > b + 24) {
            return -1
        }
        return 0
    }
}

/**
 * Light hysteresis smoother so the floating badge stays readable instead of
 * flickering on single noisy capture frames.
 */
class SignalStabilizer(
    private val confirmFrames: Int = 2,
) {
    private var stableSignal: SignalType = SignalType.WAIT
    private var pendingSignal: SignalType = SignalType.WAIT
    private var pendingStreak: Int = 0

    fun smooth(raw: ScreenScanResult): ScreenScanResult {
        // Immediately drop to WAIT when no chart is on screen
        if (raw.trendLabel == "NO CHART") {
            stableSignal = SignalType.WAIT
            pendingSignal = SignalType.WAIT
            pendingStreak = 0
            return raw
        }

        if (raw.signal == stableSignal) {
            pendingSignal = raw.signal
            pendingStreak = 0
            return raw
        }

        if (raw.signal == pendingSignal) {
            pendingStreak++
        } else {
            pendingSignal = raw.signal
            pendingStreak = 1
        }

        if (pendingStreak >= confirmFrames) {
            stableSignal = pendingSignal
            pendingStreak = 0
            return raw
        }

        return raw.copy(
            signal = stableSignal,
            statusMessage = when (stableSignal) {
                SignalType.BUY -> "CALL • confirming"
                SignalType.SELL -> "PUT • confirming"
                SignalType.WAIT -> "Confirming…"
            },
        )
    }

    fun reset() {
        stableSignal = SignalType.WAIT
        pendingSignal = SignalType.WAIT
        pendingStreak = 0
    }
}
