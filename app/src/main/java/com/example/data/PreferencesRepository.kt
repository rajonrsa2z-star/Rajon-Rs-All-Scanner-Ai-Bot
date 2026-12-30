package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.scannerDataStore by preferencesDataStore(name = "rajon_fx_scanner_prefs")

data class PersistedSettings(
    val apiKeys: List<String>,
    val boardEnabled: Boolean,
    val botEnabled: Boolean,
    val watchlist: List<String>,
    val notificationsEnabled: Boolean,
    val soundEnabled: Boolean,
    val vibrationEnabled: Boolean,
    val isPinUnlocked: Boolean,
    val signalHistory: List<SignalHistoryItem>,
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val API_KEY_LEGACY = stringPreferencesKey("twelve_data_api_key")
        val API_KEY_1 = stringPreferencesKey("twelve_data_api_key_1")
        val API_KEY_2 = stringPreferencesKey("twelve_data_api_key_2")
        val API_KEY_3 = stringPreferencesKey("twelve_data_api_key_3")
        val API_KEY_4 = stringPreferencesKey("twelve_data_api_key_4")
        val API_KEY_5 = stringPreferencesKey("twelve_data_api_key_5")
        val API_KEY_6 = stringPreferencesKey("twelve_data_api_key_6")
        val API_KEY_7 = stringPreferencesKey("twelve_data_api_key_7")
        val BOARD_ENABLED = booleanPreferencesKey("board_enabled")
        val BOT_ENABLED = booleanPreferencesKey("bot_enabled")
        val WATCHLIST = stringPreferencesKey("watchlist_csv")
        val WATCHLIST_V4_MIGRATED = booleanPreferencesKey("watchlist_v4_migrated")
        val WATCHLIST_V5_MIGRATED = booleanPreferencesKey("watchlist_v5_migrated")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
        val PIN_UNLOCKED = booleanPreferencesKey("pin_unlocked_v1")
        val SIGNAL_HISTORY_JSON = stringPreferencesKey("signal_history_json_v1")
    }

    val settingsFlow: Flow<PersistedSettings> = context.scannerDataStore.data.map { prefs ->
        val rawList = prefs[Keys.WATCHLIST]
        val v5Migrated = prefs[Keys.WATCHLIST_V5_MIGRATED] ?: false
        val parsedList = if (rawList.isNullOrBlank()) {
            SymbolCatalog.DEFAULT_WATCHLIST
        } else {
            val saved = rawList.split(",")
                .map { SymbolCatalog.normalize(it) }
                .filter { it.isNotEmpty() && it != SymbolCatalog.PINNED_GOLD }
                .distinct()
            if (!v5Migrated) {
                (saved + SymbolCatalog.ADDED_DEFAULTS_V5).distinct()
            } else {
                saved
            }
        }

        // Load 7 encrypted Twelve Data keys (migrating legacy single key into Slot 1 if present)
        val rawLegacy = prefs[Keys.API_KEY_LEGACY].orEmpty()
        val legacyKey = if (rawLegacy.startsWith("enc:")) SecureCrypto.decrypt(rawLegacy) else rawLegacy.trim()
        val key1 = prefs[Keys.API_KEY_1]?.let { SecureCrypto.decrypt(it) }.orEmpty().ifBlank { legacyKey }
        val key2 = prefs[Keys.API_KEY_2]?.let { SecureCrypto.decrypt(it) }.orEmpty()
        val key3 = prefs[Keys.API_KEY_3]?.let { SecureCrypto.decrypt(it) }.orEmpty()
        val key4 = prefs[Keys.API_KEY_4]?.let { SecureCrypto.decrypt(it) }.orEmpty()
        val key5 = prefs[Keys.API_KEY_5]?.let { SecureCrypto.decrypt(it) }.orEmpty()
        val key6 = prefs[Keys.API_KEY_6]?.let { SecureCrypto.decrypt(it) }.orEmpty()
        val key7 = prefs[Keys.API_KEY_7]?.let { SecureCrypto.decrypt(it) }.orEmpty()

        PersistedSettings(
            apiKeys = listOf(key1, key2, key3, key4, key5, key6, key7),
            boardEnabled = prefs[Keys.BOARD_ENABLED] ?: true,
            botEnabled = prefs[Keys.BOT_ENABLED] ?: true,
            watchlist = parsedList,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            soundEnabled = prefs[Keys.SOUND_ENABLED] ?: false,
            vibrationEnabled = prefs[Keys.VIBRATION_ENABLED] ?: false,
            isPinUnlocked = prefs[Keys.PIN_UNLOCKED] ?: false,
            signalHistory = decodeHistory(prefs[Keys.SIGNAL_HISTORY_JSON].orEmpty()),
        )
    }

    suspend fun saveApiKeys(keys: List<String>) {
        val slots = List(7) { idx -> keys.getOrNull(idx)?.trim().orEmpty() }
        val keyPrefs = listOf(
            Keys.API_KEY_1,
            Keys.API_KEY_2,
            Keys.API_KEY_3,
            Keys.API_KEY_4,
            Keys.API_KEY_5,
            Keys.API_KEY_6,
            Keys.API_KEY_7,
        )
        context.scannerDataStore.edit { prefs ->
            keyPrefs.forEachIndexed { idx, prefKey ->
                val value = slots[idx]
                prefs[prefKey] = if (value.isEmpty()) "" else SecureCrypto.encrypt(value)
            }
            prefs.remove(Keys.API_KEY_LEGACY)
        }
    }

    suspend fun saveBoardEnabled(enabled: Boolean) {
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.BOARD_ENABLED] = enabled
        }
    }

    suspend fun saveBotEnabled(enabled: Boolean) {
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.BOT_ENABLED] = enabled
        }
    }

    suspend fun saveWatchlist(watchlist: List<String>) {
        val cleaned = watchlist
            .map { SymbolCatalog.normalize(it) }
            .filter { it.isNotEmpty() && it != SymbolCatalog.PINNED_GOLD }
            .distinct()
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.WATCHLIST] = cleaned.joinToString(",")
            prefs[Keys.WATCHLIST_V4_MIGRATED] = true
            prefs[Keys.WATCHLIST_V5_MIGRATED] = true
        }
    }

    suspend fun saveNotificationsEnabled(enabled: Boolean) {
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun saveSoundEnabled(enabled: Boolean) {
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.SOUND_ENABLED] = enabled
        }
    }

    suspend fun saveVibrationEnabled(enabled: Boolean) {
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.VIBRATION_ENABLED] = enabled
        }
    }

    suspend fun savePinUnlocked(unlocked: Boolean) {
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.PIN_UNLOCKED] = unlocked
        }
    }

    suspend fun saveSignalHistory(items: List<SignalHistoryItem>) {
        val encoded = encodeHistory(items.take(100))
        context.scannerDataStore.edit { prefs ->
            prefs[Keys.SIGNAL_HISTORY_JSON] = encoded
        }
    }

    private fun encodeHistory(items: List<SignalHistoryItem>): String {
        val arr = org.json.JSONArray()
        for (item in items) {
            val obj = org.json.JSONObject().apply {
                put("id", item.id)
                put("symbol", item.symbol)
                put("tf", item.timeframeLabel)
                put("sig", item.signal.name)
                put("score", item.score)
                put("entry", item.entry)
                put("tp", item.tp)
                put("sl", item.sl)
                put("ts", item.createdAtMillis)
                put("out", item.outcome.name)
                item.resolvedPrice?.let { put("resPx", it) }
                item.resolvedAtMillis?.let { put("resTs", it) }
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun decodeHistory(raw: String): List<SignalHistoryItem> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val sig = runCatching { SignalType.valueOf(obj.optString("sig")) }.getOrNull() ?: continue
                    val out = runCatching { SignalOutcome.valueOf(obj.optString("out")) }.getOrDefault(SignalOutcome.PENDING)
                    val resPx = if (obj.has("resPx")) obj.optDouble("resPx").takeIf { !it.isNaN() } else null
                    val resTs = if (obj.has("resTs")) obj.optLong("resTs").takeIf { it > 0L } else null
                    add(
                        SignalHistoryItem(
                            id = obj.optString("id"),
                            symbol = obj.optString("symbol"),
                            timeframeLabel = obj.optString("tf"),
                            signal = sig,
                            score = obj.optInt("score"),
                            entry = obj.optDouble("entry"),
                            tp = obj.optDouble("tp"),
                            sl = obj.optDouble("sl"),
                            createdAtMillis = obj.optLong("ts"),
                            outcome = out,
                            resolvedPrice = resPx,
                            resolvedAtMillis = resTs,
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
