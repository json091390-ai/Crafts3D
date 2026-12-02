package com.crafts3d.ph.editor

import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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

    @Test
    fun floatingToolbarUses44DpTargetsInTheSpecifiedHorizontalOrder() {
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

    @Test
    fun openingToolbarPanelsClosesThePreviouslyOpenPanel() {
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
