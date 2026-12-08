package com.ilauncher.android.wallpaper

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Generates a per-pixel relative-depth map for a user-selected photograph.
 *
 * Depth Anything V2 Small is used because its weights are Apache-2.0 licensed.
 * The model is downloaded only when the user asks to enable the depth effect,
 * then kept in app-private storage. All photo inference runs locally.
 */
object DepthEstimator {
    const val MODEL_FILE_NAME = "depthanythingv2-vits-dynamic-quant.onnx"
    const val INPUT_SIZE = 518

    private const val MODEL_URL =
        "https://media.githubusercontent.com/media/combatwombat/tiefling/main/site/public/models/depthanythingv2-vits-dynamic-quant.onnx"

    fun isModelDownloaded(context: Context): Boolean =
        modelFile(context).let { it.exists() && it.length() > 1_000_000L }

    suspend fun generateDepthMap(
        context: Context,
        sourceImage: File,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(sourceImage.isFile) { "The selected wallpaper file could not be found." }
        val model = ensureModel(context, onProgress)
        val source = decodeForDepth(sourceImage)
        try {
            inferAndWrite(model, source, File(context.filesDir, "wallpapers/current-depth.png"))
        } finally {
            source.recycle()
        }
    }

    private fun modelFile(context: Context): File =
        File(context.filesDir, "models/$MODEL_FILE_NAME")

    private fun ensureModel(
        context: Context,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): File {
        val destination = modelFile(context)
        if (destination.exists() && destination.length() > 1_000_000L) return destination

        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, "$MODEL_FILE_NAME.part")
        temporary.delete()

        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "iLauncher-LiquidGlass/0.4")
        }

        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Depth model download failed (HTTP ${connection.responseCode})."
            }
            val total = connection.contentLengthLong
            var downloaded = 0L
            connection.inputStream.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onProgress(downloaded, total)
                    }
                }
            }
            check(temporary.length() > 10_000_000L) {
                "The downloaded depth model is incomplete. Please retry."
            }
            if (destination.exists()) destination.delete()
            check(temporary.renameTo(destination)) {
                "The depth model could not be saved to app storage."
            }
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }
        return destination
    }

    private fun decodeForDepth(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "This image format could not be opened." }

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= INPUT_SIZE &&
            bounds.outHeight / (sample * 2) >= INPUT_SIZE
        ) sample *= 2

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: error("This wallpaper image could not be decoded.")
        return Bitmap.createScaledBitmap(decoded, INPUT_SIZE, INPUT_SIZE, true).also {
            if (it !== decoded) decoded.recycle()
        }
    }

    private fun inferAndWrite(model: File, bitmap: Bitmap, output: File): File {
        val env = OrtEnvironment.getEnvironment()
        val sessionOptions = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        env.createSession(model.absolutePath, sessionOptions).use { session ->
            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            val planeSize = INPUT_SIZE * INPUT_SIZE
            val input = FloatArray(3 * planeSize)

            for (index in pixels.indices) {
                val color = pixels[index]
                input[index] = Color.red(color) / 255f
                input[planeSize + index] = Color.green(color) / 255f
                input[2 * planeSize + index] = Color.blue(color) / 255f
            }

            val tensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
            )

            val rawDepth = tensor.use {
                session.run(mapOf("image" to tensor)).use { result ->
                    val outputTensor = result["depth"].get() as OnnxTensor
                    outputTensor.use {
                        val raw = outputTensor.value as Array<Array<FloatArray>>
                        raw[0].flatMap { row -> row.asIterable() }.toFloatArray()
                    }
                }
            }

            require(rawDepth.size == planeSize) { "The depth model returned an unexpected image size." }
            var minDepth = Float.MAX_VALUE
            var maxDepth = -Float.MAX_VALUE
            for (value in rawDepth) {
                if (value < minDepth) minDepth = value
                if (value > maxDepth) maxDepth = value
            }
            val range = max(maxDepth - minDepth, 1e-6f)
            val depthPixels = IntArray(planeSize) { index ->
                val normalized = ((rawDepth[index] - minDepth) / range).coerceIn(0f, 1f)
                val grey = (normalized * 255f).toInt().coerceIn(0, 255)
                Color.rgb(grey, grey, grey)
            }

            val depthBitmap = Bitmap.createBitmap(
                depthPixels,
                INPUT_SIZE,
                INPUT_SIZE,
                Bitmap.Config.ARGB_8888
            )
            output.parentFile?.mkdirs()
            output.outputStream().buffered().use { stream ->
                check(depthBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    "The depth map could not be saved."
                }
            }
            depthBitmap.recycle()
        }
        return output
    }
}
