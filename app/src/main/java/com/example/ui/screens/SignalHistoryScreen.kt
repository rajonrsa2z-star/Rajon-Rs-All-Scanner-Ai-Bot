package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.SignalHistoryItem
import com.example.data.SignalOutcome
import com.example.data.SignalType
import com.example.data.formatClock
import com.example.data.formatPrice
import com.example.ui.components.SignalBadge
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningBg
import com.example.ui.theme.BuyBgTint
import com.example.ui.theme.BuyLight
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.MonoCompactStyle
import com.example.ui.theme.MonoPriceStyle
import com.example.ui.theme.MonoTinyStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SellBgTint
import com.example.ui.theme.SellLight
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SignalHistoryScreen(
    history: List<SignalHistoryItem>,
    onClearHistory: () -> Unit,
    onOpenPair: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val wins = history.count { it.outcome == SignalOutcome.WIN }
    val losses = history.count { it.outcome == SignalOutcome.LOSS }
    val pending = history.count { it.outcome == SignalOutcome.PENDING }
    val resolved = wins + losses
    val winRateText = if (resolved > 0) "${(wins * 100) / resolved}%" else "--"

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("signal_history_screen"),
    ) {
        // Header + summary bar
        Surface(
            color = GraphiteRow,
            border = BorderStroke(0.75.dp, HairlineDivider),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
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
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = null,
                            tint = GoldAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.label_history_title),
                            style = MonoCompactStyle.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp,
                            ),
                            color = GoldAccent,
                        )
                    }
                    if (history.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable(onClick = onClearHistory)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("clear_history_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteSweep,
                                    contentDescription = "Clear history",
                                    tint = SellLight,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "CLEAR",
                                    style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                                    color = SellLight,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    HistoryStatBox("TOTAL", history.size.toString(), TextPrimary)
                    HistoryStatBox("WIN", wins.toString(), BuyLight)
                    HistoryStatBox("LOSS", losses.toString(), SellLight)
                    HistoryStatBox("LIVE", pending.toString(), AmberWarning)
                    HistoryStatBox("WIN RATE", winRateText, GoldAccent)
                }
            }
        }

        if (history.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = GraphiteRow,
                    border = BorderStroke(0.75.dp, HairlineDivider),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = null,
                            tint = GoldAccent,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "No signals recorded yet",
                            style = MonoPriceStyle.copy(fontSize = 13.sp, color = TextPrimary),
                        )
                        Text(
                            text = "Whenever UP or DOWN signals trigger, entry, TP, and SL are logged here and automatically marked WIN or LOSS as price hits targets.",
                            style = MonoTinyStyle,
                            color = TextSecondary,
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("history_list"),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 78.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(
                    items = history,
                    key = { it.id },
                ) { item ->
                    HistorySignalRow(
                        item = item,
                        onClick = { onOpenPair(item.symbol) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryStatBox(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(ObsidianBg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text = label, style = MonoTinyStyle.copy(fontSize = 8.sp), color = TextMuted)
        Text(
            text = value,
            style = MonoPriceStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = color,
        )
    }
}

@Composable
private fun HistorySignalRow(
    item: SignalHistoryItem,
    onClick: () -> Unit,
) {
    val outcomeColor = when (item.outcome) {
        SignalOutcome.WIN -> BuyLight
        SignalOutcome.LOSS -> SellLight
        SignalOutcome.PENDING -> AmberWarning
    }
    val outcomeBg = when (item.outcome) {
        SignalOutcome.WIN -> BuyBgTint
        SignalOutcome.LOSS -> SellBgTint
        SignalOutcome.PENDING -> AmberWarningBg
    }

    Surface(
        color = GraphiteRow,
        border = BorderStroke(0.75.dp, HairlineDivider),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("history_item_${item.id}"),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(68.dp)
                    .background(outcomeColor),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.symbol,
                        style = MonoPriceStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = if (item.symbol == "XAUUSD" || item.symbol == "XAGUSD") GoldAccent else TextPrimary,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = item.timeframeLabel,
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(ObsidianBg)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    SignalBadge(
                        signal = item.signal,
                        score = item.score,
                        large = false,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = item.outcome.label,
                        style = MonoTinyStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.ExtraBold),
                        color = outcomeColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(outcomeBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .testTag("history_outcome_${item.id}"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "E ${formatPrice(item.entry, item.symbol)}",
                        style = MonoTinyStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                    )
                    Text(
                        text = "TP ${formatPrice(item.tp, item.symbol)}",
                        style = MonoTinyStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = BuyLight,
                    )
                    Text(
                        text = "SL ${formatPrice(item.sl, item.symbol)}",
                        style = MonoTinyStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = SellLight,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Signal: ${formatClock(item.createdAtMillis)}",
                        style = MonoTinyStyle.copy(fontSize = 8.5.sp),
                        color = TextMuted,
                    )
                    if (item.resolvedAtMillis != null && item.resolvedPrice != null) {
                        Text(
                            text = "${item.outcome.label} @ ${formatPrice(item.resolvedPrice, item.symbol)} (${formatClock(item.resolvedAtMillis)})",
                            style = MonoTinyStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                            color = outcomeColor,
                        )
                    } else {
                        Text(
                            text = "Tracking TP/SL…",
                            style = MonoTinyStyle.copy(fontSize = 8.5.sp),
                            color = TextSecondary,
                        )
                    }
                }
            }
        }
    }
}
