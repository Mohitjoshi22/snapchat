package com.example.snapchat

import android.graphics.SurfaceTexture
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Surface
import androidx.camera.core.processing.util.GLUtils.loadShader
import androidx.core.graphics.createBitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class practice(private val context: MainActivity) : GLSurfaceView.Renderer {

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

    private var mvpMatrix = FloatArray(16)
    private var texMatrix = FloatArray(16)

    private var currentFilter = FilterType.NONE
    private var isTextureReady = false

    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var cameraWidth = 0
    private var cameraHeight = 0

    var onSurfaceReadyCallback: (() -> Unit)? = null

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

    private var recordingWIdth = 1080
    private var recordingHeight = 1920

    private var audioThread: Thread? = null
    private var isRecordingAudio = false
    private var audioRecord: AudioRecord? = null

    private var vertexCoords = floatArrayOf(
        -1.0f, -1.0f,
        1.0f, -1.0f,
        -1.0f, 1.0f,
        1.0f, 1.0f
    )

    private var textureCoordsBack = floatArrayOf(
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    )

    private var textureCoordsFront = floatArrayOf(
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


    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        if (!isTextureReady || surfaceTexture == null) {
            return
        }
        try {
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(texMatrix)
        } catch (e: Exception) {
            return
        }

        renderFrame()

        if (isRecordingAudio && encoderSurface != null) {
            renderToEncoder()
        }
    }

    override fun onSurfaceChanged(
        gl: GL10?,
        width: Int,
        height: Int
    ) {
        GLES20.glViewport(0, 0, width, height)
        updateProjectionMatrix()
    }

    override fun onSurfaceCreated(
        gl: GL10?,
        config: EGLConfig?
    ) {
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
            GLES20.glViewport(0, 0, recordingWIdth, recordingHeight)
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
            return
        } finally {
            EGL14.eglMakeCurrent(
                currentDisplay,
                currentDrawSurface,
                currentReadSurface,
                currentContext
            )

        }
    }

    private fun drainEncoder(encoder: MediaCodec?, endOfStream: Boolean) {

        if (encoder == null) {
            return
        }

        if (endOfStream) {
            try {
                encoder.signalEndOfInputStream()
            } catch (e: Exception) {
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
                        } else if (encoder == audioEncoder) {
                            audioTrackIndex = mediaMuxer?.addTrack(newFormat) ?: -1
                        }

                        if (videoTrackIndex != -1 && audioTrackIndex != -1 && !muxerStarted) {
                            mediaMuxer?.start()
                            muxerStarted = true

                        }
                    }
                }

                encoderStatus >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(encoderStatus)

                    if (encodedData != null) {
                        if (bufferInfo.size != 0) {
                            synchronized(this){
                                if (muxerStarted){
                                    encodedData.position(bufferInfo.offset)
                                    encodedData.limit(bufferInfo.offset + bufferInfo.size)

                                    val trackIndex = if (encoder == videoEncoder) videoTrackIndex else audioTrackIndex
                                    mediaMuxer?.writeSampleData(trackIndex, encodedData, bufferInfo)

                                }
                            }
                        }

                        encoder.releaseOutputBuffer(encoderStatus,false)

                        if(bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM !=0){
                            outputDone= true
                        }
                    }
                }
            }
        }

    }

    private fun setFilterUniforms() {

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
    }

    private fun getFragmentShader(): String {
        return when (currentFilter) {
            FilterType.NONE -> FRAGMENT_SHADER_NONE
            FilterType.GRAYSCALE -> FRAGMENT_SHADER_GRAYSCALE

            else -> {
                FRAGMENT_SHADER_NONE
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


    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uMVPMatrix;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = uMVPMatrix * aPosition;
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
        """

        private const val FRAGMENT_SHADER_GRAYSCALE = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            void main() {
                vec4 textureColor = texture2D(uTexture, vTexCoord);
                float luminance = dot(textureColor.rgb, vec3(0.299, 0.587, 0.114));
                gl_FragColor = vec4(vec3(luminance), textureColor.a);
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
    }
}