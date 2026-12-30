package com.example.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class CandleBias(val label: String) {
    BULLISH("Bullish"),
    BEARISH("Bearish"),
    NEUTRAL("Neutral"),
}

enum class MomentumDirection(val label: String) {
    UP("Up"),
    DOWN("Down"),
    SIDEWAYS("Sideways"),
}

enum class TradeZone(val label: String) {
    BUY_ZONE("BUY ZONE"),
    SELL_ZONE("SELL ZONE"),
    NO_TRADE_ZONE("NO TRADE ZONE"),
}

enum class BreakoutType(val label: String) {
    NONE(""),
    UP("BREAKOUT UP"),
    DOWN("BREAKOUT DOWN"),
}

data class BuyerSellerPressure(
    val buyerPercent: Int,
    val sellerPercent: Int,
    val label: String,
    val dominant: CandleBias,
)

data class RunningCandleAnalysis(
    val candleIndex: Int,
    val candleType: String,
    val bias: CandleBias,
    val isDoji: Boolean,
    val strengthPercent: Int,
    val isStrong: Boolean,
    val isWeak: Boolean,
    val buyerSeller: BuyerSellerPressure,
    val breakout: BreakoutType,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
)

data class HistoricalCandleMarker(
    val index: Int,
    val label: String,
    val bias: CandleBias,
    val breakout: BreakoutType,
)

data class CandleAnalysis(
    val timeframe: Timeframe,
    val candleType: String,
    val bias: CandleBias,
    val strengthPercent: Int,
    val momentumDirection: MomentumDirection,
    val momentumPercent: Int,
    val momentumStrengthLabel: String,
    val zone: TradeZone,
    val support: Double?,
    val resistance: Double?,
    val ema21: Double?,
    val ema21DistanceAtr: Double?,
    val lastPrice: Double,
)

/**
 * Analyzes candle patterns, body-vs-wick strength, buyer/seller pressure, breakouts,
 * 3-candle momentum, and support/resistance + EMA21 zones for in-chart overlays.
 * Candle lists MUST be ordered oldest -> newest.
 */
object CandleAnalyzer {

    private data class PatternClassification(
        val candleType: String,
        val bias: CandleBias,
        val isDoji: Boolean,
        val strengthPercent: Int,
    )

    private fun classifyCandle(curr: Candle, prev: Candle?): PatternClassification {
        val body = abs(curr.close - curr.open)
        val range = (curr.high - curr.low).coerceAtLeast(0.0)
        val upperWick = (curr.high - max(curr.open, curr.close)).coerceAtLeast(0.0)
        val lowerWick = (minOf(curr.open, curr.close) - curr.low).coerceAtLeast(0.0)
        val bodyRatio = if (range > 0.0) (body / range).coerceIn(0.0, 1.0) else 0.0
        val strengthPercent = (bodyRatio * 100.0).roundToInt().coerceIn(0, 100)

        val isBullish = curr.close > curr.open
        val isBearish = curr.close < curr.open
        val bias = when {
            isBullish -> CandleBias.BULLISH
            isBearish -> CandleBias.BEARISH
            else -> CandleBias.NEUTRAL
        }

        val isBullishEngulfing = prev != null &&
            prev.close < prev.open &&
            isBullish &&
            curr.open <= prev.close &&
            curr.close >= prev.open &&
            body > abs(prev.close - prev.open)

        val isBearishEngulfing = prev != null &&
            prev.close > prev.open &&
            isBearish &&
            curr.open >= prev.close &&
            curr.close <= prev.open &&
            body > abs(prev.close - prev.open)

        val isDoji = range > 0.0 && bodyRatio <= 0.12
        val isPinBar = range > 0.0 && (
            (lowerWick >= body * 2.0 && lowerWick >= range * 0.55 && upperWick <= range * 0.25) ||
                (upperWick >= body * 2.0 && upperWick >= range * 0.55 && lowerWick <= range * 0.25)
            )
        val isLongWick = range > 0.0 && (
            upperWick >= range * 0.45 || lowerWick >= range * 0.45 || (upperWick + lowerWick) >= range * 0.65
            )
        val isBigBody = bodyRatio >= 0.65

        val candleType = when {
            isBullishEngulfing -> "Bullish Engulfing"
            isBearishEngulfing -> "Bearish Engulfing"
            isPinBar -> "Pin Bar"
            isDoji -> "Doji"
            isLongWick -> "Long Wick"
            isBigBody -> "Big Body"
            else -> "Small Body"
        }

        return PatternClassification(
            candleType = candleType,
            bias = bias,
            isDoji = isDoji,
            strengthPercent = strengthPercent,
        )
    }

