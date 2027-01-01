package com.camera.oreo

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.Camera
import android.media.MediaRecorder
import android.media.MediaScannerConnection
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.Chronometer
import android.widget.ImageButton
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

@Suppress("DEPRECATION")
class MainActivity : AppCompatActivity(), SurfaceHolder.Callback {

    private lateinit var surfaceView: SurfaceView
    private lateinit var timer: Chronometer
    private lateinit var surfaceHolder: SurfaceHolder

    private var camera: Camera? = null
    private var mediaRecorder: MediaRecorder? = null

    private var currentCameraId = Camera.CameraInfo.CAMERA_FACING_BACK
    private var isVideoMode = false
    private var isFlashOn = false
    private var selectedWidth = 1920
    private var selectedHeight = 1080
    private var isRecording = false
    private var currentZoom = 0

    private var currentVideoFile: File? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (it.values.all { granted -> granted }) {
                startCamera()
            } else {
                Toast.makeText(this, "Permissions denied", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        hideSystemUI()

        surfaceView = findViewById(R.id.surfaceView)
        timer = findViewById(R.id.txtTimer)
        surfaceHolder = surfaceView.holder
        surfaceHolder.addCallback(this)

        if (!hasPermissions()) {
            permissionLauncher.launch(REQUIRED_PERMISSIONS)
        }

        surfaceView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                handleTapToFocus(event.x, event.y)
            }
            true
        }

        findViewById<ImageButton>(R.id.btnCapture).setOnClickListener {
            if (isVideoMode) {
                if (isRecording) stopRecording() else startRecording()
            } else {
                takePhoto()
            }
        }

        findViewById<ImageButton>(R.id.btnSwitchCamera).setOnClickListener { switchCamera() }
        findViewById<ImageButton>(R.id.btnFlash).setOnClickListener { toggleFlash() }

        findViewById<ImageButton>(R.id.btnZoomIn).setOnClickListener { handleZoom(true) }
        findViewById<ImageButton>(R.id.btnZoomOut).setOnClickListener { handleZoom(false) }

        findViewById<ImageButton>(R.id.btn_quality_settings).setOnClickListener {
            showQualityMenu()
        }

        findViewById<ImageButton>(R.id.btnPhotoMode).setOnClickListener {
            if (isVideoMode) { isVideoMode = false; updateModeUI() }
        }

        findViewById<ImageButton>(R.id.btnVideo).setOnClickListener {
            if (!isVideoMode) { isVideoMode = true; updateModeUI() }
        }

