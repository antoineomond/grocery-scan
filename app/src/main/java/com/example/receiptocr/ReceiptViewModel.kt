package com.example.receiptocr

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** What the screen shows. [photo] is set as soon as it is decoded, [receipt] once it has been read. */
data class UiState(
    val busy: Boolean = false,
    val status: String = "",
    val photo: Bitmap? = null,
    val receipt: Receipt? = null,
)

/**
 * Loads the models and reads the receipts. Lives across screen rotations, so the result stays on
 * screen and a recognition still running when the phone is turned isn't restarted or lost.
 */
class ReceiptViewModel(app: Application) : AndroidViewModel(app) {

    private val loadingText = app.getString(R.string.loading_models)
    private val _state = MutableStateFlow(UiState(busy = true, status = loadingText))
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        // Load the models while the user frames the receipt
        viewModelScope.launch {
            ReceiptOcr.warmUp(app)
            // A photo may already be in progress (camera result delivered after process death)
            _state.update { if (it.status == loadingText) it.copy(busy = false, status = app.getString(R.string.hint)) else it }
        }
    }

    fun showMessage(text: String) = _state.update { it.copy(status = text) }

    /** Copies a picked image into the app cache, so it can be decoded and its EXIF read like a camera photo. */
    fun process(uri: Uri) {
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val file = withContext(Dispatchers.IO) {
                    val dir = File(app.cacheDir, "photos").apply { mkdirs() }
                    File(dir, "picked.jpg").also { out ->
                        val input = app.contentResolver.openInputStream(uri) ?: error("Could not open the image")
                        input.use { src -> out.outputStream().use { src.copyTo(it) } }
                    }
                }
                process(file)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, status = "Error: ${e.message}") }
            }
        }
    }

    fun process(file: File) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            _state.update { it.copy(busy = true, status = app.getString(R.string.processing), receipt = null) }
            try {
                val bitmap = withContext(Dispatchers.IO) { MainActivity.loadBitmap(file, MAX_DECODE_SIDE) }
                _state.update { it.copy(photo = bitmap) }

                val start = System.currentTimeMillis()
                val blocks = ReceiptOcr.recognize(app, bitmap)
                val elapsed = System.currentTimeMillis() - start
                val receipt = ReceiptParser.parse(blocks)

                val status = if (blocks.isEmpty()) app.getString(R.string.no_text) else "Done in $elapsed ms"
                _state.update { it.copy(busy = false, status = status, receipt = receipt) }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, status = "Error: ${e.message}") }
            }
        }
    }

    companion object {
        /** Decode size limit: avoids out-of-memory errors with 12+ MP camera photos */
        private const val MAX_DECODE_SIDE = 2048
    }
}
