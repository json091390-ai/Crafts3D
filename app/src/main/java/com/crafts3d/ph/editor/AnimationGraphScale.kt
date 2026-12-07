package com.crafts3d.ph.editor

/** Maps one animation component to its own normalized graph lane. */
internal object AnimationGraphScale {
    fun normalize(value: Float, minValue: Float, maxValue: Float): Float {
        val range = maxValue - minValue
        if (!range.isFinite() || range <= 0f) return 0.5f
        return ((value - minValue) / range).coerceIn(0f, 1f)
    }
}
