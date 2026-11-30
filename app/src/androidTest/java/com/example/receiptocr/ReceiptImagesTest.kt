package com.example.receiptocr

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.io.File
import java.util.Locale

/**
 * Runs the real OCR + parser on every photo in receipts_tests/ (packaged as test assets) and
 * compares the result with receipts_tests/expected_results.yaml.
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

        /** "folder/name" → its expected lines, formatted like [format] so a failure shows a readable diff. */
        private val expected: Map<String, List<String>> by lazy {
            val yaml = Yaml(SafeConstructor(LoaderOptions()))
            val root = InstrumentationRegistry.getInstrumentation().context.assets
                .open("expected_results.yaml").use { yaml.load<Map<String, Map<String, Map<String, Any?>>>>(it) }
            root.flatMap { (dir, receipts) ->
                receipts.map { (name, fields) ->
                    @Suppress("UNCHECKED_CAST")
                    val items = (fields["items"] as List<Map<String, Any?>>? ?: emptyList()).map {
                        ReceiptItem(it["name"].toString(), (it["price"] as Number).toDouble())
                    }
                    "$dir/$name" to format(Receipt(
                        total = (fields["total"] as Number?)?.toDouble(),
                        currency = (fields["currency"] as String?)?.let(Currency::valueOf),
                        items = items,
                        rows = emptyList(),
                    ))
                }
            }.toMap()
        }

        /** Formats a receipt as one line per item plus a total line, to compare expected and actual. */
        fun format(receipt: Receipt): List<String> {
            val currency = receipt.currency?.let { " $it" } ?: ""
            fun price(value: Double) = String.format(Locale.US, "%.2f", value) + currency
            return receipt.items.map { "- ${it.name} - ${price(it.price)}" } +
                ("Total " + (receipt.total?.let(::price) ?: "none"))
        }
    }

    @Test
    fun matchesExpectedResult() = runBlocking {
        val key = assetPath.substringBeforeLast('.')
        val want = expected[key] ?: error("No entry for $key in expected_results.yaml")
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
