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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.SignalType
import com.example.scanner.ScreenScannerState
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningBg
import com.example.ui.theme.BuyBgTint
import com.example.ui.theme.BuyLight
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteBar
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.InfoCyan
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

/**
 * Compact live status bar rendered on HomeScreen whenever the floating
 * MediaProjection screen scanner overlay is active.
 */
@Composable
fun ScreenScannerLiveBanner(
    scannerState: ScreenScannerState,
    onStop: () -> Unit,
    onOpenSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val result = scannerState.lastResult
    val accent = when (result.signal) {
        SignalType.BUY -> BuyLight
        SignalType.SELL -> SellLight
        SignalType.WAIT -> WaitLight
    }
    val bg = when (result.signal) {
        SignalType.BUY -> BuyBgTint
        SignalType.SELL -> SellBgTint
        SignalType.WAIT -> WaitBgTint
    }
    val dirIcon = when (result.signal) {
        SignalType.BUY -> Icons.Filled.ArrowUpward
        SignalType.SELL -> Icons.Filled.ArrowDownward
        SignalType.WAIT -> Icons.Filled.Remove
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(0.9.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .clickable(onClick = onOpenSheet)
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("screen_scanner_live_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Icon(
            imageVector = dirIcon,
            contentDescription = result.signal.poDirectionLabel,
            tint = accent,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "OVERLAY ${result.signal.poDirectionLabel}" +
                if (result.score > 0) " ${result.score}%" else "",
            style = MonoTinyStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold),
            color = accent,
            maxLines = 1,
        )
        val hasBars = result.trendLabel != "NO CHART" && result.candleColumnsDetected > 0
        Text(
            text = if (hasBars) "${result.bearishPct}% DN | UP ${result.bullishPct}%" else result.statusMessage,
            style = MonoTinyStyle.copy(fontSize = 8.6.sp, fontWeight = FontWeight.Bold),
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .height(28.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(SellLight)
                .clickable(onClick = onStop)
                .padding(horizontal = 8.dp)
                .testTag("screen_scanner_banner_stop"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.label_screen_scan_stop),
                style = MonoTinyStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold),
                color = ObsidianBg,
            )
        }
    }
}

/**
 * Setup & control sheet for the floating Pocket Option screen scanner overlay.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScannerSetupSheet(
    hasOverlayPermission: Boolean,
    scannerState: ScreenScannerState,
    onRequestOverlayPermission: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("screen_scanner_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Layers,
                    contentDescription = null,
                    tint = InfoCyan,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.label_screen_scan_title),
                        style = MonoPriceStyle.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TextPrimary,
                        ),
                    )
                    Text(
                        text = stringResource(R.string.label_screen_scan_subtitle),
                        style = MonoTinyStyle.copy(fontSize = 9.2.sp, lineHeight = 13.sp),
                        color = TextSecondary,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_screen_scanner_sheet"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Live reading preview when active
            if (scannerState.isRunning) {
                val res = scannerState.lastResult
                val accent = when (res.signal) {
                    SignalType.BUY -> BuyLight
                    SignalType.SELL -> SellLight
                    SignalType.WAIT -> WaitLight
                }
                Surface(
                    color = ObsidianBg,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "LIVE OVERLAY READING",
                                style = MonoTinyStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold),
                                color = TextMuted,
                            )
                            Text(
                                text = "${res.signal.poDirectionLabel} (${res.signal.poActionLabel})" +
                                    if (res.score > 0) " • ${res.score}%" else "",
                                style = MonoPriceStyle.copy(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accent,
                                ),
                            )
                            Text(
                                text = "${res.trendLabel} • ${res.statusMessage}",
                                style = MonoTinyStyle.copy(fontSize = 9.sp),
                                color = TextSecondary,
                            )
                        }
                        Text(
                            text = "DOWN ${res.bearishPct}%\nUP ${res.bullishPct}%",
                            style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = TextPrimary,
                        )
                    }
                }
            }

            // Error hint if last start failed
            scannerState.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(AmberWarningBg)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = AmberWarning,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = err,
                        style = MonoTinyStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                        color = AmberWarning,
                    )
                }
            }

            // Step 1: Overlay permission
            Surface(
                color = GraphiteElevated,
                border = BorderStroke(0.75.dp, if (hasOverlayPermission) BuyLight.copy(alpha = 0.55f) else HairlineDivider),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (hasOverlayPermission) Icons.Filled.CheckCircle else Icons.Filled.Layers,
                        contentDescription = null,
                        tint = if (hasOverlayPermission) BuyLight else GoldAccent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.label_screen_scan_step_overlay),
                        style = MonoCompactStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasOverlayPermission) {
                        Text(
                            text = stringResource(R.string.label_screen_scan_overlay_ready),
                            style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            color = BuyLight,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .height(34.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(GoldAccent)
                                .clickable(onClick = onRequestOverlayPermission)
                                .padding(horizontal = 10.dp)
                                .testTag("grant_overlay_permission_btn"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.label_screen_scan_grant_overlay),
                                style = MonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.ExtraBold),
                                color = ObsidianBg,
                            )
                        }
                    }
                }
            }

            // Step 2: Screen capture guidance
            Surface(
                color = GraphiteElevated,
                border = BorderStroke(0.75.dp, HairlineDivider),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = InfoCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.label_screen_scan_step_capture),
                        style = MonoCompactStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Primary action button
            if (scannerState.isRunning) {
                Button(
                    onClick = {
                        onStopScan()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SellLight,
                        contentColor = ObsidianBg,
                    ),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("stop_screen_scan_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.label_screen_scan_stop),
                        style = MonoPriceStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ObsidianBg),
                    )
                }
            } else {
                Button(
                    onClick = {
                        if (hasOverlayPermission) {
                            onStartScan()
                            onDismiss()
                        } else {
                            onRequestOverlayPermission()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BuyLight,
                        contentColor = ObsidianBg,
                    ),
                    shape = RoundedCornerShape(7.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("start_screen_scan_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (hasOverlayPermission) {
                            stringResource(R.string.label_screen_scan_start)
                        } else {
                            stringResource(R.string.label_screen_scan_grant_overlay).uppercase()
                        },
                        style = MonoPriceStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = ObsidianBg),
                    )
                }
            }

            Text(
                text = stringResource(R.string.label_screen_scan_disclaimer),
                style = MonoTinyStyle.copy(fontSize = 8.5.sp, lineHeight = 12.sp),
                color = TextMuted,
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
