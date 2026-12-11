package com.crafts3d.ph.editor

import android.view.View
import android.view.View.MeasureSpec
import android.widget.EditText
import android.widget.FrameLayout
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.crafts3d.ph.scene.SceneProjectCodec
import com.crafts3d.ph.ui.GlossyIconView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullscreenEditorToolbarTest {
    private fun dp(value: Int): Int {
        val density = InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.displayMetrics.density
        return (value * density + 0.5f).toInt()
    }

    private fun onMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    private fun editor(): FullscreenEditor {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return FullscreenEditor(context)
    }

    private fun panel(editor: FullscreenEditor, fieldName: String): View {
        val field = FullscreenEditor::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        return field.get(editor) as View
    }

    private fun icon(editor: FullscreenEditor, description: String): GlossyIconView =
        (0 until editor.childCount)
            .map { editor.getChildAt(it) }
            .filterIsInstance<GlossyIconView>()
            .single { it.contentDescription == description }

    private fun findByDescription(root: View, description: String): View? {
        if (root.contentDescription == description) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findByDescription(root.getChildAt(index), description)?.let { return it }
            }
        }
        return null
    }

    @Test
    fun floatingToolbarUses44DpTargetsInTheSpecifiedHorizontalOrder() {
        onMain {
            val editor = editor()
            val width = editor.resources.displayMetrics.widthPixels
            val height = dp(220)
            editor.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
            editor.layout(0, 0, width, height)

            val orderedIcons = listOf(
                icon(editor, "Project Menu"),
                icon(editor, "Scene Tree"),
                icon(editor, "Transform Inspector"),
                icon(editor, "Shape Library")
            )
            val expectedLefts = listOf(12, 60, 108, 156).map(::dp)

            orderedIcons.forEachIndexed { index, view ->
                val params = view.layoutParams as FrameLayout.LayoutParams
                assertEquals("Icon touch width", dp(44), params.width)
                assertEquals("Icon touch height", dp(44), params.height)
                assertEquals("Icon minimum width", dp(44), view.minimumWidth)
                assertEquals("Icon minimum height", dp(44), view.minimumHeight)
                assertEquals("Toolbar order/spacing", expectedLefts[index], view.left)
                assertTrue("Toolbar icon must remain inside viewport", view.right <= editor.width)
            }
        }
    }

    @Test
    fun projectMenuSaveAndLoadControlsCallTheActivityCallbacks() {
        onMain {
            var requestedFileName: String? = null
            var loadRequests = 0
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val editor = FullscreenEditor(
                context,
                onSaveRequested = { requestedFileName = it },
                onLoadRequested = { loadRequests++ }
            )
            icon(editor, "Project Menu").performClick()

            val nameField = panel(editor, "projectNameInput") as EditText
            nameField.setText("Hero Character")
            val saveButton = findByDescription(panel(editor, "projectMenu"), "Save project")
            assertTrue("Save project control should exist", saveButton != null)
            saveButton!!.performClick()
            assertEquals("Hero Character.c3d", requestedFileName)

            val loadButton = findByDescription(panel(editor, "projectMenu"), "Load project")
            assertTrue("Load project control should exist", loadButton != null)
            loadButton!!.performClick()
            assertEquals(1, loadRequests)
        }
    }

    @Test
    fun openingToolbarPanelsClosesThePreviouslyOpenPanel() {
        onMain {
            val editor = editor()
            val projectMenu = panel(editor, "projectMenu")
            val sceneTree = panel(editor, "sceneTree")
            val transformInspector = panel(editor, "transformInspector")
            val shapeLibrary = panel(editor, "shapeLibrary")
            val panels = listOf(projectMenu, sceneTree, transformInspector, shapeLibrary)
            panels.forEach { assertEquals(View.GONE, it.visibility) }

            icon(editor, "Project Menu").performClick()
            assertEquals(View.VISIBLE, projectMenu.visibility)
            assertTrue(panels.drop(1).all { it.visibility == View.GONE })

            icon(editor, "Scene Tree").performClick()
            assertEquals(View.VISIBLE, sceneTree.visibility)
            assertTrue(panels.filter { it !== sceneTree }.all { it.visibility == View.GONE })

            icon(editor, "Transform Inspector").performClick()
            assertEquals(View.VISIBLE, transformInspector.visibility)
            assertTrue(panels.filter { it !== transformInspector }.all { it.visibility == View.GONE })

            icon(editor, "Shape Library").performClick()
            assertEquals(View.VISIBLE, shapeLibrary.visibility)
            assertTrue(panels.filter { it !== shapeLibrary }.all { it.visibility == View.GONE })

            icon(editor, "Shape Library").performClick()
            assertFalse(panels.any { it.visibility == View.VISIBLE })
        }
    }

    @Test
    fun editingModeOpensOneHorizontalContextualToolPanel() {
        onMain {
            val editor = editor()
            val toggle = icon(editor, "Editing Mode")
            val panelView = panel(editor, "editingModePanel") as android.widget.HorizontalScrollView
            assertEquals(View.GONE, panelView.visibility)

            toggle.performClick()
            assertEquals(View.VISIBLE, panelView.visibility)
            assertEquals(View.GONE, panel(editor, "viewportHint").visibility)
            val row = panelView.getChildAt(0) as android.widget.LinearLayout
            assertEquals(android.widget.LinearLayout.HORIZONTAL, row.orientation)
            val selectedObject = findByDescription(panelView, "Selected Object")
            assertTrue("Selected Object mode should be present", selectedObject != null)
            assertTrue("Subdivide Tools group should be present", findByDescription(panelView, "Subdivide Tools") != null)
            assertTrue("Select All must belong to Subdivide Tools", findByDescription(panelView, "Select All — Subdivide Tools") != null)
            assertTrue("Whole-shape Subdivide action should be present", findByDescription(panelView, "Subdivide selected shape") != null)
            val faceSection = findByDescription(panelView, "Face Selected")
            assertTrue("Face Selected section should be present", faceSection != null)

            faceSection!!.performClick()
            assertTrue(findByDescription(panelView, "Vertex selection") != null)
            assertTrue(findByDescription(panelView, "Edge selection") != null)
            assertTrue(findByDescription(panelView, "Face selection") != null)
            assertTrue("Extrude must always remain visible in Face Mode", findByDescription(panelView, "Extrude selected face") != null)
            assertTrue("Face Delete must always remain visible in Face Mode", findByDescription(panelView, "Face Delete — remove selected face or create a clear through-hole") != null)
            // The two permanent actions remain present even when no face is selected.
            val selectionField = FullscreenEditor::class.java.getDeclaredField("meshSelectionState")
            selectionField.isAccessible = true
            (selectionField.get(editor) as com.crafts3d.ph.engine.MeshComponentSelectionState).clear()
            val refresh = FullscreenEditor::class.java.getDeclaredMethod("refreshEditingModePanel")
            refresh.isAccessible = true
            refresh.invoke(editor)
            assertTrue("Extrude icon must not depend on a current face selection", findByDescription(panelView, "Extrude selected face") != null)
            assertTrue("Face Delete icon must not depend on a current face selection", findByDescription(panelView, "Face Delete — remove selected face or create a clear through-hole") != null)
            assertTrue("Temporary icon label should be visible", findByDescription(panelView, "Edit Mode label: Extrude") != null)
            assertTrue("Select All stays visible in Face Mode", findByDescription(panelView, "Select All — Subdivide Tools") != null)
            assertTrue("Subdivide stays visible in Face Mode", findByDescription(panelView, "Subdivide selected shape") != null)
            assertTrue("Smooth stays visible in Face Mode", findByDescription(panelView, "Smooth selected shape") != null)
            assertTrue("Loop Cut stays visible in Face Mode", findByDescription(panelView, "Insert centered Loop Cut through connected quad faces") != null)

            val vertex = findByDescription(panelView, "Vertex selection")!!
            assertEquals(dp(44), vertex.layoutParams.width)
            assertEquals(dp(44), vertex.layoutParams.height)
            toggle.performClick()
            assertEquals(View.GONE, panelView.visibility)
        }
    }

    @Test
    fun undoAndRedoPreserveEditModeAndComponentToolState() {
        onMain {
            val editor = editor()
            fun field(name: String): java.lang.reflect.Field =
                FullscreenEditor::class.java.getDeclaredField(name).apply { isAccessible = true }

            val scene = field("scene").get(editor) as com.crafts3d.ph.scene.SceneManager
            val selection = field("meshSelectionState").get(editor) as com.crafts3d.ph.engine.MeshComponentSelectionState
            val cameraInput = field("cameraInput").get(editor)
            val componentEnabled = cameraInput.javaClass.getDeclaredField("componentSelectionEnabled")
                .apply { isAccessible = true }
            val enableComponents = cameraInput.javaClass.getDeclaredMethod(
                "setComponentSelectionEnabled", Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }

            val shape = com.crafts3d.ph.scene.SceneObject(
                name = "History Test Shape",
                type = com.crafts3d.ph.scene.SceneObjectType.SHAPE
            )
            assertTrue(scene.addObject(shape))
            assertTrue(scene.updateTransform(
                shape.id,
                com.crafts3d.ph.scene.Transform3D(
                    position = com.crafts3d.ph.scene.Vector3(2f, 0f, 0f)
                )
            ))

            field("editingModeExpanded").setBoolean(editor, true)
            field("faceSelectedSection").setBoolean(editor, true)
            enableComponents.invoke(cameraInput, true)

            val historyAction = FullscreenEditor::class.java
                .getDeclaredMethod("performHistoryAction", Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }
            val componentPositions = mapOf(
                com.crafts3d.ph.engine.MeshSelectionMode.VERTEX to floatArrayOf(0f, 0f, 0f),
                com.crafts3d.ph.engine.MeshSelectionMode.EDGE to floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f),
                com.crafts3d.ph.engine.MeshSelectionMode.FACE to floatArrayOf(
                    -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f
                )
            )

            for ((mode, positions) in componentPositions) {
                selection.setMode(mode)
                selection.select(shape.id, positions)
                selection.recordFaceTap(shape.id, floatArrayOf(
                    -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f
                ))

                historyAction.invoke(editor, true)
                assertEquals("Undo must not close EditMode", true, field("editingModeExpanded").getBoolean(editor))
                assertEquals("Undo must not leave Face/Object mode", true, field("faceSelectedSection").getBoolean(editor))
                assertEquals("Undo must preserve component mode", mode, selection.mode())
                assertEquals("Undo must preserve component selection", shape.id, selection.snapshot()?.objectId)
                assertEquals("Undo must preserve tool interaction enablement", true, componentEnabled.getBoolean(cameraInput))
                assertEquals(com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_SELECTED, selection.facePairSnapshot().stage)

                historyAction.invoke(editor, false)
                assertEquals("Redo must not close EditMode", true, field("editingModeExpanded").getBoolean(editor))
                assertEquals("Redo must not leave Face/Object mode", true, field("faceSelectedSection").getBoolean(editor))
                assertEquals("Redo must preserve component mode", mode, selection.mode())
                assertEquals("Redo must preserve component selection", shape.id, selection.snapshot()?.objectId)
                assertEquals("Redo must preserve tool interaction enablement", true, componentEnabled.getBoolean(cameraInput))
                assertEquals(com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_SELECTED, selection.facePairSnapshot().stage)
            }
        }
    }
}
