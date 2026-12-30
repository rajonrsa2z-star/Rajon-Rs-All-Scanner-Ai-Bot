package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor
import com.example.data.BreakoutType
import com.example.data.CandleAnalyzer
import com.example.data.CandleBias
import com.example.data.ChartSeriesData
import com.example.data.MarketSnapshot
import com.example.data.ScoreBarStyle
import com.example.data.SignalType
import com.example.data.TradeZone
import com.example.data.TrendDirection
import com.example.data.candleBucketStartMillis
import com.example.data.formatCandleCountdown
import com.example.data.formatCandleDisplayTime
import com.example.data.formatIndicator
import com.example.data.formatPrice
import com.example.data.parseCandleUtcMillis
import com.example.ui.theme.BuyDeep
import com.example.ui.theme.BuyLight
import com.example.ui.theme.BuyMid
import com.example.ui.theme.BuyMidLight
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.InfoCyan
import com.example.ui.theme.MonoCompactStyle
import com.example.ui.theme.MonoPriceStyle
import com.example.ui.theme.MonoTinyStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SellDeep
import com.example.ui.theme.SellLight
import com.example.ui.theme.SellMid
import com.example.ui.theme.SellMidLight
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WaitBgTint
import com.example.ui.theme.WaitLight
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val Ema9Color = Color(0xFF38BDF8)
private val Ema21Color = Color(0xFFF5B727)
private val Ema200Color = Color(0xFFC084FC)
private val LaserBlueWhite = Color(0xFFBFDBFE)
private val ChartGridColor = Color(0xFF1A2230)
private val ChartBg = Color(0xFF0C1118)
private val MacdSignalColor = Color(0xFFF59E0B)

/**
 * Live Candlestick Chart with EMA9/EMA21/EMA200 overlays, live current price line,
 * glowing laser scanner animation during scanning, and big final BUY/SELL/WAIT signal overlay.
 */
