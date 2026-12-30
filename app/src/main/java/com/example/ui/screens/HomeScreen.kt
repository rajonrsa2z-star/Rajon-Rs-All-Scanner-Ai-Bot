package com.example.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MarketSnapshot
import com.example.data.ScannerUiState
import com.example.data.SignalFilter
import com.example.data.SignalType
import com.example.data.SymbolCatalog
import com.example.data.Timeframe
import com.example.data.TrendDirection
import com.example.data.formatIndicator
import com.example.data.formatPrice
import com.example.data.formatShortTime
import com.example.scanner.ScreenScannerState
import com.example.ui.components.GradientStrengthBar
import com.example.ui.components.MicroStatChip
import com.example.ui.components.PocketOptionMarketsSheet
import com.example.ui.components.PocketOptionScannerStrip
import com.example.ui.components.ScreenScannerLiveBanner
import com.example.ui.components.ScreenScannerSetupSheet
import com.example.ui.components.SignalBadge
import com.example.ui.components.TimeframeSelectorBar
import com.example.ui.components.openNotificationPanel
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningBg
import com.example.ui.theme.BuyBgTint
import com.example.ui.theme.BuyLight
import com.example.ui.theme.BuyMid
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteBar
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteGoldRow
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.GraphiteRowAlt
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.HairlineGold
import com.example.ui.theme.InfoCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MonoCompactStyle
import com.example.ui.theme.MonoPriceStyle
import com.example.ui.theme.MonoTinyStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SellBgTint
import com.example.ui.theme.SellLight
import com.example.ui.theme.SellMid
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WaitLight
import java.util.Locale

