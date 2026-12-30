package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.BuyDeep
import com.example.ui.theme.BuyLight
import com.example.ui.theme.GoldAccent
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteRow
import com.example.ui.theme.HairlineDivider
import com.example.ui.theme.MonoCompactStyle
import com.example.ui.theme.MonoPriceStyle
import com.example.ui.theme.MonoTinyStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SellDeep
import com.example.ui.theme.SellLight
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SplashOverlay(
    visible: Boolean,
    isGlowOn: Boolean,
    settingsLoaded: Boolean,
    isPinUnlocked: Boolean,
    onUnlockWithPin: (String) -> Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(durationMillis = 360)),
        modifier = modifier,
    ) {
        var introStarted by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { introStarted = true }

        var pinInput by remember { mutableStateOf("") }
        var pinError by remember { mutableStateOf(false) }
        val requiresPin = settingsLoaded && !isPinUnlocked

        val introRamp by animateFloatAsState(
            targetValue = if (introStarted) 1f else 0f,
            animationSpec = tween(durationMillis = 1_800, easing = FastOutSlowInEasing),
            label = "splash_intro_ramp",
        )
        val pulseTransition = rememberInfiniteTransition(label = "splash_glow_pulse")
        val glowCycle by pulseTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2_400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "splash_glow_cycle",
        )

        val lightTone = if (isGlowOn) BuyLight else SellLight
        val deepTone = if (isGlowOn) BuyDeep else SellDeep
        val combinedFactor = (introRamp * glowCycle).let { it * it }.coerceIn(0f, 1f)
        val glowColor = lerp(lightTone, deepTone, combinedFactor)
        val glowAlpha = 0.10f + combinedFactor * 0.90f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .then(
                    if (isPinUnlocked && settingsLoaded) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss,
                        )
                    } else {
                        Modifier
                    }
                )
                .testTag("splash_screen"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                val logoBoxSize = if (requiresPin) 112.dp else 136.dp
                val logoImageSize = if (requiresPin) 80.dp else 96.dp
                Box(
                    modifier = Modifier
                        .size(logoBoxSize)
                        .drawBehind {
                            val radius = size.minDimension * (0.42f + combinedFactor * 0.16f)
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        glowColor.copy(alpha = glowAlpha),
                                        glowColor.copy(alpha = glowAlpha * 0.35f),
                                        Color.Transparent,
                                    ),
                                    center = center,
                                    radius = radius * 1.25f,
                                ),
                                radius = radius * 1.25f,
                                center = center,
                            )
                        }
                        .testTag("splash_logo"),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = painterResource(R.drawable.img_default_logo),
                        contentDescription = stringResource(R.string.cd_app_logo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(logoImageSize)
                            .clip(CircleShape)
                            .background(Color.Black)
                            .border(2.dp, glowColor.copy(alpha = (0.10f + combinedFactor * 0.90f)), CircleShape),
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.label_developer_credit),
                    style = MonoCompactStyle.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                    ),
                    color = GoldAccent,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("splash_developer_credit"),
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )

                if (requiresPin) {
                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = GoldAccent,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stringResource(R.string.label_pin_title),
                            style = MonoTinyStyle.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.9.sp,
                            ),
                            color = TextPrimary,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 6-digit PIN dots indicator
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.testTag("pin_dots_row"),
                    ) {
                        for (i in 0 until 6) {
                            val filled = i < pinInput.length
                            val dotColor = when {
                                pinError -> SellLight
                                filled -> GoldAccent
                                else -> GraphiteElevated
                            }
                            val borderColor = when {
                                pinError -> SellLight
                                filled -> GoldAccent
                                else -> HairlineDivider
                            }
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .border(1.2.dp, borderColor, CircleShape),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = if (pinError) stringResource(R.string.label_pin_error) else "Enter 6-digit access PIN",
                        style = MonoTinyStyle.copy(
                            fontSize = 10.sp,
                            fontWeight = if (pinError) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (pinError) SellLight else TextMuted,
                        modifier = Modifier.testTag("pin_status_text"),
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    val handleDigit: (String) -> Unit = { digit ->
                        if (pinInput.length < 6) {
                            pinError = false
                            val nextPin = pinInput + digit
                            pinInput = nextPin
                            if (nextPin.length == 6) {
                                if (onUnlockWithPin(nextPin)) {
                                    pinInput = ""
                                    onDismiss()
                                } else {
                                    pinError = true
                                    pinInput = ""
                                }
                            }
                        }
                    }

                    // 3x4 PIN Keypad with >=48dp accessible touch targets
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.testTag("pin_keypad"),
                    ) {
                        val rows = listOf(
                            listOf("1", "2", "3"),
                            listOf("4", "5", "6"),
                            listOf("7", "8", "9"),
                            listOf("C", "0", "DEL"),
                        )
                        rows.forEach { rowKeys ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                rowKeys.forEach { key ->
                                    PinPadButton(
                                        key = key,
                                        onClick = {
                                            when (key) {
                                                "C" -> {
                                                    pinInput = ""
                                                    pinError = false
                                                }
                                                "DEL" -> {
                                                    if (pinInput.isNotEmpty()) {
                                                        pinInput = pinInput.dropLast(1)
                                                        pinError = false
                                                    }
                                                }
                                                else -> handleDigit(key)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinPadButton(
    key: String,
    onClick: () -> Unit,
) {
    val isAction = key == "C" || key == "DEL"
    Surface(
        color = if (isAction) GraphiteElevated else GraphiteRow,
        border = BorderStroke(0.75.dp, HairlineDivider),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .width(72.dp)
            .height(50.dp)
            .clickable(onClick = onClick)
            .testTag("pin_key_$key"),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            if (key == "DEL") {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                    contentDescription = "Backspace",
                    tint = GoldAccent,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                Text(
                    text = key,
                    style = MonoPriceStyle.copy(
                        fontSize = if (isAction) 13.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = if (isAction) SellLight else TextPrimary,
                )
            }
        }
    }
}
