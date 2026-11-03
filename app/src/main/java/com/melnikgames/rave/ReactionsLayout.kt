package com.melnikgames.rave
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
class ReactionsLayout @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : ViewGroup(ctx, attrs) {
    var alignEnd = false
    init {
        clipChildren = false
    }
    private val gap = (4 * ctx.resources.displayMetrics.density).toInt()
    private val rowWidths = ArrayList<Int>()
    private val rowHeights = ArrayList<Int>()
    private val rowOf = ArrayList<Int>()
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
        else MeasureSpec.getSize(wSpec)
        rowWidths.clear()
        rowHeights.clear()
        rowOf.clear()
        var rw = 0
        var rh = 0
        var widest = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.GONE) continue
            measureChild(c, wSpec, hSpec)
            val cw = c.measuredWidth
            val ch = c.measuredHeight
            if (rw > 0 && rw + gap + cw > maxW) {
                rowWidths.add(rw)
                rowHeights.add(rh)
                if (rw > widest) widest = rw
                rw = 0
                rh = 0
            }
            rw += (if (rw > 0) gap else 0) + cw
            if (ch > rh) rh = ch
            rowOf.add(rowWidths.size)
        }
        if (rw > 0) {
            rowWidths.add(rw)
            rowHeights.add(rh)
            if (rw > widest) widest = rw
        }
        var h = 0
        for (x in rowHeights) h += x
        if (rowHeights.size > 1) h += gap * (rowHeights.size - 1)
        setMeasuredDimension(resolveSize(widest, wSpec), resolveSize(h, hSpec))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        var k = 0
        var curRow = -1
        var x = 0
        var y = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.GONE) continue
            val row = rowOf.getOrNull(k) ?: 0
            k++
            if (row != curRow) {
                if (curRow >= 0) y += rowHeights[curRow] + gap
                curRow = row
                x = if (alignEnd) width - rowWidths[row] else 0
            }
            val top = y + (rowHeights[row] - c.measuredHeight) / 2
            c.layout(x, top, x + c.measuredWidth, top + c.measuredHeight)
            x += c.measuredWidth + gap
        }
    }
}
