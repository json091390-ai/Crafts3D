package com.crafts3d.ph.modeling.library

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.LinearGradient
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.crafts3d.ph.scene.PrimitiveMesh

/**
 * Compact glossy miniature previews. Each preview is drawn as vector geometry,
 * so it remains crisp at different screen densities and sizes.
 */
class ShapeLibraryRenderer(private val context: Context) {
    fun createItemView(item: ShapeLibraryItem, onClick: () -> Unit): View {
        val tile = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = tileBackground(false)
            isClickable = true
            isFocusable = true
            contentDescription = "${item.title}: ${item.description}"
            setOnClickListener {
                background = tileBackground(true)
                isSelected = true
                // Brief cyan selection flash before the compact library closes.
                animate().scaleX(1.045f).scaleY(1.045f).setDuration(85L).withEndAction {
                    onClick()
                }
            }
        }
        tile.addView(GlossyShapePreview(context, item.primitive),
            LinearLayout.LayoutParams(dp(48), dp(42)))
        tile.addView(TextView(context).apply {
            text = item.title
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(-1, dp(16)))
        return tile
    }

    private fun tileBackground(selected: Boolean) = android.graphics.drawable.GradientDrawable().apply {
        setColor(if (selected) Color.rgb(22, 65, 95) else Color.rgb(27, 40, 59))
        cornerRadius = dp(8).toFloat()
        setStroke(dp(1), if (selected) Color.rgb(50, 205, 255) else Color.argb(55, 160, 190, 225))
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
}

private class GlossyShapePreview(context: Context, private val primitive: PrimitiveMesh) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val density = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f + dp(1)
        val unit = minOf(width, height) * 0.36f
        val colors = when (primitive) {
            PrimitiveMesh.CUBE -> intArrayOf(Color.rgb(110,220,255), Color.rgb(0,112,255), Color.rgb(0,48,170))
            PrimitiveMesh.SPHERE -> intArrayOf(Color.rgb(120,255,190), Color.rgb(0,210,105), Color.rgb(0,105,65))
            PrimitiveMesh.CYLINDER -> intArrayOf(Color.rgb(220,160,255), Color.rgb(135,55,245), Color.rgb(55,25,155))
            PrimitiveMesh.PLANE -> intArrayOf(Color.rgb(255,235,125), Color.rgb(255,175,0), Color.rgb(175,90,0))
            PrimitiveMesh.CONE -> intArrayOf(Color.rgb(255,190,100), Color.rgb(255,105,0), Color.rgb(175,45,0))
        }
        paint.color = Color.argb(80, 0, 0, 0)
        canvas.drawOval(RectF(cx-unit*.8f, cy+unit*.72f, cx+unit*.8f, cy+unit*.95f), paint)
        when (primitive) {
            PrimitiveMesh.SPHERE -> {
                paint.shader = RadialGradient(cx-unit*.28f, cy-unit*.32f, unit*1.55f,
                    intArrayOf(colors[0], colors[1], colors[2]), floatArrayOf(0f,.48f,1f), Shader.TileMode.CLAMP)
                canvas.drawCircle(cx, cy, unit*.78f, paint)
                paint.shader = null
                paint.color = Color.argb(175,255,255,255)
                canvas.drawOval(RectF(cx-unit*.47f,cy-unit*.57f,cx-unit*.05f,cy-unit*.35f),paint)
            }
            PrimitiveMesh.CUBE -> {
                path.reset()
                path.moveTo(cx,cy-unit); path.lineTo(cx+unit,cy-unit*.48f); path.lineTo(cx,cy+unit*.05f); path.lineTo(cx-unit,cy-unit*.48f); path.close()
                paint.shader = LinearGradient(cx,cy-unit,cx,cy,colors[0],colors[1],Shader.TileMode.CLAMP); canvas.drawPath(path,paint)
                path.reset(); path.moveTo(cx-unit,cy-unit*.48f); path.lineTo(cx,cy+.05f); path.lineTo(cx,cy+unit); path.lineTo(cx-unit,cy+unit*.48f); path.close()
                paint.shader = LinearGradient(cx-unit,cy,cx,cy+unit,colors[1],colors[2],Shader.TileMode.CLAMP); canvas.drawPath(path,paint)
                path.reset(); path.moveTo(cx,cy+.05f); path.lineTo(cx+unit,cy-unit*.48f); path.lineTo(cx+unit,cy+unit*.48f); path.lineTo(cx,cy+unit); path.close()
                paint.shader = LinearGradient(cx,cy,cx+unit,cy+unit,colors[1],colors[2],Shader.TileMode.CLAMP); canvas.drawPath(path,paint)
                paint.shader = null
                paint.color = Color.argb(150,255,255,255); paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1)
                path.reset(); path.moveTo(cx-unit,cy-unit*.48f); path.lineTo(cx,cy+.05f); path.lineTo(cx+unit,cy-unit*.48f); path.moveTo(cx,cy+.05f); path.lineTo(cx,cy+unit); canvas.drawPath(path,paint); paint.style=Paint.Style.FILL
            }
            PrimitiveMesh.CYLINDER -> {
                paint.shader = LinearGradient(cx-unit,cy,cx+unit,cy,colors[0],colors[2],Shader.TileMode.CLAMP)
                canvas.drawRoundRect(RectF(cx-unit*.72f,cy-unit*.65f,cx+unit*.72f,cy+unit*.65f),unit*.25f,unit*.25f,paint)
                paint.shader=null; paint.color=colors[0]
                canvas.drawOval(RectF(cx-unit*.72f,cy-unit*.78f,cx+unit*.72f,cy-unit*.32f),paint)
                paint.color=Color.argb(170,255,255,255); paint.style=Paint.Style.STROKE; paint.strokeWidth=dp(1)
                canvas.drawArc(RectF(cx-unit*.55f,cy-unit*.68f,cx+unit*.55f,cy-unit*.38f),190f,160f,false,paint); paint.style=Paint.Style.FILL
            }
            PrimitiveMesh.PLANE -> {
                path.reset(); path.moveTo(cx,cy-unit*.65f); path.lineTo(cx+unit,cy-unit*.12f); path.lineTo(cx,cy+unit*.42f); path.lineTo(cx-unit,cy-unit*.12f); path.close()
                paint.shader=LinearGradient(cx-unit,cy-unit*.2f,cx+unit,cy+unit*.3f,colors[0],colors[1],Shader.TileMode.CLAMP); canvas.drawPath(path,paint); paint.shader=null
                paint.color=Color.argb(190,255,255,255); paint.style=Paint.Style.STROKE; paint.strokeWidth=dp(1); canvas.drawPath(path,paint); paint.style=Paint.Style.FILL
            }
            PrimitiveMesh.CONE -> {
                path.reset(); path.moveTo(cx,cy-unit); path.lineTo(cx+unit*.82f,cy+unit*.58f); path.quadTo(cx,cy+unit*.9f,cx-unit*.82f,cy+unit*.58f); path.close()
                paint.shader=LinearGradient(cx-unit,cy,cx+unit,cy,colors[0],colors[2],Shader.TileMode.CLAMP); canvas.drawPath(path,paint); paint.shader=null
                paint.color=Color.argb(190,255,255,255); paint.style=Paint.Style.STROKE; paint.strokeWidth=dp(1); canvas.drawLine(cx,cy-unit,cx-unit*.45f,cy+unit*.55f,paint); paint.style=Paint.Style.FILL
            }
        }
        paint.shader=null
        paint.color=Color.argb(95,255,255,255)
        canvas.drawOval(RectF(cx-unit*.45f,cy-unit*.78f,cx-unit*.12f,cy-unit*.66f),paint)
    }

    private fun dp(value: Int) = value * density
}
