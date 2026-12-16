package com.crafts3d.ph

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.crafts3d.ph.editor.FullscreenEditor
import com.crafts3d.ph.scene.SceneProjectCodec

class MainActivity : AppCompatActivity() {
    private lateinit var editor: FullscreenEditor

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
        if (uri != null && ::editor.isInitialized) {
            editor.importModelFrom(uri, contentResolver)
        }
    }

    private val openModelFolder = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null && ::editor.isInitialized) {
            editor.importModelFolderFrom(uri, contentResolver)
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
            onImportModelRequested = {
                openModelDocument.launch(arrayOf(
                    "model/obj",
                    "model/gltf+json",
                    "model/gltf-binary",
                    "application/zip",
                    "application/octet-stream",
                    "*/*"
                ))
            },
            onImportModelFolderRequested = {
                openModelFolder.launch(null)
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
