package com.samsungcamera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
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
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var zoomLabel: TextView
    private lateinit var captureButton: TextView
    private lateinit var modePhoto: TextView
    private lateinit var modeVideo: TextView
    private lateinit var provider: ProcessCameraProvider
    private lateinit var imageCapture: ImageCapture
    private lateinit var videoCapture: VideoCapture<Recorder>
    private var camera: Camera? = null
    private var recording: Recording? = null
    private var isVideoMode = false
    private var isRecording = false
    private var torchEnabled = false
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var zoomRatio = 1f
    private var minZoom = 1f
    private var maxZoom = 1f
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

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
        } else {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        }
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
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x99000000.toInt(), 0x00000000)
            )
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
        val settings = label("⋮", 27f)
        settings.setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("Camera settings")
                .setItems(arrayOf("Photo quality: Maximum", "Save location: Pictures/SamsungCamera", "About Samsung Camera")) { _, index ->
                    val msg = when (index) {
                        0 -> "CameraX maximum-quality photo capture"
                        1 -> "Photos and videos save to Pictures/SamsungCamera"
                        else -> "Samsung Camera • CameraX"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }.show()
        }
        top.addView(settings, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(top, FrameLayout.LayoutParams(-1, dp(72), Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(18), dp(8), dp(22))
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(Color.BLACK, 0xEE000000.toInt(), 0x00000000)
            )
        }
        val zoomRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = pill(0x77000000)
            setPadding(dp(8), dp(5), dp(8), dp(5))
        }
        listOf(1f, 2f, 5f).forEach { factor ->
            val button = label(if (factor == 1f) "1×" else "${factor.toInt()}×", 14f)
            button.setPadding(dp(16), dp(10), dp(16), dp(10))
            button.setOnClickListener { setZoom(factor) }
            zoomRow.addView(button)
        }
        zoomLabel = label("1.0×", 12f, 0xFFFFD54F.toInt())
        zoomLabel.setPadding(dp(12), dp(8), dp(12), dp(8))
        zoomRow.addView(zoomLabel)
        bottom.addView(zoomRow, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(18) })

        val modes = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(16))
        }
        modePhoto = label("PHOTO", 13f, 0xFFFFD54F.toInt())
        modeVideo = label("VIDEO", 13f, 0xFFDDDDDD.toInt())
        listOf(modePhoto, modeVideo).forEach {
            it.setPadding(dp(22), dp(8), dp(22), dp(8))
            modes.addView(it)
        }
        modePhoto.setOnClickListener { setMode(false) }
        modeVideo.setOnClickListener { setMode(true) }
        bottom.addView(modes)

        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(18), 0)
        }
        val gallery = label("▧", 25f)
        gallery.background = pill(0xFF262626.toInt(), 0xFF777777.toInt())
        gallery.setOnClickListener {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
            try { startActivity(intent) } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "No gallery app found", Toast.LENGTH_SHORT).show()
            }
        }
        controls.addView(gallery, LinearLayout.LayoutParams(dp(52), dp(52)))
        controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        captureButton = label("●", 43f)
        captureButton.setTextColor(Color.WHITE)
        captureButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(dp(4), Color.WHITE)
        }
        captureButton.setPadding(dp(7), dp(7), dp(7), dp(7))
        captureButton.setOnClickListener { if (isVideoMode) toggleRecording() else takePhoto() }
        controls.addView(captureButton, LinearLayout.LayoutParams(dp(78), dp(78)))

        controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val flip = label("↻", 27f)
        flip.background = pill(0xFF262626.toInt())
        flip.setOnClickListener { switchCamera() }
        controls.addView(flip, LinearLayout.LayoutParams(dp(52), dp(52)))
        bottom.addView(controls)
        bottom.addView(label("Samsung Camera", 11f, 0xFF999999.toInt()).apply {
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
                    if (!detector.isInProgress && moved < dp(18) && event.y < preview.height - dp(210)) {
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
    }

    private fun setMode(video: Boolean) {
        if (isRecording) return
        isVideoMode = video
        modePhoto.setTextColor(if (video) 0xFFDDDDDD.toInt() else 0xFFFFD54F.toInt())
        modeVideo.setTextColor(if (video) 0xFFFFD54F.toInt() else 0xFFDDDDDD.toInt())
        captureButton.text = if (video) "●" else "●"
        captureButton.setTextColor(if (video) 0xFFFF5252.toInt() else Color.WHITE)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                provider = future.get()
                val previewUseCase = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setFlashMode(if (torchEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                    .build()
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.HD, androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                    .build()
                videoCapture = VideoCapture.withOutput(recorder)
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.Builder().requireLensFacing(lensFacing).build(),
                    previewUseCase, imageCapture, videoCapture
                )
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
    }

    private fun focusAt(x: Float, y: Float) {
        val point: MeteringPoint = preview.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        camera?.cameraControl?.startFocusAndMetering(action)
    }

    private fun takePhoto() {
        if (!::imageCapture.isInitialized || isRecording) return
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "SC_$stamp.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SamsungCamera")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
        imageCapture.takePicture(options, executor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                runOnUiThread { Toast.makeText(this@MainActivity, "Photo saved to Pictures/SamsungCamera", Toast.LENGTH_SHORT).show() }
            }
            override fun onError(error: ImageCaptureException) {
                runOnUiThread { Toast.makeText(this@MainActivity, error.localizedMessage ?: "Photo capture failed", Toast.LENGTH_LONG).show() }
            }
        })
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
        var pending = videoCapture.output.prepareRecording(this, output).withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            if (event is VideoRecordEvent.Start) {
                isRecording = true
                runOnUiThread { captureButton.text = "■"; captureButton.setTextColor(0xFFFF5252.toInt()) }
            } else if (event is VideoRecordEvent.Finalize) {
                isRecording = false
                recording = null
                runOnUiThread {
                    captureButton.text = "●"
                    captureButton.setTextColor(0xFFFF5252.toInt())
                    if (!event.hasError()) Toast.makeText(this, "Video saved to Pictures/SamsungCamera", Toast.LENGTH_LONG).show()
                    else Toast.makeText(this, "Video recording failed: ${event.error}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun switchCamera() {
        if (isRecording) return
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        zoomRatio = 1f
        torchEnabled = false
        startCamera()
    }

    override fun onDestroy() {
        recording?.stop()
        executor.shutdown()
        super.onDestroy()
    }
}
