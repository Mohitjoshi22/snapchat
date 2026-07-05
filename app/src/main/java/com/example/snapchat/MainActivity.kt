package com.example.snapchat

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.*
import android.opengl.*
import android.os.Bundle
import android.os.CountDownTimer
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.snapchat.databinding.ActivityMainBinding
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MainActivity : AppCompatActivity() {

    lateinit var binding: ActivityMainBinding
    private lateinit var cameraExecutor: ExecutorService
    private var imageCapture: ImageCapture? = null
    private var camera: Camera? = null
    private var cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
    private var flashMode = ImageCapture.FLASH_MODE_OFF

    private var currentZoomRatio = 1.0f
    private lateinit var scaleGestureDetector: ScaleGestureDetector
    private var lastTapTime = 0L
    private val DOUBLE_TAP_DELAY = 300L

    private lateinit var glRenderer: EnhancedCameraGLRenderer
    private lateinit var filterAdapter: FilterAdapter
    private var currentFilter = FilterType.NONE

    private var isRecording = false
    private var initialY = 0f
    private var holdRunnable: Runnable? = null
    private var recordingTimer: CountDownTimer? = null
    private val MAX_RECORDING_TIME = 60000L
    private val ZOOM_SENSITIVITY = 0.005f

    companion object {
        private const val TAG = "MainActivity"
        private const val REQUEST_CODE_PERMISSIONS = 10
        private val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cameraExecutor = Executors.newSingleThreadExecutor()
        scaleGestureDetector = ScaleGestureDetector(this, PinchToZoomListener())

        setupGLSurfaceView()
        setupButtons()
        setupFilterRecyclerView()
        setupTouchGestures()

        if (allPermissionsGranted()) {
            // Will be called from GL surface ready callback
        } else {
            showPermissionDialog()
        }
    }

    private fun setupGLSurfaceView() {
        glRenderer = EnhancedCameraGLRenderer(this)

        glRenderer.onSurfaceReadyCallback = {
            if (allPermissionsGranted()) {
                startCamera()
            }
        }

        binding.glSurfaceView.setEGLContextClientVersion(2)
        binding.glSurfaceView.setRenderer(glRenderer)
        binding.glSurfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun showPermissionDialog() {
        AlertDialog.Builder(this)
            .setTitle("Camera Permission Required")
            .setMessage("This app needs camera and audio permissions.")
            .setPositiveButton("Allow") { _, _ ->
                ActivityCompat.requestPermissions(
                    this,
                    REQUIRED_PERMISSIONS,
                    REQUEST_CODE_PERMISSIONS
                )
            }
            .setNegativeButton("Deny") { _, _ ->
                Toast.makeText(this, "Camera permission is required", Toast.LENGTH_LONG).show()
                finish()
            }
            .setCancelable(false)
            .show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) {
                startCamera()
            } else {
                Toast.makeText(this, "Permissions not granted", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder()
                .setTargetResolution(Size(1920, 1080))
                .build()

            preview.setSurfaceProvider { request ->
                val resolution = request.resolution
                glRenderer.setResolution(resolution.width, resolution.height)

                val surface = glRenderer.getSurface()
                if (surface != null) {
                    request.provideSurface(surface, cameraExecutor) { }
                }
            }

            imageCapture = ImageCapture.Builder()
                .setFlashMode(flashMode)
                .setTargetResolution(Size(1920, 1080))
                .build()

            try {
                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(
                    this, cameraSelector, preview, imageCapture
                )
                currentZoomRatio = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1.0f
                glRenderer.setCameraFacing(cameraSelector == CameraSelector.DEFAULT_FRONT_CAMERA)

            } catch (exc: Exception) {
                Log.e(TAG, "Camera bind failed", exc)
                Toast.makeText(this, "Camera failed: ${exc.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setupFilterRecyclerView() {
        val filters = listOf(
            FilterItem(FilterType.NONE, "None"),
            FilterItem(FilterType.GRAYSCALE, "B&W"),
            FilterItem(FilterType.SEPIA, "Sepia"),
            FilterItem(FilterType.BRIGHTNESS_HIGH, "Bright"),
            FilterItem(FilterType.BRIGHTNESS_LOW, "Dark"),
            FilterItem(FilterType.CONTRAST_HIGH, "Contrast"),
            FilterItem(FilterType.SATURATION_HIGH, "Vivid"),
            FilterItem(FilterType.SATURATION_LOW, "Muted"),
            FilterItem(FilterType.WARM, "Warm"),
            FilterItem(FilterType.COOL, "Cool"),
            FilterItem(FilterType.VINTAGE, "Vintage")
        )

        filterAdapter = FilterAdapter(filters) { filterType ->
            currentFilter = filterType
            glRenderer.setFilter(filterType)
            Toast.makeText(this, "Filter: ${filterType.name}", Toast.LENGTH_SHORT).show()
        }

        binding.filterRecyclerView.apply {
            layoutManager =
                LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = filterAdapter
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupButtons() {
        binding.btnCapture.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isRecording = false
                    initialY = event.rawY

                    holdRunnable = Runnable {
                        isRecording = true
                        view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        view.setBackgroundResource(R.drawable.capture_inner_circle_recording)
                        Toast.makeText(this, "🔴 Recording with filter...", Toast.LENGTH_SHORT).show()
                        startVideoRecording()
                    }

                    view.postDelayed(holdRunnable!!, 500)
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (isRecording) {
                        val deltaY = initialY - event.rawY
                        val zoomChange = deltaY * ZOOM_SENSITIVITY

                        val newZoom = (currentZoomRatio + zoomChange).coerceIn(
                            camera?.cameraInfo?.zoomState?.value?.minZoomRatio ?: 1.0f,
                            camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 10.0f
                        )
                        setZoomRatio(newZoom)
                        initialY = event.rawY
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    holdRunnable?.let { view.removeCallbacks(it) }

                    if (isRecording) {
                        stopVideoRecording()
                        view.setBackgroundResource(R.drawable.capture_inner_circle)
                    } else {
                        takePhoto()
                    }

                    isRecording = false
                    true
                }

                else -> false
            }
        }

        binding.btnFlash.setOnClickListener { toggleFlash() }
        binding.btnFlip.setOnClickListener { flipCamera() }
        binding.btnClose.setOnClickListener { finish() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchGestures() {
        binding.glSurfaceView.setOnTouchListener { _, event ->
            scaleGestureDetector.onTouchEvent(event)

            if (event.action == MotionEvent.ACTION_DOWN) {
                val currentTime = System.currentTimeMillis()
                if (currentTime - lastTapTime < DOUBLE_TAP_DELAY) {
                    flipCamera()
                    Toast.makeText(this, "🔄 Camera Flipped", Toast.LENGTH_SHORT).show()
                }
                lastTapTime = currentTime
            }
            true
        }
    }

    private inner class PinchToZoomListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val scale = detector.scaleFactor
            val newZoom = currentZoomRatio * scale
            val minZoom = camera?.cameraInfo?.zoomState?.value?.minZoomRatio ?: 1.0f
            val maxZoom = camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 10.0f
            val clampedZoom = newZoom.coerceIn(minZoom, maxZoom)
            setZoomRatio(clampedZoom)
            return true
        }
    }

    private fun setZoomRatio(ratio: Float) {
        camera?.cameraControl?.setZoomRatio(ratio)
        currentZoomRatio = ratio
    }

    private fun takePhoto() {
        val imageCapture = imageCapture ?: return

        imageCapture.takePicture(
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onError(exc: ImageCaptureException) {
                    Toast.makeText(baseContext, "Photo failed: ${exc.message}", Toast.LENGTH_SHORT).show()
                }

                override fun onCaptureSuccess(imageProxy: ImageProxy) {
                    val bitmap = imageProxy.toBitmap()

                    val filteredBitmap = if (currentFilter != FilterType.NONE) {
                        ImageFilterProcessor.applyFilter(bitmap, currentFilter)
                    } else {
                        bitmap
                    }

                    cameraExecutor.execute {
                        try {
                            val photoName = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US)
                                .format(System.currentTimeMillis()) + ".jpg"

                            val contentValues = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, photoName)
                                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/Snapchat")
                            }

                            val uri = contentResolver.insert(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                contentValues
                            )

                            uri?.let { outputUri ->
                                contentResolver.openOutputStream(outputUri)?.use { outputStream ->
                                    filteredBitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)

                                    runOnUiThread {
                                        Toast.makeText(baseContext, "📸 Photo saved!", Toast.LENGTH_SHORT).show()
                                        openMediaPreview(outputUri.toString(), false)
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error saving photo", e)
                            runOnUiThread {
                                Toast.makeText(baseContext, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            imageProxy.close()
                            filteredBitmap.recycle()
                            if (bitmap != filteredBitmap) {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        )
    }

    private fun startVideoRecording() {
        val videoName = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US)
            .format(System.currentTimeMillis()) + ".mp4"

        val outputFile = File(getExternalFilesDir(null), videoName)

        // Use 1080x1920 for proper aspect ratio (portrait mode)
        glRenderer.startVideoRecording(outputFile, 1080, 1920) { success, savedFile ->
            runOnUiThread {
                if (success && savedFile != null) {
                    saveVideoToGallery(savedFile)
                } else {
                    Toast.makeText(this, "Recording failed", Toast.LENGTH_SHORT).show()
                }
            }
        }

        startRecordingTimer()
    }

    private fun saveVideoToGallery(file: File) {
        try {
            val contentValues = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "DCIM/Snapchat")
            }

            val uri = contentResolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                contentValues
            )

            uri?.let { outputUri ->
                contentResolver.openOutputStream(outputUri)?.use { outputStream ->
                    file.inputStream().use { inputStream ->
                        inputStream.copyTo(outputStream)
                    }
                }

                file.delete()

                runOnUiThread {
                    Toast.makeText(this, "🎬 Video saved!", Toast.LENGTH_SHORT).show()
                    openMediaPreview(outputUri.toString(), true)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error saving video", e)
            Toast.makeText(this, "Error saving video", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopVideoRecording() {
        glRenderer.stopVideoRecording()
        cancelRecordingTimer()
        binding.btnCapture.setBackgroundResource(R.drawable.capture_inner_circle)
    }

    private fun startRecordingTimer() {
        recordingTimer = object : CountDownTimer(MAX_RECORDING_TIME, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val secondsRemaining = millisUntilFinished / 1000
                runOnUiThread {
                    binding.btnCapture.alpha = 0.8f + (0.2f * (secondsRemaining % 2))
                }
            }

            override fun onFinish() {
                isRecording = false
                stopVideoRecording()
                runOnUiThread {
                    binding.btnCapture.alpha = 1.0f
                    Toast.makeText(this@MainActivity, "⏱️ Max time reached", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun cancelRecordingTimer() {
        recordingTimer?.cancel()
        recordingTimer = null
    }

    private fun toggleFlash() {
        flashMode = when (flashMode) {
            ImageCapture.FLASH_MODE_OFF -> {
                Toast.makeText(this, "⚡ Flash On", Toast.LENGTH_SHORT).show()
                ImageCapture.FLASH_MODE_ON
            }
            ImageCapture.FLASH_MODE_ON -> {
                Toast.makeText(this, "⚡ Flash Auto", Toast.LENGTH_SHORT).show()
                ImageCapture.FLASH_MODE_AUTO
            }
            else -> {
                Toast.makeText(this, "⚡ Flash Off", Toast.LENGTH_SHORT).show()
                ImageCapture.FLASH_MODE_OFF
            }
        }
        imageCapture?.flashMode = flashMode
    }

    private fun flipCamera() {
        cameraSelector = if (cameraSelector == CameraSelector.DEFAULT_BACK_CAMERA) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        startCamera()
    }

    private fun openMediaPreview(uriString: String?, isVideo: Boolean) {
        val intent = Intent(this, MediaPreviewActivity::class.java)
        intent.putExtra("mediaPath", uriString)
        intent.putExtra("isVideo", isVideo)
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        glRenderer.release()
        cancelRecordingTimer()
    }
}

fun ImageProxy.toBitmap(): Bitmap {
    val buffer = planes[0].buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}
