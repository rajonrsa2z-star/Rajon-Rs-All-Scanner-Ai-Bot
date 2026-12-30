package com.example.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class Timeframe(
    val label: String,
    val apiInterval: String,
    val higherTimeframeLabel: String,
) {
    M1("1m", "1min", "5m"),
    M5("5m", "5min", "15m"),
    M15("15m", "15min", "1h"),
    H1("1h", "1h", "4h"),
    H4("4h", "4h", "1d"),
    D1("1d", "1day", "1d");

    fun higherTimeframe(): Timeframe = when (this) {
        M1 -> M5
        M5 -> M15
        M15 -> H1
        H1 -> H4
        H4, D1 -> D1
    }

    fun durationMillis(): Long = when (this) {
        M1 -> 60_000L
        M5 -> 5 * 60_000L
        M15 -> 15 * 60_000L
        H1 -> 60 * 60_000L
        H4 -> 4 * 60 * 60_000L
        D1 -> 24 * 60 * 60_000L
    }

    companion object {
        val DEFAULT = M5
    }
}

enum class SignalType(
    val label: String,
    val poDirectionLabel: String,
    val poActionLabel: String,
) {
    BUY("BUY", "UP", "CALL"),
    SELL("SELL", "DOWN", "PUT"),
    WAIT("WAIT", "WAIT", "WAIT"),
}

enum class SignalFilter(val label: String) {
    ALL("ALL"),
    UP("UP"),
    DOWN("DOWN"),
    WAIT("WAIT"),
}

enum class PoMarketCategory(val label: String) {
    ALL("ALL"),
    FOREX("FOREX"),
    CRYPTO("CRYPTO"),
    METALS("METALS"),
    INDICES("INDICES"),
    STOCKS("STOCKS"),
}

enum class TrendDirection(val label: String) {
    UP("UP"),
    DOWN("DOWN"),
    FLAT("FLAT"),
}

data class Candle(
    val datetime: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
)

data class ConditionCheck(
    val name: String,
    val detail: String,
    val passed: Boolean,
    val direction: String, // "BUY", "SELL", or "GUARD"
)

data class ChartSeriesData(
    val candles: List<Candle>,
    val ema9: List<Double>,
    val ema21: List<Double>,
    val ema200: List<Double>,
    val rsi: List<Double>,
    val macdLine: List<Double>,
    val macdSignal: List<Double>,
    val macdHist: List<Double>,
)

data class MarketSnapshot(
    val symbol: String,
    val timeframe: Timeframe,
    val price: Double = 0.0,
    val signal: SignalType = SignalType.WAIT,
    val score: Int = 0,
    val reason: String = "Waiting for scan",
    val rsi: Double? = null,
    val rsiRising: Boolean? = null,
    val macdHistogram: Double? = null,
    val macdTurningUp: Boolean? = null,
    val ema9: Double? = null,
    val ema21: Double? = null,
    val ema50Htf: Double? = null,
    val ema200: Double? = null,
    val atr14: Double? = null,
    val volume: Double? = null,
    val avgVolume: Double? = null,
    val marketTrend: TrendDirection = TrendDirection.FLAT,
    val higherTimeframe: Timeframe = timeframe.higherTimeframe(),
    val htfPrice: Double? = null,
    val htfTrend: TrendDirection = TrendDirection.FLAT,
    val distanceFromEma21: Double? = null,
    val distanceFromEma21Atr: Double? = null,
    val lastClosedCandleBullish: Boolean? = null,
    val entry: Double? = null,
    val tp: Double? = null,
    val sl: Double? = null,
    val conditions: List<ConditionCheck> = emptyList(),
    val chartData: ChartSeriesData? = null,
    val lastUpdatedMillis: Long = 0L,
    val statusNote: String? = null,
    val isScanning: Boolean = false,
    val isRateLimited: Boolean = false,
    val hasData: Boolean = false,
    val isWatchOnly: Boolean = false,
    val changePercent: Double? = null,
    val holdUntilMillis: Long = 0L,
    val priceSource: String = "",
)

data class PairCatalogItem(
    val symbol: String,
    val displayName: String,
    val keywords: String,
)

object SymbolCatalog {
    const val PINNED_GOLD = "XAUUSD"
    const val PINNED_SILVER = "XAGUSD"
    const val SECOND_DXY = "DXY"
    const val THIRD_BTC = "BTCUSD"

    val PINNED_METALS = listOf(PINNED_GOLD, PINNED_SILVER)
    val PINNED_TOP = listOf(PINNED_GOLD, SECOND_DXY, THIRD_BTC)

    /** Top 1-3: XAUUSD (#1 pinned), DXY (#2 fixed), BTCUSD (#3 fixed). Watchlist starts from 4th position sorted by strongest signal. */
    val DEFAULT_WATCHLIST = listOf(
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
    )

    val ADDED_DEFAULTS_V5 = DEFAULT_WATCHLIST

