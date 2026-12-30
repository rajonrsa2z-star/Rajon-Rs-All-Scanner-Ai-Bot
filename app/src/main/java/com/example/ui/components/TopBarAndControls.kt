package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Wifi1Bar
import androidx.compose.material.icons.filled.Wifi2Bar
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ScoreBarStyle
import com.example.data.SignalType
import com.example.data.Timeframe
import com.example.data.TrendDirection
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.BuyBgTint
import com.example.ui.theme.BuyDeep
import com.example.ui.theme.BuyLight
import com.example.ui.theme.BuyMid
import com.example.ui.theme.BuyMidDeep
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteBar
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.InfoCyan
import com.example.ui.theme.MonoCompactStyle
import com.example.ui.theme.MonoTinyStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SellBgTint
import com.example.ui.theme.SellDeep
import com.example.ui.theme.SellLight
import com.example.ui.theme.SellMid
import com.example.ui.theme.SellMidDeep
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WaitBgTint
import com.example.ui.theme.WaitLight
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * Opens / expands Android system notification panel.
 * Requires android.permission.EXPAND_STATUS_BAR.
 */
fun openNotificationPanel(context: Context) {
    runCatching {
        @SuppressLint("WrongConstant")
        val statusBarService = context.getSystemService("statusbar") ?: return
        val statusBarManagerClass = Class.forName("android.app.StatusBarManager")
        val method = try {
            statusBarManagerClass.getMethod("expandNotificationsPanel")
        } catch (_: NoSuchMethodException) {
            statusBarManagerClass.getMethod("expand")
        }
        method.isAccessible = true
        method.invoke(statusBarService)
    }
}

private enum class NetworkKind {
    WIFI,
    MOBILE_DATA,
    ETHERNET,
    OFFLINE,
}

private data class NetworkStatus(
    val kind: NetworkKind,
    val bars: Int, // 0..4 real signal bars
    val label: String,
    val isConnecting: Boolean = false,
)

private fun wifiRssiToBars(rssi: Int): Int = when {
    rssi >= -55 -> 4
    rssi >= -67 -> 3
    rssi >= -78 -> 2
    rssi >= -90 -> 1
    else -> 0
}

@Suppress("DEPRECATION")
private fun resolveMobileGenLabel(
    context: Context,
    caps: NetworkCapabilities,
    overrideNetType: Int = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE,
): String {
    // Prefer exact carrier display info (drives the phone's own status bar 4.5G / 5G badge)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        when (overrideNetType) {
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA,
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> return "5G"
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA,
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO -> return "4.5G"
        }
    }
    val hasPhoneState = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_PHONE_STATE,
    ) == PackageManager.PERMISSION_GRANTED
    if (hasPhoneState) {
        val netType = runCatching {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) tm?.dataNetworkType else tm?.networkType
        }.getOrNull()
        val downKbps = caps.linkDownstreamBandwidthKbps
        when (netType) {
            TelephonyManager.NETWORK_TYPE_NR -> return "5G"
            TelephonyManager.NETWORK_TYPE_LTE -> return if (downKbps >= 12_000) "4.5G" else "4G"
            TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA,
            TelephonyManager.NETWORK_TYPE_UMTS,
            TelephonyManager.NETWORK_TYPE_EVDO_0,
            TelephonyManager.NETWORK_TYPE_EVDO_A,
            TelephonyManager.NETWORK_TYPE_EVDO_B,
            TelephonyManager.NETWORK_TYPE_EHRPD -> return "3G"
            TelephonyManager.NETWORK_TYPE_EDGE,
            TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_CDMA,
            TelephonyManager.NETWORK_TYPE_1xRTT,
            TelephonyManager.NETWORK_TYPE_IDEN -> return "2G"
        }
    }
    // Zero-permission real OS downstream bandwidth estimate when DisplayInfo / READ_PHONE_STATE unavailable
    val downKbps = caps.linkDownstreamBandwidthKbps
    return when {
        downKbps >= 100_000 -> "5G"
        downKbps >= 12_000 -> "4.5G"
        downKbps >= 3_000 -> "4G"
        downKbps >= 384 -> "3G"
        downKbps > 0 -> "2G"
        else -> "DATA"
    }
}

