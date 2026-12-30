package com.example.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.MarketSnapshot
import com.example.data.SignalType
import com.example.data.formatPrice

class SignalNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "fx_signal_alerts_silent"
        const val EXTRA_SIGNAL_SYMBOL = "extra_signal_symbol"
        const val EXTRA_SIGNAL_TIMEFRAME = "extra_signal_timeframe"
        const val EXTRA_SIGNAL_DIRECTION = "extra_signal_direction"
        const val EXTRA_SIGNAL_SCORE = "extra_signal_score"
        const val EXTRA_SIGNAL_ENTRY = "extra_signal_entry"
        const val EXTRA_SIGNAL_TP = "extra_signal_tp"
        const val EXTRA_SIGNAL_SL = "extra_signal_sl"
        const val EXTRA_SIGNAL_REASON = "extra_signal_reason"
    }

    init {
        createChannel()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                enableVibration(false)
                vibrationPattern = null
                setSound(null, null)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun playAlertSound() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val ringtone = uri?.let { RingtoneManager.getRingtone(context, it) }
            if (ringtone != null) {
                ringtone.play()
            } else {
                ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90).apply {
                    startTone(ToneGenerator.TONE_PROP_BEEP2, 320)
                }
            }
        }.onFailure {
            runCatching {
                ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90).startTone(ToneGenerator.TONE_PROP_BEEP2, 320)
            }
        }
    }

    fun triggerVibration() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                val pattern = longArrayOf(0L, 220L, 90L, 300L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(pattern, -1)
                }
            }
        }
    }

    fun triggerStrongSignalAlert(
        soundEnabled: Boolean,
        vibrationEnabled: Boolean,
    ) {
        if (soundEnabled) playAlertSound()
        if (vibrationEnabled) triggerVibration()
    }

    fun notifyNewSignal(snapshot: MarketSnapshot) {
        if (snapshot.signal == SignalType.WAIT) return
        if (!canPostNotifications()) return

        val arrow = if (snapshot.signal == SignalType.BUY) "▲" else "▼"
        val title = "$arrow ${snapshot.symbol} ${snapshot.timeframe.label} ${snapshot.signal.poDirectionLabel} (${snapshot.signal.poActionLabel} ${snapshot.score}%)"
        val body = buildString {
            append("EXP ${snapshot.timeframe.label} • Entry ${formatPrice(snapshot.entry, snapshot.symbol)}")
            append(" • TP ${formatPrice(snapshot.tp, snapshot.symbol)}")
            append(" • SL ${formatPrice(snapshot.sl, snapshot.symbol)}")
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SIGNAL_SYMBOL, snapshot.symbol)
            putExtra(EXTRA_SIGNAL_TIMEFRAME, snapshot.timeframe.label)
            putExtra(EXTRA_SIGNAL_DIRECTION, snapshot.signal.name)
            putExtra(EXTRA_SIGNAL_SCORE, snapshot.score)
            snapshot.entry?.let { putExtra(EXTRA_SIGNAL_ENTRY, it) }
            snapshot.tp?.let { putExtra(EXTRA_SIGNAL_TP, it) }
            snapshot.sl?.let { putExtra(EXTRA_SIGNAL_SL, it) }
            putExtra(EXTRA_SIGNAL_REASON, snapshot.reason)
        }
        val requestCode = (snapshot.symbol + snapshot.timeframe.label).hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_signal)
            .setSubText(context.getString(R.string.app_name))
            .setContentTitle("${context.getString(R.string.app_name)} • $title")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$body\n${snapshot.reason}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(true)
            .setSound(null)
            .setVibrate(null)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify((snapshot.symbol + snapshot.timeframe.label).hashCode(), notification)
        }
    }
}
