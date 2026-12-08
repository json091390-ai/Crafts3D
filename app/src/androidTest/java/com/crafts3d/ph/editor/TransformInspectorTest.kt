package com.crafts3d.ph.editor

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransformInspectorTest {
    @Test
    fun locationFieldCommitUpdatesSelectedShapeTransform() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var updatedX: Float? = null

        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val scene = SceneManager()
            val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
            assertEquals(true, scene.addObject(shape))
            assertEquals(true, scene.selectObject(shape.id))

            val inspector = TransformInspector(context, scene, onTransformChanged = {})
            val root = FrameLayout(context)
            root.addView(inspector, FrameLayout.LayoutParams(700, 500))

            val fields = mutableListOf<EditText>()
            collectEditTexts(inspector, fields)
            assertNotNull(fields.firstOrNull())
            val locationX = fields.first()
            locationX.requestFocus()
            locationX.setText("0.1")
            locationX.clearFocus()
            updatedX = scene.getObject(shape.id)?.transform?.position?.x
        }

        assertEquals(0.1f, updatedX!!, 0.0001f)
    }

    private fun collectEditTexts(view: View, output: MutableList<EditText>) {
        if (view is EditText) output += view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) collectEditTexts(view.getChildAt(index), output)
        }
    }
}
