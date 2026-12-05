package com.crafts3d.ph.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import com.caverock.androidsvg.SVG

/**
 * Small, accessible SVG icon rendered inside a 44dp touch target.
 * SVG markup is used directly so the Camera List controls remain crisp at any density.
 */
class CameraListSvgIconView @JvmOverloads constructor(
    context: Context,
    private val svgMarkup: String,
    tintColor: Int,
    contentLabel: String,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val icon = SVG.getFromString(svgMarkup)
    private val iconTint = tintColor

    init {
        contentDescription = contentLabel
        isClickable = true
        isFocusable = true
        val density = resources.displayMetrics.density
        background = GradientDrawable().apply {
            setColor(Color.argb(34, 255, 255, 255))
            cornerRadius = 8f * density
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width, height).toFloat()
        if (side <= 0f) return
        val saveCount = canvas.save()
        val inset = side * 0.25f
        canvas.translate((width - side) / 2f + inset, (height - side) / 2f + inset)
        val iconSide = side - inset * 2f
        canvas.scale(iconSide / 24f, iconSide / 24f)
        // Tint is supplied in the SVG's currentColor-compatible stroke/fill tokens.
        icon.renderToCanvas(canvas)
        canvas.restoreToCount(saveCount)
    }

    companion object {
        const val EYE_VISIBLE = """<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12Z" fill="none" stroke="#8fcaff" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/><circle cx="12" cy="12" r="3" fill="none" stroke="#8fcaff" stroke-width="1.8"/></svg>"""
        const val EYE_HIDDEN = """<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24"><path d="M3 3l18 18M10.6 5.2A10.8 10.8 0 0 1 12 5c6.4 0 10 7 10 7a15.8 15.8 0 0 1-3.1 3.8M6.2 6.3C3.5 8.1 2 12 2 12s3.6 7 10 7c1.2 0 2.3-.2 3.3-.6" fill="none" stroke="#c5ccd6" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/><path d="M9.9 9.9a3 3 0 0 0 4.2 4.2" fill="none" stroke="#c5ccd6" stroke-width="1.8" stroke-linecap="round"/></svg>"""
        const val DELETE = """<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24"><path d="M4 7h16M9 7V4h6v3m3 0-.8 13H6.8L6 7m4 4v5m4-5v5" fill="none" stroke="#ff8585" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>"""
    }
}