    val ALL_PAIRS = listOf(
        PairCatalogItem("XAUUSD", "Gold / US Dollar", "gold xau xauusd metal"),
        PairCatalogItem("XAGUSD", "Silver / US Dollar", "silver xag xagusd metal"),
        PairCatalogItem("BTCUSD", "Bitcoin / US Dollar", "btc btcusd bitcoin crypto"),
        PairCatalogItem("ETHUSD", "Ethereum / US Dollar", "eth ethusd ethereum crypto"),
        PairCatalogItem("BNBUSD", "BNB / US Dollar", "bnb bnbusd binance crypto"),
        PairCatalogItem("EURUSD", "Euro / US Dollar", "eur usd euro dollar"),
        PairCatalogItem("DXY", "US Dollar Index", "dxy usdx dollar index usd"),
        PairCatalogItem("USOIL", "WTI Crude Oil / USD", "oil usoil wti crude energy"),
        PairCatalogItem("US30", "Dow Jones 30 Index", "us30 dow dji djia index"),
        PairCatalogItem("GBPUSD", "British Pound / US Dollar", "gbp usd pound cable"),
        PairCatalogItem("USDJPY", "US Dollar / Japanese Yen", "usd jpy yen"),
        PairCatalogItem("AUDUSD", "Australian Dollar / US Dollar", "aud usd aussie"),
        PairCatalogItem("GBPJPY", "British Pound / Japanese Yen", "gbp jpy yen dragon"),
        PairCatalogItem("NZDUSD", "New Zealand Dollar / US Dollar", "nzd usd kiwi"),
        PairCatalogItem("USDCAD", "US Dollar / Canadian Dollar", "usd cad loonie"),
        PairCatalogItem("USDCHF", "US Dollar / Swiss Franc", "usd chf swissie"),
        PairCatalogItem("EURGBP", "Euro / British Pound", "eur gbp euro pound"),
        PairCatalogItem("EURJPY", "Euro / Japanese Yen", "eur jpy euro yen"),
        PairCatalogItem("AUDJPY", "Australian Dollar / Japanese Yen", "aud jpy yen"),
        PairCatalogItem("CADJPY", "Canadian Dollar / Japanese Yen", "cad jpy yen"),
        PairCatalogItem("CHFJPY", "Swiss Franc / Japanese Yen", "chf jpy yen"),
        PairCatalogItem("EURAUD", "Euro / Australian Dollar", "eur aud"),
        PairCatalogItem("EURCAD", "Euro / Canadian Dollar", "eur cad"),
        PairCatalogItem("GBPAUD", "British Pound / Australian Dollar", "gbp aud"),
        PairCatalogItem("GBPCAD", "British Pound / Canadian Dollar", "gbp cad"),
        PairCatalogItem("GBPCHF", "British Pound / Swiss Franc", "gbp chf"),
        PairCatalogItem("AUDCAD", "Australian Dollar / Canadian Dollar", "aud cad"),
        PairCatalogItem("AUDNZD", "Australian Dollar / New Zealand Dollar", "aud nzd"),
        PairCatalogItem("NZDJPY", "New Zealand Dollar / Japanese Yen", "nzd jpy yen"),
        PairCatalogItem("EURCHF", "Euro / Swiss Franc", "eur chf swissie"),
        PairCatalogItem("EURNZD", "Euro / New Zealand Dollar", "eur nzd kiwi"),
        PairCatalogItem("GBPNZD", "British Pound / New Zealand Dollar", "gbp nzd kiwi"),
        PairCatalogItem("AUDCHF", "Australian Dollar / Swiss Franc", "aud chf"),
        PairCatalogItem("CADCHF", "Canadian Dollar / Swiss Franc", "cad chf"),
        PairCatalogItem("NZDCAD", "New Zealand Dollar / Canadian Dollar", "nzd cad"),
        PairCatalogItem("NZDCHF", "New Zealand Dollar / Swiss Franc", "nzd chf"),
        PairCatalogItem("SOLUSD", "Solana / US Dollar", "sol solana crypto"),
        PairCatalogItem("XRPUSD", "Ripple / US Dollar", "xrp ripple crypto"),
        PairCatalogItem("ADAUSD", "Cardano / US Dollar", "ada cardano crypto"),
        PairCatalogItem("DOGEUSD", "Dogecoin / US Dollar", "doge dogecoin crypto"),
        PairCatalogItem("LTCUSD", "Litecoin / US Dollar", "ltc litecoin crypto"),
        PairCatalogItem("AVAXUSD", "Avalanche / US Dollar", "avax avalanche crypto"),
        PairCatalogItem("DOTUSD", "Polkadot / US Dollar", "dot polkadot crypto"),
        PairCatalogItem("LINKUSD", "Chainlink / US Dollar", "link chainlink crypto"),
        PairCatalogItem("TONUSD", "Toncoin / US Dollar", "ton toncoin telegram crypto"),
        PairCatalogItem("MATICUSD", "Polygon / US Dollar", "matic pol polygon crypto"),
        PairCatalogItem("NAS100", "Nasdaq 100 Index", "nas100 us100 ustec nasdaq ndx tech index"),
        PairCatalogItem("SPX500", "S&P 500 Index", "spx500 sp500 us500 spx index"),
        PairCatalogItem("GER40", "DAX 40 Germany Index", "ger40 de40 dax germany index"),
        PairCatalogItem("UK100", "FTSE 100 UK Index", "uk100 ftse uk index"),
        PairCatalogItem("JP225", "Nikkei 225 Japan Index", "jp225 nikkei japan index"),
        PairCatalogItem("UKOIL", "Brent Crude Oil / USD", "ukoil brent oil crude energy"),
        PairCatalogItem("NGAS", "Natural Gas / USD", "ngas natgas natural gas energy"),
        PairCatalogItem("XPTUSD", "Platinum / US Dollar", "platinum xpt metal"),
        PairCatalogItem("XPDUSD", "Palladium / US Dollar", "palladium xpd metal"),
        PairCatalogItem("USDSGD", "US Dollar / Singapore Dollar", "usd sgd singapore"),
        PairCatalogItem("USDTRY", "US Dollar / Turkish Lira", "usd try turkey lira"),
        PairCatalogItem("USDZAR", "US Dollar / South African Rand", "usd zar rand"),
        PairCatalogItem("USDMXN", "US Dollar / Mexican Peso", "usd mxn mexico peso"),
        PairCatalogItem("USDINR", "US Dollar / Indian Rupee", "usd inr india rupee"),
        PairCatalogItem("USDSEK", "US Dollar / Swedish Krona", "usd sek sweden"),
        PairCatalogItem("USDNOK", "US Dollar / Norwegian Krone", "usd nok norway"),
        PairCatalogItem("AAPL", "Apple Inc.", "aapl apple stock tech"),
        PairCatalogItem("TSLA", "Tesla Inc.", "tsla tesla stock ev"),
        PairCatalogItem("NVDA", "NVIDIA Corp.", "nvda nvidia stock ai"),
        PairCatalogItem("MSFT", "Microsoft Corp.", "msft microsoft stock tech"),
        PairCatalogItem("AMZN", "Amazon.com Inc.", "amzn amazon stock"),
        PairCatalogItem("GOOGL", "Alphabet Google", "googl google alphabet stock"),
        PairCatalogItem("META", "Meta Platforms", "meta facebook stock"),
        PairCatalogItem("NFLX", "Netflix Inc.", "nflx netflix stock"),
        PairCatalogItem("INTC", "Intel Corp.", "intc intel stock chip"),
        PairCatalogItem("AMD", "AMD Inc.", "amd ryzen stock chip"),
        PairCatalogItem("BABA", "Alibaba Group", "baba alibaba stock china"),
        PairCatalogItem("JPM", "JPMorgan Chase", "jpm jpmorgan bank stock"),
    )

