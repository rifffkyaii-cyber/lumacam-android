package com.lumacam.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import android.util.Range

class MainActivity : ComponentActivity() {
    private enum class ShootingMode(val title: String) {
        PHOTO("FOTO"), PORTRAIT("POTRET"), VIDEO("VIDEO"), CINEMATIC("SINEMATIK"), LIVE("LIVE")
    }

    private enum class PhotoFilter(val title: String) {
        NORMAL("Normal"), VIVID("Vivid"), WARM("Warm"), MONO("Mono"), COOL("Cool")
    }

    private lateinit var mainExecutor: Executor
    private lateinit var root: FrameLayout
    private lateinit var previewView: PreviewView
    private lateinit var filterOverlay: View
    private lateinit var flashButton: TextView
    private lateinit var qualityButton: TextView
    private lateinit var fpsButton: TextView
    private lateinit var flipButton: TextView
    private lateinit var modeContainer: LinearLayout
    private lateinit var filterContainer: LinearLayout
    private lateinit var shutterButton: TextView
    private lateinit var statusText: TextView
    private lateinit var galleryButton: TextView

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var shootingMode = ShootingMode.PHOTO
    private var selectedFilter = PhotoFilter.NORMAL
    private var flashSetting = 0 // 0 = off, 1 = auto, 2 = on
    private var selectedQuality = 1080
    private var selectedFps = 30
    private var isRecording = false
    private var lastSavedUri: Uri? = null
    private var lastSavedWasVideo = false
    private val handler = Handler(Looper.getMainLooper())
    private val captureExecutor by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val cameraGranted = grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (cameraGranted) initializeCamera() else {
            toast("Izin kamera diperlukan untuk menjalankan LumaCam")
            finish()
        }
        if (grants[Manifest.permission.RECORD_AUDIO] == false) {
            toast("Video tetap bisa direkam tanpa suara")
        }
    }

    private val scaleDetector by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val state = camera?.cameraInfo?.zoomState?.value ?: return false
                val next = (state.zoomRatio * detector.scaleFactor).coerceIn(state.minZoomRatio, state.maxZoomRatio)
                camera?.cameraControl?.setZoomRatio(next)
                return true
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        mainExecutor = Executor { command -> runOnUiThread(command) }
        buildCameraUi()
        val missing = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            missing += Manifest.permission.CAMERA
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            missing += Manifest.permission.RECORD_AUDIO
        }
        if (missing.isEmpty()) initializeCamera() else permissionLauncher.launch(missing.toTypedArray())
    }

    private fun buildCameraUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
        root.addView(previewView, FrameLayout.LayoutParams(-1, -1))

        filterOverlay = View(this).apply { isClickable = false; isFocusable = false }
        root.addView(filterOverlay, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(0xAA090910.toInt())
                cornerRadius = dp(22).toFloat()
            }
        }
        val brand = TextView(this).apply {
            text = "LumaCam"
            textSize = 20f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        top.addView(brand, LinearLayout.LayoutParams(0, dp(44), 1f))
        flashButton = smallButton("FLASH: OFF") { cycleFlash() }
        qualityButton = smallButton("1080p") { showQualityMenu() }
        fpsButton = smallButton("30 FPS") { showFpsMenu() }
        flipButton = smallButton("↺") { switchCamera() }
        top.addView(flashButton)
        top.addView(qualityButton, LinearLayout.LayoutParams(-2, dp(44)).apply { marginStart = dp(6) })
        top.addView(fpsButton, LinearLayout.LayoutParams(-2, dp(44)).apply { marginStart = dp(6) })
        top.addView(flipButton, LinearLayout.LayoutParams(dp(42), dp(44)).apply { marginStart = dp(6) })
        val topParams = FrameLayout.LayoutParams(-1, dp(68), Gravity.TOP)
        topParams.setMargins(dp(12), dp(22), dp(12), 0)
        root.addView(top, topParams)

        val bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(0xE6090910.toInt())
                cornerRadii = floatArrayOf(dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f, 0f, 0f)
            }
        }

        statusText = TextView(this).apply {
            text = "Siap mengambil momen"
            textSize = 12f
            setTextColor(0xFFB8B5C5.toInt())
            gravity = Gravity.CENTER
        }
        bottomPanel.addView(statusText, LinearLayout.LayoutParams(-1, dp(24)))

        val filterScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        filterContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        filterScroll.addView(filterContainer)
        bottomPanel.addView(filterScroll, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(2) })

        val modeScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        modeContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        modeScroll.addView(modeContainer)
        bottomPanel.addView(modeScroll, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(4) })

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(2))
        }
        galleryButton = TextView(this).apply {
            text = "▧"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = roundBackground(0xFF282630.toInt(), 18)
            setOnClickListener { openLastCapture() }
        }
        actionRow.addView(galleryButton, LinearLayout.LayoutParams(dp(54), dp(54)))

        val centerSpacer = View(this)
        actionRow.addView(centerSpacer, LinearLayout.LayoutParams(0, dp(1), 1f))
        shutterButton = TextView(this).apply {
            text = "●"
            textSize = 40f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = roundBackground(Color.WHITE, 80)
            setOnClickListener { onShutterPressed() }
        }
        actionRow.addView(shutterButton, LinearLayout.LayoutParams(dp(76), dp(76)))
        val rightSpacer = View(this)
        actionRow.addView(rightSpacer, LinearLayout.LayoutParams(0, dp(1), 1f))
        val infoButton = TextView(this).apply {
            text = "ⓘ"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = roundBackground(0xFF282630.toInt(), 18)
            setOnClickListener { showFeatureInfo() }
        }
        actionRow.addView(infoButton, LinearLayout.LayoutParams(dp(54), dp(54)))
        bottomPanel.addView(actionRow)

        val bottomParams = FrameLayout.LayoutParams(-1, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        bottomParams.setMargins(0, 0, 0, 0)
        root.addView(bottomPanel, bottomParams)

        previewView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            if (event.action == MotionEvent.ACTION_UP && event.pointerCount == 1 && !scaleDetector.isInProgress) {
                focusAt(event.x, event.y)
            }
            true
        }

        populateFilters()
        populateModes()
        updateTopLabels()
        setContentView(root)
    }

    private fun smallButton(label: String, action: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 11f
        maxLines = 1
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setPadding(dp(10), 0, dp(10), 0)
        background = roundBackground(0xFF292733.toInt(), 18)
        setOnClickListener { action() }
        minWidth = dp(42)
    }

    private fun roundBackground(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun populateFilters() {
        filterContainer.removeAllViews()
        PhotoFilter.values().forEach { filter ->
            val chip = smallButton(filter.title) { selectedFilter = filter; populateFilters(); updateFilterOverlay() }
            chip.background = roundBackground(if (filter == selectedFilter) 0xFFB99AFF.toInt() else 0xFF292733.toInt(), 18)
            chip.setTextColor(if (filter == selectedFilter) 0xFF17121F.toInt() else Color.WHITE)
            filterContainer.addView(chip, LinearLayout.LayoutParams(-2, dp(34)).apply {
                marginEnd = dp(7)
            })
        }
        updateFilterOverlay()
    }

    private fun populateModes() {
        modeContainer.removeAllViews()
        ShootingMode.values().forEach { mode ->
            val chip = smallButton(mode.title) { changeMode(mode) }
            chip.textSize = 12f
            chip.background = roundBackground(if (mode == shootingMode) 0xFFC7A6FF.toInt() else 0xFF292733.toInt(), 18)
            chip.setTextColor(if (mode == shootingMode) 0xFF17121F.toInt() else Color.WHITE)
            modeContainer.addView(chip, LinearLayout.LayoutParams(-2, dp(38)).apply {
                marginEnd = dp(7)
            })
        }
        updateShutterAppearance()
    }

    private fun updateFilterOverlay() {
        val tint = when (selectedFilter) {
            PhotoFilter.NORMAL -> Color.TRANSPARENT
            PhotoFilter.VIVID -> 0x18E8D5FF
            PhotoFilter.WARM -> 0x20FF9D55
            PhotoFilter.MONO -> 0x18DDE0E8
            PhotoFilter.COOL -> 0x1D75BFFF
        }
        filterOverlay.setBackgroundColor(tint)
    }

    private fun initializeCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                val extFuture = ExtensionsManager.getInstanceAsync(this, cameraProvider!!)
                extFuture.addListener({
                    try { extensionsManager = extFuture.get() } catch (_: Exception) { extensionsManager = null }
                    bindCamera()
                }, mainExecutor)
            } catch (e: Exception) {
                toast("Kamera tidak dapat dibuka: ${e.localizedMessage ?: "kesalahan tidak diketahui"}")
            }
        }, mainExecutor)
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        if (isRecording) return
        try {
            provider.unbindAll()
            val baseSelector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            var selector = baseSelector
            var usingPortraitExtension = false
            if (shootingMode == ShootingMode.PORTRAIT) {
                val manager = extensionsManager
                if (manager != null && manager.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH)) {
                    selector = manager.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.BOKEH)
                    usingPortraitExtension = true
                }
            }

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val imageBuilder = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setJpegQuality(96)
            imageCapture = imageBuilder.build().also { applyFlashMode(it) }

            val quality = when (selectedQuality) {
                480 -> Quality.SD
                720 -> Quality.HD
                else -> Quality.FHD
            }
            val qualitySelector = QualitySelector.from(
                quality,
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            )
            val recorder = Recorder.Builder().setQualitySelector(qualitySelector).build()
            val videoBuilder = VideoCapture.Builder(recorder)
                .setTargetRotation(previewView.display?.rotation ?: Surface.ROTATION_0)
            chooseFpsRange(baseSelector, selectedFps)?.let { range ->
                if (selectedFps < range.lower || selectedFps > range.upper) {
                    selectedFps = range.upper
                }
                videoBuilder.setTargetFrameRate(range)
            }
            videoCapture = videoBuilder.build()

            camera = if (usingPortraitExtension) {
                provider.bindToLifecycle(this, selector, preview, imageCapture!!)
            } else {
                provider.bindToLifecycle(this, selector, preview, imageCapture!!, videoCapture!!)
            }
            if (shootingMode == ShootingMode.PORTRAIT && !usingPortraitExtension) {
                statusText.text = "Potret standar · bokeh bawaan tidak tersedia di kamera ini"
            } else {
                statusText.text = modeStatusText()
            }
            updateTopLabels()
        } catch (e: Exception) {
            toast("Gagal menghubungkan kamera: ${e.localizedMessage ?: "periksa izin/perangkat"}")
        }
    }

    private fun chooseFpsRange(selector: CameraSelector, requested: Int): Range<Int>? {
        return try {
            val ranges = cameraProvider?.getCameraInfo(selector)?.supportedFrameRateRanges.orEmpty()
            ranges.firstOrNull { it.lower == requested && it.upper == requested }
                ?: ranges.firstOrNull { requested in it }
                ?: ranges.filter { it.upper <= requested }.maxByOrNull { it.upper }
                ?: ranges.minByOrNull { kotlin.math.abs(it.upper - requested) }
        } catch (_: Exception) {
            null
        }
    }

    private fun applyFlashMode(capture: ImageCapture) {
        capture.flashMode = when (flashSetting) {
            1 -> ImageCapture.FLASH_MODE_AUTO
            2 -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    private fun cycleFlash() {
        flashSetting = (flashSetting + 1) % 3
        imageCapture?.let { applyFlashMode(it) }
        if (shootingMode == ShootingMode.VIDEO || shootingMode == ShootingMode.CINEMATIC || shootingMode == ShootingMode.LIVE) {
            camera?.cameraControl?.enableTorch(flashSetting == 2)
        }
        updateTopLabels()
    }

    private fun switchCamera() {
        if (isRecording) {
            toast("Hentikan rekaman sebelum mengganti kamera")
            return
        }
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        bindCamera()
    }

    private fun changeMode(mode: ShootingMode) {
        if (isRecording) {
            toast("Hentikan rekaman sebelum mengganti mode")
            return
        }
        shootingMode = mode
        populateModes()
        bindCamera()
    }

    private fun modeStatusText(): String = when (shootingMode) {
        ShootingMode.PHOTO -> "Foto resolusi tinggi"
        ShootingMode.PORTRAIT -> "Potret dengan bokeh jika didukung perangkat"
        ShootingMode.VIDEO -> "Video ${selectedQuality}p · target ${selectedFps} FPS"
        ShootingMode.CINEMATIC -> "Sinematik · tone hangat pada pratinjau · rekaman video"
        ShootingMode.LIVE -> "Live Photo · foto + klip gerak singkat"
    }

    private fun updateTopLabels() {
        flashButton.text = "FLASH: " + when (flashSetting) { 1 -> "AUTO"; 2 -> "ON"; else -> "OFF" }
        qualityButton.text = if (selectedQuality == 1080) "1080p" else "${selectedQuality}p"
        fpsButton.text = "$selectedFps FPS"
        flipButton.text = if (lensFacing == CameraSelector.LENS_FACING_BACK) "↺" else "↻"
    }

    private fun updateShutterAppearance() {
        val recordingLabel = isRecording
        shutterButton.text = if (recordingLabel) "■" else if (shootingMode == ShootingMode.VIDEO || shootingMode == ShootingMode.CINEMATIC) "●" else "●"
        shutterButton.textSize = if (recordingLabel) 34f else 40f
        shutterButton.setTextColor(if (recordingLabel || shootingMode == ShootingMode.VIDEO || shootingMode == ShootingMode.CINEMATIC) Color.WHITE else Color.BLACK)
        shutterButton.background = roundBackground(
            if (recordingLabel || shootingMode == ShootingMode.VIDEO || shootingMode == ShootingMode.CINEMATIC) 0xFFE64D62.toInt() else Color.WHITE,
            80
        )
    }

    private fun showQualityMenu() {
        val menu = PopupMenu(this, qualityButton)
        listOf(480, 720, 1080).forEach { value -> menu.menu.add("${value}p").setOnMenuItemClickListener {
            selectedQuality = value
            updateTopLabels()
            if (shootingMode != ShootingMode.PORTRAIT) bindCamera()
            statusText.text = modeStatusText()
            true
        } }
        menu.show()
    }

    private fun showFpsMenu() {
        val baseSelector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        val ranges = cameraProvider?.getCameraInfo(baseSelector)?.supportedFrameRateRanges.orEmpty()
        val available = listOf(30, 60, 120).filter { requested -> ranges.any { requested in it } }
            .ifEmpty { listOf(30) }
        val menu = PopupMenu(this, fpsButton)
        available.forEach { value -> menu.menu.add("$value FPS").setOnMenuItemClickListener {
            selectedFps = value
            updateTopLabels()
            if (shootingMode != ShootingMode.PORTRAIT) bindCamera()
            statusText.text = modeStatusText() + " · target FPS mengikuti kemampuan perangkat"
            true
        } }
        menu.show()
    }

    private fun onShutterPressed() {
        if (isRecording) {
            stopRecording()
            return
        }
        when (shootingMode) {
            ShootingMode.PHOTO, ShootingMode.PORTRAIT -> takePhoto()
            ShootingMode.VIDEO, ShootingMode.CINEMATIC -> startVideoRecording()
            ShootingMode.LIVE -> captureLivePhoto()
        }
    }

    private fun takePhoto() {
        val capture = imageCapture ?: run { toast("Kamera belum siap"); return }
        capture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
        val tempFile = File(cacheDir, "lumacam_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        statusText.text = "Mengambil foto…"
        capture.takePicture(options, mainExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                captureExecutor.execute {
                    try {
                        val saved = processAndSavePhoto(tempFile)
                        tempFile.delete()
                        runOnUiThread {
                            lastSavedUri = saved
                            lastSavedWasVideo = false
                            galleryButton.text = "▣"
                            statusText.text = "Foto tersimpan di Pictures/LumaCam"
                            toast("Foto berhasil disimpan")
                        }
                    } catch (e: Exception) {
                        tempFile.delete()
                        runOnUiThread { statusText.text = "Gagal memproses foto"; toast(e.localizedMessage ?: "Gagal menyimpan foto") }
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                statusText.text = "Foto gagal diambil"
                toast(exception.localizedMessage ?: "Terjadi kesalahan kamera")
            }
        })
    }

    private fun processAndSavePhoto(tempFile: File): Uri {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tempFile.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 4608 || bounds.outHeight / sample > 4608) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val decoded = BitmapFactory.decodeFile(tempFile.absolutePath, opts)
            ?: throw IllegalStateException("File foto tidak dapat dibaca")

        val exif = ExifInterface(tempFile.absolutePath)
        val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        }
        val oriented = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (oriented !== decoded) decoded.recycle()
        val filtered = applyPhotoFilter(oriented, selectedFilter)
        if (filtered !== oriented) oriented.recycle()

        val name = "LumaCam_${timestamp()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LumaCam")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Tidak dapat membuat file di galeri")
        try {
            contentResolver.openOutputStream(uri)?.use { stream ->
                if (!filtered.compress(Bitmap.CompressFormat.JPEG, 95, stream)) throw IllegalStateException("Kompresi foto gagal")
            } ?: throw IllegalStateException("Tidak dapat menulis ke galeri")
            contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            filtered.recycle()
            throw e
        }
        filtered.recycle()
        return uri
    }

    private fun applyPhotoFilter(source: Bitmap, filter: PhotoFilter): Bitmap {
        if (filter == PhotoFilter.NORMAL) return source
        val colorMatrix = ColorMatrix()
        when (filter) {
            PhotoFilter.NORMAL -> Unit
            PhotoFilter.VIVID -> colorMatrix.setSaturation(1.35f)
            PhotoFilter.MONO -> colorMatrix.setSaturation(0f)
            PhotoFilter.WARM -> colorMatrix.set(floatArrayOf(
                1.08f, 0.02f, 0f, 0f, 8f,
                0.02f, 1.02f, 0f, 0f, 3f,
                0f, 0.01f, 0.90f, 0f, -2f,
                0f, 0f, 0f, 1f, 0f
            ))
            PhotoFilter.COOL -> colorMatrix.set(floatArrayOf(
                0.94f, 0f, 0.02f, 0f, 0f,
                0f, 1.01f, 0.02f, 0f, 0f,
                0.02f, 0.02f, 1.10f, 0f, 5f,
                0f, 0f, 0f, 1f, 0f
            ))
        }
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(colorMatrix) }
        Canvas(result).drawBitmap(source, 0f, 0f, paint)
        return result
    }

    private fun startVideoRecording(isLiveCompanion: Boolean = false) {
        val capture = videoCapture ?: run { toast("Video tidak tersedia pada mode ini"); return }
        if (shootingMode == ShootingMode.CINEMATIC) {
            selectedFilter = PhotoFilter.WARM
            updateFilterOverlay()
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "LumaCam_${timestamp()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/LumaCam")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val output = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()
        var pending = capture.output.prepareRecording(this, output)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pending = pending.withAudioEnabled()
        }
        camera?.cameraControl?.enableTorch(flashSetting == 2)
        activeRecording = pending.start(mainExecutor) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    isRecording = true
                    updateShutterAppearance()
                    statusText.text = if (isLiveCompanion) "Merekam gerak Live Photo…" else "Merekam video… tekan tombol untuk berhenti"
                }
                is VideoRecordEvent.Finalize -> {
                    isRecording = false
                    activeRecording = null
                    updateShutterAppearance()
                    camera?.cameraControl?.enableTorch(false)
                    if (event.hasError()) {
                        contentResolver.delete(event.outputResults.outputUri, null, null)
                        statusText.text = "Rekaman gagal disimpan"
                        toast("Rekaman gagal: ${event.error}")
                    } else {
                        contentResolver.update(
                            event.outputResults.outputUri,
                            ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                            null,
                            null
                        )
                        lastSavedUri = event.outputResults.outputUri
                        lastSavedWasVideo = true
                        galleryButton.text = "▣"
                        statusText.text = if (isLiveCompanion) "Klip Live Photo tersimpan" else "Video tersimpan di Movies/LumaCam"
                        toast("Video berhasil disimpan")
                    }
                }
            }
        }
        if (!isLiveCompanion) {
            // CameraX reports Start asynchronously; update the button immediately for responsive feedback.
            isRecording = true
            updateShutterAppearance()
            statusText.text = "Memulai rekaman…"
        }
    }

    private fun stopRecording() {
        activeRecording?.stop()
        camera?.cameraControl?.enableTorch(false)
    }

    private fun captureLivePhoto() {
        if (videoCapture == null) {
            toast("Live Photo belum tersedia pada mode kamera ini")
            return
        }
        startVideoRecording(isLiveCompanion = true)
        handler.postDelayed({ takePhoto() }, 700)
        handler.postDelayed({ if (isRecording) stopRecording() }, 2600)
    }

    private fun focusAt(x: Float, y: Float) {
        val currentCamera = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        currentCamera.cameraControl.startFocusAndMetering(action).addListener({
            // The camera's own focus indicator is device/implementation dependent.
        }, mainExecutor)
    }

    private fun openLastCapture() {
        val uri = lastSavedUri
        if (uri == null) {
            toast("Foto atau video yang baru dibuat akan muncul di sini")
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, if (lastSavedWasVideo) "video/mp4" else "image/jpeg")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (_: Exception) {
            toast("Tidak ada aplikasi galeri yang dapat membuka file ini")
        }
    }

    private fun showFeatureInfo() {
        toast("Fokus: ketuk pratinjau · Zoom: cubit layar · Potret: bokeh jika didukung")
    }

    private fun timestamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (isRecording) activeRecording?.stop()
        captureExecutor.shutdown()
        super.onDestroy()
    }
}
