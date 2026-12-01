package com.example.receiptocr

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Currency { EUR, NOK }

data class ReceiptItem(val name: String, val price: Double)

data class Receipt(
    val total: Double?,
    /** Guessed from the receipt's language: EUR for French, NOK for Norwegian. */
    val currency: Currency?,
    val items: List<ReceiptItem>,
    /** The text rows the parser worked from, top to bottom (for debugging). */
    val rows: List<String>,
)

/**
 * Turns raw OCR blocks into receipt fields with simple rules.
 * Supports French (EUR) and Norwegian (NOK) receipts; tune the keyword regexes for other stores.
 */
object ReceiptParser {

    // PP-OCRv6 sometimes puts a space after the decimal separator: "1, 15"
    private const val AMOUNT = """-?\d{1,6}[.,] ?\d{2}"""
    private const val CURRENCY = """(?:€|EUR|NOK|KR)"""

    // Models without "€" (e.g. PP-OCRv3) read it as some other symbol (e.g. "毛"): accept one such character
    private const val JUNK = """[^\x00-\x7FÀ-ɏ]"""

    // A price at the end of a row: "1,20", "12.50 €", "-3,00 EUR", "kr 45,00"
    // (not a unit price such as "(@239,00", even when the OCR dropped the closing parenthesis)
    private val priceRegex = Regex("""(?:$CURRENCY\s*)?(?<![(@\d])($AMOUNT)\s*$CURRENCY?\s*$JUNK?\s*$""", RegexOption.IGNORE_CASE)

    // A row holding nothing but a price: the right-hand column, read separately from its label
    private val priceOnlyRegex = Regex("""^\s*(?:$CURRENCY\s*)?$AMOUNT\s*$CURRENCY?\s*$JUNK?\s*$""", RegexOption.IGNORE_CASE)

    private val totalRegex = Regex(
        """\b(TOTAL|TOTALT|TTC|A PAYER|À PAYER|MONTANT|BETALE|SUM)\b""",
        RegexOption.IGNORE_CASE,
    )

    // Rows with a total keyword that are not the amount paid
    private val notTotalRegex = Regex("""\b(SOUS[- ]?TOTAL|SUB[- ]?TOTAL|TVA|MVA|HT|NETTO)\b""", RegexOption.IGNORE_CASE)

    // The item list ends at the first total or subtotal
    private val endOfItemsRegex = Regex("""\b(SUB[- ]?TOTAL)\b""", RegexOption.IGNORE_CASE)

