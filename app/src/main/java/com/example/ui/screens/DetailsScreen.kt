package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingFlat
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ApiKeySlotStatus
import com.example.data.CandleAnalysis
import com.example.data.ConditionCheck
import com.example.data.MarketSnapshot
import com.example.data.ScoreBarStyle
import com.example.data.SignalType
import com.example.data.SymbolCatalog
import com.example.data.Timeframe
import com.example.data.TrendDirection
import com.example.data.formatPrice
import com.example.ui.components.LiveCandleChartCard
import com.example.ui.components.MacdChartCard
import com.example.ui.components.PocketOptionBarCanvas
import com.example.ui.components.PocketOptionEntryCallout
import com.example.ui.components.RsiMacdSummaryRow
import com.example.ui.components.RsiWireChartCard
import com.example.ui.components.TimeframeSelectorBar
import com.example.ui.components.VolumeChartCard
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningBg
import com.example.ui.theme.BuyBgTint
import com.example.ui.theme.BuyDeep
import com.example.ui.theme.BuyLight
import com.example.ui.theme.BuyMid
import com.example.ui.theme.BuyMidDeep
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GoldAccentDim
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.InfoCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MonoCompactStyle
import com.example.ui.theme.MonoPriceStyle
import com.example.ui.theme.MonoTinyStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SellBgTint
import com.example.ui.theme.SellDeep
import com.example.ui.theme.SellLight
import com.example.ui.theme.SellMid
import com.example.ui.theme.SellMidDeep
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WaitBgTint
import com.example.ui.theme.WaitLight
import java.util.Locale

