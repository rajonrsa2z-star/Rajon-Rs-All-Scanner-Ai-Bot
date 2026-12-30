package com.example.data

/**
 * Holds newly triggered BUY/SELL signals for 10 seconds so brief market ticks
 * do not make an active signal and its ranked position disappear immediately.
 */
class SignalHoldTracker(
    private val holdDurationMs: Long = HOLD_DURATION_MS,
) {
    companion object {
        const val HOLD_DURATION_MS = 10_000L
    }

    private data class Key(
        val symbol: String,
        val timeframe: Timeframe,
    )

    private data class HoldEntry(
        val heldSnapshot: MarketSnapshot,
        val latestRawSnapshot: MarketSnapshot,
        val holdUntilMillis: Long,
    )

    private val entries = HashMap<Key, HoldEntry>()
    private val lock = Any()

    fun applyHold(rawSnapshot: MarketSnapshot, nowMillis: Long): MarketSnapshot {
        if (!rawSnapshot.hasData) return rawSnapshot
        val key = Key(SymbolCatalog.normalize(rawSnapshot.symbol), rawSnapshot.timeframe)
        synchronized(lock) {
            val existing = entries[key]
            val isIncomingSignal = rawSnapshot.signal == SignalType.BUY || rawSnapshot.signal == SignalType.SELL

            if (existing == null) {
                if (!isIncomingSignal) {
                    return rawSnapshot.copy(holdUntilMillis = 0L)
                }
                val holdUntil = nowMillis + holdDurationMs
                val held = rawSnapshot.copy(holdUntilMillis = holdUntil)
                entries[key] = HoldEntry(
                    heldSnapshot = held,
                    latestRawSnapshot = rawSnapshot.copy(holdUntilMillis = 0L),
                    holdUntilMillis = holdUntil,
                )
                return held
            }

            // Hold window has already elapsed
            if (nowMillis >= existing.holdUntilMillis) {
                if (!isIncomingSignal) {
                    entries.remove(key)
                    return rawSnapshot.copy(holdUntilMillis = 0L)
                }
                val wasContinuousSameSignal = existing.latestRawSnapshot.signal == rawSnapshot.signal
                val holdUntil = if (wasContinuousSameSignal) {
                    existing.holdUntilMillis
                } else {
                    nowMillis + holdDurationMs
                }
                val updated = rawSnapshot.copy(
                    holdUntilMillis = if (nowMillis < holdUntil) holdUntil else 0L
                )
                entries[key] = HoldEntry(
                    heldSnapshot = updated,
                    latestRawSnapshot = rawSnapshot.copy(holdUntilMillis = 0L),
                    holdUntilMillis = holdUntil,
                )
                return updated
            }

            // Inside active 10-second hold window
            return when {
                isIncomingSignal && rawSnapshot.signal != existing.heldSnapshot.signal -> {
                    val holdUntil = nowMillis + holdDurationMs
                    val held = rawSnapshot.copy(holdUntilMillis = holdUntil)
                    entries[key] = HoldEntry(
                        heldSnapshot = held,
                        latestRawSnapshot = rawSnapshot.copy(holdUntilMillis = 0L),
                        holdUntilMillis = holdUntil,
                    )
                    held
                }
                isIncomingSignal && rawSnapshot.signal == existing.heldSnapshot.signal -> {
                    val bestHeld = if (rawSnapshot.score >= existing.heldSnapshot.score) {
                        rawSnapshot.copy(holdUntilMillis = existing.holdUntilMillis)
                    } else {
                        mergeLiveTelemetryIntoHeld(
                            held = existing.heldSnapshot,
                            live = rawSnapshot,
                            holdUntilMillis = existing.holdUntilMillis,
                        )
                    }
                    entries[key] = existing.copy(
                        heldSnapshot = bestHeld,
                        latestRawSnapshot = rawSnapshot.copy(holdUntilMillis = 0L),
                    )
                    bestHeld
                }
                else -> {
                    // Signal dropped to WAIT before 10s expired: hold signal & score while updating live price/candles
                    val heldView = mergeLiveTelemetryIntoHeld(
                        held = existing.heldSnapshot,
                        live = rawSnapshot,
                        holdUntilMillis = existing.holdUntilMillis,
                    )
                    entries[key] = existing.copy(
                        heldSnapshot = heldView,
                        latestRawSnapshot = rawSnapshot.copy(holdUntilMillis = 0L),
                    )
                    heldView
                }
            }
        }
    }

    /**
     * Releases holds whose 10-second window has finished.
     * If the underlying live market has returned to WAIT, the entry is removed and the WAIT snapshot is returned.
     * If the underlying live market is still BUY/SELL, the hold timer clears without re-triggering a new 10s hold.
     */
    fun releaseExpired(nowMillis: Long): List<MarketSnapshot> {
        synchronized(lock) {
            if (entries.isEmpty()) return emptyList()
            val released = mutableListOf<MarketSnapshot>()
            val it = entries.entries.iterator()
            while (it.hasNext()) {
                val mapEntry = it.next()
                val entry = mapEntry.value
                if (nowMillis >= entry.holdUntilMillis) {
                    val raw = entry.latestRawSnapshot.copy(holdUntilMillis = 0L)
                    if (raw.signal == SignalType.WAIT) {
                        released.add(raw)
                        it.remove()
                    } else if (entry.heldSnapshot.holdUntilMillis != 0L) {
                        released.add(raw)
                        mapEntry.setValue(
                            entry.copy(heldSnapshot = raw)
                        )
                    }
                }
            }
            return released
        }
    }

    fun clearSymbol(symbol: String) {
        val norm = SymbolCatalog.normalize(symbol)
        synchronized(lock) {
            entries.keys.removeAll { it.symbol == norm }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    private fun mergeLiveTelemetryIntoHeld(
        held: MarketSnapshot,
        live: MarketSnapshot,
        holdUntilMillis: Long,
    ): MarketSnapshot = live.copy(
        signal = held.signal,
        score = held.score,
        entry = held.entry,
        tp = held.tp,
        sl = held.sl,
        reason = held.reason,
        conditions = held.conditions,
        holdUntilMillis = holdUntilMillis,
    )
}
