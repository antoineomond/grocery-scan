package com.example.receiptocr

import android.content.Context
import android.graphics.Bitmap
import com.benjaminwan.ocrlibrary.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One piece of text found by the OCR, with its bounding box in image pixels. */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val bottom: Int,
    val score: Float,
) {
    val centerY: Int get() = (top + bottom) / 2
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
                            val ys = block.boxPoint.map { it.y }
                            OcrLine(
                                text = block.text.trim(),
                                left = block.boxPoint.minOf { it.x },
                                top = ys.min(),
                                bottom = ys.max(),
                                score = block.charScores.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0f,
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