        updateModeUI()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemUI()
        }
    }

    private fun hideSystemUI() {
        window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                )
    }

    private fun hasPermissions() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun getCameraRotation(): Int {
        val info = Camera.CameraInfo()
        Camera.getCameraInfo(currentCameraId, info)
        val rotation = windowManager.defaultDisplay.rotation
        var degrees = 0
        when (rotation) {
            Surface.ROTATION_0 -> degrees = 0
            Surface.ROTATION_90 -> degrees = 90
            Surface.ROTATION_180 -> degrees = 180
            Surface.ROTATION_270 -> degrees = 270
        }
        return if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            (360 - (info.orientation + degrees) % 360) % 360
        } else {
            (info.orientation - degrees + 360) % 360
        }
    }

    private fun getOptimalSize(sizes: List<Camera.Size>?, targetWidth: Int, targetHeight: Int): Camera.Size {
        val fallbackSize = sizes?.get(0) ?: camera!!.Size(targetWidth, targetHeight)
        if (sizes == null) return fallbackSize

        val targetRatio = targetWidth.toDouble() / targetHeight
        var optimalSize: Camera.Size? = null
        var minDiff = Double.MAX_VALUE

        for (size in sizes) {
            val ratio = size.width.toDouble() / size.height
            if (Math.abs(ratio - targetRatio) < 0.05) {
                if (Math.abs(size.height - targetHeight) < minDiff) {
                    optimalSize = size
                    minDiff = Math.abs(size.height - targetHeight).toDouble()
                }
            }
        }

        if (optimalSize == null) {
            minDiff = Double.MAX_VALUE
            for (size in sizes) {
                if (Math.abs(size.height - targetHeight) < minDiff) {
                    optimalSize = size
                    minDiff = Math.abs(size.height - targetHeight).toDouble()
                }
            }
        }
        return optimalSize ?: fallbackSize
    }

    private fun startCamera() {
        try {
            camera = Camera.open(currentCameraId)
            camera?.setDisplayOrientation(getCameraRotation())

            val params = camera?.parameters
            if (params?.isZoomSupported == true) {
                currentZoom = params.zoom
            } else {
                currentZoom = 0
            }

            val supportedPreviewSizes = params?.supportedPreviewSizes
            val supportedPictureSizes = params?.supportedPictureSizes

            val picSize = getOptimalSize(supportedPictureSizes, selectedWidth, selectedHeight)
            val previewSize = getOptimalSize(supportedPreviewSizes, selectedWidth, selectedHeight)
            params?.setPictureSize(picSize.width, picSize.height)
            params?.setPreviewSize(previewSize.width, previewSize.height)
            params?.jpegQuality = 90

            val supportedFocusModes = params?.supportedFocusModes
            if (supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) == true) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            } else if (supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_AUTO) == true) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
            }

            camera?.parameters = params
            camera?.setPreviewDisplay(surfaceHolder)
            camera?.startPreview()
            updateFlashIcon()
        } catch (e: Exception) {
            Log.e("Camera1", "Start failed", e)
        }
    }

    private fun stopCamera() {
        camera?.stopPreview()
        camera?.release()
        camera = null
    }

    override fun surfaceCreated(holder: SurfaceHolder) { if (hasPermissions()) startCamera() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { stopCamera() }

    private fun handleTapToFocus(x: Float, y: Float) {
        val cam = camera ?: return
        try {
            cam.cancelAutoFocus()
            val params = cam.parameters
            if (params.maxNumFocusAreas > 0) {
                val mappedX = (x / surfaceView.width * 2000 - 1000).toInt()
                val mappedY = (y / surfaceView.height * 2000 - 1000).toInt()
                val left = (mappedX - 100).coerceIn(-1000, 1000)
                val top = (mappedY - 100).coerceIn(-1000, 1000)
                val right = (left + 200).coerceIn(-1000, 1000)
                val bottom = (top + 200).coerceIn(-1000, 1000)

                params.focusAreas = listOf(Camera.Area(Rect(left, top, right, bottom), 1000))
                params.focusMode = Camera.Parameters.FOCUS_MODE_AUTO
                cam.parameters = params
                cam.autoFocus { _, _ -> }
            }
        } catch (e: Exception) {
            Log.e("Camera1", "Tap to focus failed", e)
        }
    }

    private fun takePhoto() {
        // Save photo directly to /sdcard/Download
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val file = File(downloadDir, "${timeStamp()}.jpg")

        val params = camera?.parameters
        params?.setRotation(getCameraRotation())
        camera?.parameters = params

        camera?.takePicture(null, null) { data, _ ->
            try {
                FileOutputStream(file).use { it.write(data) }
                MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf("image/jpeg")) { _, _ -> }
                camera?.startPreview()
                Toast.makeText(this, "Photo Saved", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Log.e("Camera1", "Photo capture failed", e)
            }
        }
    }

    private fun startRecording() {
        mediaRecorder = MediaRecorder()

        try {
            val params = camera?.parameters
            val supportedVideoSizes = params?.supportedVideoSizes ?: params?.supportedPreviewSizes
            val videoSize = getOptimalSize(supportedVideoSizes, selectedWidth, selectedHeight)

            camera?.unlock()

            mediaRecorder?.apply {
                setCamera(camera)
                setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
                setVideoSource(MediaRecorder.VideoSource.CAMERA)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)

                val rotation = getCameraRotation()
                setOrientationHint(rotation)

                setVideoSize(videoSize.width, videoSize.height)

                val bitRate = when {
                    videoSize.height >= 1080 -> 5000000
                    videoSize.height >= 720  -> 2500000
                    videoSize.height >= 480  -> 1000000
                    videoSize.height >= 240  -> 500000
                    else                     -> 150000
                }
                setVideoEncodingBitRate(bitRate)

                // Save directly to the public Download folder
                val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                currentVideoFile = File(downloadDir, "${timeStamp()}.mp4")
                setOutputFile(currentVideoFile!!.absolutePath)

                prepare()
                start()
            }
            isRecording = true

            val captureBtn = findViewById<ImageButton>(R.id.btnCapture)
            captureBtn.setImageResource(R.drawable.ic_stop)
            captureBtn.setColorFilter(ContextCompat.getColor(this, R.color.recording_orange))

            timer.base = SystemClock.elapsedRealtime()
            timer.start()
            timer.visibility = View.VISIBLE

        } catch (e: Exception) {
            Log.e("Camera1", "Video recording failed to start", e)
            camera?.lock()
            Toast.makeText(this, "Failed to record: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopRecording() {
        try {
            mediaRecorder?.stop()
            mediaRecorder?.release()
            mediaRecorder = null
            camera?.lock()
            isRecording = false
            timer.stop()
            timer.visibility = View.GONE

            // Scan so the file shows up in your file explorer immediately
            currentVideoFile?.let { file ->
                MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf("video/mp4")) { path, uri ->
                    Log.i("Camera1", "Scanned $path: -> uri=$uri")
                }
                currentVideoFile = null
            }

            Toast.makeText(this, "Video Saved", Toast.LENGTH_SHORT).show()
            updateModeUI()
        } catch (e: Exception) {
            Log.e("Camera1", "Failed to stop recording cleanly", e)
        }
    }

    private fun switchCamera() { stopCamera(); currentCameraId = 1 - currentCameraId; startCamera() }

    private fun handleZoom(isZoomIn: Boolean) {
        val cam = camera ?: return
        try {
            val params = cam.parameters
            if (params.isZoomSupported) {
                val maxZoom = params.maxZoom
                // Ensure currentZoom is in sync with the actual camera state
                currentZoom = params.zoom

                val zoomStep = (maxZoom / 10).coerceAtLeast(1) // 10 steps for full zoom
                if (isZoomIn) {
                    currentZoom = (currentZoom + zoomStep).coerceAtMost(maxZoom)
                } else {
                    currentZoom = (currentZoom - zoomStep).coerceAtLeast(0)
                }
                params.zoom = currentZoom
                cam.parameters = params
                Log.d("Camera1", "Zoom set to: $currentZoom / $maxZoom")
            } else {
                Toast.makeText(this, "Zoom not supported", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("Camera1", "Zoom failed", e)
            Toast.makeText(this, "Zoom failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleFlash() {
        if (currentCameraId == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            Toast.makeText(this, "Flash not available on front camera", Toast.LENGTH_SHORT).show()
            return
        }
        isFlashOn = !isFlashOn
        val p = camera?.parameters
        p?.flashMode = if (isFlashOn) Camera.Parameters.FLASH_MODE_TORCH else Camera.Parameters.FLASH_MODE_OFF
        camera?.parameters = p
        updateFlashIcon()
    }

    private fun updateFlashIcon() {
        findViewById<ImageButton>(R.id.btnFlash).setImageResource(if (isFlashOn) R.drawable.flash_on else R.drawable.flash_off)
    }

    private fun showQualityMenu() {
        val items = arrayOf("1080p (FHD)", "720p (HD)", "480p (SD)", "240p (Low)", "144p (Very Low)")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Select Quality")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> { selectedWidth = 1920; selectedHeight = 1080 }
                    1 -> { selectedWidth = 1280; selectedHeight = 720 }
                    2 -> { selectedWidth = 720; selectedHeight = 480 }
                    3 -> { selectedWidth = 320; selectedHeight = 240 }
                    4 -> { selectedWidth = 176; selectedHeight = 144 }
                }
                Toast.makeText(this, "Selected: ${items[which]}", Toast.LENGTH_SHORT).show()
                stopCamera()
                startCamera()
            }
            .show()
    }

    private fun updateModeUI() {
        val photoBtn = findViewById<ImageButton>(R.id.btnPhotoMode)
        val videoBtn = findViewById<ImageButton>(R.id.btnVideo)
        val captureBtn = findViewById<ImageButton>(R.id.btnCapture)

        val activeColor = ContextCompat.getColor(this, R.color.primary_green)
        val inactiveColor = ContextCompat.getColor(this, R.color.inactive_button)

        if (isVideoMode) {
            videoBtn.setColorFilter(activeColor)
            photoBtn.setColorFilter(inactiveColor)
            captureBtn.setImageResource(R.drawable.ic_video)
        } else {
            photoBtn.setColorFilter(activeColor)
            videoBtn.setColorFilter(inactiveColor)
            captureBtn.setImageResource(R.drawable.ic_camera)
        }

        if (!isRecording) {
            captureBtn.setColorFilter(activeColor)
        }
    }

    private fun timeStamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    companion object {
        private val REQUIRED_PERMISSIONS = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}