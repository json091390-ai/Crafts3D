package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import com.crafts3d.ph.R

/** Actions available from the six-button playback strip. */
enum class PlaybackAction {
    GO_TO_START, STEP_BACK, PLAY, PAUSE, STEP_FORWARD, GO_TO_END
}

/** Six playback actions with 35dp touch targets, 20dp icons and 2dp gaps. */
class PlaybackControls(
    context: Context,
    private val onAction: (PlaybackAction) -> Unit = {}
) : LinearLayout(context) {
    companion object {
        const val BUTTON_SIZE_DP = 35
        const val BUTTON_GAP_DP = 2
        const val BUTTON_COUNT = 6
        const val TOTAL_WIDTH_DP = BUTTON_COUNT * BUTTON_SIZE_DP + (BUTTON_COUNT - 1) * BUTTON_GAP_DP
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false

        val actions = listOf(
            Triple(R.drawable.ic_anim_skip_back, "Stop / Go to Start", PlaybackAction.GO_TO_START),
            Triple(R.drawable.ic_anim_rewind, "Rewind one frame", PlaybackAction.STEP_BACK),
            Triple(R.drawable.ic_anim_play, "Play", PlaybackAction.PLAY),
            Triple(R.drawable.ic_anim_pause, "Pause", PlaybackAction.PAUSE),
            Triple(R.drawable.ic_anim_fast_forward, "Forward one frame", PlaybackAction.STEP_FORWARD),
            Triple(R.drawable.ic_anim_skip_forward, "Go to End", PlaybackAction.GO_TO_END)
        )
        actions.forEachIndexed { index, (iconRes, description, action) ->
            addView(
                AnimationActionButton(context, iconRes, description, BUTTON_SIZE_DP) {
                    onAction(action)
                },
                LayoutParams(dp(BUTTON_SIZE_DP), dp(BUTTON_SIZE_DP)).apply {
                    if (index != actions.lastIndex) marginEnd = dp(BUTTON_GAP_DP)
                }
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
