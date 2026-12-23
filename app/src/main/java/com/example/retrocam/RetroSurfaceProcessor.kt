package com.example.retrocam

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.*
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

class RetroSurfaceProcessor(
    private val context: Context
) : SurfaceProcessor {

    private val glThread = HandlerThread("RetroGLThread").apply { start() }
    private val glHandler = Handler(glThread.looper)
    val glExecutor = Executor { command -> glHandler.post(command) }

    private val currentPreset = AtomicInteger(0)
    private var startTimeMs = System.currentTimeMillis()

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var dummySurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var program = 0
    private var inputTexId = 0
    private var inputSurfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null

    private val outputSurfaces = mutableMapOf<SurfaceOutput, Pair<Surface, EGLSurface>>()
    private val texMatrix = FloatArray(16)

    private var uTimeLoc = -1
    private var uPresetLoc = -1
    private var uTexMatrixLoc = -1

    private val vertexCoords = floatArrayOf(
        -1f, -1f, 0f, 0f,
         1f, -1f, 1f, 0f,
        -1f,  1f, 0f, 1f,
         1f,  1f, 1f, 1f
    )
    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(vertexCoords.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(vertexCoords); position(0) }

    private var isInitialized = false
    private var isReleased = false

    fun setPreset(presetId: Int) {
        currentPreset.set(presetId)
    }

    override fun onInputSurface(request: SurfaceRequest) {
        if (isReleased) {
            request.willNotProvideSurface()
            return
        }
        glHandler.post {
            if (!isInitialized) initGL()
            val size = request.resolution
            val st = SurfaceTexture(inputTexId).apply {
                setDefaultBufferSize(size.width, size.height)
                setOnFrameAvailableListener({ renderFrame() }, glHandler)
            }
            inputSurfaceTexture = st
            val surface = Surface(st)
            inputSurface = surface
            request.provideSurface(surface, glExecutor) {
                surface.release()
                st.release()
            }
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        if (isReleased) {
            surfaceOutput.close()
            return
        }
        glHandler.post {
            if (!isInitialized) initGL()
            val surface = surfaceOutput.getSurface(glExecutor) {
                glHandler.post {
                    outputSurfaces.remove(surfaceOutput)?.let { (_, eglSurf) ->
                        EGL14.eglDestroySurface(eglDisplay, eglSurf)
                    }
                    surfaceOutput.close()
                }
            }
            val eglSurf = EGL14.eglCreateWindowSurface(
                eglDisplay, eglConfig, surface, intArrayOf(EGL14.EGL_NONE), 0
            )
            outputSurfaces[surfaceOutput] = surface to eglSurf
        }
    }

    private fun initGL() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val configAttribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        eglConfig = configs[0]

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        dummySurface = EGL14.eglCreatePbufferSurface(
            eglDisplay, eglConfig, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        EGL14.eglMakeCurrent(eglDisplay, dummySurface, dummySurface, eglContext)

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        inputTexId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, inputTexId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val vertexSrc = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = aPosition;
                vTextureCoord = (uTexMatrix * aTexCoord).xy;
            }
        """.trimIndent()

        val fragmentSrc = context.resources
            .openRawResource(R.raw.retro_multi_shader)
            .bufferedReader()
            .use { it.readText() }

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
        }

        uTimeLoc = GLES20.glGetUniformLocation(program, "uTime")
        uPresetLoc = GLES20.glGetUniformLocation(program, "uPreset")
        uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
        isInitialized = true
    }

    private fun renderFrame() {
        if (isReleased) return
        val st = inputSurfaceTexture ?: return
        st.updateTexImage()
        val rawMatrix = FloatArray(16)
        st.getTransformMatrix(rawMatrix)

        val elapsedSec = (System.currentTimeMillis() - startTimeMs) / 1000f
        val preset = currentPreset.get()

        for ((out, pair) in outputSurfaces) {
            val eglSurf = pair.second
            out.updateTransformMatrix(texMatrix, rawMatrix)
            EGL14.eglMakeCurrent(eglDisplay, eglSurf, eglSurf, eglContext)
            GLES20.glViewport(0, 0, out.size.width, out.size.height)

            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, inputTexId)

            GLES20.glUniform1f(uTimeLoc, elapsedSec)
            GLES20.glUniform1i(uPresetLoc, preset)
            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)

            val posLoc = GLES20.glGetAttribLocation(program, "aPosition")
            val texLoc = GLES20.glGetAttribLocation(program, "aTexCoord")

            vertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

            vertexBuffer.position(2)
            GLES20.glEnableVertexAttribArray(texLoc)
            GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurf, st.timestamp)
            EGL14.eglSwapBuffers(eglDisplay, eglSurf)
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        return GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, src)
            GLES20.glCompileShader(it)
        }
    }

    fun release() {
        isReleased = true
        glHandler.post {
            outputSurfaces.values.forEach { (_, eglSurf) ->
                EGL14.eglDestroySurface(eglDisplay, eglSurf)
            }
            outputSurfaces.clear()
            if (dummySurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, dummySurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(eglDisplay)
            glThread.quitSafely()
        }
    }
}
