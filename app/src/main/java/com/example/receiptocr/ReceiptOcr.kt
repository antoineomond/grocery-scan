package com.example.receiptocr

import android.content.Context
import android.graphics.Bitmap
import com.benjaminwan.ocrlibrary.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.atan2

/** One piece of text found by the OCR, with its bounding box in image pixels. */
data class OcrLine(
    val text: String,
    val left: Int,
    val right: Int,
    val top: Int,
    val bottom: Int,
    val score: Float = 1f,
    /** Slope of the text baseline in degrees (positive = going down to the right). */
    val angle: Double = 0.0,
    /** The engine had to rotate this text by 180° to read it. */
    val upsideDown: Boolean = false,
) {
    val centerX: Double get() = (left + right) / 2.0
    val centerY: Double get() = (top + bottom) / 2.0
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * Thin wrapper around RapidOCR (PaddleOCR models running on ONNX Runtime).
 *
 * The engine is created once per process: loading the models is the slow part
 * (about 1–2 s on a low-end phone), recognition itself is cheaper.
 */
object ReceiptOcr {

    /** Downscale photos so their longest side is at most this. 960–1280 is a good tradeoff. */
    private const val MAX_SIDE_LEN = 1024

    private val mutex = Mutex()   // the native engine must not run two images at once
    private var engine: OcrEngine? = null

    /** Loads the models. Safe to call several times; only the first call does work. */
    suspend fun warmUp(context: Context) = withContext(Dispatchers.Default) {
        mutex.withLock { getEngine(context) }
    }

    suspend fun recognize(context: Context, bitmap: Bitmap): List<OcrLine> =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val ocr = getEngine(context)
                // The library draws the detected boxes onto this bitmap; we don't use it
                val boxImg = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                try {
                    ocr.detect(bitmap, boxImg, MAX_SIDE_LEN).textBlocks
                        .filter { it.text.isNotBlank() }
                        .map { block ->
                            val box = block.boxPoint   // top-left, top-right, bottom-right, bottom-left
                            val xs = box.map { it.x }
                            val ys = box.map { it.y }
                            OcrLine(
                                text = block.text.trim(),
                                left = xs.min(),
                                right = xs.max(),
                                top = ys.min(),
                                bottom = ys.max(),
                                score = block.charScores.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f,
                                angle = Math.toDegrees(atan2((box[1].y - box[0].y).toDouble(), (box[1].x - box[0].x).toDouble())),
                                upsideDown = block.angleIndex == 1,
                            )
                        }
                } finally {
                    boxImg.recycle()
                }
            }
        }

    private fun getEngine(context: Context): OcrEngine =
        engine ?: OcrEngine(context.applicationContext).apply {
            doAngle = true      // detect text that is upside down
            mostAngle = true    // use the majority orientation for the whole receipt
        }.also { engine = it }
}
