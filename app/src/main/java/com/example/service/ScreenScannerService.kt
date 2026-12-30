package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.SignalType
import com.example.scanner.PixelRect
import com.example.scanner.ScreenCandleAnalyzer
import com.example.scanner.ScreenScanResult
import com.example.scanner.ScreenScannerBus
import com.example.scanner.SignalStabilizer
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Foreground MediaProjection service that renders a draggable obsidian floating
 * overlay showing real-time UP / DOWN / WAIT directions scanned directly from
 * the visible chart screen (works on both Real and OTC Pocket Option charts).
 */
class ScreenScannerService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    private var windowManager: WindowManager? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var displayWidth = 720
    private var displayHeight = 1280
    private var captureWidth = 360
    private var captureHeight = 640
    private var displayDpi = DisplayMetrics.DENSITY_MEDIUM

    private val stabilizer = SignalStabilizer(confirmFrames = 2)
    @Volatile
    private var isPaused = false
    private var isCollapsed = false
    @Volatile
    private var forceManualScan = false
    private var lastAnalyzedAtMs = 0L

    // Overlay views
    private var overlayRoot: LinearLayout? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var expandedRow: LinearLayout? = null
    private var statusDot: View? = null
    private var directionBadge: TextView? = null
    private var scoreText: TextView? = null
    private var statusText: TextView? = null
    private var downPctText: TextView? = null
    private var upPctText: TextView? = null
    private var sentimentBar: ProgressBar? = null
    private var scanNowTopBtn: TextView? = null
    private var scanNowBtn: TextView? = null
    private var pauseBtn: TextView? = null
    private var collapseBtn: TextView? = null
    private var closeBtn: TextView? = null

    // Reusable pixel buffer (also retained for instant manual scan when chart is static)
    private var pixelBuffer: IntArray = IntArray(0)
    private var lastFrameWidth: Int = 0
    private var lastFrameHeight: Int = 0
    private var hasCachedFrame: Boolean = false
    private val overlayLoc = IntArray(2)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post { stopScannerAndSelf(null) }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width > 100 && height > 100) {
                captureHandler?.post {
                    updateCaptureDimensions(width, height)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopScannerAndSelf(null)
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                togglePause()
                return START_NOT_STICKY
            }
            ACTION_MANUAL_SCAN -> {
                triggerManualScan()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (!canDrawOverlays(this)) {
                    ScreenScannerBus.setRunning(false, "Overlay permission required")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent = readParcelableIntent(intent, EXTRA_RESULT_DATA)
                if (resultCode != Activity.RESULT_OK || dataIntent == null) {
                    ScreenScannerBus.setRunning(false, "Screen capture cancelled")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundSafe()
                startProjectionAndOverlay(resultCode, dataIntent)
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun startForegroundSafe() {
        val notification = buildNotification(
            title = getString(R.string.label_screen_scan_title),
            text = "Scanning screen for UP / DOWN / WAIT…",
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startProjectionAndOverlay(resultCode: Int, dataIntent: Intent) {
        tearDownProjection()
        stabilizer.reset()
        isPaused = false
        isCollapsed = false

        val metrics = resolveDisplayBounds()
        displayWidth = metrics.first
        displayHeight = metrics.second
        displayDpi = metrics.third
        computeCaptureSize(displayWidth, displayHeight)

        val thread = HandlerThread("po_screen_scanner").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        val mpManager = getSystemService(MediaProjectionManager::class.java)
        val projection = runCatching {
            mpManager?.getMediaProjection(resultCode, dataIntent)
        }.getOrNull()

        if (projection == null) {
            ScreenScannerBus.setRunning(false, "Could not start screen capture")
            stopScannerAndSelf("Could not start screen capture")
            return
        }

        mediaProjection = projection
        // Android 14+ requires registering callback BEFORE createVirtualDisplay()
        projection.registerCallback(projectionCallback, mainHandler)

        val created = createVirtualDisplayAndReader(handler)
        if (!created) {
            ScreenScannerBus.setRunning(false, "Virtual display failed")
            stopScannerAndSelf("Virtual display failed")
            return
        }

        ScreenScannerBus.setRunning(true)
        mainHandler.post { showOverlay() }
    }

    private fun createVirtualDisplayAndReader(handler: Handler): Boolean {
        val projection = mediaProjection ?: return false
        return runCatching {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()

            val reader = ImageReader.newInstance(
                captureWidth,
                captureHeight,
                PixelFormat.RGBA_8888,
                2,
            )
            reader.setOnImageAvailableListener({ ir -> processLatestFrame(ir) }, handler)
            imageReader = reader

            virtualDisplay?.release()
            virtualDisplay = projection.createVirtualDisplay(
                "RajonPoScreenScanner",
                captureWidth,
                captureHeight,
                displayDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler,
            )
            true
        }.getOrElse { false }
    }

    private fun updateCaptureDimensions(newWidth: Int, newHeight: Int) {
        val prevW = captureWidth
        val prevH = captureHeight
        displayWidth = newWidth
        displayHeight = newHeight
        computeCaptureSize(newWidth, newHeight)
        if (captureWidth == prevW && captureHeight == prevH) return

        val projection = mediaProjection ?: return
        val handler = captureHandler ?: return
        runCatching {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()

            val reader = ImageReader.newInstance(
                captureWidth,
                captureHeight,
                PixelFormat.RGBA_8888,
                2,
            )
            reader.setOnImageAvailableListener({ ir -> processLatestFrame(ir) }, handler)
            imageReader = reader

            val vd = virtualDisplay
            if (vd != null) {
                vd.resize(captureWidth, captureHeight, displayDpi)
                vd.surface = reader.surface
            } else {
                virtualDisplay = projection.createVirtualDisplay(
                    "RajonPoScreenScanner",
                    captureWidth,
                    captureHeight,
                    displayDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    handler,
                )
            }
        }
    }

    private fun computeCaptureSize(screenW: Int, screenH: Int) {
        val maxSide = 540
        val largest = max(screenW, screenH).coerceAtLeast(1)
        val scale = if (largest > maxSide) maxSide.toFloat() / largest.toFloat() else 1f
        captureWidth = max(120, (screenW * scale).toInt() and 0xFFFE)
        captureHeight = max(120, (screenH * scale).toInt() and 0xFFFE)
    }

    private fun resolveDisplayBounds(): Triple<Int, Int, Int> {
        val wm = windowManager
        val dpi = resources.displayMetrics.densityDpi
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.maximumWindowMetrics.bounds
            return Triple(max(240, bounds.width()), max(240, bounds.height()), dpi)
        }
        val dm = getSystemService(DisplayManager::class.java)
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        if (display != null) {
            @Suppress("DEPRECATION")
            display.getMetrics(metrics)
        } else {
            metrics.setTo(resources.displayMetrics)
        }
        return Triple(max(240, metrics.widthPixels), max(240, metrics.heightPixels), metrics.densityDpi)
    }

    private fun processLatestFrame(reader: ImageReader) {
        var image: Image? = null
        try {
            image = reader.acquireLatestImage() ?: return
            val isManual = forceManualScan
            if (isPaused && !isManual) return

            val now = System.currentTimeMillis()
            if (!isManual && now - lastAnalyzedAtMs < SCAN_INTERVAL_MS) return
            lastAnalyzedAtMs = now
            if (isManual) {
                forceManualScan = false
            }

            if (ScreenScannerBus.isOwnAppVisible) {
                stabilizer.reset()
                val idleResult = ScreenScanResult(
                    signal = SignalType.WAIT,
                    score = 0,
                    bullishPct = 50,
                    bearishPct = 50,
                    trendLabel = "NO CHART",
                    candleColumnsDetected = 0,
                    statusMessage = "Open Pocket Option",
                    timestampMillis = now,
                )
                ScreenScannerBus.publishResult(idleResult)
                mainHandler.post { updateOverlayResult(idleResult, fromManual = isManual) }
                return
            }

            val plane = image.planes.firstOrNull() ?: return
            val width = image.width
            val height = image.height
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            if (pixelStride <= 0 || width <= 0 || height <= 0) return

            val buffer: ByteBuffer = plane.buffer
            val needed = width * height
            if (pixelBuffer.size < needed) {
                pixelBuffer = IntArray(needed)
            }

            // Read RGBA_8888 into ARGB int array respecting rowStride padding
            val rowBytes = ByteArray(rowStride)
            var dst = 0
            for (y in 0 until height) {
                val rowPos = y * rowStride
                if (rowPos >= buffer.limit()) break
                buffer.position(rowPos)
                val toRead = min(rowStride, buffer.remaining())
                buffer.get(rowBytes, 0, toRead)
                var colByte = 0
                for (x in 0 until width) {
                    if (colByte + 2 >= toRead) {
                        pixelBuffer[dst++] = 0
                    } else {
                        val r = rowBytes[colByte].toInt() and 0xFF
                        val g = rowBytes[colByte + 1].toInt() and 0xFF
                        val b = rowBytes[colByte + 2].toInt() and 0xFF
                        pixelBuffer[dst++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    colByte += pixelStride
                }
            }
            lastFrameWidth = width
            lastFrameHeight = height
            hasCachedFrame = true

            analyzeCurrentBuffer(width = width, height = height, now = now, isManual = isManual)
        } catch (_: Exception) {
            // Skip occasional transient buffer frame errors during rotation
        } finally {
            try {
                image?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun analyzeCurrentBuffer(width: Int, height: Int, now: Long, isManual: Boolean) {
        val excludeRect = computeOverlayExclusionRect(width, height)
        val rawResult = ScreenCandleAnalyzer.analyze(
            argbPixels = pixelBuffer,
            width = width,
            height = height,
            excludeRect = excludeRect,
            nowMillis = now,
        )
        val finalResult = if (isManual) {
            // On explicit user tap, skip multi-frame wait and deliver instant fresh signal
            stabilizer.reset()
            val manualLabel = if (rawResult.candleColumnsDetected > 0) {
                "Manual • ${rawResult.candleColumnsDetected} bars"
            } else {
                rawResult.statusMessage
            }
            rawResult.copy(statusMessage = manualLabel)
        } else {
            stabilizer.smooth(rawResult)
        }
        ScreenScannerBus.publishResult(finalResult)
        mainHandler.post { updateOverlayResult(finalResult, fromManual = isManual) }
    }

    private fun triggerManualScan() {
        forceManualScan = true
        mainHandler.post {
            statusDot?.background = roundedBg(COLOR_GOLD, Color.TRANSPARENT, dp(4).toFloat(), 0)
            statusText?.text = "Scanning…"
        }
        val handler = captureHandler ?: return
        handler.post {
            if (ScreenScannerBus.isOwnAppVisible) {
                forceManualScan = false
                val idleResult = ScreenScanResult(
                    signal = SignalType.WAIT,
                    score = 0,
                    bullishPct = 50,
                    bearishPct = 50,
                    trendLabel = "NO CHART",
                    candleColumnsDetected = 0,
                    statusMessage = "Open Pocket Option",
                    timestampMillis = System.currentTimeMillis(),
                )
                ScreenScannerBus.publishResult(idleResult)
                mainHandler.post { updateOverlayResult(idleResult, fromManual = true) }
                return@post
            }
            // Try grabbing an immediate fresh image if available right now
            imageReader?.let { reader ->
                processLatestFrame(reader)
            }
            // If MediaProjection hasn't emitted a new pixel change within 220ms (static chart),
            // re-analyze the latest cached frame so manual SCAN always responds instantly.
            handler.postDelayed({
                if (forceManualScan) {
                    forceManualScan = false
                    if (hasCachedFrame && lastFrameWidth > 0 && lastFrameHeight > 0) {
                        analyzeCurrentBuffer(
                            width = lastFrameWidth,
                            height = lastFrameHeight,
                            now = System.currentTimeMillis(),
                            isManual = true,
                        )
                    } else {
                        val waiting = ScreenScanResult(
                            signal = SignalType.WAIT,
                            score = 0,
                            bullishPct = 50,
                            bearishPct = 50,
                            trendLabel = "NO CHART",
                            candleColumnsDetected = 0,
                            statusMessage = "Open chart screen",
                            timestampMillis = System.currentTimeMillis(),
                        )
                        mainHandler.post { updateOverlayResult(waiting, fromManual = true) }
                    }
                }
            }, 220L)
        }
    }

    private fun computeOverlayExclusionRect(frameW: Int, frameH: Int): PixelRect? {
        val view = overlayRoot ?: return null
        if (displayWidth <= 0 || displayHeight <= 0) return null
        return runCatching {
            val scaleX = frameW.toFloat() / displayWidth.toFloat()
            val scaleY = frameH.toFloat() / displayHeight.toFloat()
            val pad = 12
            val params = overlayParams
            val rawLeft: Int
            val rawTop: Int
            val rawW: Int
            val rawH: Int
            if (view.width > 0 && view.height > 0) {
                view.getLocationOnScreen(overlayLoc)
                rawLeft = overlayLoc[0]
                rawTop = overlayLoc[1]
                rawW = view.width
                rawH = view.height
            } else if (params != null) {
                rawLeft = params.x
                rawTop = params.y
                rawW = dp(240)
                rawH = dp(90)
            } else {
                return null
            }
            PixelRect(
                left = ((rawLeft * scaleX).toInt() - pad).coerceIn(0, frameW - 1),
                top = ((rawTop * scaleY).toInt() - pad).coerceIn(0, frameH - 1),
                right = (((rawLeft + rawW) * scaleX).toInt() + pad).coerceIn(0, frameW - 1),
                bottom = (((rawTop + rawH) * scaleY).toInt() + pad).coerceIn(0, frameH - 1),
            )
        }.getOrNull()
    }

    private fun showOverlay() {
        removeOverlay()
        val wm = windowManager ?: return
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(110)
        }
        overlayParams = params

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(COLOR_OBSIDIAN, COLOR_GOLD, dp(10).toFloat(), dp(1.2f))
            setPadding(dp(10), dp(7), dp(10), dp(7))
            elevation = dp(8).toFloat()
        }

        // Top row: Live dot + UP/DOWN/WAIT badge + confidence + mini controls
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(this).apply {
            val size = dp(8)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dp(6)
            }
            background = roundedBg(COLOR_WAIT, Color.TRANSPARENT, size / 2f, 0)
        }
        statusDot = dot

        val badge = TextView(this).apply {
            text = "WAIT"
            setTextColor(COLOR_OBSIDIAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.MONOSPACE.let { Typeface.create(it, Typeface.BOLD) }
            background = roundedBg(COLOR_WAIT, Color.TRANSPARENT, dp(5).toFloat(), 0)
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        directionBadge = badge

        val score = TextView(this).apply {
            text = "--%"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.MONOSPACE.let { Typeface.create(it, Typeface.BOLD) }
            setPadding(dp(7), 0, dp(6), 0)
        }
        scoreText = score

        val scanTop = makeMiniButton("↻") {
            triggerManualScan()
        }.apply {
            setTextColor(COLOR_GOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            contentDescription = "Scan now"
        }
        scanNowTopBtn = scanTop

        val collapse = makeMiniButton("▾") {
            toggleCollapse()
        }
        collapseBtn = collapse

        val close = makeMiniButton("✕") {
            stopScannerAndSelf(null)
        }
        close.setTextColor(COLOR_SELL)
        closeBtn = close

        topRow.addView(dot)
        topRow.addView(badge)
        topRow.addView(score)
        topRow.addView(scanTop)
        topRow.addView(collapse)
        topRow.addView(close)

        // Expanded details row: status + SCAN + PAUSE buttons + split sentiment bar
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(5)
            }
        }

        // Red DOWN % (left) | Red/Green split bar (center) | Green UP % (right)
        val splitRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(5)
            }
        }

        val downPct = TextView(this).apply {
            text = "--% DOWN"
            setTextColor(COLOR_SELL)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, 0, dp(6), 0)
        }
        downPctText = downPct

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 50
            layoutParams = LinearLayout.LayoutParams(
                0,
                dp(6),
                1f,
            )
            progressDrawable = buildSplitBarDrawable()
        }
        sentimentBar = bar

        val upPct = TextView(this).apply {
            text = "UP --%"
            setTextColor(COLOR_BUY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(6), 0, 0, 0)
        }
        upPctText = upPct

        splitRow.addView(downPct)
        splitRow.addView(bar)
        splitRow.addView(upPct)

        val infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val status = TextView(this).apply {
            text = if (ScreenScannerBus.isOwnAppVisible) "Open Pocket Option" else "Auto 1s • ready"
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.2f)
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        }
        statusText = status

        val scanBtn = TextView(this).apply {
            text = "SCAN"
            setTextColor(COLOR_OBSIDIAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            background = roundedBg(COLOR_GOLD, Color.TRANSPARENT, dp(4).toFloat(), 0)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(5)
                marginEnd = dp(5)
            }
            setOnClickListener { triggerManualScan() }
        }
        scanNowBtn = scanBtn

        val pause = TextView(this).apply {
            text = "PAUSE"
            setTextColor(COLOR_GOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            background = roundedBg(COLOR_GRAPHITE, COLOR_GOLD_DIM, dp(4).toFloat(), dp(1))
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { togglePause() }
        }
        pauseBtn = pause

        infoRow.addView(status)
        infoRow.addView(scanBtn)
        infoRow.addView(pause)
        details.addView(splitRow)
        details.addView(infoRow)
        expandedRow = details

        root.addView(topRow)
        root.addView(details)

        attachDragListener(root, params)
        overlayRoot = root

        runCatching {
            wm.addView(root, params)
        }.onFailure {
            ScreenScannerBus.setRunning(false, "Overlay blocked by system")
            stopScannerAndSelf("Overlay blocked by system")
        }
    }

    private fun makeMiniButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(28)
            minHeight = dp(28)
            setPadding(dp(5), dp(2), dp(5), dp(2))
            setOnClickListener { onClick() }
        }
    }

    private fun attachDragListener(target: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        target.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager?.updateViewLayout(target, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleCollapse()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleCollapse() {
        isCollapsed = !isCollapsed
        ScreenScannerBus.setCollapsed(isCollapsed)
        expandedRow?.visibility = if (isCollapsed) View.GONE else View.VISIBLE
        collapseBtn?.text = if (isCollapsed) "▸" else "▾"
        overlayRoot?.let { root ->
            overlayParams?.let { params ->
                runCatching { windowManager?.updateViewLayout(root, params) }
            }
        }
    }

    private fun togglePause() {
        isPaused = !isPaused
        ScreenScannerBus.setPaused(isPaused)
        pauseBtn?.text = if (isPaused) "AUTO" else "PAUSE"
        if (isPaused) {
            statusText?.text = "Manual mode • tap SCAN"
            statusDot?.background = roundedBg(COLOR_AMBER, Color.TRANSPARENT, dp(4).toFloat(), 0)
        } else {
            stabilizer.reset()
            statusText?.text = "Auto 1s • scanning"
        }
    }

    private fun updateOverlayResult(result: ScreenScanResult, fromManual: Boolean = false) {
        if (isPaused && !fromManual) return
        val accentColor = when (result.signal) {
            SignalType.BUY -> COLOR_BUY
            SignalType.SELL -> COLOR_SELL
            SignalType.WAIT -> COLOR_WAIT
        }
        val arrow = when (result.signal) {
            SignalType.BUY -> "▲ "
            SignalType.SELL -> "▼ "
            SignalType.WAIT -> "● "
        }
        directionBadge?.text = "$arrow${result.signal.poDirectionLabel}"
        directionBadge?.background = roundedBg(accentColor, Color.TRANSPARENT, dp(5).toFloat(), 0)
        directionBadge?.setTextColor(COLOR_OBSIDIAN)

        scoreText?.text = if (result.score > 0) "${result.score}%" else "--%"
        val hasBars = result.trendLabel != "NO CHART" && result.candleColumnsDetected > 0
        downPctText?.text = if (hasBars) "${result.bearishPct}% DOWN" else "--% DOWN"
        upPctText?.text = if (hasBars) "UP ${result.bullishPct}%" else "UP --%"
        statusDot?.background = roundedBg(accentColor, Color.TRANSPARENT, dp(4).toFloat(), 0)
        statusText?.text = result.statusMessage
        sentimentBar?.progress = if (hasBars) result.bearishPct.coerceIn(5, 95) else 50

        overlayRoot?.background = roundedBg(COLOR_OBSIDIAN, accentColor, dp(10).toFloat(), dp(1.2f))
    }

    private fun removeOverlay() {
        overlayRoot?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        overlayRoot = null
        overlayParams = null
        expandedRow = null
        statusDot = null
        directionBadge = null
        scoreText = null
        statusText = null
        downPctText = null
        upPctText = null
        sentimentBar = null
        scanNowTopBtn = null
        scanNowBtn = null
        pauseBtn = null
        collapseBtn = null
        closeBtn = null
        hasCachedFrame = false
    }

    private fun tearDownProjection() {
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
    }

    private fun stopScannerAndSelf(errorMessage: String?) {
        removeOverlay()
        tearDownProjection()
        ScreenScannerBus.setRunning(false, errorMessage)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        removeOverlay()
        tearDownProjection()
        ScreenScannerBus.setRunning(false)
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.screen_scanner_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.screen_scanner_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            201,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, ScreenScannerService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this,
            202,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPi)
            .addAction(0, getString(R.string.label_screen_scan_stop), stopPi)
            .build()
    }

    private fun buildSplitBarDrawable(): android.graphics.drawable.Drawable {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(3).toFloat()
            setColor(COLOR_BUY)
        }
        val fg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(3).toFloat()
            setColor(COLOR_SELL)
        }
        val clip = android.graphics.drawable.ClipDrawable(fg, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL)
        return android.graphics.drawable.LayerDrawable(arrayOf(bg, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private fun roundedBg(fill: Int, stroke: Int, radiusPx: Float, strokePx: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0 && stroke != Color.TRANSPARENT) {
                setStroke(strokePx, stroke)
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun dp(value: Float): Int = max(1, (value * resources.displayMetrics.density).toInt())

    private fun readParcelableIntent(source: Intent, key: String): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            source.getParcelableExtra(key, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            source.getParcelableExtra(key)
        }
    }

    companion object {
        const val ACTION_START = "com.example.action.SCREEN_SCAN_START"
        const val ACTION_STOP = "com.example.action.SCREEN_SCAN_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.example.action.SCREEN_SCAN_PAUSE"
        const val ACTION_MANUAL_SCAN = "com.example.action.SCREEN_SCAN_NOW"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "screen_scanner_channel"
        private const val NOTIFICATION_ID = 4401
        private const val SCAN_INTERVAL_MS = 1_100L

        private val COLOR_OBSIDIAN = Color.parseColor("#E60B0F16")
        private val COLOR_GRAPHITE = Color.parseColor("#FF141B26")
        private val COLOR_BUY = Color.parseColor("#FF00E676")
        private val COLOR_SELL = Color.parseColor("#FFFF3B5C")
        private val COLOR_WAIT = Color.parseColor("#FFFFC107")
        private val COLOR_AMBER = Color.parseColor("#FFFFB300")
        private val COLOR_GOLD = Color.parseColor("#FFF5C542")
        private val COLOR_GOLD_DIM = Color.parseColor("#88F5C542")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#FFF1F5F9")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#FF94A3B8")

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenScannerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenScannerService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun scanNow(context: Context) {
            val intent = Intent(context, ScreenScannerService::class.java).apply {
                action = ACTION_MANUAL_SCAN
            }
            runCatching { context.startService(intent) }
        }
    }
}
