package com.example.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.TreeMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Fetches live spot OHLC candles and real-time quote ticks from TradingView's public
 * WebSocket & scanner feeds (OANDA / FOREXCOM / FX / TVC / BITSTAMP / BINANCE)
 * so chart shapes, candle open/high/low/close, and live prices align with Quotex & Pocket Option.
 */
class TradingViewFeed(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    private val wsClient = OkHttpClient.Builder()
        .dispatcher(
            okhttp3.Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
            },
        )
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private data class TickSnapshot(val price: Double, val timestampMillis: Long)

    private val latestTicksByTvTicker = ConcurrentHashMap<String, TickSnapshot>()
    private val activeTickerBySymbol = ConcurrentHashMap<String, String>()
    private val subscribedTickers = ConcurrentHashMap.newKeySet<String>()
    private val sentTickersOnSocket = ConcurrentHashMap.newKeySet<String>()
    private val quoteSessionId = AtomicReference<String?>(null)
    private val quoteSocket = AtomicReference<WebSocket?>(null)
    private val quoteConnecting = AtomicBoolean(false)
    private val quoteConnectStartedAtMs = AtomicLong(0L)

    companion object {
        private const val TV_WS_URL = "wss://data.tradingview.com/socket.io/websocket"
        private const val TV_CFD_SCANNER_URL = "https://scanner.tradingview.com/cfd/scan"
        private const val TV_FOREX_SCANNER_URL = "https://scanner.tradingview.com/forex/scan"
        private const val TV_CRYPTO_SCANNER_URL = "https://scanner.tradingview.com/crypto/scan"
        private const val TV_AMERICA_SCANNER_URL = "https://scanner.tradingview.com/america/scan"
        private const val TV_GLOBAL_SCANNER_URL = "https://scanner.tradingview.com/global/scan"
        private const val TV_ORIGIN = "https://www.tradingview.com"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        private const val QUOTE_FRESH_MS = 8_000L
        private const val SERIES_TIMEOUT_MS = 3_200L

        private val CURRENCY_CODES = setOf(
            "USD", "EUR", "GBP", "JPY", "AUD", "NZD", "CAD", "CHF",
            "SGD", "TRY", "ZAR", "MXN", "INR", "SEK", "NOK", "HKD", "CNH", "PLN", "CZK", "HUF",
        )

        private val CRYPTO_BASES = setOf(
            "BTC", "ETH", "BNB", "SOL", "XRP", "ADA", "DOGE", "LTC",
            "AVAX", "DOT", "LINK", "TON", "MATIC", "POL", "UNI", "ATOM", "TRX", "BCH", "XLM", "NEAR", "APT", "SUI",
        )

        fun toTvTickers(symbol: String): List<String> {
            val clean = SymbolCatalog.canonical(symbol)
            return when (clean) {
                "XAUUSD" -> listOf("OANDA:XAUUSD", "FOREXCOM:XAUUSD", "FX_IDC:XAUUSD")
                "XAGUSD" -> listOf("OANDA:XAGUSD", "FOREXCOM:XAGUSD", "FX_IDC:XAGUSD")
                "XPTUSD" -> listOf("OANDA:XPTUSD", "FOREXCOM:XPTUSD")
                "XPDUSD" -> listOf("OANDA:XPDUSD", "FOREXCOM:XPDUSD")
                "DXY" -> listOf("TVC:DXY", "CAPITALCOM:DXY")
                "USOIL" -> listOf("TVC:USOIL", "OANDA:WTICOUSD")
                "UKOIL" -> listOf("TVC:UKOIL", "OANDA:BCOUSD")
                "NGAS" -> listOf("OANDA:NATGASUSD", "TVC:NGAS")
                "US30" -> listOf("TVC:DJI", "OANDA:US30USD")
                "NAS100" -> listOf("OANDA:NAS100USD", "FOREXCOM:NSXUSD")
                "SPX500" -> listOf("OANDA:SPX500USD", "TVC:SPX")
                "GER40" -> listOf("XETR:DAX", "OANDA:DE30EUR")
                "UK100" -> listOf("TVC:UKX", "OANDA:UK100GBP")
                "JP225" -> listOf("TVC:NI225", "OANDA:JP225USD")
                "BNBUSD" -> listOf("BINANCE:BNBUSDT", "BINANCE:BNBUSD")
                "XRPUSD" -> listOf("BITSTAMP:XRPUSD", "BINANCE:XRPUSDT", "COINBASE:XRPUSD")
                "SOLUSD" -> listOf("COINBASE:SOLUSD", "BINANCE:SOLUSDT")
                "MATICUSD" -> listOf("BINANCE:POLUSDT", "COINBASE:POLUSD")
                "TONUSD" -> listOf("OKX:TONUSDT", "BYBIT:TONUSDT", "BINANCE:TONUSDT")
                else -> when {
                    clean in setOf("BTCUSD", "ETHUSD", "LTCUSD", "BCHUSD") -> {
                        val base = clean.removeSuffix("USD")
                        listOf("BITSTAMP:$clean", "COINBASE:$clean", "BINANCE:${base}USDT")
                    }
                    clean.endsWith("USD") && clean.removeSuffix("USD") in CRYPTO_BASES -> {
                        val base = clean.removeSuffix("USD")
                        listOf("BINANCE:${base}USDT", "COINBASE:$clean")
                    }
                    clean.endsWith("USDT") && clean.removeSuffix("USDT") in CRYPTO_BASES -> {
                        listOf("BINANCE:$clean", "BYBIT:$clean")
                    }
                    clean.length == 6 &&
                        clean.substring(0, 3) in CURRENCY_CODES &&
                        clean.substring(3, 6) in CURRENCY_CODES -> {
                        listOf("OANDA:$clean", "FX:$clean", "FX_IDC:$clean")
                    }
                    clean.length in 1..5 && clean.all { it.isLetter() } -> {
                        listOf("NASDAQ:$clean", "NYSE:$clean")
                    }
                    else -> emptyList()
                }
            }
        }

        private fun scannerUrlsFor(symbol: String): List<String> {
            val clean = SymbolCatalog.canonical(symbol)
            return when {
                clean.endsWith("USD") && clean.removeSuffix("USD") in CRYPTO_BASES ->
                    listOf(TV_CRYPTO_SCANNER_URL, TV_GLOBAL_SCANNER_URL)
                clean.endsWith("USDT") && clean.removeSuffix("USDT") in CRYPTO_BASES ->
                    listOf(TV_CRYPTO_SCANNER_URL, TV_GLOBAL_SCANNER_URL)
                clean.length == 6 &&
                    clean.substring(0, 3) in CURRENCY_CODES &&
                    clean.substring(3, 6) in CURRENCY_CODES ->
                    listOf(TV_FOREX_SCANNER_URL, TV_CFD_SCANNER_URL, TV_GLOBAL_SCANNER_URL)
                clean.length in 1..5 && clean.all { it.isLetter() } && clean !in setOf("DXY", "NGAS") ->
                    listOf(TV_AMERICA_SCANNER_URL, TV_CFD_SCANNER_URL, TV_GLOBAL_SCANNER_URL)
                else -> listOf(TV_CFD_SCANNER_URL, TV_FOREX_SCANNER_URL, TV_GLOBAL_SCANNER_URL)
            }
        }

        fun toTvResolution(timeframe: Timeframe): String = when (timeframe) {
            Timeframe.M1 -> "1"
            Timeframe.M5 -> "5"
            Timeframe.M15 -> "15"
            Timeframe.H1 -> "60"
            Timeframe.H4 -> "240"
            Timeframe.D1 -> "1D"
        }

        fun framePacket(method: String, params: JSONArray): String {
            val payload = JSONObject().apply {
                put("m", method)
                put("p", params)
            }.toString()
            return "~m~${payload.length}~m~$payload"
        }

        fun decodeFrames(raw: String): List<String> {
            val out = mutableListOf<String>()
            var pos = 0
            while (pos < raw.length) {
                if (!raw.startsWith("~m~", pos)) break
                val lenStart = pos + 3
                val lenEnd = raw.indexOf("~m~", lenStart)
                if (lenEnd < 0) break
                val len = raw.substring(lenStart, lenEnd).toIntOrNull() ?: break
                val payloadStart = lenEnd + 3
                if (payloadStart > raw.length) break
                val payloadEnd = (payloadStart + len).coerceAtMost(raw.length)
                out.add(raw.substring(payloadStart, payloadEnd))
                pos = payloadEnd
            }
            return out
        }
    }

    suspend fun fetchXauCandles(timeframe: Timeframe, outputSize: Int): List<Candle>? =
        fetchCandles("XAUUSD", timeframe, outputSize)

    suspend fun fetchXauLivePrice(): Double? = fetchLivePrice("XAUUSD")

    suspend fun fetchCandles(
        symbol: String,
        timeframe: Timeframe,
        outputSize: Int,
    ): List<Candle>? {
        val clean = SymbolCatalog.canonical(symbol)
        val candidates = orderedTvTickers(clean)
        if (candidates.isEmpty()) return null
        ensureQuoteStreamConnected(candidates.first())
        for (ticker in candidates) {
            val candles = fetchSeriesForTicker(ticker, timeframe, outputSize)
            if (!candles.isNullOrEmpty()) {
                activeTickerBySymbol[clean] = ticker
                subscribeTicker(ticker)
                return candles
            }
        }
        return null
    }

    suspend fun fetchLivePrice(symbol: String): Double? {
        val clean = SymbolCatalog.canonical(symbol)
        val candidates = orderedTvTickers(clean)
        if (candidates.isEmpty()) return null

        val primaryTicker = candidates.first()
        ensureQuoteStreamConnected(primaryTicker)
        subscribeTicker(primaryTicker)

        val now = clock()
        for (ticker in candidates) {
            val cached = latestTicksByTvTicker[ticker]
            if (cached != null) {
                val ageMs = now - cached.timestampMillis
                if (ageMs <= QUOTE_FRESH_MS && cached.price > 0.0) {
                    return cached.price
                }
                if (ageMs > 15_000L && ticker == primaryTicker) {
                    quoteSocket.getAndSet(null)?.let { runCatching { it.cancel() } }
                    quoteSessionId.set(null)
                    sentTickersOnSocket.clear()
                    quoteConnecting.set(false)
                    ensureQuoteStreamConnected(primaryTicker)
                }
            }
        }

        val scanned = fetchScannerPrice(clean, candidates)
        if (scanned != null) {
            val (matchedTicker, price) = scanned
            activeTickerBySymbol.putIfAbsent(clean, matchedTicker)
            latestTicksByTvTicker[matchedTicker] = TickSnapshot(price, clock())
            subscribeTicker(matchedTicker)
            return price
        }
        return null
    }

    private fun orderedTvTickers(cleanSymbol: String): List<String> {
        val base = toTvTickers(cleanSymbol)
        if (base.isEmpty()) return base
        val preferred = activeTickerBySymbol[cleanSymbol]
        return if (preferred != null && preferred in base) {
            listOf(preferred) + base.filter { it != preferred }
        } else {
            base
        }
    }

    private fun subscribeTicker(tvTicker: String) {
        subscribedTickers.add(tvTicker)
        val ws = quoteSocket.get()
        val qs = quoteSessionId.get()
        if (ws != null && qs != null && sentTickersOnSocket.add(tvTicker)) {
            runCatching {
                ws.send(framePacket("quote_add_symbols", JSONArray().put(qs).put(tvTicker)))
            }
        }
    }

    private suspend fun fetchSeriesForTicker(
        tvSymbol: String,
        timeframe: Timeframe,
        outputSize: Int,
    ): List<Candle>? {
        val deferred = CompletableDeferred<List<Candle>?>()
        val chartSession = "cs_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val resolution = toTvResolution(timeframe)
        val barsByBucket = TreeMap<Long, Candle>()
        var socket: WebSocket? = null

        val req = Request.Builder()
            .url(TV_WS_URL)
            .header("Origin", TV_ORIGIN)
            .header("User-Agent", USER_AGENT)
            .build()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(framePacket("set_auth_token", JSONArray().put("unauthorized_user_token")))
                webSocket.send(framePacket("set_locale", JSONArray().put("en").put("US")))
                webSocket.send(framePacket("chart_create_session", JSONArray().put(chartSession).put("")))
                val symPayload = JSONObject().apply {
                    put("symbol", tvSymbol)
                    put("adjustment", "splits")
                }.toString()
                webSocket.send(
                    framePacket(
                        "resolve_symbol",
                        JSONArray().put(chartSession).put("sds_sym_1").put("=$symPayload"),
                    )
                )
                webSocket.send(
                    framePacket(
                        "create_series",
                        JSONArray()
                            .put(chartSession)
                            .put("sds_1")
                            .put("s1")
                            .put("sds_sym_1")
                            .put(resolution)
                            .put(outputSize)
                            .put(""),
                    )
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val frames = decodeFrames(text)
                for (frame in frames) {
                    if (frame.startsWith("~h~")) {
                        webSocket.send("~m~${frame.length}~m~$frame")
                        continue
                    }
                    if (!frame.startsWith("{")) continue
                    val json = runCatching { JSONObject(frame) }.getOrNull() ?: continue
                    val method = json.optString("m")
                    when (method) {
                        "timescale_update", "du" -> {
                            val params = json.optJSONArray("p") ?: continue
                            val container = params.optJSONObject(1) ?: continue
                            val sds = container.optJSONObject("sds_1") ?: continue
                            val seriesArr = sds.optJSONArray("s") ?: continue
                            synchronized(barsByBucket) {
                                for (i in 0 until seriesArr.length()) {
                                    val barObj = seriesArr.optJSONObject(i) ?: continue
                                    val v = barObj.optJSONArray("v") ?: continue
                                    if (v.length() < 5) continue
                                    val tsSec = v.optDouble(0).toLong()
                                    val open = v.optDouble(1)
                                    val high = v.optDouble(2)
                                    val low = v.optDouble(3)
                                    val close = v.optDouble(4)
                                    val vol = if (v.length() > 5) v.optDouble(5, 0.0) else 0.0
                                    if (tsSec <= 0L || open.isNaN() || high.isNaN() || low.isNaN() || close.isNaN()) {
                                        continue
                                    }
                                    val bucketMs = candleBucketStartMillis(tsSec * 1000L, timeframe)
                                    val safeVol = if (vol.isNaN()) 0.0 else vol
                                    val existing = barsByBucket[bucketMs]
                                    barsByBucket[bucketMs] = if (existing == null) {
                                        Candle(
                                            datetime = formatCandleUtcDatetime(bucketMs, timeframe),
                                            open = open,
                                            high = high,
                                            low = low,
                                            close = close,
                                            volume = safeVol,
                                        )
                                    } else {
                                        existing.copy(
                                            high = maxOf(existing.high, high),
                                            low = minOf(existing.low, low),
                                            close = close,
                                            volume = maxOf(existing.volume, safeVol),
                                        )
                                    }
                                }
                            }
                        }
                        "series_completed" -> {
                            val parsed = synchronized(barsByBucket) {
                                barsByBucket.values.toList().takeLast(outputSize)
                            }
                            if (parsed.isNotEmpty()) {
                                val lastClose = parsed.last().close
                                if (lastClose > 0.0) {
                                    latestTicksByTvTicker[tvSymbol] = TickSnapshot(lastClose, clock())
                                }
                                deferred.complete(parsed)
                            } else {
                                deferred.complete(null)
                            }
                            webSocket.close(1000, "done")
                        }
                        "symbol_error", "series_error", "critical_error" -> {
                            deferred.complete(null)
                            webSocket.close(1000, "error")
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                deferred.complete(null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                val parsed = synchronized(barsByBucket) { barsByBucket.values.toList().takeLast(outputSize) }
                deferred.complete(parsed.takeIf { it.isNotEmpty() })
            }
        }

        socket = wsClient.newWebSocket(req, listener)
        val result = withTimeoutOrNull(SERIES_TIMEOUT_MS) { deferred.await() }
        if (result == null) {
            runCatching { socket.cancel() }
        }
        return result
    }

    private fun ensureQuoteStreamConnected(initialTicker: String) {
        subscribedTickers.add(initialTicker)
        val now = clock()
        if (quoteSocket.get() != null) return
        if (quoteConnecting.get() && now - quoteConnectStartedAtMs.get() > 10_000L) {
            quoteConnecting.set(false)
        }
        if (!quoteConnecting.compareAndSet(false, true)) return
        quoteConnectStartedAtMs.set(now)

        val quoteSession = "qs_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val req = Request.Builder()
            .url(TV_WS_URL)
            .header("Origin", TV_ORIGIN)
            .header("User-Agent", USER_AGENT)
            .build()

        val ws = wsClient.newWebSocket(
            req,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    quoteSocket.set(webSocket)
                    quoteSessionId.set(quoteSession)
                    sentTickersOnSocket.clear()
                    quoteConnecting.set(false)
                    webSocket.send(framePacket("set_auth_token", JSONArray().put("unauthorized_user_token")))
                    webSocket.send(framePacket("set_locale", JSONArray().put("en").put("US")))
                    webSocket.send(framePacket("quote_create_session", JSONArray().put(quoteSession)))
                    webSocket.send(
                        framePacket(
                            "quote_set_fields",
                            JSONArray().put(quoteSession).put("lp").put("bid").put("ask"),
                        )
                    )
                    val syms = subscribedTickers.toList().ifEmpty { listOf(initialTicker) }
                    val addArr = JSONArray().put(quoteSession)
                    syms.forEach {
                        sentTickersOnSocket.add(it)
                        addArr.put(it)
                    }
                    webSocket.send(framePacket("quote_add_symbols", addArr))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    for (frame in decodeFrames(text)) {
                        if (frame.startsWith("~h~")) {
                            webSocket.send("~m~${frame.length}~m~$frame")
                            continue
                        }
                        if (!frame.startsWith("{")) continue
                        val json = runCatching { JSONObject(frame) }.getOrNull() ?: continue
                        if (json.optString("m") == "qsd") {
                            val params = json.optJSONArray("p") ?: continue
                            val data = params.optJSONObject(1) ?: continue
                            if (data.optString("s") == "error") continue
                            val tvSym = data.optString("n").takeIf { it.isNotBlank() } ?: continue
                            val values = data.optJSONObject("v") ?: continue
                            val lp = values.optDouble("lp").takeIf { !it.isNaN() && it > 0.0 }
                                ?: run {
                                    val bid = values.optDouble("bid").takeIf { !it.isNaN() && it > 0.0 }
                                    val ask = values.optDouble("ask").takeIf { !it.isNaN() && it > 0.0 }
                                    if (bid != null && ask != null) (bid + ask) * 0.5 else null
                                }
                            if (lp != null) {
                                latestTicksByTvTicker[tvSym] = TickSnapshot(lp, clock())
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    quoteSocket.compareAndSet(webSocket, null)
                    quoteSessionId.set(null)
                    sentTickersOnSocket.clear()
                    quoteConnecting.set(false)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    quoteSocket.compareAndSet(webSocket, null)
                    quoteSessionId.set(null)
                    sentTickersOnSocket.clear()
                    quoteConnecting.set(false)
                }
            },
        )
        quoteSocket.compareAndSet(null, ws)
    }

    private suspend fun fetchScannerPrice(
        cleanSymbol: String,
        candidates: List<String>,
    ): Pair<String, Double>? = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put(
                "symbols",
                JSONObject().apply {
                    put("tickers", JSONArray(candidates))
                },
            )
            put("columns", JSONArray().put("close"))
        }.toString()

        for (scannerUrl in scannerUrlsFor(cleanSymbol)) {
            val req = Request.Builder()
                .url(scannerUrl)
                .header("Origin", TV_ORIGIN)
                .header("User-Agent", USER_AGENT)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val body = runCatching {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    resp.body?.string()
                }
            }.getOrNull() ?: continue

            val dataArr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: continue
            val pricesBySymbol = mutableMapOf<String, Double>()
            for (i in 0 until dataArr.length()) {
                val row = dataArr.optJSONObject(i) ?: continue
                val sym = row.optString("s")
                val d = row.optJSONArray("d") ?: continue
                val close = d.optDouble(0).takeIf { !it.isNaN() && it > 0.0 } ?: continue
                pricesBySymbol[sym] = close
            }
            val found = candidates.firstNotNullOfOrNull { ticker ->
                pricesBySymbol[ticker]?.let { ticker to it }
            }
            if (found != null) return@withContext found
        }
        null
    }

    fun close() {
        quoteSocket.getAndSet(null)?.let { runCatching { it.close(1000, "closed") } }
        quoteSessionId.set(null)
        quoteConnecting.set(false)
        latestTicksByTvTicker.clear()
        subscribedTickers.clear()
        sentTickersOnSocket.clear()
        activeTickerBySymbol.clear()
    }
}
