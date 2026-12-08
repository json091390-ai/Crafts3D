package com.crafts3d.ph.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackFrameStepperTest {
    @Test fun advancesNormallyBeforeEndFrame() {
        assertEquals(6, PlaybackFrameStepper.nextFrame(5, 0, 10, false))
        assertEquals(6, PlaybackFrameStepper.nextFrame(5, 0, 10, true))
    }

    @Test fun wrapsToStartWhenLoopIsEnabledAtEndFrame() {
        assertEquals(2, PlaybackFrameStepper.nextFrame(10, 2, 10, true))
    }

    @Test fun stopsAtEndFrameWhenLoopIsDisabled() {
        assertNull(PlaybackFrameStepper.nextFrame(10, 2, 10, false))
    }

    @Test fun supportsSingleFrameRange() {
        assertEquals(7, PlaybackFrameStepper.nextFrame(7, 7, 7, true))
        assertNull(PlaybackFrameStepper.nextFrame(7, 7, 7, false))
    }

    @Test fun rejectsInvalidRange() {
        assertNull(PlaybackFrameStepper.nextFrame(5, 10, 2, true))
    }
}