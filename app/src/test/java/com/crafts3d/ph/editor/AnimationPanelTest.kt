package com.crafts3d.ph.editor

import android.os.Looper
import com.crafts3d.ph.animation.AnimationState
import com.crafts3d.ph.animation.AnimationStateMode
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
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class AnimationPanelTest {
    @Test
    fun autoKeyToggleReportsItsStateAndStartsDisabled() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val changes = mutableListOf<Boolean>()
        panel.onAutoKeyChanged = { changes += it }

        val toggle = findViewWithDescription(panel, "Toggle automatic keyframe recording")!!
        assertFalse(panel.isAutoKeyEnabled())
        assertEquals("AUTO —", (toggle as android.widget.TextView).text.toString())

        toggle.performClick()
        assertTrue(panel.isAutoKeyEnabled())
        assertEquals("AUTO ✓", toggle.text.toString())
        assertEquals(listOf(true), changes)

        toggle.performClick()
        assertFalse(panel.isAutoKeyEnabled())
        assertEquals("AUTO —", toggle.text.toString())
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun undoRedoControlsStartDisabledAndInvokeTheirCallbacks() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        var undoCount = 0
        var redoCount = 0
        panel.onUndo = { undoCount++ }
        panel.onRedo = { redoCount++ }

        val undo = findViewWithDescription(panel, "Undo animation edit")!!
        val redo = findViewWithDescription(panel, "Redo animation edit")!!
        assertFalse(undo.isEnabled)
        assertFalse(redo.isEnabled)

        panel.setUndoRedoEnabled(true, false)
        assertTrue(undo.isEnabled)
        assertFalse(redo.isEnabled)
        undo.performClick()
        assertEquals(1, undoCount)
        assertEquals(0, redoCount)

        panel.setUndoRedoEnabled(false, true)
        assertFalse(undo.isEnabled)
        assertTrue(redo.isEnabled)
        redo.performClick()
        assertEquals(1, undoCount)
        assertEquals(1, redoCount)
    }

    @Test
    fun timelinePanelAndEachStateTimelineFillTheirAvailableHeight() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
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
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val timeline = panel.timelinePanel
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
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        repeat(3) { addState.performClick() }

        val a = timeline.timelineForState("A")!!
        val b = timeline.timelineForState("B")!!
        val c = timeline.timelineForState("C")!!
        val initialA = a.layoutParams.width
        val initialB = b.layoutParams.width
        val initialC = c.layoutParams.width

        dragHandle(findViewWithDescription(timeline, "State A")!!, 40f)
        assertEquals(initialA + 40, a.layoutParams.width)
        assertEquals(initialB, b.layoutParams.width)
        assertEquals(initialC, c.layoutParams.width)

        dragHandle(findViewWithDescription(timeline, "State B")!!, 40f)
        assertEquals(initialA + 40, a.layoutParams.width)
        assertEquals(initialB + 40, b.layoutParams.width)
        assertEquals(initialC, c.layoutParams.width)

        dragHandle(findViewWithDescription(timeline, "State C")!!, 40f)
        assertEquals(initialC + 40, c.layoutParams.width)

        // Dragging left shortens only the selected State's own timeline.
        dragHandle(findViewWithDescription(timeline, "State B")!!, -25f)
        assertEquals(initialB + 15, b.layoutParams.width)
        assertEquals(initialA + 40, a.layoutParams.width)
        assertEquals(initialC + 40, c.layoutParams.width)
    }

    @Test
    fun timelineWidthsAreClampedForEveryStateIncludingA() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        repeat(2) { addState.performClick() }

        val minimum = (116 * timeline.resources.displayMetrics.density).toInt()
        val maximum = (480 * timeline.resources.displayMetrics.density).toInt()
        assertEquals(minimum, timeline.resizeTimeline("A", -10000))
        assertEquals(maximum, timeline.resizeTimeline("A", 10000))
        assertEquals(minimum, timeline.resizeTimeline("B", -10000))
    }

    @Test
    fun everyFrameShowsItsDiamondGuideImmediatelyBeforeAnyKeyframeDataExists() {
        val timeline = KeyframeTimeline(RuntimeEnvironment.getApplication(), "A")
        for (frame in 1..24) {
            assertTrue("Missing initial diamond guide at frame $frame", timeline.hasDiamondMarkerAt(frame))
            assertFalse("Guide diamond must not imply a real keyframe at frame $frame", timeline.hasKeyframeAt(frame))
        }
        assertFalse(timeline.hasDiamondMarkerAt(0))
        assertFalse(timeline.hasDiamondMarkerAt(25))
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
    fun stateKeyframeMarkersAreIndependentAndFollowTheSelectedState() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        addState.performClick()
        addState.performClick()

        timeline.setKeyframeFrames(setOf(3, 7))
        assertTrue(timeline.timelineForState("B")!!.hasKeyframeAt(3))
        assertTrue(timeline.timelineForState("B")!!.hasKeyframeAt(7))
        assertFalse(timeline.timelineForState("A")!!.hasKeyframeAt(3))

        findViewWithDescription(timeline, "State A")!!.performClick()
        timeline.setKeyframeFrames(setOf(12))
        assertTrue(timeline.timelineForState("A")!!.hasKeyframeAt(12))
        assertFalse(timeline.timelineForState("A")!!.hasKeyframeAt(3))
        assertTrue(timeline.timelineForState("B")!!.hasKeyframeAt(3))
        assertTrue(timeline.timelineForState("B")!!.hasKeyframeAt(7))
    }

    @Test
    fun timelineRulerUsesTheActiveClipFrameRange() {
        val timeline = KeyframeTimeline(RuntimeEnvironment.getApplication(), "A")
        timeline.setFrameRange(10, 48)
        timeline.setKeyframeFrames(setOf(1, 10, 24, 48, 49))
        timeline.setPlayheadFrame(24)

        assertFalse(timeline.hasDiamondMarkerAt(9))
        assertTrue(timeline.hasDiamondMarkerAt(10))
        assertTrue(timeline.hasDiamondMarkerAt(48))
        assertFalse(timeline.hasDiamondMarkerAt(49))
        assertFalse(timeline.hasKeyframeAt(1))
        assertTrue(timeline.hasKeyframeAt(10))
        assertTrue(timeline.hasKeyframeAt(24))
        assertTrue(timeline.hasKeyframeAt(48))
        val expectedSpacing = 42f * timeline.resources.displayMetrics.density
        assertEquals(expectedSpacing * 38f, timeline.frameNumberCenterPx(48) - timeline.frameNumberCenterPx(10), 0.5f)
        assertEquals(24, timeline.playheadFrame())

        timeline.setPlayheadFrame(100)
        assertEquals(48, timeline.playheadFrame())
    }

    @Test
    fun changingClipRangeHidesAndRestoresOutOfRangeStateMarkersWithoutLosingThem() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        addState.performClick()
        timeline.setKeyframeFrames(setOf(7, 12))

        timeline.setFrameRange(10, 48)
        assertFalse(timeline.timelineForState("A")!!.hasKeyframeAt(7))
        assertTrue(timeline.timelineForState("A")!!.hasKeyframeAt(12))

        timeline.setFrameRange(1, 48)
        assertTrue(timeline.timelineForState("A")!!.hasKeyframeAt(7))
        assertTrue(timeline.timelineForState("A")!!.hasKeyframeAt(12))
    }

    @Test
    fun animationPanelPropagatesDynamicRangeToEveryStateTimeline() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        addState.performClick()
        addState.performClick()

        panel.setFrameRange(5, 36)
        panel.setKeyframeFrames(setOf(5, 24, 36, 37))

        assertTrue(timeline.timelineForState("A")!!.hasDiamondMarkerAt(5))
        assertTrue(timeline.timelineForState("A")!!.hasDiamondMarkerAt(36))
        assertFalse(timeline.timelineForState("A")!!.hasDiamondMarkerAt(4))
        assertFalse(timeline.timelineForState("A")!!.hasKeyframeAt(37))
        assertTrue(timeline.timelineForState("B")!!.hasDiamondMarkerAt(5))
        // State B is active after creation, so it owns the supplied keyframes.
        assertTrue(timeline.timelineForState("B")!!.hasKeyframeAt(24))
        assertTrue(timeline.timelineForState("B")!!.hasKeyframeAt(36))
        assertFalse(timeline.timelineForState("B")!!.hasKeyframeAt(37))
        assertFalse(timeline.timelineForState("A")!!.hasKeyframeAt(24))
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
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        val timeline = panel.timelinePanel
        val addState = findViewWithDescription(timeline, "Add State")!!
        repeat(27) { addState.performClick() }

        assertEquals(27, timeline.stateCount())
        assertNotNull(findViewWithDescription(timeline, "State Z"))
        assertNotNull(findViewWithDescription(timeline, "State AA"))
    }


    /** Unit tests supply a real in-memory State model, matching the editor's production callback path. */
    private fun connectTestStateModel(panel: AnimationPanel) {
        val timeline = panel.timelinePanel
        val states = mutableListOf<AnimationState>()
        var activeId: String? = null
        panel.onAddState = {
            val name = alphabeticNameForTest(states.size)
            val state = AnimationState(
                id = name,
                name = name,
                startFrame = 1,
                endFrame = 24
            )
            states += state
            activeId = state.id
            panel.setAnimationStates(states.toList(), activeId)
        }
        panel.onSelectState = { stateId ->
            activeId = stateId
            panel.setActiveAnimationState(activeId)
        }
    }

    private fun alphabeticNameForTest(index: Int): String {
        var value = index + 1
        val result = StringBuilder()
        while (value > 0) {
            value--
            result.insert(0, ('A'.code + value % 26).toChar())
            value /= 26
        }
        return result.toString()
    }

    private fun dragHandle(view: View, deltaX: Float) {
        val startX = 50f
        val endX = startX + deltaX
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, startX, 10f, 0)
        view.dispatchTouchEvent(down)
        down.recycle()

        // Trigger the real long-press timeout used by StateHandleView.
        shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS)

        val move = MotionEvent.obtain(0L, 601L, MotionEvent.ACTION_MOVE, endX, 10f, 0)
        view.dispatchTouchEvent(move)
        move.recycle()

        val up = MotionEvent.obtain(0L, 602L, MotionEvent.ACTION_UP, endX, 10f, 0)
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

    @Test
    fun stateModeToggleSwitchesBetweenContinuePoseAndIndependent() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        val states = mutableListOf(
            AnimationState(id = "state-a", name = "A", mode = AnimationStateMode.CONTINUE_POSE)
        )
        panel.setAnimationStates(states, "state-a")
        panel.onToggleStateMode = { stateId ->
            val index = states.indexOfFirst { it.id == stateId }
            val current = states[index]
            states[index] = current.copy(
                mode = if (current.mode == AnimationStateMode.CONTINUE_POSE) {
                    AnimationStateMode.INDEPENDENT
                } else {
                    AnimationStateMode.CONTINUE_POSE
                }
            )
            panel.refreshAnimationStateMode(states[index])
        }

        val continueButton = findViewWithDescription(
            panel,
            "Change State A mode from Continue Pose"
        )!!
        assertEquals("C", (continueButton as android.widget.TextView).text.toString())
        continueButton.performClick()

        val independentButton = findViewWithDescription(
            panel,
            "Change State A mode from Independent"
        )!!
        assertEquals(AnimationStateMode.INDEPENDENT, states.single().mode)
        assertEquals("I", (independentButton as android.widget.TextView).text.toString())
        independentButton.performClick()

        assertEquals(AnimationStateMode.CONTINUE_POSE, states.single().mode)
        assertNotNull(findViewWithDescription(panel, "Change State A mode from Continue Pose"))
    }

    @Test
    fun keyframeClipboardControlsReportSelectedFrameForCopyPasteAndMove() {
        val panel = AnimationPanel(RuntimeEnvironment.getApplication())
        connectTestStateModel(panel)
        panel.setFrameRange(1, 48)
        panel.setPlayheadFrame(17)
        val actions = mutableListOf<Pair<String, Int>>()
        panel.onCopyKeyframes = { actions += "copy" to it }
        panel.onPasteKeyframes = { actions += "paste" to it }
        panel.onMoveKeyframes = { actions += "move" to it }

        findViewWithDescription(panel, "Copy all keyframes at selected frame")!!.performClick()
        findViewWithDescription(panel, "Paste copied keyframes at selected frame")!!.performClick()
        findViewWithDescription(panel, "Move all keyframes from selected frame")!!.performClick()

        assertEquals(listOf("copy" to 17, "paste" to 17, "move" to 17), actions)
    }

}
