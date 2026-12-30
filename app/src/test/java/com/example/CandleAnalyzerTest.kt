package com.example

import com.example.data.BreakoutType
import com.example.data.Candle
import com.example.data.CandleAnalyzer
import com.example.data.CandleBias
import com.example.data.MomentumDirection
import com.example.data.Timeframe
import com.example.data.TradeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleAnalyzerTest {

    private fun c(open: Double, high: Double, low: Double, close: Double, i: Int) = Candle(
        datetime = "2026-12-27 00:${(i % 60).toString().padStart(2, '0')}:00",
        open = open,
        high = high,
        low = low,
        close = close,
        volume = 100.0 + i,
    )

    private fun padSeries(prefixCount: Int, base: Double = 100.0): MutableList<Candle> =
        MutableList(prefixCount) { i ->
            val p = base + if (i % 2 == 0) 0.5 else -0.5
            c(p - 0.3, p + 1.0, p - 1.0, p + 0.3, i)
        }

    @Test
    fun detectsBullishAndBearishEngulfingAndBodyStrength() {
        val bullList = padSeries(24)
        bullList.add(c(101.0, 101.5, 99.5, 100.0, 24)) // prev bearish
        bullList.add(c(99.5, 102.0, 99.0, 101.75, 25)) // curr bullish engulfs; body=2.25, range=3.0 => 75%
        bullList.add(c(101.75, 102.0, 101.5, 101.8, 26)) // live candle (ignored)

        val bull = CandleAnalyzer.analyze(Timeframe.M5, bullList)
        assertNotNull(bull)
        assertEquals("Bullish Engulfing", bull!!.candleType)
        assertEquals(CandleBias.BULLISH, bull.bias)
        assertEquals(75, bull.strengthPercent)

        val bearList = padSeries(24)
        bearList.add(c(100.0, 101.5, 99.5, 101.0, 24)) // prev bullish
        bearList.add(c(101.5, 102.0, 99.0, 99.75, 25)) // curr bearish engulfs; body=1.75, range=3.0 => 58%
        bearList.add(c(99.75, 100.0, 99.5, 99.6, 26)) // live candle

        val bear = CandleAnalyzer.analyze(Timeframe.M1, bearList)
        assertNotNull(bear)
        assertEquals("Bearish Engulfing", bear!!.candleType)
        assertEquals(CandleBias.BEARISH, bear.bias)
        assertEquals(58, bear.strengthPercent)
    }

    @Test
    fun detectsDojiPinBarLongWickBigAndSmallBody() {
        // Doji
        val dojiList = padSeries(10)
        dojiList.add(c(100.0, 102.0, 98.0, 100.2, 10)) // body=0.2, range=4.0 => 5%
        dojiList.add(c(100.2, 100.5, 100.0, 100.3, 11))
        assertEquals("Doji", CandleAnalyzer.analyze(Timeframe.M5, dojiList)!!.candleType)

        // Pin Bar (long lower wick, tiny upper wick)
        val pinList = padSeries(10)
        pinList.add(c(101.0, 101.8, 96.0, 101.6, 10)) // body=0.6, range=5.8, lower=5.0, upper=0.2
        pinList.add(c(101.6, 102.0, 101.4, 101.7, 11))
        assertEquals("Pin Bar", CandleAnalyzer.analyze(Timeframe.M5, pinList)!!.candleType)

        // Long Wick (both wicks prominent, not Doji or Pin Bar)
        val wickList = padSeries(10)
        wickList.add(c(100.0, 103.0, 97.0, 101.2, 10)) // body=1.2, range=6.0, upper=1.8, lower=3.0 (50%)
        wickList.add(c(101.2, 101.5, 101.0, 101.3, 11))
        assertEquals("Long Wick", CandleAnalyzer.analyze(Timeframe.M5, wickList)!!.candleType)

        // Big Body
        val bigList = padSeries(10)
        bigList.add(c(100.0, 104.2, 99.8, 103.8, 10)) // body=3.8, range=4.4 => 86%
        bigList.add(c(103.8, 104.0, 103.5, 103.9, 11))
        assertEquals("Big Body", CandleAnalyzer.analyze(Timeframe.M5, bigList)!!.candleType)

        // Small Body
        val smallList = padSeries(10)
        smallList.add(c(100.0, 101.0, 99.0, 101.0, 10)) // make non-engulfing by setting prev bearish with larger body? Wait:
        smallList[smallList.lastIndex - 1] = c(99.5, 101.0, 99.0, 100.5, 9) // prev bullish
        smallList[smallList.lastIndex] = c(100.0, 101.5, 99.0, 101.0, 10) // body=1.0, range=2.5 (40%), upper=0.5, lower=1.0 (40%)
        smallList.add(c(101.0, 101.2, 100.8, 101.1, 11))
        assertEquals("Small Body", CandleAnalyzer.analyze(Timeframe.M5, smallList)!!.candleType)
    }

    @Test
    fun detectsMomentumAndZonesAccurately() {
        // 3 strong bullish candles -> Up + Strong
        val upMom = padSeries(25)
        upMom.add(c(100.0, 101.6, 99.9, 101.5, 25))
        upMom.add(c(101.5, 103.1, 101.4, 103.0, 26))
        upMom.add(c(103.0, 104.6, 102.9, 104.5, 27))
        upMom.add(c(104.5, 104.7, 104.2, 104.4, 28)) // live
        val upRes = CandleAnalyzer.analyze(Timeframe.M1, upMom)!!
        assertEquals(MomentumDirection.UP, upRes.momentumDirection)
        assertEquals("Strong", upRes.momentumStrengthLabel)

        // BUY ZONE: price near support + near EMA21 + bullish closed candle
        val buyZoneList = MutableList(30) { i ->
            when {
                i < 15 -> c(100.0, 104.0, 99.0, 101.0, i)
                i < 27 -> c(100.5, 102.0, 99.0, 100.0, i)
                i == 27 -> c(100.0, 100.2, 99.0, 99.3, i)
                i == 28 -> c(99.3, 100.3, 99.1, 100.2, i) // bullish right at support & near EMA21
                else -> c(100.2, 100.4, 100.0, 100.3, i)
            }
        }
        val buyZone = CandleAnalyzer.analyze(Timeframe.M5, buyZoneList)!!
        assertEquals(TradeZone.BUY_ZONE, buyZone.zone)

        // SELL ZONE: price near resistance + well above EMA21 + bearish closed candle
        val sellZoneList = MutableList(30) { i ->
            when {
                i < 22 -> c(100.0, 100.8, 99.2, 100.1, i)
                i == 22 -> c(100.1, 101.0, 100.0, 100.9, i)
                i == 23 -> c(100.9, 102.0, 100.8, 101.9, i)
                i == 24 -> c(101.9, 103.0, 101.8, 102.9, i)
                i == 25 -> c(102.9, 103.9, 102.8, 103.8, i)
                i == 26 -> c(103.8, 104.8, 103.7, 104.7, i)
                i == 27 -> c(104.7, 105.5, 104.6, 105.4, i)
                i == 28 -> c(105.4, 105.6, 104.0, 104.2, i) // bearish rejection near resistance, far above EMA21
                else -> c(104.2, 104.4, 104.0, 104.1, i)
            }
        }
        val sellZone = CandleAnalyzer.analyze(Timeframe.M5, sellZoneList)!!
        assertEquals(TradeZone.SELL_ZONE, sellZone.zone)
        assertEquals(MomentumDirection.UP, sellZone.momentumDirection)
    }

    @Test
    fun computesBuyerSellerPressureAccurately() {
        // Strong bullish candle closing right at high -> BUYER STRONG 65%+
        val bull = c(100.0, 105.0, 99.8, 104.9, 1)
        val bsBull = CandleAnalyzer.computeBuyerSeller(bull)
        assertEquals(100, bsBull.buyerPercent + bsBull.sellerPercent)
        assertTrue(bsBull.buyerPercent >= 65)
        assertTrue(bsBull.label.startsWith("BUYER STRONG"))
        assertEquals(CandleBias.BULLISH, bsBull.dominant)

        // Strong bearish candle closing right at low -> SELLER STRONG 65%+
        val bear = c(105.0, 105.2, 100.0, 100.1, 2)
        val bsBear = CandleAnalyzer.computeBuyerSeller(bear)
        assertEquals(100, bsBear.buyerPercent + bsBear.sellerPercent)
        assertTrue(bsBear.sellerPercent >= 65)
        assertTrue(bsBear.label.startsWith("SELLER STRONG"))
        assertEquals(CandleBias.BEARISH, bsBear.dominant)

        // Balanced Doji -> Both Equal
        val doji = c(100.0, 102.0, 98.0, 100.0, 3)
        val bsEq = CandleAnalyzer.computeBuyerSeller(doji)
        assertEquals(50, bsEq.buyerPercent)
        assertEquals(50, bsEq.sellerPercent)
        assertEquals("Both Equal", bsEq.label)
        assertEquals(CandleBias.NEUTRAL, bsEq.dominant)
    }

    @Test
    fun analyzesRunningCandleWithLivePriceOverrideAndStrongOrWeakFlags() {
        val list = padSeries(20)
        // Running candle initially weak doji-like
        list.add(c(100.0, 100.5, 99.5, 100.05, 20))

        val weakRun = CandleAnalyzer.analyzeRunningCandle(list, livePriceOverride = null)!!
        assertTrue(weakRun.isDoji)
        assertTrue(weakRun.isWeak)
        assertFalse(weakRun.isStrong)
        assertEquals("Doji", weakRun.candleType)

        // Live price surges upward -> STRONG BULLISH, Big Body, BUYER STRONG, BREAKOUT UP
        val strongRun = CandleAnalyzer.analyzeRunningCandle(list, livePriceOverride = 104.0)!!
        assertEquals(CandleBias.BULLISH, strongRun.bias)
        assertEquals("Big Body", strongRun.candleType)
        assertTrue(strongRun.isStrong)
        assertFalse(strongRun.isWeak)
        assertTrue(strongRun.buyerSeller.buyerPercent >= 65)
        assertEquals(BreakoutType.UP, strongRun.breakout)
    }

    @Test
    fun detectsBreakoutsAndFiltersOldKeyCandleMarkersOnly() {
        val candles = padSeries(22, base = 100.0)
        // Prior 20 highs are <= 101.5, lows >= 98.5
        candles.add(c(100.0, 101.0, 99.0, 100.1, 22)) // Doji -> should be skipped
        candles.add(c(100.1, 101.0, 99.5, 100.5, 23)) // Small Body -> should be skipped
        candles.add(c(100.5, 101.2, 96.0, 101.0, 24)) // Pin Bar -> INCLUDED
        candles.add(c(100.5, 103.5, 100.3, 103.2, 25)) // Breakout UP -> INCLUDED ("Breakout")
        candles.add(c(103.2, 103.4, 102.9, 103.0, 26)) // live candle (excluded from old markers)

        assertEquals(BreakoutType.UP, CandleAnalyzer.detectBreakoutAt(candles, 25))
        assertEquals(BreakoutType.NONE, CandleAnalyzer.detectBreakoutAt(candles, 23))

        // Breakout DOWN test
        val downBo = padSeries(22, base = 100.0)
        downBo.add(c(99.5, 99.7, 96.0, 96.2, 22))
        assertEquals(BreakoutType.DOWN, CandleAnalyzer.detectBreakoutAt(downBo, 22))

        val markers = CandleAnalyzer.findKeyCandleMarkers(candles, startIdx = 22, endIdxExclusive = candles.lastIndex)
        assertFalse(markers.any { it.index == 22 || it.index == 23 }) // Doji & Small Body skipped
        assertEquals("Pin Bar", markers.first { it.index == 24 }.label)
        val boMarker = markers.first { it.index == 25 }
        assertEquals("Breakout", boMarker.label)
        assertEquals(BreakoutType.UP, boMarker.breakout)
    }
}
