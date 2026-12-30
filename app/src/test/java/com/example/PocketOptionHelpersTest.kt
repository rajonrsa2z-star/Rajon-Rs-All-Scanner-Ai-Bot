package com.example

import com.example.data.MarketSnapshot
import com.example.data.PoMarketCategory
import com.example.data.ScannerUiState
import com.example.data.SignalFilter
import com.example.data.SignalType
import com.example.data.SymbolCatalog
import com.example.data.Timeframe
import com.example.data.formatCandleCountdown
import com.example.data.pocketOptionEntryHint
import com.example.data.remainingCandleSeconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketOptionHelpersTest {

    @Test
    fun signalType_mapsToPocketOptionLabels() {
        assertEquals("UP", SignalType.BUY.poDirectionLabel)
        assertEquals("CALL", SignalType.BUY.poActionLabel)
        assertEquals("DOWN", SignalType.SELL.poDirectionLabel)
        assertEquals("PUT", SignalType.SELL.poActionLabel)
        assertEquals("WAIT", SignalType.WAIT.poDirectionLabel)
        assertEquals("WAIT", SignalType.WAIT.poActionLabel)
    }

    @Test
    fun symbolCatalog_categorizesPocketOptionMarkets() {
        assertEquals(PoMarketCategory.FOREX, SymbolCatalog.poCategoryFor("EURUSD"))
        assertEquals(PoMarketCategory.CRYPTO, SymbolCatalog.poCategoryFor("BTCUSD"))
        assertEquals(PoMarketCategory.METALS, SymbolCatalog.poCategoryFor("XAUUSD"))
        assertEquals(PoMarketCategory.METALS, SymbolCatalog.poCategoryFor("USOIL"))
        assertEquals(PoMarketCategory.INDICES, SymbolCatalog.poCategoryFor("DXY"))
        assertEquals(PoMarketCategory.INDICES, SymbolCatalog.poCategoryFor("NAS100"))
        assertEquals(PoMarketCategory.STOCKS, SymbolCatalog.poCategoryFor("AAPL"))
        assertEquals(PoMarketCategory.STOCKS, SymbolCatalog.poCategoryFor("NFLX"))
        assertEquals(PoMarketCategory.STOCKS, SymbolCatalog.poCategoryFor("JPM"))

        assertEquals(SymbolCatalog.ALL_PAIRS.size, SymbolCatalog.poPairsByCategory(PoMarketCategory.ALL).size)
        assertTrue(SymbolCatalog.poPairsByCategory(PoMarketCategory.STOCKS).any { it.symbol == "AMD" })
        assertTrue(SymbolCatalog.poPairsByCategory(PoMarketCategory.CRYPTO).any { it.symbol == "ETHUSD" })
    }

    @Test
    fun uiState_countsAndFiltersSignalsAccurately() {
        val snapshots = mapOf(
            "XAUUSD" to MarketSnapshot(symbol = "XAUUSD", timeframe = Timeframe.M5, signal = SignalType.BUY, score = 82, price = 2650.0, hasData = true),
            "DXY" to MarketSnapshot(symbol = "DXY", timeframe = Timeframe.M5, signal = SignalType.SELL, score = 76, price = 104.2, hasData = true),
            "BTCUSD" to MarketSnapshot(symbol = "BTCUSD", timeframe = Timeframe.M5, signal = SignalType.WAIT, score = 51, price = 95000.0, hasData = true),
        )
        val state = ScannerUiState(
            apiKeys = List(7) { if (it == 0) "test-key" else "" },
            watchlist = listOf("XAUUSD", "DXY", "BTCUSD"),
            snapshots = snapshots,
            signalFilter = SignalFilter.UP,
        )

        assertEquals(1, state.upSignalCount)
        assertEquals(1, state.downSignalCount)
        assertEquals(1, state.waitSignalCount)
        assertTrue(state.matchesFilter("XAUUSD"))
        assertFalse(state.matchesFilter("DXY"))
        assertFalse(state.matchesFilter("BTCUSD"))

        val downState = state.copy(signalFilter = SignalFilter.DOWN)
        assertFalse(downState.matchesFilter("XAUUSD"))
        assertTrue(downState.matchesFilter("DXY"))

        val waitState = state.copy(signalFilter = SignalFilter.WAIT)
        assertTrue(waitState.matchesFilter("BTCUSD"))
        assertFalse(waitState.matchesFilter("XAUUSD"))

        val noKeyState = state.copy(apiKeys = List(7) { "" }, signalFilter = SignalFilter.UP)
        assertEquals(0, noKeyState.upSignalCount)
        assertEquals(0, noKeyState.downSignalCount)
        assertEquals(3, noKeyState.waitSignalCount)
        assertFalse(noKeyState.matchesFilter("XAUUSD"))
    }

    @Test
    fun countdownAndEntryHints_behaveCorrectly() {
        // 1m candle at exactly 45s elapsed => 15s left
        val now1m = 45_000L
        assertEquals(15L, remainingCandleSeconds(Timeframe.M1, now1m))
        assertEquals("00:15", formatCandleCountdown(Timeframe.M1, now1m))

        assertEquals("WAIT • No clean setup yet", pocketOptionEntryHint(SignalType.WAIT, 40L, Timeframe.M5))
        assertEquals("CALL (UP) • EXP 5m", pocketOptionEntryHint(SignalType.BUY, 120L, Timeframe.M5))
        assertEquals("PUT (DOWN) • EXP 1m", pocketOptionEntryHint(SignalType.SELL, 30L, Timeframe.M1))
        assertEquals("EXP 1m • Enter next candle open", pocketOptionEntryHint(SignalType.BUY, 10L, Timeframe.M1))
        assertEquals("EXP 5m • Enter next candle open", pocketOptionEntryHint(SignalType.SELL, 18L, Timeframe.M5))
    }
}