    fun poCategoryFor(symbol: String): PoMarketCategory {
        val s = canonical(symbol)
        return when {
            s in setOf("XAUUSD", "XAGUSD", "XPTUSD", "XPDUSD", "USOIL", "UKOIL", "NGAS") ->
                PoMarketCategory.METALS
            s.endsWith("USD") && s.removeSuffix("USD") in CRYPTO_BASES ->
                PoMarketCategory.CRYPTO
            s in setOf("DXY", "US30", "NAS100", "SPX500", "GER40", "UK100", "JP225") ->
                PoMarketCategory.INDICES
            s.length in 1..5 && s.all { it.isLetter() } ->
                PoMarketCategory.STOCKS
            else -> PoMarketCategory.FOREX
        }
    }

    fun poPairsByCategory(category: PoMarketCategory): List<PairCatalogItem> {
        return if (category == PoMarketCategory.ALL) {
            ALL_PAIRS
        } else {
            ALL_PAIRS.filter { poCategoryFor(it.symbol) == category }
        }
    }

    fun search(query: String): List<PairCatalogItem> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return emptyList()
        val qNorm = normalize(query).lowercase(Locale.ROOT)
        val tokens = q.split(' ', '/', '-', '_').filter { it.isNotEmpty() }
        return ALL_PAIRS.mapNotNull { item ->
            val sym = item.symbol.lowercase(Locale.ROOT)
            val name = item.displayName.lowercase(Locale.ROOT)
            val kw = item.keywords.lowercase(Locale.ROOT)
            val words = (name.split(' ', '/', '-', '&') + kw.split(' ', '/', '-')).filter { it.isNotEmpty() }

            val matched = sym.contains(q) ||
                (qNorm.isNotEmpty() && sym.contains(qNorm)) ||
                name.contains(q) ||
                kw.contains(q) ||
                (tokens.isNotEmpty() && tokens.all { tok ->
                    sym.contains(tok) || name.contains(tok) || kw.contains(tok)
                })
            if (!matched) {
                null
            } else {
                val rank = when {
                    sym == qNorm || sym == q -> 5
                    (qNorm.isNotEmpty() && sym.startsWith(qNorm)) || sym.startsWith(q) -> 4
                    words.any { it.startsWith(q) || (qNorm.isNotEmpty() && it.startsWith(qNorm)) } -> 3
                    (qNorm.isNotEmpty() && sym.contains(qNorm)) || sym.contains(q) -> 2
                    else -> 1
                }
                item to rank
            }
        }.sortedByDescending { it.second }.map { it.first }
    }

    private val CURRENCY_CODES = setOf(
        "USD", "EUR", "GBP", "JPY", "AUD", "NZD", "CAD", "CHF",
        "SGD", "TRY", "ZAR", "MXN", "INR", "SEK", "NOK", "HKD", "CNH", "PLN", "CZK", "HUF",
    )

    private val CRYPTO_BASES = setOf(
        "BTC", "ETH", "BNB", "SOL", "XRP", "ADA", "DOGE", "LTC",
        "AVAX", "DOT", "LINK", "TON", "MATIC", "POL", "UNI", "ATOM", "TRX", "BCH", "XLM", "NEAR", "APT", "SUI",
    )

    private val INDEX_AND_OIL_ALIASES = mapOf(
        "GOLD" to "XAUUSD",
        "SILVER" to "XAGUSD",
        "USDX" to "DXY",
        "WTI" to "USOIL",
        "CRUDEOIL" to "USOIL",
        "BRENT" to "UKOIL",
        "NATGAS" to "NGAS",
        "DOW" to "US30",
        "DJIA" to "US30",
        "US100" to "NAS100",
        "USTEC" to "NAS100",
        "NASDAQ" to "NAS100",
        "SP500" to "SPX500",
        "US500" to "SPX500",
        "DE40" to "GER40",
        "DAX" to "GER40",
        "FTSE" to "UK100",
        "NIKKEI" to "JP225",
    )

    fun canonical(symbol: String): String {
        val clean = normalize(symbol)
        return INDEX_AND_OIL_ALIASES[clean] ?: clean
    }

    fun toApiSymbol(symbol: String): String {
        val clean = canonical(symbol)
        return when (clean) {
            "USOIL" -> "WTI/USD"
            "UKOIL" -> "BRENT/USD"
            "NGAS" -> "NG/USD"
            "US30" -> "DJI"
            "NAS100" -> "NDX"
            "SPX500" -> "SPX"
            "GER40" -> "DAX"
            "UK100" -> "FTSE"
            "JP225" -> "N225"
            "DXY" -> "DXY"
            else -> {
                val quote = listOf("USDT", "USD", "EUR", "GBP", "JPY", "CHF", "CAD", "AUD", "NZD")
                    .firstOrNull { clean.endsWith(it) && clean.length > it.length }
                val base = quote?.let { clean.removeSuffix(it) }
                when {
                    clean.length == 6 && base != null && base.length == 3 &&
                        (base in CURRENCY_CODES || base in CRYPTO_BASES || base in setOf("XAU", "XAG", "XPT", "XPD")) ->
                        "$base/$quote"
                    base != null && base in CRYPTO_BASES -> "$base/$quote"
                    clean.length == 6 && clean.all { it.isLetter() } ->
                        "${clean.substring(0, 3)}/${clean.substring(3, 6)}"
                    else -> clean
                }
            }
        }
    }

    fun toYahooTickers(symbol: String): List<String> {
        val clean = canonical(symbol)
        return when (clean) {
            "DXY" -> listOf("DX-Y.NYB")
            "XAUUSD" -> listOf("GC=F")
            "XAGUSD" -> listOf("XAGUSD=X", "SI=F")
            "XPTUSD" -> listOf("PL=F")
            "XPDUSD" -> listOf("PA=F")
            "USOIL" -> listOf("CL=F")
            "UKOIL" -> listOf("BZ=F")
            "NGAS" -> listOf("NG=F")
            "US30" -> listOf("^DJI", "YM=F")
            "NAS100" -> listOf("^NDX", "NQ=F")
            "SPX500" -> listOf("^GSPC", "ES=F")
            "GER40" -> listOf("^GDAXI")
            "UK100" -> listOf("^FTSE")
            "JP225" -> listOf("^N225")
            "TONUSD" -> listOf("TON11419-USD", "TON-USD")
            "MATICUSD" -> listOf("POL-USD", "MATIC-USD")
            else -> when {
                clean.endsWith("USD") && clean.removeSuffix("USD") in CRYPTO_BASES ->
                    listOf("${clean.removeSuffix("USD")}-USD")
                clean.length == 6 &&
                    clean.substring(0, 3) in CURRENCY_CODES &&
                    clean.substring(3, 6) in CURRENCY_CODES ->
                    listOf("$clean=X")
                clean.length in 1..5 && clean.all { it.isLetter() } ->
                    listOf(clean)
                else -> emptyList()
            }
        }
    }

    fun normalize(symbol: String): String =
        symbol.uppercase(Locale.ROOT)
            .replace("/", "")
            .replace("-", "")
            .replace("_", "")
            .replace(" ", "")
            .trim()

    fun decimalsFor(symbol: String): Int {
        val s = canonical(symbol)
        return when {
            s == "DXY" -> 3
            s in setOf(
                "XAUUSD", "XAGUSD", "XPTUSD", "XPDUSD",
                "BTCUSD", "ETHUSD", "BNBUSD", "SOLUSD", "LTCUSD", "AVAXUSD", "BCHUSD",
                "USOIL", "UKOIL", "US30", "NAS100", "SPX500", "GER40", "UK100", "JP225",
                "AAPL", "TSLA", "NVDA", "MSFT", "AMZN", "GOOGL", "META",
            ) -> 2
            s in setOf("XRPUSD", "ADAUSD", "DOGEUSD", "DOTUSD", "LINKUSD", "TONUSD", "MATICUSD", "NGAS") -> 4
            s.endsWith("JPY") -> 3
            s.length in 1..5 && s.all { it.isLetter() } -> 2
            else -> 5
        }
    }

    fun contractSize(symbol: String): Double {
        val s = canonical(symbol)
        return when {
            s in setOf("XAUUSD", "XPTUSD", "XPDUSD") -> 100.0
            s == "XAGUSD" -> 5000.0
            s == "USOIL" || s == "UKOIL" -> 1000.0
            s == "NGAS" -> 10_000.0
            s == "DXY" || s in setOf("US30", "NAS100", "SPX500", "GER40", "UK100", "JP225") -> 1.0
            s.endsWith("USD") && s.removeSuffix("USD") in CRYPTO_BASES -> 1.0
            s.length in 1..5 && s.all { it.isLetter() } -> 1.0
            else -> 100_000.0
        }
    }
}

