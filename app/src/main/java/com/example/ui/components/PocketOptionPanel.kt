package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MarketSnapshot
import com.example.data.PoMarketCategory
import com.example.data.SignalFilter
import com.example.data.SignalType
import com.example.data.SymbolCatalog
import com.example.data.Timeframe
import com.example.data.formatPrice
import com.example.data.pocketOptionEntryHint
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningBg
import com.example.ui.theme.BuyBgTint
import com.example.ui.theme.BuyLight
import com.example.ui.theme.BuyMid
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteBar
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.InfoCyan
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
import com.example.ui.theme.WaitBgTint
import com.example.ui.theme.WaitLight

/**
 * Compact Pocket Option scanner dashboard strip shown on HomeScreen:
 * - Live candle expiry countdown (EXP 1m/5m • MM:SS)
 * - Live UP / DOWN / WAIT counts and interactive direction filters
 * - Direct button to open the Pocket Option Markets browser
 */
@Composable
fun PocketOptionScannerStrip(
    timeframe: Timeframe,
    expiryText: String,
    expiryRemainingSec: Long,
    upCount: Int,
    downCount: Int,
    waitCount: Int,
    totalCount: Int,
    selectedFilter: SignalFilter,
    isActive: Boolean,
    isScreenScanning: Boolean = false,
    onSelectFilter: (SignalFilter) -> Unit,
    onOpenPoMarkets: () -> Unit,
    onOpenScreenScanner: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val closingSoon = expiryRemainingSec in 1L..(if (timeframe == Timeframe.M1) 12L else 20L)
    val pulse = rememberInfiniteTransition(label = "po_live_dot")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "po_dot_alpha",
    )

    val timerColor = when {
        closingSoon -> AmberWarning
        isActive -> InfoCyan
        else -> TextMuted
    }

    Surface(
        color = GraphiteBar,
        border = BorderStroke(0.75.dp, HairlineDivider),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .testTag("pocket_option_scanner_strip"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // Top row: full title + live candle expiry countdown
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background((if (isActive) BuyMid else SellMid).copy(alpha = if (isActive) dotAlpha else 0.7f)),
                )
                Text(
                    text = stringResource(R.string.label_po_scanner_title),
                    style = MonoTinyStyle.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.25.sp,
                    ),
                    color = GoldAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // Live candle expiry countdown
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (closingSoon) AmberWarningBg else ObsidianBg)
                        .border(0.6.dp, timerColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("po_expiry_countdown"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = stringResource(R.string.cd_expiry_timer),
                        tint = timerColor,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = "EXP ${timeframe.label} $expiryText",
                        style = MonoTinyStyle.copy(
                            fontSize = 8.4.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = timerColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // Action row: PO Markets browser + Floating Screen Scanner
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .height(30.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(ObsidianBg)
                        .border(0.8.dp, GoldAccent.copy(alpha = 0.75f), RoundedCornerShape(5.dp))
                        .clickable(onClick = onOpenPoMarkets)
                        .padding(horizontal = 8.dp)
                        .testTag("open_po_markets_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ShowChart,
                            contentDescription = stringResource(R.string.cd_open_po_markets),
                            tint = GoldAccent,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(R.string.label_po_markets_btn),
                            style = MonoTinyStyle.copy(
                                fontSize = 8.8.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = GoldAccent,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                val scanAccent = if (isScreenScanning) BuyLight else InfoCyan
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .height(30.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (isScreenScanning) BuyBgTint else ObsidianBg)
                        .border(0.8.dp, scanAccent.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
                        .clickable(onClick = onOpenScreenScanner)
                        .padding(horizontal = 8.dp)
                        .testTag("open_screen_scanner_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Layers,
                            contentDescription = stringResource(R.string.cd_screen_scan),
                            tint = scanAccent,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (isScreenScanning) {
                                stringResource(R.string.label_screen_scan_active)
                            } else {
                                stringResource(R.string.label_screen_scan_btn)
                            },
                            style = MonoTinyStyle.copy(
                                fontSize = 8.8.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = scanAccent,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // Direction filter & live count chips: ALL | UP | DOWN | WAIT
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PoFilterPill(
                    label = "ALL",
                    count = totalCount,
                    selected = selectedFilter == SignalFilter.ALL,
                    accentColor = InfoCyan,
                    bgColor = InfoCyan.copy(alpha = 0.14f),
                    icon = null,
                    tag = "po_filter_all",
                    onClick = { onSelectFilter(SignalFilter.ALL) },
                    modifier = Modifier.weight(1f),
                )
                PoFilterPill(
                    label = "UP",
                    count = upCount,
                    selected = selectedFilter == SignalFilter.UP,
                    accentColor = BuyLight,
                    bgColor = BuyBgTint,
                    icon = Icons.Filled.ArrowUpward,
                    tag = "po_filter_up",
                    onClick = { onSelectFilter(SignalFilter.UP) },
                    modifier = Modifier.weight(1f),
                )
                PoFilterPill(
                    label = "DOWN",
                    count = downCount,
                    selected = selectedFilter == SignalFilter.DOWN,
                    accentColor = SellLight,
                    bgColor = SellBgTint,
                    icon = Icons.Filled.ArrowDownward,
                    tag = "po_filter_down",
                    onClick = { onSelectFilter(SignalFilter.DOWN) },
                    modifier = Modifier.weight(1f),
                )
                PoFilterPill(
                    label = "WAIT",
                    count = waitCount,
                    selected = selectedFilter == SignalFilter.WAIT,
                    accentColor = WaitLight,
                    bgColor = WaitBgTint,
                    icon = Icons.Filled.Remove,
                    tag = "po_filter_wait",
                    onClick = { onSelectFilter(SignalFilter.WAIT) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PoFilterPill(
    label: String,
    count: Int,
    selected: Boolean,
    accentColor: Color,
    bgColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(5.dp)
    val fg = if (selected) accentColor else TextSecondary
    val bg = if (selected) bgColor else ObsidianBg
    val border = if (selected) accentColor.copy(alpha = 0.85f) else HairlineDivider

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(34.dp)
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.1.dp else 0.6.dp, border, shape)
            .clickable(onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (selected) accentColor else accentColor.copy(alpha = 0.72f),
                    modifier = Modifier.size(11.dp),
                )
            }
            Text(
                text = label,
                style = MonoTinyStyle.copy(
                    fontSize = 8.6.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = fg,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = count.toString(),
                style = MonoTinyStyle.copy(
                    fontSize = 8.6.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (selected) TextPrimary else accentColor.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Compact Pocket Option entry & expiry guidance row displayed inside DetailsScreen's Direction card.
 */
@Composable
fun PocketOptionEntryCallout(
    signal: SignalType,
    timeframe: Timeframe,
    expiryText: String,
    expiryRemainingSec: Long,
    hasData: Boolean,
    hasApiKey: Boolean,
    modifier: Modifier = Modifier,
) {
    val closingSoon = expiryRemainingSec in 1L..(if (timeframe == Timeframe.M1) 12L else 20L)
    val effectiveSignal = if (hasApiKey && hasData) signal else SignalType.WAIT
    val accent = when (effectiveSignal) {
        SignalType.BUY -> BuyLight
        SignalType.SELL -> SellLight
        SignalType.WAIT -> WaitLight
    }
    val bg = when (effectiveSignal) {
        SignalType.BUY -> BuyBgTint
        SignalType.SELL -> SellBgTint
        SignalType.WAIT -> WaitBgTint
    }
    val hint = when {
        !hasApiKey -> "Add API key to scan live Pocket Option signals"
        !hasData -> "Tap SCAN to load live direction"
        else -> pocketOptionEntryHint(effectiveSignal, expiryRemainingSec, timeframe)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.75.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("po_detail_entry_callout"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = "PO",
                style = MonoTinyStyle.copy(
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = ObsidianBg,
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(accent)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
            Text(
                text = hint,
                style = MonoTinyStyle.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Schedule,
                contentDescription = stringResource(R.string.cd_expiry_timer),
                tint = if (closingSoon) AmberWarning else TextPrimary,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = expiryText,
                style = MonoCompactStyle.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = if (closingSoon) AmberWarning else TextPrimary,
                maxLines = 1,
            )
        }
    }
}

/**
 * Direct Pocket Option live markets browser sheet (Forex, Crypto, Metals, Indices, Stocks).
 * Uses only real live feeds (no synthetic OTC data).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketOptionMarketsSheet(
    activeSymbols: Set<String>,
    snapshots: Map<String, MarketSnapshot>,
    hasApiKey: Boolean,
    onAddPair: (String) -> Unit,
    onOpenPair: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCategory by remember { mutableStateOf(PoMarketCategory.ALL) }
    val pairs = remember(selectedCategory) {
        SymbolCatalog.poPairsByCategory(selectedCategory)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = GraphiteBar,
        contentColor = TextPrimary,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .padding(bottom = 12.dp)
                .testTag("po_markets_sheet"),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.ShowChart,
                    contentDescription = null,
                    tint = GoldAccent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.label_po_markets_title),
                        style = MonoPriceStyle.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = GoldAccent,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.label_po_markets_subtitle),
                        style = MonoTinyStyle.copy(fontSize = 8.5.sp),
                        color = TextSecondary,
                        maxLines = 2,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_po_markets_sheet"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_close_po_markets),
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Category filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PoMarketCategory.entries.forEach { cat ->
                    val isSelected = cat == selectedCategory
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (isSelected) GoldAccent else GraphiteElevated)
                            .border(
                                width = 0.75.dp,
                                color = if (isSelected) GoldAccent else HairlineDivider,
                                shape = RoundedCornerShape(5.dp),
                            )
                            .clickable { selectedCategory = cat }
                            .padding(horizontal = 10.dp)
                            .testTag("po_cat_${cat.label.lowercase()}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = cat.label,
                            style = MonoTinyStyle.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = if (isSelected) ObsidianBg else TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.75.dp, color = HairlineDivider)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                itemsIndexed(
                    items = pairs,
                    key = { _, item -> item.symbol },
                ) { idx, item ->
                    val isAdded = item.symbol in activeSymbols
                    val snap = snapshots[item.symbol]
                    val cat = SymbolCatalog.poCategoryFor(item.symbol)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .background(if (idx % 2 == 0) GraphiteRow else ObsidianBg)
                            .clickable {
                                onOpenPair(item.symbol)
                                onDismiss()
                            }
                            .padding(start = 14.dp, end = 6.dp)
                            .testTag("po_market_item_${item.symbol}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = item.symbol,
                                    style = MonoPriceStyle.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (item.symbol == SymbolCatalog.PINNED_GOLD) GoldAccent else TextPrimary,
                                    ),
                                )
                                Text(
                                    text = cat.label,
                                    style = MonoTinyStyle.copy(
                                        fontSize = 7.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = InfoCyan,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(InfoCyan.copy(alpha = 0.14f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                            Text(
                                text = item.displayName,
                                style = TextStyle(
                                    fontFamily = SpaceGroteskFontFamily,
                                    fontSize = 10.5.sp,
                                    color = TextSecondary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (hasApiKey && snap?.hasData == true) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                modifier = Modifier.padding(end = 6.dp),
                            ) {
                                Text(
                                    text = formatPrice(snap.price, item.symbol),
                                    style = MonoTinyStyle.copy(
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = TextPrimary,
                                )
                                SignalBadge(
                                    signal = snap.signal,
                                    score = snap.score,
                                    large = false,
                                )
                            }
                        }
                        if (isAdded) {
                            IconButton(
                                onClick = {
                                    onOpenPair(item.symbol)
                                    onDismiss()
                                },
                                modifier = Modifier.testTag("po_market_added_${item.symbol}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "In scanner",
                                    tint = GoldAccent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { onAddPair(item.symbol) },
                                modifier = Modifier.testTag("po_market_add_${item.symbol}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = stringResource(R.string.cd_add_pair),
                                    tint = BuyLight,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (idx < pairs.lastIndex) {
                        HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)
                    }
                }
            }
        }
    }
}
