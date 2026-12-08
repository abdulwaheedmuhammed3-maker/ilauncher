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
    private const val MIN_MODEL_BYTES = 10_000_000L

    private val MODEL_URLS = listOf(
        // Public quantized V2 model URL documented by DepthAnything-on-Browser.
        "https://cdn.glitch.me/0f5359e2-6022-421b-88f7-13e276d0fb33/$MODEL_FILE_NAME",
        // Repository-hosted copy is the fallback if the CDN is unavailable.
        "https://raw.githubusercontent.com/combatwombat/tiefling/main/site/public/models/$MODEL_FILE_NAME"
    )

    fun isModelDownloaded(context: Context): Boolean =
        modelFile(context).let { it.exists() && it.length() > MIN_MODEL_BYTES }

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
        if (destination.exists() && destination.length() > MIN_MODEL_BYTES) return destination

        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, "$MODEL_FILE_NAME.part")
        val failures = mutableListOf<String>()

        for (modelUrl in MODEL_URLS) {
            temporary.delete()
            val modelUrlObject = URL(modelUrl)
            val connection = try {
                modelUrlObject.openConnection() as HttpURLConnection
            } catch (error: Exception) {
                failures += modelUrlObject.host + ": " + (error.message ?: "connection error")
                continue
            }

            try {
                connection.connectTimeout = 30_000
                connection.readTimeout = 180_000
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "iLauncher-LiquidGlass/0.4")
                connection.setRequestProperty("Accept", "application/octet-stream")
                connection.connect()

                val status = connection.responseCode
                if (status !in 200..299) {
                    failures += modelUrlObject.host + ": HTTP " + status
                    continue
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

                if (temporary.length() <= MIN_MODEL_BYTES) {
                    failures += modelUrlObject.host + ": incomplete model file (" + temporary.length() + " bytes)"
                    temporary.delete()
                    continue
                }

                if (destination.exists() && !destination.delete()) {
                    failures += "Could not replace the previous cached model"
                    temporary.delete()
                    continue
                }
                check(temporary.renameTo(destination)) {
                    "The depth model could not be saved to app storage."
                }
                return destination
            } catch (error: Exception) {
                temporary.delete()
                failures += modelUrlObject.host + ": " + (error.message ?: error.javaClass.simpleName)
            } finally {
                connection.disconnect()
            }
        }

        temporary.delete()
        throw IllegalStateException(
            "Depth model download failed from all mirrors. " + failures.joinToString(" · ")
        )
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

            val inputName = when {
                "image" in session.inputNames -> "image"
                "pixel_values" in session.inputNames -> "pixel_values"
                else -> error("Unsupported depth model input: " + session.inputNames.joinToString())
            }
            val outputName = when {
                "depth" in session.outputNames -> "depth"
                "predicted_depth" in session.outputNames -> "predicted_depth"
                else -> error("Unsupported depth model output: " + session.outputNames.joinToString())
            }

            val tensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
            )

            val rawDepth = tensor.use {
                session.run(mapOf(inputName to tensor)).use { result ->
                    val outputTensor = result[outputName].get() as OnnxTensor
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