enum class SignalOutcome(val label: String) {
    PENDING("LIVE"),
    WIN("WIN"),
    LOSS("LOSS"),
}

data class SignalHistoryItem(
    val id: String,
    val symbol: String,
    val timeframeLabel: String,
    val signal: SignalType,
    val score: Int,
    val entry: Double,
    val tp: Double,
    val sl: Double,
    val createdAtMillis: Long,
    val outcome: SignalOutcome = SignalOutcome.PENDING,
    val resolvedPrice: Double? = null,
    val resolvedAtMillis: Long? = null,
)

fun evaluateSignalHistoryOutcomes(
    history: List<SignalHistoryItem>,
    symbol: String,
    livePrice: Double?,
    candles: List<Candle> = emptyList(),
    nowMillis: Long = System.currentTimeMillis(),
): List<SignalHistoryItem> {
    val norm = SymbolCatalog.normalize(symbol)
    var changed = false
    val updated = history.map { item ->
        if (item.outcome != SignalOutcome.PENDING || SymbolCatalog.normalize(item.symbol) != norm) {
            return@map item
        }
        val tf = Timeframe.entries.firstOrNull { it.label.equals(item.timeframeLabel, ignoreCase = true) }
        val startBucketMs = tf?.let { candleBucketStartMillis(item.createdAtMillis, it) } ?: item.createdAtMillis

        var resolvedOutcome: SignalOutcome? = null
        var resolvedPx: Double? = null

        // Check candles formed at/after signal creation first
        for (candle in candles) {
            val cMs = parseCandleUtcMillis(candle.datetime) ?: continue
            if (cMs < startBucketMs) continue
            if (item.signal == SignalType.BUY) {
                val hitTp = candle.high >= item.tp
                val hitSl = candle.low <= item.sl
                if (hitTp && hitSl) {
                    resolvedOutcome = if (abs(candle.open - item.tp) <= abs(candle.open - item.sl)) {
                        SignalOutcome.WIN
                    } else {
                        SignalOutcome.LOSS
                    }
                    resolvedPx = if (resolvedOutcome == SignalOutcome.WIN) item.tp else item.sl
                    break
                } else if (hitTp) {
                    resolvedOutcome = SignalOutcome.WIN
                    resolvedPx = item.tp
                    break
                } else if (hitSl) {
                    resolvedOutcome = SignalOutcome.LOSS
                    resolvedPx = item.sl
                    break
                }
            } else if (item.signal == SignalType.SELL) {
                val hitTp = candle.low <= item.tp
                val hitSl = candle.high >= item.sl
                if (hitTp && hitSl) {
                    resolvedOutcome = if (abs(candle.open - item.tp) <= abs(candle.open - item.sl)) {
                        SignalOutcome.WIN
                    } else {
                        SignalOutcome.LOSS
                    }
                    resolvedPx = if (resolvedOutcome == SignalOutcome.WIN) item.tp else item.sl
                    break
                } else if (hitTp) {
                    resolvedOutcome = SignalOutcome.WIN
                    resolvedPx = item.tp
                    break
                } else if (hitSl) {
                    resolvedOutcome = SignalOutcome.LOSS
                    resolvedPx = item.sl
                    break
                }
            }
        }

        // Also check real-time tick price
        if (resolvedOutcome == null && livePrice != null && livePrice > 0.0) {
            if (item.signal == SignalType.BUY) {
                if (livePrice >= item.tp) {
                    resolvedOutcome = SignalOutcome.WIN
                    resolvedPx = item.tp
                } else if (livePrice <= item.sl) {
                    resolvedOutcome = SignalOutcome.LOSS
                    resolvedPx = item.sl
                }
            } else if (item.signal == SignalType.SELL) {
                if (livePrice <= item.tp) {
                    resolvedOutcome = SignalOutcome.WIN
                    resolvedPx = item.tp
                } else if (livePrice >= item.sl) {
                    resolvedOutcome = SignalOutcome.LOSS
                    resolvedPx = item.sl
                }
            }
        }

        if (resolvedOutcome != null) {
            changed = true
            item.copy(
                outcome = resolvedOutcome,
                resolvedPrice = resolvedPx,
                resolvedAtMillis = nowMillis,
            )
        } else {
            item
        }
    }
    return if (changed) updated else history
}

