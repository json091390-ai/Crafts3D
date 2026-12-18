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
    /** Immutable starting pose for the currently active rig identity. */
    private var restPoseRig: ManualRig? = null
    private var selectedControlId: String? = null
    private val selectedJointIds = linkedSetOf<String>()
    private val listeners = linkedSetOf<() -> Unit>()
    private val editUndoHistory = mutableListOf<ManualRig>()
    private val editRedoHistory = mutableListOf<ManualRig>()
    private var pendingEditBefore: ManualRig? = null
    /** Original-to-mirrored joint identity pairs created by MIRROR BONES. */
    private val mirrorJointPairs = linkedMapOf<String, String>()
    private var liveMirrorEnabled = false
    private var liveMirrorCenterX = 0f
    /** Pose editing is isolated from structural Bone Edit Mode. */
    private var poseMode = false

    /**
     * Returns a coherent rig snapshot. Bone Handles marked as following are placed
     * at their source joint plus the persisted world-space offset; the first drag
     * clears that mode so later source-pose changes cannot pull the control away.
     */
    fun snapshot(): ManualRig? = synchronized(lock) {
        val rig = activeRig ?: return@synchronized null
        val byId = rig.joints.associateBy { it.id }
        val synchronizedHandles = rig.boneHandles.map { handle ->
            val source = byId[handle.sourceJointId]
            if (handle.followsSource && source != null) {
                handle.copy(position = com.crafts3d.ph.scene.Vector3(
                    source.position.x + handle.sourceOffset.x,
                    source.position.y + handle.sourceOffset.y,
                    source.position.z + handle.sourceOffset.z
                ))
            } else handle
        }
        rig.copy(boneHandles = synchronizedHandles).also { activeRig = it }
    }

    fun selectedId(): String? = synchronized(lock) { selectedControlId }

    /** Switch between structural rig editing and non-destructive pose editing. */
    fun setPoseMode(enabled: Boolean): Boolean {
        val changed = synchronized(lock) {
            if (activeRig == null) return false
            if (poseMode == enabled) return@synchronized false
            poseMode = enabled
            true
        }
        if (changed) notifyListeners()
        return synchronized(lock) { activeRig != null }
    }

    fun isPoseMode(): Boolean = synchronized(lock) { poseMode }

    /** Begin one user gesture so many pointer-move updates become a single Undo step. */
    fun beginEditTransaction(): Boolean = synchronized(lock) {
        if (pendingEditBefore != null) return@synchronized true
        val rig = activeRig ?: return@synchronized false
        pendingEditBefore = rig
        true
    }

    /** Commit the current gesture to the rig-only Undo history. */
    fun commitEditTransaction(): Boolean {
        val changed = synchronized(lock) {
            val before = pendingEditBefore ?: return false
            pendingEditBefore = null
            val after = activeRig ?: return false
            if (before == after) return false
            editUndoHistory += before
            if (editUndoHistory.size > 100) editUndoHistory.removeAt(0)
            editRedoHistory.clear()
            true
        }
        return changed
    }

    /** Cancel a gesture and restore its exact pre-drag rig snapshot. */
    fun cancelEditTransaction(): Boolean {
        val changed = synchronized(lock) {
            val before = pendingEditBefore ?: return false
            pendingEditBefore = null
            if (activeRig == before) return false
            activeRig = before
            if (!containsControl(before, selectedControlId)) selectedControlId = null
            selectedJointIds.retainAll(before.joints.map { it.id }.toSet())
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun undoEdit(): Boolean {
        val changed = synchronized(lock) {
            if (pendingEditBefore != null || editUndoHistory.isEmpty()) return false
            val current = activeRig ?: return false
            val previous = editUndoHistory.removeAt(editUndoHistory.lastIndex)
            editRedoHistory += current
            activeRig = previous
            if (!containsControl(previous, selectedControlId)) selectedControlId = null
            selectedJointIds.retainAll(previous.joints.map { it.id }.toSet())
            if (selectedControlId == null && selectedJointIds.isNotEmpty()) selectedControlId = selectedJointIds.last()
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun redoEdit(): Boolean {
        val changed = synchronized(lock) {
            if (pendingEditBefore != null || editRedoHistory.isEmpty()) return false
            val current = activeRig ?: return false
            val next = editRedoHistory.removeAt(editRedoHistory.lastIndex)
            editUndoHistory += current
            activeRig = next
            if (!containsControl(next, selectedControlId)) selectedControlId = null
            selectedJointIds.retainAll(next.joints.map { it.id }.toSet())
            if (selectedControlId == null && selectedJointIds.isNotEmpty()) selectedControlId = selectedJointIds.last()
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Enable symmetry for the joint pairs created by MIRROR BONES. */
    fun setLiveMirrorEnabled(enabled: Boolean, centerX: Float = liveMirrorCenterX): Boolean {
        if (!centerX.isFinite()) return false
        return synchronized(lock) {
            if (enabled && mirrorJointPairs.isEmpty()) return@synchronized false
            liveMirrorCenterX = centerX
            liveMirrorEnabled = enabled
            true
        }
    }

    fun isLiveMirrorEnabled(): Boolean = synchronized(lock) { liveMirrorEnabled }

    /** Reflect every paired joint from the side being edited to its opposite side. */
    private fun applyLiveMirrorLocked(rig: ManualRig, editedJointId: String): ManualRig {
        if (!liveMirrorEnabled || mirrorJointPairs.isEmpty()) return rig
        val reversePairs = mirrorJointPairs.entries.associate { it.value to it.key }
        val editingOriginalSide = editedJointId in mirrorJointPairs || editedJointId !in reversePairs
        val jointsById = rig.joints.associateBy { it.id }
        val updatedById = jointsById.toMutableMap()
        mirrorJointPairs.forEach { (originalId, mirrorId) ->
            val sourceId = if (editingOriginalSide) originalId else mirrorId
            val targetId = if (editingOriginalSide) mirrorId else originalId
            val source = jointsById[sourceId] ?: return@forEach
            val target = jointsById[targetId] ?: return@forEach
            // A locked counterpart is an intentional hard stop, not a mirror target.
            if (target.locked) return@forEach
            updatedById[targetId] = target.copy(
                position = com.crafts3d.ph.scene.Vector3(
                    liveMirrorCenterX * 2f - source.position.x,
                    source.position.y,
                    source.position.z
                ),
                // Reflection across YZ preserves the X axial rotation and reverses Y/Z.
                rotation = com.crafts3d.ph.scene.Vector3(
                    source.rotation.x, -source.rotation.y, -source.rotation.z
                ),
                scale = source.scale
            )
        }
        val updated = rig.copy(joints = rig.joints.map { updatedById[it.id] ?: it })
        return if (updated.isValid()) updated else rig
    }

    /**
     * Re-captures the current rig as its rest pose. Call after importing or loading
     * a project; normal solver updates never overwrite this snapshot.
     */
    fun captureRestPose(): Boolean {
        val captured = synchronized(lock) {
            val rig = activeRig ?: return false
            if (!rig.isValid()) return false
            restPoseRig = rig
            true
        }
        return captured
    }

    /** Restores the captured pose while retaining the rig identity and valid selection. */
    fun resetToRestPose(): Boolean {
        val changed = synchronized(lock) {
            val rest = restPoseRig ?: return false
            val current = activeRig ?: return false
            if (current.id != rest.id || !rest.isValid()) return false
            // Restore pose values by stable IDs, but preserve current topology,
            // hierarchy, locks, newly added controls, and skin bindings.
            val restJoints = rest.joints.associateBy { it.id }
            val currentJoints = current.joints.associateBy { it.id }
            val restoredPositions = mutableMapOf<String, com.crafts3d.ph.scene.Vector3>()
            fun restoredPosition(jointId: String): com.crafts3d.ph.scene.Vector3 {
                restoredPositions[jointId]?.let { return it }
                val joint = currentJoints.getValue(jointId)
                val pose = restJoints[jointId]
                val position = if (pose != null) {
                    pose.position
                } else {
                    val parent = joint.parentJointId?.let(currentJoints::get)
                    if (parent == null) joint.position else {
                        val restoredParent = restoredPosition(parent.id)
                        com.crafts3d.ph.scene.Vector3(
                            joint.position.x + restoredParent.x - parent.position.x,
                            joint.position.y + restoredParent.y - parent.position.y,
                            joint.position.z + restoredParent.z - parent.position.z
                        )
                    }
                }
                restoredPositions[jointId] = position
                return position
            }
            val restIkHandles = rest.ikHandles.associateBy { it.id }
            val restPoles = rest.poleTargets.associateBy { it.id }
            val restBoneHandles = rest.boneHandles.associateBy { it.id }
            val restored = current.copy(
                joints = current.joints.map { joint ->
                    val pose = restJoints[joint.id]
                    joint.copy(
                        position = restoredPosition(joint.id),
                        rotation = pose?.rotation ?: joint.rotation,
                        scale = pose?.scale ?: joint.scale
                    )
                },
                ikHandles = current.ikHandles.map { handle ->
                    restIkHandles[handle.id]?.let { handle.copy(position = it.position) } ?: handle
                },
                poleTargets = current.poleTargets.map { pole ->
                    restPoles[pole.id]?.let { pole.copy(position = it.position) } ?: pole
                },
                boneHandles = current.boneHandles.map { handle ->
                    restBoneHandles[handle.id]?.let {
                        handle.copy(position = it.position, followsSource = it.followsSource, sourceOffset = it.sourceOffset)
                    } ?: handle
                }
            )
            if (!restored.isValid()) return@synchronized false
            activeRig = restored
            if (!containsControl(restored, selectedControlId)) selectedControlId = null
            selectedJointIds.retainAll(restored.joints.map { it.id }.toSet())
            if (selectedControlId == null && selectedJointIds.isNotEmpty()) {
                selectedControlId = selectedJointIds.last()
            }
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /**
     * Restore one selected Bone to its captured rest transform as a single undoable
     * pose operation. Descendants follow the restored parent transform; the rig's
     * topology, constraints, controls, and immutable rest snapshot remain untouched.
     */
    fun resetSelectedJointToRestPose(jointId: String): Boolean {
        val targetRig = synchronized(lock) {
            if (!poseMode) return false
            val current = activeRig ?: return false
            val rest = restPoseRig ?: return false
            if (current.id != rest.id) return false
            if (current.joints.none { it.id == jointId } || rest.joints.none { it.id == jointId }) return false

            // Joint positions are stored in rig/world space. Restore the selected
            // Bone and its unlocked descendant branch from the exact Rest Pose
            // snapshot instead of applying inverse floating-point rotations.
            val byParent = current.joints.groupBy { it.parentJointId }
            val subtree = linkedSetOf(jointId)
            fun collect(parentId: String) {
                byParent[parentId].orEmpty().forEach { child ->
                    if (!child.locked && subtree.add(child.id)) collect(child.id)
                }
            }
            collect(jointId)
            val restById = rest.joints.associateBy { it.id }
            if (subtree.any { restById[it] == null }) return false
            current.copy(joints = current.joints.map { joint ->
                if (joint.id !in subtree) joint else {
                    val restJoint = restById[joint.id] ?: return@synchronized null
                    joint.copy(
                        position = restJoint.position,
                        rotation = restJoint.rotation,
                        scale = restJoint.scale
                    )
                }
            })
        } ?: return false

        if (!beginEditTransaction()) return false
        val applied = synchronized(lock) {
            val current = activeRig ?: return@synchronized false
            if (current.id != targetRig.id) return@synchronized false
            activeRig = applyLiveMirrorLocked(targetRig, jointId)
            true
        }
        if (applied) {
            notifyListeners()
            commitEditTransaction()
        } else {
            cancelEditTransaction()
        }
        return applied
    }

    /** Current multi-selection of Bones, including independent Root Bones, in stable selection order. */
    fun selectedJointIds(): List<String> = synchronized(lock) { selectedJointIds.toList() }

    /** Replace the current Bone selection atomically, preserving the supplied order. */
    fun selectJoints(jointIds: Collection<String>): Boolean {
        val requested = jointIds.filter { it.isNotBlank() }.distinct()
        if (requested.isEmpty()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (requested.any { id -> rig.joints.none { it.id == id } }) return false
            if (selectedJointIds.toList() == requested && selectedControlId == requested.last()) {
                return@synchronized true
            }
            selectedJointIds.clear()
            selectedJointIds.addAll(requested)
            selectedControlId = requested.last()
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Toggle a Bone in the multi-selection while keeping the latest selected Bone active. */
    fun toggleJointSelection(jointId: String): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            if (!selectedJointIds.add(jointId)) {
                selectedJointIds.remove(jointId)
                if (selectedControlId == jointId) selectedControlId = selectedJointIds.lastOrNull()
            } else {
                selectedControlId = jointId
            }
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun setRig(rig: ManualRig?): Boolean {
        if (rig != null && !rig.isValid()) return false
        val changed = synchronized(lock) {
            val previousRigId = activeRig?.id
            if (previousRigId != rig?.id) {
                poseMode = false
                editUndoHistory.clear()
                editRedoHistory.clear()
                pendingEditBefore = null
                mirrorJointPairs.clear()
                liveMirrorEnabled = false
                liveMirrorCenterX = 0f
            }
            activeRig = rig
            if (rig == null) {
                restPoseRig = null
                selectedControlId = null
                selectedJointIds.clear()
            } else {
                if (restPoseRig?.id != rig.id) restPoseRig = rig
                selectedJointIds.retainAll(rig.joints.map { it.id }.toSet())
                if (!containsControl(rig, selectedControlId)) selectedControlId = null
                if (selectedControlId == null && selectedJointIds.isNotEmpty()) {
                    selectedControlId = selectedJointIds.last()
                }
                if (selectedControlId != null && rig.joints.none { it.id == selectedControlId }) {
                    selectedJointIds.clear()
                }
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
            if (selectedControlId == controlId &&
                (selectedJointIds.isEmpty() || (controlId != null && selectedJointIds == setOf(controlId)))) return true
            selectedControlId = controlId
            selectedJointIds.clear()
            if (controlId != null && rig.joints.any { it.id == controlId }) {
                selectedJointIds.add(controlId)
            }
            true
        }
        notifyListeners()
        return changed
    }

    /** Link or detach the rig root beneath a real Scene object without changing bone world positions. */
    fun setSceneObjectParent(parentObjectId: String?): Boolean {
        if (parentObjectId?.isBlank() == true) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (rig.rootJoints.isEmpty() || rig.rootJoints.any { it.parentJointId != null }) return false
            if (rig.sceneObjectParentId == parentObjectId && rig.rootJoints.none { it.sceneTreeParentOverride }) return true
            val updated = rig.copy(
                sceneObjectParentId = parentObjectId,
                joints = rig.joints.map { joint ->
                    if (joint.role == RigJointRole.ROOT) joint.copy(
                        sceneTreeParentOverride = false,
                        sceneTreeParentId = null
                    ) else joint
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
     * Reparents a bone using Scene Tree Parent/Unparent semantics. A null parent
     * means attach directly beneath the rig root, keeping the skeleton connected.
     * Joint positions are world-space, so the visible position is preserved.
     */
    fun canSetJointParent(jointId: String, parentJointId: String?): Boolean =
        synchronized(lock) {
            val rig = activeRig ?: return@synchronized false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return@synchronized false
            if (joint.role == RigJointRole.ROOT) return@synchronized false
            val branchRoot = rootForJoint(rig, jointId) ?: return@synchronized false
            val parentId = parentJointId ?: branchRoot.id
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

    /**
     * Scene Tree parenting is intentionally separate from the IK connection graph.
     * Reparenting a Bone here never rewires its solver chain or changes its world pose.
     * parentId may identify another Bone, a valid Scene Object (validated by the tree
     * manager), or null to place the Bone at Scene Tree root.
     */
    fun canSetJointSceneTreeParent(jointId: String, parentId: String?): Boolean =
        synchronized(lock) {
            val rig = activeRig ?: return@synchronized false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return@synchronized false
            if (parentId == jointId) return@synchronized false
            if (joint.sceneTreeParentOverride && joint.sceneTreeParentId == parentId) return@synchronized false
            val byId = rig.joints.associateBy { it.id }
            var cursorId = parentId
            val visited = mutableSetOf<String>()
            while (cursorId != null) {
                if (cursorId == jointId || !visited.add(cursorId)) return@synchronized false
                val cursor = byId[cursorId] ?: break
                cursorId = if (cursor.sceneTreeParentOverride) {
                    cursor.sceneTreeParentId
                } else {
                    cursor.parentJointId ?: if (cursor.role == RigJointRole.ROOT) rig.sceneObjectParentId else null
                }
            }
            true
        }

    fun setJointSceneTreeParent(jointId: String, parentId: String?): Boolean {
        if (!canSetJointSceneTreeParent(jointId, parentId)) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val index = rig.joints.indexOfFirst { it.id == jointId }
            if (index < 0) return false
            val updatedJoints = rig.joints.toMutableList()
            updatedJoints[index] = updatedJoints[index].copy(
                sceneTreeParentOverride = true,
                sceneTreeParentId = parentId
            )
            val updated = rig.copy(joints = updatedJoints)
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun parentJoint(jointId: String, parentJointId: String): Boolean =
        setJointParentInternal(jointId, parentJointId)

    /** Unparent attaches the bone directly to the rig root, not outside the skeleton. */
    fun unparentJoint(jointId: String): Boolean = setJointParentInternal(jointId, null)

    private fun setJointParentInternal(jointId: String, requestedParentId: String?): Boolean {
        if (!canSetJointParent(jointId, requestedParentId)) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val parentId = requestedParentId ?: rootForJoint(rig, jointId)?.id ?: return false
            val updated = rig.copy(joints = reparentedJoints(rig, jointId, parentId))
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    private fun rootForJoint(rig: ManualRig, jointId: String): RigJoint? {
        val byId = rig.joints.associateBy { it.id }
        var current = byId[jointId] ?: return null
        val visited = mutableSetOf<String>()
        while (current.role != RigJointRole.ROOT) {
            if (!visited.add(current.id)) return null
            current = current.parentJointId?.let(byId::get) ?: return null
        }
        return current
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

    /** Apply a world-space transform delta to every joint and independent rig control. */
    fun transformWorldPositions(
        transform: (com.crafts3d.ph.scene.Vector3) -> com.crafts3d.ph.scene.Vector3
    ): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val transformedJointPositions = rig.joints.associate { it.id to transform(it.position) }
            if (transformedJointPositions.values.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) {
                return false
            }
            val jointsById = rig.joints.associateBy { it.id }
            val updated = rig.copy(
                joints = rig.joints.map { joint ->
                    joint.copy(position = transformedJointPositions.getValue(joint.id))
                },
                ikHandles = rig.ikHandles.map { it.copy(position = transform(it.position)) },
                poleTargets = rig.poleTargets.map { it.copy(position = transform(it.position)) },
                boneHandles = rig.boneHandles.map { handle ->
                    val transformedPosition = transform(handle.position)
                    val source = jointsById[handle.sourceJointId]
                    val transformedSource = transformedJointPositions[handle.sourceJointId]
                    if (handle.followsSource && source != null && transformedSource != null) {
                        handle.copy(
                            position = transformedPosition,
                            sourceOffset = com.crafts3d.ph.scene.Vector3(
                                transformedPosition.x - transformedSource.x,
                                transformedPosition.y - transformedSource.y,
                                transformedPosition.z - transformedSource.z
                            )
                        )
                    } else {
                        handle.copy(position = transformedPosition)
                    }
                }
            )
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }


    /** Rename a joint without changing its identity, hierarchy, pose, or bindings. */
    fun renameJoint(jointId: String, name: String): Boolean {
        val normalized = name.trim()
        if (normalized.isBlank() || normalized.length > 64) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (rig.joints.none { it.id == jointId }) return false
            val updated = rig.copy(joints = rig.joints.map { joint ->
                if (joint.id == jointId) joint.copy(name = normalized) else joint
            })
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Toggle the lock on one specific Bone without changing any other Bone's state. */
    fun toggleJointLock(jointId: String): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            val updated = rig.copy(joints = rig.joints.map { current ->
                if (current.id == jointId) current.copy(locked = !joint.locked) else current
            })
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Backward-compatible root lock action; when a root is selected, toggle that root. */
    fun toggleRootLock(): Boolean {
        val rootId = synchronized(lock) {
            val rig = activeRig ?: return false
            rig.joints.firstOrNull {
                it.id == selectedControlId && it.role == RigJointRole.ROOT
            }?.id ?: rig.rootJoint?.id
        } ?: return false
        return toggleJointLock(rootId)
    }

    /**
     * Delete the selected Bone. Child Bones are preserved: deleting a non-root
     * reparents its direct children to the old parent; deleting a Root promotes
     * its direct children to independent Root Bones rather than cascading deletion.
     */
    fun deleteJoint(jointId: String): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val selected = rig.joints.firstOrNull { it.id == jointId } ?: return false
            val parentId = selected.parentJointId
            val branchRootId = rootForJoint(rig, jointId)?.id ?: return false
            val directChildren = rig.joints.filter { it.parentJointId == jointId }
            val remaining = rig.joints.filterNot { it.id == jointId }.map { joint ->
                if (joint.parentJointId == jointId) {
                    if (parentId == null) {
                        joint.copy(
                            parentJointId = null,
                            role = RigJointRole.ROOT,
                            locked = true,
                            sceneTreeParentOverride = false,
                            sceneTreeParentId = null
                        )
                    } else {
                        joint.copy(
                            parentJointId = parentId,
                            sceneTreeParentId = if (
                                joint.sceneTreeParentOverride && joint.sceneTreeParentId == jointId
                            ) parentId else joint.sceneTreeParentId
                        )
                    }
                } else joint
            }
            if (remaining.isEmpty()) return false
            val parentIds = remaining.mapNotNull { it.parentJointId }.toSet()
            val updatedJoints = remaining.map { joint ->
                when {
                    joint.parentJointId == null -> joint.copy(role = RigJointRole.ROOT, locked = true)
                    joint.id in parentIds -> joint.copy(role = RigJointRole.MIDDLE)
                    else -> joint.copy(role = RigJointRole.END)
                }
            }
            val updatedRigForBranchLookup = rig.copy(joints = updatedJoints)
            val replacementTarget = directChildren.firstOrNull()?.let { first ->
                var leaf = updatedJoints.firstOrNull { it.id == first.id } ?: first
                while (true) {
                    val next = updatedJoints.firstOrNull { it.parentJointId == leaf.id } ?: break
                    leaf = next
                }
                leaf.id
            } ?: updatedJoints.firstOrNull {
                it.role == RigJointRole.END && rootForJoint(updatedRigForBranchLookup, it.id)?.id == branchRootId
            }?.id
            val updated = rig.copy(
                joints = updatedJoints,
                ikHandles = rig.ikHandles.mapNotNull { handle ->
                    if (handle.targetJointId != jointId) handle
                    else replacementTarget?.let { handle.copy(targetJointId = it) }
                },
                poleTargets = rig.poleTargets.mapNotNull { pole ->
                    if (pole.targetJointId != jointId) pole
                    else directChildren.firstOrNull()?.let { pole.copy(targetJointId = it.id) }
                },
                boneHandles = rig.boneHandles.filterNot { it.sourceJointId == jointId }
            )
            if (!updated.isValid()) return false
            activeRig = updated
            if (selectedControlId == jointId) {
                val replacementSelection = if (parentId == null) directChildren.firstOrNull()?.id else parentId
                selectedControlId = replacementSelection
                selectedJointIds.clear()
                if (replacementSelection != null && updatedJoints.any { it.id == replacementSelection }) {
                    selectedJointIds.add(replacementSelection)
                }
            } else {
                selectedJointIds.remove(jointId)
            }
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Duplicate the selected Bone subtree with fresh stable IDs and a small world-space offset. */
    fun duplicateJointSubtree(jointId: String, offset: Float = 0.15f): Boolean {
        if (!offset.isFinite() || offset <= 0f) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val source = rig.joints.firstOrNull { it.id == jointId } ?: return false
            val descendants = mutableSetOf<String>()
            fun collect(id: String) {
                if (!descendants.add(id)) return
                rig.joints.filter { it.parentJointId == id }.forEach { collect(it.id) }
            }
            collect(jointId)
            val idMap = descendants.associateWith { java.util.UUID.randomUUID().toString() }
            val copies = rig.joints.filter { it.id in descendants }.map { joint ->
                val newId = idMap.getValue(joint.id)
                joint.copy(
                    id = newId,
                    name = joint.name + " Copy",
                    position = com.crafts3d.ph.scene.Vector3(
                        joint.position.x + offset,
                        joint.position.y,
                        joint.position.z
                    ),
                    parentJointId = if (joint.id == source.id) joint.parentJointId
                        else joint.parentJointId?.let { idMap[it] ?: it },
                    sceneTreeParentId = joint.sceneTreeParentId?.let { idMap[it] ?: it }
                )
            }
            val combined = rig.joints + copies
            val parentIds = combined.mapNotNull { it.parentJointId }.toSet()
            val normalized = combined.map { joint ->
                when {
                    joint.role == RigJointRole.ROOT -> joint.copy(locked = true)
                    joint.id in parentIds -> joint.copy(role = RigJointRole.MIDDLE)
                    else -> joint.copy(role = RigJointRole.END)
                }
            }
            val updated = rig.copy(joints = normalized)
            if (!updated.isValid()) return false
            activeRig = updated
            selectedControlId = idMap.getValue(jointId)
            selectedJointIds.clear()
            selectedJointIds.add(selectedControlId!!)
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Delete a Bone and every descendant in one atomic hierarchy operation. */
    fun deleteJointSubtree(jointId: String): Boolean {
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (rig.joints.none { it.id == jointId }) return false
            val removed = mutableSetOf<String>()
            fun collect(id: String) {
                if (!removed.add(id)) return
                rig.joints.filter { it.parentJointId == id }.forEach { collect(it.id) }
            }
            collect(jointId)
            val remaining = rig.joints.filterNot { it.id in removed }
            // Keep at least one root in the active rig; clearing the whole rig is a separate action.
            if (remaining.isEmpty()) return false
            val parentIds = remaining.mapNotNull { it.parentJointId }.toSet()
            val normalized = remaining.map { joint ->
                when {
                    joint.parentJointId == null -> joint.copy(role = RigJointRole.ROOT, locked = true)
                    joint.id in parentIds -> joint.copy(role = RigJointRole.MIDDLE)
                    else -> joint.copy(role = RigJointRole.END)
                }
            }
            val updated = rig.copy(
                joints = normalized,
                ikHandles = rig.ikHandles.filterNot { it.targetJointId in removed },
                poleTargets = rig.poleTargets.filterNot { it.targetJointId in removed },
                boneHandles = rig.boneHandles.filterNot { it.sourceJointId in removed }
            )
            if (!updated.isValid()) return false
            activeRig = updated
            if (selectedControlId?.let { it in removed } == true) selectedControlId = null
            selectedJointIds.removeAll(removed)
            if (selectedControlId == null && selectedJointIds.isNotEmpty()) {
                selectedControlId = selectedJointIds.last()
            }
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /**
     * Mirror every selected Bone branch in one atomic operation. Overlapping selections
     * are collapsed to their highest selected ancestor so no descendant is duplicated twice.
     */
    fun mirrorSelectedJointSubtrees(jointIds: Collection<String>, centerX: Float = 0f): Boolean {
        if (!centerX.isFinite()) return false
        val requestedIds = jointIds.filter { it.isNotBlank() }.distinct()
        if (requestedIds.isEmpty()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val selected = requestedIds.map { id ->
                rig.joints.firstOrNull { it.id == id } ?: return false
            }
            // ROOT is a valid mirror starting point: selecting it mirrors the complete rig branch.
            val byId = rig.joints.associateBy { it.id }
            val selectedIds = selected.map { it.id }.toSet()
            val topLevelSelections = selected.filter { joint ->
                var parent = joint.parentJointId?.let(byId::get)
                val visited = mutableSetOf<String>()
                var hasSelectedAncestor = false
                while (parent != null && visited.add(parent.id)) {
                    if (parent.id in selectedIds) { hasSelectedAncestor = true; break }
                    parent = parent.parentJointId?.let(byId::get)
                }
                !hasSelectedAncestor
            }
            val byParent = rig.joints.groupBy { it.parentJointId }
            val subtree = linkedMapOf<String, RigJoint>()
            fun collect(id: String) {
                if (subtree.containsKey(id)) return
                val joint = byId[id] ?: return
                subtree[id] = joint
                byParent[id].orEmpty().forEach { collect(it.id) }
            }
            topLevelSelections.forEach { collect(it.id) }
            if (subtree.isEmpty()) return false
            val idMap = subtree.keys.associateWith { java.util.UUID.randomUUID().toString() }
            fun mirrored(position: com.crafts3d.ph.scene.Vector3) =
                com.crafts3d.ph.scene.Vector3(centerX * 2f - position.x, position.y, position.z)
            val clones = subtree.values.map { joint ->
                joint.copy(
                    id = idMap.getValue(joint.id),
                    name = joint.name + " Mirror",
                    position = mirrored(joint.position),
                    parentJointId = joint.parentJointId?.let { idMap[it] ?: it },
                    sceneTreeParentId = joint.sceneTreeParentId?.let { idMap[it] ?: it },
                    locked = false
                )
            }
            val allJoints = rig.joints + clones
            val parentIds = allJoints.mapNotNull { it.parentJointId }.toSet()
            val normalizedJoints = allJoints.map { joint ->
                when {
                    joint.role == RigJointRole.ROOT -> joint
                    joint.id in parentIds -> joint.copy(role = RigJointRole.MIDDLE)
                    else -> joint.copy(role = RigJointRole.END)
                }
            }
            val mirroredBoneHandles = rig.boneHandles.filter { it.sourceJointId in idMap }.map { handle ->
                handle.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = handle.name + " Mirror",
                    sourceJointId = idMap.getValue(handle.sourceJointId),
                    position = mirrored(handle.position),
                    // Reflect the world-space offset vector across the same X centerline.
                    sourceOffset = handle.sourceOffset.copy(x = -handle.sourceOffset.x)
                )
            }
            val mirroredIkHandles = rig.ikHandles.filter { it.targetJointId in idMap }.map { handle ->
                handle.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = handle.name + " Mirror",
                    targetJointId = idMap.getValue(handle.targetJointId),
                    position = mirrored(handle.position)
                )
            }
            val mirroredPoles = rig.poleTargets.filter { it.targetJointId in idMap }.map { pole ->
                pole.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = pole.name + " Mirror",
                    targetJointId = idMap.getValue(pole.targetJointId),
                    position = mirrored(pole.position)
                )
            }
            val updated = rig.copy(
                joints = normalizedJoints,
                ikHandles = rig.ikHandles + mirroredIkHandles,
                poleTargets = rig.poleTargets + mirroredPoles,
                boneHandles = rig.boneHandles + mirroredBoneHandles
            )
            if (!updated.isValid()) return false
            activeRig = updated
            idMap.forEach { (sourceId, mirrorId) -> mirrorJointPairs[sourceId] = mirrorId }
            liveMirrorCenterX = centerX
            val mirroredSelection = requestedIds.mapNotNull { idMap[it] }
            selectedControlId = mirroredSelection.lastOrNull()
            selectedJointIds.clear()
            selectedJointIds.addAll(mirroredSelection)
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Mirror the selected bone and its complete descendant branch across the local X centerline. */
    fun mirrorJointSubtree(jointId: String, centerX: Float = 0f): Boolean {
        if (!centerX.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val selected = rig.joints.firstOrNull { it.id == jointId } ?: return false
            // Root LOCK anchors the root against Bone Handle IK solving; it does not
            // disable deliberate manual positioning through the Move Gizmo.
            val byParent = rig.joints.groupBy { it.parentJointId }
            val subtree = mutableListOf<RigJoint>()
            val visited = mutableSetOf<String>()
            fun collect(id: String) {
                if (!visited.add(id)) return
                val joint = rig.joints.firstOrNull { it.id == id } ?: return
                subtree += joint
                byParent[id].orEmpty().forEach { collect(it.id) }
            }
            collect(jointId)
            if (subtree.isEmpty()) return false
            val idMap = subtree.associate { it.id to java.util.UUID.randomUUID().toString() }
            val clones = subtree.map { joint ->
                joint.copy(
                    id = idMap.getValue(joint.id),
                    name = joint.name + " Mirror",
                    position = com.crafts3d.ph.scene.Vector3(
                        centerX * 2f - joint.position.x, joint.position.y, joint.position.z
                    ),
                    parentJointId = if (joint.id == selected.id) selected.parentJointId
                        else joint.parentJointId?.let { idMap[it] },
                    sceneTreeParentId = joint.sceneTreeParentId?.let { idMap[it] ?: it },
                    locked = false
                )
            }
            val allJoints = rig.joints + clones
            val parentIds = allJoints.mapNotNull { it.parentJointId }.toSet()
            val normalizedJoints = allJoints.map { joint ->
                when {
                    joint.role == RigJointRole.ROOT -> joint
                    joint.id in parentIds -> joint.copy(role = RigJointRole.MIDDLE)
                    else -> joint.copy(role = RigJointRole.END)
                }
            }
            val mirroredBoneHandles = rig.boneHandles.filter { it.sourceJointId in idMap }.map { handle ->
                handle.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = handle.name + " Mirror",
                    sourceJointId = idMap.getValue(handle.sourceJointId),
                    position = com.crafts3d.ph.scene.Vector3(
                        centerX * 2f - handle.position.x, handle.position.y, handle.position.z
                    ),
                    // Reflect the offset vector, not its point; centerX does not affect vectors.
                    sourceOffset = handle.sourceOffset.copy(x = -handle.sourceOffset.x)
                )
            }
            val mirroredIkHandles = rig.ikHandles.filter { it.targetJointId in idMap }.map { handle ->
                handle.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = handle.name + " Mirror",
                    targetJointId = idMap.getValue(handle.targetJointId),
                    position = com.crafts3d.ph.scene.Vector3(
                        centerX * 2f - handle.position.x, handle.position.y, handle.position.z
                    )
                )
            }
            val mirroredPoles = rig.poleTargets.filter { it.targetJointId in idMap }.map { pole ->
                pole.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    name = pole.name + " Mirror",
                    targetJointId = idMap.getValue(pole.targetJointId),
                    position = com.crafts3d.ph.scene.Vector3(
                        centerX * 2f - pole.position.x, pole.position.y, pole.position.z
                    )
                )
            }
            val updated = rig.copy(
                joints = normalizedJoints,
                ikHandles = rig.ikHandles + mirroredIkHandles,
                poleTargets = rig.poleTargets + mirroredPoles,
                boneHandles = rig.boneHandles + mirroredBoneHandles
            )
            if (!updated.isValid()) return false
            activeRig = updated
            selectedControlId = idMap.getValue(selected.id)
            selectedJointIds.clear()
            selectedJointIds.add(idMap.getValue(selected.id))
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /**
     * Moves a selected joint in world space and carries all descendants by the
     * same delta, preserving the existing bone lengths and branch offsets.
     */
    /**
     * Applies the complete Transform Inspector pose to a selected joint.
     * Translation carries the selected branch; rotation and scale transform descendants
     * around the selected joint while the selected joint stores its own editable values.
     */
    /** Update one Bone's constraint profile and immediately normalize its current rotation. */
    /** Update one Bone position-limit profile and normalize its current position. */
    fun setJointPositionConstraints(jointId: String, constraints: RigJointPositionConstraints): Boolean {
        if (!constraints.isValid()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            val normalizedPosition = constraints.clamp(joint.position, joint.position)
            val updated = rig.copy(joints = rig.joints.map {
                if (it.id == jointId) it.copy(
                    positionConstraints = constraints,
                    position = normalizedPosition
                ) else it
            })
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun setJointConstraints(jointId: String, constraints: RigJointConstraints): Boolean {
        if (!constraints.isValid()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val joint = rig.joints.firstOrNull { it.id == jointId } ?: return false
            val normalizedRotation = constraints.clamp(joint.rotation, joint.rotation)
            val updated = rig.copy(joints = rig.joints.map {
                if (it.id == jointId) it.copy(
                    constraints = constraints,
                    rotation = normalizedRotation
                ) else it
            })
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun setJointTransform(
        jointId: String,
        position: com.crafts3d.ph.scene.Vector3,
        rotation: com.crafts3d.ph.scene.Vector3,
        scale: com.crafts3d.ph.scene.Vector3
    ): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite() ||
            !rotation.x.isFinite() || !rotation.y.isFinite() || !rotation.z.isFinite() ||
            !scale.x.isFinite() || !scale.y.isFinite() || !scale.z.isFinite() ||
            kotlin.math.abs(scale.x) < 0.000001f ||
            kotlin.math.abs(scale.y) < 0.000001f ||
            kotlin.math.abs(scale.z) < 0.000001f) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val selected = rig.joints.firstOrNull { it.id == jointId } ?: return false
            // Root locking keeps its established anchored-root semantics; a locked
            // child Bone cannot be directly edited through the Transform Inspector.
            if (selected.locked && selected.role != RigJointRole.ROOT) return false
            val byParent = rig.joints.groupBy { it.parentJointId }
            val descendants = linkedSetOf<String>()
            fun collect(parentId: String) {
                byParent[parentId].orEmpty().forEach { child ->
                    // A locked child is a hard branch boundary. Neither it nor
                    // anything below it may be carried by its parent's transform.
                    if (!child.locked && descendants.add(child.id)) collect(child.id)
                }
            }
            collect(jointId)
            val pivot = selected.position
            val deltaRotation = com.crafts3d.ph.scene.Vector3(
                rotation.x - selected.rotation.x,
                rotation.y - selected.rotation.y,
                rotation.z - selected.rotation.z
            )
            val scaleRatio = com.crafts3d.ph.scene.Vector3(
                scale.x / selected.scale.x, scale.y / selected.scale.y, scale.z / selected.scale.z
            )
            fun rotate(v: com.crafts3d.ph.scene.Vector3): com.crafts3d.ph.scene.Vector3 {
                val rx = Math.toRadians(deltaRotation.x.toDouble())
                val ry = Math.toRadians(deltaRotation.y.toDouble())
                val rz = Math.toRadians(deltaRotation.z.toDouble())
                val cx = kotlin.math.cos(rx).toFloat(); val sx = kotlin.math.sin(rx).toFloat()
                val cy = kotlin.math.cos(ry).toFloat(); val sy = kotlin.math.sin(ry).toFloat()
                val cz = kotlin.math.cos(rz).toFloat(); val sz = kotlin.math.sin(rz).toFloat()
                val x1 = v.x
                val y1 = v.y * cx - v.z * sx
                val z1 = v.y * sx + v.z * cx
                val x2 = x1 * cy + z1 * sy
                val y2 = y1
                val z2 = -x1 * sy + z1 * cy
                return com.crafts3d.ph.scene.Vector3(
                    x2 * cz - y2 * sz, x2 * sz + y2 * cz, z2
                )
            }
            val updated = rig.copy(joints = rig.joints.map { joint ->
                when {
                    joint.id == jointId -> joint.copy(
                        position = selected.positionConstraints.clamp(position, selected.position),
                        rotation = joint.constraints.clamp(rotation, joint.rotation),
                        scale = scale
                    )
                    joint.id in descendants -> {
                        val offset = com.crafts3d.ph.scene.Vector3(
                            joint.position.x - pivot.x,
                            joint.position.y - pivot.y,
                            joint.position.z - pivot.z
                        )
                        val scaled = com.crafts3d.ph.scene.Vector3(
                            offset.x * scaleRatio.x, offset.y * scaleRatio.y, offset.z * scaleRatio.z
                        )
                        val turned = rotate(scaled)
                        joint.copy(position = com.crafts3d.ph.scene.Vector3(
                            position.x + turned.x, position.y + turned.y, position.z + turned.z
                        ))
                    }
                    else -> joint
                }
            })
            if (!updated.isValid()) return false
            activeRig = applyLiveMirrorLocked(updated, jointId)
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun moveJoint(jointId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val selected = rig.joints.firstOrNull { it.id == jointId } ?: return false
            // Preserve the legacy movable-root behavior, but honor individual
            // locks on child Bones for direct Move Gizmo edits.
            if (selected.locked && selected.role != RigJointRole.ROOT) return false
            val constrainedPosition = selected.positionConstraints.clamp(position, selected.position)
            val dx = constrainedPosition.x - selected.position.x
            val dy = constrainedPosition.y - selected.position.y
            val dz = constrainedPosition.z - selected.position.z
            val byParent = rig.joints.groupBy { it.parentJointId }
            val affected = mutableSetOf<String>()
            fun collect(id: String) {
                val joint = rig.joints.firstOrNull { it.id == id } ?: return
                if (id != jointId && joint.locked) return
                if (!affected.add(id)) return
                byParent[id].orEmpty().forEach { collect(it.id) }
            }
            collect(jointId)
            val updated = rig.copy(joints = rig.joints.map { joint ->
                if (joint.id !in affected) joint else joint.copy(
                    position = joint.positionConstraints.clamp(
                        com.crafts3d.ph.scene.Vector3(
                            joint.position.x + dx, joint.position.y + dy, joint.position.z + dz
                        ), joint.position
                    )
                )
            })
            if (!updated.isValid()) return false
            activeRig = applyLiveMirrorLocked(updated, jointId)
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
            if (pivotJoint.locked && pivotJoint.role != RigJointRole.ROOT) return false
            val byParent = rig.joints.groupBy { it.parentJointId }
            val affected = mutableSetOf<String>()
            fun collectChildren(parentId: String) {
                byParent[parentId].orEmpty().forEach { child ->
                    // Locked joints terminate this rotation branch.
                    if (!child.locked && affected.add(child.id)) collectChildren(child.id)
                }
            }
            collectChildren(jointId)
            if (affected.isEmpty()) return false

            val px = pivotJoint.position.x
            val py = pivotJoint.position.y
            val pz = pivotJoint.position.z
            val updated = rig.copy(joints = rig.joints.map { joint ->
                when {
                    joint.id == jointId -> joint.copy(rotation = joint.constraints.clamp(
                        com.crafts3d.ph.scene.Vector3(
                            joint.rotation.x + ux * degrees,
                            joint.rotation.y + uy * degrees,
                            joint.rotation.z + uz * degrees
                        ),
                        joint.rotation
                    ))
                    joint.id in affected -> {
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
                    else -> joint
                }
            })
            if (!updated.isValid()) return false
            activeRig = applyLiveMirrorLocked(updated, jointId)
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    /** Moves an independent Pole Target in world space without moving its chain. */
    fun movePoleTarget(targetId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (rig.poleTargets.none { it.id == targetId }) return false
            val updated = rig.copy(poleTargets = rig.poleTargets.map { target ->
                if (target.id == targetId) target.copy(position = position) else target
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
     * Applies Inspector position/rotation/scale to a Bone Handle and its bound branch.
     * Position drives the IK target; rotation and scale transform the source joint branch.
     */
    fun setBoneHandleTransform(
        handleId: String,
        position: com.crafts3d.ph.scene.Vector3,
        rotation: com.crafts3d.ph.scene.Vector3?,
        scale: com.crafts3d.ph.scene.Vector3
    ): Boolean {
        val rig = snapshot() ?: return false
        val handle = rig.boneHandles.firstOrNull { it.id == handleId } ?: return false
        val source = rig.joints.firstOrNull { it.id == handle.sourceJointId } ?: return false
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite() ||
            !scale.x.isFinite() || !scale.y.isFinite() || !scale.z.isFinite() ||
            kotlin.math.abs(scale.x) < 0.000001f || kotlin.math.abs(scale.y) < 0.000001f ||
            kotlin.math.abs(scale.z) < 0.000001f) return false
        if (position != handle.position && !moveBoneHandle(handleId, position)) return false
        val latest = snapshot() ?: return false
        val latestSource = latest.joints.firstOrNull { it.id == handle.sourceJointId } ?: return false
        val nextRotation = rotation ?: latestSource.rotation
        return if (nextRotation != latestSource.rotation || scale != latestSource.scale) {
            setJointTransform(latestSource.id, latestSource.position, nextRotation, scale)
        } else true
    }

    /** Rotates the bound source joint and its descendant branch for a selected Bone Handle. */
    fun rotateBoneHandle(handleId: String, axisX: Float, axisY: Float, axisZ: Float, degrees: Float): Boolean {
        if (!axisX.isFinite() || !axisY.isFinite() || !axisZ.isFinite() || !degrees.isFinite()) return false
        val rig = snapshot() ?: return false
        val handle = rig.boneHandles.firstOrNull { it.id == handleId } ?: return false
        val source = rig.joints.firstOrNull { it.id == handle.sourceJointId } ?: return false
        val length = kotlin.math.sqrt(axisX * axisX + axisY * axisY + axisZ * axisZ)
        if (length <= 0.000001f) return false
        val rotation = com.crafts3d.ph.scene.Vector3(
            source.rotation.x + axisX / length * degrees,
            source.rotation.y + axisY / length * degrees,
            source.rotation.z + axisZ / length * degrees
        )
        return setJointTransform(source.id, source.position, rotation, source.scale)
    }

    /**
     * Moves an independent Bone Handle as an IK target. FABRIK solves only the
     * bound joint's root ancestry chain; the root stays anchored, segment lengths
     * remain fixed, and sibling branches are not translated with the target.
     */
    /** Move the independent Bone Handle control without running IK; used when real-time solve is disabled. */
    fun moveBoneHandleControl(handleId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            if (rig.boneHandles.none { it.id == handleId }) return false
            val updated = rig.copy(boneHandles = rig.boneHandles.map { handle ->
                if (handle.id == handleId) handle.copy(position = position, followsSource = false) else handle
            })
            if (!updated.isValid()) return false
            activeRig = updated
            true
        }
        if (changed) notifyListeners()
        return changed
    }

    fun moveBoneHandle(handleId: String, position: com.crafts3d.ph.scene.Vector3): Boolean {
        if (!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite()) return false
        val changed = synchronized(lock) {
            val rig = activeRig ?: return false
            val handle = rig.boneHandles.firstOrNull { it.id == handleId } ?: return false
            val solved = ManualRigSolver.solveToTarget(
                rig, handle.sourceJointId, position
            )?.rig
                ?: return false
            val updated = solved.copy(
                boneHandles = solved.boneHandles.map { current ->
                    if (current.id == handleId) current.copy(position = position, followsSource = false) else current
                }
            )
            if (!updated.isValid()) return false
            activeRig = applyLiveMirrorLocked(updated, handle.sourceJointId)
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
