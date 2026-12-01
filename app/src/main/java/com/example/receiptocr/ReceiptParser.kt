package com.example.receiptocr

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Currency { EUR, NOK }

/** An axis-aligned rectangle in the pixels of the image given to the OCR. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun union(other: Box) = Box(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
}

data class ReceiptItem(
    val name: String,
    val price: Double,
    /** Where the item's label and its price were read in the photo (null when not built from OCR blocks). */
    val nameBox: Box? = null,
    val priceBox: Box? = null,
)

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

    /** A row of blocks (in the upright frame) that sit on the same horizontal line, in reading order. */
    private class Row(val blocks: List<OcrLine>) {
        val centerY = blocks.map { it.centerY }.average()
        val height = blocks.maxOf { it.height }
        val left = blocks.minOf { it.left }
        val text = blocks.joinToString("  ") { it.text }
    }

    /** Turns the receipt upright: undoes a tilt of [skew] degrees, then turns it 180° if [flip]. */
    private class Upright(skew: Double, flip: Boolean) {
        private val cos = cos(Math.toRadians(skew))
        private val sin = sin(Math.toRadians(skew))
        private val sign = if (flip) -1 else 1

        /** Moves the block's center into the upright frame; keeps its size. */
        fun apply(b: OcrLine): OcrLine {
            val cx = sign * (b.centerX * cos + b.centerY * sin)
            val cy = sign * (-b.centerX * sin + b.centerY * cos)
            return b.copy(
                left = (cx - b.width / 2.0).roundToInt(),
                right = (cx + b.width / 2.0).roundToInt(),
                top = (cy - b.height / 2.0).roundToInt(),
                bottom = (cy + b.height / 2.0).roundToInt(),
                angle = 0.0,
                upsideDown = false,
            )
        }

        /** The inverse of [apply] for an upright rectangle centered on ([cx], [cy]): its box in the image. */
        fun toImage(cx: Double, cy: Double, width: Double, height: Double): Box {
            val x = sign * (cx * cos - cy * sin)
            val y = sign * (cx * sin + cy * cos)
            return Box(
                (x - width / 2).roundToInt(), (y - height / 2).roundToInt(),
                (x + width / 2).roundToInt(), (y + height / 2).roundToInt(),
            )
        }
    }

    fun parse(blocks: List<OcrLine>): Receipt {
        val upright = upright(blocks)
        val rows = groupRows(blocks.map(upright::apply))
        val rowTexts = rows.map { it.text }
        val currency = detectCurrency(rowTexts)

        // The last "TOTAL ... 23,45" row is usually the amount actually paid
        val total = rowTexts.lastOrNull { totalRegex.containsMatchIn(it) && !notTotalRegex.containsMatchIn(it) && priceRegex.containsMatchIn(it) }
            ?.let { parsePrice(it) }

        // Items are the rows ending with a positive price, above the first total row
        val firstTotalIndex = rowTexts.indexOfFirst { totalRegex.containsMatchIn(it) || endOfItemsRegex.containsMatchIn(it) }
            .let { if (it < 0) rows.size else it }
        val items = rows.take(firstTotalIndex)
            .filterNot { notItemRegex.containsMatchIn(it.text) }
            .mapNotNull { row ->
                val match = priceRegex.find(row.text) ?: return@mapNotNull null
                val price = parsePrice(row.text)?.takeIf { it > 0 } ?: return@mapNotNull null
                val name = cleanName(row.text.substring(0, match.range.first))
                if (name.count { it.isLetter() } < 2) return@mapNotNull null
                ReceiptItem(
                    name, price,
                    nameBox = boxOf(row, 0 until match.range.first, upright),
                    priceBox = boxOf(row, match.range, upright),
                )
            }

        return Receipt(total, currency, items, rowTexts)
    }

    /**
     * Finds how the photo is turned: the tilt of the text rows, and whether it is upside down
     * (most text was read upside down).
     */
    private fun upright(blocks: List<OcrLine>): Upright {
        // Wide blocks give a reliable baseline angle; fold angles into (-90°, 90°]
        val skew = blocks.filter { it.width > 2 * it.height }
            .map { ((it.angle + 90) % 180 + 180) % 180 - 90 }
            .median() ?: 0.0
        val flip = blocks.sumOf { if (it.upsideDown) it.text.length else 0 } * 2 >
            blocks.sumOf { it.text.length }
        return Upright(skew, flip)
    }

    /**
     * The image box around the characters [range] of [row]'s text (surrounding spaces and dashes ignored).
     * A block only partly in the range (e.g. "PAIN 2,30" read as one block) is cut in proportion to
     * its characters, which is close enough for receipt fonts.
     */
    private fun boxOf(row: Row, range: IntRange, upright: Upright): Box? {
        val text = row.text
        var first = range.first
        var last = minOf(range.last, text.lastIndex)
        while (first <= last && (text[first].isWhitespace() || text[first] in "-:")) first++
        while (last >= first && (text[last].isWhitespace() || text[last] in "-:")) last--
        if (first > last) return null

        var start = 0   // index of the block's first character in the row text
        var box: Box? = null
        for (b in row.blocks) {
            val from = maxOf(first, start) - start
            val to = minOf(last + 1, start + b.text.length) - start
            if (from < to) {
                val w = b.width.toDouble() / b.text.length
                val part = upright.toImage(b.left + (from + to) * w / 2, b.centerY, (to - from) * w, b.height.toDouble())
                box = box?.union(part) ?: part
            }
            start += b.text.length + 2   // the "  " between blocks
        }
        return box
    }

    /** Merges blocks that sit on the same horizontal line, then re-attaches prices to their labels. */
    private fun groupRows(blocks: List<OcrLine>): List<Row> {
        val groups = mutableListOf<MutableList<OcrLine>>()
        for (block in blocks.sortedBy { it.centerY }) {
            val group = groups.lastOrNull()
            if (group != null && abs(block.centerY - group.map { it.centerY }.average()) < group.map { it.height }.average() * 0.5) {
                group += block
            } else {
                groups += mutableListOf(block)
            }
        }
        return pairOrphanPrices(groups.map { Row(it.sortedBy { b -> b.left }) })
    }

    /**
     * Some receipts print amounts half a line above or below their label, so they end up in a row of
     * their own. Pairs each price-only row with the next unpaired label row within one line height,
     * keeping the top-to-bottom order of both columns.
     */
    private fun pairOrphanPrices(rows: List<Row>): List<Row> {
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
            .map { i -> priceForLabel[i]?.let { p -> Row(rows[i].blocks + rows[p].blocks) } ?: rows[i] }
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
