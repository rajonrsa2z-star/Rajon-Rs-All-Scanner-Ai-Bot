package com.example.data

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Pure Kotlin helper for Score Bar direction and progressive color gradient.
 *
 * Rules:
 * - BUY / UP trend: light green at low score -> slowly deeper green -> full deep green at 80-100%.
 * - SELL / DOWN trend: light red at low score -> slowly deeper red -> full deep red at 80-100%.
 * - Identical curve and intensity ramp for Red and Green; never full bright from start.
 */
object ScoreBarStyle {
    // BUY / UP palette (ARGB)
    const val BUY_LIGHT_ARGB: Int = 0xFF86EFAC.toInt()
    const val BUY_MID_ARGB: Int = 0xFF22C55E.toInt()
    const val BUY_DEEP_ARGB: Int = 0xFF0B5D28.toInt()

    // SELL / DOWN palette (ARGB)
    const val SELL_LIGHT_ARGB: Int = 0xFFFCA5A5.toInt()
    const val SELL_MID_ARGB: Int = 0xFFEF4444.toInt()
    const val SELL_DEEP_ARGB: Int = 0xFF7F1D1D.toInt()

    // Pocket Option bar palette (deep rich colors, reduced glow/lighting, soft light-to-deep gradient)
    const val PO_BUY_SOFT_LIGHT_ARGB: Int = 0xFF3CB371.toInt()
    const val PO_BUY_MID_ARGB: Int = 0xFF179B4E.toInt()
    const val PO_BUY_DEEP_ARGB: Int = 0xFF0A5226.toInt()

    const val PO_SELL_SOFT_LIGHT_ARGB: Int = 0xFFD65656.toInt()
    const val PO_SELL_MID_ARGB: Int = 0xFFC52B2B.toInt()
    const val PO_SELL_DEEP_ARGB: Int = 0xFF741414.toInt()

    // Track (always dark, never white)
    const val TRACK_DARK_ARGB: Int = 0xFF141B26.toInt()

    data class PocketOptionBarColors(
        val lightStartArgb: Int,
        val midArgb: Int,
        val deepEndArgb: Int,
    )

    fun computePocketOptionBarColors(isBuy: Boolean, percent: Int): PocketOptionBarColors {
        val clamped = percent.coerceIn(0, 100)
        val norm = (clamped / 80f).coerceIn(0f, 1f)
        val depthT = if (clamped >= 80) 1f else norm.pow(1.6f)
        val light = if (isBuy) PO_BUY_SOFT_LIGHT_ARGB else PO_SELL_SOFT_LIGHT_ARGB
        val mid = if (isBuy) PO_BUY_MID_ARGB else PO_SELL_MID_ARGB
        val deep = if (isBuy) PO_BUY_DEEP_ARGB else PO_SELL_DEEP_ARGB
        return PocketOptionBarColors(
            lightStartArgb = light,
            midArgb = lerpArgb(light, mid, (depthT / 0.5f).coerceIn(0f, 1f)),
            deepEndArgb = lerpThreeStop(light, mid, deep, depthT),
        )
    }

    data class BarColors(
        val isBuy: Boolean,
        val startArgb: Int,
        val endArgb: Int,
        val labelArgb: Int,
        val widthFraction: Float,
        val intensity: Float = 0f,
        val isMaxGlow: Boolean = false,
        val midArgb: Int = endArgb,
    )

    data class SentimentSplit(
        val sellPercent: Int,
        val buyPercent: Int,
    )

    /**
     * Computes Pocket Option style split percentages: LEFT SELL % + RIGHT BUY % = 100%.
     */
    fun computeSplit(
        signal: SignalType,
        marketTrend: TrendDirection,
        htfTrend: TrendDirection,
        score: Int,
        lastClosedCandleBullish: Boolean? = null,
        hasData: Boolean = true,
    ): SentimentSplit {
        if (!hasData) return SentimentSplit(sellPercent = 50, buyPercent = 50)
        val rawScore = score.coerceIn(0, 100)
        val isBuy = resolveIsBuy(signal, marketTrend, htfTrend, lastClosedCandleBullish, hasData = true) ?: true
        return if (isBuy) {
            SentimentSplit(sellPercent = 100 - rawScore, buyPercent = rawScore)
        } else {
            SentimentSplit(sellPercent = rawScore, buyPercent = 100 - rawScore)
        }
    }

