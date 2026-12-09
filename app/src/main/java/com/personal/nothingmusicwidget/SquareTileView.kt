package com.personal.nothingmusicwidget

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout

/**
 * 1:1 Square card container used by the 2-column scrollable home grid.
 */
class SquareTileView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }
}
