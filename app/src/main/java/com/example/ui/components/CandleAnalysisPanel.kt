package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CandleAnalysis
import com.example.data.CandleBias
import com.example.data.MomentumDirection
import com.example.data.Timeframe
import com.example.data.TradeZone
import com.example.data.formatPrice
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
import com.example.ui.theme.WaitBgTint
import com.example.ui.theme.WaitLight
import java.util.Locale

@Composable
fun CandleAnalysisPanel(
    symbol: String,
    activeDetailTimeframe: Timeframe,
    analysis1m: CandleAnalysis?,
    analysis5m: CandleAnalysis?,
    priceSource: String = "",
    apiKeyError: String? = null,
    modifier: Modifier = Modifier,
) {
    var selectedTf by remember(symbol) {
        mutableStateOf(if (activeDetailTimeframe == Timeframe.M1) Timeframe.M1 else Timeframe.M5)
    }

    LaunchedEffect(activeDetailTimeframe) {
        if (activeDetailTimeframe == Timeframe.M1 || activeDetailTimeframe == Timeframe.M5) {
            selectedTf = activeDetailTimeframe
        }
    }

    val analysis = if (selectedTf == Timeframe.M1) analysis1m else analysis5m

    val zoneBorderColor = when (analysis?.zone) {
        TradeZone.BUY_ZONE -> BuyLight.copy(alpha = 0.55f)
        TradeZone.SELL_ZONE -> SellLight.copy(alpha = 0.55f)
        TradeZone.NO_TRADE_ZONE -> HairlineDivider
        null -> HairlineDivider
    }

    Surface(
        color = GraphiteRow,
        border = BorderStroke(1.dp, zoneBorderColor),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("candle_analysis_panel"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Header + 1m / 5m toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "CANDLE ANALYSIS (${selectedTf.label.uppercase(Locale.US)})",
                    style = MonoTinyStyle.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                    ),
                    color = GoldAccent,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(Timeframe.M1, Timeframe.M5).forEach { tf ->
                        val isSelected = selectedTf == tf
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (isSelected) GoldAccent else ObsidianBg)
                                .border(
                                    width = 0.75.dp,
                                    color = if (isSelected) GoldAccent else HairlineDivider,
                                    shape = RoundedCornerShape(5.dp),
                                )
                                .clickable { selectedTf = tf }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                                .testTag("candle_analysis_tf_${tf.label}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tf.label,
                                style = MonoCompactStyle.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                                color = if (isSelected) ObsidianBg else TextSecondary,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)

            if (!apiKeyError.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(SellBgTint)
                        .border(1.dp, SellLight.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("candle_analysis_api_error"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = apiKeyError,
                        style = MonoPriceStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.ExtraBold),
                        color = SellLight,
                    )
                    Text(
                        text = "BOT STOPPED",
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = SellLight,
                    )
                }
            } else if (analysis == null) {
                Text(
                    text = "Loading ${selectedTf.label} candle analysis…",
                    style = MonoCompactStyle.copy(fontSize = 12.sp),
                    color = TextSecondary,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                val biasColor = when (analysis.bias) {
                    CandleBias.BULLISH -> BuyLight
                    CandleBias.BEARISH -> SellLight
                    CandleBias.NEUTRAL -> AmberWarning
                }
                val biasBg = when (analysis.bias) {
                    CandleBias.BULLISH -> BuyBgTint
                    CandleBias.BEARISH -> SellBgTint
                    CandleBias.NEUTRAL -> AmberWarningBg
                }
                val momColor = when (analysis.momentumDirection) {
                    MomentumDirection.UP -> BuyLight
                    MomentumDirection.DOWN -> SellLight
                    MomentumDirection.SIDEWAYS -> AmberWarning
                }
                val zoneColor = when (analysis.zone) {
                    TradeZone.BUY_ZONE -> BuyLight
                    TradeZone.SELL_ZONE -> SellLight
                    TradeZone.NO_TRADE_ZONE -> WaitLight
                }
                val zoneBg = when (analysis.zone) {
                    TradeZone.BUY_ZONE -> BuyBgTint
                    TradeZone.SELL_ZONE -> SellBgTint
                    TradeZone.NO_TRADE_ZONE -> WaitBgTint
                }

                // 1. Candle: <Type>   [Bullish / Bearish]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Candle:",
                        style = MonoCompactStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                        color = TextSecondary,
                        modifier = Modifier.width(86.dp),
                    )
                    Text(
                        text = analysis.candleType,
                        style = MonoPriceStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold),
                        color = biasColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("candle_analysis_type"),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = analysis.bias.label.uppercase(Locale.US),
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                        color = biasColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(biasBg)
                            .border(0.6.dp, biasColor.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                // 2. Strength: <xx>% + visual body-vs-wick bar
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Strength:",
                            style = MonoCompactStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                            color = TextSecondary,
                            modifier = Modifier.width(86.dp),
                        )
                        Text(
                            text = "${analysis.strengthPercent}%",
                            style = MonoPriceStyle.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold),
                            color = TextPrimary,
                            modifier = Modifier.testTag("candle_analysis_strength"),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Body vs Wick",
                            style = MonoTinyStyle.copy(fontSize = 9.sp),
                            color = TextMuted,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ObsidianBg)
                            .border(0.5.dp, HairlineDivider, RoundedCornerShape(4.dp)),
                    ) {
                        val frac = (analysis.strengthPercent / 100f).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(biasColor),
                        )
                    }
                }

                // 3. Momentum: <Up / Down / Sideways>   (Strong • xx%)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Momentum:",
                        style = MonoCompactStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                        color = TextSecondary,
                        modifier = Modifier.width(86.dp),
                    )
                    Text(
                        text = analysis.momentumDirection.label,
                        style = MonoPriceStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.ExtraBold),
                        color = momColor,
                        modifier = Modifier.testTag("candle_analysis_momentum"),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${analysis.momentumStrengthLabel} • ${analysis.momentumPercent}%",
                        style = MonoCompactStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        color = momColor,
                    )
                }

                // 4. Zone: BUY ZONE / SELL ZONE / NO TRADE ZONE (prominent badge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Zone:",
                        style = MonoCompactStyle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                        color = TextSecondary,
                        modifier = Modifier.width(86.dp),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(zoneBg)
                            .border(1.2.dp, zoneColor.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .testTag("candle_analysis_zone"),
                    ) {
                        Text(
                            text = analysis.zone.label,
                            style = MonoPriceStyle.copy(
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.6.sp,
                            ),
                            color = zoneColor,
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)

                // Compact context line: Support / Resistance / EMA21 distance
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "SUP ${formatPrice(analysis.support, symbol)}",
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = BuyLight,
                    )
                    Text(
                        text = "RES ${formatPrice(analysis.resistance, symbol)}",
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = SellLight,
                    )
                    val distLabel = analysis.ema21DistanceAtr?.let {
                        String.format(Locale.US, "%+.2fx ATR", it)
                    } ?: "--"
                    Text(
                        text = "EMA21 $distLabel",
                        style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = TextSecondary,
                    )
                }
            }

            // Real Price Source indicator inside the panel
            val displaySource = priceSource.ifBlank { if (!apiKeyError.isNullOrBlank()) "Blocked" else "--" }
            val sourceColor = when {
                !apiKeyError.isNullOrBlank() -> SellLight
                priceSource == "Twelve Data" -> BuyLight
                priceSource == "TradingView" || priceSource == "Yahoo Finance" -> GoldAccent
                else -> TextMuted
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(ObsidianBg)
                    .border(0.5.dp, HairlineDivider, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("candle_analysis_price_source"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Price Source",
                    style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                    color = TextMuted,
                )
                Text(
                    text = displaySource,
                    style = MonoTinyStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                    color = sourceColor,
                )
            }
        }
    }
}
