package com.crafts3d.ph.editor

import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AnimationPanelTest {
    @Test
    fun animationPanelContainsHorizontalSeventyDpTimelineAndSharedKeyframePanel() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())

        assertEquals(LinearLayout.HORIZONTAL, panel.orientation)
        assertEquals("Animation Panel", panel.contentDescription)
        assertEquals(
            (70 * panel.resources.displayMetrics.density).toInt(),
            panel.timelinePanel.layoutParams.height
        )
        assertEquals(View.GONE, panel.keyframeTimeline.visibility)
    }

    @Test
    fun addStateCreatesAlphabeticItemsAndSelectionUpdatesTheSharedKeyframeTimeline() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")
        assertNotNull(addState)

        addState!!.performClick()
        addState.performClick()
        assertEquals(2, timeline.stateCount())

        timeline.selectState("A")
        assertEquals(View.VISIBLE, panel.keyframeTimeline.visibility)
        assertEquals("Keyframe Timeline for State A", panel.keyframeTimeline.contentDescription)

        timeline.selectState("B")
        assertEquals("Keyframe Timeline for State B", panel.keyframeTimeline.contentDescription)
        assertEquals(4, panel.childCount)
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