@Composable
fun LiveCandleChartCard(
    symbol: String,
    snapshot: MarketSnapshot,
    modifier: Modifier = Modifier,
    priceSource: String = snapshot.priceSource,
    apiKeyError: String? = null,
    detailAutoScanCountdownSec: Int = 9,
    onScanNow: (() -> Unit)? = null,
    onChartGestureActive: (Boolean) -> Unit = {},
) {
    val chart = snapshot.chartData
    val isScanning = snapshot.isScanning
    val livePrice = snapshot.price
    val textMeasurer = rememberTextMeasurer()

    // Slow, smooth horizontal left-to-right laser sweep (0f..1f..0f) when scanning — same 2800ms speed
    val infinite = rememberInfiniteTransition(label = "laser_scan")
    val scanPos by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "laser_x",
    )

    // Track sweep direction so the soft glow trail renders behind the moving laser
    var prevScanPos by remember { mutableFloatStateOf(0f) }
    val movingRight = scanPos >= prevScanPos
    LaunchedEffect(scanPos) { prevScanPos = scanPos }

    // Animated dots for "SCANNING..."
    var dotCount by remember { mutableIntStateOf(1) }
    LaunchedEffect(isScanning) {
        if (isScanning) {
            while (true) {
                dotCount = (dotCount % 3) + 1
                delay(280L)
            }
        }
    }

    // 1-second live countdown timer until current candle closes (mm:ss)
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            val cur = System.currentTimeMillis()
            nowMillis = cur
            delay((1_000L - (cur % 1_000L)).coerceIn(50L, 1_000L))
        }
    }
    val countdownText = formatCandleCountdown(snapshot.timeframe, nowMillis)

    val laserColor = when (snapshot.signal) {
        SignalType.BUY -> BuyLight
        SignalType.SELL -> SellLight
        SignalType.WAIT -> LaserBlueWhite
    }

    Surface(
        color = ChartBg,
        border = BorderStroke(
            width = 1.dp,
            color = if (isScanning) laserColor.copy(alpha = 0.65f) else HairlineDivider,
        ),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_candle_chart"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact legend header over candles
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GraphiteRow)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = symbol,
                    style = MonoCompactStyle.copy(fontWeight = FontWeight.Bold, color = GoldAccent),
                )
                LegendDot("EMA9", Ema9Color)
                LegendDot("EMA21", Ema21Color)
                LegendDot("EMA200", Ema200Color)
                val lastCandleTime = chart?.candles?.lastOrNull()?.let {
                    formatCandleDisplayTime(it.datetime, snapshot.timeframe)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (priceSource.isNotBlank() && apiKeyError.isNullOrBlank()) {
                    val srcColor = if (priceSource == "Twelve Data") BuyLight else GoldAccent
                    Text(
                        text = priceSource,
                        style = MonoTinyStyle.copy(fontSize = 7.5.sp, fontWeight = FontWeight.Bold),
                        color = srcColor,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(ObsidianBg)
                            .border(0.6.dp, srcColor.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                            .testTag("chart_price_source_badge"),
                    )
                }
                if (lastCandleTime != null) {
                    Text(
                        text = lastCandleTime,
                        style = MonoTinyStyle.copy(fontSize = 8.5.sp),
                        color = TextSecondary,
                        maxLines = 1,
                    )
                }
                Text(
                    text = if (snapshot.hasData) formatPrice(livePrice, symbol) else "--",
                    style = MonoCompactStyle.copy(fontWeight = FontWeight.Bold, color = TextPrimary),
                )
            }

            val allCandles = chart?.candles.orEmpty()
            val totalCount = allCandles.size
            val minVisible = min(6, totalCount.coerceAtLeast(1))
            val maxVisible = max(totalCount, minVisible)
            val defaultVisible = min(48, totalCount.coerceAtLeast(1))
            var visibleCount by remember(symbol, snapshot.timeframe, totalCount > 0) {
                mutableFloatStateOf(defaultVisible.toFloat())
            }
            var panOffset by remember(symbol, snapshot.timeframe) {
                mutableFloatStateOf(0f)
            }
            var verticalOffsetRatio by remember(symbol, snapshot.timeframe) {
                mutableFloatStateOf(0f)
            }
            var verticalScale by remember(symbol, snapshot.timeframe) {
                mutableFloatStateOf(1f)
            }
            var crosshairIndex by remember(symbol, snapshot.timeframe) {
                mutableStateOf<Int?>(null)
            }
            var canvasWidthPx by remember { mutableFloatStateOf(1f) }
            var canvasHeightPx by remember { mutableFloatStateOf(1f) }

            val density = LocalDensity.current
            val rightMarginPxConst = remember(density) { with(density) { 20.dp.toPx() } }

            val clampedVisible = visibleCount.coerceIn(minVisible.toFloat(), maxVisible.toFloat())
            val minPan = -(clampedVisible * 0.72f)
            val maxPan = (totalCount - minVisible * 0.45f).coerceAtLeast(0f)
            val clampedPan = panOffset.coerceIn(minPan, maxPan)
            val clampedVScale = verticalScale.coerceIn(0.30f, 4.0f)
            val clampedVOffset = verticalOffsetRatio.coerceIn(-2.5f, 2.5f)

            val yStartIdx = if (allCandles.isEmpty()) 0 else {
                floor(totalCount - 0.5f - clampedPan - clampedVisible).toInt().coerceIn(0, totalCount - 1)
            }
            val yEndIdx = if (allCandles.isEmpty()) 0 else {
                ceil(totalCount + 0.5f - clampedPan).toInt().coerceIn(yStartIdx + 1, totalCount)
            }
            val drawStartIdx = if (allCandles.isEmpty()) 0 else (yStartIdx - 1).coerceAtLeast(0)
            val drawEndIdx = if (allCandles.isEmpty()) 0 else (yEndIdx + 1).coerceAtMost(totalCount)

            val visibleCandles = remember(allCandles, yStartIdx, yEndIdx) {
                if (allCandles.isEmpty()) emptyList()
                else allCandles.subList(yStartIdx.coerceIn(0, allCandles.size), yEndIdx.coerceIn(0, allCandles.size))
            }

            val latestGestureCallback by rememberUpdatedState(onChartGestureActive)
            val latestTotalCount by rememberUpdatedState(totalCount)
            val latestMinVisible by rememberUpdatedState(minVisible)
            val latestMaxVisible by rememberUpdatedState(maxVisible)
            val latestDefaultVisible by rememberUpdatedState(defaultVisible)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(316.dp),
            ) {
                if (!apiKeyError.isNullOrBlank()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = apiKeyError,
                            style = MonoPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                            color = SellLight,
                            modifier = Modifier.testTag("chart_api_key_error"),
                        )
                    }
                } else if (chart == null || allCandles.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isScanning) "Loading candles…" else "Tap SCAN to load live chart",
                            style = MonoCompactStyle,
                            color = TextMuted,
                        )
                    }
                } else {
                    val chartAnalysis = remember(allCandles, snapshot.timeframe, livePrice) {
                        if (allCandles.size >= 4) {
                            CandleAnalyzer.analyze(
                                timeframe = snapshot.timeframe,
                                candles = allCandles,
                                livePriceOverride = livePrice.takeIf { it > 0.0 },
                            )
                        } else null
                    }
                    val visibleEma9 = remember(chart.ema9, yStartIdx, yEndIdx) {
                        if (chart.ema9.size >= yEndIdx) chart.ema9.subList(yStartIdx, yEndIdx) else chart.ema9
                    }
                    val visibleEma21 = remember(chart.ema21, yStartIdx, yEndIdx) {
                        if (chart.ema21.size >= yEndIdx) chart.ema21.subList(yStartIdx, yEndIdx) else chart.ema21
                    }
                    val visibleEma200 = remember(chart.ema200, yStartIdx, yEndIdx) {
                        if (chart.ema200.size >= yEndIdx) chart.ema200.subList(yStartIdx, yEndIdx) else chart.ema200
                    }
                    val isViewingLatest = yEndIdx >= totalCount
                    val currentBucketMs = candleBucketStartMillis(nowMillis, snapshot.timeframe)
                    val lastCandleIsCurrent = allCandles.lastOrNull()?.let { c ->
                        parseCandleUtcMillis(c.datetime)?.let { candleBucketStartMillis(it, snapshot.timeframe) } == currentBucketMs
                    } == true

                    val runningAnalysis = remember(allCandles, livePrice, lastCandleIsCurrent) {
                        if (allCandles.isNotEmpty()) {
                            CandleAnalyzer.analyzeRunningCandle(
                                candles = allCandles,
                                livePriceOverride = if (lastCandleIsCurrent && livePrice > 0.0) livePrice else null,
                            )
                        } else null
                    }
                    val keyOldMarkers = remember(allCandles, drawStartIdx, totalCount) {
                        if (totalCount > 1) {
                            CandleAnalyzer.findKeyCandleMarkers(
                                candles = allCandles,
                                startIdx = drawStartIdx,
                                endIdxExclusive = (totalCount - 1).coerceAtLeast(0),
                            )
                        } else emptyList()
                    }
                    val activeBreakout = remember(runningAnalysis, allCandles, totalCount) {
                        when {
                            runningAnalysis != null && runningAnalysis.breakout != BreakoutType.NONE ->
                                runningAnalysis.breakout to runningAnalysis.candleIndex
                            totalCount >= 4 -> {
                                val closedIdx = totalCount - 2
                                val closedBo = CandleAnalyzer.detectBreakoutAt(allCandles, closedIdx, lookback = 20)
                                if (closedBo != BreakoutType.NONE) closedBo to closedIdx else BreakoutType.NONE to -1
                            }
                            else -> BreakoutType.NONE to -1
                        }
                    }

                    val hasActiveSignalLevels = snapshot.hasData &&
                        (snapshot.signal == SignalType.BUY || snapshot.signal == SignalType.SELL)
                    val activeSignalEntry = if (hasActiveSignalLevels) snapshot.entry?.takeIf { it > 0.0 } else null
                    val activeSignalTp = if (activeSignalEntry != null) snapshot.tp?.takeIf { it > 0.0 } else null
                    val activeSignalSl = if (activeSignalEntry != null) snapshot.sl?.takeIf { it > 0.0 } else null

                    val displayMinMax = remember(
                        visibleCandles,
                        visibleEma9,
                        visibleEma21,
                        visibleEma200,
                        livePrice,
                        isViewingLatest,
                        activeSignalEntry,
                        activeSignalTp,
                        activeSignalSl,
                    ) {
                        var lo = Double.MAX_VALUE
                        var hi = -Double.MAX_VALUE
                        visibleCandles.forEach { c ->
                            lo = min(lo, c.low)
                            hi = max(hi, c.high)
                        }
                        if (isViewingLatest && livePrice > 0.0) {
                            lo = min(lo, livePrice)
                            hi = max(hi, livePrice)
                        }
                        visibleEma9.forEach { if (!it.isNaN()) { lo = min(lo, it); hi = max(hi, it) } }
                        visibleEma21.forEach { if (!it.isNaN()) { lo = min(lo, it); hi = max(hi, it) } }
                        visibleEma200.forEach { if (!it.isNaN()) { lo = min(lo, it); hi = max(hi, it) } }
                        if (isViewingLatest && activeSignalEntry != null && lo != Double.MAX_VALUE && hi > lo) {
                            val candleSpan = hi - lo
                            listOfNotNull(activeSignalEntry, activeSignalTp, activeSignalSl).forEach { lvl ->
                                if (livePrice <= 0.0 || abs(lvl - livePrice) <= candleSpan * 3.5) {
                                    lo = min(lo, lvl)
                                    hi = max(hi, lvl)
                                }
                            }
                        }
                        if (lo == Double.MAX_VALUE || hi <= lo) {
                            val ref = if (livePrice > 0.0) livePrice else 1.0
                            (ref * 0.995) to (ref * 1.005)
                        } else {
                            val pad = (hi - lo) * 0.24
                            (lo - pad) to (hi + pad)
                        }
                    }

                    val baseMinP = displayMinMax.first
                    val baseMaxP = displayMinMax.second
                    val baseMidP = (baseMinP + baseMaxP) * 0.5
                    val baseRange = max(baseMaxP - baseMinP, 1e-8)
                    val scaledRange = max(baseRange / clampedVScale, 1e-8)
                    val panShiftP = clampedVOffset * scaledRange
                    val minP = (baseMidP - scaledRange * 0.5) + panShiftP
                    val maxP = (baseMidP + scaledRange * 0.5) + panShiftP
                    val range = max(maxP - minP, 1e-8)

                    val selectedCandleIdx = crosshairIndex?.coerceIn(0, (totalCount - 1).coerceAtLeast(0))

                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(316.dp)
                                .clipToBounds(),
                        ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { sz ->
                                    if (sz.width > 0) canvasWidthPx = sz.width.toFloat()
                                    if (sz.height > 0) canvasHeightPx = sz.height.toFloat()
                                }
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = {
                                            if (crosshairIndex != null) {
                                                crosshairIndex = null
                                            }
                                        },
                                        onDoubleTap = {
                                            panOffset = 0f
                                            verticalOffsetRatio = 0f
                                            verticalScale = 1f
                                            visibleCount = latestDefaultVisible.toFloat()
                                            crosshairIndex = null
                                        },
                                    )
                                }
                                .pointerInput(Unit) {
                                    val touchSlop = viewConfiguration.touchSlop
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val downTime = System.currentTimeMillis()
                                        var moved = false
                                        var crosshairMode = false
                                        latestGestureCallback(true)
                                        try {
                                            do {
                                                val event = awaitPointerEvent()
                                                val pressedChanges = event.changes.filter { it.pressed }
                                                val pressedCount = pressedChanges.size
                                                if (pressedCount >= 2) {
                                                    moved = true
                                                    crosshairMode = false
                                                    val tCount = latestTotalCount.coerceAtLeast(1)
                                                    val minVis = latestMinVisible.toFloat()
                                                    val maxVis = latestMaxVisible.toFloat()
                                                    val zoomChange = event.calculateZoom()
                                                    val panChange = event.calculatePan()
                                                    val w = canvasWidthPx.coerceAtLeast(1f)
                                                    val plotWidth = (w - rightMarginPxConst).coerceAtLeast(w * 0.80f)
                                                    val oldVis = visibleCount.coerceIn(minVis, maxVis)
                                                    var activeVis = oldVis
                                                    if (zoomChange != 1f && zoomChange.isFinite() && zoomChange > 0f) {
                                                        val newVis = (oldVis / zoomChange).coerceIn(minVis, maxVis)
                                                        if (newVis != oldVis) {
                                                            val centroid = event.calculateCentroid(useCurrent = true)
                                                            val cx = if (centroid != Offset.Unspecified) {
                                                                centroid.x.coerceIn(0f, plotWidth)
                                                            } else {
                                                                plotWidth * 0.5f
                                                            }
                                                            val oldStep = plotWidth / oldVis
                                                            val newStep = plotWidth / newVis
                                                            val anchorDelta = (plotWidth - cx) * ((1f / oldStep) - (1f / newStep))
                                                            visibleCount = newVis
                                                            panOffset += anchorDelta
                                                            activeVis = newVis
                                                        }
                                                    }
                                                    val stepNow = (plotWidth / activeVis).coerceAtLeast(0.5f)
                                                    if (panChange.x != 0f) {
                                                        panOffset += panChange.x / stepNow
                                                    }
                                                    if (panChange.y != 0f) {
                                                        verticalOffsetRatio = (verticalOffsetRatio + panChange.y / canvasHeightPx.coerceAtLeast(1f))
                                                            .coerceIn(-2.5f, 2.5f)
                                                    }
                                                    val nextMinPan = -(activeVis * 0.72f)
                                                    val nextMaxPan = (tCount - minVis * 0.45f).coerceAtLeast(0f)
                                                    panOffset = panOffset.coerceIn(nextMinPan, nextMaxPan)
                                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                } else if (pressedCount == 1) {
                                                    val pointer = pressedChanges.first()
                                                    val distFromDown = (pointer.position - down.position).getDistance()
                                                    if (!moved && !crosshairMode) {
                                                        if (distFromDown > touchSlop) {
                                                            moved = true
                                                        } else if (System.currentTimeMillis() - downTime >= 280L) {
                                                            crosshairMode = true
                                                        }
                                                    }
                                                    if (crosshairMode) {
                                                        val tCount = latestTotalCount.coerceAtLeast(1)
                                                        val w = canvasWidthPx.coerceAtLeast(1f)
                                                        val plotWidth = (w - rightMarginPxConst).coerceAtLeast(w * 0.80f)
                                                        val currVis = visibleCount.coerceIn(latestMinVisible.toFloat(), latestMaxVisible.toFloat())
                                                        val stepNow = (plotWidth / currVis).coerceAtLeast(0.5f)
                                                        val curPan = panOffset.coerceIn(-(currVis * 0.72f), (tCount - latestMinVisible * 0.45f).coerceAtLeast(0f))
                                                        val relFromRight = (plotWidth - pointer.position.x) / stepNow
                                                        val idx = kotlin.math.round(tCount - 1f + curPan - relFromRight - 0.5f).toInt()
                                                            .coerceIn(0, tCount - 1)
                                                        crosshairIndex = idx
                                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                    } else if (moved) {
                                                        val panChange = event.calculatePan()
                                                        if (panChange.x != 0f || panChange.y != 0f) {
                                                            val tCount = latestTotalCount.coerceAtLeast(1)
                                                            val minVis = latestMinVisible.toFloat()
                                                            val maxVis = latestMaxVisible.toFloat()
                                                            val currVis = visibleCount.coerceIn(minVis, maxVis)
                                                            val w = canvasWidthPx.coerceAtLeast(1f)
                                                            val plotWidth = (w - rightMarginPxConst).coerceAtLeast(w * 0.80f)
                                                            val stepNow = (plotWidth / currVis).coerceAtLeast(0.5f)
                                                            if (panChange.x != 0f) {
                                                                val nextMinPan = -(currVis * 0.72f)
                                                                val nextMaxPan = (tCount - minVis * 0.45f).coerceAtLeast(0f)
                                                                panOffset = (panOffset + panChange.x / stepNow).coerceIn(nextMinPan, nextMaxPan)
                                                            }
                                                            if (panChange.y != 0f) {
                                                                val ratioDelta = panChange.y / canvasHeightPx.coerceAtLeast(1f)
                                                                verticalOffsetRatio = (verticalOffsetRatio + ratioDelta).coerceIn(-2.5f, 2.5f)
                                                            }
                                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                        }
                                                    }
                                                }
                                            } while (event.changes.any { it.pressed })
                                        } finally {
                                            latestGestureCallback(false)
                                        }
                                    }
                                }
                                .padding(start = 4.dp, top = 6.dp, bottom = 6.dp)
                                .clipToBounds(),
                        ) {
                            val w = size.width
                            val h = size.height
                            val rightMarginPx = 20.dp.toPx()
                            val plotW = (w - rightMarginPx).coerceAtLeast(w * 0.80f)
                            val step = plotW / clampedVisible.coerceAtLeast(1f)
                            val bodyW = (step * 0.64f).coerceIn(1.8f, 20f)

                            fun xForIndex(i: Int): Float =
                                plotW - ((totalCount - 1 - i) - clampedPan + 0.5f) * step

                            fun yFor(price: Double): Float =
                                (h - ((price - minP) / range).toFloat() * h)

                            // Horizontal & vertical subtle TradingView grid lines
                            val gridSteps = 4
                            for (i in 0..gridSteps) {
                                val y = h * (i.toFloat() / gridSteps)
                                drawLine(
                                    color = ChartGridColor,
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = 1f,
                                )
                            }
                            for (g in 1..4) {
                                val gx = plotW * (g.toFloat() / 5f)
                                drawLine(
                                    color = ChartGridColor.copy(alpha = 0.55f),
                                    start = Offset(gx, 0f),
                                    end = Offset(gx, h),
                                    strokeWidth = 0.8f,
                                )
                            }

                            // BUY ZONE green box / SELL ZONE red box behind candles
                            if (chartAnalysis != null && chartAnalysis.zone != TradeZone.NO_TRADE_ZONE) {
                                val isBuyZone = chartAnalysis.zone == TradeZone.BUY_ZONE
                                val zColor = if (isBuyZone) BuyLight else SellLight
                                val zoneEndIdx = (totalCount - 1).coerceAtLeast(0)
                                val zoneStartIdx = (zoneEndIdx - 7).coerceAtLeast(0)
                                val zx1 = xForIndex(zoneStartIdx).coerceIn(0f, plotW)
                                val zx2 = (xForIndex(zoneEndIdx) + step * 0.6f).coerceIn(zx1 + 16.dp.toPx(), plotW)
                                val sup = chartAnalysis.support
                                val res = chartAnalysis.resistance
                                val zLowPrice = if (isBuyZone && sup != null) {
                                    sup
                                } else {
                                    allCandles.subList(zoneStartIdx, zoneEndIdx + 1).minOfOrNull { it.low } ?: minP
                                }
                                val zHighPrice = if (!isBuyZone && res != null) {
                                    res
                                } else {
                                    allCandles.subList(zoneStartIdx, zoneEndIdx + 1).maxOfOrNull { it.high } ?: maxP
                                }
                                val rawTop = yFor(zHighPrice).coerceIn(0f, h)
                                val rawBottom = yFor(zLowPrice).coerceIn(0f, h)
                                val boxTop = min(rawTop, rawBottom)
                                val boxHeight = max(abs(rawBottom - rawTop), 18.dp.toPx()).coerceAtMost(h - boxTop)

                                drawRect(
                                    color = zColor.copy(alpha = 0.16f),
                                    topLeft = Offset(zx1, boxTop),
                                    size = Size((zx2 - zx1).coerceAtLeast(1f), boxHeight),
                                )
                                drawRect(
                                    color = zColor.copy(alpha = 0.65f),
                                    topLeft = Offset(zx1, boxTop),
                                    size = Size((zx2 - zx1).coerceAtLeast(1f), boxHeight),
                                    style = Stroke(width = 1.2.dp.toPx()),
                                )
                                val labelZoom = Math.pow(
                                    (defaultVisible.toFloat().coerceAtLeast(1f) / clampedVisible.coerceAtLeast(1f)).toDouble(),
                                    0.42,
                                ).toFloat().coerceIn(0.90f, 1.75f)
                                val edgeLabelZoom = labelZoom.coerceAtMost(1.35f)

                                val zoneLabelRes = textMeasurer.measure(
                                    text = chartAnalysis.zone.label,
                                    style = TextStyle(
                                        fontSize = (6.8f * edgeLabelZoom).sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = zColor,
                                    ),
                                )
                                val labelX = (zx1 + 4.dp.toPx()).coerceIn(2f, (plotW - zoneLabelRes.size.width - 2f).coerceAtLeast(2f))
                                val labelY = if (isBuyZone) {
                                    (boxTop + boxHeight - zoneLabelRes.size.height - 2.dp.toPx()).coerceIn(2f, (h - zoneLabelRes.size.height - 2f).coerceAtLeast(2f))
                                } else {
                                    (boxTop + 2.dp.toPx()).coerceIn(2f, (h - zoneLabelRes.size.height - 2f).coerceAtLeast(2f))
                                }
                                drawText(
                                    textLayoutResult = zoneLabelRes,
                                    topLeft = Offset(labelX, labelY),
                                )
                            }

                            // Support & Resistance horizontal dashed lines with labels
                            val labelZoom = Math.pow(
                                (defaultVisible.toFloat().coerceAtLeast(1f) / clampedVisible.coerceAtLeast(1f)).toDouble(),
                                0.42,
                            ).toFloat().coerceIn(0.90f, 1.75f)
                            val edgeLabelZoom = labelZoom.coerceAtMost(1.35f)
                            if (chartAnalysis != null) {
                                val srDash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                                val resVal = chartAnalysis.resistance
                                if (resVal != null) {
                                    val ry = yFor(resVal)
                                    if (ry in 0f..h) {
                                        drawLine(
                                            color = SellLight.copy(alpha = 0.78f),
                                            start = Offset(0f, ry),
                                            end = Offset(plotW, ry),
                                            strokeWidth = 1.2.dp.toPx(),
                                            pathEffect = srDash,
                                        )
                                        val resText = textMeasurer.measure(
                                            text = "RES ${formatPrice(resVal, symbol)}",
                                            style = TextStyle(
                                                fontSize = (6.6f * edgeLabelZoom).sp,
                                                fontWeight = FontWeight.Bold,
                                                color = SellLight,
                                            ),
                                        )
                                        val pillTop = (ry - resText.size.height - 3.dp.toPx()).coerceIn(1f, (h - resText.size.height - 3.dp.toPx()).coerceAtLeast(1f))
                                        drawRoundRect(
                                            color = ObsidianBg.copy(alpha = 0.85f),
                                            topLeft = Offset(2.dp.toPx(), pillTop),
                                            size = Size(resText.size.width + (5.5f * edgeLabelZoom).dp.toPx(), resText.size.height + (2.2f * edgeLabelZoom).dp.toPx()),
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius((2.2f * edgeLabelZoom).dp.toPx(), (2.2f * edgeLabelZoom).dp.toPx()),
                                        )
                                        drawText(
                                            textLayoutResult = resText,
                                            topLeft = Offset(2.dp.toPx() + (2.75f * edgeLabelZoom).dp.toPx(), pillTop + (1.1f * edgeLabelZoom).dp.toPx()),
                                        )
                                    }
                                }
                                val supVal = chartAnalysis.support
                                if (supVal != null) {
                                    val sy = yFor(supVal)
                                    if (sy in 0f..h) {
                                        drawLine(
                                            color = BuyLight.copy(alpha = 0.78f),
                                            start = Offset(0f, sy),
                                            end = Offset(plotW, sy),
                                            strokeWidth = 1.2.dp.toPx(),
                                            pathEffect = srDash,
                                        )
                                        val supText = textMeasurer.measure(
                                            text = "SUP ${formatPrice(supVal, symbol)}",
                                            style = TextStyle(
                                                fontSize = (6.6f * edgeLabelZoom).sp,
                                                fontWeight = FontWeight.Bold,
                                                color = BuyLight,
                                            ),
                                        )
                                        val pillTop = (sy + 2.dp.toPx()).coerceIn(1f, (h - supText.size.height - 3.dp.toPx()).coerceAtLeast(1f))
                                        drawRoundRect(
                                            color = ObsidianBg.copy(alpha = 0.85f),
                                            topLeft = Offset(2.dp.toPx(), pillTop),
                                            size = Size(supText.size.width + (5.5f * edgeLabelZoom).dp.toPx(), supText.size.height + (2.2f * edgeLabelZoom).dp.toPx()),
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius((2.2f * edgeLabelZoom).dp.toPx(), (2.2f * edgeLabelZoom).dp.toPx()),
                                        )
                                        drawText(
                                            textLayoutResult = supText,
                                            topLeft = Offset(2.dp.toPx() + (2.75f * edgeLabelZoom).dp.toPx(), pillTop + (1.1f * edgeLabelZoom).dp.toPx()),
                                        )
                                    }
                                }
                            }

                            // Candlesticks — livePrice updates ONLY the active current-interval candle
                            for (i in drawStartIdx until drawEndIdx) {
                                val candle = allCandles[i]
                                val isActiveCurrentCandle = (i == totalCount - 1) && lastCandleIsCurrent
                                val cx = xForIndex(i)
                                val cOpen = candle.open
                                val cClose = if (isActiveCurrentCandle && livePrice > 0.0) livePrice else candle.close
                                val cHigh = if (isActiveCurrentCandle && livePrice > 0.0) max(candle.high, livePrice) else candle.high
                                val cLow = if (isActiveCurrentCandle && livePrice > 0.0) min(candle.low, livePrice) else candle.low
                                val isBull = cClose >= cOpen
                                val color = if (isBull) BuyMid else SellMid

                                // Wick
                                drawLine(
                                    color = color,
                                    start = Offset(cx, yFor(cHigh)),
                                    end = Offset(cx, yFor(cLow)),
                                    strokeWidth = 1.4f,
                                )
                                // Body
                                val top = yFor(max(cOpen, cClose))
                                val bottom = yFor(min(cOpen, cClose))
                                val rectH = max(bottom - top, 1.5f)
                                drawRect(
                                    color = color,
                                    topLeft = Offset(cx - bodyW / 2f, top),
                                    size = Size(bodyW, rectH),
                                )
                            }

                            // EMA overlays locked to exact sub-pixel candle positions
                            drawLineSeries(
                                values = chart.ema200,
                                startIdx = drawStartIdx,
                                endIdx = drawEndIdx,
                                color = Ema200Color,
                                xForIndex = ::xForIndex,
                                yFor = ::yFor,
                                strokeWidth = 2.0f,
                            )
                            drawLineSeries(
                                values = chart.ema21,
                                startIdx = drawStartIdx,
                                endIdx = drawEndIdx,
                                color = Ema21Color,
                                xForIndex = ::xForIndex,
                                yFor = ::yFor,
                                strokeWidth = 2.1f,
                            )
                            drawLineSeries(
                                values = chart.ema9,
                                startIdx = drawStartIdx,
                                endIdx = drawEndIdx,
                                color = Ema9Color,
                                xForIndex = ::xForIndex,
                                yFor = ::yFor,
                                strokeWidth = 1.9f,
                            )

                            // Live horizontal dashed white current-price line
                            if (livePrice > 0.0) {
                                val py = yFor(livePrice)
                                if (py in -2f..(h + 2f)) {
                                    drawLine(
                                        color = Color.White.copy(alpha = 0.88f),
                                        start = Offset(0f, py),
                                        end = Offset(w, py),
                                        strokeWidth = 1.4f,
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                                    )
                                }
                            }

                            // Active Signal ENTRY / TP / SL marks directly on the candle chart
                            if (activeSignalEntry != null) {
                                val entryY = yFor(activeSignalEntry)
                                val zoneStartX = if (totalCount > 0) {
                                    xForIndex((totalCount - 6).coerceAtLeast(0)).coerceIn(0f, w * 0.72f)
                                } else {
                                    w * 0.58f
                                }
                                val zoneWidth = (w - zoneStartX).coerceAtLeast(0f)

                                // Shaded Target (TP) zone — green tint
                                if (activeSignalTp != null && zoneWidth > 0f) {
                                    val tpY = yFor(activeSignalTp)
                                    val topZ = min(entryY, tpY).coerceIn(0f, h)
                                    val botZ = max(entryY, tpY).coerceIn(0f, h)
                                    if (botZ > topZ) {
                                        drawRect(
                                            color = BuyLight.copy(alpha = 0.11f),
                                            topLeft = Offset(zoneStartX, topZ),
                                            size = Size(zoneWidth, botZ - topZ),
                                        )
                                    }
                                }

                                // Shaded Risk (SL) zone — red tint
                                if (activeSignalSl != null && zoneWidth > 0f) {
                                    val slY = yFor(activeSignalSl)
                                    val topZ = min(entryY, slY).coerceIn(0f, h)
                                    val botZ = max(entryY, slY).coerceIn(0f, h)
                                    if (botZ > topZ) {
                                        drawRect(
                                            color = SellLight.copy(alpha = 0.11f),
                                            topLeft = Offset(zoneStartX, topZ),
                                            size = Size(zoneWidth, botZ - topZ),
                                        )
                                    }
                                }

                                class LevelMark(
                                    val label: String,
                                    val rawY: Float,
                                    val strokeColor: Color,
                                    val pillBg: Color,
                                    val textColor: Color,
                                    val dash: FloatArray,
                                    val strokeW: Float,
                                )

                                val marks = buildList {
                                    if (activeSignalTp != null) {
                                        add(
                                            LevelMark(
                                                label = "TP ${formatPrice(activeSignalTp, symbol)}",
                                                rawY = yFor(activeSignalTp),
                                                strokeColor = BuyLight,
                                                pillBg = BuyDeep,
                                                textColor = Color.White,
                                                dash = floatArrayOf(10f, 5f),
                                                strokeW = 2.0f,
                                            )
                                        )
                                    }
                                    add(
                                        LevelMark(
                                            label = "ENTRY ${formatPrice(activeSignalEntry, symbol)}",
                                            rawY = entryY,
                                            strokeColor = GoldAccent,
                                            pillBg = ObsidianBg.copy(alpha = 0.94f),
                                            textColor = GoldAccent,
                                            dash = floatArrayOf(6f, 4f),
                                            strokeW = 1.6f,
                                        )
                                    )
                                    if (activeSignalSl != null) {
                                        add(
                                            LevelMark(
                                                label = "SL ${formatPrice(activeSignalSl, symbol)}",
                                                rawY = yFor(activeSignalSl),
                                                strokeColor = SellLight,
                                                pillBg = SellDeep,
                                                textColor = Color.White,
                                                dash = floatArrayOf(10f, 5f),
                                                strokeW = 2.0f,
                                            )
                                        )
                                    }
                                }

                                // Draw horizontal dashed lines + anchor dot on the active candle
                                marks.forEach { mark ->
                                    if (mark.rawY in -2f..(h + 2f)) {
                                        drawLine(
                                            color = mark.strokeColor.copy(alpha = 0.92f),
                                            start = Offset(0f, mark.rawY),
                                            end = Offset(w, mark.rawY),
                                            strokeWidth = mark.strokeW,
                                            pathEffect = PathEffect.dashPathEffect(mark.dash, 0f),
                                        )
                                    }
                                }
                                if (totalCount > 0 && entryY in 0f..h) {
                                    val anchorX = xForIndex(totalCount - 1).coerceIn(4f, w - 4f)
                                    drawCircle(
                                        color = ObsidianBg,
                                        radius = 5.5.dp.toPx(),
                                        center = Offset(anchorX, entryY),
                                    )
                                    drawCircle(
                                        color = GoldAccent,
                                        radius = 3.6.dp.toPx(),
                                        center = Offset(anchorX, entryY),
                                    )
                                }

                                // Draw crisp left-edge price pills with vertical collision nudge
                                val padH = 4.dp.toPx()
                                val padV = 1.6.dp.toPx()
                                val pillCorner = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx())
                                val sortedMarks = marks.sortedBy { it.rawY }
                                val placedTops = mutableListOf<Float>()
                                val placedHeights = mutableListOf<Float>()
                                sortedMarks.forEach { mark ->
                                    val displayLabel = when {
                                        mark.rawY < 0f -> "▲ ${mark.label}"
                                        mark.rawY > h -> "▼ ${mark.label}"
                                        else -> mark.label
                                    }
                                    val measured = textMeasurer.measure(
                                        text = displayLabel,
                                        style = TextStyle(
                                            fontSize = 8.2.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = mark.textColor,
                                        ),
                                    )
                                    val pillW = measured.size.width + padH * 2f
                                    val pillH = measured.size.height + padV * 2f
                                    var pillTop = (mark.rawY - pillH / 2f).coerceIn(2.dp.toPx(), (h - pillH - 2.dp.toPx()).coerceAtLeast(2.dp.toPx()))
                                    for (idx in placedTops.indices) {
                                        val prevBottom = placedTops[idx] + placedHeights[idx] + 2.dp.toPx()
                                        if (pillTop < prevBottom && pillTop + pillH > placedTops[idx]) {
                                            pillTop = prevBottom.coerceAtMost((h - pillH - 2.dp.toPx()).coerceAtLeast(2.dp.toPx()))
                                        }
                                    }
                                    placedTops.add(pillTop)
                                    placedHeights.add(pillH)
                                    val pillLeft = 4.dp.toPx()
                                    drawRoundRect(
                                        color = mark.pillBg,
                                        topLeft = Offset(pillLeft, pillTop),
                                        size = Size(pillW, pillH),
                                        cornerRadius = pillCorner,
                                    )
                                    drawRoundRect(
                                        color = mark.strokeColor.copy(alpha = 0.9f),
                                        topLeft = Offset(pillLeft, pillTop),
                                        size = Size(pillW, pillH),
                                        cornerRadius = pillCorner,
                                        style = Stroke(width = 0.9.dp.toPx()),
                                    )
                                    drawText(
                                        textLayoutResult = measured,
                                        topLeft = Offset(pillLeft + padH, pillTop + padV),
                                    )
                                }
                            }

                            // OLD CANDLES: zoom-responsive labels ONLY on key patterns (Engulfing, Pin Bar, Big Body, Breakout)
                            if (keyOldMarkers.isNotEmpty()) {
                                val minGapPx = (4.0f * labelZoom).dp.toPx()
                                var lastTopRightX = -Float.MAX_VALUE
                                var lastBottomRightX = -Float.MAX_VALUE
                                val markerPadH = (2.4f * labelZoom).dp.toPx()
                                val markerPadV = (1.0f * labelZoom).dp.toPx()
                                val markerCorner = androidx.compose.ui.geometry.CornerRadius((2.2f * labelZoom).dp.toPx(), (2.2f * labelZoom).dp.toPx())
                                val edgePad = 2.dp.toPx()
                                val runningExclPx = (30.0f * labelZoom).dp.toPx()

                                keyOldMarkers.forEach { marker ->
                                    val cx = xForIndex(marker.index)
                                    // Skip if too close to the running candle label column
                                    if (runningAnalysis != null && marker.index >= totalCount - 2 && abs(cx - xForIndex(runningAnalysis.candleIndex)) < runningExclPx) {
                                        return@forEach
                                    }
                                    if (cx !in 8.dp.toPx()..(plotW - 8.dp.toPx())) return@forEach

                                    val candle = allCandles[marker.index]
                                    val mColor = when {
                                        marker.breakout == BreakoutType.UP -> BuyLight
                                        marker.breakout == BreakoutType.DOWN -> SellLight
                                        marker.bias == CandleBias.BULLISH -> BuyLight
                                        marker.bias == CandleBias.BEARISH -> SellLight
                                        else -> GoldAccent
                                    }
                                    val measured = textMeasurer.measure(
                                        text = marker.label,
                                        style = TextStyle(
                                            fontSize = (5.8f * labelZoom).sp,
                                            fontWeight = FontWeight.Bold,
                                            color = mColor,
                                        ),
                                    )
                                    val pillW = measured.size.width + markerPadH * 2f
                                    val pillH = measured.size.height + markerPadV * 2f
                                    val pillX = (cx - pillW / 2f).coerceIn(edgePad, (plotW - pillW - edgePad).coerceAtLeast(edgePad))
                                    val placeAbove = marker.bias == CandleBias.BEARISH

                                    if (placeAbove) {
                                        if (pillX < lastTopRightX + minGapPx) return@forEach
                                        val pillY = (yFor(candle.high) - pillH - 3.dp.toPx()).coerceIn(edgePad, (h - pillH - edgePad).coerceAtLeast(edgePad))
                                        drawRoundRect(
                                            color = ObsidianBg.copy(alpha = 0.86f),
                                            topLeft = Offset(pillX, pillY),
                                            size = Size(pillW, pillH),
                                            cornerRadius = markerCorner,
                                        )
                                        drawRoundRect(
                                            color = mColor.copy(alpha = 0.62f),
                                            topLeft = Offset(pillX, pillY),
                                            size = Size(pillW, pillH),
                                            cornerRadius = markerCorner,
                                            style = Stroke(width = 0.75.dp.toPx()),
                                        )
                                        drawText(textLayoutResult = measured, topLeft = Offset(pillX + markerPadH, pillY + markerPadV))
                                        lastTopRightX = pillX + pillW
                                    } else {
                                        if (pillX < lastBottomRightX + minGapPx) return@forEach
                                        val pillY = (yFor(candle.low) + 3.dp.toPx()).coerceIn(edgePad, (h - pillH - edgePad).coerceAtLeast(edgePad))
                                        drawRoundRect(
                                            color = ObsidianBg.copy(alpha = 0.86f),
                                            topLeft = Offset(pillX, pillY),
                                            size = Size(pillW, pillH),
                                            cornerRadius = markerCorner,
                                        )
                                        drawRoundRect(
                                            color = mColor.copy(alpha = 0.62f),
                                            topLeft = Offset(pillX, pillY),
                                            size = Size(pillW, pillH),
                                            cornerRadius = markerCorner,
                                            style = Stroke(width = 0.75.dp.toPx()),
                                        )
                                        drawText(textLayoutResult = measured, topLeft = Offset(pillX + markerPadH, pillY + markerPadV))
                                        lastBottomRightX = pillX + pillW
                                    }
                                }
                            }

                            // RUNNING CANDLE live analysis: scales smoothly with candle pinch-zoom
                            if (runningAnalysis != null) {
                                val cx = xForIndex(runningAnalysis.candleIndex)
                                if (cx in -12f..(plotW + 12f)) {
                                    data class LabelPill(
                                        val text: String,
                                        val color: Color,
                                        val bgColor: Color,
                                        val fontSizeSp: Float,
                                        val bold: Boolean,
                                        val borderWidthDp: Float = 0.8f,
                                        val isStrongPill: Boolean = false,
                                    )

                                    val abovePills = ArrayList<LabelPill>()
                                    val belowPills = ArrayList<LabelPill>()
                                    val bs = runningAnalysis.buyerSeller

                                    val showWeakLine = runningAnalysis.isWeak && !runningAnalysis.isStrong
                                    val typeDetail = when {
                                        runningAnalysis.isDoji -> "Weak Candle"
                                        showWeakLine -> "${runningAnalysis.candleType} • Weak Candle"
                                        else -> "${runningAnalysis.candleType} ${runningAnalysis.strengthPercent}%"
                                    }

                                    var drawBigUpArrowBelow = false
                                    var drawSmallUpArrowBelow = false
                                    var drawBigDownArrowAbove = false
                                    var drawSmallDownArrowAbove = false

                                    // 1. Directional live label + candle type (slightly larger & scales with candle zoom)
                                    when {
                                        runningAnalysis.isDoji -> {
                                            belowPills.add(LabelPill("Doji", GoldAccent, ObsidianBg.copy(alpha = 0.92f), 6.8f * labelZoom, true, 0.65f))
                                            belowPills.add(LabelPill("Weak Candle", TextSecondary, ObsidianBg.copy(alpha = 0.90f), 5.8f * labelZoom, true, 0.6f))
                                        }
                                        runningAnalysis.bias == CandleBias.BULLISH -> {
                                            if (runningAnalysis.isStrong) {
                                                drawBigUpArrowBelow = true
                                                belowPills.add(LabelPill("STRONG BULLISH", BuyLight, BuyDeep.copy(alpha = 0.88f), 7.6f * labelZoom, true, 1.0f, isStrongPill = true))
                                            } else {
                                                drawSmallUpArrowBelow = true
                                                belowPills.add(LabelPill("Bullish", BuyLight, ObsidianBg.copy(alpha = 0.92f), 6.6f * labelZoom, true, 0.65f))
                                            }
                                            belowPills.add(LabelPill(typeDetail, if (showWeakLine) GoldAccent else BuyLight, ObsidianBg.copy(alpha = 0.90f), 5.8f * labelZoom, true, 0.6f))
                                        }
                                        runningAnalysis.bias == CandleBias.BEARISH -> {
                                            if (runningAnalysis.isStrong) {
                                                drawBigDownArrowAbove = true
                                                abovePills.add(LabelPill("STRONG BEARISH", SellLight, SellDeep.copy(alpha = 0.88f), 7.6f * labelZoom, true, 1.0f, isStrongPill = true))
                                            } else {
                                                drawSmallDownArrowAbove = true
                                                abovePills.add(LabelPill("Bearish", SellLight, ObsidianBg.copy(alpha = 0.92f), 6.6f * labelZoom, true, 0.65f))
                                            }
                                            abovePills.add(LabelPill(typeDetail, if (showWeakLine) GoldAccent else SellLight, ObsidianBg.copy(alpha = 0.90f), 5.8f * labelZoom, true, 0.6f))
                                        }
                                        else -> {
                                            belowPills.add(LabelPill("Doji", GoldAccent, ObsidianBg.copy(alpha = 0.92f), 6.6f * labelZoom, true, 0.65f))
                                            belowPills.add(LabelPill("Weak Candle", TextSecondary, ObsidianBg.copy(alpha = 0.90f), 5.8f * labelZoom, true, 0.6f))
                                        }
                                    }

                                    // 2. Buyer / Seller strength (strictly BELOW for Buyer Strong, ABOVE for Seller Strong, vertical stack for Both Equal)
                                    when {
                                        bs.buyerPercent >= 65 -> {
                                            belowPills.add(LabelPill(bs.label, BuyLight, BuyDeep.copy(alpha = 0.78f), 6.2f * labelZoom, true, 0.8f))
                                        }
                                        bs.sellerPercent >= 65 -> {
                                            abovePills.add(LabelPill(bs.label, SellLight, SellDeep.copy(alpha = 0.78f), 6.2f * labelZoom, true, 0.8f))
                                        }
                                        else -> {
                                            val equalPill = LabelPill("Both Equal", GoldAccent, ObsidianBg.copy(alpha = 0.90f), 5.8f * labelZoom, true, 0.65f)
                                            if (runningAnalysis.bias == CandleBias.BEARISH) {
                                                abovePills.add(equalPill)
                                            } else {
                                                belowPills.add(equalPill)
                                            }
                                        }
                                    }

                                    val edgePad = 2.dp.toPx()
                                    val stackGap = (1.5f * labelZoom).dp.toPx()
                                    val cornerR = androidx.compose.ui.geometry.CornerRadius((2.2f * labelZoom).dp.toPx(), (2.2f * labelZoom).dp.toPx())
                                    val arrowGap = (1.8f * labelZoom).dp.toPx()

                                    // Measure and draw ABOVE stack (arrow closest to candle high, pills stacked upwards)
                                    if (abovePills.isNotEmpty()) {
                                        val arrowH = when {
                                            drawBigDownArrowAbove -> (7.8f * labelZoom).dp.toPx()
                                            drawSmallDownArrowAbove -> (4.8f * labelZoom).dp.toPx()
                                            else -> 0f
                                        }
                                        val measuredList = abovePills.map { pill ->
                                            val res = textMeasurer.measure(
                                                text = pill.text,
                                                style = TextStyle(
                                                    fontSize = pill.fontSizeSp.sp,
                                                    fontWeight = if (pill.bold) FontWeight.ExtraBold else FontWeight.Bold,
                                                    color = pill.color,
                                                ),
                                            )
                                            val padH = (if (pill.isStrongPill) 3.8f else 2.8f).let { (it * labelZoom).dp.toPx() }
                                            val padV = (if (pill.isStrongPill) 1.4f else 1.0f).let { (it * labelZoom).dp.toPx() }
                                            Triple(pill, res, Size(res.size.width + padH * 2f, res.size.height + padV * 2f))
                                        }
                                        val totalStackH = arrowH + (if (arrowH > 0f) arrowGap else 0f) +
                                            measuredList.sumOf { it.third.height.toDouble() }.toFloat() +
                                            stackGap * (measuredList.size - 1).coerceAtLeast(0)

                                        val desiredBottom = yFor(runningAnalysis.high) - 2.5.dp.toPx()
                                        var cursorBottom = desiredBottom.coerceIn(totalStackH + edgePad, h - edgePad)

                                        if (arrowH > 0f) {
                                            val arrowHalfW = (if (drawBigDownArrowAbove) 5.2f else 3.4f).let { (it * labelZoom).dp.toPx() }
                                            val arrowTipY = cursorBottom
                                            val arrowPath = Path().apply {
                                                moveTo(cx, arrowTipY)
                                                lineTo(cx - arrowHalfW, arrowTipY - arrowH)
                                                lineTo(cx + arrowHalfW, arrowTipY - arrowH)
                                                close()
                                            }
                                            drawPath(path = arrowPath, color = SellLight)
                                            cursorBottom -= arrowH + arrowGap
                                        }

                                        measuredList.forEach { (pill, res, sz) ->
                                            val pillTop = (cursorBottom - sz.height).coerceAtLeast(edgePad)
                                            val pillX = (cx - sz.width / 2f).coerceIn(edgePad, (plotW - sz.width - edgePad).coerceAtLeast(edgePad))
                                            drawRoundRect(
                                                color = pill.bgColor,
                                                topLeft = Offset(pillX, pillTop),
                                                size = sz,
                                                cornerRadius = cornerR,
                                            )
                                            drawRoundRect(
                                                color = pill.color.copy(alpha = 0.85f),
                                                topLeft = Offset(pillX, pillTop),
                                                size = sz,
                                                cornerRadius = cornerR,
                                                style = Stroke(width = pill.borderWidthDp.dp.toPx()),
                                            )
                                            val padH = (sz.width - res.size.width) / 2f
                                            val padV = (sz.height - res.size.height) / 2f
                                            drawText(textLayoutResult = res, topLeft = Offset(pillX + padH, pillTop + padV))
                                            cursorBottom = pillTop - stackGap
                                        }
                                    }

                                    // Measure and draw BELOW stack (arrow closest to candle low, pills stacked downwards)
                                    if (belowPills.isNotEmpty()) {
                                        val arrowH = when {
                                            drawBigUpArrowBelow -> (7.8f * labelZoom).dp.toPx()
                                            drawSmallUpArrowBelow -> (4.8f * labelZoom).dp.toPx()
                                            else -> 0f
                                        }
                                        val measuredList = belowPills.map { pill ->
                                            val res = textMeasurer.measure(
                                                text = pill.text,
                                                style = TextStyle(
                                                    fontSize = pill.fontSizeSp.sp,
                                                    fontWeight = if (pill.bold) FontWeight.ExtraBold else FontWeight.Bold,
                                                    color = pill.color,
                                                ),
                                            )
                                            val padH = (if (pill.isStrongPill) 3.8f else 2.8f).let { (it * labelZoom).dp.toPx() }
                                            val padV = (if (pill.isStrongPill) 1.4f else 1.0f).let { (it * labelZoom).dp.toPx() }
                                            Triple(pill, res, Size(res.size.width + padH * 2f, res.size.height + padV * 2f))
                                        }
                                        val totalStackH = arrowH + (if (arrowH > 0f) arrowGap else 0f) +
                                            measuredList.sumOf { it.third.height.toDouble() }.toFloat() +
                                            stackGap * (measuredList.size - 1).coerceAtLeast(0)

                                        val desiredTop = yFor(runningAnalysis.low) + 2.5.dp.toPx()
                                        var cursorTop = desiredTop.coerceIn(edgePad, (h - totalStackH - edgePad).coerceAtLeast(edgePad))

                                        if (arrowH > 0f) {
                                            val arrowHalfW = (if (drawBigUpArrowBelow) 5.2f else 3.4f).let { (it * labelZoom).dp.toPx() }
                                            val arrowTipY = cursorTop
                                            val arrowPath = Path().apply {
                                                moveTo(cx, arrowTipY)
                                                lineTo(cx - arrowHalfW, arrowTipY + arrowH)
                                                lineTo(cx + arrowHalfW, arrowTipY + arrowH)
                                                close()
                                            }
                                            drawPath(path = arrowPath, color = BuyLight)
                                            cursorTop += arrowH + arrowGap
                                        }

                                        measuredList.forEach { (pill, res, sz) ->
                                            val pillX = (cx - sz.width / 2f).coerceIn(edgePad, (plotW - sz.width - edgePad).coerceAtLeast(edgePad))
                                            drawRoundRect(
                                                color = pill.bgColor,
                                                topLeft = Offset(pillX, cursorTop),
                                                size = sz,
                                                cornerRadius = cornerR,
                                            )
                                            drawRoundRect(
                                                color = pill.color.copy(alpha = 0.85f),
                                                topLeft = Offset(pillX, cursorTop),
                                                size = sz,
                                                cornerRadius = cornerR,
                                                style = Stroke(width = pill.borderWidthDp.dp.toPx()),
                                            )
                                            val padH = (sz.width - res.size.width) / 2f
                                            val padV = (sz.height - res.size.height) / 2f
                                            drawText(textLayoutResult = res, topLeft = Offset(pillX + padH, cursorTop + padV))
                                            cursorTop += sz.height + stackGap
                                        }
                                    }
                                }
                            }

                            // BIG BREAKOUT banner + arrow (BREAKOUT UP / BREAKOUT DOWN)
                            if (activeBreakout.first != BreakoutType.NONE) {
                                val boZoom = labelZoom.coerceAtMost(1.45f)
                                val isBoUp = activeBreakout.first == BreakoutType.UP
                                val boColor = if (isBoUp) BuyLight else SellLight
                                val boBg = if (isBoUp) BuyDeep.copy(alpha = 0.90f) else SellDeep.copy(alpha = 0.90f)
                                val boLabel = activeBreakout.first.label
                                val boMeasured = textMeasurer.measure(
                                    text = boLabel,
                                    style = TextStyle(
                                        fontSize = (8.8f * boZoom).sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = boColor,
                                        letterSpacing = 0.4.sp,
                                    ),
                                )
                                val arrowW = (7.5f * boZoom).dp.toPx()
                                val arrowH = (7.5f * boZoom).dp.toPx()
                                val padH = (5.5f * boZoom).dp.toPx()
                                val padV = (2.4f * boZoom).dp.toPx()
                                val gap = (3.8f * boZoom).dp.toPx()
                                val pillW = arrowW + gap + boMeasured.size.width + padH * 2f
                                val pillH = max(boMeasured.size.height, arrowH.toInt()) + padV * 2f
                                val pillX = ((plotW - pillW) * 0.5f).coerceIn(4.dp.toPx(), (plotW - pillW - 4.dp.toPx()).coerceAtLeast(4.dp.toPx()))
                                val pillY = if (isBoUp) 26.dp.toPx() else (h - pillH - 10.dp.toPx()).coerceAtLeast(26.dp.toPx())
                                val cornerR = androidx.compose.ui.geometry.CornerRadius((3.8f * boZoom).dp.toPx(), (3.8f * boZoom).dp.toPx())

                                drawRoundRect(
                                    color = boBg,
                                    topLeft = Offset(pillX, pillY),
                                    size = Size(pillW, pillH),
                                    cornerRadius = cornerR,
                                )
                                drawRoundRect(
                                    color = boColor,
                                    topLeft = Offset(pillX, pillY),
                                    size = Size(pillW, pillH),
                                    cornerRadius = cornerR,
                                    style = Stroke(width = 1.2.dp.toPx()),
                                )
                                val ax = pillX + padH + arrowW / 2f
                                val ayMid = pillY + pillH / 2f
                                val boArrow = Path().apply {
                                    if (isBoUp) {
                                        moveTo(ax, ayMid - arrowH / 2f)
                                        lineTo(ax - arrowW / 2f, ayMid + arrowH / 2f)
                                        lineTo(ax + arrowW / 2f, ayMid + arrowH / 2f)
                                        close()
                                    } else {
                                        moveTo(ax, ayMid + arrowH / 2f)
                                        lineTo(ax - arrowW / 2f, ayMid - arrowH / 2f)
                                        lineTo(ax + arrowW / 2f, ayMid - arrowH / 2f)
                                        close()
                                    }
                                }
                                drawPath(path = boArrow, color = boColor)
                                drawText(
                                    textLayoutResult = boMeasured,
                                    topLeft = Offset(pillX + padH + arrowW + gap, pillY + (pillH - boMeasured.size.height) / 2f),
                                )
                            }

                            // Interactive long-press TradingView crosshair
                            if (selectedCandleIdx != null && selectedCandleIdx in allCandles.indices) {
                                val c = allCandles[selectedCandleIdx]
                                val isActiveSel = (selectedCandleIdx == totalCount - 1) && lastCandleIsCurrent
                                val selClose = if (isActiveSel && livePrice > 0.0) livePrice else c.close
                                val crossX = xForIndex(selectedCandleIdx).coerceIn(0f, w)
                                val crossY = yFor(selClose).coerceIn(0f, h)
                                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                                drawLine(
                                    color = TextSecondary.copy(alpha = 0.8f),
                                    start = Offset(crossX, 0f),
                                    end = Offset(crossX, h),
                                    strokeWidth = 1f,
                                    pathEffect = dash,
                                )
                                drawLine(
                                    color = TextSecondary.copy(alpha = 0.8f),
                                    start = Offset(0f, crossY),
                                    end = Offset(w, crossY),
                                    strokeWidth = 1f,
                                    pathEffect = dash,
                                )
                                drawCircle(
                                    color = GoldAccent,
                                    radius = 3.5.dp.toPx(),
                                    center = Offset(crossX, crossY),
                                )
                            }

                            // Side-to-side horizontal glowing scan line over candles (GREEN = up candle, RED = down candle)
                            if (isScanning && visibleCandles.isNotEmpty()) {
                                val x = (scanPos * plotW).coerceIn(0f, plotW)
                                val idx = (scanPos * visibleCandles.size).toInt().coerceIn(0, visibleCandles.lastIndex)
                                val activeCandle = visibleCandles[idx]
                                val isActiveCurrentCandle = (yStartIdx + idx == totalCount - 1) && lastCandleIsCurrent
                                val activeClose = if (isActiveCurrentCandle && livePrice > 0.0) livePrice else activeCandle.close
                                val isUpCandle = activeClose >= activeCandle.open
                                val beamStyle = ScoreBarStyle.compute(
                                    signal = if (isUpCandle) SignalType.BUY else SignalType.SELL,
                                    marketTrend = if (isUpCandle) TrendDirection.UP else TrendDirection.DOWN,
                                    htfTrend = if (isUpCandle) TrendDirection.UP else TrendDirection.DOWN,
                                    score = if (snapshot.hasData) snapshot.score else 50,
                                    hasData = true,
                                )
                                val beamIntensity = beamStyle?.intensity ?: 0.10f
                                val beamColor = beamStyle?.let { Color(it.endArgb) }
                                    ?: if (isUpCandle) BuyMidLight else SellMidLight
                                val trailW = w * 0.14f

                                // Soft horizontal glow trail behind direction of travel
                                if (movingRight) {
                                    val leftX = (x - trailW).coerceAtLeast(0f)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Transparent, beamColor.copy(alpha = beamIntensity * 0.26f)),
                                            startX = leftX,
                                            endX = x,
                                        ),
                                        topLeft = Offset(leftX, 0f),
                                        size = Size(x - leftX, h),
                                    )
                                } else {
                                    val rightX = (x + trailW).coerceAtMost(w)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(beamColor.copy(alpha = beamIntensity * 0.26f), Color.Transparent),
                                            startX = x,
                                            endX = rightX,
                                        ),
                                        topLeft = Offset(x, 0f),
                                        size = Size(rightX - x, h),
                                    )
                                }

                                // Soft outer vertical beam halo
                                drawLine(
                                    color = beamColor.copy(alpha = beamIntensity * 0.42f),
                                    start = Offset(x, 0f),
                                    end = Offset(x, h),
                                    strokeWidth = 9.dp.toPx(),
                                )
                                // Mid glowing beam
                                drawLine(
                                    color = beamColor.copy(alpha = 0.10f + beamIntensity * 0.90f),
                                    start = Offset(x, 0f),
                                    end = Offset(x, h),
                                    strokeWidth = 3.dp.toPx(),
                                )
                                // Core laser line (soft 12% at start, brighter as depth increases)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.12f + beamIntensity * 0.78f),
                                    start = Offset(x, 0f),
                                    end = Offset(x, h),
                                    strokeWidth = 1.2.dp.toPx(),
                                )

                                // Crosshair target reticle near top/candle high matching reference photo
                                val reticleY = 20.dp.toPx().coerceIn(14.dp.toPx(), h - 20.dp.toPx())
                                val outerR = 12.dp.toPx()
                                val innerR = 6.dp.toPx()
                                drawCircle(
                                    color = beamColor.copy(alpha = beamIntensity * 0.25f),
                                    radius = outerR * 1.4f,
                                    center = Offset(x, reticleY),
                                )
                                drawCircle(
                                    color = beamColor.copy(alpha = 0.10f + beamIntensity * 0.80f),
                                    radius = outerR,
                                    center = Offset(x, reticleY),
                                    style = Stroke(width = 1.5.dp.toPx()),
                                )
                                drawCircle(
                                    color = beamColor.copy(alpha = 0.10f + beamIntensity * 0.90f),
                                    radius = innerR,
                                    center = Offset(x, reticleY),
                                    style = Stroke(width = 1.2.dp.toPx()),
                                )
                                // Crosshair horizontal tick
                                drawLine(
                                    color = beamColor.copy(alpha = 0.10f + beamIntensity * 0.90f),
                                    start = Offset(x - outerR - 4.dp.toPx(), reticleY),
                                    end = Offset(x + outerR + 4.dp.toPx(), reticleY),
                                    strokeWidth = 1.2.dp.toPx(),
                                )
                                // Subtle trailing dots at top matching reference photo
                                for (d in 1..6) {
                                    val dotX = (x - (outerR + 8.dp.toPx()) - d * 7.dp.toPx())
                                    if (dotX > 6.dp.toPx()) {
                                        drawCircle(
                                            color = (if (d == 1) GoldAccent else beamColor).copy(alpha = (0.9f - d * 0.12f).coerceAtLeast(0.2f)),
                                            radius = 2.dp.toPx(),
                                            center = Offset(dotX, reticleY),
                                        )
                                    }
                                }
                            }
                        }

                            // Floating OHLC pill when user long-presses to inspect a candle
                            if (selectedCandleIdx != null && selectedCandleIdx in allCandles.indices) {
                                val c = allCandles[selectedCandleIdx]
                                val isActiveSel = (selectedCandleIdx == totalCount - 1) && lastCandleIsCurrent
                                val selClose = if (isActiveSel && livePrice > 0.0) livePrice else c.close
                                val selHigh = if (isActiveSel && livePrice > 0.0) max(c.high, livePrice) else c.high
                                val selLow = if (isActiveSel && livePrice > 0.0) min(c.low, livePrice) else c.low
                                val selBull = selClose >= c.open
                                Surface(
                                    color = ObsidianBg.copy(alpha = 0.92f),
                                    border = BorderStroke(0.75.dp, if (selBull) BuyMid else SellMid),
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp),
                                ) {
                                    Text(
                                        text = "${formatCandleDisplayTime(c.datetime, snapshot.timeframe)}  O ${formatPrice(c.open, symbol)}  H ${formatPrice(selHigh, symbol)}  L ${formatPrice(selLow, symbol)}  C ${formatPrice(selClose, symbol)}",
                                        style = MonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                                        color = if (selBull) BuyLight else SellLight,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                    )
                                }
                            }

                            val isViewModified = abs(clampedPan) > 0.25f ||
                                abs(clampedVOffset) > 0.02f ||
                                abs(clampedVScale - 1f) > 0.04f ||
                                abs(clampedVisible - defaultVisible.toFloat()) > 1.5f
                            if (isViewModified) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .minimumInteractiveComponentSize()
                                        .clickable {
                                            panOffset = 0f
                                            verticalOffsetRatio = 0f
                                            verticalScale = 1f
                                            visibleCount = defaultVisible.toFloat()
                                            crosshairIndex = null
                                        }
                                        .padding(6.dp)
                                        .testTag("chart_reset_view_button"),
                                ) {
                                    Surface(
                                        color = ObsidianBg.copy(alpha = 0.88f),
                                        border = BorderStroke(0.75.dp, GoldAccent),
                                        shape = RoundedCornerShape(4.dp),
                                    ) {
                                        Text(
                                            text = "LIVE VIEW",
                                            style = MonoTinyStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                                            color = GoldAccent,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Right-side price axis labels (drag vertically to scale price height like TradingView) + moving live price tag & countdown timer
                        Box(
                            modifier = Modifier
                                .width(64.dp)
                                .height(316.dp)
                                .background(GraphiteRow.copy(alpha = 0.55f))
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            verticalScale = 1f
                                            verticalOffsetRatio = 0f
                                        },
                                    )
                                }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        latestGestureCallback(true)
                                        try {
                                            do {
                                                val event = awaitPointerEvent()
                                                val pan = event.calculatePan()
                                                if (pan.y != 0f) {
                                                    val factor = 1f - (pan.y / canvasHeightPx.coerceAtLeast(100f)) * 1.4f
                                                    verticalScale = (verticalScale * factor.coerceIn(0.75f, 1.35f)).coerceIn(0.30f, 4.0f)
                                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                                }
                                            } while (event.changes.any { it.pressed })
                                        } finally {
                                            latestGestureCallback(false)
                                        }
                                    }
                                }
                                .padding(vertical = 6.dp, horizontal = 3.dp),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.End,
                            ) {
                                for (i in 0..4) {
                                    val p = maxP - (range * i / 4.0)
                                    Text(
                                        text = formatPrice(p, symbol),
                                        style = MonoTinyStyle.copy(fontSize = 8.5.sp),
                                        color = TextMuted,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (livePrice > 0.0) {
                                val rawFrac = (1.0 - ((livePrice - minP) / range)).toFloat().coerceIn(0.0f, 1.0f)
                                val topOffset = (rawFrac * 304f - 6f).coerceIn(0f, 276f).dp
                                val tagBg = if (snapshot.signal == SignalType.SELL) SellDeep else if (snapshot.signal == SignalType.BUY) BuyDeep else WaitBgTint
                                val tagFg = if (snapshot.signal == SignalType.WAIT) WaitLight else TextPrimary
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = topOffset),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(tagBg)
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                            .testTag("live_price_axis_tag"),
                                    ) {
                                        Text(
                                            text = formatPrice(livePrice, symbol),
                                            style = MonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                            color = tagFg,
                                            maxLines = 1,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(ObsidianBg.copy(alpha = 0.94f))
                                            .border(0.6.dp, tagBg.copy(alpha = 0.85f), RoundedCornerShape(2.dp))
                                            .padding(horizontal = 3.dp, vertical = 1.dp)
                                            .testTag("candle_countdown_timer"),
                                    ) {
                                        Text(
                                            text = countdownText,
                                            style = MonoTinyStyle.copy(fontSize = 7.5.sp, fontWeight = FontWeight.Bold),
                                            color = if (snapshot.signal == SignalType.WAIT) GoldAccent else tagFg,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Top chart badge: "SCANNING" / "WAIT SCANNING" / "UP" / "DOWN" + small two-color 9s..1s countdown directly below
                val topBadgeShape = RoundedCornerShape(6.dp)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isScanning) {
                        Box(
                            modifier = Modifier
                                .shadow(
                                    elevation = 8.dp,
                                    shape = topBadgeShape,
                                    ambientColor = Color.White,
                                    spotColor = Color.White,
                                )
                                .clip(topBadgeShape)
                                .background(ObsidianBg.copy(alpha = 0.86f))
                                .border(1.dp, Color.White, topBadgeShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("chart_scanning_label"),
                        ) {
                            Text(
                                text = "SCANNING",
                                style = MonoTinyStyle.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    letterSpacing = 0.7.sp,
                                ),
                            )
                        }
                    } else if (!snapshot.hasData || snapshot.signal == SignalType.WAIT) {
                        Box(
                            modifier = Modifier
                                .shadow(
                                    elevation = 8.dp,
                                    shape = topBadgeShape,
                                    ambientColor = Color.White,
                                    spotColor = Color.White,
                                )
                                .clip(topBadgeShape)
                                .background(ObsidianBg.copy(alpha = 0.86f))
                                .border(1.dp, Color.White, topBadgeShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                .testTag("chart_final_signal_badge"),
                        ) {
                            Text(
                                text = "WAIT SCANNING",
                                style = MonoTinyStyle.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    letterSpacing = 0.7.sp,
                                ),
                            )
                        }
                    } else {
                        val dirScore = snapshot.score.coerceIn(0, 100)
                        val dirStyle = ScoreBarStyle.compute(
                            signal = snapshot.signal,
                            marketTrend = if (snapshot.signal == SignalType.BUY) TrendDirection.UP else TrendDirection.DOWN,
                            htfTrend = if (snapshot.signal == SignalType.BUY) TrendDirection.UP else TrendDirection.DOWN,
                            score = dirScore,
                            hasData = true,
                        )
                        val dirIntensity = dirStyle?.intensity ?: 0f
                        val boxLabel = if (snapshot.signal == SignalType.BUY) "UP" else "DOWN"
                        val dirColor = dirStyle?.let { Color(it.endArgb) }
                            ?: if (snapshot.signal == SignalType.BUY) BuyLight else SellLight
                        val boxGlow = dirStyle?.let { Color(it.labelArgb) } ?: Color.White
                        val boxShadow = if (dirIntensity < 0.25f) {
                            0.dp
                        } else {
                            ((dirIntensity - 0.25f) / 0.75f * 16f).dp
                        }
                        val boxShape = RoundedCornerShape(8.dp)
                        androidx.compose.animation.AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(tween(220)),
                            exit = fadeOut(tween(150)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .then(
                                        if (boxShadow > 1.dp) {
                                            Modifier.shadow(
                                                elevation = boxShadow,
                                                shape = boxShape,
                                                ambientColor = boxGlow.copy(alpha = dirIntensity),
                                                spotColor = boxGlow.copy(alpha = dirIntensity),
                                            )
                                        } else Modifier
                                    )
                                    .clip(boxShape)
                                    .background(dirColor.copy(alpha = dirIntensity.coerceIn(0.10f, 1f)))
                                    .border(1.5.dp, Color.White, boxShape)
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .testTag("chart_final_signal_badge"),
                            ) {
                                Text(
                                    text = boxLabel,
                                    style = MonoPriceStyle.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (dirScore < 35) ObsidianBg else Color.White,
                                        letterSpacing = 0.9.sp,
                                    ),
                                )
                            }
                        }
                    }

                    // Small two-color 9s..1s detail scan countdown directly below WAIT SCANNING / badge (tappable for manual SCAN)
                    val timerShape = RoundedCornerShape(4.dp)
                    Box(
                        modifier = Modifier
                            .then(
                                if (onScanNow != null) {
                                    Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable(onClick = onScanNow)
                                } else {
                                    Modifier
                                }
                            )
                            .testTag("detail_scan_countdown_badge"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(timerShape)
                                .background(ObsidianBg.copy(alpha = 0.88f))
                                .border(0.75.dp, InfoCyan.copy(alpha = 0.70f), timerShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "SCAN",
                                style = MonoTinyStyle.copy(
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = GoldAccent,
                                    letterSpacing = 0.4.sp,
                                ),
                                maxLines = 1,
                            )
                            Text(
                                text = "${detailAutoScanCountdownSec}s",
                                style = MonoTinyStyle.copy(
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = InfoCyan,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Compact Forex candle time strip synced to visible candles (device local time)
            if (visibleCandles.isNotEmpty()) {
                val midCandle = visibleCandles[visibleCandles.size / 2]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GraphiteRow.copy(alpha = 0.72f))
                        .padding(start = 8.dp, end = 68.dp, top = 2.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatCandleDisplayTime(visibleCandles.first().datetime, snapshot.timeframe),
                        style = MonoTinyStyle.copy(fontSize = 8.sp),
                        color = TextMuted,
                        maxLines = 1,
                    )
                    Text(
                        text = formatCandleDisplayTime(midCandle.datetime, snapshot.timeframe),
                        style = MonoTinyStyle.copy(fontSize = 8.sp),
                        color = TextMuted,
                        maxLines = 1,
                    )
                    Text(
                        text = formatCandleDisplayTime(visibleCandles.last().datetime, snapshot.timeframe),
                        style = MonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                        color = TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * RSI(14) Wire Chart with horizontal 70 / 30 levels, numeric value, and rising/falling arrow.
 */
@Composable
fun RsiWireChartCard(
    snapshot: MarketSnapshot,
    modifier: Modifier = Modifier,
) {
    val rsiSeries = snapshot.chartData?.rsi.orEmpty()
    val rsiVal = snapshot.rsi
    val rising = snapshot.rsiRising
    val lineColor = when {
        rsiVal != null && rsiVal > 70.0 -> SellLight
        rsiVal != null && rsiVal < 30.0 -> BuyLight
        rising == true -> InfoCyan
        rising == false -> GoldAccent
        else -> TextSecondary
    }

    Surface(
        color = ChartBg,
        border = BorderStroke(0.75.dp, HairlineDivider),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("rsi_wire_chart"),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GraphiteRow)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "RSI (14)",
                    style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, color = TextSecondary),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatIndicator(rsiVal, 2),
                    style = MonoCompactStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = lineColor),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = when (rising) {
                        true -> "▲ Rising"
                        false -> "▼ Falling"
                        null -> "--"
                    },
                    style = MonoTinyStyle.copy(
                        fontWeight = FontWeight.Bold,
                        color = if (rising == true) BuyLight else if (rising == false) SellLight else TextMuted,
                    ),
                )
                Spacer(modifier = Modifier.weight(1f))
                Text("70 / 30", style = MonoTinyStyle, color = TextMuted)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp),
            ) {
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(74.dp)
                        .padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    fun yFor(v: Double): Float = (h - (v.coerceIn(0.0, 100.0) / 100.0).toFloat() * h)

                    // 70 overbought & 30 oversold dashed lines
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                    drawLine(SellMid.copy(alpha = 0.65f), Offset(0f, yFor(70.0)), Offset(w, yFor(70.0)), 1.2f, pathEffect = dash)
                    drawLine(TextMuted.copy(alpha = 0.35f), Offset(0f, yFor(50.0)), Offset(w, yFor(50.0)), 1f, pathEffect = dash)
                    drawLine(BuyMid.copy(alpha = 0.65f), Offset(0f, yFor(30.0)), Offset(w, yFor(30.0)), 1.2f, pathEffect = dash)

                    if (rsiSeries.isNotEmpty()) {
                        val step = w / max(rsiSeries.size, 1)
                        drawLineSeries(rsiSeries, lineColor, step, ::yFor, strokeWidth = 2.2f)
                    }
                }
                Column(
                    modifier = Modifier
                        .width(34.dp)
                        .height(74.dp)
                        .background(GraphiteRow.copy(alpha = 0.55f))
                        .padding(vertical = 4.dp, horizontal = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    Text("70", style = MonoTinyStyle.copy(fontSize = 8.sp), color = SellLight)
                    Text("50", style = MonoTinyStyle.copy(fontSize = 8.sp), color = TextMuted)
                    Text("30", style = MonoTinyStyle.copy(fontSize = 8.sp), color = BuyLight)
                }
            }
        }
    }
}

