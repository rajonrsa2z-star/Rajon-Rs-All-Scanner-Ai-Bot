package com.example.data

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Computes technical indicators and applies the Anti-Chase signal engine.
 * All candle lists MUST be ordered oldest -> newest before calling.
 */
object SignalEngine {

    fun emaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty() || period <= 0) return emptyList()
        val k = 2.0 / (period + 1.0)
        val result = MutableList(values.size) { Double.NaN }
        if (values.size < period) {
            // Fallback smooth EMA from index 0 if fewer bars are available
            var prev = values.first()
            result[0] = prev
            for (i in 1 until values.size) {
                prev = values[i] * k + prev * (1.0 - k)
                result[i] = prev
            }
            return result
        }
        var sma = 0.0
        for (i in 0 until period) sma += values[i]
        sma /= period
        result[period - 1] = sma
        var prev = sma
        for (i in period until values.size) {
            prev = values[i] * k + prev * (1.0 - k)
            result[i] = prev
        }
        return result
    }

    fun rsiSeries(closes: List<Double>, period: Int = 14): List<Double> {
        val result = MutableList(closes.size) { Double.NaN }
        if (closes.size <= period) return result

        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0) gainSum += diff else lossSum += -diff
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        result[period] = calcRsi(avgGain, avgLoss)

        for (i in period + 1 until closes.size) {
            val diff = closes[i] - closes[i - 1]
            val gain = if (diff > 0) diff else 0.0
            val loss = if (diff < 0) -diff else 0.0
            avgGain = ((avgGain * (period - 1)) + gain) / period
            avgLoss = ((avgLoss * (period - 1)) + loss) / period
            result[i] = calcRsi(avgGain, avgLoss)
        }
        return result
    }

    private fun calcRsi(avgGain: Double, avgLoss: Double): Double {
        if (avgLoss == 0.0) return if (avgGain == 0.0) 50.0 else 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    fun atrSeries(candles: List<Candle>, period: Int = 14): List<Double> {
        val result = MutableList(candles.size) { Double.NaN }
        if (candles.size <= period) return result

        val tr = DoubleArray(candles.size)
        tr[0] = candles[0].high - candles[0].low
        for (i in 1 until candles.size) {
            val highLow = candles[i].high - candles[i].low
            val highClose = abs(candles[i].high - candles[i - 1].close)
            val lowClose = abs(candles[i].low - candles[i - 1].close)
            tr[i] = max(highLow, max(highClose, lowClose))
        }

        var sum = 0.0
        for (i in 1..period) sum += tr[i]
        var atr = sum / period
        result[period] = atr

        for (i in period + 1 until candles.size) {
            atr = ((atr * (period - 1)) + tr[i]) / period
            result[i] = atr
        }
        return result
    }

    data class MacdFullSeries(
        val macdLine: List<Double>,
        val signalLine: List<Double>,
        val histogram: List<Double>,
    )

    fun macdFullSeries(
        closes: List<Double>,
        fast: Int = 12,
        slow: Int = 26,
        signalPeriod: Int = 9,
    ): MacdFullSeries {
        val empty = List(closes.size) { Double.NaN }
        if (closes.size < slow + 2) return MacdFullSeries(empty, empty, empty)
        val emaFast = emaSeries(closes, fast)
        val emaSlow = emaSeries(closes, slow)
        val macdLine = MutableList(closes.size) { Double.NaN }
        val validMacdValues = mutableListOf<Double>()
        val validIndices = mutableListOf<Int>()

        for (i in closes.indices) {
            val f = emaFast[i]
            val s = emaSlow[i]
            if (!f.isNaN() && !s.isNaN()) {
                val m = f - s
                macdLine[i] = m
                validMacdValues.add(m)
                validIndices.add(i)
            }
        }
        if (validMacdValues.size < signalPeriod) {
            return MacdFullSeries(macdLine, empty, empty)
        }
        val sigCompact = emaSeries(validMacdValues, signalPeriod)
        val signalLine = MutableList(closes.size) { Double.NaN }
        val hist = MutableList(closes.size) { Double.NaN }
        for (k in validIndices.indices) {
            val sig = sigCompact[k]
            if (!sig.isNaN()) {
                val idx = validIndices[k]
                signalLine[idx] = sig
                hist[idx] = validMacdValues[k] - sig
            }
        }
        return MacdFullSeries(macdLine, signalLine, hist)
    }

    fun macdHistogramSeries(
        closes: List<Double>,
        fast: Int = 12,
        slow: Int = 26,
        signalPeriod: Int = 9,
    ): List<Double> = macdFullSeries(closes, fast, slow, signalPeriod).histogram

    fun resolveTrend(dxySnapshot: MarketSnapshot?): TrendDirection? {
        if (dxySnapshot == null || !dxySnapshot.hasData) return null
        return when {
            dxySnapshot.signal == SignalType.BUY -> TrendDirection.UP
            dxySnapshot.signal == SignalType.SELL -> TrendDirection.DOWN
            dxySnapshot.marketTrend != TrendDirection.FLAT -> dxySnapshot.marketTrend
            dxySnapshot.htfTrend != TrendDirection.FLAT -> dxySnapshot.htfTrend
            else -> TrendDirection.FLAT
        }
    }

    fun resolveHtfTrend(snapshot: MarketSnapshot?): TrendDirection? {
        if (snapshot == null || !snapshot.hasData) return null
        return snapshot.htfTrend.takeIf { it != TrendDirection.FLAT }
    }

    fun signalLevelLabel(score: Int, signal: SignalType): String = when {
        signal == SignalType.WAIT || score < 70 -> "WAIT"
        score >= 85 -> "High"
        score >= 80 -> "Strong"
        else -> "Medium"
    }

    /**
     * Checks direction of the last 3 closed candles (indices lastIndex-3..lastIndex-1).
     * Returns UP if all 3 are bullish, DOWN if all 3 are bearish, or null if mixed/insufficient data.
     */
    fun resolveLastThreeClosedDirection(candles: List<Candle>?): TrendDirection? {
        if (candles == null || candles.size < 4) return null
        val closedIndex = candles.lastIndex - 1
        if (closedIndex < 2) return null
        val allUp = (closedIndex - 2..closedIndex).all { candles[it].close > candles[it].open }
        if (allUp) return TrendDirection.UP
        val allDown = (closedIndex - 2..closedIndex).all { candles[it].close < candles[it].open }
        if (allDown) return TrendDirection.DOWN
        return null
    }

    fun evaluate(
        symbol: String,
        timeframe: Timeframe,
        ltfCandles: List<Candle>,
        htfCandles: List<Candle>,
        fetchedAtMillis: Long = System.currentTimeMillis(),
        dxyTrend: TrendDirection? = null,
        livePriceOverride: Double? = null,
        us100Trend: TrendDirection? = null,
        m1MomentumDirection: TrendDirection? = null,
    ): MarketSnapshot {
        val htf = timeframe.higherTimeframe()
        if (ltfCandles.size < 35) {
            return MarketSnapshot(
                symbol = symbol,
                timeframe = timeframe,
                higherTimeframe = htf,
                lastUpdatedMillis = fetchedAtMillis,
                reason = "Not enough candles (${ltfCandles.size})",
                statusNote = "Insufficient candle history",
                hasData = false,
            )
        }

        val closes = ltfCandles.map { it.close }
        val lastIndex = ltfCandles.lastIndex
        // Treat the last returned candle as live candle and previous candle as last closed candle
        val closedIndex = if (ltfCandles.size >= 2) lastIndex - 1 else lastIndex
        val prevClosedIndex = if (closedIndex >= 1) closedIndex - 1 else closedIndex

        val price = livePriceOverride?.takeIf { it > 0.0 && !it.isNaN() && !it.isInfinite() }
            ?: ltfCandles[lastIndex].close
        val lastClosedCandle = ltfCandles[closedIndex]
        val isBullishCandle = lastClosedCandle.close > lastClosedCandle.open
        val isBearishCandle = lastClosedCandle.close < lastClosedCandle.open

        val ema9Series = emaSeries(closes, 9)
        val ema21Series = emaSeries(closes, 21)
        val ema200Series = if (closes.size >= 200) emaSeries(closes, 200) else List(closes.size) { Double.NaN }
        val rsiS = rsiSeries(closes, 14)
        val atrS = atrSeries(ltfCandles, 14)
        val macdFull = macdFullSeries(closes)
        val macdHistS = macdFull.histogram

        val chartStart = max(0, ltfCandles.size - 210)
        val chartData = ChartSeriesData(
            candles = ltfCandles.subList(chartStart, ltfCandles.size),
            ema9 = ema9Series.subList(chartStart, ema9Series.size),
            ema21 = ema21Series.subList(chartStart, ema21Series.size),
            ema200 = ema200Series.subList(chartStart, ema200Series.size),
            rsi = rsiS.subList(chartStart, rsiS.size),
            macdLine = macdFull.macdLine.subList(chartStart, macdFull.macdLine.size),
            macdSignal = macdFull.signalLine.subList(chartStart, macdFull.signalLine.size),
            macdHist = macdHistS.subList(chartStart, macdHistS.size),
        )

        val ema9 = ema9Series[lastIndex].takeIf { !it.isNaN() }
        val ema21 = ema21Series[lastIndex].takeIf { !it.isNaN() }
        val ema200 = if (closes.size >= 200) ema200Series[lastIndex].takeIf { !it.isNaN() } else null
        val atr14 = atrS[lastIndex].takeIf { !it.isNaN() && it > 0.0 }

        val rsiNow = rsiS[closedIndex].takeIf { !it.isNaN() } ?: rsiS[lastIndex].takeIf { !it.isNaN() }
        val rsiPrev = rsiS[prevClosedIndex].takeIf { !it.isNaN() }
        val rsiRising = if (rsiNow != null && rsiPrev != null) rsiNow > rsiPrev else null
        val rsiFalling = if (rsiNow != null && rsiPrev != null) rsiNow < rsiPrev else null

        val macdNow = macdHistS[closedIndex].takeIf { !it.isNaN() } ?: macdHistS[lastIndex].takeIf { !it.isNaN() }
        val macdPrev = macdHistS[prevClosedIndex].takeIf { !it.isNaN() }
        val macdTurningUp = if (macdNow != null && macdPrev != null) macdNow > macdPrev else null
        val macdTurningDown = if (macdNow != null && macdPrev != null) macdNow < macdPrev else null

        // Volume vs 20-bar average (excluding current forming bar)
        val volSlice = ltfCandles.subList(max(0, closedIndex - 19), closedIndex + 1).map { it.volume }
        val hasVolume = volSlice.any { it > 0.0 }
        val currentVol = if (hasVolume) lastClosedCandle.volume else null
        val avgVol = if (hasVolume) volSlice.average() else null

        // Higher timeframe EMA50 trend
        val htfCloses = htfCandles.map { it.close }
        val htfPrice = htfCloses.lastOrNull()
        val ema50Htf = if (htfCloses.size >= 50) {
            emaSeries(htfCloses, 50).lastOrNull()?.takeIf { !it.isNaN() }
        } else if (htfCloses.size >= 20) {
            emaSeries(htfCloses, htfCloses.size).lastOrNull()?.takeIf { !it.isNaN() }
        } else null

        val htfAboveEma50 = htfPrice != null && ema50Htf != null && htfPrice > ema50Htf
        val htfBelowEma50 = htfPrice != null && ema50Htf != null && htfPrice < ema50Htf
        val htfTrend = when {
            htfAboveEma50 -> TrendDirection.UP
            htfBelowEma50 -> TrendDirection.DOWN
            else -> TrendDirection.FLAT
        }

        val marketTrend = when {
            ema9 != null && ema21 != null && ema9 > ema21 && price >= ema21 -> TrendDirection.UP
            ema9 != null && ema21 != null && ema9 < ema21 && price <= ema21 -> TrendDirection.DOWN
            htfTrend != TrendDirection.FLAT -> htfTrend
            else -> TrendDirection.FLAT
        }

        val distance = if (ema21 != null) price - ema21 else null
        val distanceAtr = if (distance != null && atr14 != null && atr14 > 0.0) distance / atr14 else null
        val absDistanceAtr = distanceAtr?.let { abs(it) }

        val overextendedUp = distanceAtr != null && distanceAtr > 1.0
        val overextendedDown = distanceAtr != null && distanceAtr < -1.0
        val nearEma21 = absDistanceAtr != null && absDistanceAtr <= 0.7

        val rsiOverbought = rsiNow != null && rsiNow >= 75.0
        val rsiOversold = rsiNow != null && rsiNow <= 25.0
        val rsiBuyZone = rsiNow != null && rsiNow in 45.0..65.0 && rsiRising == true
        val rsiSellZone = rsiNow != null && rsiNow in 35.0..55.0 && rsiFalling == true

        val hasThreeClosed = closedIndex >= 2
        val last3ClosedDown = hasThreeClosed && (closedIndex - 2..closedIndex).all { idx ->
            ltfCandles[idx].close < ltfCandles[idx].open
        }
        val last3ClosedUp = hasThreeClosed && (closedIndex - 2..closedIndex).all { idx ->
            ltfCandles[idx].close > ltfCandles[idx].open
        }

        val buyHtfPass = htfAboveEma50
        val buyNearPass = nearEma21 && !overextendedUp
        val buyRsiPass = rsiBuyZone && !rsiOverbought
        val buyMacdPass = macdTurningUp == true
        val buyCandlePass = isBullishCandle

        val sellHtfPass = htfBelowEma50
        val sellNearPass = nearEma21 && !overextendedDown
        val sellRsiPass = rsiSellZone && !rsiOversold
        val sellMacdPass = macdTurningDown == true
        val sellCandlePass = isBearishCandle

        val buyAllPass = !overextendedUp && !rsiOverbought &&
            buyHtfPass && buyNearPass && buyRsiPass && buyMacdPass && buyCandlePass
        val sellAllPass = !overextendedDown && !rsiOversold &&
            sellHtfPass && sellNearPass && sellRsiPass && sellMacdPass && sellCandlePass

        val canonicalSym = SymbolCatalog.canonical(symbol)
        val isGoldSymbol = canonicalSym == SymbolCatalog.PINNED_GOLD
        val isBtcSymbol = canonicalSym == SymbolCatalog.THIRD_BTC

        // Soft adjustments (never hard-block when macro data is missing or FLAT)
        val buyMomentumPenalty = if (htfAboveEma50 && last3ClosedDown && rsiFalling == true) -15 else 0
        val sellMomentumPenalty = if (htfBelowEma50 && last3ClosedUp && rsiRising == true) -15 else 0

        val ema200BuyPenalty = if (ema200 != null && price < ema200) -10 else 0
        val ema200SellPenalty = if (ema200 != null && price > ema200) -10 else 0

        val dxyBuyAdj = if (isGoldSymbol || isBtcSymbol) {
            when (dxyTrend) {
                TrendDirection.DOWN -> 10
                TrendDirection.UP -> -10
                else -> 0
            }
        } else 0
        val dxySellAdj = if (isGoldSymbol || isBtcSymbol) {
            when (dxyTrend) {
                TrendDirection.UP -> 10
                TrendDirection.DOWN -> -10
                else -> 0
            }
        } else 0

        val us100BuyAdj = if (isBtcSymbol) {
            when (us100Trend) {
                TrendDirection.UP -> 10
                TrendDirection.DOWN -> -10
                else -> 0
            }
        } else 0
        val us100SellAdj = if (isBtcSymbol) {
            when (us100Trend) {
                TrendDirection.DOWN -> 10
                TrendDirection.UP -> -10
                else -> 0
            }
        } else 0

        // 1m last-3-closed-candles confirmation for 5m signals: aligned +10, opposite -15
        val m1BuyAdj = if (timeframe == Timeframe.M5) {
            when (m1MomentumDirection) {
                TrendDirection.UP -> 10
                TrendDirection.DOWN -> -15
                else -> 0
            }
        } else 0
        val m1SellAdj = if (timeframe == Timeframe.M5) {
            when (m1MomentumDirection) {
                TrendDirection.DOWN -> 10
                TrendDirection.UP -> -15
                else -> 0
            }
        } else 0

        // Compute 0-100 strength score based on passed conditions + quality bonuses + adjustments
        val rawBuyScore = computeScore(
            htfPass = buyHtfPass,
            nearPass = buyNearPass,
            rsiPass = buyRsiPass,
            macdPass = buyMacdPass,
            candlePass = buyCandlePass,
            absDistAtr = absDistanceAtr,
            rsi = rsiNow,
            targetRsi = 54.0,
            macdDelta = if (macdNow != null && macdPrev != null) macdNow - macdPrev else 0.0,
            atr = atr14,
            candleBodyRatio = candleBodyRatio(lastClosedCandle),
            blocked = overextendedUp || rsiOverbought,
        )
        val rawSellScore = computeScore(
            htfPass = sellHtfPass,
            nearPass = sellNearPass,
            rsiPass = sellRsiPass,
            macdPass = sellMacdPass,
            candlePass = sellCandlePass,
            absDistAtr = absDistanceAtr,
            rsi = rsiNow,
            targetRsi = 46.0,
            macdDelta = if (macdNow != null && macdPrev != null) macdPrev - macdNow else 0.0,
            atr = atr14,
            candleBodyRatio = candleBodyRatio(lastClosedCandle),
            blocked = overextendedDown || rsiOversold,
        )

        val buyTotalAdj = buyMomentumPenalty + ema200BuyPenalty + dxyBuyAdj + us100BuyAdj + m1BuyAdj
        val sellTotalAdj = sellMomentumPenalty + ema200SellPenalty + dxySellAdj + us100SellAdj + m1SellAdj

        val buyScore = if (overextendedUp || rsiOverbought) {
            rawBuyScore
        } else {
            (rawBuyScore + buyTotalAdj).coerceIn(0, 100)
        }
        val sellScore = if (overextendedDown || rsiOversold) {
            rawSellScore
        } else {
            (rawSellScore + sellTotalAdj).coerceIn(0, 100)
        }

        val buyTriggered = buyAllPass && buyScore >= 70
        val sellTriggered = sellAllPass && sellScore >= 70

        val distAtrLabel = distanceAtr?.let { String.format(Locale.US, "%+.2fx ATR", it) } ?: "--"
        val rsiLabel = rsiNow?.let { String.format(Locale.US, "%.1f", it) } ?: "--"

        val buyAdjNotes = buildList {
            if (m1BuyAdj > 0) add("1m Momentum +10")
            if (m1BuyAdj < 0) add("1m Momentum -15")
            if (dxyBuyAdj > 0) add("DXY HTF DOWN +10")
            if (dxyBuyAdj < 0) add("DXY HTF UP -10")
            if (us100BuyAdj > 0) add("US100 HTF UP +10")
            if (us100BuyAdj < 0) add("US100 HTF DOWN -10")
            if (ema200BuyPenalty < 0) add("EMA200 -10")
            if (buyMomentumPenalty < 0) add("Momentum -15")
        }
        val sellAdjNotes = buildList {
            if (m1SellAdj > 0) add("1m Momentum +10")
            if (m1SellAdj < 0) add("1m Momentum -15")
            if (dxySellAdj > 0) add("DXY HTF UP +10")
            if (dxySellAdj < 0) add("DXY HTF DOWN -10")
            if (us100SellAdj > 0) add("US100 HTF DOWN +10")
            if (us100SellAdj < 0) add("US100 HTF UP -10")
            if (ema200SellPenalty < 0) add("EMA200 -10")
            if (sellMomentumPenalty < 0) add("Momentum -15")
        }

        // Determine signal & tier label (<70 WAIT, 70-79 Medium, 80-84 Strong, 85+ High)
        val (signal, reason) = when {
            overextendedUp -> SignalType.WAIT to "Overextended up, wait pullback"
            overextendedDown -> SignalType.WAIT to "Overextended down, wait pullback"
            buyTriggered -> {
                val tier = signalLevelLabel(buyScore, SignalType.BUY)
                val suffix = if (buyAdjNotes.isNotEmpty()) buyAdjNotes.joinToString(", ") else "All 5 BUY conditions aligned"
                SignalType.BUY to "$tier BUY ($buyScore%) • $suffix"
            }
            sellTriggered -> {
                val tier = signalLevelLabel(sellScore, SignalType.SELL)
                val suffix = if (sellAdjNotes.isNotEmpty()) sellAdjNotes.joinToString(", ") else "All 5 SELL conditions aligned"
                SignalType.SELL to "$tier SELL ($sellScore%) • $suffix"
            }
            rsiOverbought -> SignalType.WAIT to "RSI $rsiLabel at/above 75, never BUY"
            rsiOversold -> SignalType.WAIT to "RSI $rsiLabel at/below 25, never SELL"
            buyAllPass && !buyTriggered -> {
                val note = if (buyAdjNotes.isNotEmpty()) " (${buyAdjNotes.joinToString(", ")})" else ""
                SignalType.WAIT to "Score $buyScore% below 70%$note"
            }
            sellAllPass && !sellTriggered -> {
                val note = if (sellAdjNotes.isNotEmpty()) " (${sellAdjNotes.joinToString(", ")})" else ""
                SignalType.WAIT to "Score $sellScore% below 70%$note"
            }
            htfAboveEma50 -> {
                val missing = buildList {
                    if (!buyNearPass) add("price $distAtrLabel from EMA21")
                    if (!buyRsiPass) {
                        when {
                            rsiNow == null -> add("RSI unavailable")
                            rsiNow < 45.0 -> add("RSI $rsiLabel below 45")
                            rsiNow > 65.0 -> add("RSI $rsiLabel above 65")
                            rsiRising != true -> add("RSI not rising")
                        }
                    }
                    if (!buyMacdPass) add("MACD hist not turning up")
                    if (!buyCandlePass) add("last candle not bullish")
                }
                SignalType.WAIT to "HTF UP • Wait: ${missing.firstOrNull() ?: "setup incomplete"}"
            }
            htfBelowEma50 -> {
                val missing = buildList {
                    if (!sellNearPass) add("price $distAtrLabel from EMA21")
                    if (!sellRsiPass) {
                        when {
                            rsiNow == null -> add("RSI unavailable")
                            rsiNow > 55.0 -> add("RSI $rsiLabel above 55")
                            rsiNow < 35.0 -> add("RSI $rsiLabel below 35")
                            rsiFalling != true -> add("RSI not falling")
                        }
                    }
                    if (!sellMacdPass) add("MACD hist not turning down")
                    if (!sellCandlePass) add("last candle not bearish")
                }
                SignalType.WAIT to "HTF DOWN • Wait: ${missing.firstOrNull() ?: "setup incomplete"}"
            }
            else -> SignalType.WAIT to "HTF EMA50 data unavailable, waiting"
        }

        val finalScore = when (signal) {
            SignalType.BUY -> buyScore.coerceIn(70, 100)
            SignalType.SELL -> sellScore.coerceIn(70, 100)
            SignalType.WAIT -> when {
                overextendedUp || overextendedDown -> 15
                htfAboveEma50 -> buyScore.coerceIn(0, 69)
                htfBelowEma50 -> sellScore.coerceIn(0, 69)
                else -> max(buyScore, sellScore).coerceIn(0, 50)
            }
        }

        // SL = 1.0 x ATR, TP = 1.5 x ATR (WAIT shows TP/SL as --)
        val tp: Double?
        val sl: Double?
        if (signal == SignalType.BUY && atr14 != null) {
            sl = price - 1.0 * atr14
            tp = price + 1.5 * atr14
        } else if (signal == SignalType.SELL && atr14 != null) {
            sl = price + 1.0 * atr14
            tp = price - 1.5 * atr14
        } else {
            sl = null
            tp = null
        }

        val activeDir = if (htfBelowEma50 && !htfAboveEma50) "SELL" else "BUY"
        val conditions = buildList {
            add(
                ConditionCheck(
                    name = "Anti-Chase Guard (1.0x ATR)",
                    detail = when {
                        overextendedUp -> "Overextended UP ($distAtrLabel > +1.0x)"
                        overextendedDown -> "Overextended DOWN ($distAtrLabel < -1.0x)"
                        else -> "Safe range ($distAtrLabel)"
                    },
                    passed = !overextendedUp && !overextendedDown,
                    direction = "GUARD",
                )
            )
            add(
                ConditionCheck(
                    name = "RSI Extreme Guard (25–75)",
                    detail = when {
                        rsiOverbought -> "RSI $rsiLabel >= 75 (no BUY)"
                        rsiOversold -> "RSI $rsiLabel <= 25 (no SELL)"
                        else -> "RSI $rsiLabel inside 25–75"
                    },
                    passed = !rsiOverbought && !rsiOversold,
                    direction = "GUARD",
                )
            )
            if (activeDir == "BUY") {
                add(
                    ConditionCheck(
                        name = "HTF ${htf.label} > EMA50",
                        detail = "HTF ${formatPrice(htfPrice, symbol)} vs ${formatPrice(ema50Htf, symbol)}",
                        passed = buyHtfPass,
                        direction = "BUY",
                    )
                )
                add(
                    ConditionCheck(
                        name = "Near EMA21 (<=0.7x ATR)",
                        detail = "Distance: $distAtrLabel",
                        passed = buyNearPass,
                        direction = "BUY",
                    )
                )
                add(
                    ConditionCheck(
                        name = "RSI 45–65 & Rising",
                        detail = "RSI $rsiLabel (${if (rsiRising == true) "rising" else "not rising"})",
                        passed = buyRsiPass,
                        direction = "BUY",
                    )
                )
                add(
                    ConditionCheck(
                        name = "MACD Hist Turning Up",
                        detail = "${formatIndicator(macdNow, 5)} (${if (macdTurningUp == true) "up" else "down/flat"})",
                        passed = buyMacdPass,
                        direction = "BUY",
                    )
                )
                add(
                    ConditionCheck(
                        name = "Last Closed Candle Bullish",
                        detail = if (isBullishCandle) "Bullish close > open" else "Bearish / doji candle",
                        passed = buyCandlePass,
                        direction = "BUY",
                    )
                )
                add(
                    ConditionCheck(
                        name = "3-Candle Momentum Check",
                        detail = if (buyMomentumPenalty < 0) "3 red candles + RSI falling (-15)" else "No counter-momentum",
                        passed = buyMomentumPenalty == 0,
                        direction = "BUY",
                    )
                )
                if (timeframe == Timeframe.M5) {
                    add(
                        ConditionCheck(
                            name = "1m Momentum (Last 3 Candles)",
                            detail = when (m1MomentumDirection) {
                                TrendDirection.UP -> "1m 3 green candles (+10)"
                                TrendDirection.DOWN -> "1m 3 red candles (-15)"
                                else -> "Mixed / unavailable (skipped)"
                            },
                            passed = m1BuyAdj >= 0,
                            direction = "BUY",
                        )
                    )
                }
                add(
                    ConditionCheck(
                        name = "EMA200 Soft Bias",
                        detail = when {
                            ema200 == null -> "Unavailable (skipped)"
                            price >= ema200 -> "Price above EMA200 (0)"
                            else -> "Price below EMA200 (-10)"
                        },
                        passed = ema200BuyPenalty == 0,
                        direction = "BUY",
                    )
                )
                if (isGoldSymbol || isBtcSymbol) {
                    add(
                        ConditionCheck(
                            name = "DXY HTF Adjustment",
                            detail = when (dxyTrend) {
                                TrendDirection.DOWN -> "DXY HTF DOWN (+10)"
                                TrendDirection.UP -> "DXY HTF UP (-10)"
                                else -> "Unavailable / FLAT (skipped)"
                            },
                            passed = dxyBuyAdj >= 0,
                            direction = "BUY",
                        )
                    )
                }
                if (isBtcSymbol) {
                    add(
                        ConditionCheck(
                            name = "US100 HTF Adjustment",
                            detail = when (us100Trend) {
                                TrendDirection.UP -> "US100 HTF UP (+10)"
                                TrendDirection.DOWN -> "US100 HTF DOWN (-10)"
                                else -> "Unavailable / FLAT (skipped)"
                            },
                            passed = us100BuyAdj >= 0,
                            direction = "BUY",
                        )
                    )
                }
            } else {
                add(
                    ConditionCheck(
                        name = "HTF ${htf.label} < EMA50",
                        detail = "HTF ${formatPrice(htfPrice, symbol)} vs ${formatPrice(ema50Htf, symbol)}",
                        passed = sellHtfPass,
                        direction = "SELL",
                    )
                )
                add(
                    ConditionCheck(
                        name = "Near EMA21 (<=0.7x ATR)",
                        detail = "Distance: $distAtrLabel",
                        passed = sellNearPass,
                        direction = "SELL",
                    )
                )
                add(
                    ConditionCheck(
                        name = "RSI 35–55 & Falling",
                        detail = "RSI $rsiLabel (${if (rsiFalling == true) "falling" else "not falling"})",
                        passed = sellRsiPass,
                        direction = "SELL",
                    )
                )
                add(
                    ConditionCheck(
                        name = "MACD Hist Turning Down",
                        detail = "${formatIndicator(macdNow, 5)} (${if (macdTurningDown == true) "down" else "up/flat"})",
                        passed = sellMacdPass,
                        direction = "SELL",
                    )
                )
                add(
                    ConditionCheck(
                        name = "Last Closed Candle Bearish",
                        detail = if (isBearishCandle) "Bearish close < open" else "Bullish / doji candle",
                        passed = sellCandlePass,
                        direction = "SELL",
                    )
                )
                add(
                    ConditionCheck(
                        name = "3-Candle Momentum Check",
                        detail = if (sellMomentumPenalty < 0) "3 green candles + RSI rising (-15)" else "No counter-momentum",
                        passed = sellMomentumPenalty == 0,
                        direction = "SELL",
                    )
                )
                if (timeframe == Timeframe.M5) {
                    add(
                        ConditionCheck(
                            name = "1m Momentum (Last 3 Candles)",
                            detail = when (m1MomentumDirection) {
                                TrendDirection.DOWN -> "1m 3 red candles (+10)"
                                TrendDirection.UP -> "1m 3 green candles (-15)"
                                else -> "Mixed / unavailable (skipped)"
                            },
                            passed = m1SellAdj >= 0,
                            direction = "SELL",
                        )
                    )
                }
                add(
                    ConditionCheck(
                        name = "EMA200 Soft Bias",
                        detail = when {
                            ema200 == null -> "Unavailable (skipped)"
                            price <= ema200 -> "Price below EMA200 (0)"
                            else -> "Price above EMA200 (-10)"
                        },
                        passed = ema200SellPenalty == 0,
                        direction = "SELL",
                    )
                )
                if (isGoldSymbol || isBtcSymbol) {
                    add(
                        ConditionCheck(
                            name = "DXY HTF Adjustment",
                            detail = when (dxyTrend) {
                                TrendDirection.UP -> "DXY HTF UP (+10)"
                                TrendDirection.DOWN -> "DXY HTF DOWN (-10)"
                                else -> "Unavailable / FLAT (skipped)"
                            },
                            passed = dxySellAdj >= 0,
                            direction = "SELL",
                        )
                    )
                }
                if (isBtcSymbol) {
                    add(
                        ConditionCheck(
                            name = "US100 HTF Adjustment",
                            detail = when (us100Trend) {
                                TrendDirection.DOWN -> "US100 HTF DOWN (+10)"
                                TrendDirection.UP -> "US100 HTF UP (-10)"
                                else -> "Unavailable / FLAT (skipped)"
                            },
                            passed = us100SellAdj >= 0,
                            direction = "SELL",
                        )
                    )
                }
            }
        }

        return MarketSnapshot(
            symbol = symbol,
            timeframe = timeframe,
            price = price,
            signal = signal,
            score = finalScore,
            reason = reason,
            rsi = rsiNow,
            rsiRising = rsiRising,
            macdHistogram = macdNow,
            macdTurningUp = macdTurningUp,
            ema9 = ema9,
            ema21 = ema21,
            ema50Htf = ema50Htf,
            ema200 = ema200,
            atr14 = atr14,
            volume = currentVol,
            avgVolume = avgVol,
            marketTrend = marketTrend,
            higherTimeframe = htf,
            htfPrice = htfPrice,
            htfTrend = htfTrend,
            distanceFromEma21 = distance,
            distanceFromEma21Atr = distanceAtr,
            lastClosedCandleBullish = isBullishCandle,
            entry = price,
            tp = tp,
            sl = sl,
            conditions = conditions,
            chartData = chartData,
            lastUpdatedMillis = fetchedAtMillis,
            statusNote = if (closes.size < 200) "EMA200 needs 200 bars (${closes.size} loaded)" else null,
            isScanning = false,
            isRateLimited = false,
            hasData = true,
        )
    }

    private fun candleBodyRatio(candle: Candle): Double {
        val range = candle.high - candle.low
        if (range <= 0.0) return 0.0
        return (abs(candle.close - candle.open) / range).coerceIn(0.0, 1.0)
    }

    private fun computeScore(
        htfPass: Boolean,
        nearPass: Boolean,
        rsiPass: Boolean,
        macdPass: Boolean,
        candlePass: Boolean,
        absDistAtr: Double?,
        rsi: Double?,
        targetRsi: Double,
        macdDelta: Double,
        atr: Double?,
        candleBodyRatio: Double,
        blocked: Boolean,
    ): Int {
        var score = 0.0
        // Base points: 14 per passed condition (max 70)
        if (htfPass) score += 16.0
        if (nearPass) score += 16.0
        if (rsiPass) score += 14.0
        if (macdPass) score += 12.0
        if (candlePass) score += 12.0

        // Strength quality bonuses (max 30)
        if (nearPass && absDistAtr != null) {
            score += ((0.7 - absDistAtr).coerceIn(0.0, 0.7) / 0.7) * 10.0
        }
        if (rsiPass && rsi != null) {
            val closeness = (1.0 - (abs(rsi - targetRsi) / 12.0)).coerceIn(0.0, 1.0)
            score += closeness * 8.0
        }
        if (macdPass && atr != null && atr > 0.0 && macdDelta > 0.0) {
            score += (macdDelta / (atr * 0.08)).coerceIn(0.0, 1.0) * 6.0
        }
        if (candlePass) {
            score += candleBodyRatio * 6.0
        }
        if (blocked) {
            score = score.coerceAtMost(20.0)
        }
        return score.roundToInt().coerceIn(0, 100)
    }
}
