package com.example

import com.example.data.MarketRepository
import com.example.data.PriceResponse
import com.example.data.ScanResult
import com.example.data.ScoreBarStyle
import com.example.data.SignalType
import com.example.data.TimeSeriesResponse
import com.example.data.TimeSeriesValue
import com.example.data.Timeframe
import com.example.data.TrendDirection
import com.example.data.TwelveDataApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreBarAndRepositoryTest {

    @Test
    fun waitGoldRowUsesGreenOrRedMatchingTrendNeverGreyOrWhite() {
        val upGold = ScoreBarStyle.compute(
            signal = SignalType.WAIT,
            marketTrend = TrendDirection.UP,
            htfTrend = TrendDirection.UP,
            score = 62,
        )
        assertNotNull(upGold)
        assertTrue("Gold UP trend must be green", upGold!!.isBuy)
        assertEquals(0.62f, upGold.widthFraction, 0.001f)
        // Green channel dominates red channel
        assertTrue(green(upGold.endArgb) > red(upGold.endArgb))

        val downGold = ScoreBarStyle.compute(
            signal = SignalType.WAIT,
            marketTrend = TrendDirection.DOWN,
            htfTrend = TrendDirection.DOWN,
            score = 58,
        )
        assertNotNull(downGold)
        assertFalse("Gold DOWN trend must be red", downGold!!.isBuy)
        assertEquals(0.58f, downGold.widthFraction, 0.001f)
        // Red channel dominates green channel
        assertTrue(red(downGold.endArgb) > green(downGold.endArgb))
    }

    @Test
    fun scoreBarProgressivelyDeepensFromLightToFullDeepAt100() {
        val buyLow = ScoreBarStyle.compute(SignalType.BUY, TrendDirection.UP, TrendDirection.UP, score = 15)!!
        val buyMid = ScoreBarStyle.compute(SignalType.BUY, TrendDirection.UP, TrendDirection.UP, score = 55)!!
        val buyFull = ScoreBarStyle.compute(SignalType.BUY, TrendDirection.UP, TrendDirection.UP, score = 100)!!

        // At 100%, both ends are full deep green
        assertEquals(ScoreBarStyle.BUY_DEEP_ARGB, buyFull.startArgb)
        assertEquals(ScoreBarStyle.BUY_DEEP_ARGB, buyFull.endArgb)
        assertEquals(1.0f, buyFull.widthFraction, 0.001f)
        // Starts light/halka with low lighting intensity, slowly increases, then full deep at 80-100%
        assertTrue(buyLow.intensity < 0.2f)
        assertTrue(buyMid.intensity in 0.25f..0.75f)
        assertEquals(1.0f, buyFull.intensity, 0.001f)
        // Low score is lighter (brighter luminance) than mid, which is lighter than full 100%
        assertTrue(luminance(buyLow.endArgb) > luminance(buyMid.endArgb))
        assertTrue(luminance(buyMid.endArgb) > luminance(buyFull.endArgb))

        val sellLow = ScoreBarStyle.compute(SignalType.SELL, TrendDirection.DOWN, TrendDirection.DOWN, score = 15)!!
        val sellMid = ScoreBarStyle.compute(SignalType.SELL, TrendDirection.DOWN, TrendDirection.DOWN, score = 55)!!
        val sellFull = ScoreBarStyle.compute(SignalType.SELL, TrendDirection.DOWN, TrendDirection.DOWN, score = 100)!!

        // Exact same slow lighting ramp for Red as Green
        assertEquals(buyLow.intensity, sellLow.intensity, 0.0001f)
        assertEquals(buyMid.intensity, sellMid.intensity, 0.0001f)
        assertEquals(buyFull.intensity, sellFull.intensity, 0.0001f)

        // At 100%, both ends are full deep red
        assertEquals(ScoreBarStyle.SELL_DEEP_ARGB, sellFull.startArgb)
        assertEquals(ScoreBarStyle.SELL_DEEP_ARGB, sellFull.endArgb)
        assertEquals(1.0f, sellFull.widthFraction, 0.001f)
        assertTrue(luminance(sellLow.endArgb) > luminance(sellMid.endArgb))
        assertTrue(luminance(sellMid.endArgb) > luminance(sellFull.endArgb))
    }

    @Test
    fun emptyUnsubmittedRowShowsNoWhiteBar() {
        val empty = ScoreBarStyle.compute(
            signal = SignalType.WAIT,
            marketTrend = TrendDirection.FLAT,
            htfTrend = TrendDirection.FLAT,
            score = 0,
            lastClosedCandleBullish = null,
            hasData = false,
        )
        assertNull(empty)
    }

    @Test
    fun pocketOptionSplitAlwaysTotals100() {
        val buySplit = ScoreBarStyle.computeSplit(
            signal = SignalType.BUY,
            marketTrend = TrendDirection.UP,
            htfTrend = TrendDirection.UP,
            score = 84,
            hasData = true,
        )
        assertEquals(16, buySplit.sellPercent)
        assertEquals(84, buySplit.buyPercent)
        assertEquals(100, buySplit.sellPercent + buySplit.buyPercent)

        val sellSplit = ScoreBarStyle.computeSplit(
            signal = SignalType.SELL,
            marketTrend = TrendDirection.DOWN,
            htfTrend = TrendDirection.DOWN,
            score = 78,
            hasData = true,
        )
        assertEquals(78, sellSplit.sellPercent)
        assertEquals(22, sellSplit.buyPercent)
        assertEquals(100, sellSplit.sellPercent + sellSplit.buyPercent)

        val waitDownSplit = ScoreBarStyle.computeSplit(
            signal = SignalType.WAIT,
            marketTrend = TrendDirection.DOWN,
            htfTrend = TrendDirection.FLAT,
            score = 62,
            hasData = true,
        )
        assertEquals(62, waitDownSplit.sellPercent)
        assertEquals(38, waitDownSplit.buyPercent)
        assertEquals(100, waitDownSplit.sellPercent + waitDownSplit.buyPercent)
    }

    @Test
    fun repositoryCachesForFiveMinutesAndRotatesAcrossThreeKeys() = runBlocking {
        var fakeNow = 1_000_000L
        val usedKeys = mutableListOf<String>()
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { _, _, _, key ->
                usedKeys.add(key)
                sampleTimeSeries()
            },
        )
        val repo = MarketRepository(api = fakeApi, clock = { fakeNow }, enableTradingViewXauUsd = false)
        val keys = listOf("KEY_1", "KEY_2", "KEY_3")

        // 1. First XAUUSD scan fetches LTF + HTF using rotated keys (2 distinct calls)
        val first = repo.scanSymbol("XAUUSD", Timeframe.M5, keys)
        assertTrue(first is ScanResult.Success)
        assertFalse((first as ScanResult.Success).fromCache)
        assertEquals(2, usedKeys.size)
        assertTrue("Expected rotation across keys, got $usedKeys", usedKeys.distinct().size == 2)

        // 2. Immediate rescan within 5 minutes makes ZERO API calls
        fakeNow += 4 * 60 * 1000L
        val cached = repo.scanSymbol("XAUUSD", Timeframe.M5, keys)
        assertTrue(cached is ScanResult.Success)
        assertTrue((cached as ScanResult.Success).fromCache)
        assertEquals("Cache hit must not call API again", 2, usedKeys.size)

        // 3. After 5 minutes expire, fetches again and rotates onto KEY_3
        fakeNow += 61 * 1000L
        val refreshed = repo.scanSymbol("XAUUSD", Timeframe.M5, keys)
        assertTrue(refreshed is ScanResult.Success)
        assertFalse((refreshed as ScanResult.Success).fromCache)
        assertEquals(4, usedKeys.size)
        assertTrue("All 3 keys must be used across scans, got $usedKeys", usedKeys.containsAll(keys))
    }

    @Test
    fun repositoryFailsOverAutomaticallyWhenFirstKeyHitsApiLimit() = runBlocking {
        val attemptedKeys = mutableListOf<String>()
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { _, _, _, key ->
                attemptedKeys.add(key)
                if (key == "KEY_1") {
                    TimeSeriesResponse(status = "error", code = 429, message = "API limit exceeded")
                } else {
                    sampleTimeSeries()
                }
            },
        )
        val repo = MarketRepository(api = fakeApi, enableTradingViewXauUsd = false)
        val result = repo.scanSymbol("XAUUSD", Timeframe.M5, listOf("KEY_1", "KEY_2", "KEY_3"))
        assertTrue("Failover must succeed using backup key", result is ScanResult.Success)
        val ok = result as ScanResult.Success
        assertTrue("KEY_1 should be marked rate-limited", ok.rateLimitedKeyIndices.contains(0))
        assertTrue(ok.snapshot.hasData)
    }

    @Test
    fun pairDelayAndAutoScanIntervalsScaleWithKeyCount() {
        assertEquals(250L, MarketRepository.pairDelayMs(5))
        assertEquals(350L, MarketRepository.pairDelayMs(4))
        assertEquals(700L, MarketRepository.pairDelayMs(3))
        assertEquals(1_200L, MarketRepository.pairDelayMs(2))
        assertEquals(2_000L, MarketRepository.pairDelayMs(1))

        assertEquals(10_000L, MarketRepository.goldIntervalMs(5))
        assertEquals(20_000L, MarketRepository.watchlistIntervalMs(5))
        assertEquals(5_000L, MarketRepository.activePairIntervalMs(5))

        // Fewer keys (2-3) must automatically slow down scanning to protect API limits
        assertTrue(MarketRepository.goldIntervalMs(3) > MarketRepository.goldIntervalMs(5))
        assertTrue(MarketRepository.goldIntervalMs(2) > MarketRepository.goldIntervalMs(3))
        assertTrue(MarketRepository.watchlistIntervalMs(3) > MarketRepository.watchlistIntervalMs(5))
        assertTrue(MarketRepository.watchlistIntervalMs(2) > MarketRepository.watchlistIntervalMs(3))
        assertTrue(MarketRepository.activePairIntervalMs(3) > MarketRepository.activePairIntervalMs(5))
        assertTrue(MarketRepository.activePairIntervalMs(2) > MarketRepository.activePairIntervalMs(3))
    }

    @Test
    fun fiveKeysRotateOnEveryRequest() = runBlocking {
        val usedKeys = mutableListOf<String>()
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { _, _, _, key ->
                usedKeys.add(key)
                sampleTimeSeries()
            },
        )
        val repo = MarketRepository(api = fakeApi, enableTradingViewXauUsd = false)
        val keys = listOf("K1", "K2", "K3", "K4", "K5")

        // Force fresh fetches across 3 symbols (6 requests total: LTF + HTF each)
        repo.scanSymbol("XAUUSD", Timeframe.M5, keys, forceRefreshLtf = true)
        repo.scanSymbol("EURUSD", Timeframe.M5, keys, forceRefreshLtf = true)
        repo.scanSymbol("BTCUSD", Timeframe.M5, keys, forceRefreshLtf = true)

        assertEquals(6, usedKeys.size)
        assertTrue("All 5 keys must be rotated across requests, got $usedKeys", usedKeys.containsAll(keys))
        assertEquals("6th request must wrap cleanly back to K1", "K1", usedKeys[5])
    }

    @Test
    fun dxyProducesFullSignalSnapshotLikeOtherPairs() = runBlocking {
        val fakeApi = FakeTwelveDataApi(onTimeSeries = { _, _, _, _ -> sampleTimeSeries() })
        val repo = MarketRepository(api = fakeApi)
        val res = repo.scanSymbol("DXY", Timeframe.M5, listOf("K1", "K2", "K3", "K4", "K5"))
        assertTrue(res is ScanResult.Success)
        val snap = (res as ScanResult.Success).snapshot
        assertFalse(snap.isWatchOnly)
        assertEquals("DXY", snap.symbol)
        assertEquals(Timeframe.M5, snap.timeframe)
        assertEquals(Timeframe.M15, snap.higherTimeframe)
        assertTrue(snap.hasData)
        assertNotNull(snap.rsi)
        assertNotNull(snap.ema21)
    }

    @Test
    fun dxyFallsBackToYahooWithoutMarkingKeysLimited() = runBlocking {
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { symbol, _, _, _ ->
                if (symbol == "DXY") {
                    TimeSeriesResponse(status = "error", code = 404, message = "HTTP 404: symbol not available")
                } else {
                    sampleTimeSeries()
                }
            },
        )
        val yahooCandles = (0 until 60).map { idx ->
            val close = 104.2 + idx * 0.02
            com.example.data.Candle(
                datetime = "2026-12-22 10:${idx.toString().padStart(2, '0')}:00",
                open = close - 0.01,
                high = close + 0.05,
                low = close - 0.05,
                close = close,
                volume = 500.0 + idx,
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            yahooDxyCandlesOverride = { yahooCandles },
            yahooDxyPriceOverride = { 105.42 },
            enableTradingViewXauUsd = false,
        )

        val res = repo.scanSymbol("DXY", Timeframe.M5, listOf("K1", "K2", "K3"))
        assertTrue("DXY must succeed via Yahoo Finance fallback", res is ScanResult.Success)
        val ok = res as ScanResult.Success
        assertTrue("DXY failure must NOT mark any API key LIMITED", ok.rateLimitedKeyIndices.isEmpty())
        assertEquals("DXY", ok.snapshot.symbol)
        assertTrue(ok.snapshot.hasData)
        assertNotNull(ok.snapshot.rsi)
        assertNotNull(ok.snapshot.ema21)
        if (ok.snapshot.signal == SignalType.WAIT) {
            assertTrue("WAIT score must be < 70", ok.snapshot.score < 70)
        } else {
            assertTrue("BUY/SELL score must be >= 70", ok.snapshot.score >= 70)
        }

        // Verify Twelve Data error on DXY did not mark keys limited for subsequent Gold scan either
        val goldRes = repo.scanSymbol("XAUUSD", Timeframe.M5, listOf("K1", "K2", "K3"))
        assertTrue(goldRes is ScanResult.Success)
        assertTrue((goldRes as ScanResult.Success).rateLimitedKeyIndices.isEmpty())
    }

    @Test
    fun xagusdFallsBackToYahooAndShowsPriceAndSignal() = runBlocking {
        var tdXagCalls = 0
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { symbol, _, _, _ ->
                if (symbol == "XAG/USD") {
                    tdXagCalls++
                    TimeSeriesResponse(
                        status = "error",
                        code = 403,
                        message = "**symbol** XAG/USD is available exclusively with Grow/Pro plan",
                    )
                } else {
                    sampleTimeSeries()
                }
            },
        )
        val xagCandles = (0 until 60).map { idx ->
            val close = 31.10 + idx * 0.04
            com.example.data.Candle(
                datetime = "2026-12-22 11:${idx.toString().padStart(2, '0')}:00",
                open = close - 0.02,
                high = close + 0.06,
                low = close - 0.06,
                close = close,
                volume = 1_200.0 + idx,
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            yahooXagCandlesOverride = { xagCandles },
            yahooXagPriceOverride = { 33.48 },
        )

        val res = repo.scanSymbol("XAGUSD", Timeframe.M5, listOf("K1", "K2", "K3"))
        assertTrue("XAGUSD must succeed via Yahoo Finance fallback", res is ScanResult.Success)
        val ok = res as ScanResult.Success
        assertTrue("XAGUSD fallback must NOT mark any API key LIMITED", ok.rateLimitedKeyIndices.isEmpty())
        assertEquals("XAGUSD", ok.snapshot.symbol)
        assertTrue(ok.snapshot.hasData)
        assertTrue(ok.snapshot.price > 0.0)
        assertNotNull(ok.snapshot.rsi)
        assertNotNull(ok.snapshot.ema21)

        val livePrice = repo.fetchLivePrice("XAGUSD", listOf("K1", "K2", "K3"))
        assertEquals(33.48, livePrice ?: 0.0, 0.001)

        // Cached as Yahoo-only after Twelve Data plan error so later scans don't burn Twelve Data quota
        val callsBefore = tdXagCalls
        repo.scanSymbol("XAGUSD", Timeframe.M15, listOf("K1", "K2", "K3"))
        assertEquals(callsBefore, tdXagCalls)
    }

    @Test
    fun addedMarketFallsBackToYahooAndComputesSignal() = runBlocking {
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { symbol, _, _, _ ->
                if (symbol == "NDX") {
                    TimeSeriesResponse(
                        status = "error",
                        code = 403,
                        message = "**symbol** NDX is available exclusively with Grow/Pro plan",
                    )
                } else {
                    sampleTimeSeries()
                }
            },
        )
        val ndxCandles = (0 until 60).map { idx ->
            val close = 21_400.0 + idx * 1.5
            com.example.data.Candle(
                datetime = "2026-12-22 12:${idx.toString().padStart(2, '0')}:00",
                open = close - 0.8,
                high = close + 2.0,
                low = close - 2.0,
                close = close,
                volume = 1_500.0 + idx,
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            yahooTickerCandlesOverride = { sym, _ -> if (sym == "NAS100") ndxCandles else null },
            yahooTickerPriceOverride = { sym -> if (sym == "NAS100") 21_495.50 else null },
        )

        val res = repo.scanSymbol("NAS100", Timeframe.M5, listOf("K1", "K2"))
        assertTrue("Added NAS100 market must succeed via Yahoo fallback", res is ScanResult.Success)
        val ok = res as ScanResult.Success
        assertEquals("NAS100", ok.snapshot.symbol)
        assertTrue(ok.snapshot.hasData)
        assertTrue(ok.snapshot.price > 0.0)
        assertNotNull(ok.snapshot.rsi)
        assertNotNull(ok.snapshot.ema21)

        val livePrice = repo.fetchLivePrice("NAS100", listOf("K1", "K2"))
        assertEquals(21_495.50, livePrice ?: 0.0, 0.001)
    }

    @Test
    fun pocketOptionBarColorsStayDeepAndSoft() {
        val buyLow = ScoreBarStyle.computePocketOptionBarColors(isBuy = true, percent = 15)
        val buyFull = ScoreBarStyle.computePocketOptionBarColors(isBuy = true, percent = 90)
        assertEquals(ScoreBarStyle.PO_BUY_SOFT_LIGHT_ARGB, buyLow.lightStartArgb)
        assertEquals(ScoreBarStyle.PO_BUY_DEEP_ARGB, buyFull.deepEndArgb)
        assertTrue(luminance(buyLow.deepEndArgb) > luminance(buyFull.deepEndArgb))

        val sellLow = ScoreBarStyle.computePocketOptionBarColors(isBuy = false, percent = 15)
        val sellFull = ScoreBarStyle.computePocketOptionBarColors(isBuy = false, percent = 90)
        assertEquals(ScoreBarStyle.PO_SELL_SOFT_LIGHT_ARGB, sellLow.lightStartArgb)
        assertEquals(ScoreBarStyle.PO_SELL_DEEP_ARGB, sellFull.deepEndArgb)
        assertTrue(luminance(sellLow.deepEndArgb) > luminance(sellFull.deepEndArgb))
    }

    @Test
    fun scoreBarGlowsAt80To100() {
        val below = ScoreBarStyle.compute(SignalType.BUY, TrendDirection.UP, TrendDirection.UP, 79)!!
        val at80 = ScoreBarStyle.compute(SignalType.BUY, TrendDirection.UP, TrendDirection.UP, 80)!!
        val at100 = ScoreBarStyle.compute(SignalType.SELL, TrendDirection.DOWN, TrendDirection.DOWN, 100)!!
        assertFalse(below.isMaxGlow)
        assertTrue(at80.isMaxGlow)
        assertEquals(ScoreBarStyle.BUY_DEEP_ARGB, at80.startArgb)
        assertEquals(ScoreBarStyle.BUY_DEEP_ARGB, at80.endArgb)
        assertTrue(at100.isMaxGlow)
        assertEquals(ScoreBarStyle.SELL_DEEP_ARGB, at100.startArgb)
        assertEquals(ScoreBarStyle.SELL_DEEP_ARGB, at100.endArgb)
    }

    @Test
    fun candleTimesParseUtcAndConvertToDeviceTime() {
        // 2026-12-22 12:40:00 UTC -> 18:40 BDT (UTC+6) / 20:40 MYT (UTC+8)
        val utcMs = com.example.data.parseCandleUtcMillis("2026-12-22 12:40:00")
        assertNotNull(utcMs)
        val originalTz = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Dhaka"))
            assertEquals("18:40", com.example.data.formatCandleDisplayTime("2026-12-22 12:40:00", Timeframe.M5))
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kuala_Lumpur"))
            assertEquals("20:40", com.example.data.formatCandleDisplayTime("2026-12-22 12:40:00", Timeframe.M5))
        } finally {
            java.util.TimeZone.setDefault(originalTz)
        }
        // Bucket alignment preserves exact UTC 5m / 4h boundaries
        assertEquals(utcMs!!, com.example.data.candleBucketStartMillis(utcMs + 45_000L, Timeframe.M5))
        val h4Ms = com.example.data.candleBucketStartMillis(utcMs, Timeframe.H4)
        assertEquals("2026-12-22 12:00:00", com.example.data.formatCandleUtcDatetime(h4Ms, Timeframe.H4))
    }

    @Test
    fun liveTickUpdatesCurrentCandleRollsContiguousBarAndNoFakeGapCandles() = runBlocking {
        val baseUtc = 1797943200_000L // 2026-12-22 12:40:00 UTC (exact M5 boundary)
        var fakeNow = baseUtc + 30_000L
        val requestedTimezones = mutableListOf<String>()
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { _, interval, _, timezone, _ ->
                requestedTimezones.add(timezone)
                val tf = if (interval == "15min") Timeframe.M15 else Timeframe.M5
                val tfMs = if (tf == Timeframe.M15) 15 * 60_000L else 5 * 60_000L
                val values = (0 until 60).map { i ->
                    val idx = 59 - i
                    val ts = baseUtc - (59 - idx) * tfMs
                    val close = 2650.0 + idx * 0.4
                    TimeSeriesValue(
                        datetime = com.example.data.formatCandleUtcDatetime(ts, tf),
                        open = (close - 0.3).toString(),
                        high = (close + 1.2).toString(),
                        low = (close - 1.2).toString(),
                        close = close.toString(),
                        volume = (100 + idx).toString(),
                    )
                }
                TimeSeriesResponse(status = "ok", values = values)
            },
        )
        val repo = MarketRepository(api = fakeApi, clock = { fakeNow }, enableTradingViewXauUsd = false)
        val first = repo.scanSymbol("XAUUSD", Timeframe.M5, listOf("K1", "K2")) as ScanResult.Success
        assertTrue(requestedTimezones.all { it == "UTC" })
        val initialCandles = first.snapshot.chartData!!.candles
        assertEquals(60, initialCandles.size)

        // Same M5 candle -> updates current candle high/close live without requiring full series reload
        val sameBarTick = repo.applyLiveTick("XAUUSD", Timeframe.M5, 2690.50, nowMillis = baseUtc + 45_000L)
        assertNotNull(sameBarTick)
        assertFalse(sameBarTick!!.needsSeriesRefresh)
        assertEquals(2690.50, sameBarTick.snapshot.price, 0.001)
        assertEquals(2690.50, sameBarTick.snapshot.chartData!!.candles.last().close, 0.001)
        assertEquals(2690.50, sameBarTick.snapshot.chartData.candles.last().high, 0.001)
        assertEquals(60, sameBarTick.snapshot.chartData.candles.size)

        // Next M5 bar (+5m) -> NEVER fabricates a fake candle; preserves closed history OHLC & triggers real server refresh
        val nextBarTick = repo.applyLiveTick("XAUUSD", Timeframe.M5, 2691.25, nowMillis = baseUtc + 5 * 60_000L + 5_000L)
        assertNotNull(nextBarTick)
        assertTrue(nextBarTick!!.needsSeriesRefresh)
        assertEquals(60, nextBarTick.snapshot.chartData!!.candles.size)
        assertEquals(2691.25, nextBarTick.snapshot.price, 0.001)
        assertEquals("2026-12-22 12:40:00", nextBarTick.snapshot.chartData.candles.last().datetime)
        assertEquals(2690.50, nextBarTick.snapshot.chartData.candles.last().close, 0.001)

        // Closed-market gap (> 2x timeframe) -> also never fabricates fake candle & requests server refresh
        val gapTick = repo.applyLiveTick("XAUUSD", Timeframe.M5, 2700.00, nowMillis = baseUtc + 5 * 60 * 60_000L)
        assertNotNull(gapTick)
        assertTrue(gapTick!!.needsSeriesRefresh)
        assertEquals(60, gapTick.snapshot.chartData!!.candles.size)
        assertEquals(2700.00, gapTick.snapshot.price, 0.001)
    }

    @Test
    fun candleCountdownFormatsRemainingMinutesAndSeconds() {
        val m5StartUtc = com.example.data.candleBucketStartMillis(1797943200_000L, Timeframe.M5)
        assertEquals("05:00", com.example.data.formatCandleCountdown(Timeframe.M5, m5StartUtc))
        assertEquals("04:59", com.example.data.formatCandleCountdown(Timeframe.M5, m5StartUtc + 1_000L))
        assertEquals("00:01", com.example.data.formatCandleCountdown(Timeframe.M5, m5StartUtc + 299_000L))

        val m1StartUtc = com.example.data.candleBucketStartMillis(m5StartUtc, Timeframe.M1)
        assertEquals("01:00", com.example.data.formatCandleCountdown(Timeframe.M1, m1StartUtc))
        assertEquals("00:42", com.example.data.formatCandleCountdown(Timeframe.M1, m1StartUtc + 18_000L))

        val m15StartUtc = com.example.data.candleBucketStartMillis(m5StartUtc, Timeframe.M15)
        assertEquals("14:30", com.example.data.formatCandleCountdown(Timeframe.M15, m15StartUtc + 30_000L))

        val h1StartUtc = com.example.data.candleBucketStartMillis(m5StartUtc, Timeframe.H1)
        assertEquals("59:15", com.example.data.formatCandleCountdown(Timeframe.H1, h1StartUtc + 45_000L))
    }

    @Test
    fun xauusdUsesTradingViewFeedWithSameFeedPriceCandleAndSignal() = runBlocking {
        var tdXauCalls = 0
        val fakeApi = object : TwelveDataApi {
            override suspend fun getTimeSeries(
                symbol: String,
                interval: String,
                outputSize: Int,
                timezone: String,
                apiKey: String,
            ): TimeSeriesResponse {
                tdXauCalls++
                // Divergent Twelve Data commodity quote (3601.27) must NOT be mixed into XAUUSD
                val values = (0 until 60).map { i ->
                    val idx = 59 - i
                    val close = 3598.0 + idx * 0.0555
                    TimeSeriesValue(
                        datetime = "2026-12-22 10:${idx.toString().padStart(2, '0')}:00",
                        open = (close - 0.4).toString(),
                        high = (close + 0.8).toString(),
                        low = (close - 0.8).toString(),
                        close = close.toString(),
                        volume = "100",
                    )
                }
                return TimeSeriesResponse(status = "ok", values = values)
            }

            override suspend fun getLivePrice(symbol: String, apiKey: String): PriceResponse {
                tdXauCalls++
                return PriceResponse(price = "3601.27", status = "ok")
            }
        }

        val tvBaseUtc = 1797943200_000L
        val tvCandles = (0 until 60).map { idx ->
            val ts = tvBaseUtc - (59 - idx) * 60_000L
            val close = if (idx == 59) 3599.28 else 3593.38 + idx * 0.1
            com.example.data.Candle(
                datetime = com.example.data.formatCandleUtcDatetime(ts, Timeframe.M1),
                open = close - 0.15,
                high = close + 0.25,
                low = close - 0.25,
                close = close,
                volume = 250.0 + idx,
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            clock = { tvBaseUtc + 10_000L },
            enableTradingViewXauUsd = true,
            tradingViewXauCandlesOverride = { _, _ -> tvCandles },
            tradingViewXauPriceOverride = { 3599.28 },
        )

        val scanRes = repo.scanSymbol("XAUUSD", Timeframe.M1, listOf("K1", "K2"))
        assertTrue(scanRes is ScanResult.Success)
        val snap = (scanRes as ScanResult.Success).snapshot
        assertEquals(3599.28, snap.price, 0.0001)
        assertEquals(3599.28, snap.chartData!!.candles.last().close, 0.0001)
        assertEquals("XAUUSD must not hit Twelve Data when TradingView succeeds", 0, tdXauCalls)

        val livePrice = repo.fetchLivePrice("XAUUSD", listOf("K1", "K2"))
        assertEquals(3599.28, livePrice ?: 0.0, 0.0001)
        assertEquals("Live XAUUSD tick must stay on TradingView feed", 0, tdXauCalls)

        val tickUpdate = repo.applyLiveTick("XAUUSD", Timeframe.M1, livePrice!!, nowMillis = tvBaseUtc + 12_000L)
        assertNotNull(tickUpdate)
        assertEquals(3599.28, tickUpdate!!.snapshot.price, 0.0001)
        assertEquals(3599.28, tickUpdate.snapshot.chartData!!.candles.last().close, 0.0001)
    }

    @Test
    fun allPairsUseUnifiedTradingViewSpotFeedWhenPreferred() = runBlocking {
        var tdCalls = 0
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { _, _, _, _ ->
                tdCalls++
                sampleTimeSeries()
            },
        )
        val baseUtc = 1797943200_000L
        fun spotCandles(base: Double, tf: Timeframe) = (0 until 60).map { idx ->
            val ts = baseUtc - (59 - idx) * tf.durationMillis()
            val close = base + idx * 0.0005
            com.example.data.Candle(
                datetime = com.example.data.formatCandleUtcDatetime(ts, tf),
                open = close - 0.0002,
                high = close + 0.0004,
                low = close - 0.0004,
                close = close,
                volume = 120.0 + idx,
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            clock = { baseUtc + 10_000L },
            preferTradingViewSpot = true,
            tradingViewCandlesOverride = { sym, tf, _ ->
                when (sym) {
                    "EURUSD" -> spotCandles(1.0800, tf)
                    "XAGUSD" -> spotCandles(31.5000, tf)
                    else -> spotCandles(104.000, tf)
                }
            },
            tradingViewPriceOverride = { sym ->
                when (sym) {
                    "EURUSD" -> 1.1095
                    "XAGUSD" -> 31.5295
                    else -> 104.0295
                }
            },
        )

        val eurRes = repo.scanSymbol("EURUSD", Timeframe.M5, listOf("K1", "K2")) as ScanResult.Success
        val xagRes = repo.scanSymbol("XAGUSD", Timeframe.M5, listOf("K1", "K2")) as ScanResult.Success
        assertEquals(0, tdCalls)
        assertEquals(1.1095, eurRes.snapshot.chartData!!.candles.last().close, 0.0001)
        assertEquals(1.1095, repo.fetchLivePrice("EURUSD", listOf("K1", "K2")) ?: 0.0, 0.0001)
        assertEquals(31.5295, xagRes.snapshot.chartData!!.candles.last().close, 0.0001)
        assertEquals(31.5295, repo.fetchLivePrice("XAGUSD", listOf("K1", "K2")) ?: 0.0, 0.0001)
    }

    @Test
    fun tradingViewPacketFramingDecodesMultiPacketsAndQuotes() {
        val json1 = """{"m":"set_auth_token","p":["unauthorized_user_token"]}"""
        val json2 = """{"m":"qsd","p":["qs_1",{"n":"OANDA:XAUUSD","s":"ok","v":{"lp":3599.28}}]}"""
        val pkt1 = "~m~${json1.length}~m~$json1"
        val hb = "~m~4~m~~h~1"
        val pkt2 = "~m~${json2.length}~m~$json2"
        val frames = com.example.data.TradingViewFeed.decodeFrames(pkt1 + hb + pkt2)
        assertEquals(3, frames.size)
        assertEquals(json1, frames[0])
        assertEquals("~h~1", frames[1])
        assertEquals(json2, frames[2])
    }

    @Test
    fun sevenKeysRotateAndScanIntervalsAre18sAnd9s() = runBlocking {
        assertEquals(18_000L, MarketRepository.HOME_AUTO_SCAN_MS)
        assertEquals(9_000L, MarketRepository.PAIR_DETAIL_SCAN_MS)

        val usedKeys = mutableListOf<String>()
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { _, _, _, key ->
                usedKeys.add(key)
                sampleTimeSeries()
            },
        )
        val repo = MarketRepository(api = fakeApi, enableTradingViewXauUsd = false)
        val sevenKeys = listOf("K1", "K2", "K3", "K4", "K5", "K6", "K7")

        repo.scanSymbol("XAUUSD", Timeframe.M5, sevenKeys, forceRefreshLtf = true)
        repo.scanSymbol("GBPUSD", Timeframe.M5, sevenKeys, forceRefreshLtf = true)
        repo.scanSymbol("USDJPY", Timeframe.M5, sevenKeys, forceRefreshLtf = true)
        repo.scanSymbol("AUDUSD", Timeframe.M5, sevenKeys, forceRefreshLtf = true)

        assertEquals(8, usedKeys.size)
        assertTrue("All 7 keys must rotate cleanly, got $usedKeys", usedKeys.containsAll(sevenKeys))
        assertEquals("8th request wraps back to K1", "K1", usedKeys[7])
    }

    @Test
    fun liveTickDoesNotPreventPeriodicServerCandleRefresh() = runBlocking {
        val baseUtc = 1797943200_000L
        var fakeNow = baseUtc + 1_000L
        var fetchCalls = 0
        val fakeApi = FakeTwelveDataApi(
            onTimeSeries = { _, interval, _, _ ->
                fetchCalls++
                val tf = if (interval == "15min") Timeframe.M15 else Timeframe.M5
                val tfMs = if (tf == Timeframe.M15) 15 * 60_000L else 5 * 60_000L
                val values = (0 until 60).map { i ->
                    val idx = 59 - i
                    val ts = baseUtc - (59 - idx) * tfMs
                    val close = 1.1000 + idx * 0.0002
                    TimeSeriesValue(
                        datetime = com.example.data.formatCandleUtcDatetime(ts, tf),
                        open = (close - 0.0001).toString(),
                        high = (close + 0.0003).toString(),
                        low = (close - 0.0003).toString(),
                        close = close.toString(),
                        volume = "100",
                    )
                }
                TimeSeriesResponse(status = "ok", values = values)
            },
        )
        val repo = MarketRepository(api = fakeApi, clock = { fakeNow }, enableTradingViewXauUsd = false)
        repo.scanSymbol("EURUSD", Timeframe.M5, listOf("K1", "K2"), ltfCacheTtlMs = 7_500L)
        assertEquals(2, fetchCalls)

        // Live ticks every second during the next 8 seconds
        for (sec in 2..8) {
            fakeNow = baseUtc + sec * 1_000L
            repo.applyLiveTick("EURUSD", Timeframe.M5, 1.1120 + sec * 0.0001, nowMillis = fakeNow)
        }

        // At +9s (>= 7.5s TTL), server candle refresh MUST fetch updated bars from server rather than returning stale tick cache
        fakeNow = baseUtc + 10_000L
        val refreshed = repo.scanSymbol("EURUSD", Timeframe.M5, listOf("K1", "K2"), ltfCacheTtlMs = 7_500L)
        assertTrue(refreshed is ScanResult.Success)
        assertFalse((refreshed as ScanResult.Success).fromCache)
        assertEquals(3, fetchCalls)
    }

    @Test
    fun signalHistoryAutoResolvesWinAndLossFromLivePriceAndCandles() {
        val createdAt = 1797943200_000L
        val buyPending = com.example.data.SignalHistoryItem(
            id = "h1",
            symbol = "XAUUSD",
            timeframeLabel = "5m",
            signal = SignalType.BUY,
            score = 84,
            entry = 3600.0,
            tp = 3610.0,
            sl = 3594.0,
            createdAtMillis = createdAt,
        )
        val sellPending = com.example.data.SignalHistoryItem(
            id = "h2",
            symbol = "XAUUSD",
            timeframeLabel = "5m",
            signal = SignalType.SELL,
            score = 82,
            entry = 3600.0,
            tp = 3590.0,
            sl = 3606.0,
            createdAtMillis = createdAt,
        )
        val eurusdPending = com.example.data.SignalHistoryItem(
            id = "h3",
            symbol = "EURUSD",
            timeframeLabel = "5m",
            signal = SignalType.BUY,
            score = 78,
            entry = 1.1000,
            tp = 1.1050,
            sl = 1.0970,
            createdAtMillis = createdAt,
        )

        // Price moves to 3610.5 -> BUY hits TP (WIN), SELL hits SL (LOSS), EURUSD unaffected (PENDING)
        val afterMove = com.example.data.evaluateSignalHistoryOutcomes(
            history = listOf(buyPending, sellPending, eurusdPending),
            symbol = "XAUUSD",
            livePrice = 3610.5,
            candles = emptyList(),
            nowMillis = createdAt + 60_000L,
        )
        assertEquals(com.example.data.SignalOutcome.WIN, afterMove[0].outcome)
        assertEquals(3610.0, afterMove[0].resolvedPrice!!, 0.001)
        assertEquals(com.example.data.SignalOutcome.LOSS, afterMove[1].outcome)
        assertEquals(3606.0, afterMove[1].resolvedPrice!!, 0.001)
        assertEquals(com.example.data.SignalOutcome.PENDING, afterMove[2].outcome)
    }

    @Test
    fun apiKeyPoolStatusTracksPriceLimitFailoverAndCooldownExpiry() = runBlocking {
        var fakeNow = 10_000_000L
        val keys = listOf("K1", "K2", "K3", "", "", "", "")
        val fakeApi = object : TwelveDataApi {
            override suspend fun getTimeSeries(
                symbol: String,
                interval: String,
                outputSize: Int,
                timezone: String,
                apiKey: String,
            ): TimeSeriesResponse = sampleTimeSeries()

            override suspend fun getLivePrice(symbol: String, apiKey: String): PriceResponse {
                return if (apiKey == "K1") {
                    PriceResponse(status = "error", code = 429, message = "API limit exceeded")
                } else {
                    PriceResponse(status = "ok", price = "1.1025")
                }
            }
        }
        val repo = MarketRepository(api = fakeApi, clock = { fakeNow }, enableTradingViewXauUsd = false)
        repo.setActiveKeyIndex(0)

        // Live price 429 on K1 must mark K1 limited AND immediately fail over activeKeyIndex to K2 (index 1)
        val price = repo.fetchLivePrice("EURUSD", keys)
        assertEquals(1.1025, price ?: 0.0, 0.0001)

        val duringCooldown = repo.getKeyPoolStatus(keys)
        assertEquals("Primary must fail over to K2 (index 1)", 1, duringCooldown.activeKeyIndex)
        assertTrue("K1 must be marked LIMITED", 0 in duringCooldown.rateLimitedKeyIndices)
        assertFalse("K2 must remain healthy", 1 in duringCooldown.rateLimitedKeyIndices)

        // After cooldown expires (2 minutes later), K1 must automatically clear LIMITED
        fakeNow += 120_000L
        val afterExpiry = repo.getKeyPoolStatus(keys)
        assertTrue("Expired cooldown must clear K1 from LIMITED", afterExpiry.rateLimitedKeyIndices.isEmpty())
        assertEquals(1, afterExpiry.activeKeyIndex)
    }

    @Test
    fun scannerUiStateComputesDynamicPrimaryAndAllSevenSlotStatuses() {
        assertEquals("LIMITED", com.example.data.ApiKeySlotStatus.LIMIT_SES.label)
        assertEquals("ACTIVE", com.example.data.ApiKeySlotStatus.ACTIVE.label)
        assertEquals("READY", com.example.data.ApiKeySlotStatus.READY.label)

        val state = com.example.data.ScannerUiState(
            apiKeys = listOf("k1", "k2", "k3", "k4", "k5", "k6", "k7"),
            activeApiKeyIndex = 0,
            rateLimitedKeyIndices = setOf(0, 2),
        )

        // When K1 (index 0) and K3 (index 2) are limited, effective primary must auto-switch to K2 (index 1)
        assertEquals(1, state.effectivePrimaryKeyIndex)
        assertEquals(com.example.data.ApiKeySlotStatus.LIMIT_SES, state.apiKeySlotStatus(0))
        assertEquals(com.example.data.ApiKeySlotStatus.ACTIVE, state.apiKeySlotStatus(1))
        assertEquals(com.example.data.ApiKeySlotStatus.LIMIT_SES, state.apiKeySlotStatus(2))
        assertEquals(com.example.data.ApiKeySlotStatus.READY, state.apiKeySlotStatus(3))
        assertEquals(com.example.data.ApiKeySlotStatus.READY, state.apiKeySlotStatus(6))
        assertEquals(1, state.activeApiKeyCount)
        assertEquals(4, state.readyApiKeyCount)
        assertEquals(2, state.limitedApiKeyCount)

        // When key 5 (index 4) becomes active via rotation, K5 shows ACTIVE and K1..K4,K6..K7 show READY
        val rotatedState = state.copy(activeApiKeyIndex = 4, rateLimitedKeyIndices = emptySet())
        assertEquals(4, rotatedState.effectivePrimaryKeyIndex)
        assertEquals(com.example.data.ApiKeySlotStatus.READY, rotatedState.apiKeySlotStatus(0))
        assertEquals(com.example.data.ApiKeySlotStatus.ACTIVE, rotatedState.apiKeySlotStatus(4))
        assertEquals(1, rotatedState.activeApiKeyCount)
        assertEquals(6, rotatedState.readyApiKeyCount)
        assertEquals(0, rotatedState.limitedApiKeyCount)

        // Blank slots report EMPTY cleanly
        val partialState = com.example.data.ScannerUiState(
            apiKeys = listOf("", "k2", "", "", "", "", ""),
            activeApiKeyIndex = 0,
            rateLimitedKeyIndices = emptySet(),
        )
        assertEquals(1, partialState.effectivePrimaryKeyIndex)
        assertEquals(com.example.data.ApiKeySlotStatus.EMPTY, partialState.apiKeySlotStatus(0))
        assertEquals(com.example.data.ApiKeySlotStatus.ACTIVE, partialState.apiKeySlotStatus(1))
        assertEquals(0, partialState.readyApiKeyCount)
        assertEquals(0, partialState.limitedApiKeyCount)
    }

    @Test
    fun freshTradingViewScansRotateActiveApiKeyAcrossAllSavedKeys() = runBlocking {
        val baseUtc = 1797943200_000L
        val fakeApi = FakeTwelveDataApi(onTimeSeries = { _, _, _, _ -> sampleTimeSeries() })
        val tvCandles = (0 until 60).map { idx ->
            val ts = baseUtc - (59 - idx) * 300_000L
            val close = 3600.0 + idx * 0.2
            com.example.data.Candle(
                datetime = com.example.data.formatCandleUtcDatetime(ts, Timeframe.M5),
                open = close - 0.1,
                high = close + 0.3,
                low = close - 0.3,
                close = close,
                volume = 200.0 + idx,
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            clock = { baseUtc + 10_000L },
            enableTradingViewXauUsd = true,
            tradingViewXauCandlesOverride = { _, _ -> tvCandles },
            tradingViewXauPriceOverride = { 3611.8 },
        )
        val keys = listOf("K1", "K2", "K3", "", "", "", "")
        repo.setActiveKeyIndex(0)

        val r1 = repo.scanSymbol("XAUUSD", Timeframe.M5, keys, forceRefreshLtf = true) as ScanResult.Success
        val r2 = repo.scanSymbol("XAUUSD", Timeframe.M5, keys, forceRefreshLtf = true) as ScanResult.Success
        val r3 = repo.scanSymbol("XAUUSD", Timeframe.M5, keys, forceRefreshLtf = true) as ScanResult.Success

        assertEquals(1, r1.activeKeyIndex) // rotated K1 -> K2
        assertEquals(2, r2.activeKeyIndex) // rotated K2 -> K3
        assertEquals(0, r3.activeKeyIndex) // wrapped  K3 -> K1
    }

    @Test
    fun strictModeRejectsInvalidApiKeyWithoutFallingBackToTradingViewOrYahoo() = runBlocking {
        var tvCalled = false
        var yahooCalled = false
        val fakeApi = object : TwelveDataApi {
            override suspend fun getTimeSeries(
                symbol: String,
                interval: String,
                outputSize: Int,
                timezone: String,
                apiKey: String,
            ): TimeSeriesResponse = TimeSeriesResponse(
                status = "error",
                code = 401,
                message = "**apikey** parameter is incorrect or not specified.",
            )

            override suspend fun getLivePrice(symbol: String, apiKey: String): PriceResponse = PriceResponse(
                status = "error",
                code = 401,
                message = "**apikey** parameter is incorrect or not specified.",
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            enableTradingViewXauUsd = true,
            preferTradingViewSpot = true,
            strictApiKeyValidation = true,
            tradingViewXauCandlesOverride = { _, _ ->
                tvCalled = true
                emptyList()
            },
            tradingViewCandlesOverride = { _, _, _ ->
                tvCalled = true
                emptyList()
            },
            yahooDxyCandlesOverride = {
                yahooCalled = true
                emptyList()
            },
        )

        val keys = listOf("WRONG_KEY_1", "WRONG_KEY_2")
        val validation = repo.validateApiKeys(keys)
        assertTrue(validation.allInvalid)
        assertEquals("Invalid API Key", validation.errorMessage)
        assertEquals(setOf(0, 1), validation.invalidKeyIndices)

        val xauRes = repo.scanSymbol("XAUUSD", Timeframe.M5, keys)
        assertTrue("Expected InvalidApiKey for XAUUSD, got $xauRes", xauRes is ScanResult.InvalidApiKey)
        assertEquals("Invalid API Key", (xauRes as ScanResult.InvalidApiKey).message)

        val dxyRes = repo.scanSymbol("DXY", Timeframe.M5, keys)
        assertTrue("Expected InvalidApiKey for DXY, got $dxyRes", dxyRes is ScanResult.InvalidApiKey)
        assertFalse("TradingView fallback must NOT run when API key is invalid", tvCalled)
        assertFalse("Yahoo fallback must NOT run when API key is invalid", yahooCalled)
        assertNull(repo.fetchLivePrice("XAUUSD", keys))
    }

    @Test
    fun snapshotsReportAccurateRealPriceSourceLabels() = runBlocking {
        val fakeApi = FakeTwelveDataApi(onTimeSeries = { _, _, _, _ -> sampleTimeSeries() })
        val tdRepo = MarketRepository(api = fakeApi, strictApiKeyValidation = true)
        val tdRes = tdRepo.scanSymbol("EURUSD", Timeframe.M5, listOf("VALID_KEY")) as ScanResult.Success
        assertEquals("Twelve Data", tdRes.snapshot.priceSource)

        val invalidState = com.example.data.ScannerUiState(
            apiKeys = listOf("bad1", "bad2", "", "", "", "", ""),
            invalidApiKeyIndices = setOf(0, 1),
            apiKeyError = "Invalid API Key",
        )
        assertTrue(invalidState.hasInvalidApiKeyOnly)
        assertFalse(invalidState.isSystemGlowOn)
        assertEquals(-1, invalidState.effectivePrimaryKeyIndex)
        assertEquals(com.example.data.ApiKeySlotStatus.INVALID, invalidState.apiKeySlotStatus(0))
        assertEquals(2, invalidState.invalidApiKeyCount)
    }

    @Test
    fun strictModeUsesTradingViewPrimaryForGoldWhenApiKeyIsValid() = runBlocking {
        val tvRequested = mutableListOf<Timeframe>()
        val fakeApi = FakeTwelveDataApi(onTimeSeries = { _, _, _, _ -> sampleTimeSeries() })
        val tvCandles = (0 until 60).map { i ->
            val close = 2660.0 + i * 0.5
            com.example.data.Candle(
                datetime = "2026-12-27 10:${i.toString().padStart(2, '0')}:00",
                open = close - 0.25,
                high = close + 0.8,
                low = close - 0.8,
                close = close,
                volume = 250.0 + i,
            )
        }
        val repo = MarketRepository(
            api = fakeApi,
            enableTradingViewXauUsd = true,
            preferTradingViewSpot = false,
            strictApiKeyValidation = true,
            tradingViewXauCandlesOverride = { tf, _ ->
                tvRequested.add(tf)
                tvCandles
            },
            tradingViewXauPriceOverride = { 2690.5 },
        )

        val keys = listOf("VALID_KEY")
        val m1 = repo.scanSymbol("XAUUSD", Timeframe.M1, keys) as ScanResult.Success
        val m5 = repo.scanSymbol("XAUUSD", Timeframe.M5, keys) as ScanResult.Success

        assertEquals("TradingView", m1.snapshot.priceSource)
        assertEquals("TradingView", m5.snapshot.priceSource)
        assertTrue(tvRequested.contains(Timeframe.M1))
        assertTrue(tvRequested.contains(Timeframe.M5))
        assertEquals(2690.5, repo.fetchLivePrice("XAUUSD", keys)!!, 0.001)
    }

    private fun red(argb: Int): Int = (argb ushr 16) and 0xFF
    private fun green(argb: Int): Int = (argb ushr 8) and 0xFF
    private fun blue(argb: Int): Int = argb and 0xFF
    private fun luminance(argb: Int): Double = 0.2126 * red(argb) + 0.7152 * green(argb) + 0.0722 * blue(argb)

    private fun sampleTimeSeries(): TimeSeriesResponse {
        // Newest-first list (Twelve Data returns newest first, repo reverses)
        val values = (0 until 60).map { i ->
            val idx = 59 - i
            val close = 2650.0 + idx * 0.4
            TimeSeriesValue(
                datetime = "2026-12-22 10:${idx.toString().padStart(2, '0')}:00",
                open = (close - 0.3).toString(),
                high = (close + 1.2).toString(),
                low = (close - 1.2).toString(),
                close = close.toString(),
                volume = (100 + idx).toString(),
            )
        }
        return TimeSeriesResponse(status = "ok", values = values)
    }

    private class FakeTwelveDataApi(
        private val onTimeSeries: (symbol: String, interval: String, outputSize: Int, timezone: String, apiKey: String) -> TimeSeriesResponse,
    ) : TwelveDataApi {
        constructor(
            onTimeSeries: (symbol: String, interval: String, outputSize: Int, apiKey: String) -> TimeSeriesResponse,
        ) : this({ symbol, interval, outputSize, _, apiKey -> onTimeSeries(symbol, interval, outputSize, apiKey) })

        override suspend fun getTimeSeries(
            symbol: String,
            interval: String,
            outputSize: Int,
            timezone: String,
            apiKey: String,
        ): TimeSeriesResponse = onTimeSeries(symbol, interval, outputSize, timezone, apiKey)

        override suspend fun getLivePrice(symbol: String, apiKey: String): PriceResponse =
            PriceResponse(price = "2655.50", status = "ok")
    }
}
