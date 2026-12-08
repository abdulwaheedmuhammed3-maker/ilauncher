package com.ilauncher.android.wallpaper

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Lightweight OpenGL ES 2 renderer for a depth-textured live wallpaper.
 * Each fragment samples the estimated depth at its source pixel and offsets
 * nearer pixels more than distant pixels in response to phone tilt.
 */
class ParallaxRenderer {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var program = 0
    private var vertexBuffer = 0
    private val textures = IntArray(2)
    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var imageAspect = 9f / 19.5f
    private var uImage = 0
    private var uDepth = 0
    private var uTilt = 0
    private var uStrength = 0
    private var uCrop = 0

    var strength: Float = WallpaperPreferences.DEFAULT_STRENGTH

    companion object {
        private const val TAG = "ILauncherParallax"
        private val QUAD = floatArrayOf(
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
        )

        private val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = aTexCoord;
            }
        """.trimIndent()

        private val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uImage;
            uniform sampler2D uDepth;
            uniform vec2 uTilt;
            uniform vec2 uCrop;
            uniform float uStrength;
            varying vec2 vTexCoord;

            void main() {
                vec2 uv = (vTexCoord - vec2(0.5)) * uCrop + vec2(0.5);
                float depth = texture2D(uDepth, uv).r;
                float nearFactor = 1.0 - depth;
                vec2 movement = vec2(uTilt.x, -uTilt.y) * uStrength * (0.16 + 0.84 * nearFactor);
                vec2 movedUv = clamp(uv + movement, vec2(0.002), vec2(0.998));
                gl_FragColor = texture2D(uImage, movedUv);
            }
        """.trimIndent()
    }

    fun initialize(surface: Surface, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "Unable to open EGL display." }
        val eglMajor = IntArray(1)
        val eglMinor = IntArray(1)
        check(EGL14.eglInitialize(display, eglMajor, 0, eglMinor, 0)) { "Unable to initialise EGL." }

        val configAttributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 0,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val configCount = IntArray(1)
        check(EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, configCount, 0) && configCount[0] > 0) {
            "No compatible EGL configuration was found."
        }
        val config = configs[0] ?: error("EGL configuration is empty.")
        val contextAttributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttributes, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "Unable to create EGL context." }
        eglSurface = EGL14.eglCreateWindowSurface(
            display, config, surface, intArrayOf(EGL14.EGL_NONE), 0
        )
        check(eglSurface != EGL14.EGL_NO_SURFACE) { "Unable to create wallpaper EGL surface." }
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "Unable to activate EGL context." }

        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        createProgram()
        createQuad()
        createTextures()
    }

    fun updateSurface(width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    fun uploadImage(bitmap: Bitmap) {
        imageAspect = bitmap.width.toFloat() / bitmap.height.toFloat()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[0])
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
    }

    fun uploadDepth(bitmap: Bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[1])
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
    }

    fun draw(tiltX: Float, tiltY: Float) {
        if (program == 0) return
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[0])
        GLES20.glUniform1i(uImage, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[1])
        GLES20.glUniform1i(uDepth, 1)

        val screenAspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
        val cropX: Float
        val cropY: Float
        if (imageAspect > screenAspect) {
            cropX = screenAspect / imageAspect
            cropY = 1f
        } else {
            cropX = 1f
            cropY = imageAspect / screenAspect
        }
        GLES20.glUniform2f(uCrop, cropX, cropY)
        GLES20.glUniform2f(uTilt, tiltX.coerceIn(-1f, 1f), tiltY.coerceIn(-1f, 1f))
        GLES20.glUniform1f(uStrength, strength.coerceIn(0.01f, 0.12f))

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBuffer)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        val texCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glEnableVertexAttribArray(texCoord)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, 0)
        GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 16, 8)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(texCoord)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        EGL14.eglSwapBuffers(display, eglSurface)
    }

    fun release() {
        runCatching {
            if (program != 0) GLES20.glDeleteProgram(program)
            if (vertexBuffer != 0) GLES20.glDeleteBuffers(1, intArrayOf(vertexBuffer), 0)
            GLES20.glDeleteTextures(2, textures, 0)
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }.onFailure { Log.w(TAG, "Wallpaper renderer cleanup failed.", it) }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
        program = 0
        vertexBuffer = 0
        textures.fill(0)
    }

    private fun createProgram() {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)

        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Wallpaper shader could not be linked: ${GLES20.glGetProgramInfoLog(program)}" }
        uImage = GLES20.glGetUniformLocation(program, "uImage")
        uDepth = GLES20.glGetUniformLocation(program, "uDepth")
        uTilt = GLES20.glGetUniformLocation(program, "uTilt")
        uStrength = GLES20.glGetUniformLocation(program, "uStrength")
        uCrop = GLES20.glGetUniformLocation(program, "uCrop")
    }

    private fun createQuad() {
        val buffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(QUAD)
                position(0)
            }
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        vertexBuffer = ids[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBuffer)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, QUAD.size * 4, buffer, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun createTextures() {
        GLES20.glGenTextures(2, textures, 0)
        textures.forEach { texture ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "Wallpaper shader compilation failed: ${GLES20.glGetShaderInfoLog(shader)}" }
        return shader
    }
}
