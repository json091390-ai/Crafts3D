package com.crafts3d.ph.editor

import android.app.Activity
import android.widget.EditText
import android.view.View
import android.view.ViewGroup
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TransformInspectorTest {
    @Test
    fun multipleKeystrokesProduceOneAutoKeyCallbackWhenFieldIsFinalized() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(cube))
        assertTrue(scene.selectObject(cube.id))

        val changes = mutableListOf<Triple<String, Transform3D, Transform3D>>()
        val inspector = TransformInspector(RuntimeEnvironment.getApplication(), scene) { id, before, after ->
            changes += Triple(id, before, after)
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inspector)
        shadowOf(android.os.Looper.getMainLooper()).idle()

        val positionX = findEditTexts(inspector).first()
        assertNotNull(positionX)
        positionX.requestFocus()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        positionX.setText("1")
        positionX.setText("12")
        assertEquals("Live preview must not create Auto Key events", 0, changes.size)
        assertEquals(12f, scene.getObject(cube.id)!!.transform.position.x, 0f)

        positionX.clearFocus()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1, changes.size)
        assertEquals(cube.id, changes.single().first)
        assertEquals(0f, changes.single().second.position.x, 0f)
        assertEquals(12f, changes.single().third.position.x, 0f)
    }

    @Test
    fun switchingNumericFieldsFinalizesEachEditOnce() {
        val scene = SceneManager()
        val cube = SceneObject(name = "Cube", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(cube))
        assertTrue(scene.selectObject(cube.id))

        val changes = mutableListOf<Triple<String, Transform3D, Transform3D>>()
        val inspector = TransformInspector(RuntimeEnvironment.getApplication(), scene) { id, before, after ->
            changes += Triple(id, before, after)
        }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setContentView(inspector)
        shadowOf(android.os.Looper.getMainLooper()).idle()

        val fields = findEditTexts(inspector)
        assertTrue(fields.size >= 2)
        fields[0].requestFocus()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        fields[0].setText("3")
        fields[1].requestFocus()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals("Changing fields should finalize the previous edit once", 1, changes.size)
        assertEquals(3f, scene.getObject(cube.id)!!.transform.position.x, 0f)

        fields[1].setText("4")
        fields[1].clearFocus()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(2, changes.size)
        assertEquals(4f, scene.getObject(cube.id)!!.transform.position.y, 0f)
    }

    private fun findEditTexts(view: View): List<EditText> {
        if (view is EditText) return listOf(view)
        if (view !is ViewGroup) return emptyList()
        return (0 until view.childCount).flatMap { findEditTexts(view.getChildAt(it)) }
    }
}
