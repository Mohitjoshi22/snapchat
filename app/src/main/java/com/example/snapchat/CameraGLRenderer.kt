package com.example.snapchat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10



class EnhancedCameraGLRenderer(private val context: MainActivity) : GLSurfaceView.Renderer {

    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var textureId = -1

    private var program = 0
    private var positionHandle = 0
    private var texCoordHandle = 0
    private var mvpMatrixHandle = 0
    private var textureHandle = 0
    private var texMatrixHandle = 0

    private var brightnessHandle = -1
    private var contrastHandle = -1
    private var saturationHandle = -1

    private val mvpMatrix = FloatArray(16)
    private val texMatrix = FloatArray(16)

    private var currentFilter = FilterType.NONE
    private var isTextureReady = false

    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var cameraWidth = 0
    private var cameraHeight = 0

    var onSurfaceReadyCallback: (() -> Unit)? = null

    // Video recording components
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var mediaMuxer: MediaMuxer? = null
    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var eglSurface: EGLSurface? = null
    private var encoderSurface: Surface? = null

    private var isRecordingVideo = false
    private var recordingStartTime = 0L
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private var recordingFile: File? = null
    private var recordingCallback: ((Boolean, File?) -> Unit)? = null

    private var recordingWidth = 1080
    private var recordingHeight = 1920

    // Audio recording
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    private var isRecordingAudio = false

    private var vertexCoords = floatArrayOf(
        -1.0f, -1.0f,
        1.0f, -1.0f,
        -1.0f, 1.0f,
        1.0f, 1.0f
    )

    private val textureCoordsBack = floatArrayOf(
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    )

    private val textureCoordsFront = floatArrayOf(
        1.0f, 0.0f,
        0.0f, 0.0f,
        1.0f, 1.0f,
        0.0f, 1.0f
    )

    private var activeTexCoords = textureCoordsBack

    private lateinit var vertexBuffer: FloatBuffer
    private lateinit var texCoordBuffer: FloatBuffer

    init {
        Matrix.setIdentityM(texMatrix, 0)
        Matrix.setIdentityM(mvpMatrix, 0)
        updateVertexBuffer()
        updateTexCoordBuffer()
    }

    private fun updateVertexBuffer() {
        vertexBuffer = ByteBuffer.allocateDirect(vertexCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertexCoords)
        vertexBuffer.position(0)
    }