@Composable
fun HomeScreen(
    state: ScannerUiState,
    onSearchQueryChange: (String) -> Unit,
    onToggleBot: (Boolean) -> Unit,
    onAddPair: (String) -> Unit,
    onRemovePair: (String) -> Unit,
    onSelectTimeframe: (Timeframe) -> Unit,
    onSelectFilter: (SignalFilter) -> Unit = {},
    onRowClick: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onRefreshAll: () -> Unit,
    screenScannerState: ScreenScannerState = ScreenScannerState(),
    hasOverlayPermission: Boolean = false,
    onRequestOverlayPermission: () -> Unit = {},
    onStartScreenScan: () -> Unit = {},
    onStopScreenScan: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showPoMarketsSheet by remember { mutableStateOf(false) }
    var showScreenScannerSheet by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg),
    ) {
        // Existing Scan ON/OFF Switch Bar (kept intact and separate from Board ON/OFF switch)
        BotControlStrip(
            boardEnabled = state.boardEnabled,
            botEnabled = state.botEnabled,
            onToggle = onToggleBot,
        )

        val searchMatches = remember(state.searchQuery, state.orderedSymbols) {
            val q = state.searchQuery.trim()
            if (q.isEmpty()) {
                emptyList()
            } else {
                val catalogHits = SymbolCatalog.search(q)
                val qNorm = SymbolCatalog.normalize(q)
                val seen = catalogHits.map { it.symbol }.toHashSet()
                val extraWatchlist = state.orderedSymbols
                    .filter { sym ->
                        sym !in seen && qNorm.isNotEmpty() && sym.contains(qNorm, ignoreCase = true)
                    }
                    .map { sym -> com.example.data.PairCatalogItem(sym, "Active Market", sym.lowercase()) }
                catalogHits + extraWatchlist
            }
        }

        // Compact search bar for GOLD / EUR / BTC / OIL watchlist management
        CompactSearchBox(
            query = state.searchQuery,
            onQueryChange = onSearchQueryChange,
            onClear = { onSearchQueryChange("") },
            onSearchSubmit = {
                val first = searchMatches.firstOrNull()
                if (first != null) {
                    onRowClick(first.symbol)
                } else {
                    val customSym = SymbolCatalog.normalize(state.searchQuery)
                    if (customSym.length in 3..10) {
                        if (state.orderedSymbols.contains(customSym)) {
                            onRowClick(customSym)
                        } else {
                            onAddPair(customSym)
                            onSearchQueryChange("")
                        }
                    }
                }
            },
        )

        // Matching search results panel (shows immediately when typing)
        if (state.searchQuery.isNotBlank()) {
            val activeSymbols = state.orderedSymbols.toSet()
            Surface(
                color = GraphiteElevated,
                border = BorderStroke(1.dp, HairlineDivider),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .testTag("search_results_panel"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (searchMatches.isEmpty()) {
                        val customSym = SymbolCatalog.normalize(state.searchQuery)
                        if (customSym.length in 3..10) {
                            val alreadyInMarket = activeSymbols.contains(customSym)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .then(
                                        if (alreadyInMarket) {
                                            Modifier.clickable { onRowClick(customSym) }
                                        } else {
                                            Modifier.clickable {
                                                onAddPair(customSym)
                                                onSearchQueryChange("")
                                            }
                                        }
                                    )
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (alreadyInMarket) "$customSym — Already in market" else "Add custom pair: $customSym",
                                    style = MonoCompactStyle.copy(fontSize = 11.sp),
                                    color = if (alreadyInMarket) AmberWarning else GoldAccent,
                                )
                                if (alreadyInMarket) {
                                    Text(
                                        text = "Already Added",
                                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                        color = GoldAccent,
                                        modifier = Modifier.testTag("already_added_$customSym"),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = stringResource(R.string.cd_add_pair),
                                        tint = GoldAccent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "No matching pairs for \"${state.searchQuery.trim()}\"",
                                style = MonoCompactStyle,
                                color = TextMuted,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    } else {
                        searchMatches.forEachIndexed { idx, item ->
                            val isAdded = activeSymbols.contains(item.symbol)
                            val isPinned = item.symbol in SymbolCatalog.PINNED_TOP
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clickable { onRowClick(item.symbol) }
                                    .padding(start = 10.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = item.symbol,
                                    style = MonoPriceStyle.copy(
                                        fontSize = 11.sp,
                                        color = if (item.symbol == SymbolCatalog.PINNED_GOLD) GoldAccent else TextPrimary,
                                    ),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = item.displayName,
                                    style = TextStyle(
                                        fontFamily = SpaceGroteskFontFamily,
                                        fontSize = 11.sp,
                                        color = TextSecondary,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isPinned) {
                                    Text(
                                        text = "Already Added",
                                        style = MonoTinyStyle.copy(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = GoldAccent,
                                        ),
                                        modifier = Modifier
                                            .padding(end = 10.dp)
                                            .testTag("already_added_${item.symbol}"),
                                    )
                                } else if (isAdded) {
                                    Text(
                                        text = "Already Added",
                                        style = MonoTinyStyle.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = GoldAccent,
                                        ),
                                        modifier = Modifier.testTag("already_added_${item.symbol}"),
                                    )
                                    IconButton(
                                        onClick = { onRemovePair(item.symbol) },
                                        modifier = Modifier.testTag("remove_pair_${item.symbol}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = stringResource(R.string.cd_remove_pair),
                                            tint = SellLight,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = { onAddPair(item.symbol) },
                                        modifier = Modifier.testTag("add_pair_${item.symbol}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Add,
                                            contentDescription = stringResource(R.string.cd_add_pair),
                                            tint = BuyLight,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                            if (idx < searchMatches.lastIndex) {
                                HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
        }

        // Timeframe buttons: 1m, 5m, 15m, 1h, 4h, 1d (default 5m)
        TimeframeSelectorBar(
            selected = state.selectedTimeframe,
            onSelect = onSelectTimeframe,
            testTagPrefix = "main_tf",
        )

        val isAnyScanning = state.isScanningAll ||
            state.snapshots.values.any { it.isScanning }
        val activeRun = state.boardEnabled && state.botEnabled
        val winCount = state.signalHistory.count { it.outcome == com.example.data.SignalOutcome.WIN }
        val lossCount = state.signalHistory.count { it.outcome == com.example.data.SignalOutcome.LOSS }

        val context = LocalContext.current

        val htfDisplay = timeframeRangeTarget(state.selectedTimeframe)

        // Ultra-compact status strip with balanced spacing around Total Signal History and AUTO SCAN
        // Swiping down from this top area also opens the Android notification panel
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(GraphiteBar)
                .border(0.5.dp, HairlineDivider)
                .pointerInput(Unit) {
                    detectVerticalDragGestures { _, dragAmount ->
                        if (dragAmount > 12f) {
                            openNotificationPanel(context)
                        }
                    }
                }
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = GoldAccent, fontWeight = FontWeight.Bold)) {
                        append("TF ${state.selectedTimeframe.label} to $htfDisplay")
                    }
                    withStyle(SpanStyle(color = TextSecondary, fontWeight = FontWeight.Normal)) {
                        append("\nGold and DXY Pairs")
                    }
                },
                style = TextStyle(
                    fontFamily = SpaceGroteskFontFamily,
                    fontSize = 8.4.sp,
                    lineHeight = 10.5.sp,
                ),
                maxLines = 2,
                softWrap = false,
                modifier = Modifier
                    .padding(vertical = 3.dp)
                    .testTag("home_top_status_line"),
            )
            Spacer(modifier = Modifier.weight(0.55f))
            // Full zoomed Total Signal History box to the left of AUTO SCAN (never truncated)
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clickable(onClick = onOpenHistory)
                    .padding(horizontal = 2.dp)
                    .testTag("home_history_button"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = ObsidianBg,
                    border = BorderStroke(1.dp, GoldAccent.copy(alpha = 0.65f)),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = "Total Signal History",
                            tint = GoldAccent,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (winCount + lossCount > 0) "Total Signal History $winCount/$lossCount" else "Total Signal History",
                            style = TextStyle(
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.1.sp,
                            ),
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.weight(0.55f))
            // 4-sided rounded rectangular AUTO SCAN 18s..1s box with thin glowing line tracing the exact border clockwise
            val autoStatusColor = when {
                state.isRateLimited -> AmberWarning
                activeRun -> GoldAccent
                else -> TextMuted
            }
            val glowActive = activeRun
            val infiniteGlow = rememberInfiniteTransition(label = "auto_scan_border_glow")
            val perimeterProgress by infiniteGlow.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 7_000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "auto_scan_perimeter_progress",
            )
            val hueShift by infiniteGlow.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 14_000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "auto_scan_hue_shift",
            )
            val tailColor = Color.hsv((hueShift + 0f) % 360f, 0.95f, 1f)
            val midColor = Color.hsv((hueShift + 75f) % 360f, 0.95f, 1f)
            val headColor = Color.hsv((hueShift + 150f) % 360f, 0.92f, 1f)
            val borderPath = remember { Path() }
            val segPath = remember { Path() }
            val pathMeasure = remember { PathMeasure() }
            val boxCorner = 6.dp
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clickable(onClick = onRefreshAll)
                    .testTag("auto_scan_countdown_box"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(boxCorner))
                        .background(ObsidianBg)
                        .drawWithContent {
                            drawContent()
                            val cornerPx = boxCorner.toPx()
                            val inset = 0.65.dp.toPx()
                            // Base thin 4-corner rounded border
                            drawRoundRect(
                                color = HairlineDivider,
                                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                                size = androidx.compose.ui.geometry.Size(
                                    (size.width - inset * 2f).coerceAtLeast(0f),
                                    (size.height - inset * 2f).coerceAtLeast(0f),
                                ),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                style = Stroke(width = 0.9.dp.toPx()),
                            )
                            if (glowActive) {
                                borderPath.reset()
                                borderPath.addRoundRect(
                                    RoundRect(
                                        left = inset,
                                        top = inset,
                                        right = (size.width - inset).coerceAtLeast(inset),
                                        bottom = (size.height - inset).coerceAtLeast(inset),
                                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                                    ),
                                    direction = Path.Direction.Clockwise,
                                )
                                pathMeasure.setPath(borderPath, forceClosed = true)
                                val totalLen = pathMeasure.length
                                if (totalLen > 0f) {
                                    val head = perimeterProgress * totalLen
                                    fun drawTraceSegment(fracLen: Float, color: Color, coreDp: Float, glowDp: Float, glowAlpha: Float) {
                                        segPath.reset()
                                        val span = totalLen * fracLen
                                        val rawStart = head - span
                                        val start = ((rawStart % totalLen) + totalLen) % totalLen
                                        val end = start + span
                                        if (end <= totalLen) {
                                            pathMeasure.getSegment(start, end, segPath, startWithMoveTo = true)
                                        } else {
                                            pathMeasure.getSegment(start, totalLen, segPath, startWithMoveTo = true)
                                            pathMeasure.getSegment(0f, end - totalLen, segPath, startWithMoveTo = true)
                                        }
                                        drawPath(
                                            path = segPath,
                                            color = color.copy(alpha = glowAlpha),
                                            style = Stroke(width = glowDp.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                        )
                                        drawPath(
                                            path = segPath,
                                            color = color,
                                            style = Stroke(width = coreDp.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                        )
                                    }
                                    // Slow thin clockwise beam tracing right -> bottom -> left -> top -> right
                                    drawTraceSegment(0.36f, tailColor, coreDp = 1.15f, glowDp = 2.8f, glowAlpha = 0.25f)
                                    drawTraceSegment(0.20f, midColor, coreDp = 1.35f, glowDp = 3.0f, glowAlpha = 0.36f)
                                    drawTraceSegment(0.09f, headColor, coreDp = 1.5f, glowDp = 3.2f, glowAlpha = 0.45f)
                                    drawTraceSegment(0.03f, Color.White, coreDp = 1.1f, glowDp = 2.2f, glowAlpha = 0.55f)
                                }
                            }
                        }
                        .padding(horizontal = 7.dp, vertical = 3.5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                    Text(
                        text = "AUTO",
                        style = MonoTinyStyle.copy(
                            fontSize = 7.sp,
                            lineHeight = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.4.sp,
                        ),
                        color = if (glowActive) headColor else TextSecondary,
                        maxLines = 1,
                    )
                    Text(
                        text = "SCAN ${state.autoScanCountdownSec}s",
                        style = MonoTinyStyle.copy(
                            fontSize = 8.2.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                        color = autoStatusColor,
                        maxLines = 1,
                    )
                    }
                }
            }
            Spacer(modifier = Modifier.weight(0.28f))
            // Instant manual SCAN button (yellow)
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clickable(onClick = onRefreshAll)
                    .testTag("home_refresh_button"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = GoldAccent,
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (isAnyScanning) {
                            CircularProgressIndicator(
                                color = ObsidianBg,
                                strokeWidth = 1.6.dp,
                                modifier = Modifier.size(11.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.cd_scan_now),
                                tint = ObsidianBg,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                        Text(
                            text = "SCAN",
                            style = MonoTinyStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold),
                            color = ObsidianBg,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Compact banner when API key is missing or rate limited
        if (!state.hasApiKey) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AmberWarningBg)
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("missing_api_key_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Key,
                    contentDescription = null,
                    tint = AmberWarning,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.label_api_missing_title),
                    style = MonoCompactStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = AmberWarning,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = AmberWarning,
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.label_api_missing_action),
                        style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianBg,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        } else if (!state.apiKeyError.isNullOrBlank() || state.hasInvalidApiKeyOnly) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SellBgTint)
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("invalid_api_key_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = SellLight,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = state.apiKeyError ?: "Invalid API Key",
                    style = MonoCompactStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold),
                    color = SellLight,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = SellLight,
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        text = "FIX KEY",
                        style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianBg,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        } else if (state.isRateLimited) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AmberWarningBg)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("api_limit_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.WarningAmber,
                    contentDescription = null,
                    tint = AmberWarning,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = "API limit, waiting — keeping last data",
                    style = MonoTinyStyle.copy(fontWeight = FontWeight.SemiBold),
                    color = AmberWarning,
                )
            }
        }

        // Pocket Option Scanner Strip: live expiry timer + UP / DOWN / WAIT counts & filter + PO Markets & Screen Scan
        PocketOptionScannerStrip(
            timeframe = state.selectedTimeframe,
            expiryText = state.candleExpiryText,
            expiryRemainingSec = state.candleExpiryRemainingSec,
            upCount = state.upSignalCount,
            downCount = state.downSignalCount,
            waitCount = state.waitSignalCount,
            totalCount = state.orderedSymbols.size,
            selectedFilter = state.signalFilter,
            isActive = state.boardEnabled && state.botEnabled && state.hasApiKey && !state.hasInvalidApiKeyOnly,
            isScreenScanning = screenScannerState.isRunning,
            onSelectFilter = onSelectFilter,
            onOpenPoMarkets = { showPoMarketsSheet = true },
            onOpenScreenScanner = { showScreenScannerSheet = true },
        )

        if (screenScannerState.isRunning) {
            ScreenScannerLiveBanner(
                scannerState = screenScannerState,
                onStop = onStopScreenScan,
                onOpenSheet = { showScreenScannerSheet = true },
            )
        }

        // Pinned XAUUSD (#1 big box) + DXY (#2 fixed) + BTCUSD (#3 fixed) + remaining markets sorted by strongest signal from #4
        run {
            val ordered = state.orderedSymbols
            val goldSymbol = SymbolCatalog.PINNED_GOLD
            val showGold = state.matchesFilter(goldSymbol)
            val otherSymbols = ordered.drop(1).filter { state.matchesFilter(it) }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val whatsappClearance = 66.dp // 52dp button + 10dp bottom margin + 4dp breathing gap
                val pinnedHeight = 84.dp
                val compactHeight = 58.dp

                LazyColumn(
                    userScrollEnabled = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("scanner_list"),
                    contentPadding = PaddingValues(bottom = whatsappClearance),
                ) {
                    val currentMillis = System.currentTimeMillis()
                    if (showGold) {
                        item(key = "pinned_$goldSymbol") {
                            val snap = state.snapshots[goldSymbol] ?: MarketSnapshot(
                                symbol = goldSymbol,
                                timeframe = state.selectedTimeframe,
                                reason = if (!state.boardEnabled) "Board OFF" else if (!state.botEnabled) "Bot OFF" else "Waiting for scan",
                            )
                            CompactSignalRow(
                                snapshot = snap,
                                isPinnedMetal = true,
                                index = 0,
                                rankNumber = 1,
                                nowMillis = currentMillis,
                                cardHeight = pinnedHeight,
                                signalOff = !state.hasApiKey,
                                onClick = { onRowClick(goldSymbol) },
                            )
                        }
                    }

                    // Section header: Markets (DXY fixed at position 2, then markets sorted by strongest signal from position 3)
                    item(key = "header_watchlist") {
                        val filterTag = if (state.signalFilter == SignalFilter.ALL) "" else " • ${state.signalFilter.label}"
                        SectionStripLabel(
                            text = "${stringResource(R.string.label_watchlist)}$filterTag (${otherSymbols.size})",
                            accentColor = TextMuted,
                        )
                    }

                    if (!showGold && otherSymbols.isEmpty()) {
                        item(key = "empty_filter_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "No ${state.signalFilter.label} signals right now",
                                    style = MonoPriceStyle.copy(fontSize = 13.sp, color = TextPrimary),
                                )
                                Text(
                                    text = if (!state.hasApiKey) {
                                        "Add a Twelve Data API key in Settings to scan live markets."
                                    } else {
                                        "Tap ALL to see every market or run SCAN to refresh."
                                    },
                                    style = MonoTinyStyle,
                                    color = TextSecondary,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = otherSymbols,
                            key = { _, sym -> sym },
                        ) { idx, sym ->
                            val origRank = ordered.indexOf(sym) + 1
                            val snap = state.snapshots[sym] ?: MarketSnapshot(
                                symbol = sym,
                                timeframe = state.selectedTimeframe,
                                reason = if (!state.hasApiKey && sym !in setOf(SymbolCatalog.SECOND_DXY, SymbolCatalog.PINNED_SILVER)) "Add API key in Settings" else if (!state.botEnabled) "Bot OFF" else "Waiting for scan",
                            )
                            CompactSignalRow(
                                snapshot = snap,
                                isPinnedMetal = false,
                                index = idx,
                                rankNumber = origRank.coerceAtLeast(idx + 2),
                                nowMillis = currentMillis,
                                cardHeight = compactHeight,
                                signalOff = !state.hasApiKey,
                                onClick = { onRowClick(sym) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)
                        }
                    }

                    item(key = "footer_disclaimer") {
                        Text(
                            text = stringResource(R.string.label_disclaimer),
                            style = MonoTinyStyle.copy(fontSize = 8.sp),
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }

    if (showPoMarketsSheet) {
        PocketOptionMarketsSheet(
            activeSymbols = state.orderedSymbols.toSet(),
            snapshots = state.snapshots,
            hasApiKey = state.hasApiKey,
            onAddPair = onAddPair,
            onOpenPair = onRowClick,
            onDismiss = { showPoMarketsSheet = false },
        )
    }

    if (showScreenScannerSheet) {
        ScreenScannerSetupSheet(
            hasOverlayPermission = hasOverlayPermission,
            scannerState = screenScannerState,
            onRequestOverlayPermission = onRequestOverlayPermission,
            onStartScan = onStartScreenScan,
            onStopScan = onStopScreenScan,
            onDismiss = { showScreenScannerSheet = false },
        )
    }
}

@Composable
private fun BotControlStrip(
    boardEnabled: Boolean,
    botEnabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val bg = if (botEnabled && boardEnabled) BuyBgTint else SellBgTint
    val accent = if (botEnabled && boardEnabled) BuyLight else SellLight
    val border = if (botEnabled && boardEnabled) BuyMid.copy(alpha = 0.6f) else SellMid.copy(alpha = 0.6f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.75.dp, border, RoundedCornerShape(5.dp))
            .padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.PowerSettingsNew,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (botEnabled) stringResource(R.string.label_bot_on) else stringResource(R.string.label_bot_off),
                style = MonoPriceStyle.copy(fontSize = 11.sp, color = accent),
                modifier = Modifier.testTag("bot_status_text"),
            )
            Text(
                text = when {
                    !boardEnabled -> "Board is OFF • Switch Board ON in top bar"
                    botEnabled -> "Auto scan active • Live signal mode"
                    else -> "Auto scan stopped • Manual scan OK"
                },
                style = MonoTinyStyle.copy(fontSize = 8.5.sp),
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = botEnabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = BuyMid,
                uncheckedThumbColor = ObsidianBg,
                uncheckedTrackColor = SellMid,
                uncheckedBorderColor = SellMid,
            ),
            modifier = Modifier.testTag("bot_toggle_switch"),
        )
    }
}

@Composable
private fun CompactSearchBox(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSearchSubmit: () -> Unit = {},
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .height(42.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(GraphiteRow)
            .border(0.75.dp, HairlineDivider, RoundedCornerShape(5.dp))
            .clickable {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.5.sp,
                color = TextPrimary,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    onSearchSubmit()
                },
            ),
            cursorBrush = SolidColor(GoldAccent),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_hint),
                            style = MonoCompactStyle.copy(fontSize = 11.5.sp),
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .focusRequester(focusRequester)
                .testTag("pair_search_input"),
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clickable(onClick = onClear)
                    .testTag("clear_search_button"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_clear_search),
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionStripLabel(
    text: String,
    accentColor: androidx.compose.ui.graphics.Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .background(ObsidianBg)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(accentColor),
        )
        Text(
            text = text,
            style = MonoTinyStyle.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
            ),
            color = accentColor,
        )
    }
}

