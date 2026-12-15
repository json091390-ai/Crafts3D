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
    private val selectedJointIds = linkedSetOf<String>()
    private val listeners = linkedSetOf<() -> Unit>()

    fun snapshot(): ManualRig? = synchronized(lock) { activeRig }

    fun selectedId(): String? = synchronized(lock) { selectedControlId }

    /** Returns the current multi-selection of non-root bones in stable insertion order. */
    fun selectedJointIds(): List<String> = synchronized(lock) { selectedJointIds.toList() }

    /** Toggles one non-root bone while keeping the latest selected bone active. */
    fun toggleJointSelection(jointId: String): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            if (joint.role == RigJointRole.ROOT) return false
            if (!selectedJointIds.add(jointId)) {
                selectedJointIds.remove(jointId)
                if (selectedControlId == jointId) selectedControlId = selectedJointIds.lastOrNull()
            } else selectedControlId = jointId
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun setRig(rig: ManualRig?): Boolean {
        if (rig != null && !rig.isValid()) return false
        val changed = synchronized(lock) {
            activeRig = rig
            if (rig == null) {
                selectedControlId = null
                selectedJointIds.clear()
            } else {
                selectedJointIds.retainAll(rig.joints.filter { it.role != RigJointRole.ROOT }.map { it.id }.toSet())
                if (!containsControl(rig, selectedControlId)) selectedControlId = null
                if (selectedControlId == null && selectedJointIds.isNotEmpty()) selectedControlId = selectedJointIds.last()
                if (selectedControlId != null && rig.joints.none { it.id == selectedControlId }) selectedJointIds.clear()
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
            if (selectedControlId == controlId && (controlId == null || selectedJointIds == setOf(controlId))) return true
            selectedControlId = controlId
            selectedJointIds.clear()
            if (controlId != null && rig.joints.any { it.id == controlId && it.role != RigJointRole.ROOT }) selectedJointIds.add(controlId)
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

    /**
     * Rotates all descendants of a selected joint around that joint's world-space
     * pivot. The pivot joint and independent IK targets remain fixed.
     */
    fun rotateJoint(
        jointId: String,
        axisX: Float,
        axisY: Float,
        axisZ: Float,
        degrees: Float
    ): Boolean {
        if (!axisX.isFinite() || !axisY.isFinite() || !axisZ.isFinite() ||
            !degrees.isFinite()) return false
        val axisLength = kotlin.math.sqrt(axisX * axisX + axisY * axisY + axisZ * axisZ)
        if (axisLength <= 0.000001f) return false
        val ux = axisX / axisLength
        val uy = axisY / axisLength
        val uz = axisZ / axisLength
        val radians = Math.toRadians(degrees.toDouble())
        val cosine = kotlin.math.cos(radians).toFloat()
        val sine = kotlin.math.sin(radians).toFloat()

        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val pivotJoint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            if (pivotJoint.role == RigJointRole.ROOT) return false
            val byParent = rig.joints.groupBy { it.parentJointId }
            val affected = mutableSetOf<String>()
            fun collectChildren(parentId: String) {
                byParent[parentId].orEmpty().forEach { child ->
                    if (affected.add(child.id)) collectChildren(child.id)
                }
            }
            collectChildren(jointId)
            if (affected.isEmpty()) return false

            val px = pivotJoint.position.x
            val py = pivotJoint.position.y
            val pz = pivotJoint.position.z
            val updated = rig.copy(joints = rig.joints.map { joint ->
                if (joint.id !in affected) joint else {
                    val vx = joint.position.x - px
                    val vy = joint.position.y - py
                    val vz = joint.position.z - pz
                    val dot = ux * vx + uy * vy + uz * vz
                    val crossX = uy * vz - uz * vy
                    val crossY = uz * vx - ux * vz
                    val crossZ = ux * vy - uy * vx
                    joint.copy(position = com.crafts3d.ph.scene.Vector3(
                        px + vx * cosine + crossX * sine + ux * dot * (1f - cosine),
                        py + vy * cosine + crossY * sine + uy * dot * (1f - cosine),
                        pz + vz * cosine + crossZ * sine + uz * dot * (1f - cosine)
                    ))
                }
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

    /**
     * Moves an independent Bone Handle as an IK target. FABRIK solves only the
     * bound joint's root ancestry chain; the root stays anchored, segment lengths
     * remain fixed, and sibling branches are not translated with the target.
     */
    fun moveBoneHandle(handleId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val handle = rig.boneHandles.firstOrNull { it.id == handleId } ?: return false
            val solved = ManualRigSolver.solveToTarget(rig, handle.sourceJointId, position)?.rig
                ?: return false
            val updated = solved.copy(
                boneHandles = solved.boneHandles.map { current ->
                    if (current.id == handleId) current.copy(position = position) else current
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
            rig.ikHandles.any { it.id == id } || rig.poleTargets.any { it.id == id } ||
            rig.boneHandles.any { it.id == id })

    private fun notifyListeners() {
        val callbacks = synchronized(lock) { listeners.toList() }
        callbacks.forEach { it.invoke() }
    }
}
