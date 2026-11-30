
package com.crafts3d.ph

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this).apply {
            text = "Crafts3D (com.crafts3d.ph)"
            textSize = 20f
        }
        setContentView(tv)
    }
}
