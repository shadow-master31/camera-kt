package com.camerakt.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import androidx.core.view.WindowCompat
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.MediaActionSound
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Range
import android.util.Rational
import android.util.Size
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.camerakt.app.ui.*
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.Locale
import java.util.concurrent.Executors

private enum class Mode(val label: String) {
    PHOTO("Photo"), VIDEO("Video"), PRO("Pro"), NIGHT("Night"), QR("Scan QR")
}

private enum class Aspect(val label: String) {
    STANDARD("4:3"), WIDE("16:9"), SQUARE("1:1"), FULL("Full")
}

private const val MIN_FREE_BYTES = 200_000_000L
private const val PREVIEW_LIMIT_NS = 100_000_000L
private val PHOTO_SIZES = listOf("Maximum" to null, "Medium" to Size(2592, 1944), "Small" to Size(1600, 1200))

/** Connects the on-screen controls to CameraX. The controls themselves live in the ui package. */
@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class, ExperimentalGetImage::class])
class MainActivity : AppCompatActivity() {
    private lateinit var preview: PreviewView
    private lateinit var guides: GuidesOverlay
    private lateinit var levelView: LevelOverlay
    private lateinit var status: TextView
    private lateinit var countdown: TextView
    private lateinit var shutter: Button
    private lateinit var panel: LinearLayout
    private lateinit var modeSelector: ModeSelector
    private lateinit var zoomSelector: ZoomSelector

    private lateinit var flashIcon: ImageView
    private lateinit var timerText: TextView
    private lateinit var timerIcon: ImageView
    private lateinit var aspectText: TextView
    private lateinit var adjustIcon: ImageView
    private val rotating = mutableListOf<View>()

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var timer: CountDownTimer? = null
    private var sheet: SettingsSheet? = null

    private var mode = Mode.PHOTO
    private var front = false
    private var lensId: String? = null
    private var flash = ImageCapture.FLASH_MODE_OFF
    private var timerSeconds = 0
    private var aspect = Aspect.STANDARD
    private var photoSize = 0
    private var quality = Quality.FHD
    private var audio = true
    private var mirrorSelfie = true
    private var grid = false
    private var crosshair = false
    private var level = false
    private var sound = true
    private var stabilise = true
    private var fps60 = false
    private var filter = PhotoFilter.NONE
    private val pro = ProState()
    private val night = NightState()

    private var paused = false
    private var qrShowing = false
    private var busy = false
    private var aeLocked = false
    // True only while taking a shot that needs the full manual shutter time.
    private var longShot = false
    private var adjustOpen = false
    private var exposureShown = false
    private var nightProgress: ProgressBar? = null

    private val handler = Handler(Looper.getMainLooper())
    private val clickSound by lazy { MediaActionSound() }
    private val prefs by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val scanner by lazy { BarcodeScanning.getClient() }

    private val hideExposure = Runnable {
        exposureShown = false
        renderPanel()
    }

