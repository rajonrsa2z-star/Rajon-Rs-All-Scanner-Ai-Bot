package com.example.scanner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ScreenScannerState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isCollapsed: Boolean = false,
    val lastResult: ScreenScanResult = ScreenScanResult(),
    val lastError: String? = null,
    val framesScanned: Int = 0,
)

/**
 * Process-local state bus connecting ScreenScannerService and Compose UI.
 */
object ScreenScannerBus {
    private val _state = MutableStateFlow(ScreenScannerState())
    val state: StateFlow<ScreenScannerState> = _state.asStateFlow()

    @Volatile
    var isOwnAppVisible: Boolean = false

    fun setRunning(running: Boolean, error: String? = null) {
        _state.update {
            if (running) {
                it.copy(isRunning = true, isPaused = false, lastError = null, framesScanned = 0)
            } else {
                ScreenScannerState(isRunning = false, lastError = error)
            }
        }
    }

    fun setPaused(paused: Boolean) {
        _state.update { it.copy(isPaused = paused) }
    }

    fun setCollapsed(collapsed: Boolean) {
        _state.update { it.copy(isCollapsed = collapsed) }
    }

    fun publishResult(result: ScreenScanResult) {
        _state.update {
            it.copy(
                lastResult = result,
                lastError = null,
                framesScanned = it.framesScanned + 1,
            )
        }
    }

    fun publishError(message: String) {
        _state.update { it.copy(lastError = message) }
    }
}
