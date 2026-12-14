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

    /** Starts a rig on the selected object's world-space root position. */
    fun startRig(rootPosition: com.crafts3d.ph.scene.Vector3): Boolean {
        val rig = ManualRig.create(rootPosition) ?: return false
        synchronized(lock) {
            activeRig = rig
            selectedControlId = rig.rootJoint?.id
        }
        notifyListeners()
        return true
    }

    /** Adds the next connected bone endpoint to the current chain. */
    fun addJoint(position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val updated = rig.appendJoint(position) ?: return false
            activeRig = updated
            selectedControlId = updated.endJoints.singleOrNull()?.id
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Moves any unlocked joint without changing its hierarchy. */
    fun moveJoint(jointId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            if (joint.locked) return false
            val updated = rig.copy(joints = rig.joints.map {
                if (it.id == jointId) it.copy(position = position) else it
            })
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Deletes only a leaf joint; its parent becomes the new chain endpoint. */
    fun deleteJoint(jointId: String): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            if (joint.role == RigJointRole.ROOT || rig.joints.any { it.parentJointId == jointId }) return false
            val parentId = joint.parentJointId ?: return false
            val updated = rig.copy(
                joints = rig.joints.filterNot { it.id == jointId }.map {
                    if (it.id == parentId && it.role != RigJointRole.ROOT) it.copy(role = RigJointRole.END) else it
                },
                ikHandles = rig.ikHandles.filterNot { it.targetJointId == jointId },
                poleTargets = rig.poleTargets.filterNot { it.targetJointId == jointId }
            )
            if (!updated.isValid()) return false
            activeRig = updated
            selectedControlId = parentId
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
