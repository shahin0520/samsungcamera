package com.samsungcamera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var zoomText: TextView
    private lateinit var capture: ImageCapture
    private var camera: Camera? = null
    private var zoom = 1f
    private lateinit var executor: ExecutorService
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) startCamera() else Toast.makeText(this, "Camera permission required", Toast.LENGTH_LONG).show() }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); executor = Executors.newSingleThreadExecutor(); buildUi(); if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera() else permission.launch(Manifest.permission.CAMERA) }
    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xff080808.toInt()) }
        previewView = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        root.addView(previewView, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(24, 16, 24, 24) }
        zoomText = TextView(this).apply { text = "1.0×"; textSize = 18f; setTextColor(-1); gravity = Gravity.CENTER }
        controls.addView(zoomText, LinearLayout.LayoutParams(-1, -2))
        val slider = SeekBar(this).apply { max = 40; progress = 0; setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { setZoom(1f + p / 10f) }; override fun onStartTrackingTouch(s: SeekBar?) {}; override fun onStopTrackingTouch(s: SeekBar?) {} }) }
        controls.addView(slider, LinearLayout.LayoutParams(-1, -2))
        val button = Button(this).apply { text = "●  TAKE PHOTO"; textSize = 16f; setOnClickListener { takePhoto() } }
        controls.addView(button, LinearLayout.LayoutParams(-1, -2)); root.addView(controls); setContentView(root)
        val detector = ScaleGestureDetector(this, object: ScaleGestureDetector.SimpleOnScaleGestureListener() { override fun onScale(d: ScaleGestureDetector): Boolean { setZoom((zoom * d.scaleFactor).coerceIn(1f, 5f)); slider.progress = ((zoom - 1f) * 10).toInt(); return true } })
        previewView.setOnTouchListener { _, event -> detector.onTouchEvent(event); true }
    }
    private fun setZoom(value: Float) { zoom = value.coerceIn(1f, 5f); camera?.cameraControl?.setZoomRatio(zoom); zoomText.text = String.format(Locale.US, "%.1f×", zoom) }
    private fun startCamera() { val providerFuture = ProcessCameraProvider.getInstance(this); providerFuture.addListener({ val provider = providerFuture.get(); val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }; capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build(); val selector = CameraSelector.DEFAULT_BACK_CAMERA; try { provider.unbindAll(); camera = provider.bindToLifecycle(this, selector, preview, capture); setZoom(zoom) } catch (e: Exception) { Toast.makeText(this, "Camera start failed: ${e.message}", Toast.LENGTH_LONG).show() } }, ContextCompat.getMainExecutor(this)) }
    private fun takePhoto() { val name = "SC_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())}.jpg"; val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SamsungCamera") }; val options = ImageCapture.OutputFileOptions.Builder(contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build(); capture.takePicture(options, executor, object: ImageCapture.OnImageSavedCallback { override fun onImageSaved(result: ImageCapture.OutputFileResults) { runOnUiThread { Toast.makeText(this@MainActivity, "Photo saved", Toast.LENGTH_SHORT).show() } }; override fun onError(error: ImageCaptureException) { runOnUiThread { Toast.makeText(this@MainActivity, error.message ?: "Capture failed", Toast.LENGTH_LONG).show() } } }) }
    override fun onDestroy() { super.onDestroy(); if (::executor.isInitialized) executor.shutdown() }
}
