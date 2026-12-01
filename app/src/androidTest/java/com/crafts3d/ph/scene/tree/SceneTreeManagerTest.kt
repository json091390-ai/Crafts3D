package com.crafts3d.ph.scene.tree

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SceneTreeManagerTest {
    @Test
    fun nestedBranchesKeepCorrectConnectorMetadata() {
        val scene = SceneManager()
        val mother = scene.addGroup("Mother")!!
        val rootSibling = scene.addGroup("Root Sibling")!!
        val childA = scene.addGroup("Child A")!!
        val childB = scene.addGroup("Child B")!!
        val shapeA = SceneObject(name = "Cube A", type = SceneObjectType.SHAPE)
        val shapeB = SceneObject(name = "Cube B", type = SceneObjectType.SHAPE)
        assertTrue(scene.addObject(shapeA))
        assertTrue(scene.addObject(shapeB))
        assertTrue(scene.setParent(childA.id, mother.id))
        assertTrue(scene.setParent(childB.id, mother.id))
        assertTrue(scene.setParent(shapeA.id, childA.id))
        assertTrue(scene.setParent(shapeB.id, childB.id))

        val items = SceneTreeManager(scene).items()
        val motherRow = items.single { it.id == mother.id }
        val childARow = items.single { it.id == childA.id }
        val shapeARow = items.single { it.id == shapeA.id }
        val childBRow = items.single { it.id == childB.id }
        val shapeBRow = items.single { it.id == shapeB.id }

        assertEquals(0, motherRow.depth)
        assertEquals(1, childARow.depth)
        assertEquals(2, shapeARow.depth)
        assertEquals(1, childBRow.depth)
        assertEquals(2, shapeBRow.depth)
        assertFalse(childARow.isLastSibling)
        assertTrue(childBRow.isLastSibling)
        assertTrue(childARow.ancestorContinues.single())
        assertTrue(shapeARow.ancestorContinues[0])
        assertFalse(shapeARow.ancestorContinues[1])
        assertTrue(childBRow.ancestorContinues.single())
        assertTrue(shapeBRow.ancestorContinues[0])
        assertFalse(shapeBRow.ancestorContinues[1])
        assertEquals(0, items.single { it.id == rootSibling.id }.depth)
    }

    @Test
    fun collapsedParentHidesItsDescendants() {
        val scene = SceneManager()
        val mother = scene.addGroup("Mother")!!
        val child = scene.addGroup("Child")!!
        assertTrue(scene.setParent(child.id, mother.id))
        val manager = SceneTreeManager(scene)

        manager.toggleExpanded(mother.id)

        assertEquals(listOf(mother.id), manager.items().map { it.id })
    }
    @Test
    fun connectorBranchIsActuallyDrawnInSceneTreeRow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val scene = SceneManager()
            val mother = scene.addGroup("Mother")!!
            val child = scene.addGroup("Child")!!
            assertTrue(scene.setParent(child.id, mother.id))

            val rows = SceneTreeAdapter(
                context,
                SceneTreeManager(scene),
                SceneTreeRenderer(context),
                {},
                {}
            ).buildRows()
            val density = context.resources.displayMetrics.density
            val width = (320f * density).toInt()
            rows.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            rows.layout(0, 0, width, rows.measuredHeight)

            val bitmap = Bitmap.createBitmap(width, rows.measuredHeight, Bitmap.Config.ARGB_8888)
            rows.draw(Canvas(bitmap))
            val branchPixel = bitmap.getPixel((9f * density).toInt(), (45f * density).toInt())
            assertEquals(Color.rgb(91, 116, 143), branchPixel)
            bitmap.recycle()
        }
    }

    @Test
    fun expandedRowsShowUpChevronAndCollapsedRowsShowDownChevron() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val scene = SceneManager()
            val mother = scene.addGroup("Mother")!!
            val child = scene.addGroup("Child")!!
            assertTrue(scene.setParent(child.id, mother.id))
            val manager = SceneTreeManager(scene)

            fun disclosureRotation(): Float {
                val rows = SceneTreeAdapter(context, manager, SceneTreeRenderer(context), {}, {}).buildRows()
                val row = rows.getChildAt(0) as LinearLayout
                val lead = row.getChildAt(0) as LinearLayout
                return lead.getChildAt(0).rotation
            }

            assertEquals(180f, disclosureRotation(), 0.01f)
            manager.toggleExpanded(mother.id)
            assertEquals(0f, disclosureRotation(), 0.01f)
        }
    }

    @Test
    fun sceneTreeChevronActuallyCollapsesAndExpandsThePanel() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val tree = SceneTree(context, SceneManager())
            val header = tree.getChildAt(0) as LinearLayout
            val scroll = tree.getChildAt(1)
            val chevron = header.getChildAt(header.childCount - 1)

            assertEquals(View.VISIBLE, scroll.visibility)
            assertEquals(180f, chevron.rotation, 0.01f)
            chevron.performClick()
            assertEquals(View.GONE, scroll.visibility)
            assertEquals(0f, chevron.rotation, 0.01f)
            chevron.performClick()
            assertEquals(View.VISIBLE, scroll.visibility)
            assertEquals(180f, chevron.rotation, 0.01f)
        }
    }

}
