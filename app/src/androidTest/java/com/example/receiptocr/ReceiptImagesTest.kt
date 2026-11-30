package com.example.receiptocr

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.util.Locale

/**
 * Runs the real OCR + parser on every photo in receipts_tests/ (packaged as test assets) and
 * compares the result with receipts_tests/expected_results.md.
 *
 * Run on a device or emulator with: ./gradlew connectedAndroidTest
 * The OCR blocks of each image are logged under the tag "ReceiptImagesTest".
 */
@RunWith(Parameterized::class)
class ReceiptImagesTest(private val name: String, private val assetPath: String) {

    companion object {
        private const val TAG = "ReceiptImagesTest"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun images(): List<Array<String>> {
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            return listOf("real", "synthetics").flatMap { dir ->
                assets.list(dir).orEmpty().filter { it.endsWith(".jpg") }.sorted()
                    .map { arrayOf(it.substringBeforeLast('.'), "$dir/$it") }
            }
        }

        /** Section name → its lines ("- name - price CUR" and "Total ..."), whitespace normalized. */
        private val expected: Map<String, List<String>> by lazy {
            val text = InstrumentationRegistry.getInstrumentation().context.assets
                .open("expected_results.md").bufferedReader().use { it.readText() }
            val sections = mutableMapOf<String, MutableList<String>>()
            var current: MutableList<String>? = null
            for (raw in text.lines()) {
                val line = raw.trim().replace(Regex("""\s+"""), " ")
                when {
                    line.startsWith("## ") -> current = mutableListOf<String>().also { sections[line.removePrefix("## ")] = it }
                    line.startsWith("- ") || line.startsWith("Total ") -> current?.add(line)
                }
            }
            sections
        }

        /** Formats a parsed receipt the way expected_results.md writes it. */
        fun format(receipt: Receipt): List<String> {
            val currency = receipt.currency?.let { " $it" } ?: ""
            fun price(value: Double) = String.format(Locale.US, "%.2f", value) + currency
            return receipt.items.map { "- ${it.name} - ${price(it.price)}" } +
                ("Total " + (receipt.total?.let(::price) ?: "none"))
        }
    }

    @Test
    fun matchesExpectedResult() = runBlocking {
        val want = expected[name] ?: error("No section \"## $name\" in expected_results.md")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext

        val file = File(context.cacheDir, "test-receipt.jpg")
        instrumentation.context.assets.open(assetPath).use { input -> file.outputStream().use { input.copyTo(it) } }
        val bitmap = MainActivity.loadBitmap(file, 2048)
        val blocks = ReceiptOcr.recognize(context, bitmap)
        blocks.forEach {
            Log.i(TAG, "$name block: \"${it.text}\" box=${it.left},${it.top},${it.right},${it.bottom} " +
                "angle=${"%.1f".format(Locale.US, it.angle)} upsideDown=${it.upsideDown}")
        }
        val receipt = ReceiptParser.parse(blocks)
        receipt.rows.forEach { Log.i(TAG, "$name row: $it") }

        assertEquals(want.joinToString("\n"), format(receipt).joinToString("\n"))
    }
}
