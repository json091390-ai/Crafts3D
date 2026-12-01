package com.crafts3d.ph

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.crafts3d.ph.editor.FullscreenEditor

class MainActivity : AppCompatActivity() {
    private lateinit var editor: FullscreenEditor

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        editor = FullscreenEditor(this)
        setContentView(editor)
    }

    override fun onResume() {
        super.onResume()
        if (::editor.isInitialized) editor.onResume()
    }

    override fun onPause() {
        if (::editor.isInitialized) editor.onPause()
        super.onPause()
    }
}
