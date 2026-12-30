package com.thanksplay.oldnetplay

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.widget.ImageView

class SafeImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ImageView(context, attrs, defStyleAttr) {

    override fun onDraw(canvas: Canvas) {
        try {
            super.onDraw(canvas)
        } catch (e: RuntimeException) {
            if (e.message?.contains("recycled bitmap") == true) {
                android.util.Log.w("SafeImageView", "Attempted to draw recycled bitmap, skipping")
                setImageDrawable(null)
            } else {
                throw e
            }
        }
    }
}