@Composable
private fun CompactSignalRow(
    snapshot: MarketSnapshot,
    isPinnedMetal: Boolean,
    index: Int,
    rankNumber: Int = 0,
    nowMillis: Long = System.currentTimeMillis(),
    cardHeight: Dp = 74.dp,
    signalOff: Boolean = false,
    onClick: () -> Unit,
) {
    val bgColor = when {
        isPinnedMetal -> GraphiteGoldRow
        index % 2 == 0 -> GraphiteRow
        else -> GraphiteRowAlt
    }
    val borderColor = if (isPinnedMetal) HairlineGold else HairlineDivider

    val hasDataEffective = snapshot.hasData && !signalOff

    val rsiColor = when {
        !hasDataEffective || snapshot.rsi == null -> TextMuted
        snapshot.rsi > 70.0 -> SellLight
        snapshot.rsi < 30.0 -> BuyLight
        snapshot.rsi >= 50.0 -> BuyLight
        else -> TextSecondary
    }

    val entryText = if (hasDataEffective) formatPrice(snapshot.entry, snapshot.symbol) else "--"
    val tpText = if (hasDataEffective && snapshot.signal != SignalType.WAIT) formatPrice(snapshot.tp, snapshot.symbol) else "--"
    val slText = if (hasDataEffective && snapshot.signal != SignalType.WAIT) formatPrice(snapshot.sl, snapshot.symbol) else "--"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(cardHeight)
            .background(bgColor)
            .border(width = if (isPinnedMetal) 1.dp else 0.dp, color = if (isPinnedMetal) borderColor else bgColor)
            .clickable(onClick = onClick)
            .testTag("row_${snapshot.symbol}"),
    ) {
        val railColor = when {
            signalOff -> if (isPinnedMetal) GoldAccent else HairlineDivider
            snapshot.signal == SignalType.BUY -> BuyLight
            snapshot.signal == SignalType.SELL -> SellLight
            isPinnedMetal -> GoldAccent
            else -> HairlineDivider
        }
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(railColor),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = if (isPinnedMetal) 10.dp else 8.dp, vertical = if (isPinnedMetal) 5.dp else 3.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Line 1: Rank badge (#2, #3, #4, #5...) + Symbol + TF + HTF + Live Price + Signal Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isPinnedMetal && rankNumber >= 2) {
                    val hasActiveSig = hasDataEffective && (snapshot.signal == SignalType.BUY || snapshot.signal == SignalType.SELL)
                    val isFixedCompact = rankNumber == 2 || rankNumber == 3
                    val rankBg = when {
                        isFixedCompact -> ObsidianBg
                        hasActiveSig && snapshot.signal == SignalType.BUY -> BuyBgTint
                        hasActiveSig && snapshot.signal == SignalType.SELL -> SellBgTint
                        else -> ObsidianBg
                    }
                    val rankFg = when {
                        isFixedCompact -> GoldAccent
                        hasActiveSig && snapshot.signal == SignalType.BUY -> BuyLight
                        hasActiveSig && snapshot.signal == SignalType.SELL -> SellLight
                        else -> TextMuted
                    }
                    val rankBorder = when {
                        isFixedCompact -> GoldAccent.copy(alpha = 0.45f)
                        hasActiveSig && snapshot.signal == SignalType.BUY -> BuyMid.copy(alpha = 0.6f)
                        hasActiveSig && snapshot.signal == SignalType.SELL -> SellMid.copy(alpha = 0.6f)
                        else -> HairlineDivider
                    }
                    Text(
                        text = when {
                            snapshot.symbol == SymbolCatalog.SECOND_DXY || rankNumber == 2 -> "v2"
                            rankNumber == 3 -> "V3"
                            else -> "#$rankNumber"
                        },
                        style = MonoTinyStyle.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = rankFg,
                        ),
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(rankBg)
                            .border(0.75.dp, rankBorder, RoundedCornerShape(3.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                            .testTag("rank_badge_${snapshot.symbol}"),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = snapshot.symbol,
                    style = MonoPriceStyle.copy(
                        fontSize = if (isPinnedMetal) 15.sp else 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isPinnedMetal) GoldAccent else TextPrimary,
                    ),
                    maxLines = 1,
                )
                if (isPinnedMetal) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.PushPin,
                        contentDescription = "Pinned",
                        tint = GoldAccent,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "GOLD",
                        style = MonoTinyStyle.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = ObsidianBg,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(GoldAccent)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                val htfArrow = when (snapshot.htfTrend) {
                    TrendDirection.UP -> "↑"
                    TrendDirection.DOWN -> "↓"
                    TrendDirection.FLAT -> "•"
                }
                val htfColor = when (snapshot.htfTrend) {
                    TrendDirection.UP -> BuyLight
                    TrendDirection.DOWN -> SellLight
                    TrendDirection.FLAT -> TextSecondary
                }
                val cardRangeText = "${snapshot.timeframe.label} to ${timeframeRangeTarget(snapshot.timeframe)}"
                Text(
                    text = "$cardRangeText $htfArrow",
                    style = MonoTinyStyle.copy(
                        fontSize = if (isPinnedMetal) 9.sp else 7.8.sp,
                        fontWeight = FontWeight.Bold,
                        color = htfColor,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(ObsidianBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
                if (snapshot.isScanning) {
                    Spacer(modifier = Modifier.width(4.dp))
                    CircularProgressIndicator(
                        color = GoldAccent,
                        strokeWidth = 1.5.dp,
                        modifier = Modifier.size(10.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (snapshot.hasData) formatPrice(snapshot.price, snapshot.symbol) else "--",
                    style = MonoPriceStyle.copy(
                        fontSize = if (isPinnedMetal) 15.sp else 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    ),
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.width(5.dp))
                SignalBadge(
                    signal = if (signalOff) SignalType.WAIT else snapshot.signal,
                    score = if (hasDataEffective) snapshot.score else null,
                    signalOff = signalOff,
                    large = isPinnedMetal,
                )
            }

            // Line 2: Gradient Strength Bar + RSI + Last Update Time
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GradientStrengthBar(
                    signal = if (signalOff) SignalType.WAIT else snapshot.signal,
                    score = if (signalOff) 0 else snapshot.score,
                    marketTrend = if (signalOff) TrendDirection.FLAT else snapshot.marketTrend,
                    htfTrend = if (signalOff) TrendDirection.FLAT else snapshot.htfTrend,
                    lastClosedCandleBullish = if (signalOff) null else snapshot.lastClosedCandleBullish,
                    hasData = hasDataEffective,
                    barHeight = if (isPinnedMetal) 9.dp else 6.dp,
                    modifier = Modifier.weight(1f),
                )
                MicroStatChip(
                    label = "RSI",
                    value = if (hasDataEffective) formatIndicator(snapshot.rsi, 1) else "--",
                    valueColor = rsiColor,
                    labelSize = if (isPinnedMetal) 9.5.sp else 8.sp,
                    valueSize = if (isPinnedMetal) 10.5.sp else 9.sp,
                )
                Text(
                    text = if (hasDataEffective && snapshot.lastUpdatedMillis > 0L) formatShortTime(snapshot.lastUpdatedMillis) else "--:--",
                    style = MonoTinyStyle.copy(fontSize = if (isPinnedMetal) 9.5.sp else 8.sp),
                    color = TextMuted,
                    maxLines = 1,
                )
            }

            // Line 3: Pocket Option Direction/Expiry + Entry / TP / SL + concise reason
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isPinnedMetal) 8.dp else 5.dp),
            ) {
                if (hasDataEffective && snapshot.signal != SignalType.WAIT) {
                    val actionColor = if (snapshot.signal == SignalType.BUY) BuyLight else SellLight
                    val actionBg = if (snapshot.signal == SignalType.BUY) BuyBgTint else SellBgTint
                    Text(
                        text = "${snapshot.signal.poActionLabel} ${snapshot.timeframe.label}",
                        style = MonoTinyStyle.copy(
                            fontSize = if (isPinnedMetal) 8.5.sp else 7.4.sp,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                        color = actionColor,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(actionBg)
                            .border(0.6.dp, actionColor.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                MicroStatChip(
                    label = "E",
                    value = entryText,
                    valueColor = TextPrimary,
                    labelSize = if (isPinnedMetal) 10.sp else 8.sp,
                    valueSize = if (isPinnedMetal) 11.5.sp else 9.sp,
                )
                MicroStatChip(
                    label = "TP",
                    value = tpText,
                    valueColor = if (hasDataEffective && snapshot.signal != SignalType.WAIT) BuyLight else TextMuted,
                    labelSize = if (isPinnedMetal) 10.sp else 8.sp,
                    valueSize = if (isPinnedMetal) 11.5.sp else 9.sp,
                )
                MicroStatChip(
                    label = "SL",
                    value = slText,
                    valueColor = if (hasDataEffective && snapshot.signal != SignalType.WAIT) SellLight else TextMuted,
                    labelSize = if (isPinnedMetal) 10.sp else 8.sp,
                    valueSize = if (isPinnedMetal) 11.5.sp else 9.sp,
                )
                Spacer(modifier = Modifier.weight(1f))
                val holdRemainingSec = if (hasDataEffective &&
                    (snapshot.signal == SignalType.BUY || snapshot.signal == SignalType.SELL) &&
                    snapshot.holdUntilMillis > nowMillis
                ) {
                    ((snapshot.holdUntilMillis - nowMillis + 999L) / 1000L).coerceIn(1L, 10L)
                } else {
                    0L
                }
                Text(
                    text = when {
                        signalOff -> "Add API key in Settings"
                        snapshot.isRateLimited -> "API limit, waiting"
                        snapshot.statusNote != null && !snapshot.hasData -> snapshot.statusNote
                        holdRemainingSec > 0L -> "Hold ${holdRemainingSec}s • ${snapshot.reason}"
                        else -> snapshot.reason
                    },
                    style = MonoTinyStyle.copy(fontSize = if (isPinnedMetal) 9.5.sp else 8.sp),
                    color = when {
                        signalOff -> TextMuted
                        snapshot.isRateLimited -> AmberWarning
                        snapshot.signal == SignalType.BUY -> BuyLight
                        snapshot.signal == SignalType.SELL -> SellLight
                        snapshot.signal == SignalType.WAIT && snapshot.hasData -> WaitLight
                        else -> TextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun timeframeRangeTarget(tf: Timeframe): String = when (tf) {
    Timeframe.M1 -> "5m"
    Timeframe.M5 -> "15m"
    Timeframe.M15 -> "1h"
    Timeframe.H1 -> "4h"
    Timeframe.H4, Timeframe.D1 -> "1day"
}
