package com.example.carwithin

import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.Camera
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoderFactory
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import java.util.Locale
import kotlin.math.abs

class MotoPlayCaptureActivity : CaptureActivity() {
    private lateinit var scanner: DecoratedBarcodeView
    private lateinit var statusBadge: TextView
    private lateinit var exposureButton: TextView
    private lateinit var zoomButton: TextView
    private lateinit var torchButton: TextView
    private lateinit var focusRing: View

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var exposureMode = ExposureMode.SMART

    @Volatile
    private var zoomPreset = ZoomPreset.X1

    @Volatile
    private var bracketStep = 0

    @Volatile
    private var tapArea: CameraAreaRect? = null

    @Volatile
    private var latestStats: FrameLuminanceStats? = null

    @Volatile
    private var lastAppliedEv: Float? = null

    @Volatile
    private var capabilitiesLogged = false

    @Volatile
    private var nightSceneSeen = false

    @Volatile
    private var decodedStage: String? = null

    @Volatile
    private var framesAnalyzed = 0

    @Volatile
    private var zoomSupported = false

    @Volatile
    private var torchEnabled = false

    @Volatile
    private var previewActive = false

    private val bracketRunnable = object : Runnable {
        override fun run() {
            if (!previewActive || exposureMode != ExposureMode.SMART) return
            bracketStep = (bracketStep + 1) and 0x7fffffff
            applyCameraParameters()
            mainHandler.postDelayed(this, 1300L)
        }
    }

    private val hideFocusRingRunnable = Runnable {
        if (::focusRing.isInitialized) focusRing.visibility = View.GONE
    }

    override fun initializeContent(): DecoratedBarcodeView = super.initializeContent().also { scanner = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanner.cameraSettings = scanner.cameraSettings.apply {
            isContinuousFocusEnabled = true
            isAutoFocusEnabled = true
            isMeteringEnabled = true
            isBarcodeSceneModeEnabled = false
            isExposureEnabled = false
        }
        scanner.barcodeView.marginFraction = 0.05
        scanner.decoderFactory = DecoderFactory { hints ->
            MotoPlayQrDecoder(
                hints = hints,
                onFrameStats = { stats ->
                    framesAnalyzed++
                    val previous = latestStats
                    latestStats = stats
                    if (stats.isNightBacklit || stats.isOverexposed) {
                        nightSceneSeen = true
                    }
                    if (exposureMode == ExposureMode.SMART &&
                        previous == null &&
                        (stats.isNightBacklit || stats.isOverexposed)
                    ) {
                        mainHandler.post { applyCameraParameters() }
                    }
                },
                onDecodedStage = { stage ->
                    decodedStage = stage
                    val evText = lastAppliedEv?.let { String.format(Locale.US, "%+.1fEV", it) } ?: "默认"
                    logDiagnostic(
                        "MotoPlay 扫码命中 · 通道 $stage · 模式 ${exposureMode.label} · 曝光 $evText · 变焦 ${zoomPreset.label} · 帧数 $framesAnalyzed",
                    )
                },
            )
        }
        scanner.setTorchListener(object : DecoratedBarcodeView.TorchListener {
            override fun onTorchOn() {
                torchEnabled = true
                updateControlLabels()
            }

            override fun onTorchOff() {
                torchEnabled = false
                updateControlLabels()
            }
        })
        scanner.barcodeView.addStateListener(object : CameraPreview.StateListener {
            override fun previewSized() {}

            override fun previewStarted() {
                previewActive = true
                bracketStep = 0
                applyCameraParameters()
                rescheduleBracketing()
            }

            override fun previewStopped() {
                previewActive = false
                mainHandler.removeCallbacks(bracketRunnable)
            }

            override fun cameraError(error: Exception) {
                previewActive = false
                mainHandler.removeCallbacks(bracketRunnable)
                logDiagnostic("MotoPlay 相机错误 · ${error.javaClass.simpleName}")
            }

            override fun cameraClosed() {
                previewActive = false
                mainHandler.removeCallbacks(bracketRunnable)
            }
        })
        installOverlayControls()
    }

