package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import retrofit2.HttpException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

sealed interface ScanResult {
    data class Success(
        val snapshot: MarketSnapshot,
        val activeKeyIndex: Int,
        val rateLimitedKeyIndices: Set<Int>,
        val fromCache: Boolean = false,
    ) : ScanResult

    data class RateLimited(
        val message: String = "API limit, waiting",
        val rateLimitedKeyIndices: Set<Int>,
    ) : ScanResult

    data class InvalidApiKey(
        val message: String = "Invalid API Key",
        val invalidKeyIndices: Set<Int>,
    ) : ScanResult

    data class Error(val message: String) : ScanResult
}

data class ApiKeyValidationResult(
    val validKeyIndices: Set<Int>,
    val invalidKeyIndices: Set<Int>,
    val allInvalid: Boolean,
    val errorMessage: String? = null,
)

data class LiveTickUpdateResult(
    val snapshot: MarketSnapshot,
    val needsSeriesRefresh: Boolean,
)

/**
 * Fetches candles and live ticks from Twelve Data (with Yahoo Finance fallback for DXY / XAGUSD):
 * - True round-robin rotation across up to 5 API keys on EVERY request + automatic 429 failover
 * - Adaptive scan speed scaling automatically when only 1-4 keys are configured
 * - 5-minute caching for HTF confirmation candles and stale-cache fallback
 * - Exact UTC timestamps and unified live price -> candle -> SignalEngine updates
 */
