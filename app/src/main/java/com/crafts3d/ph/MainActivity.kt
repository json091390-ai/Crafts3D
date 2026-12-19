package com.crafts3d.ph

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.crafts3d.ph.editor.FullscreenEditor
import com.crafts3d.ph.scene.SceneProjectCodec

class MainActivity : AppCompatActivity() {
    private lateinit var editor: FullscreenEditor
    private var pendingImportFormat: String = ""

    private val createProjectDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument(SceneProjectCodec.MIME_TYPE)
    ) { uri ->
        if (uri != null && ::editor.isInitialized) {
            editor.saveProjectTo(uri, contentResolver)
        }
    }

    private val openProjectDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && ::editor.isInitialized) {
            editor.loadProjectFrom(uri, contentResolver)
        }
    }

    private val openModelDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val format = pendingImportFormat.ifBlank { "model" }
            if (format == "ZIP" && ::editor.isInitialized) {
                editor.importZipCharacter(uri, contentResolver)
            } else {
                Toast.makeText(this, "$format import is planned for a later phase", Toast.LENGTH_LONG).show()
            }
        }
    }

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
        editor = FullscreenEditor(
            context = this,
            onSaveRequested = { fileName -> createProjectDocument.launch(fileName) },
            onLoadRequested = { openProjectDocument.launch(arrayOf("*/*")) },
            onImportFilesRequested = { format ->
                pendingImportFormat = format
                openModelDocument.launch(
                    when (format) {
                        "ZIP" -> arrayOf("application/zip", "application/x-zip-compressed")
                        "OBJ" -> arrayOf("model/obj", "text/plain", "application/octet-stream")
                        "GLTF" -> arrayOf("model/gltf+json", "application/json", "application/octet-stream")
                        "GLB" -> arrayOf("model/gltf-binary", "application/octet-stream")
                        else -> arrayOf("*/*")
                    }
                )
            }
        )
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