sealed interface AppDestination {
    data object Home : AppDestination
    data class Details(val symbol: String) : AppDestination
    data object Settings : AppDestination
    data object History : AppDestination
}

enum class ApiKeySlotStatus(val label: String) {
    ACTIVE("ACTIVE"),
    READY("READY"),
    LIMIT_SES("LIMITED"),
    INVALID("INVALID"),
    EMPTY("EMPTY"),
}

data class ApiKeyPoolStatus(
    val activeKeyIndex: Int,
    val rateLimitedKeyIndices: Set<Int>,
    val invalidKeyIndices: Set<Int> = emptySet(),
)

data class ScannerUiState(
    val apiKeys: List<String> = List(7) { "" },
    val activeApiKeyIndex: Int = 0,
    val rateLimitedKeyIndices: Set<Int> = emptySet(),
    val invalidApiKeyIndices: Set<Int> = emptySet(),
    val apiKeyError: String? = null,
    val lastFailoverFromKeyIndex: Int? = null,
    val boardEnabled: Boolean = true, // Total Board master ON/OFF switch (above WhatsApp logo)
    val botEnabled: Boolean = true,   // Existing Scan ON/OFF switch (separate from Board switch)
    val watchlist: List<String> = SymbolCatalog.DEFAULT_WATCHLIST,
    val selectedTimeframe: Timeframe = Timeframe.DEFAULT,
    val detailTimeframe: Timeframe = Timeframe.DEFAULT,
    val searchQuery: String = "",
    val searchResults: List<PairCatalogItem> = emptyList(),
    val snapshots: Map<String, MarketSnapshot> = emptyMap(),
    val detailSnapshot: MarketSnapshot? = null,
    val detailCandleAnalysis1m: CandleAnalysis? = null,
    val detailCandleAnalysis5m: CandleAnalysis? = null,
    val signalHistory: List<SignalHistoryItem> = emptyList(),
    val destination: AppDestination = AppDestination.Home,
    val globalStatus: String? = null,
    val isRateLimited: Boolean = false,
    val isScanningAll: Boolean = false,
    val lastGlobalScanMillis: Long = 0L,
    val notificationsEnabled: Boolean = true,
    val soundEnabled: Boolean = false,
    val vibrationEnabled: Boolean = false,
    val isPinUnlocked: Boolean = false,
    val clockText: String = "",
    val autoScanCountdownSec: Int = 18,
    val detailAutoScanCountdownSec: Int = 9,
    val candleExpiryText: String = "--:--",
    val candleExpiryRemainingSec: Long = 0L,
    val detailExpiryText: String = "--:--",
    val detailExpiryRemainingSec: Long = 0L,
    val signalFilter: SignalFilter = SignalFilter.ALL,
    val settingsSavedMessage: String? = null,
    val settingsLoaded: Boolean = false,
) {
    /**
     * Top 1-3 fixed: XAUUSD (#1 pinned), DXY (#2), BTCUSD (#3).
     * From 4th position: all remaining markets sorted by strongest signal first (active signal + score).
     */
    val orderedSymbols: List<String>
        get() {
            val fixed = SymbolCatalog.PINNED_TOP
            val rest = watchlist
                .map { SymbolCatalog.normalize(it) }
                .filter { it.isNotEmpty() && it !in fixed }
                .distinct()
            val sortedRest = rest.withIndex().sortedWith(
                compareByDescending<IndexedValue<String>> { snapshots[it.value]?.hasData == true }
                    .thenByDescending {
                        val sig = snapshots[it.value]?.signal
                        sig == SignalType.BUY || sig == SignalType.SELL
                    }
                    .thenByDescending { snapshots[it.value]?.score ?: -1 }
                    .thenBy { it.index }
            ).map { it.value }
            return fixed + sortedRest
        }
    val validApiKeys: List<String>
        get() = apiKeys.map { it.trim() }.filter { it.isNotEmpty() }
    val validApiKeyIndices: List<Int>
        get() = apiKeys.mapIndexedNotNull { idx, key -> idx.takeIf { key.isNotBlank() } }
    /**
     * Resolves the currently running primary API key slot index:
     * prefers activeApiKeyIndex when configured and not rate-limited; otherwise
     * auto-selects the first non-limited valid key. Returns -1 when no key is saved.
     */
    val hasInvalidApiKeyOnly: Boolean
        get() = validApiKeyIndices.isNotEmpty() && validApiKeyIndices.all { it in invalidApiKeyIndices }
    val effectivePrimaryKeyIndex: Int
        get() {
            val valid = validApiKeyIndices.filter { it !in invalidApiKeyIndices }
            if (valid.isEmpty()) return -1
            if (activeApiKeyIndex in valid && activeApiKeyIndex !in rateLimitedKeyIndices) {
                return activeApiKeyIndex
            }
            return valid.firstOrNull { it !in rateLimitedKeyIndices }
                ?: activeApiKeyIndex.takeIf { it in valid }
                ?: valid.first()
        }
    fun apiKeySlotStatus(slotIdx: Int): ApiKeySlotStatus {
        val savedKey = apiKeys.getOrNull(slotIdx)?.trim().orEmpty()
        if (savedKey.isEmpty()) return ApiKeySlotStatus.EMPTY
        if (slotIdx in invalidApiKeyIndices) return ApiKeySlotStatus.INVALID
        if (slotIdx in rateLimitedKeyIndices) return ApiKeySlotStatus.LIMIT_SES
        if (slotIdx == effectivePrimaryKeyIndex) return ApiKeySlotStatus.ACTIVE
        return ApiKeySlotStatus.READY
    }
    val activeApiKeyCount: Int
        get() = (0 until 7).count { apiKeySlotStatus(it) == ApiKeySlotStatus.ACTIVE }
    val readyApiKeyCount: Int
        get() = (0 until 7).count { apiKeySlotStatus(it) == ApiKeySlotStatus.READY }
    val limitedApiKeyCount: Int
        get() = (0 until 7).count { apiKeySlotStatus(it) == ApiKeySlotStatus.LIMIT_SES }
    val invalidApiKeyCount: Int
        get() = (0 until 7).count { apiKeySlotStatus(it) == ApiKeySlotStatus.INVALID }
    val hasApiKey: Boolean
        get() = validApiKeys.isNotEmpty()
    /** Logo glows green only when both Board and Scan are active and API key is valid; red otherwise. */
    val isSystemGlowOn: Boolean
        get() = boardEnabled && botEnabled && !hasInvalidApiKeyOnly

    val upSignalCount: Int
        get() = if (!hasApiKey) 0 else orderedSymbols.count { sym ->
            val snap = snapshots[sym]
            snap?.hasData == true && snap.signal == SignalType.BUY
        }

    val downSignalCount: Int
        get() = if (!hasApiKey) 0 else orderedSymbols.count { sym ->
            val snap = snapshots[sym]
            snap?.hasData == true && snap.signal == SignalType.SELL
        }

    val waitSignalCount: Int
        get() = orderedSymbols.count { sym ->
            val snap = snapshots[sym]
            !hasApiKey || snap == null || !snap.hasData || snap.signal == SignalType.WAIT
        }

    fun matchesFilter(symbol: String): Boolean = when (signalFilter) {
        SignalFilter.ALL -> true
        SignalFilter.UP -> hasApiKey && snapshots[symbol]?.hasData == true && snapshots[symbol]?.signal == SignalType.BUY
        SignalFilter.DOWN -> hasApiKey && snapshots[symbol]?.hasData == true && snapshots[symbol]?.signal == SignalType.SELL
        SignalFilter.WAIT -> !hasApiKey || snapshots[symbol]?.hasData != true || snapshots[symbol]?.signal == SignalType.WAIT
    }
}

