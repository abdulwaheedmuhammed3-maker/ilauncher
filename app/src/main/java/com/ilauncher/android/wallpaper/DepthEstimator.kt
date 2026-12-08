package com.ilauncher.android.wallpaper

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Generates a relative-depth map for a user-selected photograph.
 *
 * The model input is square, but the original photo aspect ratio is preserved:
 * the photo is fitted and centred in a square input, and the output depth map
 * is cropped back to the same aspect ratio before it is stored.
 *
 * Depth Anything V2 Small is the Apache-2.0 model variant. The model is fetched
 * only after the user explicitly requests depth generation. Inference is local;
 * the user's wallpaper image is never uploaded.
 */
object DepthEstimator {
    const val MODEL_FILE_NAME = "depthanythingv2-vits-dynamic-quant.onnx"
    const val INPUT_SIZE = 512
    private const val MIN_MODEL_BYTES = 10_000_000L

    // These are the public model locations documented by the Tiefling /
    // DepthAnything-on-Browser project. Use the CDN first, then the raw repo copy.
    private val MODEL_URLS = listOf(
        "https://cdn.glitch.me/0f5359e2-6022-421b-88f7-13e276d0fb33/$MODEL_FILE_NAME",
        "https://raw.githubusercontent.com/combatwombat/tiefling/main/site/public/models/$MODEL_FILE_NAME"
    )

    private data class PreparedDepthInput(
        val bitmap: Bitmap,
        val cropLeft: Int,
        val cropTop: Int,
        val cropWidth: Int,
        val cropHeight: Int
    )

    fun isModelDownloaded(context: Context): Boolean =
        modelFile(context).let { it.isFile && it.length() > MIN_MODEL_BYTES }

    suspend fun generateDepthMap(
        context: Context,
        sourceImage: File,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        require(sourceImage.isFile) { "The selected wallpaper file could not be found." }
        val model = ensureModel(context, onProgress)
        val prepared = prepareDepthInput(sourceImage)
        try {
            inferAndWrite(
                model,
                prepared,
                File(context.filesDir, "wallpapers/current-depth.png")
            )
        } finally {
            prepared.bitmap.recycle()
        }
    }

    private fun modelFile(context: Context): File =
        File(context.filesDir, "models/$MODEL_FILE_NAME")

    private fun ensureModel(
        context: Context,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): File {
        val destination = modelFile(context)
        if (destination.isFile && destination.length() > MIN_MODEL_BYTES) return destination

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

    private fun prepareDepthInput(file: File): PreparedDepthInput {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "This image format could not be opened."
        }

        var sample = 1
        while (max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) > INPUT_SIZE * 2) {
            sample *= 2
        }

        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: error("This wallpaper image could not be decoded.")

        val scale = min(
            INPUT_SIZE.toFloat() / decoded.width.toFloat(),
            INPUT_SIZE.toFloat() / decoded.height.toFloat()
        )
        val scaledWidth = ceil(decoded.width * scale).toInt().coerceIn(1, INPUT_SIZE)
        val scaledHeight = ceil(decoded.height * scale).toInt().coerceIn(1, INPUT_SIZE)
        val left = (INPUT_SIZE - scaledWidth) / 2
        val top = (INPUT_SIZE - scaledHeight) / 2

        val scaled = Bitmap.createScaledBitmap(decoded, scaledWidth, scaledHeight, true)
        if (scaled !== decoded) decoded.recycle()

        val square = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(square)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        // Fill the content area, then extend its outermost pixels slightly into
        // the padding to reduce dark seams in the inferred depth at photo edges.
        if (scaledWidth > scaledHeight) {
            canvas.drawBitmap(scaled, left.toFloat(), (top - 2).toFloat(), paint)
            canvas.drawBitmap(scaled, left.toFloat(), (top + 2).toFloat(), paint)
        } else if (scaledHeight > scaledWidth) {
            canvas.drawBitmap(scaled, (left - 2).toFloat(), top.toFloat(), paint)
            canvas.drawBitmap(scaled, (left + 2).toFloat(), top.toFloat(), paint)
        }
        canvas.drawBitmap(scaled, left.toFloat(), top.toFloat(), paint)
        scaled.recycle()

        return PreparedDepthInput(
            bitmap = square,
            cropLeft = left,
            cropTop = top,
            cropWidth = scaledWidth,
            cropHeight = scaledHeight
        )
    }

    private fun inferAndWrite(
        model: File,
        prepared: PreparedDepthInput,
        output: File
    ): File {
        val env = OrtEnvironment.getEnvironment()
        val sessionOptions = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        try {
            env.createSession(model.absolutePath, sessionOptions).use { session ->
                val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
                prepared.bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
                val planeSize = INPUT_SIZE * INPUT_SIZE
                val input = FloatArray(3 * planeSize)

                // The quantized CPU model consumes planar RGB floats in [0, 1].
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

                val depthBitmap = tensor.use {
                    session.run(mapOf(inputName to tensor)).use { result ->
                        val outputTensor = result[outputName].get() as OnnxTensor
                        outputTensor.use {
                            @Suppress("UNCHECKED_CAST")
                            val raw = outputTensor.value as Array<Array<FloatArray>>
                            val rows = raw[0]
                            require(rows.isNotEmpty() && rows[0].isNotEmpty()) {
                                "The depth model returned an empty map."
                            }

                            val mapHeight = rows.size
                            val mapWidth = rows[0].size
                            var minDepth = Float.MAX_VALUE
                            var maxDepth = -Float.MAX_VALUE
                            for (row in rows) {
                                for (value in row) {
                                    if (value < minDepth) minDepth = value
                                    if (value > maxDepth) maxDepth = value
                                }
                            }

                            val range = max(maxDepth - minDepth, 1e-6f)
                            val left = (prepared.cropLeft.toFloat() * mapWidth / INPUT_SIZE)
                                .toInt().coerceIn(0, mapWidth - 1)
                            val top = (prepared.cropTop.toFloat() * mapHeight / INPUT_SIZE)
                                .toInt().coerceIn(0, mapHeight - 1)
                            val width = (prepared.cropWidth.toFloat() * mapWidth / INPUT_SIZE)
                                .toInt().coerceIn(1, mapWidth - left)
                            val height = (prepared.cropHeight.toFloat() * mapHeight / INPUT_SIZE)
                                .toInt().coerceIn(1, mapHeight - top)

                            val croppedPixels = IntArray(width * height)
                            for (y in 0 until height) {
                                for (x in 0 until width) {
                                    val normalized = ((rows[top + y][left + x] - minDepth) / range)
                                        .coerceIn(0f, 1f)
                                    val grey = (normalized * 255f).toInt().coerceIn(0, 255)
                                    croppedPixels[y * width + x] = Color.rgb(grey, grey, grey)
                                }
                            }
                            Bitmap.createBitmap(croppedPixels, width, height, Bitmap.Config.ARGB_8888)
                        }
                    }
                }

                output.parentFile?.mkdirs()
                output.outputStream().buffered().use { stream ->
                    check(depthBitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        "The depth map could not be saved."
                    }
                }
                depthBitmap.recycle()
            }
        } finally {
            sessionOptions.close()
        }
        return output
    }
}
