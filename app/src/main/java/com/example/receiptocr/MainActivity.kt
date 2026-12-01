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
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val viewModel: ReceiptViewModel by viewModels()

    private lateinit var takePhotoButton: Button
    private lateinit var pickPhotoButton: Button
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var photoView: ReceiptImageView
    private lateinit var legendText: TextView
    private lateinit var summaryText: TextView
    private lateinit var linesText: TextView
    private var shownPhoto: Bitmap? = null

    /** File the camera app writes into. Kept across process death (common on low-end phones). */
    private var photoFile: File? = null

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val file = photoFile
        if (saved && file != null && file.length() > 0) viewModel.process(file)
    }

    // System photo picker; falls back to the file chooser on older Android versions
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.process(uri)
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

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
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
            viewModel.showMessage(getString(R.string.no_camera))
        }
    }

    private fun render(state: UiState) {
        setBusy(state.busy, state.status)
        if (state.photo !== shownPhoto) {
            shownPhoto = state.photo
            photoView.setImageBitmap(state.photo)
        }
        photoView.visibility = if (state.photo == null) View.GONE else View.VISIBLE

        val receipt = state.receipt
        photoView.setItems(receipt?.items.orEmpty())
        legendText.visibility = if (receipt?.items.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (receipt == null) {
            summaryText.text = ""
            linesText.text = ""
        } else {
            showReceipt(receipt)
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
