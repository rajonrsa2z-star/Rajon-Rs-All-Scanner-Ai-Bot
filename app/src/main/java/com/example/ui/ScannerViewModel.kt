package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDestination
import com.example.data.CandleAnalysis
import com.example.data.CandleAnalyzer
import com.example.data.MarketRepository
import com.example.data.MarketSnapshot
import com.example.data.PreferencesRepository
import com.example.data.ScanResult
import com.example.data.ScannerUiState
import com.example.data.SignalEngine
import com.example.data.SignalFilter
import com.example.data.SignalHistoryItem
import com.example.data.SignalHoldTracker
import com.example.data.SignalOutcome
import com.example.data.SignalType
import com.example.data.SymbolCatalog
import com.example.data.Timeframe
import com.example.data.TrendDirection
import com.example.data.evaluateSignalHistoryOutcomes
import com.example.data.formatCandleCountdown
import com.example.data.formatClock
import com.example.data.remainingCandleSeconds
import com.example.util.SignalNotifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class ScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val preferences = PreferencesRepository(application.applicationContext)
    private val repository = MarketRepository(
        enableTradingViewXauUsd = true,
        preferTradingViewSpot = false,
        strictApiKeyValidation = true,
    )
    private val notifier = SignalNotifier(application.applicationContext)

    private val _uiState = MutableStateFlow(ScannerUiState(clockText = formatClock()))
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    private val homeScanMutex = Mutex()
    private val detailScanMutex = Mutex()
    private val refreshingSymbols = ConcurrentHashMap.newKeySet<String>()
    private val lastAlertState = ConcurrentHashMap<String, Pair<SignalType, Int>>()
    private val liveTickRunning = AtomicBoolean(false)
    private val historyLock = Any()
    private val signalHoldTracker = SignalHoldTracker()
    private val latestDxySnapshots = ConcurrentHashMap<Timeframe, MarketSnapshot>()
    private val latestUs100HtfTrends = ConcurrentHashMap<Timeframe, Pair<TrendDirection, Long>>()
    private val latestM1Momentum = ConcurrentHashMap<String, TrendDirection>()
    private val macroRefreshingKeys = ConcurrentHashMap.newKeySet<String>()
    private val lastRolloverRefreshMs = ConcurrentHashMap<String, Long>()
    private val lastDetailRestTickMs = ConcurrentHashMap<String, Long>()

    private var homeAutoScanJob: Job? = null
    private var liveTickJob: Job? = null
    private var detailTickJob: Job? = null
    private var detailManualJob: Job? = null
    private var detailRefreshJob: Job? = null
    private var fullScanJob: Job? = null
    private var rateLimitUntilMillis: Long = 0L
    private var homeLiveTickCursor = 0
    @Volatile
    private var nextAutoScanMillis: Long = System.currentTimeMillis() + HOME_AUTO_SCAN_MS
    @Volatile
    private var nextDetailAutoScanMillis: Long = System.currentTimeMillis() + DETAIL_SCAN_INTERVAL_MS

    companion object {
        private const val LIVE_TICK_INTERVAL_MS = 1_000L
        private const val HOME_AUTO_SCAN_MS = MarketRepository.HOME_AUTO_SCAN_MS // 18 seconds
        private const val DETAIL_SCAN_INTERVAL_MS = MarketRepository.PAIR_DETAIL_SCAN_MS // 9 seconds
        private const val RATE_LIMIT_BACKOFF_MS = 12_000L
        const val SPLASH_PIN = "959432"
    }

    init {
        startClock()
        observeSettings()
        startAutoLoops()
    }

    private fun startClock() {
        viewModelScope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                releaseExpiredSignalHolds(now)
                val maxSec = (HOME_AUTO_SCAN_MS / 1_000L).toInt()
                val remSec = ((nextAutoScanMillis - now + 500L) / 1_000L).toInt().coerceIn(0, maxSec)
                val maxDetailSec = (DETAIL_SCAN_INTERVAL_MS / 1_000L).toInt()
                val detailRemSec = ((nextDetailAutoScanMillis - now + 500L) / 1_000L).toInt().coerceIn(0, maxDetailSec)
                _uiState.update { s ->
                    val pool = if (s.hasApiKey) repository.getKeyPoolStatus(s.apiKeys) else null
                    val nextActive = pool?.activeKeyIndex?.takeIf { it >= 0 } ?: if (pool?.invalidKeyIndices?.isNotEmpty() == true && pool.invalidKeyIndices.size >= s.validApiKeys.size) -1 else s.activeApiKeyIndex
                    val nextLimited = pool?.rateLimitedKeyIndices ?: emptySet()
                    val nextInvalid = pool?.invalidKeyIndices ?: emptySet()
                    val failoverFrom = when {
                        nextLimited.isEmpty() -> null
                        nextActive != s.activeApiKeyIndex && s.activeApiKeyIndex in nextLimited -> s.activeApiKeyIndex
                        else -> s.lastFailoverFromKeyIndex
                    }
                    val mainTf = s.selectedTimeframe
                    val detTf = s.detailTimeframe
                    s.copy(
                        clockText = formatClock(now),
                        autoScanCountdownSec = remSec,
                        detailAutoScanCountdownSec = detailRemSec,
                        candleExpiryText = formatCandleCountdown(mainTf, now),
                        candleExpiryRemainingSec = remainingCandleSeconds(mainTf, now),
                        detailExpiryText = formatCandleCountdown(detTf, now),
                        detailExpiryRemainingSec = remainingCandleSeconds(detTf, now),
                        activeApiKeyIndex = nextActive,
                        rateLimitedKeyIndices = nextLimited,
                        invalidApiKeyIndices = nextInvalid,
                        lastFailoverFromKeyIndex = failoverFrom,
                        isRateLimited = if (s.hasApiKey && nextLimited.size < s.validApiKeys.size && s.isRateLimited) false else s.isRateLimited,
                    )
                }
                delay(1_000L)
            }
        }
    }

    private fun releaseExpiredSignalHolds(now: Long) {
        val released = signalHoldTracker.releaseExpired(now)
        if (released.isEmpty()) return
        released.forEach { snap ->
            val key = "${snap.symbol}|${snap.timeframe.label}"
            lastAlertState[key] = snap.signal to snap.score
        }
        _uiState.update { s ->
            val nextSnaps = s.snapshots.toMutableMap()
            var changed = false
            var nextDetail = s.detailSnapshot
            val destSym = (s.destination as? AppDestination.Details)?.symbol
            released.forEach { releasedSnap ->
                val cur = nextSnaps[releasedSnap.symbol]
                if (cur != null && cur.timeframe == releasedSnap.timeframe && cur != releasedSnap) {
                    nextSnaps[releasedSnap.symbol] = releasedSnap
                    changed = true
                }
                if (destSym == releasedSnap.symbol &&
                    s.detailTimeframe == releasedSnap.timeframe &&
                    nextDetail != null &&
                    nextDetail != releasedSnap
                ) {
                    nextDetail = releasedSnap
                    changed = true
                }
            }
            if (changed) s.copy(snapshots = nextSnaps, detailSnapshot = nextDetail) else s
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            preferences.settingsFlow.collect { saved ->
                val wasLoaded = _uiState.value.settingsLoaded
                val prevKeys = _uiState.value.validApiKeys
                val savedValidKeys = saved.apiKeys.map { it.trim() }.filter { it.isNotEmpty() }
                _uiState.update { current ->
                    val updatedSnapshots = current.snapshots.toMutableMap()
                    val allSyms = SymbolCatalog.PINNED_TOP + saved.watchlist
                    allSyms.distinct().forEach { sym ->
                        if (!updatedSnapshots.containsKey(sym)) {
                            updatedSnapshots[sym] = MarketSnapshot(
                                symbol = sym,
                                timeframe = current.selectedTimeframe,
                                signal = SignalType.WAIT,
                                score = 0,
                                hasData = false,
                                reason = when {
                                    savedValidKeys.isEmpty() -> "Add API key in Settings"
                                    !saved.boardEnabled -> "Board OFF"
                                    !saved.botEnabled -> "Scan OFF"
                                    else -> "Waiting for scan"
                                },
                            )
                        }
                    }
                    current.copy(
                        apiKeys = saved.apiKeys,
                        boardEnabled = saved.boardEnabled,
                        botEnabled = saved.botEnabled,
                        watchlist = saved.watchlist,
                        notificationsEnabled = saved.notificationsEnabled,
                        soundEnabled = saved.soundEnabled,
                        vibrationEnabled = saved.vibrationEnabled,
                        isPinUnlocked = current.isPinUnlocked || saved.isPinUnlocked,
                        signalHistory = if (!wasLoaded && current.signalHistory.isEmpty()) {
                            saved.signalHistory
                        } else {
                            current.signalHistory
                        },
                        settingsLoaded = true,
                        snapshots = updatedSnapshots,
                        searchResults = SymbolCatalog.search(current.searchQuery),
                    )
                }

                if (savedValidKeys.isEmpty()) {
                    signalHoldTracker.clear()
                }
                // Trigger initial scan ONLY when API keys are added and valid (signals stay OFF before keys added)
                if (saved.boardEnabled && saved.botEnabled && savedValidKeys.isNotEmpty() && (!wasLoaded || prevKeys != savedValidKeys)) {
                    triggerFullScan()
                }
            }
        }
    }

    private fun startAutoLoops() {
        restartHomeAutoScanLoop()
        startLiveTickLoop()
        restartDetailAutoLoop()
    }

    /** Main page auto scan strictly every 18 seconds (skipped while viewing a detail chart or during manual full scan). */
    private fun restartHomeAutoScanLoop() {
        homeAutoScanJob?.cancel()
        val now = System.currentTimeMillis()
        nextAutoScanMillis = now + HOME_AUTO_SCAN_MS
        val maxSec = (HOME_AUTO_SCAN_MS / 1_000L).toInt()
        _uiState.update { it.copy(autoScanCountdownSec = maxSec) }
        homeAutoScanJob = viewModelScope.launch {
            while (isActive) {
                while (isActive) {
                    val waitMs = nextAutoScanMillis - System.currentTimeMillis()
                    if (waitMs <= 0L) break
                    delay(waitMs.coerceAtMost(500L))
                }
                if (!isActive) break

                val cycleStart = System.currentTimeMillis()
                nextAutoScanMillis = cycleStart + HOME_AUTO_SCAN_MS
                val state = _uiState.value
                if (state.destination is AppDestination.Home &&
                    state.boardEnabled &&
                    state.botEnabled &&
                    state.hasApiKey &&
                    !state.hasInvalidApiKeyOnly &&
                    !state.isScanningAll &&
                    cycleStart >= rateLimitUntilMillis
                ) {
                    val symbols = state.orderedSymbols
                    for (sym in symbols) {
                        val s = _uiState.value
                        if (!isActive ||
                            s.destination !is AppDestination.Home ||
                            !s.boardEnabled ||
                            !s.botEnabled ||
                            !s.hasApiKey ||
                            s.isScanningAll
                        ) {
                            break
                        }
                        if (System.currentTimeMillis() < rateLimitUntilMillis) break
                        val res = scanSingleInternal(
                            symbol = sym,
                            timeframe = s.selectedTimeframe,
                            isDetailScan = false,
                            ltfCacheTtlMs = 15_000L,
                        )
                        if (res is ScanResult.RateLimited || res is ScanResult.InvalidApiKey) break
                        val fromCache = (res as? ScanResult.Success)?.fromCache == true
                        if (!fromCache) {
                            delay(MarketRepository.pairDelayMs(_uiState.value.validApiKeys.size))
                        }
                    }
                    _uiState.update {
                        it.copy(lastGlobalScanMillis = System.currentTimeMillis())
                    }
                }
                val afterScan = System.currentTimeMillis()
                if (nextAutoScanMillis <= afterScan) {
                    nextAutoScanMillis = afterScan + HOME_AUTO_SCAN_MS
                }
            }
        }
    }

    /** Live 1-second feed: fetches live price from same API feed, updates current candle + SignalEngine + WIN/LOSS every 1s. */
    private fun startLiveTickLoop() {
        liveTickJob?.cancel()
        liveTickJob = viewModelScope.launch {
            delay(LIVE_TICK_INTERVAL_MS)
            while (isActive) {
                val state = _uiState.value
                if (state.boardEnabled && state.botEnabled && state.hasApiKey && !state.hasInvalidApiKeyOnly && liveTickRunning.compareAndSet(false, true)) {
                    try {
                        val dest = state.destination as? AppDestination.Details
                        if (dest != null) {
                            // Live second-by-second movement inside the opened chart screen
                            val isTv = repository.isTradingViewSource(dest.symbol)
                            val now = System.currentTimeMillis()
                            val restMinIntervalMs = if (state.validApiKeys.size >= 4) 1_000L else 2_000L
                            val lastRestMs = lastDetailRestTickMs[dest.symbol] ?: 0L
                            if (state.detailSnapshot?.hasData == true && (isTv || (now - lastRestMs) >= restMinIntervalMs)) {
                                if (!isTv) lastDetailRestTickMs[dest.symbol] = now
                                tickSymbolEverySecond(
                                    symbol = dest.symbol,
                                    timeframe = state.detailTimeframe,
                                    apiKeys = state.apiKeys,
                                    isDetailView = true,
                                )
                            }
                        } else if (state.destination is AppDestination.Home) {
                            if (state.snapshots[SymbolCatalog.PINNED_GOLD]?.hasData == true) {
                                tickSymbolEverySecond(
                                    symbol = SymbolCatalog.PINNED_GOLD,
                                    timeframe = state.selectedTimeframe,
                                    apiKeys = state.apiKeys,
                                    isDetailView = false,
                                )
                            }
                            val candidates = state.orderedSymbols.filter { sym ->
                                sym != SymbolCatalog.PINNED_GOLD && state.snapshots[sym]?.hasData == true
                            }
                            if (candidates.isNotEmpty()) {
                                val sym = candidates[Math.floorMod(homeLiveTickCursor++, candidates.size)]
                                tickSymbolEverySecond(
                                    symbol = sym,
                                    timeframe = state.selectedTimeframe,
                                    apiKeys = state.apiKeys,
                                    isDetailView = false,
                                )
                            }
                        }
                    } finally {
                        liveTickRunning.set(false)
                    }
                }
                val remMs = 1_000L - (System.currentTimeMillis() % 1_000L)
                delay(remMs.coerceIn(200L, LIVE_TICK_INTERVAL_MS))
            }
        }
    }

    /** Inside market detail chart page: auto scan & sync real OHLC candles strictly every 9 seconds. */
    private fun restartDetailAutoLoop() {
        detailTickJob?.cancel()
        val startNow = System.currentTimeMillis()
        nextDetailAutoScanMillis = startNow + DETAIL_SCAN_INTERVAL_MS
        val maxDetailSec = (DETAIL_SCAN_INTERVAL_MS / 1_000L).toInt()
        _uiState.update { it.copy(detailAutoScanCountdownSec = maxDetailSec) }
        detailTickJob = viewModelScope.launch {
            while (isActive) {
                while (isActive) {
                    val waitMs = nextDetailAutoScanMillis - System.currentTimeMillis()
                    if (waitMs <= 0L) break
                    delay(waitMs.coerceAtMost(500L))
                }
                if (!isActive) break

                val cycleStart = System.currentTimeMillis()
                nextDetailAutoScanMillis = cycleStart + DETAIL_SCAN_INTERVAL_MS
                val state = _uiState.value
                val dest = state.destination as? AppDestination.Details
                if (dest != null &&
                    state.boardEnabled &&
                    state.botEnabled &&
                    state.hasApiKey &&
                    !state.hasInvalidApiKeyOnly &&
                    cycleStart >= rateLimitUntilMillis
                ) {
                    scanSingleInternal(
                        symbol = dest.symbol,
                        timeframe = state.detailTimeframe,
                        isDetailScan = true,
                        forceRefreshLtf = true,
                        ltfCacheTtlMs = 0L,
                    )
                }
                val afterScan = System.currentTimeMillis()
                if (nextDetailAutoScanMillis <= afterScan) {
                    nextDetailAutoScanMillis = afterScan + DETAIL_SCAN_INTERVAL_MS
                }
            }
        }
    }

    private fun currentDxyTrendFor(timeframe: Timeframe): TrendDirection? {
        val dxySnap = latestDxySnapshots[timeframe]
            ?: _uiState.value.snapshots[SymbolCatalog.SECOND_DXY]?.takeIf { it.hasData && it.timeframe == timeframe }
        return SignalEngine.resolveHtfTrend(dxySnap)
    }

    private fun currentUs100TrendFor(timeframe: Timeframe): TrendDirection? {
        val cached = latestUs100HtfTrends[timeframe]?.first
        if (cached != null && cached != TrendDirection.FLAT) return cached
        val snap = _uiState.value.snapshots["NAS100"]?.takeIf { it.hasData && it.timeframe == timeframe }
        return SignalEngine.resolveHtfTrend(snap)
    }

    private fun reEvaluateGoldWithDxy(timeframe: Timeframe, dxyTrend: TrendDirection?) {
        reEvaluateSymbolWithMacro(
            symbol = SymbolCatalog.PINNED_GOLD,
            timeframe = timeframe,
            dxyTrend = dxyTrend,
            us100Trend = null,
        )
    }

    private fun reEvaluateBtcWithMacro(
        timeframe: Timeframe,
        dxyTrend: TrendDirection?,
        us100Trend: TrendDirection?,
    ) {
        reEvaluateSymbolWithMacro(
            symbol = SymbolCatalog.THIRD_BTC,
            timeframe = timeframe,
            dxyTrend = dxyTrend,
            us100Trend = us100Trend,
        )
    }

    private fun reEvaluateSymbolWithMacro(
        symbol: String,
        timeframe: Timeframe,
        dxyTrend: TrendDirection?,
        us100Trend: TrendDirection?,
    ) {
        val normSym = SymbolCatalog.canonical(symbol)
        val updatedRaw = repository.reEvaluateCachedSymbolWithMacro(
            symbol = symbol,
            timeframe = timeframe,
            dxyTrend = dxyTrend,
            us100Trend = us100Trend,
            m1MomentumDirection = if (timeframe == Timeframe.M5) latestM1Momentum[normSym] else null,
        ) ?: return
        val updatedHeld = signalHoldTracker.applyHold(updatedRaw, System.currentTimeMillis())
        processSnapshotHistoryAndAlerts(updatedHeld, evaluateOnly = false)
        _uiState.update { s ->
            val nextSnaps = s.snapshots.toMutableMap()
            if (timeframe == s.selectedTimeframe || !nextSnaps.containsKey(symbol)) {
                nextSnaps[symbol] = updatedHeld
            }
            val destSym = (s.destination as? AppDestination.Details)?.symbol
            val nextDetail = if (destSym == symbol && timeframe == s.detailTimeframe) {
                updatedHeld
            } else {
                s.detailSnapshot
            }
            s.copy(snapshots = nextSnaps, detailSnapshot = nextDetail)
        }
    }

    private fun refreshUs100HtfQuietly(timeframe: Timeframe, apiKeys: List<String>) {
        val key = "NAS100|${timeframe.apiInterval}"
        if (!macroRefreshingKeys.add(key)) return
        viewModelScope.launch {
            try {
                val trend = repository.fetchMacroHtfTrend("NAS100", timeframe, apiKeys)
                if (trend != null && trend != TrendDirection.FLAT) {
                    latestUs100HtfTrends[timeframe] = trend to System.currentTimeMillis()
                    reEvaluateBtcWithMacro(
                        timeframe = timeframe,
                        dxyTrend = currentDxyTrendFor(timeframe),
                        us100Trend = trend,
                    )
                }
            } finally {
                macroRefreshingKeys.remove(key)
            }
        }
    }

    private suspend fun tickSymbolEverySecond(
        symbol: String,
        timeframe: Timeframe,
        apiKeys: List<String>,
        isDetailView: Boolean,
    ) {
        val norm = SymbolCatalog.normalize(symbol)
        val livePrice = repository.fetchLivePrice(norm, apiKeys)
        val livePool = repository.getKeyPoolStatus(apiKeys)
        if (livePrice == null) {
            _uiState.update { s ->
                val nextActive = livePool.activeKeyIndex.takeIf { it >= 0 } ?: s.activeApiKeyIndex
                val failoverFrom = when {
                    livePool.rateLimitedKeyIndices.isEmpty() -> null
                    nextActive != s.activeApiKeyIndex && s.activeApiKeyIndex in livePool.rateLimitedKeyIndices -> s.activeApiKeyIndex
                    else -> s.lastFailoverFromKeyIndex
                }
                if (nextActive == s.activeApiKeyIndex &&
                    livePool.rateLimitedKeyIndices == s.rateLimitedKeyIndices &&
                    failoverFrom == s.lastFailoverFromKeyIndex
                ) {
                    s
                } else {
                    s.copy(
                        activeApiKeyIndex = nextActive,
                        rateLimitedKeyIndices = livePool.rateLimitedKeyIndices,
                        lastFailoverFromKeyIndex = failoverFrom,
                    )
                }
            }
            return
        }
        val nowMillis = System.currentTimeMillis()
        val dxyTrend = if (norm == SymbolCatalog.PINNED_GOLD || norm == SymbolCatalog.THIRD_BTC) {
            currentDxyTrendFor(timeframe)
        } else null
        val us100Trend = if (norm == SymbolCatalog.THIRD_BTC) {
            currentUs100TrendFor(timeframe)
        } else null
        val canonTickSym = SymbolCatalog.canonical(norm)
        val m1DirForTick = if (timeframe == Timeframe.M5) latestM1Momentum[canonTickSym] else null
        val tickResult = repository.applyLiveTick(
            symbol = norm,
            timeframe = timeframe,
            livePrice = livePrice,
            nowMillis = nowMillis,
            dxyTrend = dxyTrend,
            us100Trend = us100Trend,
            m1MomentumDirection = m1DirForTick,
        ) ?: return

        val updatedSnap = signalHoldTracker.applyHold(tickResult.snapshot, nowMillis)
        if (norm == SymbolCatalog.SECOND_DXY) {
            latestDxySnapshots[timeframe] = tickResult.snapshot
        } else if (norm == "NAS100") {
            SignalEngine.resolveHtfTrend(tickResult.snapshot)?.let { trend ->
                latestUs100HtfTrends[timeframe] = trend to nowMillis
            }
        }
        if (timeframe == Timeframe.M1) {
            val m1Dir = SignalEngine.resolveLastThreeClosedDirection(tickResult.snapshot.chartData?.candles)
            if (m1Dir != null) latestM1Momentum[canonTickSym] = m1Dir else latestM1Momentum.remove(canonTickSym)
        }
        processSnapshotHistoryAndAlerts(updatedSnap, evaluateOnly = false)
        _uiState.update { s ->
            val nextSnaps = s.snapshots.toMutableMap()
            if (timeframe == s.selectedTimeframe || !nextSnaps.containsKey(norm)) {
                nextSnaps[norm] = updatedSnap
            }
            val destSym = (s.destination as? AppDestination.Details)?.symbol
            val nextDetail = if (destSym == norm && timeframe == s.detailTimeframe) {
                updatedSnap
            } else {
                s.detailSnapshot
            }
            val nextActive = livePool.activeKeyIndex.takeIf { it >= 0 } ?: s.activeApiKeyIndex
            val failoverFrom = when {
                livePool.rateLimitedKeyIndices.isEmpty() -> null
                nextActive != s.activeApiKeyIndex && s.activeApiKeyIndex in livePool.rateLimitedKeyIndices -> s.activeApiKeyIndex
                else -> s.lastFailoverFromKeyIndex
            }
            s.copy(
                snapshots = nextSnaps,
                detailSnapshot = nextDetail,
                activeApiKeyIndex = nextActive,
                rateLimitedKeyIndices = livePool.rateLimitedKeyIndices,
                lastFailoverFromKeyIndex = failoverFrom,
            )
        }

        if (norm == SymbolCatalog.SECOND_DXY) {
            val dxyHtf = SignalEngine.resolveHtfTrend(tickResult.snapshot)
            reEvaluateGoldWithDxy(timeframe, dxyHtf)
            reEvaluateBtcWithMacro(timeframe, dxyHtf, currentUs100TrendFor(timeframe))
        } else if (norm == "NAS100") {
            val us100Htf = SignalEngine.resolveHtfTrend(tickResult.snapshot)
            if (us100Htf != null) {
                reEvaluateBtcWithMacro(timeframe, currentDxyTrendFor(timeframe), us100Htf)
            }
        }
        // When a candle minute/interval finishes (00:00 rollover), immediately pull the new real bar from server
        // instead of waiting for the next 9s/18s auto-scan cycle (debounced to prevent duplicate requests).
        if (tickResult.needsSeriesRefresh && (isDetailView || repository.isTradingViewSource(norm))) {
            val rolloverKey = "$canonTickSym|${timeframe.apiInterval}"
            val cooldownMs = if (repository.isTradingViewSource(norm)) 2_000L else 4_500L
            val lastRollover = lastRolloverRefreshMs[rolloverKey] ?: 0L
            if ((nowMillis - lastRollover) >= cooldownMs) {
                lastRolloverRefreshMs[rolloverKey] = nowMillis
                if (isDetailView) {
                    nextDetailAutoScanMillis = nowMillis + DETAIL_SCAN_INTERVAL_MS
                }
                viewModelScope.launch {
                    scanSingleInternal(
                        symbol = norm,
                        timeframe = timeframe,
                        isDetailScan = isDetailView,
                        forceRefreshLtf = true,
                        ltfCacheTtlMs = 0L,
                    )
                }
            }
        }
    }

    fun unlockWithPin(pin: String): Boolean {
        val ok = pin.trim() == SPLASH_PIN
        if (ok) {
            _uiState.update { it.copy(isPinUnlocked = true) }
            viewModelScope.launch {
                preferences.savePinUnlocked(true)
            }
        }
        return ok
    }

    /** Master Total Board ON/OFF switch (positioned above the WhatsApp logo). Separate from Scan ON/OFF. */
    fun setBoardEnabled(enabled: Boolean) {
        if (!enabled) {
            fullScanJob?.cancel()
        }
        _uiState.update {
            it.copy(
                boardEnabled = enabled,
                isScanningAll = if (!enabled) false else it.isScanningAll,
                snapshots = if (!enabled) it.snapshots.mapValues { (_, s) -> s.copy(isScanning = false) } else it.snapshots,
                globalStatus = when {
                    !enabled -> "Board OFF"
                    !it.botEnabled -> "Scan OFF"
                    !it.hasApiKey -> "Add Twelve Data API key in Settings"
                    else -> null
                },
            )
        }
        viewModelScope.launch {
            preferences.saveBoardEnabled(enabled)
            if (enabled && _uiState.value.botEnabled) {
                triggerFullScan()
            }
        }
    }

    /** Existing Scan ON/OFF switch (kept separate from Board ON/OFF). */
    fun setBotEnabled(enabled: Boolean) {
        if (!enabled) {
            fullScanJob?.cancel()
        }
        _uiState.update {
            it.copy(
                botEnabled = enabled,
                isScanningAll = if (!enabled) false else it.isScanningAll,
                snapshots = if (!enabled) it.snapshots.mapValues { (_, s) -> s.copy(isScanning = false) } else it.snapshots,
                globalStatus = when {
                    !it.boardEnabled -> "Board OFF"
                    !enabled -> "Scan OFF"
                    !it.hasApiKey -> "Add Twelve Data API key in Settings"
                    else -> null
                },
            )
        }
        viewModelScope.launch {
            preferences.saveBotEnabled(enabled)
            if (enabled && _uiState.value.boardEnabled) {
                triggerFullScan()
            }
        }
    }

    fun setSignalFilter(filter: SignalFilter) {
        _uiState.update { it.copy(signalFilter = filter) }
    }

    fun selectMainTimeframe(timeframe: Timeframe) {
        val now = System.currentTimeMillis()
        _uiState.update { state ->
            val updated = state.snapshots.mapValues { (_, snap) ->
                snap.copy(
                    timeframe = timeframe,
                    higherTimeframe = timeframe.higherTimeframe(),
                    holdUntilMillis = 0L,
                    isScanning = state.hasApiKey && state.boardEnabled,
                )
            }
            state.copy(
                selectedTimeframe = timeframe,
                candleExpiryText = formatCandleCountdown(timeframe, now),
                candleExpiryRemainingSec = remainingCandleSeconds(timeframe, now),
                snapshots = updated,
                globalStatus = when {
                    !state.boardEnabled -> "Board OFF"
                    !state.hasApiKey -> "Add API key in Settings"
                    !state.botEnabled -> "Scan OFF • Manual scanning ${timeframe.label}…"
                    else -> "Scanning ${timeframe.label}…"
                },
            )
        }
        if (_uiState.value.boardEnabled && _uiState.value.hasApiKey) {
            triggerFullScan()
        }
    }

    /** Instant manual scan across all markets (pinned XAUUSD #1, DXY #2, then sorted markets from #3). */
    fun triggerFullScan() {
        if (!_uiState.value.hasApiKey) {
            _uiState.update { it.copy(isScanningAll = false, globalStatus = "Add API key in Settings") }
            return
        }
        fullScanJob?.cancel()
        rateLimitUntilMillis = 0L
        restartHomeAutoScanLoop()
        val tf = _uiState.value.selectedTimeframe
        val symbols = _uiState.value.orderedSymbols // XAUUSD (#1), DXY (#2), then sorted markets from #3
        _uiState.update {
            it.copy(
                isScanningAll = true,
                isRateLimited = false,
                apiKeyError = null,
                globalStatus = "Scanning ${tf.label}…",
            )
        }
        fullScanJob = viewModelScope.launch {
            val validation = repository.validateApiKeys(_uiState.value.apiKeys)
            if (validation.allInvalid) {
                handleInvalidApiKeyState(validation.invalidKeyIndices)
                return@launch
            }
            if (validation.invalidKeyIndices.isNotEmpty()) {
                _uiState.update { s ->
                    s.copy(invalidApiKeyIndices = validation.invalidKeyIndices)
                }
            }
            val startMs = System.currentTimeMillis()
            for ((idx, sym) in symbols.withIndex()) {
                if (!isActive) break
                val result = scanSingleInternal(
                    symbol = sym,
                    timeframe = tf,
                    isDetailScan = false,
                    overrideRateLimit = true,
                    forceRefreshLtf = true,
                    ltfCacheTtlMs = 0L,
                )
                if (result is ScanResult.InvalidApiKey) {
                    return@launch
                }
                if (result is ScanResult.RateLimited) {
                    _uiState.update {
                        it.copy(
                            isScanningAll = false,
                            isRateLimited = true,
                            rateLimitedKeyIndices = result.rateLimitedKeyIndices,
                            globalStatus = "API limit, waiting",
                        )
                    }
                    return@launch
                }
                val fromCache = (result as? ScanResult.Success)?.fromCache == true
                if (!fromCache && idx < symbols.lastIndex) {
                    val elapsed = System.currentTimeMillis() - startMs
                    val adaptiveDelay = if (elapsed > 4_000L) 120L else MarketRepository.pairDelayMs(_uiState.value.validApiKeys.size)
                    delay(adaptiveDelay)
                }
            }
            _uiState.update {
                it.copy(
                    isScanningAll = false,
                    isRateLimited = false,
                    lastGlobalScanMillis = System.currentTimeMillis(),
                    globalStatus = if (it.hasInvalidApiKeyOnly) "Invalid API Key" else if (it.botEnabled) null else "Scan OFF",
                )
            }
        }
    }

    private fun handleInvalidApiKeyState(invalidIndices: Set<Int>) {
        fullScanJob?.cancel()
        detailManualJob?.cancel()
        detailRefreshJob?.cancel()
        signalHoldTracker.clear()
        lastAlertState.clear()
        _uiState.update { s ->
            val clearedSnapshots = s.snapshots.mapValues { (_, snap) ->
                snap.copy(
                    signal = SignalType.WAIT,
                    score = 0,
                    hasData = false,
                    price = 0.0,
                    entry = null,
                    tp = null,
                    sl = null,
                    chartData = null,
                    priceSource = "",
                    isScanning = false,
                    isRateLimited = false,
                    reason = "Invalid API Key",
                    statusNote = "Invalid API Key",
                )
            }
            val clearedDetail = s.detailSnapshot?.copy(
                signal = SignalType.WAIT,
                score = 0,
                hasData = false,
                price = 0.0,
                entry = null,
                tp = null,
                sl = null,
                chartData = null,
                priceSource = "",
                isScanning = false,
                isRateLimited = false,
                reason = "Invalid API Key",
                statusNote = "Invalid API Key",
            )
            s.copy(
                isScanningAll = false,
                isRateLimited = false,
                activeApiKeyIndex = -1,
                invalidApiKeyIndices = invalidIndices,
                apiKeyError = "Invalid API Key",
                globalStatus = "Invalid API Key",
                snapshots = clearedSnapshots,
                detailSnapshot = clearedDetail,
                detailCandleAnalysis1m = null,
                detailCandleAnalysis5m = null,
            )
        }
    }

    fun openDetails(symbol: String) {
        val normalized = SymbolCatalog.canonical(symbol)
        val currentTf = _uiState.value.selectedTimeframe
        val existing = _uiState.value.snapshots[normalized]
        fullScanJob?.cancel()
        val cached1m = repository.getCachedCandlesForAnalysis(normalized, Timeframe.M1)
            ?.let { CandleAnalyzer.analyze(Timeframe.M1, it) }
        val cached5m = repository.getCachedCandlesForAnalysis(normalized, Timeframe.M5)
            ?.let { CandleAnalyzer.analyze(Timeframe.M5, it) }
        _uiState.update {
            it.copy(
                isScanningAll = false,
                destination = AppDestination.Details(normalized),
                detailTimeframe = currentTf,
                detailCandleAnalysis1m = cached1m,
                detailCandleAnalysis5m = cached5m,
                detailSnapshot = (existing ?: MarketSnapshot(
                    symbol = normalized,
                    timeframe = currentTf,
                    signal = SignalType.WAIT,
                    score = 0,
                    hasData = false,
                    reason = if (!it.hasApiKey) {
                        "Add API key in Settings"
                    } else {
                        "Scanning…"
                    },
                )).copy(
                    isScanning = it.hasApiKey,
                    statusNote = null,
                ),
            )
        }
        val hasFreshExisting = existing != null &&
            existing.hasData &&
            existing.timeframe == currentTf &&
            (System.currentTimeMillis() - existing.lastUpdatedMillis) < DETAIL_SCAN_INTERVAL_MS
        if (_uiState.value.hasApiKey && !hasFreshExisting) {
            scanDetailNow()
        } else {
            _uiState.update { s ->
                val cur = s.detailSnapshot ?: return@update s
                s.copy(detailSnapshot = cur.copy(isScanning = false))
            }
            if (_uiState.value.hasApiKey) {
                refreshDetailCandleAnalysis(normalized, forceRefresh = false)
            }
            restartDetailAutoLoop()
        }
    }

    /** Directly opens the full signal page when user taps a signal notification, preserving full TP/SL details. */
    fun openDetailsFromNotification(
        symbol: String,
        timeframeLabel: String?,
        directionName: String?,
        score: Int?,
        entry: Double?,
        tp: Double?,
        sl: Double?,
        reason: String?,
    ) {
        val normalized = SymbolCatalog.normalize(symbol)
        val tf = Timeframe.entries.firstOrNull { it.label.equals(timeframeLabel, ignoreCase = true) }
            ?: _uiState.value.selectedTimeframe
        val signalType = runCatching {
            if (!directionName.isNullOrBlank()) SignalType.valueOf(directionName.uppercase()) else null
        }.getOrNull()
        val existing = _uiState.value.snapshots[normalized]
        val hasNotifLevels = entry != null && entry > 0.0
        val seededSnapshot = when {
            existing != null && existing.hasData && existing.timeframe == tf -> existing.copy(
                signal = signalType ?: existing.signal,
                score = score ?: existing.score,
                entry = entry ?: existing.entry,
                tp = tp ?: existing.tp,
                sl = sl ?: existing.sl,
                reason = reason?.takeIf { it.isNotBlank() } ?: existing.reason,
            )
            else -> (existing ?: MarketSnapshot(symbol = normalized, timeframe = tf)).copy(
                symbol = normalized,
                timeframe = tf,
                higherTimeframe = tf.higherTimeframe(),
                price = entry ?: existing?.price ?: 0.0,
                entry = entry ?: existing?.entry,
                tp = tp ?: existing?.tp,
                sl = sl ?: existing?.sl,
                signal = signalType ?: existing?.signal ?: SignalType.WAIT,
                score = score ?: existing?.score ?: 0,
                reason = reason?.takeIf { it.isNotBlank() } ?: existing?.reason ?: "Tap SCAN for live chart",
                hasData = hasNotifLevels || (existing?.hasData == true),
            )
        }
        val cached1m = repository.getCachedCandlesForAnalysis(normalized, Timeframe.M1)
            ?.let { CandleAnalyzer.analyze(Timeframe.M1, it) }
        val cached5m = repository.getCachedCandlesForAnalysis(normalized, Timeframe.M5)
            ?.let { CandleAnalyzer.analyze(Timeframe.M5, it) }
        _uiState.update {
            it.copy(
                destination = AppDestination.Details(normalized),
                detailTimeframe = tf,
                detailCandleAnalysis1m = cached1m,
                detailCandleAnalysis5m = cached5m,
                detailSnapshot = seededSnapshot,
            )
        }
        scanDetailNow()
    }

    fun selectDetailTimeframe(timeframe: Timeframe) {
        val dest = _uiState.value.destination as? AppDestination.Details ?: return
        val now = System.currentTimeMillis()
        _uiState.update { state ->
            val currentDetail = state.detailSnapshot ?: MarketSnapshot(dest.symbol, timeframe)
            state.copy(
                detailTimeframe = timeframe,
                detailExpiryText = formatCandleCountdown(timeframe, now),
                detailExpiryRemainingSec = remainingCandleSeconds(timeframe, now),
                detailSnapshot = currentDetail.copy(
                    timeframe = timeframe,
                    higherTimeframe = timeframe.higherTimeframe(),
                    holdUntilMillis = 0L,
                    isScanning = state.hasApiKey,
                ),
            )
        }
        if (_uiState.value.hasApiKey) {
            scanDetailNow()
        }
    }

    /** Instant manual scan inside pair page (executes immediately with zero wait and resets 9s timer). */
    fun scanDetailNow() {
        val dest = _uiState.value.destination as? AppDestination.Details ?: return
        val tf = _uiState.value.detailTimeframe
        if (!_uiState.value.hasApiKey) {
            _uiState.update { s ->
                val cur = s.detailSnapshot ?: MarketSnapshot(symbol = dest.symbol, timeframe = tf)
                s.copy(
                    detailSnapshot = cur.copy(
                        isScanning = false,
                        statusNote = "Add API key in Settings",
                    ),
                )
            }
            return
        }
        fullScanJob?.cancel()
        detailRefreshJob?.cancel()
        detailManualJob?.cancel()
        rateLimitUntilMillis = 0L
        _uiState.update { s ->
            val cur = s.detailSnapshot ?: MarketSnapshot(symbol = dest.symbol, timeframe = tf)
            s.copy(
                isScanningAll = false,
                apiKeyError = null,
                detailSnapshot = cur.copy(
                    timeframe = tf,
                    higherTimeframe = tf.higherTimeframe(),
                    isScanning = true,
                    isRateLimited = false,
                    statusNote = null,
                ),
            )
        }
        restartDetailAutoLoop()
        detailManualJob = viewModelScope.launch {
            val validation = repository.validateApiKeys(_uiState.value.apiKeys)
            if (validation.allInvalid) {
                handleInvalidApiKeyState(validation.invalidKeyIndices)
                return@launch
            }
            if (validation.invalidKeyIndices.isNotEmpty()) {
                _uiState.update { it.copy(invalidApiKeyIndices = validation.invalidKeyIndices) }
            }
            val res = scanSingleInternal(
                symbol = dest.symbol,
                timeframe = tf,
                isDetailScan = true,
                overrideRateLimit = true,
                forceRefreshLtf = true,
                ltfCacheTtlMs = 0L,
            )
            if (res !is ScanResult.InvalidApiKey) {
                refreshDetailCandleAnalysis(dest.symbol, forceRefresh = true)
            }
        }
    }

    private fun refreshDetailCandleAnalysis(symbol: String, forceRefresh: Boolean) {
        val norm = SymbolCatalog.canonical(symbol)
        val keys = _uiState.value.apiKeys
        val maxAge = if (forceRefresh) 5_000L else 15_000L
        viewModelScope.launch {
            val m1Candles = repository.fetchCandlesForAnalysis(norm, Timeframe.M1, keys, maxAgeMs = maxAge)
            val m5Candles = repository.fetchCandlesForAnalysis(norm, Timeframe.M5, keys, maxAgeMs = maxAge)
            val m1Analysis = m1Candles?.let { CandleAnalyzer.analyze(Timeframe.M1, it) }
            val m5Analysis = m5Candles?.let { CandleAnalyzer.analyze(Timeframe.M5, it) }
            _uiState.update { s ->
                val activeDest = (s.destination as? AppDestination.Details)?.symbol ?: return@update s
                if (SymbolCatalog.canonical(activeDest) != norm) return@update s
                s.copy(
                    detailCandleAnalysis1m = m1Analysis ?: s.detailCandleAnalysis1m,
                    detailCandleAnalysis5m = m5Analysis ?: s.detailCandleAnalysis5m,
                )
            }
        }
    }

    private suspend fun scanSingleInternal(
        symbol: String,
        timeframe: Timeframe,
        isDetailScan: Boolean,
        overrideRateLimit: Boolean = false,
        forceRefreshLtf: Boolean = false,
        ltfCacheTtlMs: Long = MarketRepository.CACHE_TTL_MS,
    ): ScanResult {
        val state = _uiState.value
        val apiKeys = state.apiKeys
        if (!state.hasApiKey) {
            return ScanResult.Error("Add API key in Settings")
        }
        if (!overrideRateLimit && System.currentTimeMillis() < rateLimitUntilMillis) {
            return ScanResult.RateLimited("API limit, waiting", state.rateLimitedKeyIndices)
        }

        _uiState.update { s ->
            val nextSnapshots = s.snapshots.toMutableMap()
            val prev = nextSnapshots[symbol] ?: MarketSnapshot(symbol = symbol, timeframe = timeframe)
            if (timeframe == s.selectedTimeframe || !prev.hasData) {
                nextSnapshots[symbol] = prev.copy(isScanning = true)
            }
            val nextDetail = if (isDetailScan || (s.destination as? AppDestination.Details)?.symbol == symbol) {
                val base = s.detailSnapshot ?: prev
                if (base.symbol == symbol && (!isDetailScan || base.timeframe == timeframe)) {
                    base.copy(isScanning = true)
                } else base
            } else s.detailSnapshot
            s.copy(snapshots = nextSnapshots, detailSnapshot = nextDetail)
        }

        // When scanning XAUUSD or BTCUSD, refresh macro HTF trends quietly without blocking or showing errors
        val normSymbol = SymbolCatalog.canonical(symbol)
        val nowMs = System.currentTimeMillis()
        val dxyLastUpdated = latestDxySnapshots[timeframe]?.lastUpdatedMillis ?: 0L
        val needFreshDxy = currentDxyTrendFor(timeframe) == null ||
            (isDetailScan && (nowMs - dxyLastUpdated) > 8_000L)
        if ((normSymbol == SymbolCatalog.PINNED_GOLD || normSymbol == SymbolCatalog.THIRD_BTC) && needFreshDxy) {
            if (isDetailScan || normSymbol == SymbolCatalog.THIRD_BTC) {
                // Refresh DXY concurrently so homeScanMutex never stalls detail SCAN taps or BTC scans
                viewModelScope.launch {
                    runCatching {
                        scanSingleInternal(
                            symbol = SymbolCatalog.SECOND_DXY,
                            timeframe = timeframe,
                            isDetailScan = false,
                            overrideRateLimit = overrideRateLimit,
                            forceRefreshLtf = false,
                            ltfCacheTtlMs = 8_000L,
                        )
                    }
                }
            } else {
                scanSingleInternal(
                    symbol = SymbolCatalog.SECOND_DXY,
                    timeframe = timeframe,
                    isDetailScan = false,
                    overrideRateLimit = overrideRateLimit,
                    forceRefreshLtf = false,
                    ltfCacheTtlMs = MarketRepository.CACHE_TTL_MS,
                )
            }
        }

        val us100LastUpdated = latestUs100HtfTrends[timeframe]?.second ?: 0L
        val needFreshUs100 = normSymbol == SymbolCatalog.THIRD_BTC &&
            (currentUs100TrendFor(timeframe) == null || (nowMs - us100LastUpdated) > 30_000L)
        if (needFreshUs100) {
            refreshUs100HtfQuietly(timeframe, apiKeys)
        }

        val dxyHtfForSymbol = if (normSymbol == SymbolCatalog.PINNED_GOLD || normSymbol == SymbolCatalog.THIRD_BTC) {
            currentDxyTrendFor(timeframe)
        } else null
        val us100HtfForSymbol = if (normSymbol == SymbolCatalog.THIRD_BTC) {
            currentUs100TrendFor(timeframe)
        } else null
        // Before evaluating a 5m signal, check the last 3 closed 1m candles (+10 aligned, -15 opposite)
        val m1DirForScan = if (timeframe == Timeframe.M5) {
            val ageMs = if (forceRefreshLtf) 5_000L else 15_000L
            repository.fetchM1MomentumDirection(normSymbol, apiKeys, maxAgeMs = ageMs)?.also { dir ->
                latestM1Momentum[normSymbol] = dir
            } ?: run {
                latestM1Momentum.remove(normSymbol)
                null
            }
        } else null
        val scanMutex = if (isDetailScan) detailScanMutex else homeScanMutex
        val result = scanMutex.withLock {
            repository.scanSymbol(
                symbol = symbol,
                timeframe = timeframe,
                apiKeys = apiKeys,
                forceRefreshLtf = forceRefreshLtf,
                ltfCacheTtlMs = ltfCacheTtlMs,
                dxyTrend = dxyHtfForSymbol,
                us100Trend = us100HtfForSymbol,
                m1MomentumDirection = m1DirForScan,
            )
        }

        when (result) {
            is ScanResult.Success -> {
                if (normSymbol == SymbolCatalog.SECOND_DXY) {
                    latestDxySnapshots[timeframe] = result.snapshot
                } else if (normSymbol == "NAS100") {
                    SignalEngine.resolveHtfTrend(result.snapshot)?.let { trend ->
                        latestUs100HtfTrends[timeframe] = trend to System.currentTimeMillis()
                    }
                }
                if (timeframe == Timeframe.M1) {
                    val m1Dir = SignalEngine.resolveLastThreeClosedDirection(result.snapshot.chartData?.candles)
                    if (m1Dir != null) latestM1Momentum[normSymbol] = m1Dir else latestM1Momentum.remove(normSymbol)
                }
                val snap = signalHoldTracker.applyHold(result.snapshot, System.currentTimeMillis())
                rateLimitUntilMillis = 0L
                processSnapshotHistoryAndAlerts(snap, evaluateOnly = false)
                _uiState.update { s ->
                    val nextSnapshots = s.snapshots.toMutableMap()
                    if (timeframe == s.selectedTimeframe || !nextSnapshots.containsKey(symbol)) {
                        nextSnapshots[symbol] = snap
                    } else {
                        nextSnapshots[symbol] = nextSnapshots[symbol]!!.copy(isScanning = false)
                    }
                    val destSym = (s.destination as? AppDestination.Details)?.symbol
                    val isCurrentDetailSym = destSym != null && SymbolCatalog.canonical(destSym) == normSymbol
                    val nextDetail = if (destSym == symbol && (isDetailScan || timeframe == s.detailTimeframe)) {
                        snap
                    } else {
                        s.detailSnapshot
                    }
                    val freshCandles = result.snapshot.chartData?.candles
                    val nextAnalysis1m = when {
                        isCurrentDetailSym && timeframe == Timeframe.M1 && !freshCandles.isNullOrEmpty() ->
                            CandleAnalyzer.analyze(Timeframe.M1, freshCandles) ?: s.detailCandleAnalysis1m
                        isCurrentDetailSym && timeframe == Timeframe.M5 ->
                            repository.getCachedCandlesForAnalysis(normSymbol, Timeframe.M1)
                                ?.let { CandleAnalyzer.analyze(Timeframe.M1, it) }
                                ?: s.detailCandleAnalysis1m
                        else -> s.detailCandleAnalysis1m
                    }
                    val nextAnalysis5m = when {
                        isCurrentDetailSym && timeframe == Timeframe.M5 && !freshCandles.isNullOrEmpty() ->
                            CandleAnalyzer.analyze(Timeframe.M5, freshCandles) ?: s.detailCandleAnalysis5m
                        isCurrentDetailSym && timeframe == Timeframe.M1 ->
                            repository.getCachedCandlesForAnalysis(normSymbol, Timeframe.M5)
                                ?.let { CandleAnalyzer.analyze(Timeframe.M5, it) }
                                ?: s.detailCandleAnalysis5m
                        else -> s.detailCandleAnalysis5m
                    }
                    val pool = repository.getKeyPoolStatus(apiKeys)
                    val resolvedActive = if (result.activeKeyIndex in s.validApiKeyIndices && result.activeKeyIndex !in result.rateLimitedKeyIndices) {
                        result.activeKeyIndex
                    } else {
                        pool.activeKeyIndex.takeIf { it >= 0 } ?: result.activeKeyIndex
                    }
                    val mergedLimited = result.rateLimitedKeyIndices + pool.rateLimitedKeyIndices
                    val failoverFrom = when {
                        mergedLimited.isEmpty() -> null
                        resolvedActive != s.activeApiKeyIndex && s.activeApiKeyIndex in mergedLimited -> s.activeApiKeyIndex
                        else -> s.lastFailoverFromKeyIndex
                    }
                    s.copy(
                        snapshots = nextSnapshots,
                        detailSnapshot = nextDetail,
                        detailCandleAnalysis1m = nextAnalysis1m,
                        detailCandleAnalysis5m = nextAnalysis5m,
                        activeApiKeyIndex = resolvedActive,
                        rateLimitedKeyIndices = mergedLimited,
                        lastFailoverFromKeyIndex = failoverFrom,
                        isRateLimited = false,
                        lastGlobalScanMillis = if (timeframe == s.selectedTimeframe) System.currentTimeMillis() else s.lastGlobalScanMillis,
                        globalStatus = if (s.globalStatus == "API limit, waiting") {
                            if (s.botEnabled) null else "Scan OFF"
                        } else s.globalStatus,
                    )
                }
                if (normSymbol == SymbolCatalog.SECOND_DXY) {
                    val dxyHtf = SignalEngine.resolveHtfTrend(result.snapshot)
                    reEvaluateGoldWithDxy(timeframe, dxyHtf)
                    reEvaluateBtcWithMacro(timeframe, dxyHtf, currentUs100TrendFor(timeframe))
                } else if (normSymbol == "NAS100") {
                    val us100Htf = SignalEngine.resolveHtfTrend(result.snapshot)
                    if (us100Htf != null) {
                        reEvaluateBtcWithMacro(timeframe, currentDxyTrendFor(timeframe), us100Htf)
                    }
                }
            }
            is ScanResult.RateLimited -> {
                rateLimitUntilMillis = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS
                val pool = repository.getKeyPoolStatus(apiKeys)
                _uiState.update { s ->
                    val nextSnapshots = s.snapshots.toMutableMap()
                    val prev = nextSnapshots[symbol] ?: MarketSnapshot(symbol = symbol, timeframe = timeframe)
                    nextSnapshots[symbol] = prev.copy(
                        isScanning = false,
                        isRateLimited = true,
                        statusNote = "API limit, waiting",
                    )
                    val destSym = (s.destination as? AppDestination.Details)?.symbol
                    val nextDetail = if (destSym == symbol) {
                        (s.detailSnapshot ?: prev).copy(
                            isScanning = false,
                            isRateLimited = true,
                            statusNote = "API limit, waiting",
                        )
                    } else s.detailSnapshot
                    val nextActive = pool.activeKeyIndex.takeIf { it >= 0 } ?: s.activeApiKeyIndex
                    val mergedLimited = result.rateLimitedKeyIndices + pool.rateLimitedKeyIndices
                    val failoverFrom = if (nextActive != s.activeApiKeyIndex && s.activeApiKeyIndex in mergedLimited) {
                        s.activeApiKeyIndex
                    } else {
                        s.lastFailoverFromKeyIndex
                    }
                    s.copy(
                        snapshots = nextSnapshots,
                        detailSnapshot = nextDetail,
                        activeApiKeyIndex = nextActive,
                        rateLimitedKeyIndices = mergedLimited,
                        lastFailoverFromKeyIndex = failoverFrom,
                        isRateLimited = true,
                        globalStatus = "API limit, waiting",
                    )
                }
            }
            is ScanResult.InvalidApiKey -> {
                handleInvalidApiKeyState(result.invalidKeyIndices)
            }
            is ScanResult.Error -> {
                _uiState.update { s ->
                    val nextSnapshots = s.snapshots.toMutableMap()
                    val prev = nextSnapshots[symbol] ?: MarketSnapshot(symbol = symbol, timeframe = timeframe)
                    nextSnapshots[symbol] = prev.copy(
                        isScanning = false,
                        statusNote = result.message,
                    )
                    val destSym = (s.destination as? AppDestination.Details)?.symbol
                    val nextDetail = if (destSym == symbol) {
                        (s.detailSnapshot ?: prev).copy(
                            isScanning = false,
                            statusNote = result.message,
                        )
                    } else s.detailSnapshot
                    s.copy(
                        snapshots = nextSnapshots,
                        detailSnapshot = nextDetail,
                    )
                }
            }
        }
        return result
    }

    private fun processSnapshotHistoryAndAlerts(
        snapshot: MarketSnapshot,
        evaluateOnly: Boolean,
    ) {
        if (!snapshot.hasData) return
        val now = snapshot.lastUpdatedMillis.takeIf { it > 0L } ?: System.currentTimeMillis()

        // 1. Update Signal History: auto WIN/LOSS evaluation + record new BUY/SELL signals
        var historyChanged = false
        var updatedList: List<SignalHistoryItem>? = null
        synchronized(historyLock) {
            val current = _uiState.value.signalHistory
            var next = evaluateSignalHistoryOutcomes(
                history = current,
                symbol = snapshot.symbol,
                livePrice = snapshot.price,
                candles = snapshot.chartData?.candles.orEmpty(),
                nowMillis = now,
            )
            if (next !== current) {
                historyChanged = true
            }

            if (!evaluateOnly &&
                (snapshot.signal == SignalType.BUY || snapshot.signal == SignalType.SELL) &&
                snapshot.entry != null && snapshot.entry > 0.0 &&
                snapshot.tp != null && snapshot.tp > 0.0 &&
                snapshot.sl != null && snapshot.sl > 0.0
            ) {
                val existingOpen = next.firstOrNull {
                    it.symbol == snapshot.symbol &&
                        it.timeframeLabel == snapshot.timeframe.label &&
                        it.outcome == SignalOutcome.PENDING
                }
                if (existingOpen == null || existingOpen.signal != snapshot.signal) {
                    val newItem = SignalHistoryItem(
                        id = "${snapshot.symbol}_${snapshot.timeframe.label}_${UUID.randomUUID().toString().take(8)}",
                        symbol = snapshot.symbol,
                        timeframeLabel = snapshot.timeframe.label,
                        signal = snapshot.signal,
                        score = snapshot.score,
                        entry = snapshot.entry,
                        tp = snapshot.tp,
                        sl = snapshot.sl,
                        createdAtMillis = now,
                    )
                    next = (listOf(newItem) + next).take(100)
                    historyChanged = true
                } else if (snapshot.score > existingOpen.score) {
                    next = next.map {
                        if (it.id == existingOpen.id) it.copy(score = snapshot.score) else it
                    }
                    historyChanged = true
                }
            }

            if (historyChanged) {
                updatedList = next
            }
        }

        val finalHistory = updatedList
        if (historyChanged && finalHistory != null) {
            _uiState.update { it.copy(signalHistory = finalHistory) }
            viewModelScope.launch {
                preferences.saveSignalHistory(finalHistory)
            }
        }

        // 2. Notification + 80%+ Sound & Vibration Alert
        maybeNotify(snapshot)
    }

    private fun maybeNotify(snapshot: MarketSnapshot) {
        val key = "${snapshot.symbol}|${snapshot.timeframe.label}"
        val previous = lastAlertState[key]
        lastAlertState[key] = snapshot.signal to snapshot.score
        val state = _uiState.value
        if (snapshot.signal == SignalType.BUY || snapshot.signal == SignalType.SELL) {
            val isNewDirection = previous?.first != snapshot.signal
            val crossed80 = snapshot.score >= 80 &&
                (previous == null || previous.first != snapshot.signal || previous.second < 80)
            if (isNewDirection && state.notificationsEnabled) {
                notifier.notifyNewSignal(snapshot)
            }
            if ((isNewDirection || crossed80) && state.soundEnabled) {
                notifier.playAlertSound()
            }
            if ((isNewDirection || crossed80) && state.vibrationEnabled) {
                notifier.triggerVibration()
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                searchResults = SymbolCatalog.search(query),
            )
        }
    }

    fun addSymbolToWatchlist(symbol: String) {
        val normalized = SymbolCatalog.canonical(symbol)
        val current = _uiState.value.watchlist
        val activeNormalized = (SymbolCatalog.PINNED_TOP + current.map { SymbolCatalog.canonical(it) }).toSet()
        if (normalized.isEmpty() || normalized in activeNormalized) return
        val updated = current + normalized
        _uiState.update { state ->
            val snaps = state.snapshots.toMutableMap()
            snaps.putIfAbsent(
                normalized,
                MarketSnapshot(
                    symbol = normalized,
                    timeframe = state.selectedTimeframe,
                    signal = SignalType.WAIT,
                    score = 0,
                    hasData = false,
                    reason = when {
                        !state.hasApiKey -> "Add API key in Settings"
                        !state.boardEnabled -> "Board OFF"
                        !state.botEnabled -> "Scan OFF"
                        else -> "Scanning…"
                    },
                ),
            )
            state.copy(watchlist = updated, snapshots = snaps)
        }
        viewModelScope.launch {
            preferences.saveWatchlist(updated)
            val s = _uiState.value
            if (s.boardEnabled && s.botEnabled && s.hasApiKey) {
                scanSingleInternal(
                    symbol = normalized,
                    timeframe = s.selectedTimeframe,
                    isDetailScan = false,
                    overrideRateLimit = true,
                    forceRefreshLtf = true,
                    ltfCacheTtlMs = 0L,
                )
            }
        }
    }

    fun removeSymbolFromWatchlist(symbol: String) {
        val normalized = SymbolCatalog.normalize(symbol)
        if (normalized in SymbolCatalog.PINNED_TOP) return
        signalHoldTracker.clearSymbol(normalized)
        val updated = _uiState.value.watchlist.filter { it != normalized }
        _uiState.update { it.copy(watchlist = updated) }
        viewModelScope.launch {
            preferences.saveWatchlist(updated)
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(destination = AppDestination.Settings, settingsSavedMessage = null) }
    }

    fun openHistory() {
        _uiState.update { it.copy(destination = AppDestination.History, settingsSavedMessage = null) }
    }

    fun clearSignalHistory() {
        _uiState.update { it.copy(signalHistory = emptyList()) }
        viewModelScope.launch {
            preferences.saveSignalHistory(emptyList())
        }
    }

    fun navigateBack() {
        detailManualJob?.cancel()
        _uiState.update { it.copy(destination = AppDestination.Home, settingsSavedMessage = null) }
    }

    fun saveApiKeys(keys: List<String>) {
        val sanitized = List(7) { idx -> keys.getOrNull(idx)?.trim().orEmpty() }
        val nonEmptyCount = sanitized.count { it.isNotEmpty() }
        val firstValid = sanitized.indexOfFirst { k -> k.isNotEmpty() }.coerceAtLeast(0)
        repository.clearCaches()
        repository.setActiveKeyIndex(firstValid)
        signalHoldTracker.clear()
        rateLimitUntilMillis = 0L
        _uiState.update {
            it.copy(
                apiKeys = sanitized,
                activeApiKeyIndex = firstValid,
                rateLimitedKeyIndices = emptySet(),
                invalidApiKeyIndices = emptySet(),
                apiKeyError = null,
                lastFailoverFromKeyIndex = null,
                isRateLimited = false,
                globalStatus = if (!it.botEnabled) "Scan OFF" else if (nonEmptyCount == 0) "Add Twelve Data API key in Settings" else "Saved $nonEmptyCount/7 API key(s) — Validating…",
                settingsSavedMessage = if (nonEmptyCount == 0) "API keys cleared" else "Saved $nonEmptyCount/7 API key(s) — Verifying key…",
            )
        }
        viewModelScope.launch {
            preferences.saveApiKeys(sanitized)
            if (nonEmptyCount > 0) {
                val check = repository.validateApiKeys(sanitized)
                if (check.allInvalid) {
                    handleInvalidApiKeyState(check.invalidKeyIndices)
                    _uiState.update {
                        it.copy(settingsSavedMessage = "Invalid API Key")
                    }
                } else {
                    val activePool = repository.getKeyPoolStatus(sanitized)
                    _uiState.update {
                        it.copy(
                            invalidApiKeyIndices = check.invalidKeyIndices,
                            apiKeyError = null,
                            activeApiKeyIndex = activePool.activeKeyIndex.takeIf { idx -> idx >= 0 } ?: firstValid,
                            settingsSavedMessage = if (check.invalidKeyIndices.isNotEmpty()) {
                                "Saved — ${check.invalidKeyIndices.size} key(s) INVALID, running on Key ${(activePool.activeKeyIndex + 1).coerceAtLeast(1)}"
                            } else {
                                "Saved $nonEmptyCount/7 API key(s) — Key ${firstValid + 1} ACTIVE"
                            },
                        )
                    }
                }
            }
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        _uiState.update { it.copy(notificationsEnabled = enabled) }
        viewModelScope.launch {
            preferences.saveNotificationsEnabled(enabled)
        }
    }

    fun setSoundEnabled(enabled: Boolean) {
        _uiState.update { it.copy(soundEnabled = enabled) }
        viewModelScope.launch {
            preferences.saveSoundEnabled(enabled)
        }
    }

    fun setVibrationEnabled(enabled: Boolean) {
        _uiState.update { it.copy(vibrationEnabled = enabled) }
        viewModelScope.launch {
            preferences.saveVibrationEnabled(enabled)
        }
    }

    fun hasNotificationPermission(): Boolean = notifier.canPostNotifications()
}