    private fun updateTexCoordBuffer() {
        if (!::texCoordBuffer.isInitialized) {
            texCoordBuffer = ByteBuffer.allocateDirect(activeTexCoords.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(activeTexCoords)
        } else {
            texCoordBuffer.clear()
            texCoordBuffer.put(activeTexCoords)
        }
        texCoordBuffer.position(0)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)

        if (textureId != -1) {
            val textures = intArrayOf(textureId)
            GLES20.glDeleteTextures(1, textures, 0)
        }

        textureId = createOESTexture()

        surfaceTexture?.release()
        surfaceTexture = SurfaceTexture(textureId).apply {
            setOnFrameAvailableListener {
                isTextureReady = true
                context.binding.glSurfaceView.requestRender()
            }
        }

        surface?.release()
        surface = Surface(surfaceTexture)

        recompileShader()

        context.runOnUiThread {
            onSurfaceReadyCallback?.invoke()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        surfaceWidth = width
        surfaceHeight = height
        updateProjectionMatrix()
    }

    private fun updateProjectionMatrix() {
        if (surfaceWidth == 0 || surfaceHeight == 0 || cameraWidth == 0 || cameraHeight == 0) {
            Matrix.setIdentityM(mvpMatrix, 0)
            return
        }

        val screenAspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
        val cameraAspect = cameraHeight.toFloat() / cameraWidth.toFloat()

        val scaleX: Float
        val scaleY: Float

        if (screenAspect > cameraAspect) {
            scaleX = cameraAspect / screenAspect
            scaleY = 1.0f
        } else {
            scaleX = 1.0f
            scaleY = screenAspect / cameraAspect
        }

        vertexCoords = floatArrayOf(
            -scaleX, -scaleY,
            scaleX, -scaleY,
            -scaleX, scaleY,
            scaleX, scaleY
        )

        updateVertexBuffer()
        Matrix.setIdentityM(mvpMatrix, 0)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        if (!isTextureReady || surfaceTexture == null) {
            return
        }

        try {
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(texMatrix)
        } catch (e: Exception) {
            Log.e("EnhancedRenderer", "Error updating texture: ${e.message}")
            return
        }

        // Render to preview
        renderFrame()

        // Render to encoder if recording
        if (isRecordingVideo && encoderSurface != null) {
            renderToEncoder()
        }
    }

    private fun renderFrame() {
        GLES20.glUseProgram(program)

        GLES20.glEnableVertexAttribArray(positionHandle)
        vertexBuffer.position(0)
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

        GLES20.glEnableVertexAttribArray(texCoordHandle)
        texCoordBuffer.position(0)
        GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

        GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(texMatrixHandle, 1, false, texMatrix, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(textureHandle, 0)

        setFilterUniforms()

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(texCoordHandle)
    }

    private fun renderToEncoder() {
        if (eglDisplay == null || eglSurface == null || eglContext == null) {
            return
        }

        val currentDisplay = EGL14.eglGetCurrentDisplay()
        val currentDrawSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val currentReadSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val currentContext = EGL14.eglGetCurrentContext()

        try {
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                return
            }

            GLES20.glViewport(0, 0, recordingWidth, recordingHeight)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            GLES20.glUseProgram(program)

            GLES20.glEnableVertexAttribArray(positionHandle)
            vertexBuffer.position(0)
            GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

            GLES20.glEnableVertexAttribArray(texCoordHandle)
            texCoordBuffer.position(0)
            GLES20.glVertexAttribPointer(
                texCoordHandle,
                2,
                GLES20.GL_FLOAT,
                false,
                0,
                texCoordBuffer
            )

            GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(texMatrixHandle, 1, false, texMatrix, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            GLES20.glUniform1i(textureHandle, 0)

            setFilterUniforms()

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glDisableVertexAttribArray(positionHandle)
            GLES20.glDisableVertexAttribArray(texCoordHandle)

            val presentationTimeNs = System.nanoTime() - recordingStartTime
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationTimeNs)

            EGL14.eglSwapBuffers(eglDisplay, eglSurface)

            drainEncoder(videoEncoder, false)

        } catch (e: Exception) {
            Log.e("EnhancedRenderer", "Error rendering to encoder", e)
        } finally {
            EGL14.eglMakeCurrent(
                currentDisplay,
                currentDrawSurface,
                currentReadSurface,
                currentContext
            )
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        }
    }

    private fun drainEncoder(encoder: MediaCodec?, endOfStream: Boolean) {
        if (encoder == null) return

        if (endOfStream) {
            try {
                encoder.signalEndOfInputStream()
            } catch (e: Exception) {
                Log.e("EnhancedRenderer", "Error signaling EOS", e)
                return
            }
        }

        val bufferInfo = MediaCodec.BufferInfo()
        var outputDone = false

        while (!outputDone) {
            val encoderStatus = encoder.dequeueOutputBuffer(bufferInfo, 10000)

            when {
                encoderStatus == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    outputDone = !endOfStream
                }

                encoderStatus == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val newFormat = encoder.outputFormat
                    synchronized(this) {
                        if (encoder == videoEncoder) {
                            videoTrackIndex = mediaMuxer?.addTrack(newFormat) ?: -1
                            Log.d("EnhancedRenderer", "Video track added: $videoTrackIndex")
                        } else if (encoder == audioEncoder) {
                            audioTrackIndex = mediaMuxer?.addTrack(newFormat) ?: -1
                            Log.d("EnhancedRenderer", "Audio track added: $audioTrackIndex")
                        }
                        if (videoTrackIndex != -1 && audioTrackIndex != -1 && !muxerStarted) {
                            mediaMuxer?.start()
                            muxerStarted = true
                            Log.d("EnhancedRenderer", "Muxer started")
                        }
                    }
                }

                encoderStatus >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(encoderStatus)

                    if (encodedData != null) {
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            bufferInfo.size = 0
                        }

                        if (bufferInfo.size != 0) {
                            synchronized(this) {
                                if (muxerStarted) {
                                    encodedData.position(bufferInfo.offset)
                                    encodedData.limit(bufferInfo.offset + bufferInfo.size)

                                    val trackIndex =
                                        if (encoder == videoEncoder) videoTrackIndex else audioTrackIndex
                                    mediaMuxer?.writeSampleData(trackIndex, encodedData, bufferInfo)
                                }
                            }
                        }

                        encoder.releaseOutputBuffer(encoderStatus, false)

                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        }
    }