@Composable
fun DetailsScreen(
    symbol: String,
    selectedTimeframe: Timeframe,
    snapshot: MarketSnapshot,
    hasApiKey: Boolean = true,
    isAutoScanning: Boolean = false,
    detailAutoScanCountdownSec: Int = 9,
    activeApiKeyIndex: Int = -1,
    validApiKeyCount: Int = 0,
    readyApiKeyCount: Int = 0,
    limitedApiKeyCount: Int = 0,
    apiKeyStatuses: List<ApiKeySlotStatus> = emptyList(),
    lastFailoverFromKeyIndex: Int? = null,
    candleAnalysis1m: CandleAnalysis? = null,
    candleAnalysis5m: CandleAnalysis? = null,
    apiKeyError: String? = null,
    expiryText: String = "--:--",
    expiryRemainingSec: Long = 0L,
    onSelectTimeframe: (Timeframe) -> Unit,
    onScanNow: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val isGold = symbol == SymbolCatalog.PINNED_GOLD

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("details_screen_$symbol"),
    ) {
        // Timeframe buttons directly above live candle chart
        TimeframeSelectorBar(
            selected = selectedTimeframe,
            onSelect = onSelectTimeframe,
            testTagPrefix = "detail_tf",
        )

        val hasDataEffective = snapshot.hasData && hasApiKey
        val rawScore = if (hasDataEffective) snapshot.score.coerceIn(0, 100) else 50
        val split = ScoreBarStyle.computeSplit(
            signal = if (!hasApiKey) SignalType.WAIT else snapshot.signal,
            marketTrend = if (!hasApiKey) TrendDirection.FLAT else snapshot.marketTrend,
            htfTrend = if (!hasApiKey) TrendDirection.FLAT else snapshot.htfTrend,
            score = rawScore,
            lastClosedCandleBullish = if (!hasApiKey) null else snapshot.lastClosedCandleBullish,
            hasData = hasDataEffective,
        )
        val buyPercent = split.buyPercent
        val sellPercent = split.sellPercent
        val sellStyle = ScoreBarStyle.compute(
            signal = SignalType.SELL,
            marketTrend = TrendDirection.DOWN,
            htfTrend = TrendDirection.DOWN,
            score = sellPercent,
            hasData = true,
        )
        val buyStyle = ScoreBarStyle.compute(
            signal = SignalType.BUY,
            marketTrend = TrendDirection.UP,
            htfTrend = TrendDirection.UP,
            score = buyPercent,
            hasData = true,
        )

        var isChartGestureActive by remember { mutableStateOf(false) }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            userScrollEnabled = !isChartGestureActive,
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 76.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // 1. LIVE CANDLE CHART with integrated Candle Analysis, Buyer/Seller %, S/R, Zone Boxes & Breakout
            item(key = "live_candle_chart") {
                LiveCandleChartCard(
                    symbol = symbol,
                    snapshot = snapshot,
                    priceSource = snapshot.priceSource,
                    apiKeyError = apiKeyError,
                    detailAutoScanCountdownSec = detailAutoScanCountdownSec,
                    onScanNow = onScanNow,
                    onChartGestureActive = { isChartGestureActive = it },
                )
            }

            // 2. DIRECTION box (single UP or DOWN + EMA 21, EMA 200, Volatility) docked directly with 3. SCAN button
            item(key = "direction_and_scan") {
                val middleBaseLabel = when (snapshot.signal) {
                    SignalType.BUY -> "UP"
                    SignalType.SELL -> "DOWN"
                    SignalType.WAIT -> "WAIT"
                }
                val middleText = if (snapshot.hasData) "$middleBaseLabel $rawScore%" else middleBaseLabel
                val middleColor = when (snapshot.signal) {
                    SignalType.BUY -> buyStyle?.let { Color(it.labelArgb) } ?: BuyLight
                    SignalType.SELL -> sellStyle?.let { Color(it.labelArgb) } ?: SellLight
                    SignalType.WAIT -> WaitLight
                }
                val priceRef = if (snapshot.hasData && snapshot.price > 0.0) snapshot.price else null
                val ema21Up = snapshot.ema21 != null && priceRef != null && priceRef >= snapshot.ema21
                val ema200Up = snapshot.ema200 != null && priceRef != null && priceRef >= snapshot.ema200
                val volValue = snapshot.distanceFromEma21Atr?.let { kotlin.math.abs(it) }
                    ?: if (snapshot.atr14 != null && priceRef != null && priceRef > 0.0) (snapshot.atr14 / priceRef) * 100.0 else null

                Surface(
                    color = GraphiteRow,
                    border = BorderStroke(1.dp, if (isGold) GoldAccent.copy(alpha = 0.55f) else HairlineDivider),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("direction_box"),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            if (!hasApiKey) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    val middleShape = RoundedCornerShape(7.dp)
                                    Box(
                                        modifier = Modifier
                                            .clip(middleShape)
                                            .background(WaitBgTint)
                                            .border(1.dp, HairlineDivider, middleShape)
                                            .padding(horizontal = 14.dp, vertical = 6.dp)
                                            .testTag("single_direction_badge"),
                                    ) {
                                        Text(
                                            text = "SIGNALS OFF • ADD API KEY",
                                            style = MonoPriceStyle.copy(
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.8.sp,
                                            ),
                                            color = TextMuted,
                                        )
                                    }
                                }
                            } else {
                                // Single row: [ xx% SELL ]   [ WAIT/UP/DOWN xx% ]   [ BUY xx% ]
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                Text(
                                    text = "$sellPercent% DOWN",
                                    style = MonoPriceStyle.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = sellStyle?.let { Color(it.labelArgb) } ?: SellLight,
                                    modifier = Modifier.testTag("direction_sell_text"),
                                )
                                val middleShape = RoundedCornerShape(7.dp)
                                if (snapshot.signal == SignalType.WAIT) {
                                    val waitTransition = rememberInfiniteTransition(label = "wait_badge_anim")
                                    val waitScale by waitTransition.animateFloat(
                                        initialValue = 0.985f,
                                        targetValue = 1.02f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                                            repeatMode = RepeatMode.Reverse,
                                        ),
                                        label = "wait_scale",
                                    )
                                    val waitAlpha by waitTransition.animateFloat(
                                        initialValue = 0.86f,
                                        targetValue = 1.0f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                                            repeatMode = RepeatMode.Reverse,
                                        ),
                                        label = "wait_alpha",
                                    )
                                    val waitJumpY by waitTransition.animateFloat(
                                        initialValue = -1.0f,
                                        targetValue = 1.0f,
                                        animationSpec = infiniteRepeatable(
                                            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                                            repeatMode = RepeatMode.Reverse,
                                        ),
                                        label = "wait_jump_y",
                                    )
                                    val waitGlowColor by waitTransition.animateColor(
                                        initialValue = WaitLight,
                                        targetValue = WaitLight,
                                        animationSpec = infiniteRepeatable(
                                            animation = keyframes {
                                                durationMillis = 1800
                                                WaitLight at 0 using LinearEasing
                                                GoldAccent at 360 using LinearEasing
                                                InfoCyan at 720 using LinearEasing
                                                SellLight at 1080 using LinearEasing
                                                BuyLight at 1440 using LinearEasing
                                                WaitLight at 1800 using LinearEasing
                                            },
                                            repeatMode = RepeatMode.Restart,
                                        ),
                                        label = "wait_glow_color",
                                    )
                                    Box(
                                        modifier = Modifier
                                            .graphicsLayer {
                                                scaleX = waitScale
                                                scaleY = waitScale
                                                translationY = waitJumpY
                                            }
                                            .shadow(
                                                elevation = 14.dp,
                                                shape = middleShape,
                                                ambientColor = waitGlowColor,
                                                spotColor = waitGlowColor,
                                            )
                                            .clip(middleShape)
                                            .background(WaitBgTint.copy(alpha = 0.92f))
                                            .border(1.5.dp, waitGlowColor, middleShape)
                                            .padding(horizontal = 11.dp, vertical = 3.dp)
                                            .testTag("single_direction_badge"),
                                    ) {
                                        Text(
                                            text = middleText,
                                            style = MonoPriceStyle.copy(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 0.8.sp,
                                            ),
                                            color = waitGlowColor.copy(alpha = waitAlpha),
                                            modifier = Modifier.graphicsLayer {
                                                alpha = waitAlpha
                                            },
                                        )
                                    }
                                } else {
                                    val activeDirStyle = if (snapshot.signal == SignalType.BUY) buyStyle else sellStyle
                                    val dirIntensity = activeDirStyle?.intensity ?: 0f
                                    val isDeepGlow = activeDirStyle?.isMaxGlow == true
                                    val middleBg = (activeDirStyle?.let { Color(it.endArgb) }
                                        ?: if (snapshot.signal == SignalType.BUY) BuyDeep else SellDeep)
                                        .copy(alpha = dirIntensity.coerceIn(0.10f, 1.0f))
                                    val middleTextColor = if (rawScore < 35) ObsidianBg else middleColor
                                    val middleShadow = if (dirIntensity < 0.25f) {
                                        0.dp
                                    } else {
                                        ((dirIntensity - 0.25f) / 0.75f * 16f).dp
                                    }
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (middleShadow > 1.dp) {
                                                    Modifier.shadow(
                                                        elevation = middleShadow,
                                                        shape = middleShape,
                                                        ambientColor = middleColor.copy(alpha = dirIntensity),
                                                        spotColor = middleColor.copy(alpha = dirIntensity),
                                                    )
                                                } else Modifier
                                            )
                                            .clip(middleShape)
                                            .background(middleBg)
                                            .border(if (isDeepGlow) 2.dp else 1.dp, middleColor.copy(alpha = 0.10f + dirIntensity * 0.90f), middleShape)
                                            .padding(horizontal = 11.dp, vertical = 3.dp)
                                            .testTag("single_direction_badge"),
                                    ) {
                                        Text(
                                            text = middleText,
                                            style = MonoPriceStyle.copy(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 0.8.sp,
                                            ),
                                            color = middleTextColor,
                                        )
                                    }
                                }
                                Text(
                                    text = "UP $buyPercent%",
                                    style = MonoPriceStyle.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = buyStyle?.let { Color(it.labelArgb) } ?: BuyLight,
                                    modifier = Modifier.testTag("direction_buy_text"),
                                )
                            }
                        }

                        // Pocket Option bar: LEFT Red SELL %, RIGHT Green BUY %, total 100%, smooth animated light -> deep
                        PocketOptionBarCanvas(
                            sellPercent = if (hasApiKey) sellPercent else 0,
                            buyPercent = if (hasApiKey) buyPercent else 0,
                            hasData = hasDataEffective,
                            barHeight = 10.dp,
                            cornerDp = 5.dp,
                            tag = "direction_split_bar",
                            modifier = Modifier.fillMaxWidth(),
                        )

                            // Pocket Option CALL / PUT / WAIT entry callout + live candle expiry countdown
                            PocketOptionEntryCallout(
                                signal = snapshot.signal,
                                timeframe = selectedTimeframe,
                                expiryText = expiryText,
                                expiryRemainingSec = expiryRemainingSec,
                                hasData = snapshot.hasData,
                                hasApiKey = hasApiKey,
                            )

                            // HTF confirmation line
                            Text(
                                text = "HTF ${snapshot.higherTimeframe.label}: ${snapshot.htfTrend.label}",
                                style = MonoTinyStyle.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = when (snapshot.htfTrend) {
                                    TrendDirection.UP -> TextSecondary
                                    TrendDirection.DOWN -> SellLight
                                    TrendDirection.FLAT -> TextMuted
                                },
                            )

                            if (snapshot.isRateLimited || !snapshot.statusNote.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(AmberWarningBg)
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.WarningAmber,
                                        contentDescription = null,
                                        tint = AmberWarning,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = if (snapshot.isRateLimited) "API limit, waiting" else snapshot.statusNote.orEmpty(),
                                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                                        color = AmberWarning,
                                    )
                                }
                            }

                            HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)

                            // EMA 21, EMA 200, and Volatility inside this SAME Direction box
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "EMA 21",
                                        style = MonoTinyStyle.copy(fontSize = 9.sp),
                                        color = TextMuted,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = formatPrice(snapshot.ema21, symbol),
                                            style = MonoCompactStyle.copy(
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = TextPrimary,
                                        )
                                        if (snapshot.ema21 != null && priceRef != null) {
                                            Text(
                                                text = if (ema21Up) "↑" else "↓",
                                                style = MonoTinyStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                                color = if (ema21Up) BuyLight else SellLight,
                                            )
                                        }
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "EMA 200",
                                        style = MonoTinyStyle.copy(fontSize = 9.sp),
                                        color = TextMuted,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = formatPrice(snapshot.ema200, symbol),
                                            style = MonoCompactStyle.copy(
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = TextPrimary,
                                        )
                                        if (snapshot.ema200 != null && priceRef != null) {
                                            Text(
                                                text = if (ema200Up) "↑" else "↓",
                                                style = MonoTinyStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                                color = if (ema200Up) BuyLight else SellLight,
                                            )
                                        }
                                    }
                                }

                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Volatility",
                                        style = MonoTinyStyle.copy(fontSize = 9.sp),
                                        color = TextMuted,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = volValue?.let { String.format(Locale.US, "%.2fx ATR", it) } ?: "--",
                                            style = MonoCompactStyle.copy(
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                            ),
                                            color = TextPrimary,
                                            maxLines = 1,
                                        )
                                        // Tiny 3-segment volatility bar matching photo
                                        Row(horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                                            val level = when {
                                                volValue == null -> 0
                                                volValue >= 1.2 -> 3
                                                volValue >= 0.6 -> 2
                                                else -> 1
                                            }
                                            for (seg in 1..3) {
                                                val segColor = when {
                                                    seg > level -> HairlineDivider
                                                    level == 3 -> BuyLight
                                                    level == 2 -> GoldAccent
                                                    else -> BuyDeep
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .width(4.dp)
                                                        .height(7.dp)
                                                        .clip(RoundedCornerShape(1.dp))
                                                        .background(segColor),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3. SCAN button docked directly below Direction box (same scan system)
                        Button(
                            onClick = onScanNow,
                            shape = RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldAccent,
                                contentColor = ObsidianBg,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("detail_scan_button"),
                        ) {
                            val showSpinner = snapshot.isScanning || isAutoScanning
                            if (showSpinner) {
                                CircularProgressIndicator(
                                    color = ObsidianBg,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .testTag("detail_scan_spinner"),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.label_scanning),
                                    style = MonoPriceStyle.copy(fontSize = 13.sp, color = ObsidianBg),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Radar,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${stringResource(R.string.label_scan_button)} $symbol (${selectedTimeframe.label})",
                                    style = MonoPriceStyle.copy(fontSize = 13.sp, color = ObsidianBg),
                                )
                            }
                        }
                    }
                }
            }

            // 4. SIGNAL LEVELS (ENTRY / TP / SL) card for Signal Only Mode
            item(key = "signal_levels_card") {
                Surface(
                    color = GraphiteRow,
                    border = BorderStroke(0.75.dp, HairlineDivider),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("signal_levels_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val entryVal = snapshot.entry?.takeIf { it > 0.0 }
                        val tpVal = snapshot.tp?.takeIf { it > 0.0 }
                        val slVal = snapshot.sl?.takeIf { it > 0.0 }
                        val riskDist = if (entryVal != null && slVal != null) kotlin.math.abs(entryVal - slVal) else null
                        val rewardDist = if (entryVal != null && tpVal != null) kotlin.math.abs(tpVal - entryVal) else null
                        val rrRatio = if (riskDist != null && rewardDist != null && riskDist > 0.0) rewardDist / riskDist else null
                        val headerBadgeText = when (snapshot.signal) {
                            SignalType.BUY -> "UP (CALL) ${snapshot.score}% • SIGNAL ONLY"
                            SignalType.SELL -> "DOWN (PUT) ${snapshot.score}% • SIGNAL ONLY"
                            SignalType.WAIT -> "SIGNAL ONLY"
                        }
                        val headerBadgeColor = when (snapshot.signal) {
                            SignalType.BUY -> BuyLight
                            SignalType.SELL -> SellLight
                            SignalType.WAIT -> GoldAccent
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "ENTRY / TP / SL",
                                style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                                color = TextMuted,
                            )
                            Text(
                                text = headerBadgeText,
                                style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                                color = headerBadgeColor,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("ENTRY", style = MonoTinyStyle, color = TextMuted)
                                Text(
                                    text = if (snapshot.hasData && entryVal != null) formatPrice(entryVal, symbol) else "--",
                                    style = MonoPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                    color = TextPrimary,
                                    modifier = Modifier.testTag("signal_entry_text"),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("TP", style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold), color = BuyLight)
                                Text(
                                    text = tpVal?.let { formatPrice(it, symbol) } ?: "--",
                                    style = MonoPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                    color = if (tpVal != null) BuyLight else TextMuted,
                                    modifier = Modifier.testTag("signal_tp_text"),
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.End,
                            ) {
                                Text("SL", style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold), color = SellLight)
                                Text(
                                    text = slVal?.let { formatPrice(it, symbol) } ?: "--",
                                    style = MonoPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                    color = if (slVal != null) SellLight else TextMuted,
                                    modifier = Modifier.testTag("signal_sl_text"),
                                )
                            }
                        }
                        if (rrRatio != null && rrRatio.isFinite()) {
                            Text(
                                text = "R:R 1:${String.format(Locale.US, "%.2f", rrRatio)}",
                                style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                                color = GoldAccent,
                                modifier = Modifier.testTag("signal_rr_text"),
                            )
                        }
                    }
                }
            }

            // 5. Small RSI & MACD value boxes right below ENTRY / TP / SL
            item(key = "rsi_macd_summary_row") {
                RsiMacdSummaryRow(snapshot = snapshot)
            }

            // 7. VOLUME bar chart (moved above SIGNAL CONDITIONS)
            item(key = "volume_bar_chart") {
                VolumeChartCard(snapshot = snapshot)
            }

            // 8. SIGNAL CONDITIONS (PASS / FAIL) directly below VOLUME
            item(key = "conditions") {
                Surface(
                    color = GraphiteRow,
                    border = BorderStroke(0.75.dp, HairlineDivider),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "SIGNAL CONDITIONS (PASS / FAIL)",
                            style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                            color = TextMuted,
                        )
                        if (snapshot.conditions.isEmpty()) {
                            Text(
                                text = "Run SCAN to evaluate anti-chase conditions.",
                                style = MonoCompactStyle,
                                color = TextSecondary,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        } else {
                            snapshot.conditions.forEachIndexed { idx, check ->
                                ConditionRow(check = check)
                                if (idx < snapshot.conditions.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)
                                }
                            }
                        }
                    }
                }
            }

            // 9. RSI chart and MACD chart below SIGNAL CONDITIONS
            item(key = "rsi_line_chart") {
                RsiWireChartCard(snapshot = snapshot)
            }

            item(key = "macd_line_chart") {
                MacdChartCard(snapshot = snapshot)
            }
        }
    }
}