    private val closeAdjust = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setAdjust(false)
    }

    private val histogramTick = object : Runnable {
        override fun run() {
            if (mode != Mode.PRO) return
            preview.bitmap?.let {
                findViewById<HistogramView>(R.id.histogram).show(it)
                it.recycle()
            }
            handler.postDelayed(this, 500)
        }
    }

    private val orientation by lazy {
        object : OrientationEventListener(this) {
            private var last = -1
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                val rotation = when (degrees) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                imageCapture?.targetRotation = rotation
                videoCapture?.targetRotation = rotation
                if (rotation == last) return
                last = rotation
                val turn = when (rotation) {
                    Surface.ROTATION_90 -> 90f
                    Surface.ROTATION_270 -> -90f
                    Surface.ROTATION_180 -> 180f
                    else -> 0f
                }
                rotating.forEach { it.animate().rotation(turn).setDuration(200).start() }
            }
        }
    }

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasPermission(Manifest.permission.CAMERA)) {
            startCamera()
        } else {
            status.text = "Camera permission is needed. Allow it in the phone's app settings."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preview = findViewById(R.id.preview)
        drawBehindSystemBars()
        // TextureView preview, so that colour filters can be drawn over it.
        preview.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        guides = findViewById(R.id.guides)
        levelView = findViewById(R.id.level)
        status = findViewById(R.id.status)
        countdown = findViewById(R.id.countdown)
        shutter = findViewById(R.id.shutter)
        panel = findViewById(R.id.panel)
        modeSelector = ModeSelector(findViewById(R.id.modeScroll), findViewById(R.id.modeRow))
        zoomSelector = ZoomSelector(findViewById(R.id.zoomRow))
        onBackPressedDispatcher.addCallback(this, closeAdjust)

        loadSettings()
        buildTopBar()
        setupBottomControls()
        setupGestures()

        if (hasPermission(Manifest.permission.CAMERA)) startCamera()
        else permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
    }

    /** Lets the preview reach the screen edges, under the status and navigation bars. */
    private fun drawBehindSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    override fun onStart() {
        super.onStart()
        orientation.enable()
        updateHistogram()
        refreshThumbnail()
        if (level) levelView.start()
    }

    override fun onStop() {
        orientation.disable()
        handler.removeCallbacks(histogramTick)
        levelView.stop()
        cancelTimer()
        sheet?.dismiss()
        recording?.stop(); recording = null
        super.onStop()
    }

    override fun onDestroy() {
        analysisExecutor.shutdown()
        clickSound.release()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event.repeatCount == 0) onShutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    // ---------- Settings storage ----------

    private fun loadSettings() {
        flash = prefs.getInt("flash", flash)
        timerSeconds = prefs.getInt("timer", timerSeconds)
        aspect = Aspect.values().firstOrNull { it.name == prefs.getString("aspect", null) } ?: aspect
        photoSize = prefs.getInt("photoSize", 0).coerceIn(0, PHOTO_SIZES.lastIndex)
        quality = when (prefs.getString("quality", "1080p")) {
            "4K" -> Quality.UHD
            "720p" -> Quality.HD
            else -> Quality.FHD
        }
        audio = prefs.getBoolean("audio", audio)
        mirrorSelfie = prefs.getBoolean("mirror", mirrorSelfie)
        grid = prefs.getBoolean("grid", grid)
        crosshair = prefs.getBoolean("crosshair", crosshair)
        level = prefs.getBoolean("level", level)
        sound = prefs.getBoolean("sound", sound)
        stabilise = prefs.getBoolean("stabilise", stabilise)
        fps60 = prefs.getBoolean("fps60", fps60)
        filter = PhotoFilter.values().firstOrNull { it.name == prefs.getString("filter", null) } ?: filter
        night.look = prefs.getInt("nightLook", night.look).coerceIn(0, NightState.LOOKS.lastIndex)
        guides.grid = grid
        guides.crosshair = crosshair
        levelView.visibility = if (level) View.VISIBLE else View.GONE
    }

    private fun saveSettings() {
        prefs.edit()
            .putInt("flash", flash).putInt("timer", timerSeconds).putString("aspect", aspect.name)
            .putInt("photoSize", photoSize).putString("quality", qualityName(quality))
            .putBoolean("audio", audio).putBoolean("mirror", mirrorSelfie)
            .putBoolean("grid", grid).putBoolean("crosshair", crosshair).putBoolean("level", level)
            .putBoolean("sound", sound).putBoolean("stabilise", stabilise).putBoolean("fps60", fps60)
            .putString("filter", filter.name).putInt("nightLook", night.look)
            .apply()
    }

    private fun qualityName(q: Quality) = when (q) {
        Quality.UHD -> "4K"
        Quality.HD -> "720p"
        else -> "1080p"
    }

    // ---------- Screen chrome ----------

    /** True while a change would disturb a capture or recording. */
    private fun locked(): Boolean {
        val result = busy || recording != null
        if (result) toast("Wait or stop recording first")
        return result
    }

    private fun toolbarItem(description: String, content: List<View>, onClick: () -> Unit) {
        val item = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            isFocusable = true
            contentDescription = description
            setBackgroundResource(ripple())
            setOnClickListener { onClick() }
        }
        content.forEach { item.addView(it) }
        rotating += item.getChildAt(0)
        findViewById<LinearLayout>(R.id.topBar).addView(item, LinearLayout.LayoutParams(0, dp(48), 1f))
    }

    private fun buildTopBar() {
        flashIcon = ImageView(this)
        toolbarItem("Flash", listOf(flashIcon)) { cycleFlash() }

        timerIcon = ImageView(this).apply { setImageResource(R.drawable.ic_timer) }
        timerText = label("", 12f, Palette.ACCENT)
        toolbarItem("Self timer", listOf(timerIcon, timerText)) {
            timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 5; 5 -> 10; else -> 0 }
            cancelTimer()
            saveSettings()
            updateToolbar()
        }

        aspectText = label("", 14f)
        toolbarItem("Aspect ratio", listOf(aspectText)) {
            if (mode == Mode.VIDEO) toast("Video records at 16:9")
            else if (mode != Mode.QR && !locked()) {
                aspect = Aspect.values()[(aspect.ordinal + 1) % Aspect.values().size]
                saveSettings()
                bind()
            }
        }

        adjustIcon = ImageView(this).apply { setImageResource(R.drawable.ic_tune) }
        toolbarItem("Exposure and filters", listOf(adjustIcon)) {
            if (mode != Mode.QR && !busy) setAdjust(!adjustOpen)
        }

        toolbarItem("Settings", listOf(ImageView(this).apply { setImageResource(R.drawable.ic_settings) })) {
            openSettings()
        }
    }

    private fun updateToolbar() {
        val torch = camera?.cameraInfo?.torchState?.value == TorchState.ON
        val icon = when {
            mode == Mode.VIDEO -> if (torch) R.drawable.ic_flash_on else R.drawable.ic_flash_off
            flash == ImageCapture.FLASH_MODE_ON -> R.drawable.ic_flash_on
            flash == ImageCapture.FLASH_MODE_AUTO -> R.drawable.ic_flash_auto
            else -> R.drawable.ic_flash_off
        }
        flashIcon.setImageResource(icon)
        val usable = camera?.cameraInfo?.hasFlashUnit() == true && mode != Mode.NIGHT && mode != Mode.QR
        flashIcon.alpha = if (usable) 1f else 0.35f
        val lit = usable && icon != R.drawable.ic_flash_off
        flashIcon.imageTintList = ColorStateList.valueOf(if (lit) Palette.ACCENT else Palette.TEXT)

        timerText.text = if (timerSeconds == 0) "" else " ${timerSeconds}s"
        timerIcon.imageTintList = ColorStateList.valueOf(if (timerSeconds == 0) Palette.TEXT else Palette.ACCENT)
        aspectText.text = if (mode == Mode.VIDEO) "16:9" else aspect.label
        aspectText.alpha = if (mode == Mode.VIDEO || mode == Mode.QR) 0.35f else 1f
        val adjusted = adjustOpen || (filter != PhotoFilter.NONE && filtersAllowed())
        adjustIcon.imageTintList = ColorStateList.valueOf(if (adjusted) Palette.ACCENT else Palette.TEXT)
        adjustIcon.alpha = if (mode == Mode.QR) 0.35f else 1f
    }

    private fun cycleFlash() {
        val c = camera ?: return
        if (!c.cameraInfo.hasFlashUnit()) return toast("This camera has no flash")
        when (mode) {
            Mode.NIGHT -> toast("Night mode does not use the flash")
            Mode.QR -> {}
            // Video has no flash burst, so the button works as a torch.
            Mode.VIDEO -> c.cameraControl.enableTorch(c.cameraInfo.torchState.value != TorchState.ON)
            else -> {
                if (busy) return
                flash = when (flash) {
                    ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                    ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                    else -> ImageCapture.FLASH_MODE_OFF
                }
                imageCapture?.flashMode = flash
                saveSettings()
                updateToolbar()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBottomControls() {
        val gallery = findViewById<ImageButton>(R.id.gallery)
        val flip = findViewById<ImageButton>(R.id.flip)
        val pause = findViewById<ImageButton>(R.id.pause)
        listOf(gallery, flip, pause).forEach { it.background = rounded(Palette.SURFACE, 28, Palette.BORDER) }
        gallery.clipToOutline = true
        rotating += listOf(gallery, flip)

        gallery.setOnClickListener { openViewer() }
        flip.setOnClickListener {
            if (!locked()) {
                flip.animate().rotationBy(180f).setDuration(250).start()
                switchCamera()
            }
        }
        pause.setOnClickListener {
            val r = recording ?: return@setOnClickListener
            paused = !paused
            if (paused) r.pause() else r.resume()
            pause.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
            pause.contentDescription = if (paused) "Resume recording" else "Pause recording"
        }
        shutter.setOnClickListener { onShutter() }
        shutter.setOnTouchListener { view, event ->
            val scale = when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> 0.9f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 1f
                else -> null
            }
            if (scale != null) view.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
            false
        }
        findViewById<TextView>(R.id.lensBadge).setOnClickListener { openSettings() }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        shutter.isEnabled = !value
        shutter.alpha = if (value) 0.5f else 1f
        findViewById<View>(R.id.busy).visibility = if (value) View.VISIBLE else View.GONE
    }

    private fun captureFeedback() {
        if (sound) clickSound.play(MediaActionSound.SHUTTER_CLICK)
        val flashView = findViewById<View>(R.id.captureFlash)
        flashView.alpha = 0.6f
        flashView.animate().alpha(0f).setDuration(180).start()
    }

    // ---------- Contextual panel ----------

    private fun filtersAllowed() = mode != Mode.VIDEO && mode != Mode.QR

    private fun setAdjust(open: Boolean) {
        adjustOpen = open
        closeAdjust.isEnabled = open
        exposureShown = false
        handler.removeCallbacks(hideExposure)
        renderPanel()
        updateToolbar()
    }

    /** Colours the live preview. Video is recorded without filters, so it is shown without them. */
    private fun applyFilter() {
        val matrix = if (filtersAllowed()) filter.matrix else null
        val paint = matrix?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } }
        preview.setLayerType(if (paint == null) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE, paint)
    }

    private fun addExposure(c: Camera) {
        if (!c.cameraInfo.exposureState.isExposureCompensationSupported) return
        panel.addView(exposureControl(this, c.cameraInfo.exposureState) {
            c.cameraControl.setExposureCompensationIndex(it)
            // A temporary slider stays while it is being used.
            if (exposureShown) scheduleExposureHide()
        })
    }

    private fun scheduleExposureHide() {
        handler.removeCallbacks(hideExposure)
        handler.postDelayed(hideExposure, 4000)
    }

    /** Shows only what the current task needs: adjustments, mode controls or nothing. */
    private fun renderPanel() {
        panel.removeAllViews()
        nightProgress = null
        val c = camera
        if (c != null) {
            if (adjustOpen) {
                if (mode != Mode.PRO) addExposure(c)
                if (filtersAllowed()) {
                    addFilterSelector(panel, preview.bitmap, filter) {
                        if (!busy) {
                            filter = it
                            saveSettings()
                            applyFilter()
                            renderPanel()
                            updateToolbar()
                        }
                    }
                }
            } else when (mode) {
                Mode.PRO -> addProPanel(panel, c, pro, ::locked, ::applyOptions, ::renderPanel)
                Mode.NIGHT -> nightProgress = addNightPanel(panel, c, night, ::locked) {
                    saveSettings()
                    renderPanel()
                }
                else -> if (exposureShown) addExposure(c)
            }
        }
        panel.background = rounded(Palette.PANEL, 16)
        panel.setPadding(dp(8), dp(6), dp(8), dp(6))
        panel.visibility = if (panel.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun updateHistogram() {
        handler.removeCallbacks(histogramTick)
        findViewById<View>(R.id.histogram).visibility = if (mode == Mode.PRO) View.VISIBLE else View.GONE
        if (mode == Mode.PRO) handler.postDelayed(histogramTick, 500)
    }

    // ---------- Camera binding ----------

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            provider = future.get()
            // Wait for layout, which the full-screen ratio depends on.
            preview.post { bind() }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun switchCamera() {
        if (busy || recording != null) return
        front = !front
        lensId = null
        pro.reset()
        bind()
    }

    private fun switchMode(next: Mode) {
        if (next == mode || locked()) return
        mode = next
        pro.reset()
        adjustOpen = false
        closeAdjust.isEnabled = false
        bind()
    }

    private fun availableModes(): List<Mode> {
        val c = camera ?: return Mode.values().toList()
        val capabilities = Camera2CameraInfo.from(c.cameraInfo)
            .getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val manual = capabilities?.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        ) == true
        return Mode.values().filter { it != Mode.PRO || manual }
    }

    private fun bind() {
        val p = provider ?: return
        cancelTimer()
        aeLocked = false
        longShot = false
        exposureShown = false
        handler.removeCallbacks(hideExposure)
        p.unbindAll()
        imageCapture = null
        videoCapture = null

        val id = lensId
        val selector = when {
            front -> CameraSelector.DEFAULT_FRONT_CAMERA
            id == null -> CameraSelector.DEFAULT_BACK_CAMERA
            else -> CameraSelector.Builder()
                .addCameraFilter { list -> list.filter { Camera2CameraInfo.from(it).cameraId == id } }
                .build()
        }

        val wide = mode == Mode.VIDEO || (mode != Mode.QR && (aspect == Aspect.WIDE || aspect == Aspect.FULL))
        val ratio = AspectRatioStrategy(
            if (wide) AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3,
            AspectRatioStrategy.FALLBACK_RULE_AUTO
        )
        val previewBuilder = Preview.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build())
        var videoInfo = ""
        if (mode == Mode.VIDEO) {
            videoInfo = qualityName(quality)
            val info = selector.filter(p.availableCameraInfos).firstOrNull()?.let { Camera2CameraInfo.from(it) }
            val fast = fastRange(info)
            val extender = Camera2Interop.Extender(previewBuilder)
            if (fps60 && fast != null) {
                extender.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fast)
                videoInfo += " · 60 fps"
            }
            if (stabilise && canStabilise(info)) {
                extender.setCaptureRequestOption(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                )
                videoInfo += " · stabilised"
            }
        }
        // Fill the screen. A square picture is shown whole, or its sides would be cut off.
        val filled = mode == Mode.VIDEO || mode == Mode.QR || aspect != Aspect.SQUARE
        preview.scaleType =
            if (filled) PreviewView.ScaleType.FILL_CENTER else PreviewView.ScaleType.FIT_CENTER
        guides.filled = filled
        val previewUseCase = previewBuilder.build()
        previewUseCase.setSurfaceProvider(preview.surfaceProvider)

        val second: UseCase = when (mode) {
            Mode.VIDEO -> {
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(quality, FallbackStrategy.lowerQualityOrHigherThan(quality))
                    ).build()
                VideoCapture.withOutput(recorder).also { videoCapture = it }
            }
            Mode.QR -> ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().also { it.setAnalyzer(analysisExecutor, ::scan) }
            else -> stillCapture(ratio).also { imageCapture = it }
        }

        val group = UseCaseGroup.Builder().addUseCase(previewUseCase).addUseCase(second)
        val still = mode != Mode.VIDEO && mode != Mode.QR
        // Square and full screen are crops of the sensor picture.
        if (still && (aspect == Aspect.SQUARE || aspect == Aspect.FULL)) {
            val shape = if (aspect == Aspect.SQUARE || preview.height == 0) Rational(1, 1)
            else Rational(preview.width, preview.height)
            group.setViewPort(
                ViewPort.Builder(shape, preview.display?.rotation ?: Surface.ROTATION_0).build()
            )
        }

        try {
            camera = p.bindToLifecycle(this, selector, group.build())
        } catch (e: Exception) {
            camera = null
            toast("This camera cannot do that: ${e.message}")
            if (lensId != null) { lensId = null; bind() }
            return
        }
        updateScreen(videoInfo)
    }

    private fun stillCapture(ratio: AspectRatioStrategy): ImageCapture {
        val resolution = ResolutionSelector.Builder().setAspectRatioStrategy(ratio)
        val size = PHOTO_SIZES[photoSize].second
        if (size == null) {
            resolution.setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
            resolution.setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
        } else {
            resolution.setResolutionStrategy(
                ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
            )
        }
        val builder = ImageCapture.Builder()
        // Ask the image processor for its best noise reduction and sharpening.
        Camera2Interop.Extender(builder)
            .setCaptureRequestOption(
                CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
            )
            .setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
        return builder
            .setCaptureMode(
                if (mode == Mode.NIGHT) ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                else ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            )
            .setResolutionSelector(resolution.build())
            .setFlashMode(if (mode == Mode.NIGHT) ImageCapture.FLASH_MODE_OFF else flash)
            .build()
    }

    private fun fastRange(info: Camera2CameraInfo?): Range<Int>? =
        info?.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.filter { it.upper == 60 }?.maxByOrNull { it.lower }

    private fun canStabilise(info: Camera2CameraInfo?) =
        info?.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            ?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true

    /** Brings every control in line with the camera that was just opened. */
    private fun updateScreen(videoInfo: String) {
        val c = camera ?: return
        watchCamera(c)
        shutter.setBackgroundResource(
            if (mode == Mode.VIDEO) R.drawable.shutter_video else R.drawable.shutter_photo
        )
        shutter.visibility = if (mode == Mode.QR) View.INVISIBLE else View.VISIBLE
        guides.aspect = when {
            mode == Mode.VIDEO -> 9f / 16f
            mode == Mode.QR || aspect == Aspect.STANDARD -> 3f / 4f
            aspect == Aspect.WIDE -> 9f / 16f
            aspect == Aspect.SQUARE -> 1f
            else -> if (preview.height > 0) preview.width.toFloat() / preview.height else 9f / 16f
        }
        status.text = idleStatus(videoInfo)
        applyFilter()
        updateHistogram()

        val modes = availableModes()
        modeSelector.show(modes.map { it.label }, modes.indexOf(mode)) { switchMode(modes[it]) }

        val zoom = c.cameraInfo.zoomState.value
        val min = zoom?.minZoomRatio ?: 1f
        val max = zoom?.maxZoomRatio ?: 1f
        val levels = listOf(min, 1f, 2f, 5f).filter { it in min..max }.distinct()
        zoomSelector.show(levels) { animateZoom(it) }
        zoomSelector.highlight(zoom?.zoomRatio ?: 1f)
        c.cameraInfo.zoomState.observe(this) { zoomSelector.highlight(it.zoomRatio) }

        val badge = findViewById<TextView>(R.id.lensBadge)
        val lens = provider?.let { rearLenses(it) }?.firstOrNull { it.id == lensId }
        badge.visibility = if (!front && lensId != null) View.VISIBLE else View.GONE
        badge.text = "${lens?.name ?: "Other"} camera · Change"
        badge.background = rounded(Palette.FLOATING, 16, Palette.BORDER)

        applyOptions()
        renderPanel()
        updateToolbar()
        sheet?.refresh()

        // A short fade covers the change of camera or mode.
        preview.alpha = 0.3f
        preview.animate().alpha(1f).setDuration(220).start()
    }

    private fun idleStatus(videoInfo: String = "") =
        imageCapture?.resolutionInfo?.let {
            val crop = it.cropRect
            val pixels = if (crop != null) crop.width() * crop.height()
            else it.resolution.width * it.resolution.height
            String.format(Locale.US, "%.1f MP", pixels / 1_000_000.0)
        } ?: videoInfo

    private fun watchCamera(c: Camera) {
        c.cameraInfo.zoomState.removeObservers(this)
        c.cameraInfo.torchState.removeObservers(this)
        c.cameraInfo.torchState.observe(this) { updateToolbar() }
        // Explains a blank preview instead of failing silently.
        c.cameraInfo.cameraState.removeObservers(this)
        c.cameraInfo.cameraState.observe(this) {
            when (it.error?.code) {
                null -> {}
                CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE ->
                    toast("Another app is using the camera")
                CameraState.ERROR_CAMERA_DISABLED -> toast("The camera is turned off on this phone")
                else -> toast("Camera error. Close the app and open it again.")
            }
        }
    }

    private fun animateZoom(target: Float) {
        val c = camera ?: return
        val start = c.cameraInfo.zoomState.value?.zoomRatio ?: 1f
        android.animation.ValueAnimator.ofFloat(start, target).apply {
            duration = 220
            addUpdateListener { if (camera === c) c.cameraControl.setZoomRatio(it.animatedValue as Float) }
            start()
        }
    }

    // ---------- Live camera options ----------

    /** Every live camera setting together, because each call replaces the last one. */
    private fun options(): CaptureRequestOptions {
        val o = CaptureRequestOptions.Builder()
        if (aeLocked) o.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
        fun manualExposure(sensitivity: Int, time: Long) {
            o.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            o.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, sensitivity)
            o.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, time)
        }
        if (mode == Mode.NIGHT && longShot) manualExposure(night.iso, night.seconds * 1_000_000_000L)
        if (mode == Mode.PRO) {
            o.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, pro.whiteBalance)
            if (pro.iso != null || pro.exposureNs != null) {
                // Slow shutters would freeze the preview, so it is capped until the shot.
                val time = pro.exposureNs ?: 16_666_666L
                manualExposure(pro.iso ?: 200, if (longShot) time else minOf(time, PREVIEW_LIMIT_NS))
            }
            pro.focus?.let {
                o.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                o.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, it)
            }
        }
        return o.build()
    }

    private fun applyOptions() {
        val c = camera ?: return
        Camera2CameraControl.from(c.cameraControl).setCaptureRequestOptions(options())
    }

    /** Switches to the full shutter time, then runs the capture once the camera has it. */
    private fun withLongExposure(take: () -> Unit) {
        val c = camera ?: return
        longShot = true
        Camera2CameraControl.from(c.cameraControl).setCaptureRequestOptions(options())
            .addListener({ take() }, ContextCompat.getMainExecutor(this))
    }

    private fun endLongExposure() {
        if (!longShot) return
        longShot = false
        applyOptions()
    }

    // ---------- Gestures and focus ----------

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val c = camera ?: return true
                val current = c.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                c.cameraControl.setZoomRatio(current * detector.scaleFactor)
                return true
            }
        })
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (adjustOpen) setAdjust(false)
                focusAt(e.x, e.y, lock = false)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                switchCamera()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!pinch.isInProgress) focusAt(e.x, e.y, lock = true)
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val start = e1 ?: return false
                val dx = e2.x - start.x
                if (kotlin.math.abs(dx) < dp(80) || kotlin.math.abs(dx) < 2 * kotlin.math.abs(e2.y - start.y)) {
                    return false
                }
                val modes = availableModes()
                modes.getOrNull(modes.indexOf(mode) + if (dx < 0) 1 else -1)?.let { switchMode(it) }
                return true
            }
        })
        preview.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            if (!pinch.isInProgress) taps.onTouchEvent(event)
            true
        }
    }

    /** Tap focuses. A long press also holds focus and exposure until the next tap. */
    private fun focusAt(x: Float, y: Float, lock: Boolean) {
        val c = camera ?: return
        if (busy || pro.focus != null) return
        aeLocked = false
        applyOptions()
        val action = FocusMeteringAction.Builder(preview.meteringPointFactory.createPoint(x, y))
        if (lock) action.disableAutoCancel()
        c.cameraControl.startFocusAndMetering(action.build())
        showFocusRing(x, y)
        if (mode == Mode.PHOTO || mode == Mode.VIDEO) {
            exposureShown = true
            renderPanel()
            scheduleExposureHide()
        }
        if (lock) {
            // Give exposure a moment to settle on the new point before locking it.
            handler.postDelayed({
                if (camera === c) {
                    aeLocked = true
                    applyOptions()
                    toast("Focus and exposure locked")
                }
            }, 800)
        }
    }

    private fun showFocusRing(x: Float, y: Float) {
        val ring = findViewById<View>(R.id.focusRing)
        ring.animate().cancel()
        ring.x = x - dp(36)
        ring.y = y - dp(36)
        ring.alpha = 1f
        ring.scaleX = 1.4f
        ring.scaleY = 1.4f
        ring.visibility = View.VISIBLE
        ring.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(200).withEndAction {
            ring.animate().alpha(0f).setStartDelay(700).setDuration(300).start()
        }.start()
    }

    // ---------- Capture ----------

    private fun cancelTimer() {
        timer?.cancel()
        timer = null
        countdown.text = ""
    }

    private fun onShutter() {
        if (mode == Mode.QR || busy) return
        shutter.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (timer != null) return cancelTimer()
        if (recording != null) { recording?.stop(); recording = null; return }
        if (adjustOpen) setAdjust(false)
        if (timerSeconds == 0) return capture()
        timer = object : CountDownTimer(timerSeconds * 1000L, 1000) {
            override fun onTick(left: Long) { countdown.text = ((left + 999) / 1000).toString() }
            override fun onFinish() { cancelTimer(); capture() }
        }.start()
    }

    private fun capture() {
        if (filesDir.usableSpace < MIN_FREE_BYTES) return toast("Storage is almost full")
        when (mode) {
            Mode.VIDEO -> startVideo()
            Mode.NIGHT -> takeNight()
            else -> {
                val time = pro.exposureNs ?: 0L
                if (mode == Mode.PRO && time > PREVIEW_LIMIT_NS) {
                    setBusy(true)
                    withLongExposure {
                        status.text = "Exposing ${speedName(time)}, don't move"
                        takePhoto()
                    }
                } else takePhoto()
            }
        }
    }

    private fun photoDone(message: String?, uri: Uri?) {
        setBusy(false)
        endLongExposure()
        nightProgress?.visibility = View.INVISIBLE
        status.text = idleStatus()
        message?.let { toast(it) }
        showThumbnail(uri)
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return photoDone(null, null)
        filter.matrix?.let { return takeFilteredPhoto(capture, it) }
        val options = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, captureValues("image/jpeg")
        ).setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = front && mirrorSelfie }).build()

        setBusy(true)
        captureFeedback()
        capture.takePicture(options, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) =
                    photoDone(null, result.savedUri)

                override fun onError(e: ImageCaptureException) = photoDone("Photo failed: ${e.message}", null)
            })
    }

    private fun jpegBytes(image: ImageProxy): ByteArray {
        val buffer = image.planes[0].buffer
        return ByteArray(buffer.remaining()).also { buffer.get(it) }
    }

    /** Filtered photos are processed in memory before saving. */
    private fun takeFilteredPhoto(capture: ImageCapture, colours: ColorMatrix) {
        val mirror = front && mirrorSelfie
        setBusy(true)
        captureFeedback()
        capture.takePicture(analysisExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val bytes = jpegBytes(image)
                    val photo = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: error("Could not read the photo")
                    val uri = savePhoto(
                        this@MainActivity, photo, Rect(image.cropRect),
                        image.imageInfo.rotationDegrees, mirror, colours
                    )
                    runOnUiThread { photoDone(null, uri) }
                } catch (e: Throwable) {
                    runOnUiThread { photoDone("Photo failed: ${e.message}", null) }
                } finally {
                    image.close()
                }
            }

            override fun onError(e: ImageCaptureException) {
                runOnUiThread { photoDone("Photo failed: ${e.message}", null) }
            }
        })
    }

    private fun takeNight() {
        val capture = imageCapture ?: return
        val stacker = NightStacker()
        val gamma = night.gamma
        val colours = filter.matrix
        val mirror = front && mirrorSelfie
        val seconds = night.seconds
        val frames = if (seconds == 0) night.frames else 1
        val bar = nightProgress
        bar?.max = if (seconds == 0) frames else seconds * 10
        bar?.progress = 0
        bar?.visibility = View.VISIBLE
        setBusy(true)
        captureFeedback()

        fun shoot(n: Int) {
            runOnUiThread {
                if (seconds == 0) {
                    status.text = "Hold still ${n + 1}/$frames"
                    bar?.progress = n + 1
                } else {
                    status.text = "Exposing ${seconds}s, don't move"
                    object : CountDownTimer(seconds * 1000L, 100) {
                        override fun onTick(left: Long) { bar?.progress = ((seconds * 1000L - left) / 100).toInt() }
                        override fun onFinish() { bar?.progress = seconds * 10 }
                    }.start()
                }
            }
            capture.takePicture(analysisExecutor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val rotation = image.imageInfo.rotationDegrees
                        val crop = Rect(image.cropRect)
                        val bytes = jpegBytes(image)
                        image.close()
                        stacker.add(bytes)
                        if (n + 1 < frames) return shoot(n + 1)
                        runOnUiThread { status.text = "Saving" }
                        val uri = savePhoto(
                            this@MainActivity, stacker.result(gamma), crop, rotation, mirror, colours
                        )
                        runOnUiThread { photoDone(null, uri) }
                    } catch (e: Throwable) {
                        image.close()
                        runOnUiThread { photoDone("Night photo failed: ${e.message}", null) }
                    }
                }

                override fun onError(e: ImageCaptureException) {
                    runOnUiThread { photoDone("Night photo failed: ${e.message}", null) }
                }
            })
        }
        if (seconds == 0) shoot(0) else withLongExposure { shoot(0) }
    }

    private fun recordingChrome(active: Boolean) {
        paused = false
        findViewById<View>(R.id.flip).visibility = if (active) View.INVISIBLE else View.VISIBLE
        findViewById<ImageButton>(R.id.pause).apply {
            setImageResource(R.drawable.ic_pause)
            visibility = if (active) View.VISIBLE else View.GONE
        }
    }

    @SuppressLint("MissingPermission")
    private fun startVideo() {
        val video = videoCapture ?: return
        val options = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(captureValues("video/mp4"))
            .build()
        var pending = video.output.prepareRecording(this, options)
        if (audio && hasPermission(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    shutter.setBackgroundResource(R.drawable.shutter_recording)
                    recordingChrome(true)
                }
                is VideoRecordEvent.Status -> {
                    val s = event.recordingStats.recordedDurationNanos / 1_000_000_000
                    val state = if (paused) "Paused" else "● REC"
                    status.text = String.format(Locale.US, "%s  %02d:%02d", state, s / 60, s % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    shutter.setBackgroundResource(R.drawable.shutter_video)
                    recordingChrome(false)
                    status.text = qualityName(quality)
                    if (event.hasError()) toast("Recording ended with error ${event.error}")
                    showThumbnail(event.outputResults.outputUri)
                }
            }
        }
    }

    // ---------- Gallery ----------

    private fun showThumbnail(uri: Uri?) {
        if (uri == null || uri == Uri.EMPTY) return
        runCatching {
            val bitmap = contentResolver.loadThumbnail(uri, Size(200, 200), null)
            val gallery = findViewById<ImageButton>(R.id.gallery)
            gallery.scaleType = ImageView.ScaleType.CENTER_CROP
            gallery.setImageBitmap(bitmap)
        }
    }

    /** Shows the newest capture on the gallery button, or an empty-gallery icon. */
    private fun refreshThumbnail() {
        val latest = loadCaptures(this).firstOrNull()
        if (latest != null) return showThumbnail(latest.uri)
        val gallery = findViewById<ImageButton>(R.id.gallery)
        gallery.scaleType = ImageView.ScaleType.CENTER
        gallery.setImageResource(R.drawable.ic_gallery)
    }

    private fun openViewer() {
        if (locked()) return
        if (loadCaptures(this).isEmpty()) return toast("Take a photo or video first")
        startActivity(Intent(this, ViewerActivity::class.java))
    }

    // ---------- Settings sheet ----------

    private fun openSettings() {
        if (locked() || camera == null) return
        val next = SettingsSheet(this) { settingsRows() }
        sheet = next
        next.show()
    }

    /** Lists only what the camera in use supports. */
    private fun SettingsSheet.settingsRows() {
        val c = camera ?: return
        val info = Camera2CameraInfo.from(c.cameraInfo)

        val lenses = if (front) emptyList() else provider?.let { rearLenses(it) }.orEmpty()
        if (lenses.size > 1) {
            group("CAMERA")
            val current = lenses.indexOfFirst { it.id == lensId }.coerceAtLeast(0)
            options("Rear sensor", lenses[current].detail, lenses.map { it.name }, current) {
                if (lenses[it].id != lensId) {
                    lensId = lenses[it].id
                    pro.reset()
                    bind()
                }
            }
        }

        group("PHOTO")
        val largest = info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(android.graphics.ImageFormat.JPEG)?.maxOfOrNull { it.width * it.height } ?: 0
        val sizes = PHOTO_SIZES.filter { entry -> entry.second?.let { it.width * it.height < largest } ?: true }
        val chosen = sizes.indexOf(PHOTO_SIZES[photoSize]).coerceAtLeast(0)
        options("Photo resolution", "Smaller photos save space.", sizes.map { it.first }, chosen) {
            photoSize = PHOTO_SIZES.indexOf(sizes[it])
            saveSettings()
            bind()
        }
        toggle("Mirror selfies", "Save front photos as you see them.", mirrorSelfie) {
            mirrorSelfie = it
            saveSettings()
        }

        group("VIDEO")
        @Suppress("DEPRECATION")
        val supported = QualitySelector.getSupportedQualities(c.cameraInfo)
        val qualities = listOf(Quality.UHD, Quality.FHD, Quality.HD).filter { it in supported }
        if (qualities.isNotEmpty()) {
            options(
                "Video resolution", "Higher resolution makes larger files.",
                qualities.map { qualityName(it) }, qualities.indexOf(quality)
            ) {
                quality = qualities[it]
                saveSettings()
                if (mode == Mode.VIDEO) bind()
            }
        }
        if (fastRange(info) != null) {
            options("Frame rate", "60 fps gives smoother motion.", listOf("30 fps", "60 fps"), if (fps60) 1 else 0) {
                fps60 = it == 1
                saveSettings()
                if (mode == Mode.VIDEO) bind()
            }
        }
        if (canStabilise(info)) {
            toggle("Stabilisation", "Reduces shake in video.", stabilise) {
                stabilise = it
                saveSettings()
                if (mode == Mode.VIDEO) bind()
            }
        }
        toggle("Record audio", "Include sound in videos.", audio) { audio = it; saveSettings() }

        group("COMPOSITION")
        toggle("Grid lines", "Rule-of-thirds guide.", grid) { grid = it; guides.grid = it; saveSettings() }
        toggle("Centre crosshair", "Marks the middle of the frame.", crosshair) {
            crosshair = it
            guides.crosshair = it
            saveSettings()
        }
        toggle("Horizon level", "Turns green when the phone is straight.", level) {
            level = it
            levelView.visibility = if (it) View.VISIBLE else View.GONE
            if (it) levelView.start() else levelView.stop()
            saveSettings()
        }

        group("GENERAL")
        toggle("Shutter sound", "Play a click when taking a photo.", sound) { sound = it; saveSettings() }
        action("Camera information", "What this phone reports about its cameras.") { showReport() }
    }

    private fun showReport() {
        val report = cameraReport(this)
        AlertDialog.Builder(this)
            .setTitle("Camera info")
            .setMessage(report)
            .setPositiveButton("Copy") { _, _ ->
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Camera info", report))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    // ---------- QR ----------

    private fun scan(frame: ImageProxy) {
        val image = frame.image ?: return frame.close()
        scanner.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
            .addOnSuccessListener { codes ->
                val value = codes.firstOrNull()?.rawValue
                if (value != null && !qrShowing && mode == Mode.QR) showCode(value)
            }
            .addOnCompleteListener { frame.close() }
    }

    private fun showCode(value: String) {
        qrShowing = true
        val dialog = AlertDialog.Builder(this)
            .setTitle("Code found")
            .setMessage(value)
            .setNegativeButton("Close", null)
            .setOnDismissListener { qrShowing = false }
        // Only web links get an Open button, and the full address is shown first.
        if (value.startsWith("https://") || value.startsWith("http://")) {
            dialog.setPositiveButton("Open") { _, _ ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value))) }
            }
        }
        dialog.show()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
