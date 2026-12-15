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

    /**
     * Reparents a bone using Scene Tree Parent/Unparent semantics. A null parent
     * means attach directly beneath the rig root, keeping the skeleton connected.
     * Joint positions are world-space, so the visible position is preserved.
     */
    fun canSetJointParent(jointId: String, parentJointId: String?): Boolean =
        synchronized(lock) {
            val rig = activeRig ?: return@synchronized false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return@synchronized false
            val root = rig.rootJoint ?: return@synchronized false
            if (joint.id == root.id) return@synchronized false
            val parentId = parentJointId ?: root.id
            if (parentId == joint.id || rig.joints.none { it.id == parentId } ||
                joint.parentJointId == parentId) return@synchronized false
            val byId = rig.joints.associateBy { it.id }
            var cursor: RigJoint? = byId[parentId]
            val visited = mutableSetOf<String>()
            while (cursor != null) {
                if (!visited.add(cursor.id) || cursor.id == joint.id) return@synchronized false
                cursor = cursor.parentJointId?.let(byId::get)
            }
            rig.copy(joints = reparentedJoints(rig, jointId, parentId)).isValid()
        }

    fun parentJoint(jointId: String, parentJointId: String): Boolean =
        setJointParentInternal(jointId, parentJointId)

    /** Unparent attaches the bone directly to the rig root, not outside the skeleton. */
    fun unparentJoint(jointId: String): Boolean = setJointParentInternal(jointId, null)

    private fun setJointParentInternal(jointId: String, requestedParentId: String?): Boolean {
        if (!canSetJointParent(jointId, requestedParentId)) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val parentId = requestedParentId ?: rig.rootJoint?.id ?: return false
            val updated = rig.copy(joints = reparentedJoints(rig, jointId, parentId))
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    private fun reparentedJoints(rig: ManualRig, jointId: String, parentId: String): List<RigJoint> {
        val parents = rig.joints.associate { it.id to if (it.id == jointId) parentId else it.parentJointId }
        val parentIds = parents.values.filterNotNull().toSet()
        return rig.joints.map { joint ->
            val role = when {
                joint.role == RigJointRole.ROOT -> RigJointRole.ROOT
                joint.id in parentIds -> RigJointRole.MIDDLE
                else -> RigJointRole.END
            }
            joint.copy(parentJointId = parents[joint.id], role = role)
        }
    }

    /**
     * Moves a selected joint in world space and carries all descendants by the
     * same delta, preserving the existing bone lengths and branch offsets.
     */
    fun moveJoint(jointId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val selected = rig.joints.firstOrNull { it.id == jointId } ?: return false
            if (selected.role == RigJointRole.ROOT) return false
            val dx = position.x - selected.position.x
            val dy = position.y - selected.position.y
            val dz = position.z - selected.position.z
            val byParent = rig.joints.groupBy { it.parentJointId }
            val affected = mutableSetOf<String>()
            fun collect(id: String) {
                if (!affected.add(id)) return
                byParent[id].orEmpty().forEach { collect(it.id) }
            }
            collect(jointId)
            val updated = rig.copy(joints = rig.joints.map { joint ->
                if (joint.id !in affected) joint else joint.copy(
                    position = com.crafts3d.ph.scene.Vector3(
                        joint.position.x + dx, joint.position.y + dy, joint.position.z + dz
                    )
                )
            })
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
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
