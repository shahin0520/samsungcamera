package com.samsungcamera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.BitmapRegionDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MeteringPoint
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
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
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

class MainActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var zoomLabel: TextView
    private lateinit var captureButton: TextView
    private lateinit var modePhoto: TextView
    private lateinit var modePortrait: TextView
    private lateinit var modeVideo: TextView
    private lateinit var blurLabel: TextView
    private lateinit var blurSeek: SeekBar
    private lateinit var blurPanel: LinearLayout
    private lateinit var zoomRow: LinearLayout
    private lateinit var provider: ProcessCameraProvider
    private lateinit var imageCapture: ImageCapture
    private lateinit var videoCapture: VideoCapture<Recorder>
    private var camera: Camera? = null
    private var recording: Recording? = null
    private var isVideoMode = false
    private var isPortraitMode = false
    private var isRecording = false
    private var torchEnabled = false
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var zoomRatio = 1f
    private var minZoom = 1f
    private var maxZoom = 1f
    private var blurStrength = 48
    private var blurStyle = 0
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val segmenter by lazy {
        Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            Toast.makeText(this, "Camera permission is needed to use the camera.", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.decorView.systemUiVisibility = 0
        buildCameraUi()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun label(value: String, size: Float, color: Int = Color.WHITE): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }

    private fun pill(color: Int, stroke: Int = Color.TRANSPARENT): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(30).toFloat()
            setColor(color)
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun buildCameraUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xAA000000.toInt(), 0x00000000))
        }
        val flash = label("⚡", 23f)
        flash.setOnClickListener {
            torchEnabled = !torchEnabled
            camera?.cameraControl?.enableTorch(torchEnabled && lensFacing == CameraSelector.LENS_FACING_BACK)
            flash.alpha = if (torchEnabled) 1f else .65f
        }
        top.addView(flash, LinearLayout.LayoutParams(dp(48), dp(48)))
        val spacer = View(this)
        top.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        val title = label("SAMSUNG CAMERA", 12f, Color.WHITE)
        title.letterSpacing = .12f
        top.addView(title)
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val settings = label("⋮", 27f)
        settings.setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("About this camera")
                .setMessage("Photo capture uses maximum-quality CameraX mode. Portrait blur is processed after capture on this phone. Zoom is digital and limited by the camera hardware; it cannot create true optical 5× zoom. Photos and videos are saved in Pictures/SamsungCamera.")
                .setPositiveButton("OK", null)
                .show()
        }
        top.addView(settings, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(top, FrameLayout.LayoutParams(-1, dp(68), Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(10), dp(16), dp(10), dp(20))
            setBackgroundColor(0xFF080808.toInt())
        }

        zoomRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = pill(0x99000000.toInt(), 0x33FFFFFF)
            setPadding(dp(5), dp(4), dp(5), dp(4))
        }
        listOf(1f, 2f, 3f, 5f).forEach { factor ->
            val button = label(if (factor == 1f) "1×" else "${factor.toInt()}×", 14f)
            button.setPadding(dp(15), dp(10), dp(15), dp(10))
            button.alpha = if (factor > maxZoom) 0.35f else 1f
            button.setOnClickListener {
                if (factor > maxZoom) Toast.makeText(this, "This camera lens supports up to ${String.format(Locale.US, "%.1f", maxZoom)}× zoom.", Toast.LENGTH_SHORT).show()
                setZoom(factor)
            }
            zoomRow.addView(button)
        }
        zoomLabel = label("1.0×", 12f, 0xFFFFD54F.toInt())
        zoomLabel.setPadding(dp(9), dp(8), dp(9), dp(8))
        zoomRow.addView(zoomLabel)
        bottom.addView(zoomRow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(12) })

        val modes = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(8)) }
        modePhoto = label("PHOTO", 12f, 0xFFFFD54F.toInt())
        modePortrait = label("PORTRAIT", 12f, 0xFFDDDDDD.toInt())
        modeVideo = label("VIDEO", 12f, 0xFFDDDDDD.toInt())
        listOf(modePhoto, modePortrait, modeVideo).forEach {
            it.setPadding(dp(16), dp(10), dp(16), dp(10))
            modes.addView(it)
        }
        modePhoto.setOnClickListener { setMode(0) }
        modePortrait.setOnClickListener { setMode(1) }
        modeVideo.setOnClickListener { setMode(2) }
        bottom.addView(modes)

        blurPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(6))
            background = pill(0xAA101010.toInt(), 0x33FFFFFF)
        }
        val blurHeader = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        blurLabel = label("AI BLUR  •  NATURAL  •  48%", 11f, 0xFFFFD54F.toInt())
        blurHeader.addView(blurLabel, LinearLayout.LayoutParams(0, dp(26), 1f))
        val natural = label("NATURAL", 10f, Color.WHITE).apply { setPadding(dp(8), dp(5), dp(8), dp(5)) }
        val strong = label("DSLR", 10f, Color.WHITE).apply { setPadding(dp(8), dp(5), dp(8), dp(5)) }
        natural.setOnClickListener { blurStyle = 0; updateBlurLabel() }
        strong.setOnClickListener { blurStyle = 1; updateBlurLabel() }
        blurHeader.addView(natural)
        blurHeader.addView(strong)
        blurPanel.visibility = View.GONE
        blurPanel.addView(blurHeader)
        blurSeek = SeekBar(this).apply {
            max = 100
            progress = blurStrength
            progressTintList = android.content.res.ColorStateList.valueOf(0xFFFFD54F.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    blurStrength = progress.coerceAtLeast(10)
                    updateBlurLabel()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        blurPanel.addView(blurSeek, LinearLayout.LayoutParams(-1, dp(28)))
        bottom.addView(blurPanel, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(18), 0)
        }
        val gallery = label("▧", 25f).apply {
            background = pill(0xFF262626.toInt(), 0xFF777777.toInt())
            setOnClickListener {
                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                    .setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
                try { startActivity(intent) } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "No gallery app found", Toast.LENGTH_SHORT).show()
                }
            }
        }
        controls.addView(gallery, LinearLayout.LayoutParams(dp(52), dp(52)))
        controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        captureButton = label("●", 43f).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(4), Color.WHITE)
            }
            setPadding(dp(7), dp(7), dp(7), dp(7))
            setOnClickListener { if (isVideoMode) toggleRecording() else takePhoto() }
        }
        controls.addView(captureButton, LinearLayout.LayoutParams(dp(78), dp(78)))
        controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val flip = label("↻", 27f).apply {
            background = pill(0xFF262626.toInt())
            setOnClickListener { switchCamera() }
        }
        controls.addView(flip, LinearLayout.LayoutParams(dp(52), dp(52)))
        bottom.addView(controls)
        bottom.addView(label("AI PORTRAIT • ON-DEVICE PROCESSING", 9f, 0xFF999999.toInt()).apply {
            setPadding(0, dp(12), 0, 0)
        })
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        val focusMarker = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), 0xFFFFD54F.toInt())
            }
            visibility = View.GONE
        }
        val markerParams = FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP or Gravity.START)
        root.addView(focusMarker, markerParams)

        val detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                setZoom(zoomRatio * detector.scaleFactor)
                return true
            }
        })
        var downX = 0f
        var downY = 0f
        preview.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
                MotionEvent.ACTION_UP -> {
                    val moved = kotlin.math.hypot(event.x - downX, event.y - downY)
                    if (!detector.isInProgress && moved < dp(18) && event.y < preview.height - dp(250)) {
                        focusAt(event.x, event.y)
                        markerParams.leftMargin = (event.x - dp(32)).toInt()
                        markerParams.topMargin = (event.y - dp(32)).toInt()
                        focusMarker.layoutParams = markerParams
                        focusMarker.visibility = View.VISIBLE
                        focusMarker.postDelayed({ focusMarker.visibility = View.GONE }, 900)
                    }
                }
            }
            true
        }
        setContentView(root)
        updateBlurPanel()
        blurPanelVisibility()
    }

    private fun setMode(mode: Int) {
        if (isRecording) return
        isVideoMode = mode == 2
        isPortraitMode = mode == 1
        modePhoto.setTextColor(if (mode == 0) 0xFFFFD54F.toInt() else 0xFFDDDDDD.toInt())
        modePortrait.setTextColor(if (mode == 1) 0xFFFFD54F.toInt() else 0xFFDDDDDD.toInt())
        modeVideo.setTextColor(if (mode == 2) 0xFFFFD54F.toInt() else 0xFFDDDDDD.toInt())
        blurPanelVisibility()
        captureButton.setTextColor(if (isVideoMode) 0xFFFF5252.toInt() else Color.WHITE)
    }

    private fun blurPanelVisibility() {
        if (::blurPanel.isInitialized) blurPanel.visibility = if (isPortraitMode) View.VISIBLE else View.GONE
        updateBlurLabel()
    }

    private fun updateBlurPanel() = updateBlurLabel()
    private fun updateBlurLabel() {
        if (!::blurLabel.isInitialized) return
        val style = if (blurStyle == 0) "NATURAL" else "DSLR"
        blurLabel.text = "AI BLUR  •  $style  •  $blurStrength%"
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                provider = future.get()
                val previewUseCase = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                imageCapture = ImageCapture.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                            .build()
                    )
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setJpegQuality(98)
                    .build()
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.HD,
                        androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build()
                videoCapture = VideoCapture.withOutput(recorder)
                provider.unbindAll()
                camera = provider.bindToLifecycle(this,
                    CameraSelector.Builder().requireLensFacing(lensFacing).build(),
                    previewUseCase, imageCapture, videoCapture)
                val state = camera!!.cameraInfo.zoomState.value
                minZoom = state?.minZoomRatio ?: 1f
                maxZoom = state?.maxZoomRatio ?: 1f
                setZoom(zoomRatio)
                camera?.cameraControl?.enableTorch(torchEnabled && lensFacing == CameraSelector.LENS_FACING_BACK)
            } catch (e: Exception) {
                Toast.makeText(this, "Unable to start camera: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setZoom(value: Float) {
        zoomRatio = value.coerceIn(minZoom, maxZoom)
        camera?.cameraControl?.setZoomRatio(zoomRatio)
        zoomLabel.text = String.format(Locale.US, "%.1f×", zoomRatio)
        if (::zoomRow.isInitialized) {
            for (i in 0 until min(4, zoomRow.childCount)) {
                val item = zoomRow.getChildAt(i) as? TextView ?: continue
                val factor = when (i) { 0 -> 1f; 1 -> 2f; 2 -> 3f; else -> 5f }
                item.setTextColor(if (kotlin.math.abs(zoomRatio - factor) < 0.15f) 0xFFFFD54F.toInt() else Color.WHITE)
                item.alpha = if (factor > maxZoom) 0.35f else 1f
            }
        }
    }

    private fun focusAt(x: Float, y: Float) {
        val point: MeteringPoint = preview.meteringPointFactory.createPoint(x, y)
        camera?.cameraControl?.startFocusAndMetering(
            FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
    }

    private fun takePhoto() {
        if (!::imageCapture.isInitialized || isRecording) return
        val requestedZoom = zoomRatio.coerceAtLeast(1f)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val tempFile = File(cacheDir, "capture_${stamp}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        captureButton.isEnabled = false
        Toast.makeText(this, if (requestedZoom > 1.05f) "Capturing full sensor frame for ${requestedZoom.toInt()}× detail crop…" else if (isPortraitMode) "Taking portrait photo…" else "Capturing photo…", Toast.LENGTH_SHORT).show()

        val captureAtCurrentSensorFrame = {
            imageCapture.takePicture(options, ContextCompat.getMainExecutor(this),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                        camera?.cameraControl?.setZoomRatio(requestedZoom)
                        executor.execute {
                            val outputFile = try {
                                if (requestedZoom > 1.05f) cropZoomPhoto(tempFile, stamp, requestedZoom) else tempFile
                            } catch (e: Exception) {
                                null
                            }
                            if (outputFile == null) {
                                tempFile.delete()
                                runOnUiThread {
                                    captureButton.isEnabled = true
                                    Toast.makeText(this@MainActivity, "Zoom processing failed; please try again.", Toast.LENGTH_LONG).show()
                                }
                                return@execute
                            }
                            if (outputFile !== tempFile) tempFile.delete()
                            runOnUiThread {
                                if (isPortraitMode) processPortrait(outputFile, stamp)
                                else executor.execute {
                                    val uri = publishPhoto(outputFile, stamp)
                                    outputFile.delete()
                                    runOnUiThread {
                                        captureButton.isEnabled = true
                                        Toast.makeText(this@MainActivity,
                                            if (uri != null) "Photo saved to Pictures/SamsungCamera" else "Could not save photo",
                                            Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    }
                    override fun onError(error: ImageCaptureException) {
                        camera?.cameraControl?.setZoomRatio(requestedZoom)
                        captureButton.isEnabled = true
                        Toast.makeText(this@MainActivity, error.localizedMessage ?: "Photo capture failed", Toast.LENGTH_LONG).show()
                    }
                })
        }

        if (requestedZoom > 1.05f) {
            val resetFuture = camera?.cameraControl?.setZoomRatio(1f)
            if (resetFuture != null) resetFuture.addListener({ captureAtCurrentSensorFrame() }, ContextCompat.getMainExecutor(this))
            else captureAtCurrentSensorFrame()
        } else captureAtCurrentSensorFrame()
    }

    /**
     * Capture at 1×, then read only the central sensor region for the selected zoom.
     * This avoids asking the camera pipeline to digitally enlarge the preview crop before
     * JPEG encoding. The output retains the real pixels available in that sensor region.
     */
    private fun cropZoomPhoto(source: File, stamp: String, zoom: Float): File {
        val decoder = BitmapRegionDecoder.newInstance(source.absolutePath, false)
            ?: throw IllegalStateException("Cannot read camera image")
        try {
            val width = decoder.width
            val height = decoder.height
            val cropWidth = (width / zoom).toInt().coerceAtLeast(1)
            val cropHeight = (height / zoom).toInt().coerceAtLeast(1)
            val left = (width - cropWidth) / 2
            val top = (height - cropHeight) / 2
            val region = Rect(left, top, left + cropWidth, top + cropHeight)
            val bitmap = decoder.decodeRegion(region, BitmapFactory.Options())
                ?: throw IllegalStateException("Cannot crop camera image")
            val orientation = ExifInterface(source.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val oriented = if (degrees == 0f) bitmap else {
                val matrix = Matrix().apply { postRotate(degrees) }
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                    .also { if (it !== bitmap) bitmap.recycle() }
            }
            val output = File(cacheDir, "zoom_${stamp}.jpg")
            FileOutputStream(output).use { stream ->
                if (!oriented.compress(Bitmap.CompressFormat.JPEG, 98, stream)) {
                    throw IllegalStateException("Could not encode zoom image")
                }
            }
            oriented.recycle()
            return output
        } finally {
            decoder.recycle()
        }
    }

    private fun processPortrait(file: File, stamp: String) {
        Toast.makeText(this, "AI is separating the subject…", Toast.LENGTH_SHORT).show()
        executor.execute {
            try {
                val source = decodeOriented(file)
                val longest = max(source.width, source.height)
                val bitmap = if (longest > 2400) {
                    val scale = 2400f / longest
                    Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1),
                        (source.height * scale).toInt().coerceAtLeast(1), true).also { if (it !== source) source.recycle() }
                } else source
                segmenter.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener(ContextCompat.getMainExecutor(this)) { mask ->
                        executor.execute {
                            try {
                                val radiusBase = if (blurStyle == 0) 7 else 15
                                val radius = (radiusBase + (blurStrength / 100f * 17f)).toInt().coerceIn(4, 32)
                                val output = composePortrait(bitmap, mask, radius)
                                val saved = publishBitmap(output, stamp)
                                output.recycle()
                                bitmap.recycle()
                                file.delete()
                                runOnUiThread {
                                    captureButton.isEnabled = true
                                    Toast.makeText(this@MainActivity,
                                        if (saved != null) "AI Portrait saved to Pictures/SamsungCamera" else "Could not save portrait",
                                        Toast.LENGTH_LONG).show()
                                }
                            } catch (e: Exception) {
                                bitmap.recycle()
                                file.delete()
                                runOnUiThread {
                                    captureButton.isEnabled = true
                                    Toast.makeText(this@MainActivity, "Portrait processing failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                    .addOnFailureListener(ContextCompat.getMainExecutor(this)) { error ->
                        executor.execute {
                            val uri = publishPhoto(file, stamp)
                            file.delete()
                            runOnUiThread {
                                captureButton.isEnabled = true
                                Toast.makeText(this@MainActivity,
                                    if (uri != null) "AI segmentation unavailable; original photo saved." else "Portrait failed: ${error.localizedMessage}",
                                    Toast.LENGTH_LONG).show()
                            }
                        }
                    }
            } catch (e: Exception) {
                file.delete()
                runOnUiThread {
                    captureButton.isEnabled = true
                    Toast.makeText(this@MainActivity, "Portrait failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun decodeOriented(file: File): Bitmap {
        val decoded = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalStateException("Could not decode captured image")
        val orientation = ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return decoded
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            .also { if (it !== decoded) decoded.recycle() }
    }

    private fun composePortrait(original: Bitmap, mask: com.google.mlkit.vision.segmentation.SegmentationMask, radius: Int): Bitmap {
        val blurred = boxBlur(original, radius)
        val width = original.width
        val height = original.height
        val src = IntArray(width * height)
        val bg = IntArray(width * height)
        original.getPixels(src, 0, width, 0, 0, width, height)
        blurred.getPixels(bg, 0, width, 0, 0, width, height)
        blurred.recycle()
        val mw = mask.width
        val mh = mask.height
        val buffer = mask.buffer.duplicate().order(ByteOrder.nativeOrder())
        val out = IntArray(width * height)
        for (y in 0 until height) {
            val my = ((y.toFloat() / height) * mh).toInt().coerceIn(0, mh - 1)
            for (x in 0 until width) {
                val mx = ((x.toFloat() / width) * mw).toInt().coerceIn(0, mw - 1)
                val confidence = buffer.getFloat((my * mw + mx) * 4).coerceIn(0f, 1f)
                val t = ((confidence - 0.22f) / 0.58f).coerceIn(0f, 1f)
                val alpha = t * t * (3f - 2f * t)
                val index = y * width + x
                val fg = src[index]
                val back = bg[index]
                val inv = 1f - alpha
                val r = (Color.red(fg) * alpha + Color.red(back) * inv).toInt()
                val g = (Color.green(fg) * alpha + Color.green(back) * inv).toInt()
                val b = (Color.blue(fg) * alpha + Color.blue(back) * inv).toInt()
                out[index] = Color.rgb(r, g, b)
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(out, 0, width, 0, 0, width, height)
        }
    }

    private fun boxBlur(input: Bitmap, radius: Int): Bitmap {
        val w = input.width
        val h = input.height
        val src = IntArray(w * h)
        val tmp = IntArray(w * h)
        val out = IntArray(w * h)
        input.getPixels(src, 0, w, 0, 0, w, h)
        val window = radius * 2 + 1
        for (y in 0 until h) {
            var sr = 0L; var sg = 0L; var sb = 0L
            for (k in -radius..radius) {
                val c = src[y * w + k.coerceIn(0, w - 1)]
                sr += Color.red(c); sg += Color.green(c); sb += Color.blue(c)
            }
            for (x in 0 until w) {
                tmp[y * w + x] = Color.rgb((sr / window).toInt(), (sg / window).toInt(), (sb / window).toInt())
                val remove = src[y * w + (x - radius).coerceIn(0, w - 1)]
                val add = src[y * w + (x + radius + 1).coerceIn(0, w - 1)]
                sr += Color.red(add) - Color.red(remove)
                sg += Color.green(add) - Color.green(remove)
                sb += Color.blue(add) - Color.blue(remove)
            }
        }
        for (x in 0 until w) {
            var sr = 0L; var sg = 0L; var sb = 0L
            for (k in -radius..radius) {
                val c = tmp[k.coerceIn(0, h - 1) * w + x]
                sr += Color.red(c); sg += Color.green(c); sb += Color.blue(c)
            }
            for (y in 0 until h) {
                out[y * w + x] = Color.rgb((sr / window).toInt(), (sg / window).toInt(), (sb / window).toInt())
                val remove = tmp[(y - radius).coerceIn(0, h - 1) * w + x]
                val add = tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                sr += Color.red(add) - Color.red(remove)
                sg += Color.green(add) - Color.green(remove)
                sb += Color.blue(add) - Color.blue(remove)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun publishPhoto(file: File, stamp: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "SC_$stamp.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SamsungCamera")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            contentResolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
            uri
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            null
        }
    }

    private fun publishBitmap(bitmap: Bitmap, stamp: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "SC_PORTRAIT_$stamp.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SamsungCamera")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            uri
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            null
        }
    }

    private fun toggleRecording() {
        if (isRecording) {
            recording?.stop()
            recording = null
            isRecording = false
            captureButton.text = "●"
            captureButton.setTextColor(0xFFFF5252.toInt())
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            Toast.makeText(this, "Allow microphone permission, then tap record again.", Toast.LENGTH_LONG).show()
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "SC_$stamp.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Pictures/SamsungCamera")
        }
        val output = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).build()
        recording = videoCapture.output.prepareRecording(this, output).withAudioEnabled()
            .start(ContextCompat.getMainExecutor(this)) { event ->
                if (event is VideoRecordEvent.Start) {
                    isRecording = true
                    runOnUiThread { captureButton.text = "■"; captureButton.setTextColor(0xFFFF5252.toInt()) }
                } else if (event is VideoRecordEvent.Finalize) {
                    isRecording = false
                    recording = null
                    runOnUiThread {
                        captureButton.text = "●"
                        captureButton.setTextColor(0xFFFF5252.toInt())
                        Toast.makeText(this, if (!event.hasError()) "Video saved to Pictures/SamsungCamera"
                            else "Video recording failed: ${event.error}", Toast.LENGTH_LONG).show()
                    }
                }
            }
    }

    private fun switchCamera() {
        if (isRecording) return
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        zoomRatio = 1f
        torchEnabled = false
        startCamera()
    }

    override fun onDestroy() {
        recording?.stop()
        try { segmenter.close() } catch (_: Exception) {}
        executor.shutdown()
        super.onDestroy()
    }
}
