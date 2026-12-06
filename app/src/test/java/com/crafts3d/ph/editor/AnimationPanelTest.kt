package com.crafts3d.ph.editor

import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AnimationPanelTest {
    @Test
    fun panelIsHorizontalAndStartsWithAnEmptyTimeline() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())

        assertEquals(LinearLayout.HORIZONTAL, panel.orientation)
        assertEquals("Animation Panel", panel.contentDescription)
        assertNotNull(findText(panel, "NO ANIMATION TRACKS YET"))
        assertNotNull(findText(panel, "0001"))
    }

    private fun findText(view: android.view.View, expected: String): TextView? {
        if (view is TextView && view.text.toString() == expected) return view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) {
                findText(view.getChildAt(index), expected)?.let { return it }
            }
        }
        return null
    }
}