@Suppress("DEPRECATION")
private fun readCurrentNetworkStatus(
    context: Context,
    overrideNetType: Int = TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE,
): NetworkStatus {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return NetworkStatus(NetworkKind.OFFLINE, 0, "NO NET")
    val network = cm.activeNetwork ?: return NetworkStatus(NetworkKind.OFFLINE, 0, "NO NET")
    val caps = cm.getNetworkCapabilities(network) ?: return NetworkStatus(NetworkKind.OFFLINE, 0, "NO NET")
    val isConnecting = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    return when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
            val rssi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                caps.signalStrength.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED && it < 0 }
            } else {
                null
            } ?: runCatching {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wm?.connectionInfo?.rssi?.takeIf { it in -126..-1 }
            }.getOrNull()
            val bars = (rssi?.let { wifiRssiToBars(it) } ?: 3).coerceIn(1, 4)
            NetworkStatus(
                kind = NetworkKind.WIFI,
                bars = bars,
                label = if (isConnecting) "WIFI…" else "WIFI",
                isConnecting = isConnecting,
            )
        }
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
            val cellLevel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                    tm?.signalStrength?.level?.coerceIn(0, 4)
                }.getOrNull()
            } else {
                null
            }
            val bars = (cellLevel ?: 3).coerceIn(1, 4)
            val gen = resolveMobileGenLabel(context, caps, overrideNetType)
            NetworkStatus(
                kind = NetworkKind.MOBILE_DATA,
                bars = bars,
                label = if (isConnecting) "$gen…" else gen,
                isConnecting = isConnecting,
            )
        }
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkStatus(
            kind = NetworkKind.ETHERNET,
            bars = 4,
            label = if (isConnecting) "LAN…" else "LAN",
            isConnecting = isConnecting,
        )
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetworkStatus(
            kind = NetworkKind.MOBILE_DATA,
            bars = 3,
            label = if (isConnecting) "NET…" else "NET",
            isConnecting = isConnecting,
        )
        else -> NetworkStatus(NetworkKind.OFFLINE, 0, "NO NET")
    }
}

@Composable
private fun rememberNetworkStatus(): NetworkStatus {
    val context = LocalContext.current
    var overrideNetType by remember(context) { mutableStateOf(TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE) }
    var status by remember(context) { mutableStateOf(readCurrentNetworkStatus(context, overrideNetType)) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post { status = readCurrentNetworkStatus(context, overrideNetType) }
            }

            override fun onLost(network: Network) {
                mainHandler.post { status = readCurrentNetworkStatus(context, overrideNetType) }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                mainHandler.post { status = readCurrentNetworkStatus(context, overrideNetType) }
            }
        }
        runCatching { cm?.registerDefaultNetworkCallback(callback) }

        var telephonyCallback: TelephonyCallback? = null
        val tm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        } else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && tm != null) {
            val listener = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                override fun onDisplayInfoChanged(displayInfo: TelephonyDisplayInfo) {
                    val ov = displayInfo.overrideNetworkType
                    mainHandler.post {
                        overrideNetType = ov
                        status = readCurrentNetworkStatus(context, ov)
                    }
                }
            }
            val registered = runCatching {
                tm.registerTelephonyCallback({ cmd -> mainHandler.post(cmd) }, listener)
                true
            }.getOrDefault(false)
            if (registered) {
                telephonyCallback = listener
            }
        }

        onDispose {
            runCatching { cm?.unregisterNetworkCallback(callback) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && telephonyCallback != null) {
                runCatching { tm?.unregisterTelephonyCallback(telephonyCallback) }
            }
        }
    }
    // Periodically refresh live signal bars and generation even when the transport stays connected
    LaunchedEffect(context) {
        while (true) {
            delay(3_000L)
            status = readCurrentNetworkStatus(context, overrideNetType)
        }
    }
    return status
}

