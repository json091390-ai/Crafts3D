package com.crafts3d.ph.editor

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AnimationPanelTest {
    @Test
    fun animationPanelContainsHorizontalSeventyDpStateStrip() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())

        assertEquals(LinearLayout.HORIZONTAL, panel.orientation)
        assertEquals("Animation Panel", panel.contentDescription)
        assertEquals(
            (70 * panel.resources.displayMetrics.density).toInt(),
            panel.timelinePanel.layoutParams.height
        )
        assertEquals(0, panel.timelinePanel.stateCount())
    }

    @Test
    fun eachStateOwnsAnIndependentTimelineThatTogglesWithoutClosingOthers() {
        val timeline = AnimationPanel(RuntimeEnvironment.getApplication()).timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")
        assertNotNull(addState)

        addState!!.performClick()
        addState.performClick()
        addState.performClick()
        assertEquals(3, timeline.stateCount())

        val a = timeline.timelineForState("A")!!
        val b = timeline.timelineForState("B")!!
        val c = timeline.timelineForState("C")!!
        assertEquals(View.GONE, a.visibility)
        assertEquals(View.GONE, b.visibility)
        assertEquals(View.GONE, c.visibility)

        findViewWithDescription(timeline, "State A")!!.performClick()
        findViewWithDescription(timeline, "State B")!!.performClick()
        assertEquals(View.VISIBLE, a.visibility)
        assertEquals(View.VISIBLE, b.visibility)
        assertEquals(View.GONE, c.visibility)

        findViewWithDescription(timeline, "State A")!!.performClick()
        assertEquals(View.GONE, a.visibility)
        assertEquals(View.VISIBLE, b.visibility)
    }

    @Test
    fun nextAlphabetLetterResizesThePreviousStatesTimelineWithinBounds() {
        val timeline = AnimationPanel(RuntimeEnvironment.getApplication()).timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        addState.performClick()
        addState.performClick()
        addState.performClick()

        val a = timeline.timelineForState("A")!!
        val b = timeline.timelineForState("B")!!
        val c = timeline.timelineForState("C")!!
        val initialA = a.layoutParams.width
        val initialB = b.layoutParams.width
        val initialC = c.layoutParams.width

        val widenedA = timeline.resizeTimelineBefore("B", 35)
        assertEquals(initialA + 35, widenedA)
        assertEquals(initialB, b.layoutParams.width)
        assertEquals(initialC, c.layoutParams.width)

        val widenedB = timeline.resizeTimelineBefore("C", 42)
        assertEquals(initialB + 42, widenedB)
        assertEquals(initialA + 35, a.layoutParams.width)

        val minimum = (116 * timeline.resources.displayMetrics.density).toInt()
        val maximum = (480 * timeline.resources.displayMetrics.density).toInt()
        assertEquals(minimum, timeline.resizeTimelineBefore("B", -10000))
        assertEquals(maximum, timeline.resizeTimelineBefore("B", 10000))
        assertEquals(initialA, a.layoutParams.width.coerceAtLeast(minimum))
        assertTrue(timeline.resizeTimelineBefore("A", 20) >= 0)
    }

    @Test
    fun alphabeticStateNamesContinuePastZ() {
        val timeline = AnimationPanel(RuntimeEnvironment.getApplication()).timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        repeat(27) { addState.performClick() }

        assertEquals(27, timeline.stateCount())
        assertNotNull(findViewWithDescription(timeline, "State Z"))
        assertNotNull(findViewWithDescription(timeline, "State AA"))
    }

    private fun findViewWithDescription(view: android.view.View, description: String): android.view.View? {
        if (view.contentDescription == description) return view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) {
                findViewWithDescription(view.getChildAt(index), description)?.let { return it }
            }
        }
        return null
    }
}
