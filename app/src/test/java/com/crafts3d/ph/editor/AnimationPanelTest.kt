package com.crafts3d.ph.editor

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AnimationPanelTest {
    @Test
    fun timelinePanelAndEachStateTimelineFillTheirAvailableHeight() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        assertEquals(LinearLayout.HORIZONTAL, panel.orientation)
        assertEquals("Animation Panel", panel.contentDescription)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, panel.timelinePanel.layoutParams.height)

        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        addState.performClick()
        val stateTimeline = timeline.timelineForState("A")!!
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, stateTimeline.layoutParams.height)
        assertEquals(1, timeline.stateCount())
    }

    @Test
    fun eachStateOwnsAnIndependentTimelineThatTogglesWithoutClosingOthers() {
        val timeline = AnimationPanel(RuntimeEnvironment.getApplication()).timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        repeat(3) { addState.performClick() }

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
    fun everyAlphabetLetterResizesItsOwnTimeline() {
        val timeline = AnimationPanel(RuntimeEnvironment.getApplication()).timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        repeat(3) { addState.performClick() }

        val a = timeline.timelineForState("A")!!
        val b = timeline.timelineForState("B")!!
        val c = timeline.timelineForState("C")!!
        val initialA = a.layoutParams.width
        val initialB = b.layoutParams.width
        val initialC = c.layoutParams.width

        dragHandle(findViewWithDescription(timeline, "State A")!!)
        assertEquals(initialA + 40, a.layoutParams.width)
        assertEquals(initialB, b.layoutParams.width)
        assertEquals(initialC, c.layoutParams.width)

        dragHandle(findViewWithDescription(timeline, "State B")!!)
        assertEquals(initialA + 40, a.layoutParams.width)
        assertEquals(initialB + 40, b.layoutParams.width)
        assertEquals(initialC, c.layoutParams.width)

        dragHandle(findViewWithDescription(timeline, "State C")!!)
        assertEquals(initialC + 40, c.layoutParams.width)
    }

    @Test
    fun timelineWidthsAreClampedForEveryStateIncludingA() {
        val timeline = AnimationPanel(RuntimeEnvironment.getApplication()).timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        repeat(2) { addState.performClick() }

        val minimum = (116 * timeline.resources.displayMetrics.density).toInt()
        val maximum = (480 * timeline.resources.displayMetrics.density).toInt()
        assertEquals(minimum, timeline.resizeTimeline("A", -10000))
        assertEquals(maximum, timeline.resizeTimeline("A", 10000))
        assertEquals(minimum, timeline.resizeTimeline("B", -10000))
    }

    @Test
    fun rulerKeyframeDiamondAndPlayheadUseTheSameFrameCenter() {
        val timeline = KeyframeTimeline(RuntimeEnvironment.getApplication(), "A")
        val frame = 7
        timeline.setKeyframeFrames(setOf(frame))
        timeline.setPlayheadFrame(frame)

        assertTrue(timeline.hasKeyframeAt(frame))
        assertFalse(timeline.hasKeyframeAt(frame + 1))
        val tickX = timeline.rulerTickCenterPx(frame)
        assertEquals(tickX, timeline.frameNumberCenterPx(frame), 0f)
        assertEquals(tickX, timeline.keyframeDiamondCenterPx(frame), 0f)
        assertEquals(tickX, timeline.playheadCenterPx(frame), 0f)
        assertEquals(frame, timeline.playheadFrame())

        timeline.setKeyframeFrames(emptySet())
        assertFalse(timeline.hasKeyframeAt(frame))
    }

    @Test
    fun playheadFrameCanMoveForwardAndBackwardAcrossTheRuler() {
        val timeline = KeyframeTimeline(RuntimeEnvironment.getApplication(), "A")
        timeline.setPlayheadFrame(12)
        assertEquals(12, timeline.playheadFrame())
        timeline.setPlayheadFrame(4)
        assertEquals(4, timeline.playheadFrame())
    }

    @Test
    fun horizontalScrollbarIsAnchoredAtTheBottomOfKeyframeTimeline() {
        val timeline = KeyframeTimeline(RuntimeEnvironment.getApplication(), "A")
        val scrollbar = findViewWithDescription(timeline, "Horizontal Timeline Scrollbar for State A")
        assertNotNull(scrollbar)
        assertEquals(10, (scrollbar!!.layoutParams.height /
            timeline.resources.displayMetrics.density).toInt())
        assertEquals(2, timeline.childCount)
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

    private fun dragHandle(view: View) {
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        view.dispatchTouchEvent(down)
        down.recycle()

        assertTrue(view.performLongClick())

        val move = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_MOVE, 50f, 10f, 0)
        view.dispatchTouchEvent(move)
        move.recycle()

        val up = MotionEvent.obtain(0L, 2L, MotionEvent.ACTION_UP, 50f, 10f, 0)
        view.dispatchTouchEvent(up)
        up.recycle()
    }

    private fun findViewWithDescription(view: View, description: String): View? {
        if (view.contentDescription == description) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findViewWithDescription(view.getChildAt(index), description)?.let { return it }
            }
        }
        return null
    }
}
