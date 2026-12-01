package com.example.receiptocr

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var takePhotoButton: Button
    private lateinit var pickPhotoButton: Button
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var photoView: ReceiptImageView
    private lateinit var legendText: TextView
    private lateinit var summaryText: TextView
    private lateinit var linesText: TextView

    /** File the camera app writes into. Kept across process death (common on low-end phones). */
    private var photoFile: File? = null

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = photoFile
        if (saved && file != null && file.length() > 0) processPhoto(file)
    }

    // System photo picker; falls back to the file chooser on older Android versions
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) processPhoto(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        takePhotoButton = findViewById(R.id.takePhotoButton)
        pickPhotoButton = findViewById(R.id.pickPhotoButton)
        statusText = findViewById(R.id.statusText)
        progress = findViewById(R.id.progress)
        photoView = findViewById(R.id.photoView)
        legendText = findViewById(R.id.legendText)
        summaryText = findViewById(R.id.summaryText)
        linesText = findViewById(R.id.linesText)

        photoFile = savedInstanceState?.getString(KEY_PHOTO_PATH)?.let(::File)
        takePhotoButton.setOnClickListener { launchCamera() }
        pickPhotoButton.setOnClickListener {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        // Load the models while the user frames the receipt
        lifecycleScope.launch {
            setBusy(true, getString(R.string.loading_models))
            ReceiptOcr.warmUp(this@MainActivity)
            setBusy(false, getString(R.string.hint))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        photoFile?.let { outState.putString(KEY_PHOTO_PATH, it.absolutePath) }
    }

    private fun launchCamera() {
        val dir = File(cacheDir, "photos").apply { mkdirs() }
        val file = File(dir, "receipt.jpg").apply { delete() }
        photoFile = file
        val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        try {
            takePicture.launch(uri)
        } catch (e: ActivityNotFoundException) {
            statusText.text = getString(R.string.no_camera)
        }
    }

    /** Copies a picked image into the app cache, so it can be decoded and its EXIF read like a camera photo. */
    private fun processPhoto(uri: Uri) {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val dir = File(cacheDir, "photos").apply { mkdirs() }
                    File(dir, "picked.jpg").also { out ->
                        val input = contentResolver.openInputStream(uri) ?: error("Could not open the image")
                        input.use { src -> out.outputStream().use { src.copyTo(it) } }
                    }
                }
                processPhoto(file)
            } catch (e: Exception) {
                setBusy(false, "Error: ${e.message}")
            }
        }
    }

    private fun processPhoto(file: File) {
        lifecycleScope.launch {
            setBusy(true, getString(R.string.processing))
            summaryText.text = ""
            linesText.text = ""
            photoView.setItems(emptyList())
            legendText.visibility = View.GONE
            try {
                val bitmap = withContext(Dispatchers.IO) { loadBitmap(file, MAX_DECODE_SIDE) }
                photoView.setImageBitmap(bitmap)
                photoView.visibility = View.VISIBLE

                val start = System.currentTimeMillis()
                val blocks = ReceiptOcr.recognize(this@MainActivity, bitmap)
                val elapsed = System.currentTimeMillis() - start
                val receipt = ReceiptParser.parse(blocks)

                showReceipt(receipt)
                photoView.setItems(receipt.items)
                legendText.visibility = if (receipt.items.isEmpty()) View.GONE else View.VISIBLE
                setBusy(false, if (blocks.isEmpty()) getString(R.string.no_text) else "Done in $elapsed ms")
            } catch (e: Exception) {
                setBusy(false, "Error: ${e.message}")
            }
        }
    }

    private fun showReceipt(receipt: Receipt) {
        val currency = receipt.currency?.let { " $it" } ?: ""
        summaryText.text = "Total: ${receipt.total?.let { formatPrice(it) + currency } ?: "not found"}"
        linesText.text = buildString {
            appendLine("ITEMS (${receipt.items.size})")
            receipt.items.forEach { appendLine("${it.name.padEnd(26)} ${formatPrice(it.price)}$currency") }
        }
    }

    private fun setBusy(busy: Boolean, status: String) {
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        takePhotoButton.isEnabled = !busy
        pickPhotoButton.isEnabled = !busy
        statusText.text = status
    }

    private fun formatPrice(value: Double) = String.format(Locale.US, "%.2f", value)

    companion object {
        private const val KEY_PHOTO_PATH = "photo_path"

        /** Decode size limit: avoids out-of-memory errors with 12+ MP camera photos */
        private const val MAX_DECODE_SIDE = 2048

        /** Decodes a downsampled bitmap and applies the EXIF rotation set by the camera. */
        fun loadBitmap(file: File, maxSide: Int): Bitmap {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)

            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= maxSide) sampleSize *= 2

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
                ?: error("Could not read the photo")

            val rotation = when (ExifInterface(file.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rotation == 0f) return bitmap

            val matrix = Matrix().apply { postRotate(rotation) }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                .also { if (it !== bitmap) bitmap.recycle() }
        }
    }
}
