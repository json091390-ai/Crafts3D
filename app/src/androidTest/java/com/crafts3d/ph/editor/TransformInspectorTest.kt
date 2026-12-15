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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransformInspectorTest {
    @Test
    fun fieldsAreDisabledWithoutSelectionAndReenabledForSelectedObject() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val scene = SceneManager()
            val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
            assertTrue(scene.addObject(shape))

            val inspector = TransformInspector(context, scene, onTransformChanged = {})
            val fields = mutableListOf<EditText>()
            collectEditTexts(inspector, fields)
            assertEquals(9, fields.size)
            assertTrue(fields.all { !it.isEnabled })

            assertTrue(scene.selectObject(shape.id))
            inspector.refresh()
            assertTrue(fields.all { it.isEnabled })

            assertTrue(scene.selectObject(null))
            inspector.refresh()
            assertTrue(fields.all { !it.isEnabled })
        }
    }

    @Test
    fun refreshShowsLatestGizmoTransformValuesWhenFieldIsNotFocused() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val scene = SceneManager()
            val shape = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
            assertTrue(scene.addObject(shape))
            assertTrue(scene.selectObject(shape.id))
            val inspector = TransformInspector(context, scene, onTransformChanged = {})
            val fields = mutableListOf<EditText>()
            collectEditTexts(inspector, fields)

            val moved = shape.transform.copy(
                position = shape.transform.position.copy(x = 2.5f, y = -1.25f, z = 4f),
                rotation = shape.transform.rotation.copy(x = 15f, y = 30f, z = 45f),
                scale = shape.transform.scale.copy(x = 2f, y = 3f, z = 4f)
            )
            assertTrue(scene.updateTransform(shape.id, moved))
            inspector.refresh()

            assertEquals("2.5", fields[0].text.toString())
            assertEquals("-1.25", fields[1].text.toString())
            assertEquals("4", fields[2].text.toString())
            assertEquals("15", fields[3].text.toString())
            assertEquals("30", fields[4].text.toString())
            assertEquals("45", fields[5].text.toString())
            assertEquals("2", fields[6].text.toString())
            assertEquals("3", fields[7].text.toString())
            assertEquals("4", fields[8].text.toString())
        }
    }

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
            locationX.performClick()
            assertTrue(locationX.hasFocus())
            locationX.setText("0.1")
            locationX.clearFocus()
            updatedX = scene.getObject(shape.id)?.transform?.position?.x
        }

        assertEquals(0.1f, updatedX!!, 0.0001f)
    }

    @Test
    fun untouchedZeroRigJointFieldsAreEditableImmediately() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var updatedPositionX: Float? = null

        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val scene = SceneManager()
            val inspector = TransformInspector(context, scene, onTransformChanged = {})
            val zero = com.crafts3d.ph.scene.Vector3(0f, 0f, 0f)
            val unit = com.crafts3d.ph.scene.Vector3(1f, 1f, 1f)
            inspector.showRigJoint("Child Bone", zero, zero, unit) { position, _, _ ->
                updatedPositionX = position.x
            }

            val fields = mutableListOf<EditText>()
            collectEditTexts(inspector, fields)
            assertEquals(9, fields.size)
            assertTrue(fields.all { it.isEnabled })
            assertEquals("0", fields[0].text.toString())

            fields[0].performClick()
            assertTrue(fields[0].hasFocus())
            fields[0].setText("2.5")
        }

        assertEquals(2.5f, updatedPositionX!!, 0.0001f)
    }

    private fun collectEditTexts(view: View, output: MutableList<EditText>) {
        if (view is EditText) output += view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) collectEditTexts(view.getChildAt(index), output)
        }
    }
}