    override fun onPause() {
        mainHandler.removeCallbacks(bracketRunnable)
        mainHandler.removeCallbacks(hideFocusRingRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (decodedStage == null && framesAnalyzed > 0) {
            val stats = latestStats
            val lumaSummary = if (stats != null) {
                "均亮${stats.overallMean}/中心${stats.centerMean}/P95:${stats.centerP95}"
            } else {
                "无亮度采样"
            }
            logDiagnostic(
                "MotoPlay 扫码退出未命中 · 帧数 $framesAnalyzed · 夜间背光 $nightSceneSeen · $lumaSummary · 模式 ${exposureMode.label}",
            )
        }
        super.onDestroy()
    }

    private fun installOverlayControls() {
        val touchLayer = FrameLayout(this)
        focusRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#80D8FF"))
                setColor(Color.TRANSPARENT)
            }
            visibility = View.GONE
        }
        val ringSize = dp(64)
        touchLayer.addView(focusRing, FrameLayout.LayoutParams(ringSize, ringSize))

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var downTime = 0L
        touchLayer.isClickable = true
        touchLayer.isFocusable = false
        touchLayer.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = maxOf(abs(event.x - downX), abs(event.y - downY))
                    val elapsed = event.eventTime - downTime
                    if (moved <= touchSlop && elapsed < 450L && view.width > 0 && view.height > 0) {
                        view.performClick()
                        handlePreviewTap(event.x, event.y, view.width, view.height)
                    }
                    true
                }
                else -> false
            }
        }
        scanner.addView(
            touchLayer,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
        )

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(8))
        }
        val backButton = createPillButton("返回") { finish() }
        val topSpacer = View(this)
        statusBadge = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#E6F4EA"))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = pillBackground(Color.parseColor("#B3162028"), Color.parseColor("#5580D8FF"))
        }
        topBar.addView(backButton)
        topBar.addView(topSpacer, LinearLayout.LayoutParams(0, 1, 1f))
        topBar.addView(statusBadge)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(18))
        }
        exposureButton = createPillButton("") {
            exposureMode = exposureMode.next()
            bracketStep = 0
            applyCameraParameters()
            rescheduleBracketing()
            updateControlLabels()
        }
        zoomButton = createPillButton("") {
            zoomPreset = zoomPreset.next()
            applyCameraParameters()
            updateControlLabels()
        }
        torchButton = createPillButton("") {
            if (torchEnabled) scanner.setTorchOff() else scanner.setTorchOn()
            mainHandler.postDelayed({ applyCameraParameters() }, 120L)
        }
        val gap = dp(10)
        bottomBar.addView(exposureButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = gap
        })
        bottomBar.addView(zoomButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = gap
        })
        bottomBar.addView(torchButton)

        scanner.addView(
            topBar,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP),
        )
        scanner.addView(
            bottomBar,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
        )

        scanner.setOnApplyWindowInsetsListener { _, insets ->
            val topInset: Int
            val bottomInset: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                topInset = bars.top
                bottomInset = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                topInset = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottomInset = insets.systemWindowInsetBottom
            }
            topBar.setPadding(dp(16), topInset + dp(12), dp(16), dp(8))
            bottomBar.setPadding(dp(12), dp(8), dp(12), bottomInset + dp(18))
            val statusLp = scanner.statusView.layoutParams as? FrameLayout.LayoutParams
            if (statusLp != null) {
                statusLp.bottomMargin = bottomInset + dp(84)
                scanner.statusView.layoutParams = statusLp
            }
            insets
        }
        scanner.requestApplyInsets()
        updateControlLabels()
    }

    private fun handlePreviewTap(x: Float, y: Float, width: Int, height: Int) {
        val sensorRotation = rearSensorRotationDegrees()
        tapArea = MotoPlayCameraPolicy.tapToCameraRect(x, y, width, height, sensorRotation)
        showFocusRing(x, y)
        applyCameraParameters()
    }

    private fun showFocusRing(x: Float, y: Float) {
        val ringSize = dp(64)
        val lp = focusRing.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = (x - ringSize / 2f).toInt()
        lp.topMargin = (y - ringSize / 2f).toInt()
        focusRing.layoutParams = lp
        focusRing.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideFocusRingRunnable)
        mainHandler.postDelayed(hideFocusRingRunnable, 750L)
    }

    private fun rearSensorRotationDegrees(): Int {
        val displayRotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
        return when (displayRotation) {
            Surface.ROTATION_0 -> 90
            Surface.ROTATION_90 -> 0
            Surface.ROTATION_180 -> 270
            Surface.ROTATION_270 -> 180
            else -> 90
        }
    }

    private fun rescheduleBracketing() {
        mainHandler.removeCallbacks(bracketRunnable)
        if (previewActive && exposureMode == ExposureMode.SMART) {
            mainHandler.postDelayed(bracketRunnable, 1300L)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyCameraParameters() {
        scanner.changeCameraParameters { params ->
            if (!capabilitiesLogged) {
                capabilitiesLogged = true
                val preview = params.previewSize
                val ratios = params.zoomRatios
                val supportsZoom = params.isZoomSupported && !ratios.isNullOrEmpty()
                zoomSupported = supportsZoom
                logDiagnostic(
                    "MotoPlay 相机就绪 · 预览 ${preview?.width ?: 0}x${preview?.height ?: 0} · EV[${params.minExposureCompensation}..${params.maxExposureCompensation}] 步长 ${params.exposureCompensationStep} · 变焦 $supportsZoom · 测光区 ${params.maxNumMeteringAreas} · 对焦区 ${params.maxNumFocusAreas}",
                )
                mainHandler.post { updateControlLabels() }
            }

            val area = tapArea ?: MotoPlayCameraPolicy.centerMeteringRect()
            val cameraAreas = listOf(Camera.Area(Rect(area.left, area.top, area.right, area.bottom), 1000))
            if (params.maxNumFocusAreas > 0) {
                params.focusAreas = cameraAreas
            }
            if (params.maxNumMeteringAreas > 0) {
                params.meteringAreas = cameraAreas
            }

            val minEv = params.minExposureCompensation
            val maxEv = params.maxExposureCompensation
            val step = params.exposureCompensationStep
            if (minEv < maxEv && step > 0f) {
                val targetEv = MotoPlayCameraPolicy.targetEvForStep(exposureMode, bracketStep, latestStats)
                val evIndex = MotoPlayCameraPolicy.evToCompensationIndex(targetEv, minEv, maxEv, step)
                params.exposureCompensation = evIndex
                lastAppliedEv = evIndex * step
            } else {
                lastAppliedEv = null
            }

            if (params.isZoomSupported) {
                val ratios = params.zoomRatios?.map { it.toInt() }.orEmpty()
                if (ratios.isNotEmpty()) {
                    params.zoom = MotoPlayCameraPolicy.zoomRatioToIndex(zoomPreset.ratio, ratios)
                }
            }

            mainHandler.post { updateControlLabels() }
            params
        }
    }

    private fun updateControlLabels() {
        if (!::statusBadge.isInitialized) return
        val evLabel = lastAppliedEv?.let { String.format(Locale.US, " %+.1fEV", it) }.orEmpty()
        val nightTag = if (nightSceneSeen) " · 夜间" else ""
        statusBadge.text = "${exposureMode.label}$evLabel$nightTag"
        exposureButton.text = "曝光 · ${exposureMode.label}"
        zoomButton.text = "变焦 · ${zoomPreset.label}"
        zoomButton.visibility = if (zoomSupported || zoomPreset != ZoomPreset.X1) View.VISIBLE else View.GONE
        torchButton.text = if (torchEnabled) "手电筒 · 开" else "手电筒 · 关"
    }

    private fun createPillButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 13f
        setTextColor(Color.WHITE)
        setPadding(dp(14), dp(9), dp(14), dp(9))
        background = pillBackground(Color.parseColor("#CC141B22"), Color.parseColor("#44FFFFFF"))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun pillBackground(fillColor: Int, strokeColor: Int): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(20).toFloat()
        setColor(fillColor)
        setStroke(dp(1), strokeColor)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun logDiagnostic(message: String) {
        runCatching { DiagnosticJournal.append(noBackupFilesDir, DiagnosticJournal.sanitize(message)) }
    }
}