@Composable
private fun TrendChip(trend: TrendDirection) {
    val (color, icon) = when (trend) {
        TrendDirection.UP -> BuyLight to Icons.Filled.TrendingUp
        TrendDirection.DOWN -> SellLight to Icons.Filled.TrendingDown
        TrendDirection.FLAT -> TextMuted to Icons.Filled.TrendingFlat
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(ObsidianBg)
            .border(0.5.dp, color.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Icon(imageVector = icon, contentDescription = trend.label, tint = color, modifier = Modifier.size(11.dp))
        Text(text = trend.label, style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold), color = color)
    }
}

@Composable
private fun IndicatorTile(
    label: String,
    value: String,
    sub: String,
    subColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(GraphiteElevated)
            .padding(horizontal = 7.dp, vertical = 5.dp),
    ) {
        Text(text = label, style = MonoTinyStyle.copy(fontSize = 8.5.sp), color = TextMuted, maxLines = 1)
        Text(
            text = value,
            style = MonoPriceStyle.copy(fontSize = 10.5.sp, color = TextPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sub,
            style = MonoTinyStyle.copy(fontSize = 8.5.sp),
            color = subColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConditionRow(check: ConditionCheck) {
    val color = if (check.passed) BuyLight else SellLight
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (check.passed) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
            contentDescription = if (check.passed) "Pass" else "Fail",
            tint = color,
            modifier = Modifier.size(14.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = check.name,
                style = TextStyle(
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                ),
            )
            Text(
                text = check.detail,
                style = MonoTinyStyle,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = if (check.passed) "PASS" else "FAIL",
            style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, color = color),
            modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(if (check.passed) BuyBgTint else SellBgTint)
                .padding(horizontal = 5.dp, vertical = 2.dp),
        )
    }
}
