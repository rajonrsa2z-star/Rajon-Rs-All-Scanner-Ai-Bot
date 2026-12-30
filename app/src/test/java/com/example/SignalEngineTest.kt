package com.example

import com.example.data.Candle
import com.example.data.ScannerUiState
import com.example.data.SignalEngine
import com.example.data.SignalType
import com.example.data.SymbolCatalog
import com.example.data.Timeframe
import com.example.data.estimateRiskUsd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalEngineTest {

    @Test
    fun higherTimeframeMappingMatchesSpec() {
        assertEquals(Timeframe.M5, Timeframe.M1.higherTimeframe())
        assertEquals(Timeframe.M15, Timeframe.M5.higherTimeframe())
        assertEquals(Timeframe.H1, Timeframe.M15.higherTimeframe())
        assertEquals(Timeframe.H4, Timeframe.H1.higherTimeframe())
        assertEquals(Timeframe.D1, Timeframe.H4.higherTimeframe())
        assertEquals(Timeframe.D1, Timeframe.D1.higherTimeframe())
    }

    @Test
    fun defaultTimeframeIsFiveMinutes() {
        val state = ScannerUiState()
        assertEquals(Timeframe.M5, Timeframe.DEFAULT)
        assertEquals(Timeframe.M5, state.selectedTimeframe)
        assertEquals(Timeframe.M5, state.detailTimeframe)
    }

    @Test
    fun symbolApiConversionAndSearchWork() {
        assertEquals("XAU/USD", SymbolCatalog.toApiSymbol("XAUUSD"))
        assertEquals("XAG/USD", SymbolCatalog.toApiSymbol("XAGUSD"))
        assertEquals("BNB/USD", SymbolCatalog.toApiSymbol("BNBUSD"))
        assertEquals("DXY", SymbolCatalog.toApiSymbol("DXY"))
        assertEquals("GBP/JPY", SymbolCatalog.toApiSymbol("gbpjpy"))
        assertEquals("WTI/USD", SymbolCatalog.toApiSymbol("USOIL"))
        assertEquals("BRENT/USD", SymbolCatalog.toApiSymbol("UKOIL"))
        assertEquals("DJI", SymbolCatalog.toApiSymbol("US30"))
        assertEquals("NDX", SymbolCatalog.toApiSymbol("NAS100"))
        assertEquals("SPX", SymbolCatalog.toApiSymbol("SPX500"))
        assertEquals("DOGE/USD", SymbolCatalog.toApiSymbol("DOGEUSD"))
        assertEquals("AVAX/USD", SymbolCatalog.toApiSymbol("AVAXUSD"))
        assertEquals("EUR/USD", SymbolCatalog.toApiSymbol("eur-usd"))
        assertEquals("XAUUSD", SymbolCatalog.canonical("gold"))
        assertEquals("NAS100", SymbolCatalog.canonical("us100"))
        assertTrue(SymbolCatalog.toYahooTickers("NAS100").contains("^NDX"))
        assertTrue(SymbolCatalog.toYahooTickers("DOGEUSD").contains("DOGE-USD"))
        assertTrue(SymbolCatalog.toYahooTickers("EURUSD").contains("EURUSD=X"))
        assertTrue(SymbolCatalog.toYahooTickers("AAPL").contains("AAPL"))

        // 1-2 letter search immediately shows matching markets
        assertTrue(SymbolCatalog.search("g").any { it.symbol == "XAUUSD" })
        assertTrue(SymbolCatalog.search("g").any { it.symbol == "GBPUSD" })
        assertTrue(SymbolCatalog.search("e").any { it.symbol == "EURUSD" })
        assertTrue(SymbolCatalog.search("n").any { it.symbol == "NAS100" })
        assertTrue(SymbolCatalog.search("go").any { it.symbol == "XAUUSD" })
        assertTrue(SymbolCatalog.search("so").any { it.symbol == "SOLUSD" })
        assertTrue(SymbolCatalog.search("aa").any { it.symbol == "AAPL" })
        assertTrue(SymbolCatalog.search("do").any { it.symbol == "DOGEUSD" })
        assertTrue(SymbolCatalog.search("GOLD").any { it.symbol == "XAUUSD" })
        assertTrue(SymbolCatalog.search("EUR").any { it.symbol == "EURUSD" })
        assertTrue(SymbolCatalog.search("BTC").any { it.symbol == "BTCUSD" })
        assertTrue(SymbolCatalog.search("ETH").any { it.symbol == "ETHUSD" })
        assertTrue(SymbolCatalog.search("BNB").any { it.symbol == "BNBUSD" })
        assertTrue(SymbolCatalog.search("SILVER").any { it.symbol == "XAGUSD" })
        assertTrue(SymbolCatalog.search("DXY").any { it.symbol == "DXY" })
        assertTrue(SymbolCatalog.search("EUR/USD").any { it.symbol == "EURUSD" })
        assertEquals("EURUSD", SymbolCatalog.search("EUR/USD").first().symbol)
        assertTrue(SymbolCatalog.search("xau usd").any { it.symbol == "XAUUSD" })
        assertTrue(SymbolCatalog.search("gold usd").any { it.symbol == "XAUUSD" })
        assertTrue(SymbolCatalog.search("nas100").any { it.symbol == "NAS100" })
        assertTrue(SymbolCatalog.search("ukoil").any { it.symbol == "UKOIL" })
        assertTrue(SymbolCatalog.search("sol").any { it.symbol == "SOLUSD" })
        assertTrue(SymbolCatalog.search("USD").size > 6)
        assertEquals(18, ScannerUiState().autoScanCountdownSec)
        assertEquals(9, ScannerUiState().detailAutoScanCountdownSec)
    }

    @Test
    fun defaultWatchlistMatchesRequiredOrder() {
        val state = ScannerUiState()
        assertEquals(
            listOf(
                "XAUUSD",
                "DXY",
                "BTCUSD",
                "XAGUSD",
                "ETHUSD",
                "BNBUSD",
                "EURUSD",
                "GBPUSD",
                "USDJPY",
                "AUDUSD",
                "EURJPY",
                "GBPJPY",
            ),
            state.orderedSymbols,
        )
        assertEquals(7, state.apiKeys.size)
    }

    @Test
    fun deviceClockFormatsHhMmSsAmPmForCurrentTimezone() {
        // 2026-12-22 12:42:27 UTC == 06:42:27 PM BDT (UTC+6) == 08:42:27 PM MYT (UTC+8)
        val utcMillis = 1797943347000L
        val originalTz = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Dhaka"))
            assertEquals("06:42:27 PM", com.example.data.formatClock(utcMillis))
            assertEquals("6:42:27 PM", com.example.data.formatShortTime(utcMillis))

            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kuala_Lumpur"))
            assertEquals("08:42:27 PM", com.example.data.formatClock(utcMillis))
            assertEquals("8:42:27 PM", com.example.data.formatShortTime(utcMillis))
        } finally {
            java.util.TimeZone.setDefault(originalTz)
        }
    }

    @Test
    fun multiApiKeysHelperFiltersBlanks() {
        val empty = ScannerUiState()
        assertEquals(false, empty.hasApiKey)
        assertEquals(emptyList<String>(), empty.validApiKeys)

        val multi = ScannerUiState(apiKeys = listOf(" key1 ", "", "key3", "", "", "key6", "key7"))
        assertEquals(true, multi.hasApiKey)
        assertEquals(listOf("key1", "key3", "key6", "key7"), multi.validApiKeys)
    }

    @Test
    fun orderedSymbolsPinsGoldFirstWithoutDuplicates() {
        val state = ScannerUiState(
            watchlist = listOf("EURUSD", "XAUUSD", "GBPUSD", "BTCUSD", "DXY", "XAGUSD"),
            snapshots = mapOf(
                "XAUUSD" to com.example.data.MarketSnapshot("XAUUSD", Timeframe.M5, signal = SignalType.WAIT, score = 40, hasData = true),
                "DXY" to com.example.data.MarketSnapshot("DXY", Timeframe.M5, signal = SignalType.WAIT, score = 35, hasData = true),
                "EURUSD" to com.example.data.MarketSnapshot("EURUSD", Timeframe.M5, signal = SignalType.WAIT, score = 58, hasData = true),
                "GBPUSD" to com.example.data.MarketSnapshot("GBPUSD", Timeframe.M5, signal = SignalType.BUY, score = 92, hasData = true),
                "XAGUSD" to com.example.data.MarketSnapshot("XAGUSD", Timeframe.M5, signal = SignalType.SELL, score = 85, hasData = true),
                "BTCUSD" to com.example.data.MarketSnapshot("BTCUSD", Timeframe.M5, signal = SignalType.BUY, score = 76, hasData = true),
            ),
        )
        assertEquals(
            listOf("XAUUSD", "DXY", "BTCUSD", "GBPUSD", "XAGUSD", "EURUSD"),
            state.orderedSymbols,
        )
    }

    @Test
    fun overextendedUpReturnsWaitAntiChase() {
        val ltf = buildSeries(base = 2600.0, count = 80, step = 0.2).toMutableList()
        // Sharp spike upward > 1.5x ATR above EMA21
        val last = ltf.last()
        ltf[ltf.lastIndex] = last.copy(open = 2620.0, high = 2635.0, low = 2619.0, close = 2634.0)
        val htf = buildSeries(base = 2500.0, count = 80, step = 1.5)

        val snap = SignalEngine.evaluate("XAUUSD", Timeframe.M5, ltf, htf)
        assertEquals(SignalType.WAIT, snap.signal)
        assertTrue("WAIT score must be below 70, got ${snap.score}", snap.score < 70)
        assertEquals("Overextended up, wait pullback", snap.reason)
        assertNull(snap.tp)
        assertNull(snap.sl)
    }

    @Test
    fun overextendedDownReturnsWaitAntiChase() {
        val ltf = buildSeries(base = 1.1000, count = 80, step = 0.0001).toMutableList()
        val last = ltf.last()
        ltf[ltf.lastIndex] = last.copy(open = 1.1000, high = 1.1005, low = 1.0920, close = 1.0925)
        val htf = buildSeries(base = 1.1500, count = 80, step = -0.0005)

        val snap = SignalEngine.evaluate("EURUSD", Timeframe.M5, ltf, htf)
        assertEquals(SignalType.WAIT, snap.signal)
        assertEquals("Overextended down, wait pullback", snap.reason)
        assertNull(snap.tp)
        assertNull(snap.sl)
    }

    @Test
    fun riskEstimatorCalculatesGoldAndMajorFxUsdValues() {
        val goldEst = estimateRiskUsd(
            symbol = "XAUUSD",
            entry = 2650.0,
            tp = 2665.0, // +15.0 -> 15 * 100 * 0.01 = $15.00
            sl = 2640.0, // -10.0 -> 10 * 100 * 0.01 = $10.00
            lots = 0.01,
            allSnapshots = emptyMap(),
        )
        assertNotNull(goldEst)
        assertEquals(15.0, goldEst!!.profitUsd, 0.01)
        assertEquals(10.0, goldEst.lossUsd, 0.01)

        val eurEst = estimateRiskUsd(
            symbol = "EURUSD",
            entry = 1.10000,
            tp = 1.10225, // 22.5 pips -> $2.25 on 0.01 lot
            sl = 1.09850, // 15 pips -> $1.50 on 0.01 lot
            lots = 0.01,
            allSnapshots = emptyMap(),
        )
        assertNotNull(eurEst)
        assertEquals(2.25, eurEst!!.profitUsd, 0.01)
        assertEquals(1.50, eurEst.lossUsd, 0.01)
    }

    private fun buildSeries(base: Double, count: Int, step: Double): List<Candle> {
        val list = mutableListOf<Candle>()
        var price = base
        for (i in 0 until count) {
            val spread = if (base > 100) 1.5 else 0.0005
            val open = price
            val close = price + step
            list.add(
                Candle(
                    datetime = "2026-12-22 00:${i.toString().padStart(2, '0')}:00",
                    open = open,
                    high = maxOf(open, close) + spread,
                    low = minOf(open, close) - spread,
                    close = close,
                    volume = 100.0 + i,
                )
            )
            price = close
        }
        return list
    }

    @Test
    fun boardAndScanSwitchesControlLogoGlowIndependently() {
        val bothOn = ScannerUiState(boardEnabled = true, botEnabled = true)
        assertTrue(bothOn.isSystemGlowOn)

        val boardOffScanOn = ScannerUiState(boardEnabled = false, botEnabled = true)
        assertTrue(!boardOffScanOn.isSystemGlowOn)

        val boardOnScanOff = ScannerUiState(boardEnabled = true, botEnabled = false)
        assertTrue(!boardOnScanOff.isSystemGlowOn)

        val bothOff = ScannerUiState(boardEnabled = false, botEnabled = false)
        assertTrue(!bothOff.isSystemGlowOn)
    }

    @Test
    fun signalHoldTrackerHoldsSignalTenSecondsAndPreservesRank() {
        val tracker = com.example.data.SignalHoldTracker()
        val t0 = 1_000_000L

        val initialBuy = com.example.data.MarketSnapshot(
            symbol = "EURUSD",
            timeframe = Timeframe.M5,
            price = 1.1000,
            signal = SignalType.BUY,
            score = 86,
            reason = "All 5 BUY conditions aligned near EMA21",
            entry = 1.1000,
            tp = 1.1045,
            sl = 1.0970,
            hasData = true,
        )

        val at0 = tracker.applyHold(initialBuy, t0)
        assertEquals(SignalType.BUY, at0.signal)
        assertEquals(86, at0.score)
        assertEquals(t0 + 10_000L, at0.holdUntilMillis)

        // At t = +4s, engine flips to WAIT 54%, but tracker must hold BUY 86% while updating live price
        val dropToWait = com.example.data.MarketSnapshot(
            symbol = "EURUSD",
            timeframe = Timeframe.M5,
            price = 1.1012,
            signal = SignalType.WAIT,
            score = 54,
            reason = "HTF UP • Wait: price +0.85x ATR from EMA21",
            entry = 1.1012,
            tp = null,
            sl = null,
            hasData = true,
        )
        val at4s = tracker.applyHold(dropToWait, t0 + 4_000L)
        assertEquals(SignalType.BUY, at4s.signal)
        assertEquals(86, at4s.score)
        assertEquals(1.1012, at4s.price, 0.0001)
        assertEquals(1.1045, at4s.tp!!, 0.0001)

        // Verify ranking keeps EURUSD in top serial slots (#4/#5/#6) after fixed XAUUSD, DXY, BTCUSD during 10s hold
        val stateWhileHeld = ScannerUiState(
            watchlist = listOf("DXY", "BTCUSD", "EURUSD", "GBPUSD", "USDJPY", "AUDUSD"),
            snapshots = mapOf(
                "XAUUSD" to com.example.data.MarketSnapshot("XAUUSD", Timeframe.M5, signal = SignalType.WAIT, score = 40, hasData = true),
                "DXY" to com.example.data.MarketSnapshot("DXY", Timeframe.M5, signal = SignalType.WAIT, score = 30, hasData = true),
                "BTCUSD" to com.example.data.MarketSnapshot("BTCUSD", Timeframe.M5, signal = SignalType.WAIT, score = 25, hasData = true),
                "GBPUSD" to com.example.data.MarketSnapshot("GBPUSD", Timeframe.M5, signal = SignalType.SELL, score = 91, hasData = true),
                "EURUSD" to at4s,
                "USDJPY" to com.example.data.MarketSnapshot("USDJPY", Timeframe.M5, signal = SignalType.BUY, score = 78, hasData = true),
                "AUDUSD" to com.example.data.MarketSnapshot("AUDUSD", Timeframe.M5, signal = SignalType.WAIT, score = 62, hasData = true),
            ),
        )
        assertEquals(
            listOf("XAUUSD", "DXY", "BTCUSD", "GBPUSD", "EURUSD", "USDJPY", "AUDUSD"),
            stateWhileHeld.orderedSymbols,
        )

        // Still held at t = +9s
        assertTrue(tracker.releaseExpired(t0 + 9_000L).isEmpty())

        // At t = +10s, hold expires and releases to WAIT 54%
        val released = tracker.releaseExpired(t0 + 10_000L)
        assertEquals(1, released.size)
        assertEquals(SignalType.WAIT, released[0].signal)
        assertEquals(54, released[0].score)
        assertEquals(0L, released[0].holdUntilMillis)
    }

    @Test
    fun goldAndBtcApplySoftMacroHtfAdjustmentsAndSkipWhenMissing() {
        // Construct LTF series near EMA21 that turns bullish on closedIndex (index 78)
        val buyLtf = MutableList(80) { i ->
            val close = when {
                i < 75 -> 2600.0 + if (i % 2 == 0) 0.25 else -0.25
                i == 75 -> 2599.8
                i == 76 -> 2599.2
                i == 77 -> 2599.5
                i == 78 -> 2600.6 // bullish closed candle, RSI rises ~53, MACD hist rises
                else -> 2600.7    // live price right near EMA21
            }
            val open = if (i == 78) 2599.5 else if (i == 76 || i == 75) close + 0.3 else close - 0.1
            Candle(
                datetime = "2026-12-22 00:${i.toString().padStart(2, '0')}:00",
                open = open,
                high = maxOf(open, close) + 1.2,
                low = minOf(open, close) - 1.2,
                close = close,
                volume = 200.0 + i,
            )
        }
        val upHtf = buildSeries(base = 2500.0, count = 80, step = 1.5)

        val eurBuy = SignalEngine.evaluate("EURUSD", Timeframe.M5, buyLtf, upHtf)
        assertEquals("Test fixture must trigger BUY on EURUSD", SignalType.BUY, eurBuy.signal)
        assertTrue(eurBuy.score >= 70)

        // Gold with missing DXY skips check cleanly (no hard block, no error)
        val goldNoDxy = SignalEngine.evaluate("XAUUSD", Timeframe.M5, buyLtf, upHtf, dxyTrend = null)
        assertEquals(SignalType.BUY, goldNoDxy.signal)
        assertEquals(eurBuy.score, goldNoDxy.score)
        assertNotNull(goldNoDxy.tp)
        assertNotNull(goldNoDxy.sl)

        // Gold BUY: DXY HTF DOWN -> +10 (capped at 100), DXY HTF UP -> -10 (WAIT if < 70)
        val goldDxyDown = SignalEngine.evaluate("XAUUSD", Timeframe.M5, buyLtf, upHtf, dxyTrend = com.example.data.TrendDirection.DOWN)
        assertEquals(SignalType.BUY, goldDxyDown.signal)
        assertEquals((eurBuy.score + 10).coerceAtMost(100), goldDxyDown.score)
        assertTrue(goldDxyDown.reason.contains("DXY HTF DOWN +10"))

        val goldDxyUp = SignalEngine.evaluate("XAUUSD", Timeframe.M5, buyLtf, upHtf, dxyTrend = com.example.data.TrendDirection.UP)
        val expectedGoldDownScore = (eurBuy.score - 10).coerceIn(0, 100)
        assertEquals(expectedGoldDownScore, goldDxyUp.score)
        if (expectedGoldDownScore >= 70) {
            assertEquals(SignalType.BUY, goldDxyUp.signal)
        } else {
            assertEquals(SignalType.WAIT, goldDxyUp.signal)
            assertNull(goldDxyUp.tp)
        }

        // BTCUSD: missing DXY & US100 skips both checks cleanly
        val btcNone = SignalEngine.evaluate("BTCUSD", Timeframe.M5, buyLtf, upHtf, dxyTrend = null, us100Trend = null)
        assertEquals(SignalType.BUY, btcNone.signal)
        assertEquals(eurBuy.score, btcNone.score)

        // BTCUSD: DXY HTF DOWN (+10) + US100 HTF UP (+10)
        val btcBothBullish = SignalEngine.evaluate(
            "BTCUSD",
            Timeframe.M5,
            buyLtf,
            upHtf,
            dxyTrend = com.example.data.TrendDirection.DOWN,
            us100Trend = com.example.data.TrendDirection.UP,
        )
        assertEquals(SignalType.BUY, btcBothBullish.signal)
        assertEquals((eurBuy.score + 20).coerceAtMost(100), btcBothBullish.score)

        // BTCUSD: DXY HTF UP (-10) + US100 HTF DOWN (-10) -> -20 (drops below 70 => WAIT)
        val btcBothBearish = SignalEngine.evaluate(
            "BTCUSD",
            Timeframe.M5,
            buyLtf,
            upHtf,
            dxyTrend = com.example.data.TrendDirection.UP,
            us100Trend = com.example.data.TrendDirection.DOWN,
        )
        val expectedBtcBearishScore = (eurBuy.score - 20).coerceIn(0, 100)
        assertEquals(expectedBtcBearishScore, btcBothBearish.score)
        if (expectedBtcBearishScore < 70) {
            assertEquals(SignalType.WAIT, btcBothBearish.signal)
            assertNull(btcBothBearish.tp)
            assertNull(btcBothBearish.sl)
        }

        // Exact SL = 1.0x ATR, TP = 1.5x ATR check on BUY
        val atr = eurBuy.atr14!!
        assertEquals(eurBuy.entry!! - 1.0 * atr, eurBuy.sl!!, 1e-6)
        assertEquals(eurBuy.entry!! + 1.5 * atr, eurBuy.tp!!, 1e-6)

        // Construct bearish series
        val sellLtf = MutableList(80) { i ->
            val close = when {
                i < 75 -> 2600.0 + if (i % 2 == 0) -0.25 else 0.25
                i == 75 -> 2600.2
                i == 76 -> 2600.8
                i == 77 -> 2600.5
                i == 78 -> 2599.4
                else -> 2599.3
            }
            val open = if (i == 78) 2600.5 else if (i == 76 || i == 75) close - 0.3 else close + 0.1
            Candle(
                datetime = "2026-12-22 00:${i.toString().padStart(2, '0')}:00",
                open = open,
                high = maxOf(open, close) + 1.2,
                low = minOf(open, close) - 1.2,
                close = close,
                volume = 200.0 + i,
            )
        }
        val downHtf = buildSeries(base = 2750.0, count = 80, step = -1.5)

        val goldSellDxyUp = SignalEngine.evaluate("XAUUSD", Timeframe.M5, sellLtf, downHtf, dxyTrend = com.example.data.TrendDirection.UP)
        assertEquals(SignalType.SELL, goldSellDxyUp.signal)
        assertTrue(goldSellDxyUp.reason.contains("DXY HTF UP +10"))
        val sellAtr = goldSellDxyUp.atr14!!
        assertEquals(goldSellDxyUp.entry!! + 1.0 * sellAtr, goldSellDxyUp.sl!!, 1e-6)
        assertEquals(goldSellDxyUp.entry!! - 1.5 * sellAtr, goldSellDxyUp.tp!!, 1e-6)
    }

    @Test
    fun signalLevelLabelsMatchThresholds() {
        assertEquals("WAIT", SignalEngine.signalLevelLabel(69, SignalType.BUY))
        assertEquals("WAIT", SignalEngine.signalLevelLabel(88, SignalType.WAIT))
        assertEquals("Medium", SignalEngine.signalLevelLabel(70, SignalType.BUY))
        assertEquals("Medium", SignalEngine.signalLevelLabel(79, SignalType.SELL))
        assertEquals("Strong", SignalEngine.signalLevelLabel(80, SignalType.BUY))
        assertEquals("Strong", SignalEngine.signalLevelLabel(84, SignalType.SELL))
        assertEquals("High", SignalEngine.signalLevelLabel(85, SignalType.BUY))
        assertEquals("High", SignalEngine.signalLevelLabel(100, SignalType.SELL))
    }

    @Test
    fun antiChaseLimitIsOneAtr() {
        val baseLtf = buildSeries(base = 2600.0, count = 80, step = 0.05)
        val upHtf = buildSeries(base = 2500.0, count = 80, step = 1.5)
        val baseline = SignalEngine.evaluate("EURUSD", Timeframe.M5, baseLtf, upHtf)
        val ema21 = baseline.ema21!!
        val atr = baseline.atr14!!

        // 1.2x ATR above EMA21 was previously allowed (1.5x limit), now must return WAIT
        val ltf = baseLtf.toMutableList()
        val last = ltf.last()
        val targetClose = ema21 + 1.2 * atr
        ltf[ltf.lastIndex] = last.copy(close = targetClose, high = maxOf(last.high, targetClose))

        val snap = SignalEngine.evaluate("EURUSD", Timeframe.M5, ltf, upHtf, livePriceOverride = targetClose)
        assertEquals(SignalType.WAIT, snap.signal)
        assertEquals("Overextended up, wait pullback", snap.reason)
        assertTrue(snap.conditions.first().detail.contains("+1.0x"))
    }

    @Test
    fun momentumCheckAppliesMinusFifteenPenaltyAndEma200IsSoftMinusTen() {
        // 3 consecutive bearish closed candles in HTF UP with falling RSI -> -15 Momentum check condition fails
        val buyTrapLtf = MutableList(80) { i ->
            val close = when {
                i < 75 -> 2600.0 + (i * 0.1)
                i == 75 -> 2607.5
                i == 76 -> 2607.0 // red 1
                i == 77 -> 2606.4 // red 2
                i == 78 -> 2605.7 // red 3
                else -> 2605.6
            }
            val open = if (i in 76..78) close + 0.5 else close - 0.1
            Candle(
                datetime = "2026-12-22 00:${i.toString().padStart(2, '0')}:00",
                open = open,
                high = maxOf(open, close) + 1.2,
                low = minOf(open, close) - 1.2,
                close = close,
                volume = 150.0,
            )
        }
        val upHtf = buildSeries(base = 2500.0, count = 80, step = 1.5)
        val snapTrap = SignalEngine.evaluate("EURUSD", Timeframe.M5, buyTrapLtf, upHtf)
        val momentumCheck = snapTrap.conditions.firstOrNull { it.name == "3-Candle Momentum Check" }
        assertNotNull(momentumCheck)
        assertEquals(false, momentumCheck!!.passed)
        assertTrue(momentumCheck.detail.contains("-15"))

        // 220-bar series starting high then dipping near EMA21 below EMA200 -> EMA200 soft bias -10 (not hard guard)
        val ema200Ltf = MutableList(220) { i ->
            val close = when {
                i < 160 -> 3000.0 - (i * 0.5)
                i < 215 -> 2920.0 + if (i % 2 == 0) 0.2 else -0.2
                i == 215 -> 2919.8
                i == 216 -> 2919.2
                i == 217 -> 2919.5
                i == 218 -> 2920.6
                else -> 2920.7
            }
            val open = if (i == 218) 2919.5 else if (i == 215 || i == 216) close + 0.3 else close - 0.1
            Candle(
                datetime = "2026-12-22 00:${(i % 60).toString().padStart(2, '0')}:00",
                open = open,
                high = maxOf(open, close) + 1.2,
                low = minOf(open, close) - 1.2,
                close = close,
                volume = 200.0,
            )
        }
        val snapEma200 = SignalEngine.evaluate("ETHUSD", Timeframe.M5, ema200Ltf, upHtf)
        val emaCheck = snapEma200.conditions.firstOrNull { it.name == "EMA200 Soft Bias" }
        assertNotNull(emaCheck)
        assertTrue(snapEma200.ema200 != null && snapEma200.price < snapEma200.ema200!!)
        assertEquals(false, emaCheck!!.passed)
        assertTrue(emaCheck.detail.contains("-10"))
    }

    @Test
    fun rsiExtremeGuardsBlockAtSeventyFiveAndTwentyFiveOnly() {
        val upHtf = buildSeries(base = 2500.0, count = 80, step = 1.5)
        // Steady strong climb pushes RSI well above 75
        val highRsiLtf = buildSeries(base = 2600.0, count = 80, step = 1.0)
        val highSnap = SignalEngine.evaluate("EURUSD", Timeframe.M5, highRsiLtf, upHtf, livePriceOverride = highRsiLtf.last().close)
        val rsiGuardHigh = highSnap.conditions.first { it.name.contains("RSI Extreme Guard") }
        assertTrue("Expected RSI >= 75, got ${highSnap.rsi}", (highSnap.rsi ?: 0.0) >= 75.0)
        assertEquals(false, rsiGuardHigh.passed)
        assertTrue(rsiGuardHigh.detail.contains(">= 75"))

        val downHtf = buildSeries(base = 2750.0, count = 80, step = -1.5)
        val lowRsiLtf = buildSeries(base = 2600.0, count = 80, step = -1.0)
        val lowSnap = SignalEngine.evaluate("EURUSD", Timeframe.M5, lowRsiLtf, downHtf, livePriceOverride = lowRsiLtf.last().close)
        val rsiGuardLow = lowSnap.conditions.first { it.name.contains("RSI Extreme Guard") }
        assertTrue("Expected RSI <= 25, got ${lowSnap.rsi}", (lowSnap.rsi ?: 100.0) <= 25.0)
        assertEquals(false, rsiGuardLow.passed)
        assertTrue(rsiGuardLow.detail.contains("<= 25"))
    }

    @Test
    fun m1MomentumAdjustsFiveMinuteSignalsOnly() {
        fun candle(open: Double, close: Double, idx: Int) = Candle(
            datetime = "2026-12-27 00:${idx.toString().padStart(2, '0')}:00",
            open = open,
            high = maxOf(open, close) + 0.5,
            low = minOf(open, close) - 0.5,
            close = close,
            volume = 100.0,
        )

        // Last 3 CLOSED candles (indices 0,1,2) bullish; live candle (index 3) bearish must be ignored
        val m1Up = listOf(candle(100.0, 101.0, 0), candle(101.0, 102.0, 1), candle(102.0, 103.0, 2), candle(103.0, 102.5, 3))
        assertEquals(com.example.data.TrendDirection.UP, SignalEngine.resolveLastThreeClosedDirection(m1Up))

        // Last 3 CLOSED candles bearish; live candle bullish must be ignored
        val m1Down = listOf(candle(103.0, 102.0, 0), candle(102.0, 101.0, 1), candle(101.0, 100.0, 2), candle(100.0, 100.5, 3))
        assertEquals(com.example.data.TrendDirection.DOWN, SignalEngine.resolveLastThreeClosedDirection(m1Down))

        // Mixed or too few -> null (skipped)
        val m1Mixed = listOf(candle(100.0, 101.0, 0), candle(101.0, 100.0, 1), candle(100.0, 101.0, 2), candle(101.0, 102.0, 3))
        assertNull(SignalEngine.resolveLastThreeClosedDirection(m1Mixed))
        assertNull(SignalEngine.resolveLastThreeClosedDirection(m1Up.take(3)))

        val buyLtf = MutableList(80) { i ->
            val close = when {
                i < 75 -> 2600.0 + if (i % 2 == 0) 0.25 else -0.25
                i == 75 -> 2599.8
                i == 76 -> 2599.2
                i == 77 -> 2599.5
                i == 78 -> 2600.6
                else -> 2600.7
            }
            val open = if (i == 78) 2599.5 else if (i == 76 || i == 75) close + 0.3 else close - 0.1
            Candle(
                datetime = "2026-12-22 00:${i.toString().padStart(2, '0')}:00",
                open = open,
                high = maxOf(open, close) + 1.2,
                low = minOf(open, close) - 1.2,
                close = close,
                volume = 200.0 + i,
            )
        }
        val upHtf = buildSeries(base = 2500.0, count = 80, step = 1.5)

        val baseM5 = SignalEngine.evaluate("EURUSD", Timeframe.M5, buyLtf, upHtf, m1MomentumDirection = null)
        assertEquals(SignalType.BUY, baseM5.signal)

        val alignedM5 = SignalEngine.evaluate(
            "EURUSD",
            Timeframe.M5,
            buyLtf,
            upHtf,
            m1MomentumDirection = com.example.data.TrendDirection.UP,
        )
        assertEquals(SignalType.BUY, alignedM5.signal)
        assertEquals((baseM5.score + 10).coerceAtMost(100), alignedM5.score)
        assertTrue(alignedM5.reason.contains("1m Momentum +10"))

        val oppositeM5 = SignalEngine.evaluate(
            "EURUSD",
            Timeframe.M5,
            buyLtf,
            upHtf,
            m1MomentumDirection = com.example.data.TrendDirection.DOWN,
        )
        val expectedOppScore = (baseM5.score - 15).coerceIn(0, 100)
        assertEquals(expectedOppScore, oppositeM5.score)
        val m1Check = oppositeM5.conditions.first { it.name.contains("1m Momentum") }
        assertEquals(false, m1Check.passed)
        assertTrue(m1Check.detail.contains("-15"))
        if (expectedOppScore < 70) {
            assertEquals(SignalType.WAIT, oppositeM5.signal)
        }

        // Non-5m timeframe must ignore 1m momentum direction
        val baseM15 = SignalEngine.evaluate("EURUSD", Timeframe.M15, buyLtf, upHtf, m1MomentumDirection = null)
        val withM1OnM15 = SignalEngine.evaluate(
            "EURUSD",
            Timeframe.M15,
            buyLtf,
            upHtf,
            m1MomentumDirection = com.example.data.TrendDirection.DOWN,
        )
        assertEquals(baseM15.score, withM1OnM15.score)
        assertTrue(withM1OnM15.conditions.none { it.name.contains("1m Momentum") })
    }
}