/**
 * MACD (12, 26, 9) Chart with green/red histogram bars, MACD line, and Signal line.
 */
@Composable
fun MacdChartCard(
    snapshot: MarketSnapshot,
    modifier: Modifier = Modifier,
) {
    val chart = snapshot.chartData
    val hist = chart?.macdHist.orEmpty()
    val macdLine = chart?.macdLine.orEmpty()
    val signalLine = chart?.macdSignal.orEmpty()

    val lastMacd = macdLine.lastOrNull { !it.isNaN() }
    val lastSig = signalLine.lastOrNull { !it.isNaN() }
    val lastHist = snapshot.macdHistogram

    Surface(
        color = ChartBg,
        border = BorderStroke(0.75.dp, HairlineDivider),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("macd_chart"),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GraphiteRow)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "MACD (12,26,9)",
                    style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, color = TextSecondary),
                )
                LegendDot("M ${formatIndicator(lastMacd, 4)}", Ema9Color)
                LegendDot("S ${formatIndicator(lastSig, 4)}", MacdSignalColor)
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = formatIndicator(lastHist, 4),
                    style = MonoTinyStyle.copy(
                        fontWeight = FontWeight.Bold,
                        color = when {
                            lastHist == null -> TextMuted
                            lastHist >= 0.0 -> BuyLight
                            else -> SellLight
                        },
                    ),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(78.dp),
            ) {
                if (hist.all { it.isNaN() } && macdLine.all { it.isNaN() }) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("MACD loads with 35+ candles", style = MonoTinyStyle, color = TextMuted)
                    }
                } else {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                    ) {
                        val w = size.width
                        val h = size.height
                        var maxAbs = 0.0
                        hist.forEach { if (!it.isNaN()) maxAbs = max(maxAbs, abs(it)) }
                        macdLine.forEach { if (!it.isNaN()) maxAbs = max(maxAbs, abs(it)) }
                        signalLine.forEach { if (!it.isNaN()) maxAbs = max(maxAbs, abs(it)) }
                        if (maxAbs < 1e-8) maxAbs = 1.0
                        maxAbs *= 1.15

                        val zeroY = h / 2f
                        fun yFor(v: Double): Float = (zeroY - (v / maxAbs).toFloat() * (h / 2f)).coerceIn(0f, h)

                        // Zero baseline
                        drawLine(
                            color = TextMuted.copy(alpha = 0.45f),
                            start = Offset(0f, zeroY),
                            end = Offset(w, zeroY),
                            strokeWidth = 1f,
                        )

                        val count = max(max(hist.size, macdLine.size), 1)
                        val step = w / count
                        val barW = (step * 0.58f).coerceIn(1.5f, 10f)

                        // Green / Red Histogram Bars
                        hist.forEachIndexed { i, v ->
                            if (!v.isNaN()) {
                                val cx = i * step + step * 0.5f
                                val vy = yFor(v)
                                val top = min(zeroY, vy)
                                val barH = max(abs(vy - zeroY), 1.2f)
                                val barColor = if (v >= 0.0) BuyMid.copy(alpha = 0.78f) else SellMid.copy(alpha = 0.78f)
                                drawRect(
                                    color = barColor,
                                    topLeft = Offset(cx - barW / 2f, top),
                                    size = Size(barW, barH),
                                )
                            }
                        }

                        // MACD line & Signal line
                        drawLineSeries(macdLine, Ema9Color, step, ::yFor, strokeWidth = 1.8f)
                        drawLineSeries(signalLine, MacdSignalColor, step, ::yFor, strokeWidth = 1.6f)
                    }
                }
            }
        }
    }
}

