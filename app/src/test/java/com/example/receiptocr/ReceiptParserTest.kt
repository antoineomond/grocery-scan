package com.example.receiptocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class ReceiptParserTest {

    private val lineHeight = 30
    private val lineSpacing = 48

    /** A text block centered on (cx, cy), about 15 px per character wide. */
    private fun block(text: String, cx: Double, cy: Double, angle: Double = 0.0, upsideDown: Boolean = false): OcrLine {
        val w = text.length * 15
        return OcrLine(
            text = text,
            left = (cx - w / 2.0).roundToInt(), right = (cx + w / 2.0).roundToInt(),
            top = (cy - lineHeight / 2.0).roundToInt(), bottom = (cy + lineHeight / 2.0).roundToInt(),
            angle = angle, upsideDown = upsideDown,
        )
    }

    /**
     * Lays out a receipt: a String is a centered line, a Pair is a label on the left and a price
     * on the right, the price shifted down by [priceOffset] px.
     */
    private fun layout(vararg lines: Any, priceOffset: Double = 0.0): List<OcrLine> =
        lines.flatMapIndexed { i, line ->
            val y = 100.0 + i * lineSpacing
            when (line) {
                is Pair<*, *> -> {
                    val label = line.first as String
                    val price = line.second as String
                    listOf(block(label, 40 + label.length * 7.5, y), block(price, 680 - price.length * 7.5, y + priceOffset))
                }
                else -> listOf(block(line as String, 360.0, y))
            }
        }

    /** Rotates the blocks around the origin by [degrees], as in a photo taken at an angle. */
    private fun tilt(blocks: List<OcrLine>, degrees: Double): List<OcrLine> {
        val rad = Math.toRadians(degrees)
        return blocks.map { b ->
            val cx = b.centerX * cos(rad) - b.centerY * sin(rad)
            val cy = b.centerX * sin(rad) + b.centerY * cos(rad)
            block(b.text, cx, cy, angle = degrees)
        }
    }

    /** Turns the page by 180°; the engine still reads each block's text the right way up. */
    private fun turnUpsideDown(blocks: List<OcrLine>): List<OcrLine> =
        blocks.map { b -> block(b.text, 1000 - b.centerX, 2000 - b.centerY, upsideDown = true) }

    private val frenchReceipt = layout(
        "SUPERMARCHE DU CENTRE",
        "LAIT DEMI ECREME 1L" to "1,15",
        "PAIN DE MIE" to "2,30",
        "BANANES 1KG" to "1,99",
        "REMISE FIDELITE" to "-1,00",
        "SOUS-TOTAL" to "4,44",
        "TOTAL" to "4,44 EUR",
        "CB" to "4,44",
        "TVA 5,5%" to "0,23",
    )
    private val frenchItems = listOf(
        ReceiptItem("LAIT DEMI ECREME 1L", 1.15),
        ReceiptItem("PAIN DE MIE", 2.30),
        ReceiptItem("BANANES 1KG", 1.99),
    )

    @Test
    fun `extracts items and total, without discounts or payment lines`() {
        val receipt = ReceiptParser.parse(frenchReceipt)
        assertEquals(frenchItems, receipt.items)
        assertEquals(4.44, receipt.total!!, 0.001)
        assertEquals(Currency.EUR, receipt.currency)
    }

    @Test
    fun `tilted photo keeps each price on its own line`() {
        for (degrees in listOf(-5.0, -3.0, 3.0, 5.0)) {
            val receipt = ReceiptParser.parse(tilt(frenchReceipt, degrees))
            assertEquals("tilt $degrees°", frenchItems, receipt.items)
            assertEquals(4.44, receipt.total!!, 0.001)
        }
    }

    @Test
    fun `upside-down receipt is read in the right order`() {
        val receipt = ReceiptParser.parse(turnUpsideDown(frenchReceipt))
        assertEquals(frenchItems, receipt.items)
        assertEquals(4.44, receipt.total!!, 0.001)
    }

    @Test
    fun `prices printed half a line off their labels are paired in order`() {
        val blocks = layout(
            "Salgskvittering",
            "-----------------------------",
            "Dagens suppe" to "65,00",
            "0,42 Salat ENGANGS (@239,00)" to "100,38",
            "-----------------------------",
            "Subtotal:" to "165,38",
            "Mva (0%)" to "0,00",
            "Netto totalt" to "165,38",
            "Betalingsterminal" to "165,38",
            "Totalt betalt" to "165,38",
            "Veksel" to "0,00",
            "Total:" to "165,38",
            priceOffset = -0.45 * lineSpacing,
        )
        val receipt = ReceiptParser.parse(blocks)
        assertEquals(listOf(ReceiptItem("Dagens suppe", 65.00), ReceiptItem("0.42 Salat ENGANGS", 100.38)), receipt.items)
        assertEquals(165.38, receipt.total!!, 0.001)
        assertEquals(Currency.NOK, receipt.currency)
    }

    @Test
    fun `unit price in parentheses is removed from the name, even when partly misread`() {
        val misreads = listOf("(@239,00)", "(@239,00", "(@23900)", "(239,00)")
        for (label in misreads.map { "0,56 Salat /varmrett ENGANGS $it" }) {
            val receipt = ReceiptParser.parse(layout(label to "134,80", "Total:" to "134,80"))
            assertEquals(label, listOf(ReceiptItem("0.56 Salat /varmrett ENGANGS", 134.80)), receipt.items)
        }
    }

    @Test
    fun `price followed by a misread euro sign is still a price`() {
        val receipt = ReceiptParser.parse(layout("Céleri" to "1,05 毛", "A PAYER" to "1,05 毛"))
        assertEquals(listOf(ReceiptItem("Céleri", 1.05)), receipt.items)
        assertEquals(1.05, receipt.total!!, 0.001)
        assertEquals(Currency.EUR, receipt.currency)
    }

    @Test
    fun `price with a space after the decimal comma is still a price`() {
        val receipt = ReceiptParser.parse(layout("LAIT DEMI ECREME 1L" to "1, 15", "TOTAL" to "1, 15 EUR"))
        assertEquals(listOf(ReceiptItem("LAIT DEMI ECREME 1L", 1.15)), receipt.items)
        assertEquals(1.15, receipt.total!!, 0.001)
    }

    @Test
    fun `currency prefix kr is not part of the name`() {
        val receipt = ReceiptParser.parse(layout("Kaffe stor" to "kr 32,00", "Å betale" to "kr 32,00"))
        assertEquals(listOf(ReceiptItem("Kaffe stor", 32.00)), receipt.items)
        assertEquals(32.00, receipt.total!!, 0.001)
        assertEquals(Currency.NOK, receipt.currency)
    }

    @Test
    fun `text without prices gives no items, no total and no currency`() {
        val receipt = ReceiptParser.parse(layout("Shopping list", "- milk", "- eggs"))
        assertEquals(emptyList<ReceiptItem>(), receipt.items)
        assertNull(receipt.total)
        assertNull(receipt.currency)
        assertNull(ReceiptParser.parse(emptyList()).total)
    }
}