/**
 * Fixed top header that never scrolls.
 * Displays fixed Rajon logo (with BOT ON pulsing green / BOT OFF steady red glow), app name,
 * live clock (hh:mm:ss AM/PM), WhatsApp button (no phone number text), and Settings button.
 * Swiping down from this top bar programmatically expands the Android notification panel.
 */
@Composable
fun FixedTopBar(
    clockText: String,
    isGlowOn: Boolean,
    boardEnabled: Boolean,
    onToggleBoard: (Boolean) -> Unit,
    showBackButton: Boolean,
    onBackClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    // Red & Green lighting: start very light 10%, slowly increase, then reach 100% fully deep (identical for Red and Green)
    val pulseTransition = rememberInfiniteTransition(label = "logo_bot_pulse")
    val lightProgress by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "logo_lighting_progress",
    )
    val eased = lightProgress * lightProgress * lightProgress
    val glowLight = if (isGlowOn) BuyLight else SellLight
    val glowMid = if (isGlowOn) BuyMidDeep else SellMidDeep
    val glowDeep = if (isGlowOn) BuyDeep else SellDeep
    val glowColor = if (eased < 0.55f) {
        lerp(glowLight, glowMid, eased / 0.55f)
    } else {
        lerp(glowMid, glowDeep, (eased - 0.55f) / 0.45f)
    }
    val glowAlpha = 0.10f + eased * 0.90f
    val glowRadiusFactor = 0.30f + eased * 0.26f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(GraphiteBar)
            .windowInsetsPadding(WindowInsets.statusBars)
            .pointerInput(Unit) {
                detectVerticalDragGestures { _, dragAmount ->
                    if (dragAmount > 12f) {
                        openNotificationPanel(context)
                    }
                }
            }
            .testTag("fixed_top_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBackButton) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("top_bar_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            // Fixed Rajon logo with live BOT glow shadow (not editable/uploadable)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .drawBehind {
                        val radius = size.minDimension * glowRadiusFactor
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    glowColor.copy(alpha = glowAlpha),
                                    glowColor.copy(alpha = glowAlpha * 0.40f),
                                    androidx.compose.ui.graphics.Color.Transparent,
                                ),
                                center = center,
                                radius = radius * 1.22f,
                            ),
                            radius = radius * 1.22f,
                            center = center,
                        )
                    }
                    .testTag("fixed_app_logo"),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.img_default_logo),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color.Black)
                        .border(1.2.dp, glowColor.copy(alpha = (0.10f + eased * 0.90f)), CircleShape),
                )
            }

            Spacer(modifier = Modifier.width(3.dp))

            // App name + live clock stacked tightly
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                // Animate ONLY the middle "Rajon Rs" text: continuous bounce + random bright colors
                val fullTitle = stringResource(R.string.app_name)
                val targetName = "Rajon Rs"
                val matchIdx = fullTitle.indexOf(targetName, ignoreCase = true)
                if (matchIdx >= 0) {
                    val prefix = fullTitle.substring(0, matchIdx)
                    val middle = fullTitle.substring(matchIdx, matchIdx + targetName.length)
                    val suffix = fullTitle.substring(matchIdx + targetName.length)

                    val brightPalette = remember {
                        listOf(
                            Color(0xFF00E676), // Bright Neon Green
                            Color(0xFFFFD600), // Bright Gold Yellow
                            Color(0xFF00E5FF), // Electric Cyan
                            Color(0xFFFF4081), // Bright Pink
                            Color(0xFFFF9100), // Vivid Orange
                            Color(0xFF7C4DFF), // Bright Violet
                            Color(0xFF76FF03), // Lime Flash
                            Color(0xFF40C4FF), // Sky Glow
                        )
                    }
                    var colorIndex by remember { mutableStateOf(0) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            delay(650L)
                            var next = Random.nextInt(brightPalette.size)
                            if (next == colorIndex) next = (next + 1) % brightPalette.size
                            colorIndex = next
                        }
                    }
                    val animatedMiddleColor by animateColorAsState(
                        targetValue = brightPalette[colorIndex],
                        animationSpec = tween(durationMillis = 320),
                        label = "rajon_rs_bright_color",
                    )
                    val bounceTransition = rememberInfiniteTransition(label = "rajon_rs_bounce")
                    val bounceY by bounceTransition.animateFloat(
                        initialValue = -3f,
                        targetValue = 3f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse,
                        ),
                        label = "rajon_rs_bounce_y",
                    )
                    val baseTitleStyle = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (prefix.isNotEmpty()) {
                            Text(
                                text = prefix,
                                style = baseTitleStyle,
                                color = TextPrimary,
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = middle,
                            style = baseTitleStyle,
                            color = animatedMiddleColor,
                            maxLines = 1,
                            modifier = Modifier
                                .graphicsLayer { translationY = bounceY.dp.toPx() }
                                .testTag("animated_rajon_rs_text"),
                        )
                        if (suffix.isNotEmpty()) {
                            Text(
                                text = suffix,
                                style = baseTitleStyle,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                    }
                } else {
                    Text(
                        text = fullTitle,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val netStatus = rememberNetworkStatus()
                val networkKind = netStatus.kind
                val netBars = netStatus.bars
                val netColor = when {
                    networkKind == NetworkKind.OFFLINE || netBars == 0 -> SellLight
                    netStatus.isConnecting -> AmberWarning
                    netBars == 1 -> SellLight
                    netBars == 2 -> AmberWarning
                    networkKind == NetworkKind.MOBILE_DATA -> BuyLight
                    else -> InfoCyan
                }
                val netBg = when {
                    networkKind == NetworkKind.OFFLINE || netBars <= 1 -> SellBgTint
                    netStatus.isConnecting || netBars == 2 -> AmberWarning.copy(alpha = 0.14f)
                    networkKind == NetworkKind.MOBILE_DATA -> BuyBgTint
                    else -> InfoCyan.copy(alpha = 0.14f)
                }
                val displayNetLabel = when (networkKind) {
                    NetworkKind.MOBILE_DATA -> {
                        if (netStatus.label == "DATA" || netStatus.label == "NET" || netStatus.label.startsWith("DATA")) {
                            netStatus.label
                        } else {
                            "DATA ${netStatus.label}"
                        }
                    }
                    else -> netStatus.label
                }
                val wifiIcon = when (netBars) {
                    1 -> Icons.Filled.Wifi1Bar
                    2 -> Icons.Filled.Wifi2Bar
                    else -> Icons.Filled.Wifi
                }
                val signalPulse = rememberInfiniteTransition(label = "net_signal_pulse")
                val liveBarPulse by signalPulse.animateFloat(
                    initialValue = 0.72f,
                    targetValue = 1.0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1_100, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "net_bar_pulse_alpha",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(if (isGlowOn) BuyMid else SellMid),
                        )
                        Text(
                            text = clockText,
                            style = MonoCompactStyle.copy(
                                color = GoldAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 1,
                            modifier = Modifier.testTag("live_clock_text"),
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    // Larger live network indicator aligned with BOARD switch (slightly up and left)
                    Row(
                        modifier = Modifier
                            .padding(end = 9.dp)
                            .offset(y = (-2.5).dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(netBg)
                            .border(0.8.dp, netColor.copy(alpha = 0.75f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.5.dp, vertical = 2.5.dp)
                            .testTag("network_status_badge"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        when (networkKind) {
                            NetworkKind.WIFI -> {
                                Icon(
                                    imageVector = wifiIcon,
                                    contentDescription = "Wi-Fi signal ($netBars/4 bars)",
                                    tint = netColor.copy(alpha = liveBarPulse),
                                    modifier = Modifier
                                        .size(14.dp)
                                        .testTag("network_wifi_icon"),
                                )
                            }
                            NetworkKind.MOBILE_DATA -> {
                                // Larger live 4 cellular signal bars ONLY (smoothly rises/falls with signal)
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                                    modifier = Modifier
                                        .height(13.dp)
                                        .testTag("network_signal_bars"),
                                ) {
                                    val barHeights = listOf(4.dp, 7.dp, 10.dp, 13.dp)
                                    barHeights.forEachIndexed { idx, targetH ->
                                        val lit = idx < netBars
                                        val isTopLitBar = idx == netBars - 1
                                        val animatedH by animateDpAsState(
                                            targetValue = if (lit) targetH else targetH * 0.65f,
                                            animationSpec = tween(durationMillis = 260),
                                            label = "net_bar_h_$idx",
                                        )
                                        Box(
                                            modifier = Modifier
                                                .width(2.8.dp)
                                                .height(animatedH)
                                                .clip(RoundedCornerShape(1.dp))
                                                .background(
                                                    when {
                                                        !lit -> TextMuted.copy(alpha = 0.30f)
                                                        isTopLitBar -> netColor.copy(alpha = liveBarPulse)
                                                        else -> netColor
                                                    },
                                                ),
                                        )
                                    }
                                }
                            }
                            NetworkKind.ETHERNET -> {
                                Icon(
                                    imageVector = Icons.Filled.SettingsEthernet,
                                    contentDescription = "Ethernet connected",
                                    tint = netColor,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            NetworkKind.OFFLINE -> {
                                Icon(
                                    imageVector = Icons.Filled.WifiOff,
                                    contentDescription = "No network connection",
                                    tint = netColor,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                        Text(
                            text = displayNetLabel,
                            style = MonoTinyStyle.copy(
                                fontSize = 8.2.sp,
                                lineHeight = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = netColor,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            // Ultra-compact Total Board ON/OFF switch beside the Settings gear icon
            val boardAccent = if (boardEnabled) BuyLight else SellLight
            val boardBorder = if (boardEnabled) BuyMid.copy(alpha = 0.8f) else SellMid.copy(alpha = 0.8f)
            val boardBg = if (boardEnabled) BuyBgTint else SellBgTint
            val thumbOffset by animateDpAsState(
                targetValue = if (boardEnabled) 12.dp else 2.dp,
                animationSpec = tween(durationMillis = 180),
                label = "board_mini_thumb_offset",
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clickable { onToggleBoard(!boardEnabled) }
                    .testTag("board_toggle_pill"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = boardBg,
                    border = BorderStroke(0.75.dp, boardBorder),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "BOARD",
                                style = MonoTinyStyle.copy(
                                    fontSize = 6.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary,
                                    lineHeight = 7.sp,
                                ),
                                maxLines = 1,
                            )
                            Text(
                                text = if (boardEnabled) "ON" else "OFF",
                                style = MonoTinyStyle.copy(
                                    fontSize = 7.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = boardAccent,
                                    lineHeight = 7.sp,
                                ),
                                maxLines = 1,
                                modifier = Modifier.testTag("board_status_text"),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(24.dp)
                                .height(13.dp)
                                .clip(CircleShape)
                                .background(if (boardEnabled) BuyMid else SellMid)
                                .testTag("board_toggle_switch"),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Box(
                                modifier = Modifier
                                    .offset(x = thumbOffset)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianBg),
                            )
                        }
                    }
                }
            }

            // Settings button
            IconButton(
                onClick = onSettingsClick,
                modifier = Modifier.testTag("settings_icon_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Text(
            text = stringResource(R.string.label_developer_credit),
            style = MonoTinyStyle.copy(
                fontSize = 8.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.35.sp,
            ),
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(start = 10.dp, end = 10.dp, bottom = 3.dp)
                .testTag("developer_credit_text"),
        )
        HorizontalDivider(thickness = 1.dp, color = HairlineDivider)
    }
}

/**
 * Compact selectable row of timeframe buttons: 1m, 5m, 15m, 1h, 4h, 1d.
 */
@Composable
fun TimeframeSelectorBar(
    selected: Timeframe,
    onSelect: (Timeframe) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "tf",
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Timeframe.entries.forEach { tf ->
            val isSelected = tf == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .height(48.dp)
                    .clickable { onSelect(tf) }
                    .testTag("${testTagPrefix}_${tf.label}"),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (isSelected) GoldAccent else GraphiteRow,
                    border = BorderStroke(
                        width = if (isSelected) 1.dp else 0.5.dp,
                        color = if (isSelected) GoldAccent else HairlineDivider,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = tf.label,
                            style = MonoCompactStyle.copy(
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            ),
                            color = if (isSelected) ObsidianBg else TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Signal verdict pill: bright green BUY, bright red SELL, or bright yellow (#FFD700) WAIT.
 * When [score] is provided, displays the percentage clearly (e.g. "WAIT 62%", "BUY 82%", "SELL 88%").
 */
@Composable
fun SignalBadge(
    signal: SignalType,
    modifier: Modifier = Modifier,
    score: Int? = null,
    signalOff: Boolean = false,
    large: Boolean = false,
) {
    if (signalOff) {
        val badgeShape = RoundedCornerShape(4.dp)
        Row(
            modifier = modifier
                .clip(badgeShape)
                .background(WaitBgTint)
                .border(0.75.dp, HairlineDivider, badgeShape)
                .padding(
                    horizontal = if (large) 7.dp else 5.dp,
                    vertical = if (large) 3.dp else 2.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (large) 3.dp else 2.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Remove,
                contentDescription = "SIGNAL OFF",
                tint = TextMuted,
                modifier = Modifier.size(if (large) 13.dp else 10.dp),
            )
            Text(
                text = "SIGNAL OFF",
                style = MonoTinyStyle.copy(
                    fontSize = if (large) 10.sp else 8.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = TextMuted,
            )
        }
        return
    }

    val pct = score?.coerceIn(0, 100) ?: 70
    val style = when (signal) {
        SignalType.BUY -> ScoreBarStyle.compute(SignalType.BUY, TrendDirection.UP, TrendDirection.UP, pct, hasData = true)
        SignalType.SELL -> ScoreBarStyle.compute(SignalType.SELL, TrendDirection.DOWN, TrendDirection.DOWN, pct, hasData = true)
        SignalType.WAIT -> null
    }
    val badgeIntensity = style?.intensity ?: 0f
    val (bg, fg, border, icon) = when (signal) {
        SignalType.BUY -> {
            val endC = style?.let { Color(it.endArgb) } ?: BuyDeep
            val textC = if (pct < 35) ObsidianBg else BuyLight
            Quad(
                endC.copy(alpha = badgeIntensity.coerceIn(0.10f, 1f)),
                textC,
                (style?.let { Color(it.labelArgb) } ?: BuyMid).copy(alpha = 0.10f + badgeIntensity * 0.90f),
                Icons.Filled.ArrowUpward,
            )
        }
        SignalType.SELL -> {
            val endC = style?.let { Color(it.endArgb) } ?: SellDeep
            val textC = if (pct < 35) ObsidianBg else SellLight
            Quad(
                endC.copy(alpha = badgeIntensity.coerceIn(0.10f, 1f)),
                textC,
                (style?.let { Color(it.labelArgb) } ?: SellMid).copy(alpha = 0.10f + badgeIntensity * 0.90f),
                Icons.Filled.ArrowDownward,
            )
        }
        SignalType.WAIT -> Quad(WaitBgTint, WaitLight, WaitLight.copy(alpha = 0.65f), Icons.Filled.Remove)
    }
    val badgeShape = RoundedCornerShape(4.dp)
    val badgeText = if (score != null) "${signal.poDirectionLabel} $score%" else signal.poDirectionLabel
    val isMaxGlow = style?.isMaxGlow == true
    val glowElevation = if (signal == SignalType.WAIT || badgeIntensity < 0.25f) {
        0.dp
    } else {
        ((badgeIntensity - 0.25f) / 0.75f * 10f).dp
    }

    Row(
        modifier = modifier
            .then(
                if (glowElevation > 1.dp) {
                    Modifier.shadow(
                        elevation = glowElevation,
                        shape = badgeShape,
                        ambientColor = border.copy(alpha = badgeIntensity),
                        spotColor = border.copy(alpha = badgeIntensity),
                    )
                } else {
                    Modifier
                }
            )
            .clip(badgeShape)
            .background(bg)
            .border(if (isMaxGlow) 1.2.dp else 0.75.dp, border, badgeShape)
            .padding(
                horizontal = if (large) 7.dp else 5.dp,
                vertical = if (large) 3.dp else 2.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (large) 3.dp else 2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = badgeText,
            tint = fg,
            modifier = Modifier.size(if (large) 13.dp else 11.dp),
        )
        Text(
            text = badgeText,
            style = MonoTinyStyle.copy(
                fontWeight = FontWeight.Bold,
                fontSize = if (large) 11.5.sp else 9.5.sp,
                letterSpacing = 0.4.sp,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

/**
 * Shared Pocket Option sentiment bar canvas:
 * - LEFT = Red (SELL %), RIGHT = Green (BUY %), total 100%
 * - Smoothly animates when a signal arrives
 * - Deep Pocket Option colors with reduced glow/lighting and a soft light-to-deep gradient
 */
@Composable
fun PocketOptionBarCanvas(
    sellPercent: Int,
    buyPercent: Int,
    hasData: Boolean,
    barHeight: Dp,
    modifier: Modifier = Modifier,
    cornerDp: Dp = 4.dp,
    tag: String = "pocket_option_bar",
) {
    val safeSell = sellPercent.coerceIn(0, 100)
    val safeBuy = buyPercent.coerceIn(0, 100)
    val animatedSellFraction by animateFloatAsState(
        targetValue = if (hasData) safeSell / 100f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "po_sell_fraction",
    )
    val animatedBuyFraction by animateFloatAsState(
        targetValue = if (hasData) safeBuy / 100f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "po_buy_fraction",
    )

    val liveSellScore = (animatedSellFraction * 100f).roundToInt().coerceIn(0, 100)
    val liveBuyScore = (animatedBuyFraction * 100f).roundToInt().coerceIn(0, 100)
    val poSellColors = ScoreBarStyle.computePocketOptionBarColors(isBuy = false, percent = liveSellScore)
    val poBuyColors = ScoreBarStyle.computePocketOptionBarColors(isBuy = true, percent = liveBuyScore)
    val barShape = RoundedCornerShape(cornerDp)

    Canvas(
        modifier = modifier
            .height(barHeight)
            .clip(barShape)
            .testTag(tag),
    ) {
        val radius = CornerRadius(cornerDp.toPx(), cornerDp.toPx())
        // Dark empty track (never white)
        drawRoundRect(
            color = Color(ScoreBarStyle.TRACK_DARK_ARGB),
            size = size,
            cornerRadius = radius,
        )

        val w = size.width
        val h = size.height
        val sellEnd = (w * animatedSellFraction).coerceIn(0f, w)
        val buyStart = (w * (1f - animatedBuyFraction)).coerceIn(0f, w)

        // LEFT: Red SELL % (soft light -> deep Pocket Option Red, reduced lighting)
        if (sellEnd > 0.5f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(poSellColors.lightStartArgb),
                        0.5f to Color(poSellColors.midArgb),
                        1.0f to Color(poSellColors.deepEndArgb),
                    ),
                    startX = 0f,
                    endX = sellEnd,
                ),
                topLeft = Offset(0f, 0f),
                size = Size(sellEnd, h),
            )
        }

        // RIGHT: Green BUY % (soft light -> deep Pocket Option Green, reduced lighting)
        if ((w - buyStart) > 0.5f) {
            drawRect(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(poBuyColors.deepEndArgb),
                        0.5f to Color(poBuyColors.midArgb),
                        1.0f to Color(poBuyColors.lightStartArgb),
                    ),
                    startX = buyStart,
                    endX = w,
                ),
                topLeft = Offset(buyStart, 0f),
                size = Size(w - buyStart, h),
            )
        }

        // Crisp seam where Red SELL and Green BUY meet
        if (hasData && sellEnd > 1f && buyStart < w - 1f) {
            val seamX = ((sellEnd + buyStart) * 0.5f).coerceIn(1f, w - 1f)
            drawLine(
                color = ObsidianBg.copy(alpha = 0.85f),
                start = Offset(seamX, 0f),
                end = Offset(seamX, h),
                strokeWidth = 1.4.dp.toPx(),
            )
        }
    }
}

/**
 * Pocket Option sentiment bar (LEFT Red SELL % | RIGHT Green BUY %, total 100%)
 * used across all Home screen pairs (Gold, ETH, BTC, EURUSD, DXY, etc.).
 */
@Composable
fun GradientStrengthBar(
    signal: SignalType,
    score: Int,
    modifier: Modifier = Modifier,
    marketTrend: TrendDirection = TrendDirection.FLAT,
    htfTrend: TrendDirection = TrendDirection.FLAT,
    lastClosedCandleBullish: Boolean? = null,
    hasData: Boolean = true,
    barHeight: Dp = 7.dp,
    showLabel: Boolean = true,
) {
    val split = ScoreBarStyle.computeSplit(
        signal = signal,
        marketTrend = marketTrend,
        htfTrend = htfTrend,
        score = score,
        lastClosedCandleBullish = lastClosedCandleBullish,
        hasData = hasData,
    )
    val sellStyle = ScoreBarStyle.compute(
        signal = SignalType.SELL,
        marketTrend = TrendDirection.DOWN,
        htfTrend = TrendDirection.DOWN,
        score = split.sellPercent,
        hasData = true,
    )
    val buyStyle = ScoreBarStyle.compute(
        signal = SignalType.BUY,
        marketTrend = TrendDirection.UP,
        htfTrend = TrendDirection.UP,
        score = split.buyPercent,
        hasData = true,
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showLabel) {
            Text(
                text = if (hasData) "${split.sellPercent}%" else "--%",
                style = MonoCompactStyle.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (hasData) (sellStyle?.let { Color(it.labelArgb) } ?: SellLight) else TextMuted,
                maxLines = 1,
                softWrap = false,
            )
        }
        PocketOptionBarCanvas(
            sellPercent = split.sellPercent,
            buyPercent = split.buyPercent,
            hasData = hasData,
            barHeight = barHeight,
            cornerDp = 3.dp,
            tag = "strength_bar_${if (!hasData) "empty" else if (split.buyPercent >= split.sellPercent) "buy" else "sell"}",
            modifier = Modifier.weight(1f),
        )
        if (showLabel) {
            Text(
                text = if (hasData) "${split.buyPercent}%" else "--%",
                style = MonoCompactStyle.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (hasData) (buyStyle?.let { Color(it.labelArgb) } ?: BuyLight) else TextMuted,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun MicroStatChip(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = TextPrimary,
    modifier: Modifier = Modifier,
    labelSize: androidx.compose.ui.unit.TextUnit = 9.sp,
    valueSize: androidx.compose.ui.unit.TextUnit = 9.5.sp,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MonoTinyStyle.copy(fontSize = labelSize),
            color = TextMuted,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MonoTinyStyle.copy(
                fontSize = valueSize,
                fontWeight = FontWeight.SemiBold,
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}

/**
 * Floating bottom-right corner WhatsApp logo button alone (no phone number shown as text).
 */
@Composable
fun FloatingWhatsAppButton(
    onWhatsAppClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xF00D141C),
        border = BorderStroke(1.dp, Color(0xFF25D366).copy(alpha = 0.7f)),
        shape = CircleShape,
        shadowElevation = 6.dp,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(52.dp)
            .clickable(onClick = onWhatsAppClick)
            .testTag("whatsapp_icon_button"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_whatsapp),
                contentDescription = stringResource(R.string.cd_whatsapp_contact),
                tint = Color.Unspecified,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}