fun formatPrice(value: Double?, symbol: String): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "--"
    val dec = SymbolCatalog.decimalsFor(symbol)
    return String.format(Locale.US, "%.${dec}f", value)
}

fun formatSignedPrice(value: Double?, symbol: String): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "--"
    val dec = SymbolCatalog.decimalsFor(symbol)
    val sign = if (value > 0) "+" else ""
    return "$sign${String.format(Locale.US, "%.${dec}f", value)}"
}

fun formatIndicator(value: Double?, decimals: Int = 2): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "--"
    return String.format(Locale.US, "%.${decimals}f", value)
}

private val MALAYSIA_TIMEZONE: TimeZone = TimeZone.getTimeZone("Asia/Kuala_Lumpur")
private val UTC_TIMEZONE: TimeZone = TimeZone.getTimeZone("UTC")

fun formatClock(millis: Long = System.currentTimeMillis()): String {
    val sdf = SimpleDateFormat("hh:mm:ss a", Locale.US)
    sdf.timeZone = MALAYSIA_TIMEZONE
    return sdf.format(Date(millis))
}

fun formatShortTime(millis: Long): String {
    if (millis <= 0L) return "--:--:--"
    val sdf = SimpleDateFormat("h:mm:ss a", Locale.US)
    sdf.timeZone = MALAYSIA_TIMEZONE
    return sdf.format(Date(millis))
}