    /**
     * Estimates buyer vs seller control (summing to 100%) using body direction/size,
     * close position within the candle range, and lower-vs-upper wick rejection.
     */
    fun computeBuyerSeller(candle: Candle): BuyerSellerPressure {
        val range = (candle.high - candle.low).coerceAtLeast(0.0)
        if (range <= 0.0) {
            return BuyerSellerPressure(
                buyerPercent = 50,
                sellerPercent = 50,
                label = "Both Equal",
                dominant = CandleBias.NEUTRAL,
            )
        }
        val body = abs(candle.close - candle.open)
        val upperWick = (candle.high - max(candle.open, candle.close)).coerceAtLeast(0.0)
        val lowerWick = (minOf(candle.open, candle.close) - candle.low).coerceAtLeast(0.0)

        val closePos = ((candle.close - candle.low) / range).coerceIn(0.0, 1.0)
        val bodyDirScore = when {
            candle.close > candle.open -> 0.5 + 0.5 * (body / range)
            candle.close < candle.open -> 0.5 - 0.5 * (body / range)
            else -> 0.5
        }
        val wickScore = 0.5 + 0.5 * ((lowerWick - upperWick) / range)

        val buyerPct = ((bodyDirScore * 0.40 + closePos * 0.35 + wickScore * 0.25) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
        val sellerPct = (100 - buyerPct).coerceIn(0, 100)

        return when {
            buyerPct >= 65 -> BuyerSellerPressure(
                buyerPercent = buyerPct,
                sellerPercent = sellerPct,
                label = "BUYER STRONG $buyerPct%",
                dominant = CandleBias.BULLISH,
            )
            sellerPct >= 65 -> BuyerSellerPressure(
                buyerPercent = buyerPct,
                sellerPercent = sellerPct,
                label = "SELLER STRONG $sellerPct%",
                dominant = CandleBias.BEARISH,
            )
            else -> BuyerSellerPressure(
                buyerPercent = buyerPct,
                sellerPercent = sellerPct,
                label = "Both Equal",
                dominant = CandleBias.NEUTRAL,
            )
        }
    }

    /**
     * Detects breakout at [index] against the prior [lookback] candles' high/low range
     * (excluding [index] itself).
     */
    fun detectBreakoutAt(
        candles: List<Candle>,
        index: Int,
        lookback: Int = 20,
        overrideCandle: Candle? = null,
    ): BreakoutType {
        if (index < 2 || index !in candles.indices) return BreakoutType.NONE
        val start = max(0, index - lookback)
        if (start >= index) return BreakoutType.NONE
        val priorSlice = candles.subList(start, index)
        val prevRes = priorSlice.maxOfOrNull { it.high } ?: return BreakoutType.NONE
        val prevSup = priorSlice.minOfOrNull { it.low } ?: return BreakoutType.NONE
        val curr = overrideCandle ?: candles[index]
        val prev = candles[index - 1]
        return when {
            curr.close > prevRes && prev.close <= prevRes -> BreakoutType.UP
            curr.close < prevSup && prev.close >= prevSup -> BreakoutType.DOWN
            else -> BreakoutType.NONE
        }
    }

    /**
     * Live analysis for the currently forming (last) candle, incorporating [livePriceOverride].
     */
    fun analyzeRunningCandle(
        candles: List<Candle>,
        livePriceOverride: Double? = null,
    ): RunningCandleAnalysis? {
        if (candles.isEmpty()) return null
        val idx = candles.lastIndex
        val raw = candles[idx]
        val live = livePriceOverride?.takeIf { it > 0.0 && !it.isNaN() && !it.isInfinite() }
        val effective = if (live != null) {
            raw.copy(
                close = live,
                high = max(raw.high, live),
                low = minOf(raw.low, live),
            )
        } else {
            raw
        }
        val prev = candles.getOrNull(idx - 1)
        val pattern = classifyCandle(effective, prev)
        val buyerSeller = computeBuyerSeller(effective)
        val breakout = detectBreakoutAt(candles, idx, lookback = 20, overrideCandle = effective)

        return RunningCandleAnalysis(
            candleIndex = idx,
            candleType = pattern.candleType,
            bias = pattern.bias,
            isDoji = pattern.isDoji,
            strengthPercent = pattern.strengthPercent,
            isStrong = pattern.strengthPercent >= 70 && !pattern.isDoji,
            isWeak = pattern.strengthPercent < 40,
            buyerSeller = buyerSeller,
            breakout = breakout,
            open = effective.open,
            high = effective.high,
            low = effective.low,
            close = effective.close,
        )
    }

    /**
     * Returns compact labels ONLY for major old candles (Engulfing, Pin Bar, Big Body, Breakout).
     * Small Body, Doji, and Long Wick are intentionally skipped to keep the chart clean.
     */
    fun findKeyCandleMarkers(
        candles: List<Candle>,
        startIdx: Int,
        endIdxExclusive: Int,
    ): List<HistoricalCandleMarker> {
        if (candles.isEmpty()) return emptyList()
        val from = startIdx.coerceIn(0, candles.size)
        val to = endIdxExclusive.coerceIn(from, candles.size)
        if (from >= to) return emptyList()

        val result = ArrayList<HistoricalCandleMarker>()
        for (i in from until to) {
            val curr = candles[i]
            val prev = candles.getOrNull(i - 1)
            val breakout = detectBreakoutAt(candles, i, lookback = 20)
            if (breakout != BreakoutType.NONE) {
                result.add(
                    HistoricalCandleMarker(
                        index = i,
                        label = if (breakout == BreakoutType.UP) "Breakout" else "Breakout",
                        bias = if (breakout == BreakoutType.UP) CandleBias.BULLISH else CandleBias.BEARISH,
                        breakout = breakout,
                    ),
                )
                continue
            }
            val pattern = classifyCandle(curr, prev)
            val compactLabel = when (pattern.candleType) {
                "Bullish Engulfing" -> "Bull Engulf"
                "Bearish Engulfing" -> "Bear Engulf"
                "Pin Bar" -> "Pin Bar"
                "Big Body" -> "Big Body"
                else -> null
            }
            if (compactLabel != null) {
                result.add(
                    HistoricalCandleMarker(
                        index = i,
                        label = compactLabel,
                        bias = pattern.bias,
                        breakout = BreakoutType.NONE,
                    ),
                )
            }
        }
        return result
    }

    fun analyze(
        timeframe: Timeframe,
        candles: List<Candle>,
        livePriceOverride: Double? = null,
    ): CandleAnalysis? {
        if (candles.size < 4) return null

        val lastIndex = candles.lastIndex
        val closedIndex = lastIndex - 1
        val prevIndex = closedIndex - 1
        if (prevIndex < 0 || closedIndex < 2) return null

        val curr = candles[closedIndex]
        val prev = candles[prevIndex]
        val pattern = classifyCandle(curr, prev)
        val isBullish = pattern.bias == CandleBias.BULLISH
        val isBearish = pattern.bias == CandleBias.BEARISH

        // Last 3 closed candles momentum (direction + strength)
        val lastThree = listOf(candles[closedIndex - 2], candles[closedIndex - 1], candles[closedIndex])
        val upCount = lastThree.count { it.close > it.open }
        val downCount = lastThree.count { it.close < it.open }
        val netMove = lastThree.last().close - lastThree.first().open
        val totalRange = lastThree.sumOf { (it.high - it.low).coerceAtLeast(0.0) }

        val momentumDirection = when {
            upCount == 3 || (upCount == 2 && netMove > 0.0) -> MomentumDirection.UP
            downCount == 3 || (downCount == 2 && netMove < 0.0) -> MomentumDirection.DOWN
            else -> MomentumDirection.SIDEWAYS
        }
        val dirFactor = when {
            upCount == 3 || downCount == 3 -> 1.0
            upCount == 2 || downCount == 2 -> 0.67
            else -> 0.33
        }
        val efficiency = if (totalRange > 0.0) (abs(netMove) / totalRange).coerceIn(0.0, 1.0) else 0.0
        val momentumPercent = ((dirFactor * 0.55 + efficiency * 0.45) * 100.0).roundToInt().coerceIn(0, 100)
        val momentumStrengthLabel = when {
            momentumPercent >= 75 -> "Strong"
            momentumPercent >= 45 -> "Medium"
            else -> "Weak"
        }

        // Support / Resistance & EMA21 zone detection
        val closes = candles.map { it.close }
        val ema21Series = SignalEngine.emaSeries(closes, 21)
        val atrSeries = SignalEngine.atrSeries(candles, 14)
        val ema21 = ema21Series.getOrNull(closedIndex)?.takeIf { !it.isNaN() }
        val atr14 = atrSeries.getOrNull(closedIndex)?.takeIf { !it.isNaN() && it > 0.0 }

        val refPrice = livePriceOverride?.takeIf { it > 0.0 && !it.isNaN() && !it.isInfinite() } ?: curr.close
        val ema21DistAtr = if (ema21 != null && atr14 != null && atr14 > 0.0) {
            (refPrice - ema21) / atr14
        } else null

        val lookbackStart = max(0, closedIndex - 19)
        val srSlice = candles.subList(lookbackStart, closedIndex + 1)
        val support = srSlice.minOfOrNull { it.low }
        val resistance = srSlice.maxOfOrNull { it.high }
        val srRange = if (support != null && resistance != null) (resistance - support).coerceAtLeast(0.0) else 0.0

        val nearSupport = support != null && srRange > 0.0 && ((refPrice - support) / srRange) <= 0.35
        val nearResistance = resistance != null && srRange > 0.0 && ((resistance - refPrice) / srRange) <= 0.35
        val nearEma21 = ema21DistAtr != null && abs(ema21DistAtr) <= 0.7
        val farAboveEma21 = ema21DistAtr != null && ema21DistAtr >= 0.6

        val zone = when {
            nearSupport && nearEma21 && isBullish -> TradeZone.BUY_ZONE
            nearResistance && farAboveEma21 && isBearish -> TradeZone.SELL_ZONE
            else -> TradeZone.NO_TRADE_ZONE
        }

        return CandleAnalysis(
            timeframe = timeframe,
            candleType = pattern.candleType,
            bias = pattern.bias,
            strengthPercent = pattern.strengthPercent,
            momentumDirection = momentumDirection,
            momentumPercent = momentumPercent,
            momentumStrengthLabel = momentumStrengthLabel,
            zone = zone,
            support = support,
            resistance = resistance,
            ema21 = ema21,
            ema21DistanceAtr = ema21DistAtr,
            lastPrice = refPrice,
        )
    }
}