    private fun createOESTexture(): Int {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textures[0])
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE
        )
        return textures[0]
    }

    private fun recompileShader() {
        if (program != 0) {
            GLES20.glDeleteProgram(program)
        }

        val vertexShader = loadShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragmentShader = loadShader(GLES20.GL_FRAGMENT_SHADER, getFragmentShader())

        if (vertexShader == 0 || fragmentShader == 0) {
            return
        }

        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)

        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            GLES20.glDeleteProgram(program)
            program = 0
            return
        }

        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        texCoordHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
        mvpMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix")
        textureHandle = GLES20.glGetUniformLocation(program, "uTexture")
        texMatrixHandle = GLES20.glGetUniformLocation(program, "uTexMatrix")
        brightnessHandle = GLES20.glGetUniformLocation(program, "uBrightness")
        contrastHandle = GLES20.glGetUniformLocation(program, "uContrast")
        saturationHandle = GLES20.glGetUniformLocation(program, "uSaturation")
    }

    private fun loadShader(type: Int, shaderCode: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, shaderCode)
        GLES20.glCompileShader(shader)

        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun getFragmentShader(): String {
        return when (currentFilter) {
            FilterType.NONE -> FRAGMENT_SHADER_NONE
            FilterType.GRAYSCALE -> FRAGMENT_SHADER_GRAYSCALE
            FilterType.SEPIA -> FRAGMENT_SHADER_SEPIA
            FilterType.BRIGHTNESS_HIGH, FilterType.BRIGHTNESS_LOW,
            FilterType.CONTRAST_HIGH, FilterType.SATURATION_HIGH,
            FilterType.SATURATION_LOW -> FRAGMENT_SHADER_ADJUSTABLE

            FilterType.WARM -> FRAGMENT_SHADER_WARM
            FilterType.COOL -> FRAGMENT_SHADER_COOL
            FilterType.VINTAGE -> FRAGMENT_SHADER_VINTAGE
        }
    }

    private fun setFilterUniforms() {
        when (currentFilter) {
            FilterType.BRIGHTNESS_HIGH -> {
                if (brightnessHandle >= 0) GLES20.glUniform1f(brightnessHandle, 0.3f)
                if (contrastHandle >= 0) GLES20.glUniform1f(contrastHandle, 1.0f)
                if (saturationHandle >= 0) GLES20.glUniform1f(saturationHandle, 1.0f)
            }

            FilterType.BRIGHTNESS_LOW -> {
                if (brightnessHandle >= 0) GLES20.glUniform1f(brightnessHandle, -0.3f)
                if (contrastHandle >= 0) GLES20.glUniform1f(contrastHandle, 1.0f)
                if (saturationHandle >= 0) GLES20.glUniform1f(saturationHandle, 1.0f)
            }

            FilterType.CONTRAST_HIGH -> {
                if (brightnessHandle >= 0) GLES20.glUniform1f(brightnessHandle, 0.0f)
                if (contrastHandle >= 0) GLES20.glUniform1f(contrastHandle, 1.5f)
                if (saturationHandle >= 0) GLES20.glUniform1f(saturationHandle, 1.0f)
            }

            FilterType.SATURATION_HIGH -> {
                if (brightnessHandle >= 0) GLES20.glUniform1f(brightnessHandle, 0.0f)
                if (contrastHandle >= 0) GLES20.glUniform1f(contrastHandle, 1.0f)
                if (saturationHandle >= 0) GLES20.glUniform1f(saturationHandle, 1.6f)
            }

            FilterType.SATURATION_LOW -> {
                if (brightnessHandle >= 0) GLES20.glUniform1f(brightnessHandle, 0.0f)
                if (contrastHandle >= 0) GLES20.glUniform1f(contrastHandle, 1.0f)
                if (saturationHandle >= 0) GLES20.glUniform1f(saturationHandle, 0.3f)
            }

            else -> {}
        }
    }

    fun setFilter(filter: FilterType) {
        currentFilter = filter
        context.runOnUiThread {
            context.binding.glSurfaceView.queueEvent {
                recompileShader()
            }
        }
    }

    fun setResolution(width: Int, height: Int) {
        cameraWidth = width
        cameraHeight = height
        surfaceTexture?.setDefaultBufferSize(width, height)
        updateProjectionMatrix()
    }

    fun setCameraFacing(isFrontCamera: Boolean) {
        context.binding.glSurfaceView.queueEvent {
            activeTexCoords = if (isFrontCamera) textureCoordsFront else textureCoordsBack
            updateTexCoordBuffer()
        }
    }

    fun getSurface(): Surface? = surface

    fun startVideoRecording(
        outputFile: File,
        width: Int,
        height: Int,
        callback: (Boolean, File?) -> Unit
    ) {
        recordingWidth = width
        recordingHeight = height
        recordingFile = outputFile
        recordingCallback = callback

        context.binding.glSurfaceView.queueEvent {
            try {
                setupEncoders()
                setupAudioRecording()
                isRecordingVideo = true
                recordingStartTime = System.nanoTime()
                Log.d("EnhancedRenderer", "Recording started: ${width}x${height}")
            } catch (e: Exception) {
                Log.e("EnhancedRenderer", "Failed to start recording", e)
                isRecordingVideo = false
                context.runOnUiThread {
                    callback(false, null)
                }
            }
        }
    }

    private fun setupEncoders() {
        // Setup video encoder
        val videoFormat = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            recordingWidth,
            recordingHeight
        ).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, 8000000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        videoEncoder?.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)

        val inputSurface = videoEncoder?.createInputSurface()
        if (inputSurface == null) {
            throw RuntimeException("Failed to create input surface")
        }

        setupEGLFromGLThread(inputSurface)
        videoEncoder?.start()

        // Setup audio encoder
        val audioFormat =
            MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 1).apply {
                setInteger(
                    MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 128000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }

        audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        audioEncoder?.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        audioEncoder?.start()

        mediaMuxer =
            MediaMuxer(recordingFile!!.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false

        Log.d("EnhancedRenderer", "Encoders setup complete")
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioRecording() {
        val sampleRate = 44100
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT

        val bufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)

        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            channelConfig,
            audioFormat,
            bufferSize
        )

        isRecordingAudio = true
        audioRecord?.startRecording()

        audioThread = Thread {
            val buffer = ByteArray(bufferSize)
            while (isRecordingAudio) {
                val read = audioRecord?.read(buffer, 0, bufferSize) ?: 0
                if (read > 0) {
                    encodeAudioData(buffer, read)
                }
            }
        }
        audioThread?.start()

        Log.d("EnhancedRenderer", "Audio recording started")
    }

    private fun encodeAudioData(buffer: ByteArray, size: Int) {
        try {
            val inputBufferIndex = audioEncoder?.dequeueInputBuffer(10000) ?: return
            if (inputBufferIndex >= 0) {
                val inputBuffer = audioEncoder?.getInputBuffer(inputBufferIndex)
                inputBuffer?.clear()
                inputBuffer?.put(buffer, 0, size)

                val presentationTimeUs = (System.nanoTime() - recordingStartTime) / 1000
                audioEncoder?.queueInputBuffer(inputBufferIndex, 0, size, presentationTimeUs, 0)
            }

            drainEncoder(audioEncoder, false)
        } catch (e: Exception) {
            Log.e("EnhancedRenderer", "Error encoding audio", e)
        }
    }

    private fun setupEGLFromGLThread(inputSurface: Surface) {
        val currentEglDisplay = EGL14.eglGetCurrentDisplay()
        val currentEglContext = EGL14.eglGetCurrentContext()

        if (currentEglDisplay == EGL14.EGL_NO_DISPLAY || currentEglContext == EGL14.EGL_NO_CONTEXT) {
            throw RuntimeException("No current EGL display/context available")
        }

        eglDisplay = currentEglDisplay

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1,
            EGL14.EGL_NONE
        )

        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(
                eglDisplay,
                attribList,
                0,
                configs,
                0,
                configs.size,
                numConfigs,
                0
            )
        ) {
            throw RuntimeException("Unable to find EGL config")
        }

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE
        )

        eglContext =
            EGL14.eglCreateContext(eglDisplay, configs[0]!!, currentEglContext, contextAttribs, 0)

        if (eglContext == null || eglContext == EGL14.EGL_NO_CONTEXT) {
            throw RuntimeException("Failed to create EGL context")
        }

        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface =
            EGL14.eglCreateWindowSurface(eglDisplay, configs[0]!!, inputSurface, surfaceAttribs, 0)

        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) {
            throw RuntimeException("Failed to create EGL surface")
        }

        encoderSurface = inputSurface
        Log.d("EnhancedRenderer", "EGL setup complete")
    }

    fun stopVideoRecording() {
        if (!isRecordingVideo) {
            return
        }

        context.binding.glSurfaceView.queueEvent {
            try {
                isRecordingVideo = false
                isRecordingAudio = false

                // Stop audio recording
                audioThread?.join(1000)
                audioRecord?.stop()
                audioRecord?.release()
                audioRecord = null

                // Drain encoders
                drainEncoder(videoEncoder, true)
                drainEncoder(audioEncoder, true)

                // Release encoders
                try {
                    videoEncoder?.stop()
                    videoEncoder?.release()
                } catch (e: Exception) {
                    Log.e("EnhancedRenderer", "Error releasing video encoder", e)
                }
                videoEncoder = null

                try {
                    audioEncoder?.stop()
                    audioEncoder?.release()
                } catch (e: Exception) {
                    Log.e("EnhancedRenderer", "Error releasing audio encoder", e)
                }
                audioEncoder = null

                // Release muxer
                try {
                    if (muxerStarted) {
                        mediaMuxer?.stop()
                    }
                    mediaMuxer?.release()
                } catch (e: Exception) {
                    Log.e("EnhancedRenderer", "Error releasing muxer", e)
                }
                mediaMuxer = null

                // Release surfaces
                encoderSurface?.release()
                encoderSurface = null

                // Release EGL
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    if (eglSurface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    }
                    if (eglContext != EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(eglDisplay, eglContext)
                    }
                }

                eglDisplay = EGL14.EGL_NO_DISPLAY
                eglContext = EGL14.EGL_NO_CONTEXT
                eglSurface = EGL14.EGL_NO_SURFACE

                val success = recordingFile?.exists() == true && recordingFile?.length()!! > 0

                if (success) {
                    Log.d(
                        "EnhancedRenderer",
                        "Recording complete: ${recordingFile?.length()} bytes"
                    )
                    context.runOnUiThread {
                        recordingCallback?.invoke(true, recordingFile)
                    }
                } else {
                    context.runOnUiThread {
                        recordingCallback?.invoke(false, null)
                    }
                }

            } catch (e: Exception) {
                Log.e("EnhancedRenderer", "Error stopping recording", e)
                context.runOnUiThread {
                    recordingCallback?.invoke(false, null)
                }
            } finally {
                muxerStarted = false
                videoTrackIndex = -1
                audioTrackIndex = -1
            }
        }
    }

    fun release() {
        if (isRecordingVideo) {
            stopVideoRecording()
        }

        surfaceTexture?.release()
        surfaceTexture = null
        surface?.release()
        surface = null

        if (textureId != -1) {
            val textures = intArrayOf(textureId)
            GLES20.glDeleteTextures(1, textures, 0)
            textureId = -1
        }

        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        uniform mat4 uMVPMatrix;
        uniform mat4 uTexMatrix;
        varying vec2 vTexCoord;
        
        void main() {
            gl_Position = uMVPMatrix * aPosition;
            vec4 tc = vec4(aTexCoord, 0.0, 1.0);
            vTexCoord = (uTexMatrix * tc).xy;
        }
    """

        private const val FRAGMENT_SHADER_NONE = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        
        void main() {
            gl_FragColor = texture2D(uTexture, vTexCoord);
        }
    """

        private const val FRAGMENT_SHADER_GRAYSCALE = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        
        void main() {
            vec4 color = texture2D(uTexture, vTexCoord);
            float gray = dot(color.rgb, vec3(0.299, 0.587, 0.114));
            gl_FragColor = vec4(vec3(gray), color.a);
        }
    """

        private const val FRAGMENT_SHADER_SEPIA = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        
        void main() {
            vec4 color = texture2D(uTexture, vTexCoord);
            float r = color.r * 0.393 + color.g * 0.769 + color.b * 0.189;
            float g = color.r * 0.349 + color.g * 0.686 + color.b * 0.168;
            float b = color.r * 0.272 + color.g * 0.534 + color.b * 0.131;
            gl_FragColor = vec4(r, g, b, color.a);
        }
    """

        private const val FRAGMENT_SHADER_ADJUSTABLE = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        uniform float uBrightness;
        uniform float uContrast;
        uniform float uSaturation;
        
        void main() {
            vec4 color = texture2D(uTexture, vTexCoord);
            vec3 result = color.rgb + uBrightness;
            result = (result - 0.5) * uContrast + 0.5;
            float gray = dot(result, vec3(0.299, 0.587, 0.114));
            result = mix(vec3(gray), result, uSaturation);
            gl_FragColor = vec4(result, color.a);
        }
    """

        private const val FRAGMENT_SHADER_WARM = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        
        void main() {
            vec4 color = texture2D(uTexture, vTexCoord);
            color.r = min(1.0, color.r * 1.2);
            color.g = min(1.0, color.g * 1.05);
            color.b = color.b * 0.9;
            gl_FragColor = color;
        }
    """

        private const val FRAGMENT_SHADER_COOL = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        
        void main() {
            vec4 color = texture2D(uTexture, vTexCoord);
            color.r = color.r * 0.9;
            color.g = min(1.0, color.g * 1.05);
            color.b = min(1.0, color.b * 1.2);
            gl_FragColor = color;
        }
    """

        private const val FRAGMENT_SHADER_VINTAGE = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTexCoord;
        uniform samplerExternalOES uTexture;
        
        void main() {
            vec4 color = texture2D(uTexture, vTexCoord);
            float r = color.r * 0.393 + color.g * 0.769 + color.b * 0.189;
            float g = color.r * 0.349 + color.g * 0.686 + color.b * 0.168;
            float b = color.r * 0.272 + color.g * 0.534 + color.b * 0.131;
            vec2 center = vTexCoord - vec2(0.5, 0.5);
            float vignette = 1.0 - dot(center, center) * 1.2;
            vignette = clamp(vignette, 0.4, 1.0);
            gl_FragColor = vec4(vec3(r, g, b) * vignette * 0.9, color.a);
        }
    """
    }


}