/**
 * One row with two small side-by-side boxes: left box = RSI value, right box = MACD value.
 */
@Composable
fun RsiMacdSummaryRow(
    snapshot: MarketSnapshot,
    modifier: Modifier = Modifier,
) {
    val chart = snapshot.chartData
    val rsiVal = snapshot.rsi
    val rising = snapshot.rsiRising
    val lastMacd = chart?.macdLine?.lastOrNull { !it.isNaN() }
    val lastSig = chart?.macdSignal?.lastOrNull { !it.isNaN() }
    val lastHist = snapshot.macdHistogram
    val macdUp = snapshot.macdTurningUp

    val rsiZoneLabel = when {
        rsiVal == null -> "--"
        rsiVal > 70.0 -> "OVERBOUGHT"
        rsiVal < 30.0 -> "OVERSOLD"
        else -> "NEUTRAL"
    }
    val rsiColor = when {
        rsiVal == null -> TextMuted
        rsiVal > 70.0 -> SellLight
        rsiVal < 30.0 -> BuyLight
        rising == true -> InfoCyan
        rising == false -> GoldAccent
        else -> TextPrimary
    }
    val rsiZoneColor = when {
        rsiVal == null -> TextMuted
        rsiVal > 70.0 -> SellLight
        rsiVal < 30.0 -> BuyLight
        else -> GoldAccent
    }
    val macdColor = when {
        lastHist == null -> TextMuted
        lastHist >= 0.0 -> BuyLight
        else -> SellLight
    }
    val macdBadgeLabel = when {
        lastHist == null -> "--"
        macdUp == true -> "UP"
        macdUp == false -> "DOWN"
        else -> "FLAT"
    }
    val macdBadgeColor = when {
        lastHist == null -> TextMuted
        macdUp == true -> BuyLight
        macdUp == false -> SellLight
        else -> TextSecondary
    }

    val rsiMiniSeries = remember(chart?.rsi) {
        chart?.rsi.orEmpty().filter { !it.isNaN() }.takeLast(28)
    }
    val macdMiniHist = remember(chart?.macdHist) {
        chart?.macdHist.orEmpty().takeLast(24)
    }
    val macdMiniLine = remember(chart?.macdLine) {
        chart?.macdLine.orEmpty().takeLast(24)
    }
    val macdMiniSig = remember(chart?.macdSignal) {
        chart?.macdSignal.orEmpty().takeLast(24)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("rsi_macd_summary_row"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Left box: RSI value + mini wire line chart from last candles
        Surface(
            color = GraphiteRow,
            border = BorderStroke(0.75.dp, HairlineDivider),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .weight(1f)
                .testTag("rsi_summary_box"),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "RSI (14)",
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = TextSecondary,
                    )
                    Text(
                        text = rsiZoneLabel,
                        style = MonoTinyStyle.copy(fontSize = 7.5.sp, fontWeight = FontWeight.Bold),
                        color = rsiZoneColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(rsiZoneColor.copy(alpha = 0.14f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = formatIndicator(rsiVal, 2),
                            style = MonoPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                            color = rsiColor,
                            maxLines = 1,
                        )
                        Text(
                            text = when (rising) {
                                true -> "▲ Rising"
                                false -> "▼ Falling"
                                null -> "--"
                            },
                            style = MonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                            color = when (rising) {
                                true -> BuyLight
                                false -> SellLight
                                null -> TextMuted
                            },
                            maxLines = 1,
                        )
                    }
                    // Compact live RSI wire-like line chart inside the box
                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ObsidianBg.copy(alpha = 0.55f))
                            .padding(horizontal = 3.dp, vertical = 3.dp)
                            .testTag("rsi_mini_line_chart"),
                    ) {
                        val w = size.width
                        val h = size.height
                        fun yFor(v: Double): Float = (h - (v.coerceIn(0.0, 100.0) / 100.0).toFloat() * h)
                        val dash = PathEffect.dashPathEffect(floatArrayOf(4f, 3f), 0f)
                        drawLine(SellMid.copy(alpha = 0.55f), Offset(0f, yFor(70.0)), Offset(w, yFor(70.0)), 1f, pathEffect = dash)
                        drawLine(BuyMid.copy(alpha = 0.55f), Offset(0f, yFor(30.0)), Offset(w, yFor(30.0)), 1f, pathEffect = dash)
                        if (rsiMiniSeries.size >= 2) {
                            val step = w / max(rsiMiniSeries.size - 1, 1)
                            val path = Path()
                            rsiMiniSeries.forEachIndexed { i, v ->
                                val x = i * step
                                val y = yFor(v)
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = rsiColor,
                                style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                            val lastX = (rsiMiniSeries.size - 1) * step
                            val lastY = yFor(rsiMiniSeries.last())
                            drawCircle(color = rsiColor.copy(alpha = 0.35f), radius = 4.5f, center = Offset(lastX, lastY))
                            drawCircle(color = rsiColor, radius = 2.3f, center = Offset(lastX, lastY))
                        } else if (rsiVal != null) {
                            val y = yFor(rsiVal)
                            drawLine(rsiColor.copy(alpha = 0.6f), Offset(0f, y), Offset(w, y), 1.5f)
                            drawCircle(color = rsiColor, radius = 2.5f, center = Offset(w, y))
                        }
                    }
                }
            }
        }

        // Right box: MACD value + mini MACD line, signal line, and histogram from last candles
        Surface(
            color = GraphiteRow,
            border = BorderStroke(0.75.dp, HairlineDivider),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .weight(1f)
                .testTag("macd_summary_box"),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "MACD",
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = TextSecondary,
                    )
                    Text(
                        text = macdBadgeLabel,
                        style = MonoTinyStyle.copy(fontSize = 7.5.sp, fontWeight = FontWeight.Bold),
                        color = macdBadgeColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(macdBadgeColor.copy(alpha = 0.14f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = formatIndicator(lastHist ?: lastMacd, 4),
                            style = MonoPriceStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            color = macdColor,
                            maxLines = 1,
                        )
                        Text(
                            text = if (lastSig != null) "S ${formatIndicator(lastSig, 3)}" else "--",
                            style = MonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.SemiBold),
                            color = TextMuted,
                            maxLines = 1,
                        )
                    }
                    // Compact live MACD line + signal line + histogram inside the box
                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ObsidianBg.copy(alpha = 0.55f))
                            .padding(horizontal = 3.dp, vertical = 3.dp)
                            .testTag("macd_mini_chart"),
                    ) {
                        val w = size.width
                        val h = size.height
                        var maxAbs = 0.0
                        macdMiniHist.forEach { if (!it.isNaN()) maxAbs = max(maxAbs, abs(it)) }
                        macdMiniLine.forEach { if (!it.isNaN()) maxAbs = max(maxAbs, abs(it)) }
                        macdMiniSig.forEach { if (!it.isNaN()) maxAbs = max(maxAbs, abs(it)) }
                        if (maxAbs < 1e-8) maxAbs = 1.0
                        maxAbs *= 1.18

                        val zeroY = h / 2f
                        fun yFor(v: Double): Float = (zeroY - (v / maxAbs).toFloat() * (h / 2f)).coerceIn(0f, h)

                        drawLine(TextMuted.copy(alpha = 0.4f), Offset(0f, zeroY), Offset(w, zeroY), 0.9f)

                        val count = max(max(macdMiniHist.size, macdMiniLine.size), 1)
                        val step = w / count
                        val barW = (step * 0.56f).coerceIn(1.2f, 5f)
                        macdMiniHist.forEachIndexed { i, v ->
                            if (!v.isNaN()) {
                                val cx = i * step + step * 0.5f
                                val vy = yFor(v)
                                val top = min(zeroY, vy)
                                val barH = max(abs(vy - zeroY), 1f)
                                drawRect(
                                    color = if (v >= 0.0) BuyMid.copy(alpha = 0.72f) else SellMid.copy(alpha = 0.72f),
                                    topLeft = Offset(cx - barW / 2f, top),
                                    size = Size(barW, barH),
                                )
                            }
                        }
                        if (macdMiniLine.isNotEmpty()) {
                            drawLineSeries(macdMiniLine, Ema9Color, step, ::yFor, strokeWidth = 1.35f)
                        }
                        if (macdMiniSig.isNotEmpty()) {
                            drawLineSeries(macdMiniSig, MacdSignalColor, step, ::yFor, strokeWidth = 1.2f)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact side-by-side RSI (left) & MACD (right) card matching the reference layout.
 */
@Composable
fun RsiMacdCombinedCard(
    snapshot: MarketSnapshot,
    modifier: Modifier = Modifier,
) {
    val chart = snapshot.chartData
    val rsiVal = snapshot.rsi
    val rising = snapshot.rsiRising
    val hist = chart?.macdHist.orEmpty()
    val lastSig = chart?.macdSignal?.lastOrNull { !it.isNaN() }
    val lastHist = snapshot.macdHistogram
    val macdUp = snapshot.macdTurningUp

    val rsiZoneLabel = when {
        rsiVal == null -> "--"
        rsiVal > 70.0 -> "OVERBOUGHT"
        rsiVal < 30.0 -> "OVERSOLD"
        else -> "NEUTRAL"
    }
    val rsiZoneColor = when {
        rsiVal == null -> TextMuted
        rsiVal > 70.0 -> SellLight
        rsiVal < 30.0 -> BuyLight
        else -> GoldAccent
    }
    val rsiFrac = ((rsiVal ?: 50.0) / 100.0).toFloat().coerceIn(0f, 1f)

    Surface(
        color = GraphiteRow,
        border = BorderStroke(0.75.dp, HairlineDivider),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("rsi_macd_combined_card"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Card header: RSI / MACD + timeframe chip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianBg.copy(alpha = 0.45f))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "RSI / MACD",
                    style = MonoTinyStyle.copy(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                    ),
                    color = TextSecondary,
                )
                Text(
                    text = snapshot.timeframe.label,
                    style = MonoTinyStyle.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = InfoCyan,
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(InfoCyan.copy(alpha = 0.14f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // LEFT: Compact RSI (14) gauge
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "RSI (14)",
                        style = MonoTinyStyle.copy(fontSize = 9.sp),
                        color = TextMuted,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = formatIndicator(rsiVal, 1),
                            style = MonoPriceStyle.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            ),
                        )
                        Text(
                            text = rsiZoneLabel,
                            style = MonoTinyStyle.copy(
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = rsiZoneColor,
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(rsiZoneColor.copy(alpha = 0.16f))
                                .padding(horizontal = 4.dp, vertical = 1.5.dp),
                        )
                    }
                    // Gradient RSI bar with indicator dot (0..100)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp),
                    ) {
                        val barH = 4.dp.toPx()
                        val cy = size.height / 2f
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(BuyMid, GoldAccent, SellMid),
                            ),
                            topLeft = Offset(0f, cy - barH / 2f),
                            size = Size(size.width, barH),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(barH, barH),
                        )
                        // Marker dot
                        val mx = (rsiFrac * size.width).coerceIn(4.dp.toPx(), size.width - 4.dp.toPx())
                        drawCircle(color = rsiZoneColor, radius = 4.dp.toPx(), center = Offset(mx, cy))
                        drawCircle(color = Color.White, radius = 1.5.dp.toPx(), center = Offset(mx, cy))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        listOf("0", "30", "50", "70", "100").forEach { lbl ->
                            Text(
                                text = lbl,
                                style = MonoTinyStyle.copy(fontSize = 7.5.sp),
                                color = TextMuted,
                            )
                        }
                    }
                    Text(
                        text = when (rising) {
                            true -> "↑ Rising"
                            false -> "↓ Not rising"
                            null -> "--"
                        },
                        style = MonoTinyStyle.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = when (rising) {
                            true -> BuyLight
                            false -> WaitLight
                            null -> TextMuted
                        },
                    )
                }

                // Vertical center divider
                Box(
                    modifier = Modifier
                        .width(0.75.dp)
                        .height(82.dp)
                        .background(HairlineDivider),
                )

                // RIGHT: Compact MACD Hist + mini histogram bars
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "MACD Hist",
                        style = MonoTinyStyle.copy(fontSize = 9.sp),
                        color = TextMuted,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val histColor = when {
                                lastHist == null -> TextMuted
                                lastHist >= 0.0 -> BuyLight
                                else -> SellLight
                            }
                            Text(
                                text = formatIndicator(lastHist, 5),
                                style = MonoPriceStyle.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = histColor,
                                ),
                                maxLines = 1,
                            )
                            Text(
                                text = when (macdUp) {
                                    true -> "UP / RISING"
                                    false -> "DOWN / FLAT"
                                    null -> "--"
                                },
                                style = MonoTinyStyle.copy(
                                    fontSize = 7.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = if (macdUp == true) BuyLight else if (macdUp == false) SellLight else TextMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(
                                        (if (macdUp == true) BuyMid else SellMid).copy(alpha = 0.16f),
                                    )
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                maxLines = 1,
                            )
                        }
                        // Mini histogram bar chart beside value matching reference photo
                        Canvas(
                            modifier = Modifier
                                .width(58.dp)
                                .height(30.dp),
                        ) {
                            val recent = hist.filter { !it.isNaN() }.takeLast(20)
                            if (recent.isNotEmpty()) {
                                var maxAbs = 0.0
                                recent.forEach { maxAbs = max(maxAbs, abs(it)) }
                                if (maxAbs < 1e-8) maxAbs = 1.0
                                val zeroY = size.height / 2f
                                val step = size.width / max(recent.size, 1)
                                val bw = (step * 0.65f).coerceIn(1.2f, 4f)
                                drawLine(
                                    color = TextMuted.copy(alpha = 0.4f),
                                    start = Offset(0f, zeroY),
                                    end = Offset(size.width, zeroY),
                                    strokeWidth = 0.8f,
                                )
                                recent.forEachIndexed { idx, v ->
                                    val cx = idx * step + step / 2f
                                    val bh = (abs(v) / maxAbs).toFloat() * (size.height / 2f)
                                    val top = if (v >= 0.0) zeroY - bh else zeroY
                                    drawRect(
                                        color = if (v >= 0.0) BuyMid else SellMid,
                                        topLeft = Offset(cx - bw / 2f, top),
                                        size = Size(bw, max(bh, 1.2f)),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Signal: ${formatIndicator(lastSig, 2)}",
                        style = MonoTinyStyle.copy(fontSize = 8.5.sp),
                        color = MacdSignalColor,
                        maxLines = 1,
                    )
                    Text(
                        text = "Turning: ${when (macdUp) { true -> "Up"; false -> "Down"; null -> "--" }}",
                        style = MonoTinyStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                        color = when (macdUp) {
                            true -> BuyLight
                            false -> SellLight
                            null -> TextMuted
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawLineSeries(
    values: List<Double>,
    startIdx: Int,
    endIdx: Int,
    color: Color,
    xForIndex: (Int) -> Float,
    yFor: (Double) -> Float,
    strokeWidth: Float,
) {
    if (values.isEmpty() || startIdx >= endIdx) return
    val safeEnd = endIdx.coerceAtMost(values.size)
    val path = Path()
    var started = false
    for (i in startIdx.coerceAtLeast(0) until safeEnd) {
        val v = values[i]
        if (v.isNaN() || v.isInfinite()) {
            started = false
        } else {
            val x = xForIndex(i)
            val y = yFor(v)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun DrawScope.drawLineSeries(
    values: List<Double>,
    color: Color,
    step: Float,
    yFor: (Double) -> Float,
    strokeWidth: Float,
) {
    drawLineSeries(
        values = values,
        startIdx = 0,
        endIdx = values.size,
        color = color,
        xForIndex = { i -> i * step + step * 0.5f },
        yFor = yFor,
        strokeWidth = strokeWidth,
    )
}

@Composable
fun VolumeChartCard(
    snapshot: MarketSnapshot,
    modifier: Modifier = Modifier,
) {
    val candles = snapshot.chartData?.candles.orEmpty()
    val latestCandle = candles.lastOrNull()
    val volCandles = remember(candles) { candles.takeLast(60) }
    val displayVolumes = remember(volCandles) {
        if (volCandles.isEmpty()) {
            emptyList()
        } else if (volCandles.any { it.volume > 0.0 }) {
            volCandles.map { it.volume.coerceAtLeast(0.0) }
        } else {
            // Spot FX/metals feeds omit exchange volume; show real OHLC bar range activity instead
            val ranges = volCandles.map { (abs(it.close - it.open) + (it.high - it.low)).coerceAtLeast(0.0) }
            val avgRange = ranges.filter { it > 0.0 }.average().takeIf { !it.isNaN() && it > 0.0 } ?: 1.0
            ranges.map { ((it / avgRange) * 1_000.0).coerceAtLeast(10.0) }
        }
    }
    val latestVol = displayVolumes.lastOrNull() ?: snapshot.volume?.takeIf { it > 0.0 }
    val avgVol = displayVolumes.filter { it > 0.0 }.average().takeIf { !it.isNaN() && it > 0.0 }
        ?: snapshot.avgVolume?.takeIf { it > 0.0 }
    val latestIsBull = if (latestCandle != null) {
        val cClose = if (snapshot.price > 0.0) snapshot.price else latestCandle.close
        cClose >= latestCandle.open
    } else true
    val latestColor = if (latestVol != null && latestVol > 0.0) {
        if (latestIsBull) BuyLight else SellLight
    } else TextMuted

    Surface(
        color = GraphiteRow,
        border = BorderStroke(0.75.dp, HairlineDivider),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("volume_bar_chart_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "VOLUME",
                        style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                        color = TextMuted,
                    )
                    Text(
                        text = formatVolumeCompact(latestVol),
                        style = MonoCompactStyle.copy(fontWeight = FontWeight.Bold, color = latestColor),
                        modifier = Modifier.testTag("volume_current_value"),
                    )
                }
                Text(
                    text = if (avgVol != null && avgVol > 0.0) "Avg ${formatVolumeCompact(avgVol)}" else "--",
                    style = MonoTinyStyle,
                    color = TextSecondary,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(ChartBg),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    if (displayVolumes.isEmpty()) {
                        // Subtle baseline grid matching RSI/MACD before first candles arrive
                        drawLine(
                            color = Color.White.copy(alpha = 0.16f),
                            start = Offset(0f, h * 0.5f),
                            end = Offset(w, h * 0.5f),
                            strokeWidth = 1f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
                        )
                    } else {
                        val maxV = max(
                            displayVolumes.maxOrNull() ?: 1.0,
                            avgVol ?: 0.0,
                        ).coerceAtLeast(1.0)
                        val step = w / max(displayVolumes.size, 1)
                        val barW = (step * 0.68f).coerceIn(1.5f, 12f)

                        if (avgVol != null && avgVol > 0.0) {
                            val ay = (h - ((avgVol / maxV).toFloat() * h)).coerceIn(0f, h)
                            drawLine(
                                color = Color.White.copy(alpha = 0.25f),
                                start = Offset(0f, ay),
                                end = Offset(w, ay),
                                strokeWidth = 1f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
                            )
                        }

                        volCandles.forEachIndexed { idx, candle ->
                            val v = displayVolumes.getOrElse(idx) { 0.0 }.coerceAtLeast(0.0)
                            if (v > 0.0) {
                                val bh = ((v / maxV).toFloat() * h).coerceAtLeast(2f)
                                val isLast = idx == volCandles.lastIndex
                                val cClose = if (isLast && snapshot.price > 0.0) snapshot.price else candle.close
                                val isBull = cClose >= candle.open
                                val barColor = if (isBull) BuyMid else SellMid
                                val cx = idx * step + step * 0.5f
                                drawRect(
                                    color = barColor,
                                    topLeft = Offset(cx - barW / 2f, h - bh),
                                    size = Size(barW, bh),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatVolumeCompact(volume: Double?): String {
    if (volume == null || volume.isNaN() || volume.isInfinite() || volume <= 0.0) return "--"
    return when {
        volume >= 1_000_000_000.0 -> String.format(java.util.Locale.US, "%.2fB", volume / 1_000_000_000.0)
        volume >= 1_000_000.0 -> String.format(java.util.Locale.US, "%.2fM", volume / 1_000_000.0)
        volume >= 1_000.0 -> String.format(java.util.Locale.US, "%.1fK", volume / 1_000.0)
        volume >= 100.0 -> String.format(java.util.Locale.US, "%.0f", volume)
        else -> String.format(java.util.Locale.US, "%.2f", volume)
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(2.5.dp)
                .background(color),
        )
        Text(
            text = label,
            style = MonoTinyStyle.copy(fontSize = 8.5.sp),
            color = color,
            maxLines = 1,
        )
    }
}
