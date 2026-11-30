package com.example.receiptocr

import kotlin.math.abs

data class ReceiptItem(val label: String, val price: Double)

data class Receipt(
    val total: Double?,
    val date: String?,
    val items: List<ReceiptItem>,
    val rows: List<String>,
)

/**
 * Turns raw OCR blocks into receipt fields with simple rules.
 * Tune the keyword regexes for the languages and stores you target.
 */
object ReceiptParser {

    // A price at the end of a row: "1,20", "12.50 €", "-3,00 EUR"
    private val priceRegex = Regex("""(-?\d{1,6}[.,]\d{2})\s*(€|EUR|E)?\s*$""", RegexOption.IGNORE_CASE)
    private val dateRegex = Regex("""\b(\d{1,2}[/.-]\d{1,2}[/.-](\d{4}|\d{2}))\b""")
    private val totalRegex = Regex("""\b(TOTAL|TTC|A PAYER|À PAYER|NET A PAYER|MONTANT)\b""", RegexOption.IGNORE_CASE)

    // Rows ending with a price that are not products
    private val notItemRegex = Regex(
        """\b(TOTAL|SOUS[- ]TOTAL|SUBTOTAL|TVA|VAT|TAX|HT|TTC|RENDU|CHANGE|ESPECES|CASH|CB|CARTE|CARD|REMISE)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** Merges blocks that sit on the same horizontal line, ordered left to right. */
    fun groupRows(blocks: List<OcrLine>): List<String> {
        val rows = mutableListOf<MutableList<OcrLine>>()
        for (block in blocks.sortedBy { it.centerY }) {
            val row = rows.lastOrNull()
            val rowCenter = row?.map { it.centerY }?.average()
            val rowHeight = row?.map { it.height }?.average()
            if (row != null && abs(block.centerY - rowCenter!!) < rowHeight!! * 0.5) {
                row += block
            } else {
                rows += mutableListOf(block)
            }
        }
        return rows.map { row -> row.sortedBy { it.left }.joinToString("  ") { it.text } }
    }

    fun parse(blocks: List<OcrLine>): Receipt {
        val rows = groupRows(blocks)

        // The last "TOTAL ... 23,45" row is usually the amount actually paid
        val total = rows.lastOrNull { totalRegex.containsMatchIn(it) && priceRegex.containsMatchIn(it) }
            ?.let { parsePrice(it) }

        val date = rows.firstNotNullOfOrNull { dateRegex.find(it)?.groupValues?.get(1) }

        // Items are the rows ending with a price, above the first total row
        val firstTotalIndex = rows.indexOfFirst { totalRegex.containsMatchIn(it) }
            .let { if (it < 0) rows.size else it }
        val items = rows.take(firstTotalIndex)
            .filterNot { notItemRegex.containsMatchIn(it) }
            .mapNotNull { row ->
                val match = priceRegex.find(row) ?: return@mapNotNull null
                val label = row.substring(0, match.range.first).trim()
                val price = parsePrice(row) ?: return@mapNotNull null
                if (label.length < 2) null else ReceiptItem(label, price)
            }

        return Receipt(total, date, items, rows)
    }

    private fun parsePrice(row: String): Double? =
        priceRegex.find(row)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
}
