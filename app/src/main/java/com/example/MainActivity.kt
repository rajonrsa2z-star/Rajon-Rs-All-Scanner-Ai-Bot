package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppDestination
import com.example.data.MarketSnapshot
import com.example.scanner.ScreenScannerBus
import com.example.service.ScreenScannerService
import com.example.ui.ScannerViewModel
import com.example.ui.components.FixedTopBar
import com.example.ui.components.FloatingWhatsAppButton
import com.example.ui.components.SplashOverlay
import com.example.ui.screens.DetailsScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SignalHistoryScreen
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RajonFxTheme
import com.example.util.SignalNotifier

class MainActivity : ComponentActivity() {

    private val viewModel: ScannerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0F141D")),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.parseColor("#0A0E14")),
        )
        val launchedFromSignal = intent?.hasExtra(SignalNotifier.EXTRA_SIGNAL_SYMBOL) == true
        handleSignalIntent(intent)
        setContent {
            RajonFxTheme {
                ScannerAppRoot(
                    viewModel = viewModel,
                    skipSplash = launchedFromSignal,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ScreenScannerBus.isOwnAppVisible = true
    }

    override fun onPause() {
        ScreenScannerBus.isOwnAppVisible = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSignalIntent(intent)
    }

    private fun handleSignalIntent(intent: Intent?) {
        val symbol = intent?.getStringExtra(SignalNotifier.EXTRA_SIGNAL_SYMBOL)?.takeIf { it.isNotBlank() } ?: return
        val tfLabel = intent.getStringExtra(SignalNotifier.EXTRA_SIGNAL_TIMEFRAME)
        val direction = intent.getStringExtra(SignalNotifier.EXTRA_SIGNAL_DIRECTION)
        val score = if (intent.hasExtra(SignalNotifier.EXTRA_SIGNAL_SCORE)) {
            intent.getIntExtra(SignalNotifier.EXTRA_SIGNAL_SCORE, 0)
        } else null
        val entry = if (intent.hasExtra(SignalNotifier.EXTRA_SIGNAL_ENTRY)) {
            intent.getDoubleExtra(SignalNotifier.EXTRA_SIGNAL_ENTRY, 0.0).takeIf { it > 0.0 }
        } else null
        val tp = if (intent.hasExtra(SignalNotifier.EXTRA_SIGNAL_TP)) {
            intent.getDoubleExtra(SignalNotifier.EXTRA_SIGNAL_TP, 0.0).takeIf { it > 0.0 }
        } else null
        val sl = if (intent.hasExtra(SignalNotifier.EXTRA_SIGNAL_SL)) {
            intent.getDoubleExtra(SignalNotifier.EXTRA_SIGNAL_SL, 0.0).takeIf { it > 0.0 }
        } else null
        val reason = intent.getStringExtra(SignalNotifier.EXTRA_SIGNAL_REASON)

        viewModel.openDetailsFromNotification(
            symbol = symbol,
            timeframeLabel = tfLabel,
            directionName = direction,
            score = score,
            entry = entry,
            tp = tp,
            sl = sl,
            reason = reason,
        )
        // Consume once so rotation/recreation does not override subsequent user navigation
        intent.removeExtra(SignalNotifier.EXTRA_SIGNAL_SYMBOL)
    }

    companion object {
        // Direct link opened silently when tapping the WhatsApp icon (never displayed as text).
        private const val WHATSAPP_URL = "https://wa.me/8801714959432"

        fun openWhatsApp(context: android.content.Context) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(WHATSAPP_URL)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val opened = runCatching { context.startActivity(intent) }.isSuccess
            if (!opened) {
                Toast.makeText(
                    context,
                    context.getString(R.string.error_no_whatsapp),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
}

@Composable
private fun ScannerAppRoot(
    viewModel: ScannerViewModel,
    skipSplash: Boolean = false,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var showSplash by remember { mutableStateOf(!skipSplash) }
    LaunchedEffect(showSplash, state.destination, state.settingsLoaded, state.isPinUnlocked) {
        if (!state.settingsLoaded) return@LaunchedEffect
        if (!state.isPinUnlocked) {
            showSplash = true
        } else if (state.destination is AppDestination.Details) {
            showSplash = false
        } else if (showSplash) {
            kotlinx.coroutines.delay(1_900L)
            showSplash = false
        }
    }

    var hasNotifPerm by remember { mutableStateOf(viewModel.hasNotificationPermission()) }
    var hasOverlayPerm by remember { mutableStateOf(ScreenScannerService.canDrawOverlays(context)) }
    val screenScannerState by ScreenScannerBus.state.collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPerm = granted
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        hasOverlayPerm = ScreenScannerService.canDrawOverlays(context)
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenScannerService.start(context, result.resultCode, data)
            Toast.makeText(
                context,
                "Screen scanner ON — open Pocket Option now",
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            ScreenScannerBus.publishError("Screen capture permission was cancelled")
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPerm) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg),
        ) {
            // FIXED TOP BAR — never moves or scrolls (logo glows GREEN when ON, RED when OFF)
            FixedTopBar(
                clockText = state.clockText,
                isGlowOn = state.isSystemGlowOn,
                boardEnabled = state.boardEnabled,
                onToggleBoard = viewModel::setBoardEnabled,
                showBackButton = state.destination !is AppDestination.Home,
                onBackClick = { viewModel.navigateBack() },
                onSettingsClick = { viewModel.openSettings() },
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                when (val dest = state.destination) {
                    AppDestination.Home -> {
                        HomeScreen(
                            state = state,
                            onSearchQueryChange = viewModel::onSearchQueryChanged,
                            onToggleBot = viewModel::setBotEnabled,
                            onAddPair = viewModel::addSymbolToWatchlist,
                            onRemovePair = viewModel::removeSymbolFromWatchlist,
                            onSelectTimeframe = viewModel::selectMainTimeframe,
                            onSelectFilter = viewModel::setSignalFilter,
                            onRowClick = viewModel::openDetails,
                            onOpenSettings = viewModel::openSettings,
                            onOpenHistory = viewModel::openHistory,
                            onRefreshAll = viewModel::triggerFullScan,
                            screenScannerState = screenScannerState,
                            hasOverlayPermission = hasOverlayPerm,
                            onRequestOverlayPermission = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"),
                                )
                                runCatching { overlayPermissionLauncher.launch(intent) }
                            },
                            onStartScreenScan = {
                                hasOverlayPerm = ScreenScannerService.canDrawOverlays(context)
                                if (!hasOverlayPerm) {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}"),
                                    )
                                    runCatching { overlayPermissionLauncher.launch(intent) }
                                } else {
                                    val mpManager = context.getSystemService(MediaProjectionManager::class.java)
                                    if (mpManager != null) {
                                        runCatching {
                                            screenCaptureLauncher.launch(mpManager.createScreenCaptureIntent())
                                        }
                                    }
                                }
                            },
                            onStopScreenScan = {
                                ScreenScannerService.stop(context)
                            },
                        )
                    }

                    is AppDestination.Details -> {
                        val snap = state.detailSnapshot
                            ?: state.snapshots[dest.symbol]
                            ?: MarketSnapshot(symbol = dest.symbol, timeframe = state.detailTimeframe)
                        DetailsScreen(
                            symbol = dest.symbol,
                            selectedTimeframe = state.detailTimeframe,
                            snapshot = snap,
                            hasApiKey = state.hasApiKey,
                            isAutoScanning = false,
                            detailAutoScanCountdownSec = state.detailAutoScanCountdownSec,
                            activeApiKeyIndex = state.effectivePrimaryKeyIndex,
                            validApiKeyCount = state.validApiKeys.size,
                            readyApiKeyCount = state.readyApiKeyCount,
                            limitedApiKeyCount = state.limitedApiKeyCount,
                            apiKeyStatuses = (0 until 7).map { state.apiKeySlotStatus(it) },
                            lastFailoverFromKeyIndex = state.lastFailoverFromKeyIndex,
                            candleAnalysis1m = state.detailCandleAnalysis1m,
                            candleAnalysis5m = state.detailCandleAnalysis5m,
                            apiKeyError = state.apiKeyError,
                            expiryText = state.detailExpiryText,
                            expiryRemainingSec = state.detailExpiryRemainingSec,
                            onSelectTimeframe = viewModel::selectDetailTimeframe,
                            onScanNow = viewModel::scanDetailNow,
                            onBack = viewModel::navigateBack,
                        )
                    }

                    AppDestination.Settings -> {
                        SettingsScreen(
                            state = state,
                            hasNotificationPermission = hasNotifPerm,
                            onSaveApiKeys = viewModel::saveApiKeys,
                            onToggleSound = viewModel::setSoundEnabled,
                            onToggleNotifications = viewModel::setNotificationsEnabled,
                            onToggleVibration = viewModel::setVibrationEnabled,
                            onRequestNotificationPermission = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            onAddPair = viewModel::addSymbolToWatchlist,
                            onRemovePair = viewModel::removeSymbolFromWatchlist,
                            onBack = viewModel::navigateBack,
                        )
                    }

                    AppDestination.History -> {
                        SignalHistoryScreen(
                            history = state.signalHistory,
                            onClearHistory = viewModel::clearSignalHistory,
                            onOpenPair = viewModel::openDetails,
                            onBack = viewModel::navigateBack,
                        )
                    }
                }

                // Floating bottom-right corner: WhatsApp logo alone
                FloatingWhatsAppButton(
                    onWhatsAppClick = { MainActivity.openWhatsApp(context) },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 10.dp),
                )
            }
        }

        SplashOverlay(
            visible = showSplash,
            isGlowOn = state.isSystemGlowOn,
            settingsLoaded = state.settingsLoaded,
            isPinUnlocked = state.isPinUnlocked,
            onUnlockWithPin = viewModel::unlockWithPin,
            onDismiss = { showSplash = false },
        )
    }
}
