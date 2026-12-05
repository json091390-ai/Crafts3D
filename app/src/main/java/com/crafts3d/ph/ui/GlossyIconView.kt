package com.crafts3d.ph.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.min

enum class GlossyIcon {
    EYE, EYE_OFF, LOCK, UNLOCK, COPY, DELETE, SEARCH, ADD, GROUP,
    MENU, SCENE_TREE, SHAPE_LIBRARY, CAMERA_RESET, SELECT, GLOBAL_AXIS, LOCAL_AXIS,
    MOVE, ROTATE, SCALE, TRANSFORM, CLOSE, COLLAPSE, EDIT, CHEVRON_UP, CHEVRON_DOWN,
    VERTEX_SELECT, EDGE_SELECT, FACE_SELECT, FACE_CUT, SUBDIVIDE, SMOOTH, LOOP_CUT, EXTRUDE, BEVEL
}

/** Minimal monochrome, Lucide-style line icons for the editor UI. */
class GlossyIconView(
    context: Context,
    val icon: GlossyIcon,
    description: String,
    private val iconColor: Int = Color.rgb(215, 224, 238),
    private val graphicSizeDp: Float? = null,
    private val minimumTouchTargetDp: Int = 44
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.8f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = iconColor
    }
    private val path = Path()

    init {
        contentDescription = description
        isClickable = true
        isFocusable = true
        // Default to a 44dp target; compact editor controls may opt into 36dp.
        minimumWidth = dp(minimumTouchTargetDp)
        minimumHeight = dp(minimumTouchTargetDp)
        val rippleMask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8f)
            setColor(Color.WHITE)
        }
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(52, 215, 224, 238)),
            null,
            rippleMask
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val x = width / 2f
        val y = height / 2f
        val u = graphicSizeDp?.let { dp(it / 2f) } ?: (min(width, height) * 0.22727f)
        paint.color = when { isPressed -> Color.WHITE; isSelected -> Color.rgb(104, 180, 255); else -> iconColor }
        paint.strokeWidth = dp(1.8f)
        when (icon) {
            GlossyIcon.MENU -> {
                canvas.drawLine(x-u, y-u*.65f, x+u, y-u*.65f, paint)
                canvas.drawLine(x-u, y, x+u, y, paint)
                canvas.drawLine(x-u, y+u*.65f, x+u, y+u*.65f, paint)
            }
            GlossyIcon.EYE, GlossyIcon.EYE_OFF -> {
                path.reset()
                path.moveTo(x-u,y); path.cubicTo(x-u*.55f,y-u*.78f,x+u*.55f,y-u*.78f,x+u,y)
                path.cubicTo(x+u*.55f,y+u*.78f,x-u*.55f,y+u*.78f,x-u,y)
                canvas.drawPath(path,paint); canvas.drawCircle(x,y,u*.23f,paint)
                if (icon == GlossyIcon.EYE_OFF) canvas.drawLine(x-u*.8f,y+u*.8f,x+u*.8f,y-u*.8f,paint)
            }
            GlossyIcon.LOCK, GlossyIcon.UNLOCK -> {
                val r=RectF(x-u*.48f,y-u*.8f,x+u*.48f,y+u*.25f)
                if (icon == GlossyIcon.LOCK) canvas.drawArc(r,180f,180f,false,paint)
                else canvas.drawArc(RectF(x-u*.48f,y-u*.8f,x+u*.48f,y+u*.25f),205f,145f,false,paint)
                canvas.drawRoundRect(RectF(x-u*.68f,y-u*.1f,x+u*.68f,y+u*.8f),dp(2f),dp(2f),paint)
                canvas.drawCircle(x,y+u*.28f,dp(1.5f),paint)
            }
            GlossyIcon.COPY -> {
                canvas.drawRoundRect(RectF(x-u*.45f,y-u*.48f,x+u*.78f,y+u*.78f),dp(2f),dp(2f),paint)
                canvas.drawLine(x-u*.7f,y+u*.42f,x-u*.7f,y-u*.72f,paint)
                canvas.drawLine(x-u*.7f,y-u*.72f,x+u*.45f,y-u*.72f,paint)
            }
            GlossyIcon.DELETE -> {
                canvas.drawRoundRect(RectF(x-u*.55f,y-u*.38f,x+u*.55f,y+u*.82f),dp(2f),dp(2f),paint)
                canvas.drawLine(x-u*.78f,y-u*.62f,x+u*.78f,y-u*.62f,paint)
                canvas.drawLine(x-u*.28f,y-u*.82f,x+u*.28f,y-u*.82f,paint)
                canvas.drawLine(x-u*.2f,y-u*.12f,x-u*.2f,y+u*.58f,paint)
                canvas.drawLine(x+u*.2f,y-u*.12f,x+u*.2f,y+u*.58f,paint)
            }
            GlossyIcon.SEARCH -> {
                canvas.drawCircle(x-u*.15f,y-u*.15f,u*.55f,paint)
                canvas.drawLine(x+u*.25f,y+u*.25f,x+u*.8f,y+u*.8f,paint)
            }
            GlossyIcon.ADD -> {
                canvas.drawLine(x-u*.72f,y,x+u*.72f,y,paint); canvas.drawLine(x,y-u*.72f,x,y+u*.72f,paint)
            }
            GlossyIcon.GROUP, GlossyIcon.SCENE_TREE -> {
                canvas.drawRoundRect(RectF(x-u*.78f,y-u*.72f,x-u*.12f,y-u*.05f),dp(2f),dp(2f),paint)
                canvas.drawRoundRect(RectF(x+u*.12f,y-u*.72f,x+u*.78f,y-u*.05f),dp(2f),dp(2f),paint)
                canvas.drawRoundRect(RectF(x-u*.42f,y+u*.18f,x+u*.42f,y+u*.82f),dp(2f),dp(2f),paint)
                canvas.drawLine(x,y-u*.05f,x,y+u*.18f,paint)
            }
            GlossyIcon.SHAPE_LIBRARY -> {
                path.reset(); path.moveTo(x,y-u); path.lineTo(x+u*.85f,y-u*.5f); path.lineTo(x+u*.85f,y+u*.5f)
                path.lineTo(x,y+u); path.lineTo(x-u*.85f,y+u*.5f); path.lineTo(x-u*.85f,y-u*.5f); path.close()
                canvas.drawPath(path,paint); canvas.drawLine(x,y-u,x,y+u,paint)
                canvas.drawLine(x-u*.85f,y-u*.5f,x,y,paint); canvas.drawLine(x+u*.85f,y-u*.5f,x,y,paint)
            }
            GlossyIcon.CAMERA_RESET, GlossyIcon.ROTATE -> {
                canvas.drawArc(RectF(x-u*.72f,y-u*.72f,x+u*.72f,y+u*.72f),35f,285f,false,paint)
                canvas.drawLine(x+u*.52f,y-u*.62f,x+u*.82f,y-u*.58f,paint)
                canvas.drawLine(x+u*.52f,y-u*.62f,x+u*.58f,y-u*.28f,paint)
            }
            GlossyIcon.SELECT -> {
                path.reset(); path.moveTo(x-u*.62f,y-u*.82f); path.lineTo(x+u*.62f,y+u*.08f)
                path.lineTo(x+u*.05f,y+u*.18f); path.lineTo(x+u*.35f,y+u*.76f)
                path.lineTo(x+u*.08f,y+u*.88f); path.lineTo(x-u*.2f,y+u*.28f)
                path.lineTo(x-u*.58f,y+u*.62f); path.close(); canvas.drawPath(path,paint)
            }
            GlossyIcon.GLOBAL_AXIS -> {
                canvas.drawLine(x-u*.82f,y,x+u*.82f,y,paint); canvas.drawLine(x,y+u*.82f,x,y-u*.82f,paint)
                canvas.drawLine(x+u*.82f,y,x+u*.55f,y-u*.2f,paint); canvas.drawLine(x+u*.82f,y,x+u*.55f,y+u*.2f,paint)
                canvas.drawLine(x,y-u*.82f,x-u*.2f,y-u*.55f,paint); canvas.drawLine(x,y-u*.82f,x+u*.2f,y-u*.55f,paint)
            }
            GlossyIcon.LOCAL_AXIS -> {
                canvas.save(); canvas.rotate(-35f,x,y)
                canvas.drawLine(x-u*.82f,y,x+u*.82f,y,paint); canvas.drawLine(x,y+u*.82f,x,y-u*.82f,paint)
                canvas.drawLine(x+u*.82f,y,x+u*.55f,y-u*.2f,paint); canvas.drawLine(x+u*.82f,y,x+u*.55f,y+u*.2f,paint)
                canvas.drawLine(x,y-u*.82f,x-u*.2f,y-u*.55f,paint); canvas.drawLine(x,y-u*.82f,x+u*.2f,y-u*.55f,paint)
                canvas.restore()
            }
            GlossyIcon.MOVE -> {
                canvas.drawLine(x-u*.78f,y,x+u*.78f,y,paint); canvas.drawLine(x,y-u*.78f,x,y+u*.78f,paint)
                canvas.drawLine(x+u*.78f,y,x+u*.48f,y-u*.22f,paint); canvas.drawLine(x+u*.78f,y,x+u*.48f,y+u*.22f,paint)
                canvas.drawLine(x-u*.78f,y,x-u*.48f,y-u*.22f,paint); canvas.drawLine(x-u*.78f,y,x-u*.48f,y+u*.22f,paint)
                canvas.drawLine(x,y-u*.78f,x-u*.22f,y-u*.48f,paint); canvas.drawLine(x,y-u*.78f,x+u*.22f,y-u*.48f,paint)
                canvas.drawLine(x,y+u*.78f,x-u*.22f,y+u*.48f,paint); canvas.drawLine(x,y+u*.78f,x+u*.22f,y+u*.48f,paint)
            }
            GlossyIcon.SCALE -> {
                canvas.drawRect(RectF(x-u*.52f,y-u*.52f,x+u*.52f,y+u*.52f),paint)
                canvas.drawLine(x-u*.82f,y,x-u*.58f,y,paint); canvas.drawLine(x+u*.58f,y,x+u*.82f,y,paint)
                canvas.drawLine(x,y-u*.82f,x,y-u*.58f,paint); canvas.drawLine(x,y+u*.58f,x,y+u*.82f,paint)
            }
            GlossyIcon.TRANSFORM -> {
                canvas.drawCircle(x,y,u*.28f,paint); canvas.drawLine(x-u*.8f,y,x-u*.38f,y,paint)
                canvas.drawLine(x+u*.38f,y,x+u*.8f,y,paint); canvas.drawLine(x,y-u*.8f,x,y-u*.38f,paint)
                canvas.drawLine(x,y+u*.38f,x,y+u*.8f,paint)
            }
            GlossyIcon.CLOSE -> {
                canvas.drawLine(x-u*.58f,y-u*.58f,x+u*.58f,y+u*.58f,paint)
                canvas.drawLine(x+u*.58f,y-u*.58f,x-u*.58f,y+u*.58f,paint)
            }
            GlossyIcon.COLLAPSE, GlossyIcon.CHEVRON_UP -> {
                canvas.drawLine(x-u*.58f,y+u*.18f,x,y-u*.4f,paint); canvas.drawLine(x,y-u*.4f,x+u*.58f,y+u*.18f,paint)
            }
            GlossyIcon.CHEVRON_DOWN -> {
                canvas.drawLine(x-u*.58f,y-u*.18f,x,y+u*.4f,paint); canvas.drawLine(x,y+u*.4f,x+u*.58f,y-u*.18f,paint)
            }
            GlossyIcon.VERTEX_SELECT -> {
                canvas.drawLine(x-u*.72f,y+u*.55f,x,y-u*.62f,paint)
                canvas.drawLine(x,y-u*.62f,x+u*.72f,y+u*.55f,paint)
                canvas.drawLine(x-u*.72f,y+u*.55f,x+u*.72f,y+u*.55f,paint)
                canvas.drawCircle(x-u*.72f,y+u*.55f,u*.16f,paint)
                canvas.drawCircle(x,y-u*.62f,u*.16f,paint)
                canvas.drawCircle(x+u*.72f,y+u*.55f,u*.16f,paint)
            }
            GlossyIcon.EDGE_SELECT -> {
                canvas.drawLine(x-u*.72f,y+u*.55f,x,y-u*.62f,paint)
                canvas.drawLine(x,y-u*.62f,x+u*.72f,y+u*.55f,paint)
                canvas.drawLine(x-u*.72f,y+u*.55f,x+u*.72f,y+u*.55f,paint)
                canvas.drawCircle(x,y-u*.62f,u*.13f,paint)
            }
            GlossyIcon.FACE_SELECT -> {
                path.reset(); path.moveTo(x,y-u*.68f); path.lineTo(x+u*.72f,y-u*.18f)
                path.lineTo(x+u*.72f,y+u*.55f); path.lineTo(x,y+u*.82f)
                path.lineTo(x-u*.72f,y+u*.55f); path.lineTo(x-u*.72f,y-u*.18f); path.close()
                canvas.drawPath(path,paint)
                canvas.drawLine(x,y-u*.68f,x,y+u*.82f,paint)
                canvas.drawLine(x-u*.72f,y-u*.18f,x,y+u*.16f,paint)
                canvas.drawLine(x+u*.72f,y-u*.18f,x,y+u*.16f,paint)
            }
            GlossyIcon.EDIT -> {
                path.reset(); path.moveTo(x-u*.55f,y+u*.62f); path.lineTo(x-u*.42f,y+u*.1f)
                path.lineTo(x+u*.28f,y-u*.6f); path.lineTo(x+u*.62f,y-u*.26f)
                path.lineTo(x-u*.08f,y+u*.44f); path.close(); canvas.drawPath(path,paint)
                canvas.drawLine(x-u*.65f,y+u*.78f,x-u*.2f,y+u*.68f,paint)
            }
            GlossyIcon.FACE_CUT -> {
                // Mesh face with an opening: a cut symbol, not a trash bin.
                path.reset()
                path.moveTo(x, y-u*.82f)
                path.lineTo(x+u*.72f, y-u*.35f)
                path.lineTo(x+u*.72f, y+u*.42f)
                path.lineTo(x, y+u*.82f)
                path.lineTo(x-u*.72f, y+u*.42f)
                path.lineTo(x-u*.72f, y-u*.35f)
                path.close()
                canvas.drawPath(path, paint)
                canvas.drawCircle(x, y, u*.25f, paint)
            }
            GlossyIcon.SUBDIVIDE -> {
                canvas.drawRect(RectF(x-u*.78f,y-u*.78f,x+u*.78f,y+u*.78f),paint)
                canvas.drawLine(x,y-u*.78f,x,y+u*.78f,paint)
                canvas.drawLine(x-u*.78f,y,x+u*.78f,y,paint)
            }
            GlossyIcon.SMOOTH -> {
                path.reset()
                path.moveTo(x-u*.82f,y+u*.38f)
                path.cubicTo(x-u*.42f,y-u*.88f,x+u*.38f,y-u*.88f,x+u*.82f,y+u*.38f)
                canvas.drawPath(path,paint)
                canvas.drawLine(x-u*.82f,y+u*.62f,x+u*.82f,y+u*.62f,paint)
            }
            GlossyIcon.LOOP_CUT -> {
                canvas.drawRoundRect(RectF(x-u*.78f,y-u*.72f,x+u*.78f,y+u*.72f),dp(2f),dp(2f),paint)
                canvas.drawLine(x-u*.24f,y-u*.72f,x-u*.24f,y+u*.72f,paint)
                canvas.drawLine(x+u*.24f,y-u*.72f,x+u*.24f,y+u*.72f,paint)
            }
            GlossyIcon.EXTRUDE -> {
                canvas.drawRect(RectF(x-u*.62f,y-u*.42f,x+u*.62f,y+u*.62f),paint)
                canvas.drawLine(x,y-u*.42f,x,y-u*.88f,paint)
                canvas.drawLine(x,y-u*.88f,x-u*.25f,y-u*.62f,paint)
                canvas.drawLine(x,y-u*.88f,x+u*.25f,y-u*.62f,paint)
            }
            GlossyIcon.BEVEL -> {
                path.reset()
                path.moveTo(x-u*.72f,y-u*.55f); path.lineTo(x+u*.28f,y-u*.55f)
                path.lineTo(x+u*.72f,y-u*.1f); path.lineTo(x+u*.72f,y+u*.62f)
                path.lineTo(x-u*.72f,y+u*.62f); path.close()
                canvas.drawPath(path,paint)
                canvas.drawLine(x+u*.28f,y-u*.55f,x+u*.28f,y-u*.1f,paint)
                canvas.drawLine(x+u*.28f,y-u*.1f,x+u*.72f,y-u*.1f,paint)
            }
        }
    }

    private fun dp(value: Float) = value * density
    private fun dp(value: Int): Int = (value * density).toInt()
}