    // Rows ending with a price that are not products
    private val notItemRegex = Regex(
        """\b(TOTAL|TOTALT|SOUS[- ]TOTAL|SUBTOTAL|TVA|VAT|TAX|MVA|HT|TTC|RENDU|CHANGE|VEKSEL|ESPECES|CASH|""" +
            """KONTANT|CB|CARTE|CARD|BANKKORT|VIPPS|REMISE|RABATT)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val separatorRegex = Regex("""^[-=_*.\s]+$""")

    // Unit price in parentheses, as in "0,56 Salat (@239,00)"; the OCR may drop the comma or the ")"
    private val unitPriceRegex = Regex("""\(\s*@[^)]*\)?|\([^)]*?\d[.,]\d{2}\)?""")
    private val decimalCommaRegex = Regex("""(\d),(\d)""")

    private val nokHints = Regex(
        """\b(NOK|KR|MVA|TOTALT|KVITTERING|SALGSKVITTERING|BETALT|BETALE|VEKSEL|BANKAXEPT|BANKKORT|VIPPS|""" +
            """ORG\.? ?NR|KONTANT|RABATT)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val eurHints = Regex(
        """€|\b(EUR|TVA|TTC|PAYER|REMISE|SOUS[- ]TOTAL|ESPECES|CB|MONTANT|RENDU|CARTE)\b|[éèà]""",
        RegexOption.IGNORE_CASE,
    )

    /** A row of blocks that sit on the same horizontal line, ordered left to right. */
    private class Row(val blocks: List<OcrLine>) {
        val centerY = blocks.map { it.centerY }.average()
        val height = blocks.maxOf { it.height }
        val left = blocks.minOf { it.left }
        val text = blocks.sortedBy { it.left }.joinToString("  ") { it.text }
    }

    fun parse(blocks: List<OcrLine>): Receipt {
        val rows = groupRows(normalize(blocks))
        val currency = detectCurrency(rows)

        // The last "TOTAL ... 23,45" row is usually the amount actually paid
        val total = rows.lastOrNull { totalRegex.containsMatchIn(it) && !notTotalRegex.containsMatchIn(it) && priceRegex.containsMatchIn(it) }
            ?.let { parsePrice(it) }

        // Items are the rows ending with a positive price, above the first total row
        val firstTotalIndex = rows.indexOfFirst { totalRegex.containsMatchIn(it) || endOfItemsRegex.containsMatchIn(it) }
            .let { if (it < 0) rows.size else it }
        val items = rows.take(firstTotalIndex)
            .filterNot { notItemRegex.containsMatchIn(it) }
            .mapNotNull { row ->
                val match = priceRegex.find(row) ?: return@mapNotNull null
                val price = parsePrice(row)?.takeIf { it > 0 } ?: return@mapNotNull null
                val name = cleanName(row.substring(0, match.range.first))
                if (name.count { it.isLetter() } < 2) null else ReceiptItem(name, price)
            }

        return Receipt(total, currency, items, rows)
    }

    /**
     * Puts the blocks in a frame where the receipt is upright with horizontal text rows:
     * undoes the photo's tilt, and turns it 180° if most text was read upside down.
     */
    internal fun normalize(blocks: List<OcrLine>): List<OcrLine> {
        if (blocks.isEmpty()) return blocks
        // Wide blocks give a reliable baseline angle; fold angles into (-90°, 90°]
        val skew = blocks.filter { it.width > 2 * it.height }
            .map { ((it.angle + 90) % 180 + 180) % 180 - 90 }
            .median() ?: 0.0
        val rad = Math.toRadians(skew)
        val upsideDown = blocks.sumOf { if (it.upsideDown) it.text.length else 0 } * 2 >
            blocks.sumOf { it.text.length }
        val sign = if (upsideDown) -1 else 1

        return blocks.map { b ->
            // Rotate the center by -skew around the origin; keep the box size
            val cx = sign * (b.centerX * cos(rad) + b.centerY * sin(rad))
            val cy = sign * (-b.centerX * sin(rad) + b.centerY * cos(rad))
            b.copy(
                left = (cx - b.width / 2.0).roundToInt(),
                right = (cx + b.width / 2.0).roundToInt(),
                top = (cy - b.height / 2.0).roundToInt(),
                bottom = (cy + b.height / 2.0).roundToInt(),
                angle = 0.0,
                upsideDown = false,
            )
        }
    }

    /** Merges blocks that sit on the same horizontal line, then re-attaches prices to their labels. */
    internal fun groupRows(blocks: List<OcrLine>): List<String> {
        val groups = mutableListOf<MutableList<OcrLine>>()
        for (block in blocks.sortedBy { it.centerY }) {
            val group = groups.lastOrNull()
            if (group != null && abs(block.centerY - group.map { it.centerY }.average()) < group.map { it.height }.average() * 0.5) {
                group += block
            } else {
                groups += mutableListOf(block)
            }
        }
        return pairOrphanPrices(groups.map(::Row))
    }

    /**
     * Some receipts print amounts half a line above or below their label, so they end up in a row of
     * their own. Pairs each price-only row with the next unpaired label row within one line height,
     * keeping the top-to-bottom order of both columns.
     */
    private fun pairOrphanPrices(rows: List<Row>): List<String> {
        fun isPriceOnly(r: Row) = priceOnlyRegex.matches(r.text)
        fun isLabelOnly(r: Row) = !priceRegex.containsMatchIn(r.text) && !separatorRegex.matches(r.text) &&
            r.text.any { it.isLetter() }

        val priceForLabel = mutableMapOf<Int, Int>()
        var lastLabel = -1
        for (p in rows.indices) {
            if (!isPriceOnly(rows[p])) continue
            val label = (lastLabel + 1 until rows.size).firstOrNull { l ->
                isLabelOnly(rows[l]) && rows[l].left < rows[p].left &&
                    abs(rows[l].centerY - rows[p].centerY) < maxOf(rows[l].height, rows[p].height)
            } ?: continue
            priceForLabel[label] = p
            lastLabel = label
        }

        val pairedPrices = priceForLabel.values.toSet()
        return rows.indices
            .filter { it !in pairedPrices }
            .map { i -> priceForLabel[i]?.let { p -> rows[i].text + "  " + rows[p].text } ?: rows[i].text }
    }

    internal fun detectCurrency(rows: List<String>): Currency? {
        val text = rows.joinToString("\n")
        val nok = nokHints.findAll(text).count()
        val eur = eurHints.findAll(text).count()
        return when {
            nok > eur -> Currency.NOK
            eur > nok -> Currency.EUR
            else -> null
        }
    }

    private fun cleanName(label: String): String = label
        .replace(unitPriceRegex, " ")
        .replace(decimalCommaRegex, "$1.$2")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '-', ':')

    private fun parsePrice(row: String): Double? =
        priceRegex.find(row)?.groupValues?.get(1)?.replace(',', '.')?.replace(" ", "")?.toDoubleOrNull()

    private fun List<Double>.median(): Double? = if (isEmpty()) null else sorted()[size / 2]
}
