package com.crafts3d.ph.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.view.View
import kotlin.math.min

enum class GlossyIcon {
    EYE, EYE_OFF, LOCK, UNLOCK, COPY, DELETE, SEARCH, ADD, GROUP,
    SCENE_TREE, SHAPE_LIBRARY, CAMERA_RESET, SELECT, GLOBAL_AXIS,
    MOVE, ROTATE, SCALE, TRANSFORM, CLOSE, COLLAPSE
}

/** Small colored glass-like vector icon with a cyan pressed glow. */
class GlossyIconView(
    context: Context,
    val icon: GlossyIcon,
    description: String,
    private val iconColor: Int = Color.rgb(100, 210, 255)
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        contentDescription = description
        isClickable = true
        isFocusable = true
        minimumWidth = dp(32)
        minimumHeight = dp(32)
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val unit = min(width, height) * 0.20f
        if (isPressed) {
            paint.shader = RadialGradient(cx, cy, unit * 2.2f,
                intArrayOf(Color.argb(135, 0, 220, 255), Color.argb(0, 0, 190, 255)),
                null, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, unit * 2.2f, paint)
            paint.shader = null
        }
        val base = when (icon) {
            GlossyIcon.DELETE, GlossyIcon.EYE_OFF, GlossyIcon.CLOSE -> Color.rgb(255, 112, 125)
            GlossyIcon.LOCK -> Color.rgb(255, 190, 90)
            GlossyIcon.GROUP, GlossyIcon.COPY -> Color.rgb(170, 150, 255)
            GlossyIcon.ADD, GlossyIcon.MOVE, GlossyIcon.GLOBAL_AXIS -> Color.rgb(85, 225, 210)
            else -> iconColor
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.65f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.shader = LinearGradient(cx-unit, cy-unit, cx+unit, cy+unit,
            Color.WHITE, base, Shader.TileMode.CLAMP)
        drawSymbol(canvas, cx, cy, unit)
        paint.shader = null
        // Specular highlight gives the vector a glossy, raised finish.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(0.75f)
        paint.color = Color.argb(185, 255, 255, 255)
        canvas.drawArc(RectF(cx-unit*.48f, cy-unit*.78f, cx+unit*.48f, cy-unit*.20f), 205f, 125f, false, paint)
        if (isPressed) {
            paint.color = Color.rgb(90, 235, 255)
            paint.strokeWidth = dp(1.25f)
            canvas.drawCircle(cx, cy, unit*1.12f, paint)
        }
    }

    private fun drawSymbol(c: Canvas, x: Float, y: Float, u: Float) {
        paint.style = Paint.Style.STROKE
        when (icon) {
            GlossyIcon.EYE, GlossyIcon.EYE_OFF -> {
                path.reset(); path.moveTo(x-u,y); path.cubicTo(x-u*.35f,y-u*.82f,x+u*.35f,y-u*.82f,x+u,y)
                path.cubicTo(x+u*.35f,y+u*.82f,x-u*.35f,y+u*.82f,x-u,y); c.drawPath(path,paint)
                paint.style=Paint.Style.FILL; c.drawCircle(x,y,u*.22f,paint); paint.style=Paint.Style.STROKE
                if (icon==GlossyIcon.EYE_OFF) { c.drawLine(x-u*.85f,y+u*.85f,x+u*.85f,y-u*.85f,paint) }
            }
            GlossyIcon.LOCK, GlossyIcon.UNLOCK -> {
                val r=RectF(x-u*.48f,y-u*.72f,x+u*.48f,y+u*.22f)
                c.drawArc(r,180f,180f,false,paint)
                c.drawRoundRect(RectF(x-u*.66f,y-u*.12f,x+u*.66f,y+u*.78f),dp(2f),dp(2f),paint)
                if (icon==GlossyIcon.UNLOCK) c.drawLine(x+u*.30f,y-u*.48f,x+u*.65f,y-u*.15f,paint)
                else c.drawCircle(x,y+u*.28f,dp(1.5f),paint)
            }
            GlossyIcon.COPY -> {
                c.drawRoundRect(RectF(x-u*.48f,y-u*.55f,x+u*.42f,y+u*.48f),dp(2f),dp(2f),paint)
                c.drawRoundRect(RectF(x-u*.15f,y-u*.78f,x+u*.72f,y+u*.25f),dp(2f),dp(2f),paint)
            }
            GlossyIcon.DELETE -> {
                c.drawRoundRect(RectF(x-u*.52f,y-u*.42f,x+u*.52f,y+u*.78f),dp(2f),dp(2f),paint)
                c.drawLine(x-u*.72f,y-u*.62f,x+u*.72f,y-u*.62f,paint)
                c.drawLine(x-u*.25f,y-u*.82f,x+u*.25f,y-u*.82f,paint)
                c.drawLine(x-u*.18f,y-u*.18f,x-u*.18f,y+u*.5f,paint)
                c.drawLine(x+u*.18f,y-u*.18f,x+u*.18f,y+u*.5f,paint)
            }
            GlossyIcon.SEARCH -> {
                c.drawCircle(x-u*.12f,y-u*.12f,u*.55f,paint)
                c.drawLine(x+u*.28f,y+u*.28f,x+u*.78f,y+u*.78f,paint)
            }
            GlossyIcon.ADD -> {
                c.drawCircle(x,y,u*.78f,paint); c.drawLine(x-u*.48f,y,x+u*.48f,y,paint); c.drawLine(x,y-u*.48f,x,y+u*.48f,paint)
            }
            GlossyIcon.GROUP, GlossyIcon.SCENE_TREE -> {
                c.drawRoundRect(RectF(x-u*.78f,y-u*.62f,x-u*.12f,y-u*.02f),dp(2f),dp(2f),paint)
                c.drawRoundRect(RectF(x+u*.12f,y-u*.62f,x+u*.78f,y-u*.02f),dp(2f),dp(2f),paint)
                c.drawRoundRect(RectF(x-u*.42f,y+u*.22f,x+u*.42f,y+u*.82f),dp(2f),dp(2f),paint)
                c.drawLine(x,y-u*.02f,x,y+u*.22f,paint)
            }
            GlossyIcon.SHAPE_LIBRARY -> {
                path.reset(); path.moveTo(x,y-u); path.lineTo(x+u*.88f,y-u*.48f); path.lineTo(x+u*.88f,y+u*.5f)
                path.lineTo(x,y+u); path.lineTo(x-u*.88f,y+u*.5f); path.lineTo(x-u*.88f,y-u*.48f); path.close(); c.drawPath(path,paint)
                c.drawLine(x,y-u,x,y+u,paint); c.drawLine(x-u*.88f,y-u*.48f,x,y,paint); c.drawLine(x+u*.88f,y-u*.48f,x,y,paint)
            }
            GlossyIcon.CAMERA_RESET -> {
                c.drawArc(RectF(x-u*.72f,y-u*.72f,x+u*.72f,y+u*.72f),35f,285f,false,paint)
                c.drawLine(x+u*.5f,y-u*.62f,x+u*.82f,y-u*.58f,paint)
                c.drawLine(x+u*.5f,y-u*.62f,x+u*.58f,y-u*.28f,paint)
            }
            GlossyIcon.SELECT -> {
                path.reset(); path.moveTo(x-u*.62f,y-u*.82f); path.lineTo(x+u*.62f,y+u*.08f); path.lineTo(x+u*.05f,y+u*.18f)
                path.lineTo(x+u*.35f,y+u*.76f); path.lineTo(x+u*.08f,y+u*.88f); path.lineTo(x-u*.20f,y+u*.28f)
                path.lineTo(x-u*.58f,y+u*.62f); path.close(); c.drawPath(path,paint)
            }
            GlossyIcon.GLOBAL_AXIS, GlossyIcon.MOVE -> {
                c.drawLine(x-u*.72f,y,x+u*.72f,y,paint); c.drawLine(x,y+u*.72f,x,y-u*.72f,paint)
                c.drawLine(x+u*.72f,y,x+u*.42f,y-u*.22f,paint); c.drawLine(x+u*.72f,y,x+u*.42f,y+u*.22f,paint)
                c.drawLine(x,y-u*.72f,x-u*.22f,y-u*.42f,paint); c.drawLine(x,y-u*.72f,x+u*.22f,y-u*.42f,paint)
            }
            GlossyIcon.ROTATE -> {
                c.drawArc(RectF(x-u*.72f,y-u*.72f,x+u*.72f,y+u*.72f),35f,285f,false,paint)
                c.drawLine(x+u*.58f,y-u*.66f,x+u*.78f,y-u*.25f,paint); c.drawLine(x+u*.58f,y-u*.66f,x+u*.18f,y-u*.58f,paint)
            }
            GlossyIcon.SCALE -> {
                c.drawRect(RectF(x-u*.58f,y-u*.58f,x+u*.58f,y+u*.58f),paint)
                c.drawLine(x-u*.88f,y,x+u*.88f,y,paint); c.drawLine(x,y-u*.88f,x,y+u*.88f,paint)
            }
            GlossyIcon.TRANSFORM -> {
                c.drawCircle(x,y,u*.30f,paint); c.drawLine(x-u*.8f,y,x-u*.35f,y,paint)
                c.drawLine(x+u*.35f,y,x+u*.8f,y,paint); c.drawLine(x,y-u*.8f,x,y-u*.35f,paint)
                c.drawLine(x,y+u*.35f,x,y+u*.8f,paint)
            }
            GlossyIcon.CLOSE -> { c.drawLine(x-u*.55f,y-u*.55f,x+u*.55f,y+u*.55f,paint); c.drawLine(x+u*.55f,y-u*.55f,x-u*.55f,y+u*.55f,paint) }
            GlossyIcon.COLLAPSE -> { c.drawLine(x-u*.62f,y-u*.18f,x,y+u*.42f,paint); c.drawLine(x,y+u*.42f,x+u*.62f,y-u*.18f,paint) }
        }
    }

    private fun dp(value: Float) = value * density
    private fun dp(value: Int): Int = (value * density).toInt()
}
