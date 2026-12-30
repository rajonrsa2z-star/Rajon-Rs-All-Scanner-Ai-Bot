package com.example.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ApiKeySlotStatus
import com.example.data.ScannerUiState
import com.example.data.SymbolCatalog
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningBg
import com.example.ui.theme.BuyBgTint
import com.example.ui.theme.BuyDeep
import com.example.ui.theme.BuyLight
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.HairlineDivider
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: ScannerUiState,
    hasNotificationPermission: Boolean,
    onSaveApiKeys: (List<String>) -> Unit,
    onToggleSound: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleVibration: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onAddPair: (String) -> Unit,
    onRemovePair: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    var apiKey1Draft by remember(state.apiKeys) { mutableStateOf(state.apiKeys.getOrNull(0).orEmpty()) }
    var apiKey2Draft by remember(state.apiKeys) { mutableStateOf(state.apiKeys.getOrNull(1).orEmpty()) }
    var apiKey3Draft by remember(state.apiKeys) { mutableStateOf(state.apiKeys.getOrNull(2).orEmpty()) }
    var apiKey4Draft by remember(state.apiKeys) { mutableStateOf(state.apiKeys.getOrNull(3).orEmpty()) }
    var apiKey5Draft by remember(state.apiKeys) { mutableStateOf(state.apiKeys.getOrNull(4).orEmpty()) }
    var apiKey6Draft by remember(state.apiKeys) { mutableStateOf(state.apiKeys.getOrNull(5).orEmpty()) }
    var apiKey7Draft by remember(state.apiKeys) { mutableStateOf(state.apiKeys.getOrNull(6).orEmpty()) }
    var showKey1 by remember { mutableStateOf(false) }
    var showKey2 by remember { mutableStateOf(false) }
    var showKey3 by remember { mutableStateOf(false) }
    var showKey4 by remember { mutableStateOf(false) }
    var showKey5 by remember { mutableStateOf(false) }
    var showKey6 by remember { mutableStateOf(false) }
    var showKey7 by remember { mutableStateOf(false) }
    var manualMarketDraft by remember { mutableStateOf("") }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = GoldAccent,
        unfocusedBorderColor = HairlineDivider,
        focusedContainerColor = ObsidianBg,
        unfocusedContainerColor = ObsidianBg,
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("settings_screen"),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 124.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "settings_heading") {
            Text(
                text = stringResource(R.string.label_settings_title).uppercase(),
                style = MonoCompactStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
                color = GoldAccent,
            )
        }

        if (!state.settingsSavedMessage.isNullOrBlank()) {
            item(key = "saved_toast") {
                val isErrMsg = state.settingsSavedMessage.contains("Invalid", ignoreCase = true)
                Surface(
                    color = if (isErrMsg) SellBgTint else BuyLight.copy(alpha = 0.14f),
                    border = BorderStroke(0.75.dp, (if (isErrMsg) SellLight else BuyLight).copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.settingsSavedMessage,
                        style = MonoCompactStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isErrMsg) SellLight else BuyLight,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Twelve Data multi API key section (auto failover across up to 7 keys)
        item(key = "api_key_card") {
            Surface(
                color = GraphiteRow,
                border = BorderStroke(0.75.dp, HairlineDivider),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Key,
                            contentDescription = null,
                            tint = GoldAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.label_api_key_section),
                            style = TextStyle(
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        val count = state.validApiKeys.size
                        Text(
                            text = "$count/7",
                            style = MonoTinyStyle.copy(
                                fontWeight = FontWeight.Bold,
                                color = if (count > 0) BuyLight else TextMuted,
                            ),
                            modifier = Modifier.testTag("api_key_count_text"),
                        )
                    }

                    val primaryIdx = state.effectivePrimaryKeyIndex
                    val limitedCount = state.limitedApiKeyCount

                    // Show explicit failover banner whenever a key hit limit and another took over
                    val failoverFrom = state.lastFailoverFromKeyIndex
                    if (failoverFrom != null && state.rateLimitedKeyIndices.isNotEmpty() && primaryIdx >= 0) {
                        val failoverMsg = if (limitedCount >= state.validApiKeys.size) {
                            "All saved keys LIMITED — waiting for cooldown reset"
                        } else {
                            "Auto failover: Key ${failoverFrom + 1} LIMITED -> Key ${primaryIdx + 1} ACTIVE"
                        }
                        Surface(
                            color = AmberWarningBg,
                            border = BorderStroke(0.75.dp, AmberWarning.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_key_failover_banner"),
                        ) {
                            Text(
                                text = failoverMsg,
                                style = MonoTinyStyle.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AmberWarning,
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }

                    if (!state.apiKeyError.isNullOrBlank() || state.hasInvalidApiKeyOnly) {
                        Surface(
                            color = SellBgTint,
                            border = BorderStroke(0.75.dp, SellLight.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("api_key_invalid_banner"),
                        ) {
                            Text(
                                text = "Invalid API Key — Bot stopped until a valid Twelve Data key is saved",
                                style = MonoTinyStyle.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SellLight,
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }

                    val keySlots = listOf(
                        Triple(0, "API Key 1 (Primary)", apiKey1Draft to showKey1),
                        Triple(1, "API Key 2", apiKey2Draft to showKey2),
                        Triple(2, "API Key 3", apiKey3Draft to showKey3),
                        Triple(3, "API Key 4", apiKey4Draft to showKey4),
                        Triple(4, "API Key 5", apiKey5Draft to showKey5),
                        Triple(5, "API Key 6", apiKey6Draft to showKey6),
                        Triple(6, "API Key 7", apiKey7Draft to showKey7),
                    )
                    keySlots.forEach { (slotIdx, label, valueAndShow) ->
                        val (value, visible) = valueAndShow
                        val slotStatus = state.apiKeySlotStatus(slotIdx)
                        val isActiveSlot = slotStatus == ApiKeySlotStatus.ACTIVE
                        val badgeBg = when (slotStatus) {
                            ApiKeySlotStatus.ACTIVE -> BuyBgTint
                            ApiKeySlotStatus.READY -> InfoCyan.copy(alpha = 0.14f)
                            ApiKeySlotStatus.LIMIT_SES -> AmberWarningBg
                            ApiKeySlotStatus.INVALID -> SellBgTint
                            ApiKeySlotStatus.EMPTY -> ObsidianBg
                        }
                        val badgeFg = when (slotStatus) {
                            ApiKeySlotStatus.ACTIVE -> BuyLight
                            ApiKeySlotStatus.READY -> InfoCyan
                            ApiKeySlotStatus.LIMIT_SES -> AmberWarning
                            ApiKeySlotStatus.INVALID -> SellLight
                            ApiKeySlotStatus.EMPTY -> TextMuted
                        }
                        val badgeBorder = when (slotStatus) {
                            ApiKeySlotStatus.ACTIVE -> BuyLight.copy(alpha = 0.65f)
                            ApiKeySlotStatus.READY -> InfoCyan.copy(alpha = 0.45f)
                            ApiKeySlotStatus.LIMIT_SES -> AmberWarning.copy(alpha = 0.65f)
                            ApiKeySlotStatus.INVALID -> SellLight.copy(alpha = 0.7f)
                            ApiKeySlotStatus.EMPTY -> HairlineDivider
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = label,
                                    style = MonoTinyStyle.copy(
                                        fontWeight = if (isActiveSlot) FontWeight.Bold else FontWeight.SemiBold,
                                    ),
                                    color = if (isActiveSlot) TextPrimary else TextSecondary,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(badgeBg)
                                        .border(0.6.dp, badgeBorder, RoundedCornerShape(3.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                        .testTag("api_key_badge_${slotIdx + 1}"),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(badgeFg),
                                    )
                                    Text(
                                        text = slotStatus.label,
                                        style = MonoTinyStyle.copy(
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeFg,
                                        ),
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = value,
                                onValueChange = { updated ->
                                    when (slotIdx) {
                                        0 -> apiKey1Draft = updated
                                        1 -> apiKey2Draft = updated
                                        2 -> apiKey3Draft = updated
                                        3 -> apiKey4Draft = updated
                                        4 -> apiKey5Draft = updated
                                        5 -> apiKey6Draft = updated
                                        6 -> apiKey7Draft = updated
                                    }
                                },
                                singleLine = true,
                                placeholder = {
                                    Text(
                                        text = stringResource(R.string.label_api_key_hint),
                                        style = MonoCompactStyle,
                                        color = TextMuted,
                                    )
                                },
                                textStyle = TextStyle(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.5.sp,
                                    color = TextPrimary,
                                ),
                                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            when (slotIdx) {
                                                0 -> showKey1 = !showKey1
                                                1 -> showKey2 = !showKey2
                                                2 -> showKey3 = !showKey3
                                                3 -> showKey4 = !showKey4
                                                4 -> showKey5 = !showKey5
                                                5 -> showKey6 = !showKey6
                                                6 -> showKey7 = !showKey7
                                            }
                                        },
                                        modifier = Modifier.testTag("toggle_api_key_visibility_${slotIdx + 1}"),
                                    ) {
                                        Icon(
                                            imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = if (visible) "Hide key ${slotIdx + 1}" else "Show key ${slotIdx + 1}",
                                            tint = TextSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("api_key_input_${slotIdx + 1}"),
                            )
                        }
                    }

                    Text(
                        text = "Encrypted on this device (7 slots). Live status shows ACTIVE, READY, or LIMITED with auto failover.",
                        style = MonoTinyStyle,
                        color = TextMuted,
                    )
                    Button(
                        onClick = {
                            onSaveApiKeys(
                                listOf(
                                    apiKey1Draft,
                                    apiKey2Draft,
                                    apiKey3Draft,
                                    apiKey4Draft,
                                    apiKey5Draft,
                                    apiKey6Draft,
                                    apiKey7Draft,
                                )
                            )
                        },
                        shape = RoundedCornerShape(5.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GoldAccent,
                            contentColor = ObsidianBg,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_api_key_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.label_save_key),
                            style = MonoCompactStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ObsidianBg),
                        )
                    }
                }
            }
        }

        // Independent alert switches: Sound ON/OFF, Notification ON/OFF, Vibration ON/OFF
        item(key = "notif_card") {
            Surface(
                color = GraphiteRow,
                border = BorderStroke(0.75.dp, HairlineDivider),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notif_card"),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // 1. Sound ON/OFF
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VolumeUp,
                            contentDescription = stringResource(R.string.label_sound_toggle),
                            tint = if (state.soundEnabled) GoldAccent else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${stringResource(R.string.label_sound_toggle)} ${if (state.soundEnabled) "ON" else "OFF"}",
                            style = TextStyle(
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.soundEnabled,
                            onCheckedChange = onToggleSound,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBg,
                                checkedTrackColor = GoldAccent,
                            ),
                            modifier = Modifier.testTag("sound_switch"),
                        )
                    }

                    // 2. Notification ON/OFF
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Notifications,
                            contentDescription = stringResource(R.string.label_notifications_toggle),
                            tint = if (state.notificationsEnabled) GoldAccent else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${stringResource(R.string.label_notifications_toggle)} ${if (state.notificationsEnabled) "ON" else "OFF"}",
                            style = TextStyle(
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.notificationsEnabled,
                            onCheckedChange = onToggleNotifications,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBg,
                                checkedTrackColor = GoldAccent,
                            ),
                            modifier = Modifier.testTag("notifications_switch"),
                        )
                    }

                    // 3. Vibration ON/OFF
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Vibration,
                            contentDescription = stringResource(R.string.label_vibration_toggle),
                            tint = if (state.vibrationEnabled) GoldAccent else TextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${stringResource(R.string.label_vibration_toggle)} ${if (state.vibrationEnabled) "ON" else "OFF"}",
                            style = TextStyle(
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = state.vibrationEnabled,
                            onCheckedChange = onToggleVibration,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBg,
                                checkedTrackColor = GoldAccent,
                            ),
                            modifier = Modifier.testTag("vibration_switch"),
                        )
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                        OutlinedButton(
                            onClick = onRequestNotificationPermission,
                            border = BorderStroke(1.dp, GoldAccent),
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("request_notification_permission_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.label_request_permission),
                                style = MonoCompactStyle.copy(fontWeight = FontWeight.Bold),
                                color = GoldAccent,
                            )
                        }
                    }
                }
            }
        }

        // Active Watchlist Quick Manage + Manual Add + All Market list
        item(key = "watchlist_manage") {
            val activeSet = state.orderedSymbols.toSet()
            Surface(
                color = GraphiteRow,
                border = BorderStroke(0.75.dp, HairlineDivider),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_watchlist_card"),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "WATCHLIST PAIRS (XAUUSD PIN • DXY #2 • BTC #3)",
                        style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                        color = TextMuted,
                    )

                    // Manual market add input + ADD button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = manualMarketDraft,
                            onValueChange = { manualMarketDraft = it },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = "Add market (e.g. NZDUSD, USOIL, US30)",
                                    style = MonoTinyStyle.copy(fontSize = 10.sp),
                                    color = TextMuted,
                                )
                            },
                            trailingIcon = if (manualMarketDraft.isNotEmpty()) {
                                {
                                    IconButton(
                                        onClick = { manualMarketDraft = "" },
                                        modifier = Modifier.testTag("settings_clear_market_input"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = stringResource(R.string.cd_clear_search),
                                            tint = TextSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            } else null,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.5.sp,
                                color = TextPrimary,
                            ),
                            colors = fieldColors,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_add_market_input"),
                        )
                        val normalizedInput = SymbolCatalog.canonical(manualMarketDraft)
                        val alreadyAdded = normalizedInput.isNotEmpty() && activeSet.contains(normalizedInput)
                        val canManualAdd = normalizedInput.length in 3..10 && !alreadyAdded
                        Button(
                            onClick = {
                                if (canManualAdd) {
                                    onAddPair(normalizedInput)
                                    manualMarketDraft = ""
                                }
                            },
                            enabled = canManualAdd,
                            shape = RoundedCornerShape(5.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = GoldAccent,
                                contentColor = ObsidianBg,
                                disabledContainerColor = HairlineDivider,
                                disabledContentColor = TextMuted,
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_add_market_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.cd_add_pair),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (alreadyAdded) "ADDED" else "ADD",
                                style = MonoCompactStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                    val normalizedDraft = SymbolCatalog.canonical(manualMarketDraft)
                    if (normalizedDraft.isNotEmpty() && activeSet.contains(normalizedDraft)) {
                        Text(
                            text = "$normalizedDraft — Already Added (Already in market)",
                            style = MonoTinyStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = AmberWarning,
                            modifier = Modifier.testTag("settings_already_added_text"),
                        )
                    }

                    // Active watchlist chips (tap close/cross to remove)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        state.orderedSymbols.forEach { sym ->
                            val isPinnedGold = sym == SymbolCatalog.PINNED_GOLD
                            val isFixedDxy = sym == SymbolCatalog.SECOND_DXY
                            val isFixedBtc = sym == SymbolCatalog.THIRD_BTC
                            val isProtected = isPinnedGold || isFixedDxy || isFixedBtc
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ObsidianBg)
                                    .border(0.5.dp, if (isPinnedGold) GoldAccent.copy(alpha = 0.55f) else HairlineDivider, RoundedCornerShape(4.dp))
                                    .then(
                                        if (isProtected) Modifier else Modifier.clickable { onRemovePair(sym) }
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                                    .testTag("settings_active_chip_$sym"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = sym,
                                    style = MonoCompactStyle,
                                    color = if (isPinnedGold) GoldAccent else TextPrimary,
                                )
                                if (isPinnedGold) {
                                    Text(
                                        text = "PIN",
                                        style = MonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                        color = GoldAccent,
                                    )
                                } else if (isFixedDxy || isFixedBtc) {
                                    Text(
                                        text = if (isFixedDxy) "#2" else "#3",
                                        style = MonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                        color = TextSecondary,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_remove_pair),
                                        tint = SellLight,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)

                    // All Market name list (filterable via manual input, add or close/cross any market)
                    val filteredCatalog = remember(manualMarketDraft) {
                        val q = manualMarketDraft.trim().lowercase()
                        if (q.isEmpty()) {
                            SymbolCatalog.ALL_PAIRS
                        } else {
                            SymbolCatalog.search(q)
                        }
                    }
                    Text(
                        text = "ALL MARKET (${filteredCatalog.size})",
                        style = MonoTinyStyle.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp),
                        color = GoldAccent,
                        modifier = Modifier.testTag("settings_all_market_header"),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .background(ObsidianBg)
                            .border(0.5.dp, HairlineDivider, RoundedCornerShape(5.dp))
                            .testTag("settings_all_market_list"),
                    ) {
                        if (filteredCatalog.isEmpty()) {
                            Text(
                                text = "No built-in match — tap ADD above to add custom symbol",
                                style = MonoTinyStyle.copy(fontSize = 10.sp),
                                color = TextMuted,
                                modifier = Modifier.padding(10.dp),
                            )
                        } else {
                            filteredCatalog.forEachIndexed { idx, item ->
                                val isPinnedGold = item.symbol == SymbolCatalog.PINNED_GOLD
                                val isFixedDxy = item.symbol == SymbolCatalog.SECOND_DXY
                                val isFixedBtc = item.symbol == SymbolCatalog.THIRD_BTC
                                val isProtected = isPinnedGold || isFixedDxy || isFixedBtc
                                val isAdded = activeSet.contains(item.symbol)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .padding(start = 10.dp, end = 4.dp)
                                        .testTag("all_market_row_${item.symbol}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.symbol,
                                            style = MonoPriceStyle.copy(
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isPinnedGold) GoldAccent else TextPrimary,
                                            ),
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = item.displayName,
                                            style = TextStyle(
                                                fontFamily = SpaceGroteskFontFamily,
                                                fontSize = 10.5.sp,
                                                color = TextSecondary,
                                            ),
                                            maxLines = 1,
                                        )
                                    }
                                    if (isProtected) {
                                        Text(
                                            text = when {
                                                isPinnedGold -> "PIN • Already Added"
                                                isFixedDxy -> "#2 • Already Added"
                                                else -> "#3 • Already Added"
                                            },
                                            style = MonoTinyStyle.copy(
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isPinnedGold) GoldAccent else TextSecondary,
                                            ),
                                            modifier = Modifier
                                                .padding(end = 10.dp)
                                                .testTag("all_market_already_added_${item.symbol}"),
                                        )
                                    } else if (isAdded) {
                                        Text(
                                            text = "Already Added",
                                            style = MonoTinyStyle.copy(
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = GoldAccent,
                                            ),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(GraphiteRow)
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                                .testTag("all_market_already_added_${item.symbol}"),
                                        )
                                        IconButton(
                                            onClick = { onRemovePair(item.symbol) },
                                            modifier = Modifier.testTag("all_market_close_${item.symbol}"),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = stringResource(R.string.cd_remove_pair),
                                                tint = SellLight,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else {
                                        IconButton(
                                            onClick = { onAddPair(item.symbol) },
                                            modifier = Modifier.testTag("all_market_add_${item.symbol}"),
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
                                if (idx < filteredCatalog.lastIndex) {
                                    HorizontalDivider(thickness = 0.5.dp, color = HairlineDivider)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