fun parseCandleUtcMillis(datetime: String): Long? {
    val clean = datetime.trim()
    if (clean.isEmpty()) return null
    val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd")
    for (pattern in patterns) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = UTC_TIMEZONE
                isLenient = false
            }.parse(clean)?.time
        }.getOrNull()
        if (parsed != null) return parsed
    }
    return null
}

fun candleBucketStartMillis(epochMillis: Long, timeframe: Timeframe): Long {
    val dur = timeframe.durationMillis()
    return Math.floorDiv(epochMillis, dur) * dur
}

fun formatCandleUtcDatetime(epochMillis: Long, timeframe: Timeframe): String {
    val pattern = if (timeframe == Timeframe.D1) "yyyy-MM-dd" else "yyyy-MM-dd HH:mm:ss"
    return SimpleDateFormat(pattern, Locale.US).apply {
        timeZone = UTC_TIMEZONE
    }.format(Date(epochMillis))
}

fun formatCandleDisplayTime(datetime: String, timeframe: Timeframe): String {
    val millis = parseCandleUtcMillis(datetime) ?: return datetime.takeLast(8)
    val pattern = when (timeframe) {
        Timeframe.D1 -> "MM/dd"
        Timeframe.H4 -> "MM/dd HH:mm"
        else -> "HH:mm"
    }
    return SimpleDateFormat(pattern, Locale.US).apply {
        timeZone = MALAYSIA_TIMEZONE
    }.format(Date(millis))
}

