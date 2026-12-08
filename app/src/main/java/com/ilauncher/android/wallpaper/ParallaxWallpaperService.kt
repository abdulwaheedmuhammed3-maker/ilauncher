package com.ilauncher.android.wallpaper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.HandlerThread
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.SurfaceHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

/**
 * User-selected image + locally generated depth map, rendered as a true
 * Android Live Wallpaper for the home screen and, where the ROM allows it,
 * the lock screen. Android presents the final apply confirmation.
 */
class ParallaxWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = ParallaxEngine()

    inner class ParallaxEngine : Engine() {
        private val renderThread = HandlerThread("iLauncherWallpaperRender").apply { start() }
        private val renderHandler = Handler(renderThread.looper)
        private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val renderer = ParallaxRenderer()
        private val tiltSensor = GyroscopeTiltSensor(this@ParallaxWallpaperService)
        private val settings = WallpaperPreferences(this@ParallaxWallpaperService)

        @Volatile private var surfaceReady = false
        @Volatile private var rendererReady = false
        @Volatile private var framePending = false
        private var framesPerSecond = 30
        private val frameDelay get() = 1000L / framesPerSecond
        private var imageBitmap: Bitmap? = null
        private var depthBitmap: Bitmap? = null

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceReady = true
            renderHandler.post {
                try {
                    if (!rendererReady) {
                        renderer.initialize(holder.surface, width, height)
                        rendererReady = true
                        loadWallpaper()
                    } else {
                        renderer.updateSurface(width, height)
                    }
                } catch (error: Exception) {
                    Log.e(TAG, "Could not initialise the live wallpaper renderer.", error)
                    rendererReady = false
                }
            }
        }

        private fun loadWallpaper() {
            ioScope.launch {
                val imageFile = settings.imagePath?.let(::File)
                if (imageFile == null || !imageFile.isFile) {
                    Log.w(TAG, "No selected wallpaper image was found.")
                    return@launch
                }

                val image = decodeWallpaper(imageFile) ?: return@launch
                val depthFile = settings.depthPath?.let(::File)
                val depth = if (depthFile != null && depthFile.isFile) {
                    BitmapFactory.decodeFile(depthFile.absolutePath)
                } else {
                    null
                } ?: createNeutralDepthMap()

                renderHandler.post {
                    if (surfaceReady && rendererReady) {
                        imageBitmap?.recycle()
                        depthBitmap?.recycle()
                        imageBitmap = image
                        depthBitmap = depth
                        renderer.strength = settings.strength
                        renderer.uploadImage(image)
                        renderer.uploadDepth(depth)
                        if (isVisible) scheduleFrame()
                    } else {
                        image.recycle()
                        depth.recycle()
                    }
                }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            if (visible) {
                tiltSensor.start()
                renderHandler.post { scheduleFrame() }
            } else {
                tiltSensor.stop()
                renderHandler.removeCallbacksAndMessages(null)
                framePending = false
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            surfaceReady = false
            framePending = false
            renderHandler.post {
                renderer.release()
                rendererReady = false
            }
        }

        private fun scheduleFrame() {
            if (!surfaceReady || !rendererReady || !isVisible || framePending) return
            framePending = true
            renderHandler.postDelayed(::renderFrame, frameDelay)
        }

        private fun renderFrame() {
            framePending = false
            if (!surfaceReady || !rendererReady || !isVisible) return
            val tilt = tiltSensor.currentTilt
            renderer.strength = settings.strength
            renderer.draw(tilt.x, tilt.y)
            scheduleFrame()
        }

        override fun onDestroy() {
            super.onDestroy()
            tiltSensor.stop()
            ioScope.cancel()
            renderHandler.removeCallbacksAndMessages(null)
            renderHandler.post {
                renderer.release()
                imageBitmap?.recycle()
                depthBitmap?.recycle()
                imageBitmap = null
                depthBitmap = null
            }
            renderThread.quitSafely()
        }

        private fun decodeWallpaper(file: File): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) > MAX_TEXTURE_DIMENSION) {
                sample *= 2
            }
            return BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            )
        }

        private fun createNeutralDepthMap(): Bitmap {
            val size = 128
            return Bitmap.createBitmap(
                IntArray(size * size) { android.graphics.Color.rgb(128, 128, 128) },
                size,
                size,
                Bitmap.Config.ARGB_8888
            )
        }
    }

    companion object {
        private const val TAG = "ILauncherWallpaper"
        private const val MAX_TEXTURE_DIMENSION = 3072
    }
}
