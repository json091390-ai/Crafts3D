package com.crafts3d.ph.rigging

/**
 * Editor-owned shared state for the active Manual Rig and its independent selection.
 *
 * This deliberately does not mutate SceneManager selection: rig controls are not
 * SceneObjects, and a locked root must remain inspectable/selectable.
 */
class ManualRigSession {
    private val lock = Any()
    private var activeRig: ManualRig? = null
    private var selectedControlId: String? = null
    private val listeners = linkedSetOf<() -> Unit>()

    fun snapshot(): ManualRig? = synchronized(lock) { activeRig }

    fun selectedId(): String? = synchronized(lock) { selectedControlId }

    fun setRig(rig: ManualRig?): Boolean {
        if (rig != null && !rig.isValid()) return false
        val changed = synchronized(lock) {
            activeRig = rig
            if (rig == null || !containsControl(rig, selectedControlId)) {
                selectedControlId = null
            }
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Selects a joint or independent rig control without changing scene-object selection. */
    fun select(controlId: String?): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (controlId != null && !containsControl(rig, controlId)) return false
            if (selectedControlId == controlId) return true
            selectedControlId = controlId
            true
        }
        notifyListeners()
        return changed
    }

    /** Moves an independent IK Handle in world space; joints remain untouched. */
    fun moveIkHandle(handleId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (rig.ikHandles.none { it.id == handleId }) return false
            val updated = rig.copy(
                ikHandles = rig.ikHandles.map { handle ->
                    if (handle.id == handleId) handle.copy(position = position) else handle
                }
            )
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun addListener(listener: () -> Unit) {
        synchronized(lock) { listeners.add(listener) }
    }

    fun removeListener(listener: () -> Unit) {
        synchronized(lock) { listeners.remove(listener) }
    }

    private fun containsControl(rig: ManualRig, id: String?): Boolean =
        id != null && (rig.joints.any { it.id == id } ||
            rig.ikHandles.any { it.id == id } || rig.poleTargets.any { it.id == id })

    private fun notifyListeners() {
        val callbacks = synchronized(lock) { listeners.toList() }
        callbacks.forEach { it.invoke() }
    }
}