class MarketRepository(
    private val api: TwelveDataApi = TwelveDataApi.create(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val yahooDxyCandlesOverride: (suspend (Timeframe) -> List<Candle>?)? = null,
    private val yahooDxyPriceOverride: (suspend () -> Double?)? = null,
    private val yahooXagCandlesOverride: (suspend (Timeframe) -> List<Candle>?)? = null,
    private val yahooXagPriceOverride: (suspend () -> Double?)? = null,
    private val enableTradingViewXauUsd: Boolean = true,
    private val tradingViewXauCandlesOverride: (suspend (Timeframe, Int) -> List<Candle>?)? = null,
    private val tradingViewXauPriceOverride: (suspend () -> Double?)? = null,
    private val yahooTickerCandlesOverride: (suspend (String, Timeframe) -> List<Candle>?)? = null,
    private val yahooTickerPriceOverride: (suspend (String) -> Double?)? = null,
    private val preferTradingViewSpot: Boolean = false,
    private val tradingViewCandlesOverride: (suspend (String, Timeframe, Int) -> List<Candle>?)? = null,
    private val tradingViewPriceOverride: (suspend (String) -> Double?)? = null,
    private val strictApiKeyValidation: Boolean = false,
) {
    private enum class FeedSource(val displayLabel: String) {
        TRADINGVIEW("TradingView"),
        TWELVEDATA("Twelve Data"),
        YAHOO("Yahoo Finance"),
    }

    private data class CachedSeries(
        val candles: List<Candle>,
        val fetchedAtMillis: Long,
        val serverFetchedAtMillis: Long = fetchedAtMillis,
    )

    private val htfCache = ConcurrentHashMap<String, CachedSeries>()
    private val ltfCache = ConcurrentHashMap<String, CachedSeries>()
    private val m1MomentumCache = ConcurrentHashMap<String, CachedSeries>()
    private val analysisM5Cache = ConcurrentHashMap<String, CachedSeries>()
    private val activeKeyIdx = AtomicInteger(0)
    private val roundRobinCounter = AtomicInteger(0)
    private val keyCooldownUntil = ConcurrentHashMap<String, Long>()
    private val priceKeyCooldownUntil = ConcurrentHashMap<String, Long>()
    private val invalidKeys = ConcurrentHashMap.newKeySet<String>()
    private val validatedKeys = ConcurrentHashMap.newKeySet<String>()
    private val yahooFallbackOnlySymbols = ConcurrentHashMap.newKeySet<String>()
    private val symbolCandleSource = ConcurrentHashMap<String, FeedSource>()
    private val tradingViewFeed = TradingViewFeed(clock)
    private val yahooClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    companion object {
        const val CACHE_TTL_MS = 5 * 60 * 1000L // 5 minutes cache TTL
        const val HTF_CACHE_TTL_MS = 5 * 60 * 1000L // 5 minutes HTF confirmation cache
        const val SCAN_TIMEOUT_MS = 8_000L
        const val HOME_AUTO_SCAN_MS = 18_000L // Main page auto scan fixed at 18 seconds
        const val PAIR_DETAIL_SCAN_MS = 9_000L // Pair page candle refresh every 9 seconds
        private const val LTF_OUTPUT_SIZE = 210
        private const val HTF_OUTPUT_SIZE = 80
        private const val KEY_COOLDOWN_MS = 65_000L

        /** Gold background auto-scan interval: 10s with 5 keys, auto-slows down when fewer keys are set. */
        fun goldIntervalMs(validKeyCount: Int): Long = when {
            validKeyCount >= 5 -> 10_000L
            validKeyCount == 4 -> 12_000L
            validKeyCount == 3 -> 16_000L
            validKeyCount == 2 -> 24_000L
            else -> 36_000L
        }

        /** All other pairs background auto-scan interval: 20s with 5 keys, auto-slows down when fewer keys are set. */
        fun watchlistIntervalMs(validKeyCount: Int): Long = when {
            validKeyCount >= 5 -> 20_000L
            validKeyCount == 4 -> 24_000L
            validKeyCount == 3 -> 32_000L
            validKeyCount == 2 -> 44_000L
            else -> 60_000L
        }

        /** Currently open/selected pair scan interval while viewing: 5s with 5 keys. */
        fun activePairIntervalMs(validKeyCount: Int): Long = when {
            validKeyCount >= 5 -> 5_000L
            validKeyCount == 4 -> 6_000L
            validKeyCount == 3 -> 8_000L
            validKeyCount == 2 -> 12_000L
            else -> 20_000L
        }

        /** Adaptive delay between sequential uncached pairs based on configured API key count. */
        fun pairDelayMs(validKeyCount: Int): Long = when {
            validKeyCount >= 5 -> 250L
            validKeyCount == 4 -> 350L
            validKeyCount == 3 -> 700L
            validKeyCount == 2 -> 1_200L
            else -> 2_000L
        }
    }

    fun isCacheFresh(symbol: String, timeframe: Timeframe): Boolean {
        val normalized = SymbolCatalog.canonical(symbol)
        val htf = timeframe.higherTimeframe()
        val now = clock()
        val ltfFresh = ltfCache["$normalized|${timeframe.apiInterval}"]?.let { (now - it.serverFetchedAtMillis) < CACHE_TTL_MS } == true
        val htfFresh = htf == timeframe ||
            htfCache["$normalized|${htf.apiInterval}"]?.let { (now - it.serverFetchedAtMillis) < HTF_CACHE_TTL_MS } == true
        return ltfFresh && htfFresh
    }

    fun getPriceSourceLabel(symbol: String): String {
        val normalized = SymbolCatalog.canonical(symbol)
        return symbolCandleSource[normalized]?.displayLabel.orEmpty()
    }

    fun isTradingViewSource(symbol: String): Boolean {
        val normalized = SymbolCatalog.canonical(symbol)
        val locked = symbolCandleSource[normalized]
        if (locked != null) return locked == FeedSource.TRADINGVIEW
        return enableTradingViewXauUsd &&
            TradingViewFeed.toTvTickers(normalized).isNotEmpty() &&
            (normalized == "XAUUSD" || preferTradingViewSpot)
    }

    private fun isInvalidApiKeyError(code: Int?, message: String?): Boolean {
        if (code == 401) return true
        val lower = message.orEmpty().lowercase()
        return lower.contains("apikey") ||
            lower.contains("api key") ||
            lower.contains("invalid api") ||
            lower.contains("incorrect") ||
            lower.contains("unauthorized") ||
            lower.contains("not specified")
    }

    private fun currentInvalidIndices(validIndexed: List<Pair<Int, String>>): Set<Int> =
        validIndexed.filter { (_, key) -> key in invalidKeys }.map { it.first }.toSet()

    private fun hasAnyValidatedKey(validIndexed: List<Pair<Int, String>>): Boolean =
        validIndexed.any { (_, key) -> key in validatedKeys && key !in invalidKeys }

    /**
     * Explicitly validates saved Twelve Data API keys before running any scan or fallback feed.
     * HTTP 401 / invalid apikey errors mark the slot INVALID.
     * Rate-limit (429) responses still prove the key is recognized/valid by Twelve Data.
     */
    suspend fun validateApiKeys(apiKeys: List<String>): ApiKeyValidationResult {
        val validIndexed = apiKeys.mapIndexedNotNull { idx, key ->
            val trimmed = key.trim()
            if (trimmed.isNotEmpty()) idx to trimmed else null
        }
        if (validIndexed.isEmpty()) {
            return ApiKeyValidationResult(
                validKeyIndices = emptySet(),
                invalidKeyIndices = emptySet(),
                allInvalid = false,
                errorMessage = "Add Twelve Data API key in Settings",
            )
        }

        val validOut = mutableSetOf<Int>()
        val invalidOut = mutableSetOf<Int>()
        for ((slotIdx, key) in validIndexed) {
            when {
                key in invalidKeys -> {
                    invalidOut.add(slotIdx)
                }
                key in validatedKeys -> {
                    validOut.add(slotIdx)
                }
                else -> {
                    val outcome = try {
                        val resp = api.getLivePrice(symbol = "EUR/USD", apiKey = key)
                        val lowerMsg = resp.message.orEmpty().lowercase()
                        when {
                            isInvalidApiKeyError(resp.code, resp.message) -> false
                            resp.code == 429 ||
                                lowerMsg.contains("limit") ||
                                lowerMsg.contains("credit") ||
                                lowerMsg.contains("per minute") ||
                                lowerMsg.contains("exceeded") -> true
                            resp.status == "ok" && resp.price?.toDoubleOrNull() != null -> true
                            resp.status == "error" -> null
                            else -> true
                        }
                    } catch (e: HttpException) {
                        when (e.code()) {
                            401 -> false
                            429 -> true
                            else -> null
                        }
                    } catch (_: Exception) {
                        null
                    }
                    when (outcome) {
                        false -> {
                            invalidKeys.add(key)
                            validatedKeys.remove(key)
                            invalidOut.add(slotIdx)
                        }
                        true -> {
                            validatedKeys.add(key)
                            invalidKeys.remove(key)
                            validOut.add(slotIdx)
                        }
                        null -> {
                            // Network or transient issue: do not mark invalid
                        }
                    }
                }
            }
        }
        val allInvalid = validIndexed.isNotEmpty() && invalidOut.size == validIndexed.size
        return ApiKeyValidationResult(
            validKeyIndices = validOut,
            invalidKeyIndices = invalidOut,
            allInvalid = allInvalid,
            errorMessage = if (allInvalid) "Invalid API Key" else null,
        )
    }

    suspend fun scanSymbol(
        symbol: String,
        timeframe: Timeframe,
        apiKeys: List<String>,
        forceRefreshLtf: Boolean = false,
        ltfCacheTtlMs: Long = CACHE_TTL_MS,
        dxyTrend: TrendDirection? = null,
        us100Trend: TrendDirection? = null,
        m1MomentumDirection: TrendDirection? = null,
    ): ScanResult {
        val normalized = SymbolCatalog.canonical(symbol)

        val validIndexed = apiKeys.mapIndexed { idx, key -> idx to key.trim() }.filter { it.second.isNotEmpty() }
        if (strictApiKeyValidation) {
            if (validIndexed.isEmpty()) {
                return ScanResult.Error("Add Twelve Data API key in Settings")
            }
            if (validIndexed.all { it.second in invalidKeys }) {
                return ScanResult.InvalidApiKey("Invalid API Key", currentInvalidIndices(validIndexed))
            }
        }

        val htf = timeframe.higherTimeframe()
        val ltfKey = "$normalized|${timeframe.apiInterval}"
        val htfKey = "$normalized|${htf.apiInterval}"
        val now = clock()

        val cachedLtf = ltfCache[ltfKey]?.takeIf { !forceRefreshLtf && (now - it.serverFetchedAtMillis) < ltfCacheTtlMs }?.candles
        val cachedHtf = if (htf == timeframe) {
            cachedLtf
        } else {
            htfCache[htfKey]?.takeIf { (now - it.serverFetchedAtMillis) < HTF_CACHE_TTL_MS }?.candles
        }

        // Fast path: 100% cache hit -> ZERO API calls, instant response
        if (cachedLtf != null && cachedHtf != null) {
            val snapshot = SignalEngine.evaluate(
                symbol = normalized,
                timeframe = timeframe,
                ltfCandles = cachedLtf,
                htfCandles = cachedHtf,
                fetchedAtMillis = ltfCache[ltfKey]?.fetchedAtMillis ?: now,
                dxyTrend = dxyTrend,
                us100Trend = us100Trend,
                m1MomentumDirection = m1MomentumDirection,
            ).copy(priceSource = getPriceSourceLabel(normalized))
            return ScanResult.Success(
                snapshot = snapshot,
                activeKeyIndex = activeKeyIdx.get(),
                rateLimitedKeyIndices = currentRateLimitedIndices(validIndexed),
                fromCache = true,
            )
        }

        val isDirectYahooMarket = !strictApiKeyValidation && (normalized == "DXY" || normalized == "XAGUSD")
        val yahooTickers = SymbolCatalog.toYahooTickers(normalized)
        val hasYahooFallback = yahooTickers.isNotEmpty()
        val hasExplicitTestOverride = when (normalized) {
            "DXY" -> yahooDxyCandlesOverride != null
            "XAGUSD" -> yahooXagCandlesOverride != null
            else -> false
        } || yahooTickerCandlesOverride != null
        val hasTvPrimary = enableTradingViewXauUsd &&
            TradingViewFeed.toTvTickers(normalized).isNotEmpty() &&
            !hasExplicitTestOverride &&
            (normalized == "XAUUSD" || preferTradingViewSpot)
        if (validIndexed.isEmpty() && (strictApiKeyValidation || (!isDirectYahooMarket && !hasTvPrimary))) {
            return ScanResult.Error("Add Twelve Data API key in Settings")
        }

        // In strict mode, verify unvalidated keys before allowing any symbol fallback (e.g. DXY/XAGUSD) or TradingView primary feed
        if (strictApiKeyValidation && !hasAnyValidatedKey(validIndexed)) {
            val check = validateApiKeys(apiKeys)
            if (check.allInvalid) {
                return ScanResult.InvalidApiKey("Invalid API Key", check.invalidKeyIndices)
            }
        }

        val beforeRrCount = roundRobinCounter.get()
        val apiSymbol = SymbolCatalog.toApiSymbol(normalized)
        val outcome = withTimeoutOrNull(SCAN_TIMEOUT_MS) {
            coroutineScope {
                val ltfDeferred = if (cachedLtf != null) {
                    null
                } else {
                    async {
                        fetchSeriesForSymbol(
                            normalized = normalized,
                            apiSymbol = apiSymbol,
                            timeframe = timeframe,
                            outputSize = LTF_OUTPUT_SIZE,
                            validIndexed = validIndexed,
                            isDirectYahooMarket = isDirectYahooMarket,
                            yahooTickers = yahooTickers,
                            hasTvPrimary = hasTvPrimary,
                        )
                    }
                }
                val htfDeferred = if (htf == timeframe || cachedHtf != null) {
                    null
                } else {
                    async {
                        fetchSeriesForSymbol(
                            normalized = normalized,
                            apiSymbol = apiSymbol,
                            timeframe = htf,
                            outputSize = HTF_OUTPUT_SIZE,
                            validIndexed = validIndexed,
                            isDirectYahooMarket = isDirectYahooMarket,
                            yahooTickers = yahooTickers,
                            hasTvPrimary = hasTvPrimary,
                        )
                    }
                }

                val ltfRes = if (cachedLtf != null) {
                    CandleFetchResult.Ok(cachedLtf)
                } else {
                    ltfDeferred!!.await()
                }
                val htfRes = when {
                    htf == timeframe -> ltfRes
                    cachedHtf != null -> CandleFetchResult.Ok(cachedHtf)
                    else -> htfDeferred!!.await()
                }
                ltfRes to htfRes
            }
        }

        if (outcome == null) {
            val staleLtf = ltfCache[ltfKey]?.candles
            val staleHtf = htfCache[htfKey]?.candles ?: staleLtf
            return if (staleLtf != null && staleHtf != null) {
                ScanResult.Success(
                    snapshot = SignalEngine.evaluate(
                        normalized,
                        timeframe,
                        staleLtf,
                        staleHtf,
                        clock(),
                        dxyTrend = dxyTrend,
                        us100Trend = us100Trend,
                        m1MomentumDirection = m1MomentumDirection,
                    ).copy(priceSource = getPriceSourceLabel(normalized)),
                    activeKeyIndex = activeKeyIdx.get(),
                    rateLimitedKeyIndices = currentRateLimitedIndices(validIndexed),
                    fromCache = true,
                )
            } else {
                ScanResult.Error("Scan timed out (6s), try again")
            }
        }

        val (ltfRes, htfRes) = outcome
        var usedCacheFallback = false

        val resolvedLtf = when (ltfRes) {
            is CandleFetchResult.Ok -> {
                if (cachedLtf == null) {
                    val fetchTs = clock()
                    ltfCache[ltfKey] = CachedSeries(ltfRes.candles, fetchTs, fetchTs)
                }
                ltfRes.candles
            }
            is CandleFetchResult.InvalidApiKey -> {
                return ScanResult.InvalidApiKey(
                    message = ltfRes.message,
                    invalidKeyIndices = currentInvalidIndices(validIndexed),
                )
            }
            is CandleFetchResult.RateLimited -> {
                usedCacheFallback = true
                ltfCache[ltfKey]?.candles ?: return if (isDirectYahooMarket) {
                    ScanResult.Error("$normalized data unavailable")
                } else {
                    ScanResult.RateLimited(
                        message = ltfRes.message,
                        rateLimitedKeyIndices = currentRateLimitedIndices(validIndexed),
                    )
                }
            }
            is CandleFetchResult.Failed -> {
                usedCacheFallback = true
                ltfCache[ltfKey]?.candles ?: return ScanResult.Error(ltfRes.message)
            }
        }

        val resolvedHtf = if (htf == timeframe) {
            resolvedLtf
        } else {
            when (htfRes) {
                is CandleFetchResult.Ok -> {
                    if (cachedHtf == null) {
                        val fetchTs = clock()
                        htfCache[htfKey] = CachedSeries(htfRes.candles, fetchTs, fetchTs)
                    }
                    htfRes.candles
                }
                is CandleFetchResult.InvalidApiKey -> {
                    return ScanResult.InvalidApiKey(
                        message = htfRes.message,
                        invalidKeyIndices = currentInvalidIndices(validIndexed),
                    )
                }
                is CandleFetchResult.RateLimited -> {
                    usedCacheFallback = true
                    htfCache[htfKey]?.candles ?: return if (isDirectYahooMarket) {
                        ScanResult.Error("$normalized data unavailable")
                    } else {
                        ScanResult.RateLimited(
                            message = htfRes.message,
                            rateLimitedKeyIndices = currentRateLimitedIndices(validIndexed),
                        )
                    }
                }
                is CandleFetchResult.Failed -> {
                    usedCacheFallback = true
                    htfCache[htfKey]?.candles ?: return ScanResult.Error(htfRes.message)
                }
            }
        }

        if (timeframe == Timeframe.M1 && resolvedLtf.size >= 4) {
            val fetchTs = clock()
            m1MomentumCache[normalized] = CachedSeries(resolvedLtf, fetchTs, fetchTs)
        } else if (timeframe == Timeframe.M5 && resolvedLtf.size >= 4) {
            val fetchTs = clock()
            analysisM5Cache[normalized] = CachedSeries(resolvedLtf, fetchTs, fetchTs)
        }
        val snapshot = SignalEngine.evaluate(
            symbol = normalized,
            timeframe = timeframe,
            ltfCandles = resolvedLtf,
            htfCandles = resolvedHtf,
            fetchedAtMillis = clock(),
            dxyTrend = dxyTrend,
            us100Trend = us100Trend,
            m1MomentumDirection = m1MomentumDirection,
        ).copy(priceSource = getPriceSourceLabel(normalized))
        if (!usedCacheFallback && validIndexed.size > 1 && roundRobinCounter.get() == beforeRrCount) {
            advanceAssignedActiveSlot(validIndexed)
        }
        return ScanResult.Success(
            snapshot = snapshot,
            activeKeyIndex = activeKeyIdx.get(),
            rateLimitedKeyIndices = currentRateLimitedIndices(validIndexed),
            fromCache = usedCacheFallback,
        )
    }

    /** Advances the assigned active failover key to the next healthy non-limited slot in rotation. */
    private fun advanceAssignedActiveSlot(validIndexed: List<Pair<Int, String>>) {
        if (validIndexed.size <= 1) return
        val limited = currentRateLimitedIndices(validIndexed)
        val healthy = validIndexed.filter { (slotIdx, _) -> slotIdx !in limited }
        if (healthy.isEmpty()) return
        val cur = activeKeyIdx.get()
        val curPos = healthy.indexOfFirst { it.first == cur }
        val nextPos = if (curPos >= 0) (curPos + 1) % healthy.size else 0
        val nextSlot = healthy[nextPos].first
        activeKeyIdx.set(nextSlot)
        val rawIdx = validIndexed.indexOfFirst { it.first == nextSlot }.coerceAtLeast(0)
        roundRobinCounter.set(rawIdx)
    }

    private suspend fun fetchSeriesForSymbol(
        normalized: String,
        apiSymbol: String,
        timeframe: Timeframe,
        outputSize: Int,
        validIndexed: List<Pair<Int, String>>,
        isDirectYahooMarket: Boolean,
        yahooTickers: List<String>,
        hasTvPrimary: Boolean,
    ): CandleFetchResult {
        val hasYahooFallback = yahooTickers.isNotEmpty()
        val tvTickers = TradingViewFeed.toTvTickers(normalized)
        val hasTvSpotSupport = enableTradingViewXauUsd && tvTickers.isNotEmpty()

        if (hasTvPrimary) {
            val tvCandles = runCatching {
                tradingViewCandlesOverride?.invoke(normalized, timeframe, outputSize)
                    ?: (if (normalized == "XAUUSD") tradingViewXauCandlesOverride?.invoke(timeframe, outputSize) else null)
                    ?: tradingViewFeed.fetchCandles(normalized, timeframe, outputSize)
            }.getOrNull()?.let { normalizeAndAlignCandles(it, timeframe) }
            if (!tvCandles.isNullOrEmpty()) {
                symbolCandleSource[normalized] = FeedSource.TRADINGVIEW
                return CandleFetchResult.Ok(tvCandles)
            }
            if (validIndexed.isEmpty() && !hasYahooFallback) {
                return CandleFetchResult.Failed("$normalized TradingView feed unavailable")
            }
        }

        val skipTwelveData = hasYahooFallback && yahooFallbackOnlySymbols.contains(normalized)
        if (validIndexed.isNotEmpty() && !skipTwelveData) {
            val tdResult = fetchCandlesWithFailover(
                apiSymbol = apiSymbol,
                timeframe = timeframe,
                outputSize = outputSize,
                validIndexed = validIndexed,
                allowKeyCooldown = !isDirectYahooMarket,
            )
            if (tdResult is CandleFetchResult.Ok) {
                symbolCandleSource[normalized] = FeedSource.TWELVEDATA
                return tdResult
            }
            if (tdResult is CandleFetchResult.InvalidApiKey) {
                return tdResult
            }
            if (strictApiKeyValidation && !hasAnyValidatedKey(validIndexed)) {
                return tdResult
            }
            if (!hasYahooFallback && !hasTvSpotSupport) {
                return tdResult
            }
            if (tdResult is CandleFetchResult.RateLimited && !isDirectYahooMarket) {
                return tdResult
            }
            if (tdResult is CandleFetchResult.Failed) {
                val lower = tdResult.message.lowercase()
                if (lower.contains("plan") || lower.contains("pro") || lower.contains("grow") ||
                    lower.contains("symbol") || lower.contains("available") || lower.contains("not found") ||
                    lower.contains("no candle") || lower.contains("404") || lower.contains("403")
                ) {
                    yahooFallbackOnlySymbols.add(normalized)
                } else if (strictApiKeyValidation) {
                    return tdResult
                }
            }
        } else if (strictApiKeyValidation && !hasAnyValidatedKey(validIndexed)) {
            return if (validIndexed.isEmpty()) {
                CandleFetchResult.Failed("Add Twelve Data API key in Settings")
            } else {
                CandleFetchResult.InvalidApiKey("Invalid API Key")
            }
        } else if (!hasYahooFallback && !hasTvSpotSupport) {
            return CandleFetchResult.Failed("Add Twelve Data API key in Settings")
        }

        // Honor explicit test overrides cleanly when present
        val overrideCandles = runCatching {
            when (normalized) {
                "DXY" -> yahooDxyCandlesOverride?.invoke(timeframe)
                "XAGUSD" -> yahooXagCandlesOverride?.invoke(timeframe)
                else -> null
            } ?: yahooTickerCandlesOverride?.invoke(normalized, timeframe)
        }.getOrNull()?.let { normalizeAndAlignCandles(it, timeframe) }
        if (!overrideCandles.isNullOrEmpty()) {
            symbolCandleSource[normalized] = FeedSource.YAHOO
            return CandleFetchResult.Ok(overrideCandles)
        }

        // Prefer TradingView spot OHLC (OANDA/TVC/FX/BITSTAMP) over Yahoo Futures so candle shapes match Quotex/Pocket Option
        if (hasTvSpotSupport && !hasTvPrimary) {
            val tvSpotCandles = runCatching {
                tradingViewFeed.fetchCandles(normalized, timeframe, outputSize)
            }.getOrNull()?.let { normalizeAndAlignCandles(it, timeframe) }
            if (!tvSpotCandles.isNullOrEmpty()) {
                symbolCandleSource[normalized] = FeedSource.TRADINGVIEW
                return CandleFetchResult.Ok(tvSpotCandles)
            }
        }

        // Final fallback to Yahoo Finance when Twelve Data and TradingView do not cover the ticker
        val yahooCandles = runCatching {
            var found: List<Candle>? = null
            for (ticker in yahooTickers) {
                val list = fetchYahooTickerCandles(ticker, timeframe)
                if (!list.isNullOrEmpty()) {
                    found = list
                    break
                }
            }
            found
        }.getOrNull()?.let { normalizeAndAlignCandles(it, timeframe) }
        return if (!yahooCandles.isNullOrEmpty()) {
            symbolCandleSource[normalized] = FeedSource.YAHOO
            CandleFetchResult.Ok(yahooCandles)
        } else {
            CandleFetchResult.Failed("$normalized unavailable (feed error)")
        }
    }

    suspend fun fetchLivePrice(symbol: String, apiKeys: List<String>): Double? {
        val normalized = SymbolCatalog.canonical(symbol)
        val validIndexed = apiKeys.mapIndexed { idx, key -> idx to key.trim() }.filter { it.second.isNotEmpty() }
        if (strictApiKeyValidation && (validIndexed.isEmpty() || !hasAnyValidatedKey(validIndexed))) {
            return null
        }
        val lockedSource = symbolCandleSource[normalized]
        val hasTvSupport = enableTradingViewXauUsd && TradingViewFeed.toTvTickers(normalized).isNotEmpty()
        val hasExplicitPriceOverride = when (normalized) {
            "DXY" -> yahooDxyPriceOverride != null
            "XAGUSD" -> yahooXagPriceOverride != null
            else -> false
        } || yahooTickerPriceOverride != null
        val useTvLivePrice = lockedSource == FeedSource.TRADINGVIEW ||
            (hasTvSupport && !hasExplicitPriceOverride && lockedSource == null && (normalized == "XAUUSD" || preferTradingViewSpot))
        if (useTvLivePrice) {
            val tvPrice = runCatching {
                tradingViewPriceOverride?.invoke(normalized)
                    ?: (if (normalized == "XAUUSD") tradingViewXauPriceOverride?.invoke() else null)
                    ?: tradingViewFeed.fetchLivePrice(normalized)
            }.getOrNull()
            if (tvPrice != null || lockedSource == FeedSource.TRADINGVIEW) {
                return tvPrice
            }
        }

        val isDirectYahooMarket = !strictApiKeyValidation && (normalized == "DXY" || normalized == "XAGUSD")
        val yahooTickers = SymbolCatalog.toYahooTickers(normalized)
        val hasYahooFallback = yahooTickers.isNotEmpty()
        val allowTwelveData = lockedSource != FeedSource.YAHOO &&
            validIndexed.isNotEmpty() &&
            !(hasYahooFallback && yahooFallbackOnlySymbols.contains(normalized))

        if (allowTwelveData) {
            val apiSymbol = SymbolCatalog.toApiSymbol(normalized)
            val now = clock()
            for ((slotIdx, key) in nextRotatedOrder(validIndexed)) {
                if (key in invalidKeys) continue
                val candleCooldown = keyCooldownUntil[key] ?: 0L
                val tickCooldown = priceKeyCooldownUntil[key] ?: 0L
                if (!isDirectYahooMarket && (now < candleCooldown || now < tickCooldown)) continue
                val res = runCatching {
                    val resp = api.getLivePrice(symbol = apiSymbol, apiKey = key)
                    val lowerMsg = resp.message.orEmpty().lowercase()
                    val isInvalidKey = isInvalidApiKeyError(resp.code, resp.message)
                    val isRateLimited = !isInvalidKey && (resp.code == 429 ||
                        lowerMsg.contains("limit") ||
                        lowerMsg.contains("credit") ||
                        lowerMsg.contains("per minute") ||
                        lowerMsg.contains("exceeded"))
                    if (isInvalidKey) {
                        invalidKeys.add(key)
                        validatedKeys.remove(key)
                        null
                    } else if (isRateLimited) {
                        validatedKeys.add(key)
                        invalidKeys.remove(key)
                        if (!isDirectYahooMarket) {
                            priceKeyCooldownUntil[key] = clock() + KEY_COOLDOWN_MS
                            val curNow = clock()
                            val nextSlot = validIndexed.firstOrNull { (candIdx, candKey) ->
                                candIdx != slotIdx &&
                                    candKey !in invalidKeys &&
                                    curNow >= (keyCooldownUntil[candKey] ?: 0L) &&
                                    curNow >= (priceKeyCooldownUntil[candKey] ?: 0L)
                            }?.first
                            if (nextSlot != null) activeKeyIdx.set(nextSlot)
                        }
                        null
                    } else if (resp.status == "error") {
                        if (hasYahooFallback && (
                                lowerMsg.contains("plan") ||
                                    lowerMsg.contains("pro") ||
                                    lowerMsg.contains("grow") ||
                                    lowerMsg.contains("symbol") ||
                                    lowerMsg.contains("available") ||
                                    lowerMsg.contains("not found") ||
                                    resp.code == 403 ||
                                    resp.code == 404
                                )
                        ) {
                            yahooFallbackOnlySymbols.add(normalized)
                        }
                        null
                    } else {
                        activeKeyIdx.set(slotIdx)
                        invalidKeys.remove(key)
                        validatedKeys.add(key)
                        priceKeyCooldownUntil.remove(key)
                        resp.price?.toDoubleOrNull()?.takeIf { it > 0.0 }
                    }
                }.onFailure { err ->
                    if (err is HttpException && err.code() == 401) {
                        invalidKeys.add(key)
                        validatedKeys.remove(key)
                    }
                }.getOrNull()
                if (res != null) return res
                if (hasYahooFallback && yahooFallbackOnlySymbols.contains(normalized)) break
            }
        }
        if (lockedSource == FeedSource.TWELVEDATA) return null
        if (strictApiKeyValidation && !hasAnyValidatedKey(validIndexed)) return null
        if (!hasYahooFallback && !hasTvSupport) return null
        if (lockedSource != FeedSource.YAHOO && validIndexed.isNotEmpty() && !yahooFallbackOnlySymbols.contains(normalized)) {
            return null
        }

        val overridePrice = runCatching {
            when (normalized) {
                "DXY" -> yahooDxyPriceOverride?.invoke()
                "XAGUSD" -> yahooXagPriceOverride?.invoke()
                else -> null
            } ?: yahooTickerPriceOverride?.invoke(normalized)
        }.getOrNull()
        if (overridePrice != null) return overridePrice

        if (hasTvSupport && lockedSource != FeedSource.YAHOO) {
            val tvSpotPrice = runCatching { tradingViewFeed.fetchLivePrice(normalized) }.getOrNull()
            if (tvSpotPrice != null) return tvSpotPrice
        }

        return runCatching {
            var found: Double? = null
            for (ticker in yahooTickers) {
                val px = fetchYahooTickerLivePrice(ticker)
                if (px != null) {
                    found = px
                    break
                }
            }
            found
        }.getOrNull()
    }

    /**
     * Applies a real-time price tick from the live API feed into cached LTF/HTF candles,
     * rolling to a new timeframe bucket only across contiguous real-time bar transitions,
     * and recomputes the full SignalEngine snapshot so price, candle, and signal stay in sync.
     */
    fun applyLiveTick(
        symbol: String,
        timeframe: Timeframe,
        livePrice: Double,
        nowMillis: Long = clock(),
        dxyTrend: TrendDirection? = null,
        us100Trend: TrendDirection? = null,
        m1MomentumDirection: TrendDirection? = null,
    ): LiveTickUpdateResult? {
        if (livePrice <= 0.0 || livePrice.isNaN() || livePrice.isInfinite()) return null
        val normalized = SymbolCatalog.canonical(symbol)
        val htf = timeframe.higherTimeframe()
        val ltfKey = "$normalized|${timeframe.apiInterval}"
        val htfKey = "$normalized|${htf.apiInterval}"

        val existingEntry = ltfCache[ltfKey] ?: return null
        val existingLtf = existingEntry.candles
        if (existingLtf.size < 35) return null

        val (updatedLtf, needsRefresh) = mergeLiveTickIntoCandles(existingLtf, timeframe, livePrice, nowMillis)
        ltfCache[ltfKey] = CachedSeries(updatedLtf, nowMillis, existingEntry.serverFetchedAtMillis)

        val resolvedHtf = if (htf == timeframe) {
            updatedLtf
        } else {
            val cachedHtfEntry = htfCache[htfKey]
            val cachedHtf = cachedHtfEntry?.candles
            if (!cachedHtf.isNullOrEmpty()) {
                val (updatedHtf, _) = mergeLiveTickIntoCandles(cachedHtf, htf, livePrice, nowMillis)
                htfCache[htfKey] = CachedSeries(
                    candles = updatedHtf,
                    fetchedAtMillis = cachedHtfEntry.fetchedAtMillis,
                    serverFetchedAtMillis = cachedHtfEntry.serverFetchedAtMillis,
                )
                updatedHtf
            } else {
                updatedLtf
            }
        }

        val snapshot = SignalEngine.evaluate(
            symbol = normalized,
            timeframe = timeframe,
            ltfCandles = updatedLtf,
            htfCandles = resolvedHtf,
            fetchedAtMillis = nowMillis,
            dxyTrend = dxyTrend,
            livePriceOverride = livePrice,
            us100Trend = us100Trend,
            m1MomentumDirection = m1MomentumDirection,
        ).copy(priceSource = getPriceSourceLabel(normalized))
        return LiveTickUpdateResult(
            snapshot = snapshot,
            needsSeriesRefresh = needsRefresh,
        )
    }

    /** Re-evaluates cached XAUUSD with updated DXY HTF trend without making network calls. */
    fun reEvaluateCachedGoldWithDxy(
        timeframe: Timeframe,
        dxyTrend: TrendDirection?,
    ): MarketSnapshot? = reEvaluateCachedSymbolWithMacro(
        symbol = SymbolCatalog.PINNED_GOLD,
        timeframe = timeframe,
        dxyTrend = dxyTrend,
        us100Trend = null,
    )

    /** Re-evaluates any cached symbol (e.g. XAUUSD, BTCUSD) with updated macro HTF trends without network calls. */
    fun reEvaluateCachedSymbolWithMacro(
        symbol: String,
        timeframe: Timeframe,
        dxyTrend: TrendDirection?,
        us100Trend: TrendDirection?,
        m1MomentumDirection: TrendDirection? = null,
    ): MarketSnapshot? {
        val normalized = SymbolCatalog.canonical(symbol)
        val ltfEntry = ltfCache["$normalized|${timeframe.apiInterval}"] ?: return null
        if (ltfEntry.candles.size < 35) return null
        val htf = timeframe.higherTimeframe()
        val htfCandles = if (htf == timeframe) {
            ltfEntry.candles
        } else {
            htfCache["$normalized|${htf.apiInterval}"]?.candles ?: ltfEntry.candles
        }
        return SignalEngine.evaluate(
            symbol = normalized,
            timeframe = timeframe,
            ltfCandles = ltfEntry.candles,
            htfCandles = htfCandles,
            fetchedAtMillis = clock(),
            dxyTrend = dxyTrend,
            us100Trend = us100Trend,
            m1MomentumDirection = m1MomentumDirection,
        ).copy(priceSource = getPriceSourceLabel(normalized))
    }

    /**
     * Returns any cached candle series for Candle Analysis (prefers full ltfCache when available).
     */
    fun getCachedCandlesForAnalysis(symbol: String, timeframe: Timeframe): List<Candle>? {
        val normalized = SymbolCatalog.canonical(symbol)
        val full = ltfCache["$normalized|${timeframe.apiInterval}"]?.candles?.takeIf { it.size >= 4 }
        if (full != null) return full
        return when (timeframe) {
            Timeframe.M1 -> m1MomentumCache[normalized]?.candles?.takeIf { it.size >= 4 }
            Timeframe.M5 -> analysisM5Cache[normalized]?.candles?.takeIf { it.size >= 4 }
            else -> null
        }
    }

    /**
     * Quietly fetches up to 40 candles for 1m/5m Candle Analysis without truncating ltfCache.
     * Never throws and returns null when data is unavailable.
     */
    suspend fun fetchCandlesForAnalysis(
        symbol: String,
        timeframe: Timeframe,
        apiKeys: List<String>,
        maxAgeMs: Long = 15_000L,
    ): List<Candle>? {
        return runCatching {
            val normalized = SymbolCatalog.canonical(symbol)
            val now = clock()
            val full = ltfCache["$normalized|${timeframe.apiInterval}"]
                ?.takeIf { (now - it.serverFetchedAtMillis) < maxAgeMs && it.candles.size >= 25 }
                ?.candles
            if (full != null) return@runCatching full

            val sideCache = when (timeframe) {
                Timeframe.M1 -> m1MomentumCache
                Timeframe.M5 -> analysisM5Cache
                else -> null
            }
            val cachedSmall = sideCache?.get(normalized)
                ?.takeIf { (now - it.serverFetchedAtMillis) < maxAgeMs && it.candles.size >= 25 }
                ?.candles
            if (cachedSmall != null) return@runCatching cachedSmall

            val validIndexed = apiKeys.mapIndexed { idx, key -> idx to key.trim() }.filter { it.second.isNotEmpty() }
            if (strictApiKeyValidation && (validIndexed.isEmpty() || !hasAnyValidatedKey(validIndexed))) {
                return@runCatching null
            }
            val yahooTickers = SymbolCatalog.toYahooTickers(normalized)
            val hasExplicitTestOverride = when (normalized) {
                "DXY" -> yahooDxyCandlesOverride != null
                "XAGUSD" -> yahooXagCandlesOverride != null
                else -> false
            } || yahooTickerCandlesOverride != null
            val hasTvPrimary = enableTradingViewXauUsd &&
                TradingViewFeed.toTvTickers(normalized).isNotEmpty() &&
                !hasExplicitTestOverride &&
                (normalized == "XAUUSD" || preferTradingViewSpot)
            if (validIndexed.isEmpty() && (strictApiKeyValidation || (normalized != "DXY" && normalized != "XAGUSD" && !hasTvPrimary && yahooTickers.isEmpty()))) {
                return@runCatching sideCache?.get(normalized)?.candles
                    ?: ltfCache["$normalized|${timeframe.apiInterval}"]?.candles
            }
            val apiSymbol = SymbolCatalog.toApiSymbol(normalized)
            val res = withTimeoutOrNull(3_500L) {
                fetchSeriesForSymbol(
                    normalized = normalized,
                    apiSymbol = apiSymbol,
                    timeframe = timeframe,
                    outputSize = 40,
                    validIndexed = validIndexed,
                    isDirectYahooMarket = true,
                    yahooTickers = yahooTickers,
                    hasTvPrimary = hasTvPrimary,
                )
            }
            if (res is CandleFetchResult.Ok && res.candles.size >= 4) {
                val fetchTs = clock()
                sideCache?.set(normalized, CachedSeries(res.candles, fetchTs, fetchTs))
                res.candles
            } else {
                sideCache?.get(normalized)?.candles
                    ?: ltfCache["$normalized|${timeframe.apiInterval}"]?.candles
            }
        }.getOrNull()
    }

    /**
     * Quietly fetches the last 3 closed 1m candles direction for a symbol before evaluating a 5m signal.
     * Reuses fetchCandlesForAnalysis (40 bars) so 1m momentum and 1m Candle Analysis share one fetch.
     * Never throws and returns null when data is mixed or unavailable.
     */
    suspend fun fetchM1MomentumDirection(
        symbol: String,
        apiKeys: List<String>,
        maxAgeMs: Long = 15_000L,
    ): TrendDirection? {
        val candles = fetchCandlesForAnalysis(symbol, Timeframe.M1, apiKeys, maxAgeMs = maxAgeMs)
        return SignalEngine.resolveLastThreeClosedDirection(candles)
    }

    /**
     * Quietly fetches HTF trend (EMA50 bias) for macro context symbols (DXY, NAS100/US100).
     * Never throws and returns null cleanly when data is unavailable.
     */
    suspend fun fetchMacroHtfTrend(
        symbol: String,
        timeframe: Timeframe,
        apiKeys: List<String>,
    ): TrendDirection? {
        return runCatching {
            val normalized = SymbolCatalog.canonical(symbol)
            val htf = timeframe.higherTimeframe()
            val htfKey = "$normalized|${htf.apiInterval}"
            val now = clock()
            val cachedHtf = htfCache[htfKey]?.takeIf { (now - it.serverFetchedAtMillis) < HTF_CACHE_TTL_MS }?.candles
            val htfCandles = if (!cachedHtf.isNullOrEmpty()) {
                cachedHtf
            } else {
                val validIndexed = apiKeys.mapIndexed { idx, key -> idx to key.trim() }.filter { it.second.isNotEmpty() }
                if (strictApiKeyValidation && (validIndexed.isEmpty() || !hasAnyValidatedKey(validIndexed))) {
                    return@runCatching null
                }
                val yahooTickers = SymbolCatalog.toYahooTickers(normalized)
                val hasTvPrimary = enableTradingViewXauUsd &&
                    TradingViewFeed.toTvTickers(normalized).isNotEmpty() &&
                    yahooTickerCandlesOverride == null &&
                    (normalized != "DXY" || yahooDxyCandlesOverride == null) &&
                    (normalized == "XAUUSD" || preferTradingViewSpot)
                val apiSymbol = SymbolCatalog.toApiSymbol(normalized)
                val res = withTimeoutOrNull(4_000L) {
                    fetchSeriesForSymbol(
                        normalized = normalized,
                        apiSymbol = apiSymbol,
                        timeframe = htf,
                        outputSize = HTF_OUTPUT_SIZE,
                        validIndexed = validIndexed,
                        isDirectYahooMarket = !strictApiKeyValidation,
                        yahooTickers = yahooTickers,
                        hasTvPrimary = hasTvPrimary,
                    )
                }
                if (res is CandleFetchResult.Ok) {
                    val fetchTs = clock()
                    htfCache[htfKey] = CachedSeries(res.candles, fetchTs, fetchTs)
                    res.candles
                } else {
                    htfCache[htfKey]?.candles
                }
            }
            if (htfCandles.isNullOrEmpty()) return@runCatching null
            val htfCloses = htfCandles.map { it.close }
            val htfPrice = htfCloses.lastOrNull() ?: return@runCatching null
            val ema50Htf = if (htfCloses.size >= 50) {
                SignalEngine.emaSeries(htfCloses, 50).lastOrNull()?.takeIf { !it.isNaN() }
            } else if (htfCloses.size >= 20) {
                SignalEngine.emaSeries(htfCloses, htfCloses.size).lastOrNull()?.takeIf { !it.isNaN() }
            } else null
            if (ema50Htf == null) return@runCatching null
            when {
                htfPrice > ema50Htf -> TrendDirection.UP
                htfPrice < ema50Htf -> TrendDirection.DOWN
                else -> null
            }
        }.getOrNull()
    }

    /**
     * Never generates fake candles: updates ONLY the currently active interval candle with livePrice.
     * When the clock crosses into a new timeframe bucket, keeps real closed candles untouched and signals
     * needsSeriesRefresh=true so the server's real OHLC open/high/low/close bar is fetched immediately.
     */
    private fun mergeLiveTickIntoCandles(
        candles: List<Candle>,
        timeframe: Timeframe,
        livePrice: Double,
        nowMillis: Long,
    ): Pair<List<Candle>, Boolean> {
        if (candles.isEmpty()) return candles to true
        val currentBucketMs = candleBucketStartMillis(nowMillis, timeframe)
        val last = candles.last()
        val lastBucketMs = parseCandleUtcMillis(last.datetime)?.let { candleBucketStartMillis(it, timeframe) }

        return if (lastBucketMs == null || currentBucketMs > lastBucketMs) {
            candles to true
        } else {
            val updatedLast = last.copy(
                close = livePrice,
                high = maxOf(last.high, livePrice),
                low = minOf(last.low, livePrice),
            )
            (candles.dropLast(1) + updatedLast) to false
        }
    }

    private suspend fun fetchCandlesWithFailover(
        apiSymbol: String,
        timeframe: Timeframe,
        outputSize: Int,
        validIndexed: List<Pair<Int, String>>,
        allowKeyCooldown: Boolean = true,
    ): CandleFetchResult {
        val now = clock()
        val ordered = nextRotatedOrder(validIndexed)
        var triedAny = false
        var sawRateLimit = false
        var sawInvalidKey = false
        var lastError: String? = null

        for ((attempt, pair) in ordered.withIndex()) {
            val (slotIdx, key) = pair
            if (attempt > 0) {
                roundRobinCounter.incrementAndGet()
            }
            if (strictApiKeyValidation && key in invalidKeys) {
                sawInvalidKey = true
                continue
            }
            val cooldown = keyCooldownUntil[key] ?: 0L
            if (allowKeyCooldown && now < cooldown) {
                sawRateLimit = true
                continue
            }
            triedAny = true
            when (val res = fetchCandlesSingleKey(apiSymbol, timeframe, outputSize, key)) {
                is CandleFetchResult.Ok -> {
                    activeKeyIdx.set(slotIdx)
                    keyCooldownUntil.remove(key)
                    invalidKeys.remove(key)
                    validatedKeys.add(key)
                    return res
                }
                is CandleFetchResult.InvalidApiKey -> {
                    sawInvalidKey = true
                    invalidKeys.add(key)
                    validatedKeys.remove(key)
                    lastError = res.message
                    continue
                }
                is CandleFetchResult.RateLimited -> {
                    validatedKeys.add(key)
                    invalidKeys.remove(key)
                    if (!allowKeyCooldown) {
                        return CandleFetchResult.Failed(res.message)
                    }
                    sawRateLimit = true
                    keyCooldownUntil[key] = clock() + KEY_COOLDOWN_MS
                    val curNow = clock()
                    val nextSlot = ordered.firstOrNull { (candIdx, candKey) ->
                        candIdx != slotIdx &&
                            candKey !in invalidKeys &&
                            curNow >= (keyCooldownUntil[candKey] ?: 0L) &&
                            curNow >= (priceKeyCooldownUntil[candKey] ?: 0L)
                    }?.first
                    if (nextSlot != null) activeKeyIdx.set(nextSlot)
                }
                is CandleFetchResult.Failed -> {
                    lastError = res.message
                    if (!allowKeyCooldown) {
                        return res
                    }
                    if (isInvalidApiKeyError(null, res.message)) {
                        sawInvalidKey = true
                        invalidKeys.add(key)
                        validatedKeys.remove(key)
                        continue
                    } else {
                        return res
                    }
                }
            }
        }

        return when {
            sawInvalidKey && validIndexed.all { it.second in invalidKeys } ->
                CandleFetchResult.InvalidApiKey("Invalid API Key")
            allowKeyCooldown && (sawRateLimit || !triedAny) ->
                CandleFetchResult.RateLimited("API limit, waiting")
            else ->
                CandleFetchResult.Failed(lastError ?: "No candle data for $apiSymbol")
        }
    }

    /** True round-robin rotation across all configured API keys so traffic spreads evenly. */
    private fun nextRotatedOrder(validIndexed: List<Pair<Int, String>>): List<Pair<Int, String>> {
        if (validIndexed.size <= 1) return validIndexed
        val raw = roundRobinCounter.getAndIncrement()
        val startIdx = Math.floorMod(raw, validIndexed.size)
        return validIndexed.drop(startIdx) + validIndexed.take(startIdx)
    }

    private fun currentRateLimitedIndices(validIndexed: List<Pair<Int, String>>): Set<Int> {
        val now = clock()
        return validIndexed.filter { (_, key) ->
            val cEnd = keyCooldownUntil[key]
            val pEnd = priceKeyCooldownUntil[key]
            if (cEnd != null && now >= cEnd) keyCooldownUntil.remove(key)
            if (pEnd != null && now >= pEnd) priceKeyCooldownUntil.remove(key)
            (cEnd != null && now < cEnd) || (pEnd != null && now < pEnd)
        }.map { it.first }.toSet()
    }

    fun getKeyPoolStatus(apiKeys: List<String>): ApiKeyPoolStatus {
        val validIndexed = apiKeys.mapIndexedNotNull { idx, key ->
            val trimmed = key.trim()
            if (trimmed.isNotEmpty()) idx to trimmed else null
        }
        if (validIndexed.isEmpty()) {
            return ApiKeyPoolStatus(activeKeyIndex = -1, rateLimitedKeyIndices = emptySet(), invalidKeyIndices = emptySet())
        }
        val limited = currentRateLimitedIndices(validIndexed)
        val invalid = currentInvalidIndices(validIndexed)
        val current = activeKeyIdx.get()
        val nonInvalidIndices = validIndexed.filter { it.first !in invalid }.map { it.first }
        if (nonInvalidIndices.isEmpty()) {
            return ApiKeyPoolStatus(
                activeKeyIndex = -1,
                rateLimitedKeyIndices = limited,
                invalidKeyIndices = invalid,
            )
        }
        val resolvedActive = if (current in nonInvalidIndices && current !in limited) {
            current
        } else {
            val failoverSlot = nonInvalidIndices.firstOrNull { it !in limited }
                ?: current.takeIf { it in nonInvalidIndices }
                ?: nonInvalidIndices.first()
            activeKeyIdx.set(failoverSlot)
            failoverSlot
        }
        return ApiKeyPoolStatus(
            activeKeyIndex = resolvedActive,
            rateLimitedKeyIndices = limited,
            invalidKeyIndices = invalid,
        )
    }

    fun setActiveKeyIndex(index: Int) {
        if (index in 0 until 7) {
            activeKeyIdx.set(index)
        }
    }

    private sealed interface CandleFetchResult {
        data class Ok(val candles: List<Candle>) : CandleFetchResult
        data class RateLimited(val message: String) : CandleFetchResult
        data class InvalidApiKey(val message: String = "Invalid API Key") : CandleFetchResult
        data class Failed(val message: String) : CandleFetchResult
    }

    private suspend fun fetchCandlesSingleKey(
        apiSymbol: String,
        timeframe: Timeframe,
        outputSize: Int,
        apiKey: String,
    ): CandleFetchResult {
        val interval = timeframe.apiInterval
        return try {
            val resp = api.getTimeSeries(
                symbol = apiSymbol,
                interval = interval,
                outputSize = outputSize,
                timezone = "UTC",
                apiKey = apiKey,
            )
            val msg = resp.message.orEmpty()
            val lowerMsg = msg.lowercase()
            if (isInvalidApiKeyError(resp.code, msg)) {
                return CandleFetchResult.InvalidApiKey("Invalid API Key")
            }
            if (resp.code == 429 ||
                lowerMsg.contains("limit") ||
                lowerMsg.contains("credit") ||
                lowerMsg.contains("per minute") ||
                lowerMsg.contains("exceeded")
            ) {
                return CandleFetchResult.RateLimited("API limit, waiting")
            }
            if (resp.status == "error" || resp.values.isNullOrEmpty()) {
                return CandleFetchResult.Failed(msg.ifBlank { "No candle data for $apiSymbol ($interval)" })
            }

            val parsed = resp.values.mapNotNull { item ->
                val open = item.open?.toDoubleOrNull() ?: return@mapNotNull null
                val high = item.high?.toDoubleOrNull() ?: return@mapNotNull null
                val low = item.low?.toDoubleOrNull() ?: return@mapNotNull null
                val close = item.close?.toDoubleOrNull() ?: return@mapNotNull null
                val volume = item.volume?.toDoubleOrNull() ?: 0.0
                Candle(
                    datetime = item.datetime.orEmpty(),
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = volume,
                )
            }.asReversed()

            val aligned = normalizeAndAlignCandles(parsed, timeframe)
            if (aligned.isEmpty()) {
                CandleFetchResult.Failed("Invalid candles for $apiSymbol")
            } else {
                CandleFetchResult.Ok(aligned)
            }
        } catch (e: HttpException) {
            when (e.code()) {
                401 -> CandleFetchResult.InvalidApiKey("Invalid API Key")
                429 -> CandleFetchResult.RateLimited("API limit, waiting")
                else -> CandleFetchResult.Failed("HTTP ${e.code()}: API error")
            }
        } catch (e: Exception) {
            val msg = e.localizedMessage?.take(80) ?: "Network error"
            CandleFetchResult.Failed(msg)
        }
    }

    private suspend fun fetchYahooTickerCandles(yahooTicker: String, timeframe: Timeframe): List<Candle>? = withContext(Dispatchers.IO) {
        val (interval, range) = when (timeframe) {
            Timeframe.M1 -> "1m" to "5d"
            Timeframe.M5 -> "5m" to "5d"
            Timeframe.M15 -> "15m" to "5d"
            Timeframe.H1 -> "60m" to "1mo"
            Timeframe.H4 -> "60m" to "3mo"
            Timeframe.D1 -> "1d" to "1y"
        }
        val encodedTicker = java.net.URLEncoder.encode(yahooTicker, "UTF-8")
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$encodedTicker?interval=$interval&range=$range&includePrePost=true"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0")
            .build()
        val body = yahooClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            resp.body?.string() ?: return@withContext null
        }
        val root = JSONObject(body)
        val result = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return@withContext null
        val timestamps = result.optJSONArray("timestamp") ?: return@withContext null
        val quote = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0) ?: return@withContext null
        val opens = quote.optJSONArray("open") ?: return@withContext null
        val highs = quote.optJSONArray("high") ?: return@withContext null
        val lows = quote.optJSONArray("low") ?: return@withContext null
        val closes = quote.optJSONArray("close") ?: return@withContext null
        val volumes = quote.optJSONArray("volume")

        val parsed = ArrayList<Candle>(timestamps.length())
        for (i in 0 until timestamps.length()) {
            if (opens.isNull(i) || highs.isNull(i) || lows.isNull(i) || closes.isNull(i)) continue
            val open = opens.optDouble(i)
            val high = highs.optDouble(i)
            val low = lows.optDouble(i)
            val close = closes.optDouble(i)
            if (open.isNaN() || high.isNaN() || low.isNaN() || close.isNaN()) continue
            val tsSec = timestamps.optLong(i, 0L)
            if (tsSec <= 0L) continue
            val vol = if (volumes != null && !volumes.isNull(i)) volumes.optDouble(i, 0.0) else 0.0
            val bucketMs = candleBucketStartMillis(tsSec * 1000L, timeframe)
            parsed.add(
                Candle(
                    datetime = formatCandleUtcDatetime(bucketMs, timeframe),
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    volume = if (vol.isNaN()) 0.0 else vol,
                )
            )
        }
        if (parsed.isEmpty()) return@withContext null
        normalizeAndAlignCandles(parsed, timeframe).takeLast(LTF_OUTPUT_SIZE)
    }

    /**
     * Aligns every bar strictly to exact UTC interval start boundaries (e.g. :00, :05, :15, HH:00)
     * and merges duplicate partial ticks in chronological order without synthesizing fake candles.
     */
    private fun normalizeAndAlignCandles(candles: List<Candle>, timeframe: Timeframe): List<Candle> {
        if (candles.isEmpty()) return emptyList()
        val buckets = linkedMapOf<Long, MutableList<Candle>>()
        val unparsed = mutableListOf<Candle>()
        for (candle in candles) {
            val ms = parseCandleUtcMillis(candle.datetime)
            if (ms == null) {
                unparsed.add(candle)
            } else {
                val bucketMs = candleBucketStartMillis(ms, timeframe)
                buckets.getOrPut(bucketMs) { mutableListOf() }.add(candle)
            }
        }
        if (buckets.isEmpty()) return unparsed
        val aligned = buckets.entries.sortedBy { it.key }.map { (bucketMs, group) ->
            Candle(
                datetime = formatCandleUtcDatetime(bucketMs, timeframe),
                open = group.first().open,
                high = group.maxOf { it.high },
                low = group.minOf { it.low },
                close = group.last().close,
                volume = group.sumOf { it.volume },
            )
        }
        return if (timeframe != Timeframe.H4 && aligned.size < 35 && candles.size >= 35) {
            candles
        } else {
            aligned
        }
    }

    private suspend fun fetchYahooTickerLivePrice(yahooTicker: String): Double? = withContext(Dispatchers.IO) {
        val encodedTicker = java.net.URLEncoder.encode(yahooTicker, "UTF-8")
        val url = "https://query1.finance.yahoo.com/v8/finance/chart/$encodedTicker?interval=1m&range=1d&includePrePost=true"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0")
            .build()
        val body = yahooClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext null
            resp.body?.string() ?: return@withContext null
        }
        val meta = JSONObject(body)
            .optJSONObject("chart")
            ?.optJSONArray("result")
            ?.optJSONObject(0)
            ?.optJSONObject("meta") ?: return@withContext null
        meta.optDouble("regularMarketPrice").takeIf { !it.isNaN() && it > 0.0 }
    }

    fun clearCaches() {
        htfCache.clear()
        ltfCache.clear()
        m1MomentumCache.clear()
        analysisM5Cache.clear()
        keyCooldownUntil.clear()
        priceKeyCooldownUntil.clear()
        invalidKeys.clear()
        validatedKeys.clear()
        yahooFallbackOnlySymbols.clear()
        symbolCandleSource.clear()
        tradingViewFeed.close()
        activeKeyIdx.set(0)
        roundRobinCounter.set(0)
    }
}