    /**
     * Resolves whether the bar represents BUY/UP (true = green) or SELL/DOWN (false = red).
     * Returns null only when no data/direction exists at all (e.g. before first scan).
     */
    fun resolveIsBuy(
        signal: SignalType,
        marketTrend: TrendDirection,
        htfTrend: TrendDirection,
        lastClosedCandleBullish: Boolean? = null,
        hasData: Boolean = true,
    ): Boolean? = when {
        signal == SignalType.BUY -> true
        signal == SignalType.SELL -> false
        marketTrend == TrendDirection.UP -> true
        marketTrend == TrendDirection.DOWN -> false
        htfTrend == TrendDirection.UP -> true
        htfTrend == TrendDirection.DOWN -> false
        lastClosedCandleBullish != null -> lastClosedCandleBullish
        hasData -> true
        else -> null
    }

    /**
     * Computes exact progressive gradient colors, slow-ramping lighting intensity, and width fraction.
     * - Low score: light/halka green or red, low lighting intensity (never full bright from start)
     * - Mid score: slowly increases in depth & lighting intensity as percent rises
     * - Above 80% (80-100%): fully deep green / fully deep red with full glow
     */
    fun compute(
        signal: SignalType,
        marketTrend: TrendDirection,
        htfTrend: TrendDirection,
        score: Int,
        lastClosedCandleBullish: Boolean? = null,
        hasData: Boolean = true,
    ): BarColors? {
        val isBuy = resolveIsBuy(signal, marketTrend, htfTrend, lastClosedCandleBullish, hasData)
            ?: return null
        val clamped = score.coerceIn(0, 100)
        val t = clamped / 100f
        val norm = (clamped / 80f).coerceIn(0f, 1f)
        val depthT = if (clamped >= 80) 1f else norm.pow(2.0f)
        val startT = if (clamped >= 80) 1f else norm.pow(2.6f)
        val intensity = if (clamped >= 80) 1f else (0.10f + 0.90f * norm.pow(2.2f))

        val light = if (isBuy) BUY_LIGHT_ARGB else SELL_LIGHT_ARGB
        val mid = if (isBuy) BUY_MID_ARGB else SELL_MID_ARGB
        val deep = if (isBuy) BUY_DEEP_ARGB else SELL_DEEP_ARGB
        val label = if (isBuy) {
            lerpArgb(BUY_LIGHT_ARGB, BUY_MID_ARGB, (depthT * 0.75f).coerceIn(0f, 1f))
        } else {
            lerpArgb(SELL_LIGHT_ARGB, SELL_MID_ARGB, (depthT * 0.75f).coerceIn(0f, 1f))
        }

        return BarColors(
            isBuy = isBuy,
            startArgb = lerpThreeStop(light, mid, deep, startT),
            endArgb = lerpThreeStop(light, mid, deep, depthT),
            labelArgb = label,
            widthFraction = t,
            intensity = intensity,
            isMaxGlow = clamped >= 80,
            midArgb = lerpArgb(light, mid, (depthT / 0.5f).coerceIn(0f, 1f)),
        )
    }

    private fun lerpThreeStop(light: Int, mid: Int, deep: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        return if (f <= 0.5f) {
            lerpArgb(light, mid, f / 0.5f)
        } else {
            lerpArgb(mid, deep, (f - 0.5f) / 0.5f)
        }
    }

    fun lerpArgb(start: Int, end: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val a = lerpChannel((start ushr 24) and 0xFF, (end ushr 24) and 0xFF, f)
        val r = lerpChannel((start ushr 16) and 0xFF, (end ushr 16) and 0xFF, f)
        val g = lerpChannel((start ushr 8) and 0xFF, (end ushr 8) and 0xFF, f)
        val b = lerpChannel(start and 0xFF, end and 0xFF, f)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun lerpChannel(start: Int, end: Int, f: Float): Int =
        (start + (end - start) * f).roundToInt().coerceIn(0, 255)
}
