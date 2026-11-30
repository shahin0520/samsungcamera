package com.samsungcamera
import android.app.AlertDialog
import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
 private lateinit var preview: PreviewView
 private lateinit var zoomText: TextView
 private lateinit var imageCapture: ImageCapture
 private var camera: Camera? = null
 private var zoom = 1f
 private var facing = CameraSelector.LENS_FACING_BACK
 private var torch = false
 private val executor = Executors.newSingleThreadExecutor()
 private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if(it) startCamera() else Toast.makeText(this,"Camera permission required",Toast.LENGTH_LONG).show() }
 override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); window.statusBarColor=Color.BLACK; window.navigationBarColor=Color.BLACK; createUi(); if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) startCamera() else permission.launch(Manifest.permission.CAMERA) }
 private fun dp(n:Int)= (n*resources.displayMetrics.density).toInt()
 private fun text(s:String,size:Float,color:Int=Color.WHITE)=TextView(this).apply{text=s;textSize=size;setTextColor(color);gravity=Gravity.CENTER;includeFontPadding=false}
 private fun round(color:Int,stroke:Int=0)=GradientDrawable().apply{shape=GradientDrawable.RECTANGLE;cornerRadius=dp(28).toFloat();setColor(color);if(stroke!=0)setStroke(dp(1),stroke)}
 private fun createUi(){
  val root=LinearLayout(this).apply{orientation=1;setBackgroundColor(Color.BLACK)}
  val top=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(18),dp(4),dp(18),dp(4))}
  val flash=text(if(torch)"⚡" else "ϟ",25f);flash.setOnClickListener{torch=!torch;camera?.cameraControl?.enableTorch(torch&&facing==CameraSelector.LENS_FACING_BACK);flash.text=if(torch)"⚡" else "ϟ"}
  top.addView(flash,LinearLayout.LayoutParams(dp(48),dp(48)));top.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
  val setting=text("⚙",24f);setting.setOnClickListener{AlertDialog.Builder(this).setTitle("Camera settings").setItems(arrayOf("Photo quality: High","Save location","About")){_,i->Toast.makeText(this,if(i==0)"CameraX maximum-quality capture" else if(i==1)"Pictures/SamsungCamera" else "Samsung Camera • CameraX edition",Toast.LENGTH_SHORT).show()}.show()}
  top.addView(setting,LinearLayout.LayoutParams(dp(48),dp(48)));root.addView(top,LinearLayout.LayoutParams(-1,dp(54)))
  val frame=FrameLayout(this);preview=PreviewView(this).apply{scaleType=PreviewView.ScaleType.FILL_CENTER;implementationMode=PreviewView.ImplementationMode.COMPATIBLE};frame.addView(preview,FrameLayout.LayoutParams(-1,-1))
  val zooms=LinearLayout(this).apply{gravity=Gravity.CENTER;setPadding(dp(6),dp(6),dp(6),dp(6));background=round(0x77000000.toInt())}
  zoomText=text("1.0×",13f)
  listOf(0.5f,1f,2f,5f).forEach{z->val s=if(z==0.5f)"0.5×" else z.toInt().toString()+"×";val v=text(s,14f,if(z==1f)Color.BLACK else Color.WHITE);v.setPadding(dp(14),dp(9),dp(14),dp(9));v.background=round(if(z==1f)Color.WHITE else 0x55333333.toInt(),if(z==1f)0 else 0x55FFFFFF.toInt());v.setOnClickListener{setZoom(z)};zooms.addView(v,LinearLayout.LayoutParams(-2,-2).apply{marginStart=dp(3);marginEnd=dp(3)})}
  frame.addView(zooms,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply{bottomMargin=dp(18)})
  val switch=text("↻",26f);switch.background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0x77000000.toInt())};switch.setOnClickListener{facing=if(facing==CameraSelector.LENS_FACING_BACK)CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK;startCamera()}
  frame.addView(switch,FrameLayout.LayoutParams(dp(52),dp(52),Gravity.END or Gravity.CENTER_VERTICAL).apply{marginEnd=dp(15)})
  root.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
  val bottom=LinearLayout(this).apply{orientation=1;setPadding(dp(8),dp(8),dp(8),dp(14));setBackgroundColor(Color.BLACK)}
  val modes=LinearLayout(this).apply{gravity=Gravity.CENTER;setPadding(0,dp(6),0,dp(14))}
  listOf("PORTRAIT","PHOTO","VIDEO").forEach{m->val v=text(m,13f,if(m=="PHOTO")0xFFFFD54F.toInt() else 0xFFCCCCCC.toInt());v.setPadding(dp(15),dp(8),dp(15),dp(8));v.setOnClickListener{if(m!="PHOTO")Toast.makeText(this@MainActivity,""+m+" mode coming in a future update",Toast.LENGTH_SHORT).show()};modes.addView(v)}
  bottom.addView(modes)
  val actions=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(16),0,dp(16),0)}
  val gallery=text("▧",26f);gallery.background=GradientDrawable().apply{shape=GradientDrawable.RECTANGLE;cornerRadius=dp(8).toFloat();setColor(0xFF292929.toInt());setStroke(dp(1),0xFF777777.toInt())};gallery.setOnClickListener{try{startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,"image/*"))}catch(_:Exception){Toast.makeText(this@MainActivity,"Gallery unavailable",Toast.LENGTH_SHORT).show()}}
  actions.addView(gallery,LinearLayout.LayoutParams(dp(50),dp(50)));actions.addView(View(this),LinearLayout.LayoutParams(0,1,1f))
  val shutter=FrameLayout(this).apply{background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(Color.TRANSPARENT);setStroke(dp(4),Color.WHITE)};setPadding(dp(5),dp(5),dp(5),dp(5))}
  val inner=View(this).apply{background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(Color.WHITE)}};shutter.addView(inner,FrameLayout.LayoutParams(-1,-1));shutter.setOnClickListener{takePhoto()};actions.addView(shutter,LinearLayout.LayoutParams(dp(76),dp(76)))
  actions.addView(View(this),LinearLayout.LayoutParams(0,1,1f));val flip=text("↻",26f);flip.background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(0xFF292929.toInt())};flip.setOnClickListener{facing=if(facing==CameraSelector.LENS_FACING_BACK)CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK;startCamera()};actions.addView(flip,LinearLayout.LayoutParams(dp(50),dp(50)))
  bottom.addView(actions);bottom.addView(text("Samsung Camera",11f,0xFF777777.toInt()).apply{setPadding(0,dp(8),0,0)});root.addView(bottom,LinearLayout.LayoutParams(-1,-2));setContentView(root)
  val detector=ScaleGestureDetector(this,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){override fun onScale(d:ScaleGestureDetector):Boolean{setZoom((zoom*d.scaleFactor).coerceIn(0.5f,5f));return true}});preview.setOnTouchListener{_,e->detector.onTouchEvent(e);true}
 }
 private fun setZoom(v:Float){val max=camera?.cameraInfo?.zoomState?.value?.maxZoomRatio?:5f;zoom=v.coerceIn(0.5f,minOf(5f,max));camera?.cameraControl?.setZoomRatio(zoom);zoomText.text=String.format(Locale.US,"%.1f×",zoom)}
 private fun startCamera(){val f=ProcessCameraProvider.getInstance(this);f.addListener({val p=f.get();val pv=Preview.Builder().build().also{it.setSurfaceProvider(preview.surfaceProvider)};imageCapture=ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build();try{p.unbindAll();camera=p.bindToLifecycle(this,CameraSelector.Builder().requireLensFacing(facing).build(),pv,imageCapture);camera?.cameraControl?.enableTorch(torch&&facing==CameraSelector.LENS_FACING_BACK);setZoom(zoom)}catch(e:Exception){Toast.makeText(this,"Camera error: "+e.message,Toast.LENGTH_LONG).show()}},ContextCompat.getMainExecutor(this))}
 private fun takePhoto(){if(!::imageCapture.isInitialized)return;val name="SC_"+SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(System.currentTimeMillis())+".jpg";val values=ContentValues().apply{put(MediaStore.MediaColumns.DISPLAY_NAME,name);put(MediaStore.MediaColumns.MIME_TYPE,"image/jpeg");put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/SamsungCamera")};val opts=ImageCapture.OutputFileOptions.Builder(contentResolver,MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values).build();imageCapture.takePicture(opts,executor,object:ImageCapture.OnImageSavedCallback{override fun onImageSaved(r:ImageCapture.OutputFileResults){runOnUiThread{Toast.makeText(this@MainActivity,"Photo saved",Toast.LENGTH_SHORT).show()}};override fun onError(e:ImageCaptureException){runOnUiThread{Toast.makeText(this@MainActivity,e.message?: "Capture failed",Toast.LENGTH_LONG).show()}}})}
 override fun onDestroy(){super.onDestroy();executor.shutdown()}
}
