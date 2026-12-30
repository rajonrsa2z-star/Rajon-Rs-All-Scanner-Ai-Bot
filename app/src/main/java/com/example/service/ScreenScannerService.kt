package com.example.service

import android.animation.ArgbEvaluator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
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
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import kotlin.random.Random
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
import kotlin.math.roundToInt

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
    private var overlayScale = DEFAULT_OVERLAY_SCALE
    private var lastAccentColor = COLOR_GOLD
    private var lastBadgeColor = COLOR_WAIT
    private var lastDotColor = COLOR_WAIT
    private var isPinching = false
    @Volatile
    private var forceManualScan = false
    private var lastAnalyzedAtMs = 0L

    // Overlay views
    private var overlayRoot: LinearLayout? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var expandedRow: LinearLayout? = null
    private var splitRowView: LinearLayout? = null
    private var infoRowView: LinearLayout? = null
    private var brandRowView: LinearLayout? = null
    private var topSpacerView: View? = null
    private var bottomSpacerView: View? = null
    private var statusDot: View? = null
    private var directionBadge: TextView? = null
    private var scoreText: TextView? = null
    private var fxPrefixText: TextView? = null
    private var brandRajonText: TextView? = null
    private var aiBotSuffixText: TextView? = null
    private var statusText: TextView? = null
    private var downPctText: TextView? = null
    private var upPctText: TextView? = null
    private var sentimentBar: ProgressBar? = null
    private var scanNowTopBtn: TextView? = null
    private var scanNowBtn: TextView? = null
    private var pauseBtn: TextView? = null
    private var collapseBtn: TextView? = null
    private var closeBtn: TextView? = null

    // Collapsible manual zoom bar (hidden by default so box stays tiny)
    private var zoomBar: LinearLayout? = null
    private var zoomMinusBtn: TextView? = null
    private var zoomPctBtn: TextView? = null
    private var zoomPlusBtn: TextView? = null
    private var zoomDoneBtn: TextView? = null
    private var scaleDetector: ScaleGestureDetector? = null
    private var gestureDetector: GestureDetector? = null
    private val hideZoomBarRunnable = Runnable { hideZoomBar() }

    // Overlay animations (gentle slow glaze/bounce + FX Rajon Rs glow/bounce)
    private val overlayAnimators = mutableListOf<android.animation.Animator>()
    private var currentBrandColor: Int = BRIGHT_PALETTE.first()
    private var brandColorIndex: Int = 0
    private var brandColorAnimator: ValueAnimator? = null
    private val brandColorCycleRunnable = object : Runnable {
        override fun run() {
            val tv = brandRajonText ?: return
            var next = Random.nextInt(BRIGHT_PALETTE.size)
            if (next == brandColorIndex) next = (next + 1) % BRIGHT_PALETTE.size
            val fromColor = currentBrandColor
            val toColor = BRIGHT_PALETTE[next]
            brandColorIndex = next
            brandColorAnimator?.cancel()
            brandColorAnimator = ValueAnimator.ofObject(ArgbEvaluator(), fromColor, toColor).apply {
                duration = 420L
                addUpdateListener { anim ->
                    val c = anim.animatedValue as Int
                    currentBrandColor = c
                    tv.setTextColor(c)
                    tv.setShadowLayer(sDp(4).toFloat(), 0f, 0f, c)
                }
                start()
            }
            mainHandler.postDelayed(this, 780L)
        }
    }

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
        overlayScale = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getFloat(KEY_OVERLAY_SCALE, DEFAULT_OVERLAY_SCALE)
            .coerceIn(MIN_OVERLAY_SCALE, MAX_OVERLAY_SCALE)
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
                    statusMessage = "FX Rajon Rs Ai Bot",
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
                    statusMessage = "FX Rajon Rs Ai Bot",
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
                rawW = dp(176)
                rawH = dp(64)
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

        lastAccentColor = COLOR_GOLD
        scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    isPinching = true
                    showZoomBarTemporarily()
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val next = (overlayScale * detector.scaleFactor)
                        .coerceIn(MIN_OVERLAY_SCALE, MAX_OVERLAY_SCALE)
                    if (abs(next - overlayScale) > 0.005f) {
                        overlayScale = next
                        applyOverlayScale(restartBounce = false)
                        showZoomBarTemporarily()
                    }
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    isPinching = false
                    persistOverlayScale()
                    applyOverlayScale(restartBounce = true)
                    scheduleHideZoomBar()
                }
            },
        )

        val root = object : LinearLayout(this) {
            private fun measureRowNaturalWidth(row: LinearLayout): Int {
                var sum = row.paddingLeft + row.paddingRight
                val anySpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                for (i in 0 until row.childCount) {
                    val c = row.getChildAt(i)
                    if (c.visibility == View.GONE) continue
                    val lp = c.layoutParams as LinearLayout.LayoutParams
                    val wSpec = if (lp.width > 0) {
                        MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY)
                    } else {
                        anySpec
                    }
                    c.measure(wSpec, anySpec)
                    val mStart = if (lp.isMarginRelative) lp.marginStart else lp.leftMargin
                    val mEnd = if (lp.isMarginRelative) lp.marginEnd else lp.rightMargin
                    sum += c.measuredWidth + mStart + mEnd
                }
                return sum
            }

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                scaleDetector?.onTouchEvent(ev)
                if (ev.pointerCount >= 2 || isPinching) {
                    if (!isPinching) {
                        isPinching = true
                        showZoomBarTemporarily()
                    }
                    return true
                }
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                if (isPinching || event.pointerCount >= 2) {
                    scaleDetector?.onTouchEvent(event)
                    if (event.actionMasked == MotionEvent.ACTION_UP ||
                        event.actionMasked == MotionEvent.ACTION_CANCEL
                    ) {
                        if (isPinching) {
                            isPinching = false
                            persistOverlayScale()
                            applyOverlayScale(restartBounce = true)
                            scheduleHideZoomBar()
                        }
                    }
                    return true
                }
                return super.onTouchEvent(event)
            }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val padH = paddingLeft + paddingRight
                val parentMaxW = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                    Int.MAX_VALUE / 2
                } else {
                    (MeasureSpec.getSize(widthMeasureSpec) - padH).coerceAtLeast(0)
                }
                var maxChildW = 0
                for (i in 0 until childCount) {
                    val child = getChildAt(i)
                    if (child.visibility == View.GONE) continue
                    val w = if (child is LinearLayout && child.orientation == VERTICAL) {
                        var innerMax = 0
                        for (j in 0 until child.childCount) {
                            val sub = child.getChildAt(j)
                            if (sub.visibility == View.GONE) continue
                            if (sub is LinearLayout && sub.orientation == HORIZONTAL) {
                                innerMax = max(innerMax, measureRowNaturalWidth(sub))
                            }
                        }
                        innerMax + child.paddingLeft + child.paddingRight
                    } else if (child is LinearLayout) {
                        measureRowNaturalWidth(child)
                    } else {
                        0
                    }
                    maxChildW = max(maxChildW, w)
                }
                val targetW = maxChildW.coerceAtMost(parentMaxW) + padH
                super.onMeasure(
                    MeasureSpec.makeMeasureSpec(targetW, MeasureSpec.EXACTLY),
                    heightMeasureSpec,
                )
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            background = roundedBg(COLOR_OBSIDIAN, lastAccentColor, sDp(7).toFloat(), sDp(1))
            setPadding(sDp(6), sDp(4), sDp(6), sDp(4))
            elevation = sDp(6).toFloat()
        }

        // Top row: Live dot + UP/DOWN/WAIT badge + confidence | spacer | mini controls
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        val dot = View(this).apply {
            val size = dp(6)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginEnd = dp(4)
            }
            background = roundedBg(COLOR_WAIT, Color.TRANSPARENT, size / 2f, 0)
        }
        statusDot = dot

        val badge = TextView(this).apply {
            text = "WAIT"
            setTextColor(COLOR_OBSIDIAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.MONOSPACE.let { Typeface.create(it, Typeface.BOLD) }
            background = roundedBg(COLOR_WAIT, Color.TRANSPARENT, dp(3).toFloat(), 0)
            setPadding(dp(5), dp(1), dp(5), dp(1))
        }
        directionBadge = badge

        val score = TextView(this).apply {
            text = "--%"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.MONOSPACE.let { Typeface.create(it, Typeface.BOLD) }
            setPadding(dp(4), 0, dp(2), 0)
        }
        scoreText = score

        val scanTop = makeMiniButton("↻") {
            triggerManualScan()
        }.apply {
            setTextColor(COLOR_GOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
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

        val topSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(sDp(6), 1, 1f)
        }
        topSpacerView = topSpacer

        topRow.addView(dot)
        topRow.addView(badge)
        topRow.addView(score)
        topRow.addView(topSpacer)
        topRow.addView(scanTop)
        topRow.addView(collapse)
        topRow.addView(close)

        // Expanded details row: split sentiment bar + FX Rajon Rs Ai Bot + SCAN + PAUSE
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = sDp(2)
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
                bottomMargin = sDp(3)
            }
        }
        splitRowView = splitRow

        val downPct = TextView(this).apply {
            text = "--% DOWN"
            setTextColor(COLOR_SELL)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(8.0f))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, 0, sDp(4), 0)
        }
        downPctText = downPct

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 50
            layoutParams = LinearLayout.LayoutParams(
                sDp(54),
                sDp(5),
                1f,
            )
            progressDrawable = buildSplitBarDrawable()
        }
        sentimentBar = bar

        val upPct = TextView(this).apply {
            text = "UP --%"
            setTextColor(COLOR_BUY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(8.0f))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(sDp(4), 0, 0, 0)
        }
        upPctText = upPct

        splitRow.addView(downPct)
        splitRow.addView(bar)
        splitRow.addView(upPct)

        val infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = sDp(1)
            }
        }
        infoRowView = infoRow

        // Branded "FX  Rajon Rs  Ai Bot" compact label matching Top Bar glow + bounce
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(sDp(1), 0, sDp(4), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        brandRowView = brandRow

        val fxPrefix = TextView(this).apply {
            text = "FX"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.2f))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = sDp(2.5f)
            }
        }
        fxPrefixText = fxPrefix

        val rajonText = TextView(this).apply {
            text = "Rajon Rs"
            setTextColor(BRIGHT_PALETTE.first())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.6f))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setShadowLayer(sDp(4).toFloat(), 0f, 0f, BRIGHT_PALETTE.first())
            maxLines = 1
        }
        brandRajonText = rajonText

        val aiBotSuffix = TextView(this).apply {
            text = "Ai Bot"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.0f))
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = sDp(2.5f)
            }
        }
        aiBotSuffixText = aiBotSuffix

        brandRow.addView(fxPrefix)
        brandRow.addView(rajonText)
        brandRow.addView(aiBotSuffix)

        val bottomSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(sDp(5), 1, 1f)
        }
        bottomSpacerView = bottomSpacer

        // Kept offscreen/null so existing statusText writes never overwrite "FX Rajon Rs Ai Bot"
        statusText = null

        val scanBtn = TextView(this).apply {
            text = "SCAN"
            setTextColor(COLOR_OBSIDIAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.4f))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            background = roundedBg(COLOR_GOLD, Color.TRANSPARENT, sDp(3).toFloat(), 0)
            setPadding(sDp(5), sDp(2), sDp(5), sDp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = sDp(4)
            }
            setOnClickListener { triggerManualScan() }
        }
        scanNowBtn = scanBtn

        val pause = TextView(this).apply {
            text = "PAUSE"
            setTextColor(COLOR_GOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.4f))
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            background = roundedBg(COLOR_GRAPHITE, COLOR_GOLD_DIM, sDp(3).toFloat(), sDp(1))
            setPadding(sDp(5), sDp(2), sDp(5), sDp(2))
            setOnClickListener { togglePause() }
        }
        pauseBtn = pause

        // Slim collapsible zoom bar: double-tap overlay or pinch to reveal
        val zBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(3)
            }
        }
        val zMinus = makeZoomChip("−", COLOR_GOLD, COLOR_GRAPHITE) {
            adjustZoomBy(-ZOOM_STEP)
        }.apply {
            contentDescription = "Zoom out"
        }
        val zPct = makeZoomChip("${(overlayScale * 100f).roundToInt()}%", COLOR_TEXT_PRIMARY, COLOR_OBSIDIAN) {
            setOverlayScale(DEFAULT_OVERLAY_SCALE)
        }.apply {
            contentDescription = "Reset zoom to 100%"
        }
        val zPlus = makeZoomChip("+", COLOR_GOLD, COLOR_GRAPHITE) {
            adjustZoomBy(ZOOM_STEP)
        }.apply {
            contentDescription = "Zoom in"
        }
        val zDone = makeZoomChip("✓", COLOR_OBSIDIAN, COLOR_GOLD) {
            hideZoomBar()
        }.apply {
            contentDescription = "Hide zoom bar"
        }
        val zSpacerL = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        val zSpacerR = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

        zBar.addView(zSpacerL)
        zBar.addView(zMinus)
        zBar.addView(zPct)
        zBar.addView(zPlus)
        zBar.addView(zDone)
        zBar.addView(zSpacerR)

        zoomBar = zBar
        zoomMinusBtn = zMinus
        zoomPctBtn = zPct
        zoomPlusBtn = zPlus
        zoomDoneBtn = zDone

        infoRow.addView(brandRow)
        infoRow.addView(bottomSpacer)
        infoRow.addView(scanBtn)
        infoRow.addView(pause)
        details.addView(splitRow)
        details.addView(infoRow)
        expandedRow = details

        root.addView(topRow)
        root.addView(details)
        root.addView(zBar)

        attachDragListener(root, params)
        overlayRoot = root
        applyOverlayScale(restartBounce = false)

        runCatching {
            wm.addView(root, params)
            startOverlayAnimations()
        }.onFailure {
            ScreenScannerBus.setRunning(false, "Overlay blocked by system")
            stopScannerAndSelf("Overlay blocked by system")
        }
    }

    private fun startOverlayAnimations() {
        stopOverlayAnimations()

        startBounceAnimators()

        brandRajonText?.let {
            brandColorIndex = 0
            currentBrandColor = BRIGHT_PALETTE.first()
            mainHandler.removeCallbacks(brandColorCycleRunnable)
            mainHandler.postDelayed(brandColorCycleRunnable, 650L)
        }
    }

    private fun startBounceAnimators() {
        overlayAnimators.forEach { it.cancel() }
        overlayAnimators.clear()

        // 1. Slow, calm bounce + subtle soft glaze pulse on WAIT / UP / DOWN badge
        directionBadge?.let { badge ->
            val bobPx = sDp(1.5f).toFloat()
            val badgeBounce = ObjectAnimator.ofFloat(badge, View.TRANSLATION_Y, -bobPx, bobPx).apply {
                duration = 1_350L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
            val badgeAlpha = ObjectAnimator.ofFloat(badge, View.ALPHA, 0.84f, 1.0f).apply {
                duration = 1_500L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
            val badgeScaleX = ObjectAnimator.ofFloat(badge, View.SCALE_X, 0.985f, 1.03f).apply {
                duration = 1_500L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
            val badgeScaleY = ObjectAnimator.ofFloat(badge, View.SCALE_Y, 0.985f, 1.03f).apply {
                duration = 1_500L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
            overlayAnimators.add(badgeBounce)
            overlayAnimators.add(badgeAlpha)
            overlayAnimators.add(badgeScaleX)
            overlayAnimators.add(badgeScaleY)
        }

        // 2. "Rajon Rs" gentle bounce matching the Top Bar
        brandRajonText?.let { tv ->
            val rajonBobPx = sDp(1.8f).toFloat()
            val rajonBounce = ObjectAnimator.ofFloat(tv, View.TRANSLATION_Y, -rajonBobPx, rajonBobPx).apply {
                duration = 620L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
            overlayAnimators.add(rajonBounce)
        }
    }

    private fun stopOverlayAnimations() {
        mainHandler.removeCallbacks(brandColorCycleRunnable)
        mainHandler.removeCallbacks(hideZoomBarRunnable)
        brandColorAnimator?.cancel()
        brandColorAnimator = null
        overlayAnimators.forEach { it.cancel() }
        overlayAnimators.clear()
    }

    private fun makeMiniButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(11.5f))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = sDp(20)
            minHeight = sDp(20)
            setPadding(sDp(2), sDp(1), sDp(2), sDp(1))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = sDp(2)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeZoomChip(
        label: String,
        textColor: Int,
        bgColor: Int,
        onClick: () -> Unit,
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(24)
            minHeight = dp(20)
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = roundedBg(bgColor, COLOR_GOLD_DIM, dp(3).toFloat(), dp(0.8f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun adjustZoomBy(delta: Float) {
        setOverlayScale(overlayScale + delta)
    }

    private fun setOverlayScale(target: Float) {
        overlayScale = target.coerceIn(MIN_OVERLAY_SCALE, MAX_OVERLAY_SCALE)
        persistOverlayScale()
        applyOverlayScale(restartBounce = true)
        showZoomBarTemporarily()
    }

    private fun persistOverlayScale() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putFloat(KEY_OVERLAY_SCALE, overlayScale)
            .apply()
    }

    private fun applyOverlayScale(restartBounce: Boolean) {
        val root = overlayRoot ?: return
        root.background = roundedBg(COLOR_OBSIDIAN, lastAccentColor, sDp(7).toFloat(), sDp(1))
        root.setPadding(sDp(6), sDp(4), sDp(6), sDp(4))
        root.elevation = sDp(6).toFloat()

        statusDot?.let { dot ->
            val size = sDp(6)
            (dot.layoutParams as? LinearLayout.LayoutParams)?.apply {
                width = size
                height = size
                marginEnd = sDp(4)
                dot.layoutParams = this
            }
            dot.background = roundedBg(lastDotColor, Color.TRANSPARENT, size / 2f, 0)
        }

        directionBadge?.let { badge ->
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(10f))
            badge.background = roundedBg(lastBadgeColor, Color.TRANSPARENT, sDp(3).toFloat(), 0)
            badge.setPadding(sDp(5), sDp(1), sDp(5), sDp(1))
        }

        scoreText?.let { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(9.5f))
            tv.setPadding(sDp(4), 0, sDp(2), 0)
        }

        listOf(scanNowTopBtn, collapseBtn, closeBtn).forEachIndexed { idx, btn ->
            btn ?: return@forEachIndexed
            val baseSp = if (idx == 0) 12.5f else 11.5f
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(baseSp))
            btn.minWidth = sDp(20)
            btn.minHeight = sDp(20)
            btn.setPadding(sDp(2), sDp(1), sDp(2), sDp(1))
            (btn.layoutParams as? LinearLayout.LayoutParams)?.apply {
                marginStart = sDp(2)
                btn.layoutParams = this
            }
        }

        topSpacerView?.let { v ->
            (v.layoutParams as? LinearLayout.LayoutParams)?.apply {
                width = sDp(6)
                v.layoutParams = this
            }
        }

        expandedRow?.let { d ->
            (d.layoutParams as? LinearLayout.LayoutParams)?.apply {
                topMargin = sDp(2)
                d.layoutParams = this
            }
        }

        splitRowView?.let { row ->
            (row.layoutParams as? LinearLayout.LayoutParams)?.apply {
                bottomMargin = sDp(3)
                row.layoutParams = this
            }
        }

        downPctText?.let { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(8.0f))
            tv.setPadding(0, 0, sDp(4), 0)
        }

        sentimentBar?.let { bar ->
            (bar.layoutParams as? LinearLayout.LayoutParams)?.apply {
                width = sDp(54)
                height = sDp(5)
                bar.layoutParams = this
            }
            bar.progressDrawable = buildSplitBarDrawable()
        }

        upPctText?.let { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(8.0f))
            tv.setPadding(sDp(4), 0, 0, 0)
        }

        infoRowView?.let { row ->
            (row.layoutParams as? LinearLayout.LayoutParams)?.apply {
                topMargin = sDp(1)
                row.layoutParams = this
            }
        }

        brandRowView?.setPadding(sDp(1), 0, sDp(4), 0)

        fxPrefixText?.let { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.2f))
            (tv.layoutParams as? LinearLayout.LayoutParams)?.apply {
                marginEnd = sDp(2.5f)
                tv.layoutParams = this
            }
        }

        brandRajonText?.let { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.6f))
            tv.setShadowLayer(sDp(4).toFloat(), 0f, 0f, currentBrandColor)
        }

        aiBotSuffixText?.let { tv ->
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.0f))
            (tv.layoutParams as? LinearLayout.LayoutParams)?.apply {
                marginStart = sDp(2.5f)
                tv.layoutParams = this
            }
        }

        bottomSpacerView?.let { v ->
            (v.layoutParams as? LinearLayout.LayoutParams)?.apply {
                width = sDp(5)
                v.layoutParams = this
            }
        }

        scanNowBtn?.let { btn ->
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.4f))
            btn.background = roundedBg(COLOR_GOLD, Color.TRANSPARENT, sDp(3).toFloat(), 0)
            btn.setPadding(sDp(5), sDp(2), sDp(5), sDp(2))
            (btn.layoutParams as? LinearLayout.LayoutParams)?.apply {
                marginEnd = sDp(4)
                btn.layoutParams = this
            }
        }

        pauseBtn?.let { btn ->
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, sSp(7.4f))
            btn.background = roundedBg(COLOR_GRAPHITE, COLOR_GOLD_DIM, sDp(3).toFloat(), sDp(1))
            btn.setPadding(sDp(5), sDp(2), sDp(5), sDp(2))
        }

        zoomPctBtn?.text = "${(overlayScale * 100f).roundToInt()}%"

        if (restartBounce && overlayAnimators.isNotEmpty()) {
            startBounceAnimators()
        }

        root.requestLayout()
        overlayParams?.let { params ->
            runCatching { windowManager?.updateViewLayout(root, params) }
        }
    }

    private fun toggleZoomBar() {
        val bar = zoomBar ?: return
        if (bar.visibility == View.VISIBLE) {
            hideZoomBar()
        } else {
            showZoomBarTemporarily()
        }
    }

    private fun showZoomBarTemporarily() {
        val bar = zoomBar ?: return
        zoomPctBtn?.text = "${(overlayScale * 100f).roundToInt()}%"
        if (bar.visibility != View.VISIBLE) {
            bar.visibility = View.VISIBLE
            overlayRoot?.let { root ->
                overlayParams?.let { params ->
                    runCatching { windowManager?.updateViewLayout(root, params) }
                }
            }
        }
        scheduleHideZoomBar()
    }

    private fun scheduleHideZoomBar() {
        mainHandler.removeCallbacks(hideZoomBarRunnable)
        mainHandler.postDelayed(hideZoomBarRunnable, ZOOM_BAR_AUTO_HIDE_MS)
    }

    private fun hideZoomBar() {
        mainHandler.removeCallbacks(hideZoomBarRunnable)
        val bar = zoomBar ?: return
        if (bar.visibility != View.GONE) {
            bar.visibility = View.GONE
            overlayRoot?.let { root ->
                overlayParams?.let { params ->
                    runCatching { windowManager?.updateViewLayout(root, params) }
                }
            }
        }
    }

    private fun attachDragListener(target: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f

        gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    toggleCollapse()
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    toggleZoomBar()
                    return true
                }
            },
        )

        target.setOnTouchListener { _, event ->
            if (event.pointerCount >= 2 || isPinching) {
                scaleDetector?.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    if (isPinching) {
                        isPinching = false
                        persistOverlayScale()
                        applyOverlayScale(restartBounce = true)
                        scheduleHideZoomBar()
                    }
                }
                return@setOnTouchListener true
            }

            gestureDetector?.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 4 || abs(dy) > 4) {
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { windowManager?.updateViewLayout(target, params) }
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
            lastDotColor = COLOR_AMBER
            statusText?.text = "Manual mode • tap SCAN"
            statusDot?.background = roundedBg(COLOR_AMBER, Color.TRANSPARENT, sDp(3).toFloat(), 0)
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
        lastAccentColor = accentColor
        lastBadgeColor = accentColor
        lastDotColor = accentColor

        val arrow = when (result.signal) {
            SignalType.BUY -> "▲ "
            SignalType.SELL -> "▼ "
            SignalType.WAIT -> "● "
        }
        directionBadge?.text = "$arrow${result.signal.poDirectionLabel}"
        directionBadge?.background = roundedBg(accentColor, Color.TRANSPARENT, sDp(3).toFloat(), 0)
        directionBadge?.setTextColor(COLOR_OBSIDIAN)

        scoreText?.text = if (result.score > 0) "${result.score}%" else "--%"
        val hasBars = result.trendLabel != "NO CHART" && result.candleColumnsDetected > 0
        downPctText?.text = if (hasBars) "${result.bearishPct}% DOWN" else "--% DOWN"
        upPctText?.text = if (hasBars) "UP ${result.bullishPct}%" else "UP --%"
        statusDot?.background = roundedBg(accentColor, Color.TRANSPARENT, sDp(3).toFloat(), 0)
        statusText?.text = result.statusMessage
        sentimentBar?.progress = if (hasBars) result.bearishPct.coerceIn(5, 95) else 50

        overlayRoot?.background = roundedBg(COLOR_OBSIDIAN, accentColor, sDp(7).toFloat(), sDp(1))
    }

    private fun removeOverlay() {
        stopOverlayAnimations()
        overlayRoot?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        overlayRoot = null
        overlayParams = null
        expandedRow = null
        splitRowView = null
        infoRowView = null
        brandRowView = null
        topSpacerView = null
        bottomSpacerView = null
        statusDot = null
        directionBadge = null
        scoreText = null
        fxPrefixText = null
        brandRajonText = null
        aiBotSuffixText = null
        statusText = null
        downPctText = null
        upPctText = null
        sentimentBar = null
        scanNowTopBtn = null
        scanNowBtn = null
        pauseBtn = null
        collapseBtn = null
        closeBtn = null
        zoomBar = null
        zoomMinusBtn = null
        zoomPctBtn = null
        zoomPlusBtn = null
        zoomDoneBtn = null
        scaleDetector = null
        gestureDetector = null
        isPinching = false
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
            cornerRadius = sDp(3).toFloat()
            setColor(COLOR_BUY)
        }
        val fg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = sDp(3).toFloat()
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
    private fun sDp(value: Int): Int = max(1, (value * resources.displayMetrics.density * overlayScale).toInt())
    private fun sDp(value: Float): Int = max(1, (value * resources.displayMetrics.density * overlayScale).toInt())
    private fun sSp(value: Float): Float = (value * overlayScale).coerceAtLeast(5f)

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

        private const val PREFS_NAME = "screen_scanner_prefs"
        private const val KEY_OVERLAY_SCALE = "overlay_scale"
        private const val DEFAULT_OVERLAY_SCALE = 1.0f
        private const val MIN_OVERLAY_SCALE = 0.70f
        private const val MAX_OVERLAY_SCALE = 2.20f
        private const val ZOOM_STEP = 0.15f
        private const val ZOOM_BAR_AUTO_HIDE_MS = 6_000L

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
        private val BRIGHT_PALETTE = intArrayOf(
            Color.parseColor("#FF00E676"), // Bright Neon Green
            Color.parseColor("#FFFFD600"), // Bright Gold Yellow
            Color.parseColor("#FF00E5FF"), // Electric Cyan
            Color.parseColor("#FFFF4081"), // Bright Pink
            Color.parseColor("#FFFF9100"), // Vivid Orange
            Color.parseColor("#FF7C4DFF"), // Bright Violet
            Color.parseColor("#FF76FF03"), // Lime Flash
            Color.parseColor("#FF40C4FF"), // Sky Glow
        )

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
