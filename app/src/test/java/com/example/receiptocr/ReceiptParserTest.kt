package com.example.receiptocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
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

    private fun List<ReceiptItem>.withoutBoxes() = map { it.copy(nameBox = null, priceBox = null) }

    private fun OcrLine.box() = Box(left, top, right, bottom)

    /** Checks that each item is boxed on the blocks holding its label and its price, within [tolerance] px. */
    private fun assertBoxedOn(blocks: List<OcrLine>, items: List<ReceiptItem>, labels: List<String>, prices: List<String>, tolerance: Int = 0) {
        fun near(want: Box, got: Box?) = got != null && abs(want.left - got.left) <= tolerance &&
            abs(want.top - got.top) <= tolerance && abs(want.right - got.right) <= tolerance &&
            abs(want.bottom - got.bottom) <= tolerance
        assertEquals(labels.size, items.size)
        items.forEachIndexed { i, item ->
            val label = blocks.single { it.text == labels[i] }.box()
            val price = blocks.single { it.text == prices[i] }.box()
            assertTrue("${item.name}: name box ${item.nameBox}, want $label", near(label, item.nameBox))
            assertTrue("${item.name}: price box ${item.priceBox}, want $price", near(price, item.priceBox))
        }
    }

    private val frenchLabels = listOf("LAIT DEMI ECREME 1L", "PAIN DE MIE", "BANANES 1KG")
    private val frenchPrices = listOf("1,15", "2,30", "1,99")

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
        assertEquals(frenchItems, receipt.items.withoutBoxes())
        assertEquals(4.44, receipt.total!!, 0.001)
        assertEquals(Currency.EUR, receipt.currency)
    }

    @Test
    fun `tilted photo keeps each price on its own line`() {
        for (degrees in listOf(-5.0, -3.0, 3.0, 5.0)) {
            val receipt = ReceiptParser.parse(tilt(frenchReceipt, degrees))
            assertEquals("tilt $degrees°", frenchItems, receipt.items.withoutBoxes())
            assertEquals(4.44, receipt.total!!, 0.001)
        }
    }

    @Test
    fun `upside-down receipt is read in the right order`() {
        val receipt = ReceiptParser.parse(turnUpsideDown(frenchReceipt))
        assertEquals(frenchItems, receipt.items.withoutBoxes())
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
        assertEquals(listOf(ReceiptItem("Dagens suppe", 65.00), ReceiptItem("0.42 Salat ENGANGS", 100.38)), receipt.items.withoutBoxes())
        assertEquals(165.38, receipt.total!!, 0.001)
        assertEquals(Currency.NOK, receipt.currency)
    }

    @Test
    fun `unit price in parentheses is removed from the name, even when partly misread`() {
        val misreads = listOf("(@239,00)", "(@239,00", "(@23900)", "(239,00)")
        for (label in misreads.map { "0,56 Salat /varmrett ENGANGS $it" }) {
            val receipt = ReceiptParser.parse(layout(label to "134,80", "Total:" to "134,80"))
            assertEquals(label, listOf(ReceiptItem("0.56 Salat /varmrett ENGANGS", 134.80)), receipt.items.withoutBoxes())
        }
    }

    @Test
    fun `price followed by a misread euro sign is still a price`() {
        val receipt = ReceiptParser.parse(layout("Céleri" to "1,05 毛", "A PAYER" to "1,05 毛"))
        assertEquals(listOf(ReceiptItem("Céleri", 1.05)), receipt.items.withoutBoxes())
        assertEquals(1.05, receipt.total!!, 0.001)
        assertEquals(Currency.EUR, receipt.currency)
    }

    @Test
    fun `price with a space after the decimal comma is still a price`() {
        val receipt = ReceiptParser.parse(layout("LAIT DEMI ECREME 1L" to "1, 15", "TOTAL" to "1, 15 EUR"))
        assertEquals(listOf(ReceiptItem("LAIT DEMI ECREME 1L", 1.15)), receipt.items.withoutBoxes())
        assertEquals(1.15, receipt.total!!, 0.001)
    }

    @Test
    fun `currency prefix kr is not part of the name`() {
        val receipt = ReceiptParser.parse(layout("Kaffe stor" to "kr 32,00", "Å betale" to "kr 32,00"))
        assertEquals(listOf(ReceiptItem("Kaffe stor", 32.00)), receipt.items.withoutBoxes())
        assertEquals(32.00, receipt.total!!, 0.001)
        assertEquals(Currency.NOK, receipt.currency)
    }

    @Test
    fun `text without prices gives no items, no total and no currency`() {
        val receipt = ReceiptParser.parse(layout("Shopping list", "- milk", "- eggs"))
        assertEquals(emptyList<ReceiptItem>(), receipt.items.withoutBoxes())
        assertNull(receipt.total)
        assertNull(receipt.currency)
        assertNull(ReceiptParser.parse(emptyList()).total)
    }

    @Test
    fun `items are boxed on their label and price blocks`() {
        assertBoxedOn(frenchReceipt, ReceiptParser.parse(frenchReceipt).items, frenchLabels, frenchPrices)
    }

    @Test
    fun `boxes are in photo coordinates on tilted and upside-down receipts`() {
        for (degrees in listOf(-5.0, 5.0)) {
            val blocks = tilt(frenchReceipt, degrees)
            assertBoxedOn(blocks, ReceiptParser.parse(blocks).items, frenchLabels, frenchPrices, tolerance = 1)
        }
        val blocks = turnUpsideDown(frenchReceipt)
        assertBoxedOn(blocks, ReceiptParser.parse(blocks).items, frenchLabels, frenchPrices, tolerance = 1)
    }

    @Test
    fun `price half a line off its label is boxed where it is printed`() {
        val blocks = layout("Dagens suppe" to "65,00", "Kaffe" to "32,00", "Total:" to "97,00", priceOffset = -0.45 * lineSpacing)
        assertBoxedOn(blocks, ReceiptParser.parse(blocks).items, listOf("Dagens suppe", "Kaffe"), listOf("65,00", "32,00"))
    }

    @Test
    fun `label and price read as one block are split between the two boxes`() {
        val block = block("PAIN DE MIE   2,30", 300.0, 100.0)   // 18 characters, 15 px each
        val item = ReceiptParser.parse(listOf(block)).items.single()
        assertEquals(Box(block.left, block.top, block.left + 11 * 15, block.bottom), item.nameBox)
        assertEquals(Box(block.left + 14 * 15, block.top, block.right, block.bottom), item.priceBox)
    }
}
