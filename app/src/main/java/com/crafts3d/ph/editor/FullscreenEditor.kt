package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.input.CameraInputController

class FullscreenEditor(context: Context) : FrameLayout(context) {
    private val camera = Camera3D()
    private val renderer = Renderer3D(camera)
    private val glView = GLSurfaceView(context)

    init {
        setBackgroundColor(Color.rgb(9, 13, 22))
        glView.apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        val cameraInput = CameraInputController(camera)
        glView.setOnTouchListener { _, event -> cameraInput.onTouchEvent(event) }
        addView(glView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(buildTopBar(), topLeftParams())
        addView(buildHint(), bottomCenterParams())
    }

    fun onResume() = glView.onResume()
    fun onPause() = glView.onPause()

    private fun buildTopBar(): View {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = roundedBackground(Color.argb(190, 17, 24, 38), 14)
        }
        val title = TextView(context).apply {
            text = "CRAFTS3D"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            letterSpacing = 0.12f
            setPadding(dp(8), 0, dp(10), 0)
        }
        val reset = iconButton("⌖", "Reset camera") { camera.reset() }
        bar.addView(title, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)))
        bar.addView(reset, LinearLayout.LayoutParams(dp(44), dp(44)))
        return bar
    }

    private fun buildHint(): View {
        return TextView(context).apply {
            text = "Drag to orbit  •  Two fingers to pan and zoom"
            setTextColor(Color.rgb(188, 199, 216))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = roundedBackground(Color.argb(165, 17, 24, 38), 12)
        }
    }

    private fun iconButton(symbol: String, description: String, action: () -> Unit): View {
        return TextView(context).apply {
            text = symbol
            contentDescription = description
            textSize = 25f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = roundedBackground(Color.rgb(39, 53, 74), 12)
            setOnClickListener { action() }
        }
    }

    private fun roundedBackground(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), Color.argb(55, 210, 225, 245))
    }

    private fun topLeftParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.START
        setMargins(dp(12), dp(12), 0, 0)
    }

    private fun bottomCenterParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        setMargins(dp(8), 0, dp(8), dp(10))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
