package com.example.receiptocr

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView

/**
 * Shows the receipt photo with a green box on each item name and a black box on each price.
 * The boxes are drawn over the view rather than into the bitmap, so no copy of the photo is made.
 */
class ReceiptImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatImageView(context, attrs) {

    private var items: List<ReceiptItem> = emptyList()
    private val rect = RectF()
    private val strokeWidth = 2 * resources.displayMetrics.density

    private val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(0, 200, 83)
        strokeWidth = this@ReceiptImageView.strokeWidth
    }
    private val pricePaint = Paint(namePaint).apply { color = Color.BLACK }

    /** Boxes the [items] of the photo shown, in its pixel coordinates; an empty list clears them. */
    fun setItems(items: List<ReceiptItem>) {
        this.items = items
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = (drawable as? BitmapDrawable)?.bitmap ?: return
        if (items.isEmpty() || bitmap.width == 0) return
        // The image matrix works in drawable units, which differ from pixels if the bitmap density does
        val scale = drawable.intrinsicWidth.toFloat() / bitmap.width
        for (item in items) {
            item.nameBox?.let { drawBox(canvas, it, scale, namePaint) }
            item.priceBox?.let { drawBox(canvas, it, scale, pricePaint) }
        }
    }

    /** Maps [box] from bitmap pixels to the view, with a little margin so the stroke doesn't cover the text. */
    private fun drawBox(canvas: Canvas, box: Box, scale: Float, paint: Paint) {
        rect.set(box.left * scale, box.top * scale, box.right * scale, box.bottom * scale)
        imageMatrix.mapRect(rect)
        rect.offset(paddingLeft.toFloat(), paddingTop.toFloat())
        rect.inset(-strokeWidth, -strokeWidth)
        canvas.drawRect(rect, paint)
    }
}
