package com.crafts3d.ph.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.min

enum class GlossyIcon {
    EYE, EYE_OFF, LOCK, UNLOCK, COPY, DELETE, SEARCH, ADD, GROUP,
    MENU, SCENE_TREE, SHAPE_LIBRARY, CAMERA_RESET, CAMERA, SELECT, GLOBAL_AXIS, LOCAL_AXIS,
    MOVE, ROTATE, SCALE, TRANSFORM, CLOSE, COLLAPSE, EDIT, CHEVRON_UP, CHEVRON_DOWN,
    VERTEX_SELECT, EDGE_SELECT, FACE_SELECT, FACE_CUT, SUBDIVIDE, SMOOTH, LOOP_CUT, EXTRUDE,
    SETTINGS, SUN, ANIMATION_PANEL, PAN_HAND, UNDO, REDO,
    CURVE_LINEAR, CURVE_EASE_IN, CURVE_EASE_OUT, CURVE_EASE_IN_OUT,
    LIGHT_DIRECTIONAL, LIGHT_POINT, LIGHT_SPOT, LINK, UNLINK, SHADOW, TUNE,
    FRAME_LANDSCAPE, FRAME_PORTRAIT, CENTER, FIT, SAVE, IMPORT, SPARKLE, PALETTE
}

/** Minimal monochrome, Lucide-style line icons for the editor UI. */
class GlossyIconView(
    context: Context,
    var icon: GlossyIcon,
    description: String,
    private val iconColor: Int = Color.rgb(215, 224, 238),
    private val graphicSizeDp: Float? = null,
    private val minimumTouchTargetDp: Int = 32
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
        // Compact 32dp target with distinct pressed and persistent selected states.
        minimumWidth = dp(minimumTouchTargetDp)
        minimumHeight = dp(minimumTouchTargetDp)
        val stateBackground = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7f)
                setColor(Color.TRANSPARENT)
            })
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7f)
                setColor(Color.rgb(65, 75, 91))
                setStroke(dp(1f).toInt(), Color.rgb(235, 241, 248))
            })
            addState(intArrayOf(android.R.attr.state_selected), GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7f)
                setColor(Color.rgb(18, 59, 112))
                setStroke(dp(1f).toInt(), Color.rgb(56, 167, 255))
            })
            addState(intArrayOf(), GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(7f)
                setColor(Color.TRANSPARENT)
            })
        }
        val rippleMask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(7f)
            setColor(Color.WHITE)
        }
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(105, 255, 255, 255)),
            stateBackground,
            rippleMask
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val x = width / 2f
        val y = height / 2f
        val u = graphicSizeDp?.let { dp(it / 2f) } ?: dp(8f)
        paint.color = when {
            !isEnabled -> Color.rgb(92, 101, 114)
            isPressed -> Color.WHITE
            isSelected -> Color.rgb(104, 180, 255)
            else -> iconColor
        }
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
            GlossyIcon.CAMERA -> {
                canvas.drawRoundRect(RectF(x-u*.82f,y-u*.48f,x+u*.82f,y+u*.58f),dp(3f),dp(3f),paint)
                canvas.drawRect(RectF(x-u*.42f,y-u*.68f,x-u*.08f,y-u*.48f),paint)
                canvas.drawCircle(x+u*.08f,y+u*.05f,u*.31f,paint)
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
            GlossyIcon.SUN -> {
                canvas.drawCircle(x, y, u*.30f, paint)
                for (i in 0 until 8) {
                    val angle = Math.toRadians(i * 45.0)
                    val inner = u*.48f
                    val outer = u*.82f
                    canvas.drawLine(
                        x + kotlin.math.cos(angle).toFloat()*inner,
                        y + kotlin.math.sin(angle).toFloat()*inner,
                        x + kotlin.math.cos(angle).toFloat()*outer,
                        y + kotlin.math.sin(angle).toFloat()*outer,
                        paint
                    )
                }
            }
            GlossyIcon.SETTINGS -> {
                canvas.drawCircle(x, y, u*.34f, paint)
                canvas.drawCircle(x, y, u*.12f, paint)
                for (i in 0 until 8) {
                    val angle = Math.toRadians(i * 45.0)
                    val inner = u*.48f
                    val outer = u*.82f
                    canvas.drawLine(
                        x + kotlin.math.cos(angle).toFloat()*inner,
                        y + kotlin.math.sin(angle).toFloat()*inner,
                        x + kotlin.math.cos(angle).toFloat()*outer,
                        y + kotlin.math.sin(angle).toFloat()*outer,
                        paint
                    )
                }
            }
            GlossyIcon.ANIMATION_PANEL -> {
                // Timeline lanes with keyframe markers.
                canvas.drawRoundRect(
                    RectF(x-u*.82f, y-u*.68f, x+u*.82f, y+u*.68f),
                    dp(2f), dp(2f), paint
                )
                for (lane in -1..1) {
                    val laneY = y + lane * u*.38f
                    canvas.drawLine(x-u*.58f, laneY, x+u*.58f, laneY, paint)
                    val markerX = when (lane) {
                        -1 -> x-u*.25f
                        0 -> x+u*.12f
                        else -> x+u*.42f
                    }
                    canvas.drawCircle(markerX, laneY, u*.10f, paint)
                }
            }
            GlossyIcon.PALETTE -> {
                canvas.drawOval(RectF(x-u*.78f,y-u*.68f,x+u*.78f,y+u*.68f),paint)
                canvas.drawCircle(x-u*.34f,y-u*.22f,u*.10f,paint)
                canvas.drawCircle(x+u*.08f,y-u*.38f,u*.10f,paint)
                canvas.drawCircle(x+u*.42f,y-u*.10f,u*.10f,paint)
                canvas.drawCircle(x-u*.12f,y+u*.18f,u*.10f,paint)
                canvas.drawArc(RectF(x-u*.28f,y+u*.08f,x+u*.42f,y+u*.72f),0f,180f,false,paint)
            }
            GlossyIcon.SPARKLE -> {
                path.reset()
                path.moveTo(x,y-u*.88f)
                path.lineTo(x+u*.20f,y-u*.20f)
                path.lineTo(x+u*.88f,y)
                path.lineTo(x+u*.20f,y+u*.20f)
                path.lineTo(x,y+u*.88f)
                path.lineTo(x-u*.20f,y+u*.20f)
                path.lineTo(x-u*.88f,y)
                path.lineTo(x-u*.20f,y-u*.20f)
                path.close()
                canvas.drawPath(path,paint)
            }
            GlossyIcon.SAVE -> {
                canvas.drawRoundRect(RectF(x-u*.72f,y-u*.78f,x+u*.72f,y+u*.78f),u*.10f,u*.10f,paint)
                canvas.drawRect(RectF(x-u*.42f,y-u*.78f,x+u*.42f,y-u*.22f),paint)
                canvas.drawRect(RectF(x-u*.42f,y+u*.18f,x+u*.42f,y+u*.62f),paint)
            }
            GlossyIcon.IMPORT -> {
                canvas.drawLine(x,y-u*.82f,x,y+u*.18f,paint)
                canvas.drawLine(x-u*.38f,y-u*.18f,x,y+u*.22f,paint)
                canvas.drawLine(x+u*.38f,y-u*.18f,x,y+u*.22f,paint)
                canvas.drawLine(x-u*.72f,y+u*.48f,x-u*.72f,y+u*.82f,paint)
                canvas.drawLine(x+u*.72f,y+u*.48f,x+u*.72f,y+u*.82f,paint)
                canvas.drawLine(x-u*.72f,y+u*.82f,x+u*.72f,y+u*.82f,paint)
            }
            GlossyIcon.FRAME_LANDSCAPE -> {
                canvas.drawRoundRect(RectF(x-u*.86f,y-u*.55f,x+u*.86f,y+u*.55f),u*.10f,u*.10f,paint)
                canvas.drawLine(x-u*.86f,y+u*.72f,x+u*.86f,y+u*.72f,paint)
            }
            GlossyIcon.FRAME_PORTRAIT -> {
                canvas.drawRoundRect(RectF(x-u*.55f,y-u*.86f,x+u*.55f,y+u*.86f),u*.10f,u*.10f,paint)
                canvas.drawLine(x-u*.72f,y-u*.86f,x-u*.72f,y+u*.86f,paint)
            }
            GlossyIcon.CENTER -> {
                canvas.drawCircle(x,y,u*.58f,paint)
                canvas.drawCircle(x,y,u*.16f,paint)
                canvas.drawLine(x-u*.88f,y,x-u*.42f,y,paint)
                canvas.drawLine(x+u*.42f,y,x+u*.88f,y,paint)
                canvas.drawLine(x,y-u*.88f,x,y-u*.42f,paint)
                canvas.drawLine(x,y+u*.42f,x,y+u*.88f,paint)
            }
            GlossyIcon.FIT -> {
                canvas.drawLine(x-u*.82f,y-u*.32f,x-u*.32f,y-u*.82f,paint)
                canvas.drawLine(x-u*.82f,y-u*.32f,x-u*.82f,y-u*.72f,paint)
                canvas.drawLine(x-u*.82f,y-u*.32f,x-u*.42f,y-u*.32f,paint)
                canvas.drawLine(x+u*.82f,y+u*.32f,x+u*.32f,y+u*.82f,paint)
                canvas.drawLine(x+u*.82f,y+u*.32f,x+u*.82f,y+u*.72f,paint)
                canvas.drawLine(x+u*.82f,y+u*.32f,x+u*.42f,y+u*.32f,paint)
            }
            GlossyIcon.LIGHT_DIRECTIONAL -> {
                canvas.drawCircle(x, y, u*.18f, paint)
                canvas.drawLine(x-u*.72f,y-u*.48f,x-u*.28f,y-u*.18f,paint)
                canvas.drawLine(x+u*.72f,y-u*.48f,x+u*.28f,y-u*.18f,paint)
                canvas.drawLine(x-u*.72f,y+u*.48f,x-u*.28f,y+u*.18f,paint)
                canvas.drawLine(x+u*.72f,y+u*.48f,x+u*.28f,y+u*.18f,paint)
                canvas.drawLine(x,y-u*.82f,x,y-u*.32f,paint)
                canvas.drawLine(x,y+u*.32f,x,y+u*.82f,paint)
            }
            GlossyIcon.LIGHT_POINT -> {
                canvas.drawCircle(x,y,u*.34f,paint)
                canvas.drawLine(x,y-u*.88f,x,y-u*.52f,paint)
                canvas.drawLine(x,y+u*.52f,x,y+u*.88f,paint)
                canvas.drawLine(x-u*.88f,y,x-u*.52f,y,paint)
                canvas.drawLine(x+u*.52f,y,x+u*.88f,y,paint)
            }
            GlossyIcon.LIGHT_SPOT -> {
                path.reset()
                path.moveTo(x-u*.25f,y-u*.78f)
                path.lineTo(x+u*.25f,y-u*.78f)
                path.lineTo(x+u*.72f,y+u*.62f)
                path.lineTo(x-u*.72f,y+u*.62f)
                path.close()
                canvas.drawPath(path,paint)
                canvas.drawLine(x-u*.25f,y-u*.78f,x-u*.25f,y-u*.92f,paint)
                canvas.drawLine(x+u*.25f,y-u*.78f,x+u*.25f,y-u*.92f,paint)
            }
            GlossyIcon.LINK, GlossyIcon.UNLINK -> {
                canvas.drawRoundRect(RectF(x-u*.88f,y-u*.42f,x+u*.02f,y+u*.42f),u*.40f,u*.40f,paint)
                canvas.drawRoundRect(RectF(x-u*.02f,y-u*.42f,x+u*.88f,y+u*.42f),u*.40f,u*.40f,paint)
                if (icon == GlossyIcon.UNLINK) {
                    canvas.drawLine(x-u*.82f,y+u*.82f,x+u*.82f,y-u*.82f,paint)
                } else {
                    canvas.drawLine(x-u*.20f,y,x+u*.20f,y,paint)
                }
            }
            GlossyIcon.SHADOW -> {
                canvas.drawArc(RectF(x-u*.58f,y-u*.10f,x+u*.58f,y+u*.98f),180f,180f,false,paint)
                canvas.drawLine(x,y-u*.82f,x,y-u*.42f,paint)
                canvas.drawLine(x-u*.78f,y-u*.52f,x-u*.50f,y-u*.24f,paint)
                canvas.drawLine(x+u*.78f,y-u*.52f,x+u*.50f,y-u*.24f,paint)
            }
            GlossyIcon.TUNE -> {
                canvas.drawLine(x-u*.78f,y-u*.56f,x+u*.78f,y-u*.56f,paint)
                canvas.drawLine(x-u*.78f,y,x+u*.78f,y,paint)
                canvas.drawLine(x-u*.78f,y+u*.56f,x+u*.78f,y+u*.56f,paint)
                canvas.drawCircle(x-u*.20f,y-u*.56f,u*.14f,paint)
                canvas.drawCircle(x+u*.32f,y,u*.14f,paint)
                canvas.drawCircle(x-u*.38f,y+u*.56f,u*.14f,paint)
            }
            GlossyIcon.CURVE_LINEAR -> {
                canvas.drawLine(x-u*.78f,y+u*.72f,x+u*.78f,y-u*.72f,paint)
                canvas.drawLine(x-u*.78f,y+u*.72f,x-u*.78f,y-u*.72f,paint)
                canvas.drawLine(x-u*.78f,y+u*.72f,x+u*.78f,y+u*.72f,paint)
            }
            GlossyIcon.CURVE_EASE_IN -> {
                path.reset()
                path.moveTo(x-u*.78f,y+u*.72f)
                path.cubicTo(x-u*.28f,y+u*.68f,x+u*.10f,y-u*.30f,x+u*.78f,y-u*.72f)
                canvas.drawPath(path,paint)
            }
            GlossyIcon.CURVE_EASE_OUT -> {
                path.reset()
                path.moveTo(x-u*.78f,y+u*.72f)
                path.cubicTo(x-u*.10f,y+u*.30f,x+u*.28f,y-u*.68f,x+u*.78f,y-u*.72f)
                canvas.drawPath(path,paint)
            }
            GlossyIcon.CURVE_EASE_IN_OUT -> {
                path.reset()
                path.moveTo(x-u*.78f,y+u*.72f)
                path.cubicTo(x-u*.28f,y+u*.72f,x+u*.28f,y-u*.72f,x+u*.78f,y-u*.72f)
                canvas.drawPath(path,paint)
            }
            GlossyIcon.UNDO -> {
                canvas.drawArc(RectF(x-u*.62f, y-u*.62f, x+u*.62f, y+u*.62f), 205f, 245f, false, paint)
                path.reset()
                path.moveTo(x-u*.82f, y-u*.12f)
                path.lineTo(x-u*.82f, y-u*.72f)
                path.lineTo(x-u*.22f, y-u*.72f)
                canvas.drawPath(path, paint)
            }
            GlossyIcon.REDO -> {
                canvas.drawArc(RectF(x-u*.62f, y-u*.62f, x+u*.62f, y+u*.62f), -70f, 245f, false, paint)
                path.reset()
                path.moveTo(x+u*.82f, y-u*.12f)
                path.lineTo(x+u*.82f, y-u*.72f)
                path.lineTo(x+u*.22f, y-u*.72f)
                canvas.drawPath(path, paint)
            }
            GlossyIcon.PAN_HAND -> {
                path.reset()
                path.moveTo(x-u*.45f, y+u*.72f)
                path.lineTo(x-u*.62f, y+u*.02f)
                path.quadTo(x-u*.66f, y-u*.18f, x-u*.48f, y-u*.20f)
                path.quadTo(x-u*.32f, y-u*.22f, x-u*.28f, y+u*.12f)
                path.lineTo(x-u*.28f, y-u*.66f)
                path.quadTo(x-u*.28f, y-u*.88f, x-u*.08f, y-u*.88f)
                path.quadTo(x+u*.10f, y-u*.88f, x+u*.10f, y-u*.66f)
                path.lineTo(x+u*.10f, y-u*.48f)
                path.quadTo(x+u*.10f, y-u*.72f, x+u*.30f, y-u*.72f)
                path.quadTo(x+u*.48f, y-u*.72f, x+u*.48f, y-u*.50f)
                path.lineTo(x+u*.48f, y-u*.32f)
                path.quadTo(x+u*.50f, y-u*.54f, x+u*.68f, y-u*.50f)
                path.quadTo(x+u*.84f, y-u*.46f, x+u*.80f, y-u*.22f)
                path.lineTo(x+u*.70f, y+u*.48f)
                path.quadTo(x+u*.64f, y+u*.78f, x+u*.34f, y+u*.82f)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun dp(value: Float) = value * density
    private fun dp(value: Int): Int = (value * density).toInt()
}