fun remainingCandleSeconds(timeframe: Timeframe, nowMillis: Long = System.currentTimeMillis()): Long {
    val tfSec = (timeframe.durationMillis() / 1_000L).coerceAtLeast(1L)
    val nowSec = nowMillis / 1_000L
    val elapsed = Math.floorMod(nowSec, tfSec)
    return tfSec - elapsed
}

fun formatCandleCountdown(timeframe: Timeframe, nowMillis: Long = System.currentTimeMillis()): String {
    val remainingSec = remainingCandleSeconds(timeframe, nowMillis)
    val minutes = remainingSec / 60L
    val seconds = remainingSec % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

fun pocketOptionEntryHint(
    signal: SignalType,
    remainingSec: Long,
    timeframe: Timeframe,
): String {
    val closingSoonSec = if (timeframe == Timeframe.M1) 12L else 20L
    return when {
        signal == SignalType.WAIT -> "WAIT • No clean setup yet"
        remainingSec <= closingSoonSec -> "EXP ${timeframe.label} • Enter next candle open"
        signal == SignalType.BUY -> "CALL (UP) • EXP ${timeframe.label}"
        else -> "PUT (DOWN) • EXP ${timeframe.label}"
    }
}

/**
 * Estimates USD profit/loss for a given lot size and price distance.
 * Returns null if snapshot lacks entry/SL/TP or valid lot size.
 */
data class RiskEstimate(
    val profitUsd: Double,
    val lossUsd: Double,
    val isApproximate: Boolean,
)

fun estimateRiskUsd(
    symbol: String,
    entry: Double?,
    tp: Double?,
    sl: Double?,
    lots: Double,
    allSnapshots: Map<String, MarketSnapshot>,
): RiskEstimate? {
    if (entry == null || tp == null || sl == null || entry <= 0.0 || lots <= 0.0) return null
    val s = SymbolCatalog.normalize(symbol)
    val contract = SymbolCatalog.contractSize(s)
    val tpDiff = abs(tp - entry)
    val slDiff = abs(entry - sl)
    val quote = if (s.length == 6) s.substring(3, 6) else "USD"
    val base = if (s.length == 6) s.substring(0, 3) else ""

    return when {
        quote == "USD" -> RiskEstimate(
            profitUsd = tpDiff * contract * lots,
            lossUsd = slDiff * contract * lots,
            isApproximate = false,
        )
        base == "USD" -> RiskEstimate(
            profitUsd = (tpDiff * contract * lots) / entry,
            lossUsd = (slDiff * contract * lots) / entry,
            isApproximate = false,
        )
        else -> {
            val usdToQuote = allSnapshots["USD$quote"]?.price?.takeIf { it > 0.0 }
            val quoteToUsd = allSnapshots["${quote}USD"]?.price?.takeIf { it > 0.0 }
            when {
                usdToQuote != null -> RiskEstimate(
                    profitUsd = (tpDiff * contract * lots) / usdToQuote,
                    lossUsd = (slDiff * contract * lots) / usdToQuote,
                    isApproximate = false,
                )
                quoteToUsd != null -> RiskEstimate(
                    profitUsd = tpDiff * contract * lots * quoteToUsd,
                    lossUsd = slDiff * contract * lots * quoteToUsd,
                    isApproximate = false,
                )
                quote == "JPY" -> {
                    val approxUsdJpy = 152.0
                    RiskEstimate(
                        profitUsd = (tpDiff * contract * lots) / approxUsdJpy,
                        lossUsd = (slDiff * contract * lots) / approxUsdJpy,
                        isApproximate = true,
                    )
                }
                quote == "GBP" -> {
                    val approx = 1.27
                    RiskEstimate(
                        profitUsd = tpDiff * contract * lots * approx,
                        lossUsd = slDiff * contract * lots * approx,
                        isApproximate = true,
                    )
                }
                quote == "AUD" -> {
                    val approx = 0.65
                    RiskEstimate(
                        profitUsd = tpDiff * contract * lots * approx,
                        lossUsd = slDiff * contract * lots * approx,
                        isApproximate = true,
                    )
                }
                quote == "CAD" -> {
                    val approx = 1.38
                    RiskEstimate(
                        profitUsd = (tpDiff * contract * lots) / approx,
                        lossUsd = (slDiff * contract * lots) / approx,
                        isApproximate = true,
                    )
                }
                quote == "CHF" -> {
                    val approx = 0.88
                    RiskEstimate(
                        profitUsd = (tpDiff * contract * lots) / approx,
                        lossUsd = (slDiff * contract * lots) / approx,
                        isApproximate = true,
                    )
                }
                quote == "NZD" -> {
                    val approx = 0.59
                    RiskEstimate(
                        profitUsd = tpDiff * contract * lots * approx,
                        lossUsd = slDiff * contract * lots * approx,
                        isApproximate = true,
                    )
                }
                else -> RiskEstimate(
                    profitUsd = tpDiff * contract * lots,
                    lossUsd = slDiff * contract * lots,
                    isApproximate = true,
                )
            }
        }
    }
}
