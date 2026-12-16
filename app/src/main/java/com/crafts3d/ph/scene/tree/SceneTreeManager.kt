package com.crafts3d.ph.scene.tree

import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.LightManager
import com.crafts3d.ph.rigging.ManualRigSession
import com.crafts3d.ph.rigging.RigJoint
import com.crafts3d.ph.rigging.RigJointRole

class SceneTreeManager(
    private val scene: SceneManager,
    private val lights: LightManager? = null,
    private val manualRigSession: ManualRigSession? = null
) {
    private val collapsedIds = mutableSetOf<String>()
    private var searchQuery: String = ""
    fun setSearchQuery(value: String) { searchQuery = value.trim() }
    fun toggleExpanded(id: String) { if (!collapsedIds.add(id)) collapsedIds.remove(id) }
    fun isExpanded(id: String): Boolean = id !in collapsedIds

    private fun treeParentOf(id: String): String? {
        val rig = manualRigSession?.snapshot()
        rig?.joints?.firstOrNull { it.id == id }?.let { joint ->
            return if (joint.sceneTreeParentOverride) joint.sceneTreeParentId
            else joint.parentJointId ?: if (joint.role == RigJointRole.ROOT) rig?.sceneObjectParentId else null
        }
        val item = scene.allObjects().firstOrNull { it.id == id } ?: return null
        return if (item.sceneTreeParentOverride) item.sceneTreeParentId else item.parentId
    }

    private fun canReparentUnified(childId: String, parentId: String?): Boolean {
        if (childId == parentId) return false
        var cursor = parentId
        val visited = mutableSetOf<String>()
        while (cursor != null) {
            if (cursor == childId || !visited.add(cursor)) return false
            cursor = treeParentOf(cursor)
        }
        return true
    }

    fun items(): List<SceneTreeItem> {
        val all = scene.allObjects()
        val selected = scene.selectedObjectId()
        val activeCamera = scene.activeCameraId()
        val currentRig = manualRigSession?.snapshot()
        val objectIds = all.map { it.id }.toSet()
        val parentIds = (all.mapNotNull { if (it.sceneTreeParentOverride) it.sceneTreeParentId else it.parentId } +
            currentRig?.joints.orEmpty().map { joint ->
                if (joint.sceneTreeParentOverride) joint.sceneTreeParentId
                else joint.parentJointId ?: if (joint.role == RigJointRole.ROOT) currentRig?.sceneObjectParentId else null
            }).filterNotNull().toSet()

        val queryMatches = if (searchQuery.isBlank()) objectIds else all
            .filter { it.name.contains(searchQuery, ignoreCase = true) }.map { it.id }.toSet()
        val visibleObjectIds = queryMatches.toMutableSet()
        if (searchQuery.isNotBlank()) {
            queryMatches.forEach { matched ->
                var parent = treeParentOf(matched)
                val visited = mutableSetOf<String>()
                while (parent != null && visited.add(parent)) {
                    if (parent in objectIds) visibleObjectIds += parent
                    parent = treeParentOf(parent)
                }
            }
        }
        val objectRows = all.filter { it.id in visibleObjectIds }.map { item ->
            SceneTreeItem(
                id = item.id,
                name = item.name,
                typeLabel = item.type.name,
                parentId = if (item.sceneTreeParentOverride) item.sceneTreeParentId else item.parentId,
                visible = item.visible,
                locked = item.locked,
                selected = item.id == selected,
                depth = 0,
                hasChildren = item.id in parentIds,
                ancestorContinues = emptyList(),
                isLastSibling = false,
                activeCamera = item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA && item.id == activeCamera
            )
        }
        val rigRows = rigItems()
        val lightItems = lights?.allLights().orEmpty()
            .filter { searchQuery.isBlank() || it.name.contains(searchQuery, ignoreCase = true) }
            .map { light ->
                SceneTreeItem(
                    id = light.id,
                    name = light.name,
                    typeLabel = when (light.type) {
                        com.crafts3d.ph.scene.LightType.DIRECTIONAL -> "DIRECTIONAL LIGHT"
                        com.crafts3d.ph.scene.LightType.POINT -> "POINT LIGHT"
                        com.crafts3d.ph.scene.LightType.SPOT -> "SPOT LIGHT"
                    },
                    parentId = null,
                    visible = light.visible,
                    locked = light.locked,
                    selected = light.id == lights?.selectedLightId(),
                    depth = 0,
                    hasChildren = false,
                    ancestorContinues = emptyList(),
                    isLastSibling = true,
                    isLight = true
                )
            }

        val rowsByParent = (objectRows + rigRows).groupBy { it.parentId }
        val combinedRows = mutableListOf<SceneTreeItem>()
        val visited = mutableSetOf<String>()
        fun append(parentId: String?, depth: Int, ancestors: List<String>) {
            rowsByParent[parentId].orEmpty().forEachIndexed { index, row ->
                if (!visited.add(row.id)) return@forEachIndexed
                val siblings = rowsByParent[parentId].orEmpty()
                val isLast = index == siblings.lastIndex
                combinedRows += row.copy(
                    depth = depth,
                    hasChildren = row.hasChildren || row.id in parentIds,
                    ancestorContinues = ancestors.map { ancestorId ->
                        val ancestorRows = rowsByParent[treeParentOf(ancestorId)].orEmpty()
                        ancestorRows.indexOfFirst { it.id == ancestorId } < ancestorRows.lastIndex
                    },
                    isLastSibling = isLast
                )
                if (row.id !in collapsedIds) append(row.id, depth + 1, ancestors + row.id)
            }
        }
        append(null, 0, emptyList())
        return combinedRows + lightItems
    }

    private fun rigItems(): List<SceneTreeItem> {
        val rig = manualRigSession?.snapshot() ?: return emptyList()
        val selectedId = manualRigSession.selectedId()
        val selectedJointIds = manualRigSession.selectedJointIds().toSet()
        val query = searchQuery
        fun treeParent(joint: RigJoint): String? = when {
            joint.sceneTreeParentOverride -> joint.sceneTreeParentId
            joint.parentJointId != null -> joint.parentJointId
            joint.role == RigJointRole.ROOT -> rig.sceneObjectParentId
            else -> null
        }
        val children = rig.joints.groupBy(::treeParent)
        val handlesByJoint = rig.ikHandles.groupBy { it.targetJointId }
        val polesByJoint = rig.poleTargets.groupBy { it.targetJointId }
        fun treeDepth(joint: RigJoint): Int {
            var depth = 0
            var parentId = treeParent(joint)
            val visited = mutableSetOf<String>()
            while (parentId != null && visited.add(parentId)) {
                depth++
                val parent = rig.joints.firstOrNull { it.id == parentId } ?: break
                parentId = treeParent(parent)
            }
            return depth
        }
        val result = mutableListOf<SceneTreeItem>()
        rig.joints.forEach { joint ->
            val descendants = children[joint.id].orEmpty()
            val controls = handlesByJoint[joint.id].orEmpty().map { it.id } +
                polesByJoint[joint.id].orEmpty().map { it.id }
            val matching = query.isBlank() || joint.name.contains(query, true) ||
                descendants.any { it.name.contains(query, true) } ||
                controls.any { id ->
                    rig.ikHandles.any { it.id == id && it.name.contains(query, true) } ||
                        rig.poleTargets.any { it.id == id && it.name.contains(query, true) }
                }
            if (matching) result += SceneTreeItem(
                id = joint.id,
                name = joint.name,
                typeLabel = when (joint.role) {
                    RigJointRole.ROOT -> "ROOT JOINT"
                    RigJointRole.MIDDLE -> "JOINT"
                    RigJointRole.END -> "END JOINT"
                },
                parentId = treeParent(joint),
                visible = true,
                locked = joint.locked,
                selected = selectedId == joint.id || joint.id in selectedJointIds,
                depth = treeDepth(joint),
                hasChildren = descendants.isNotEmpty() || controls.isNotEmpty(),
                ancestorContinues = List(treeDepth(joint)) { false },
                isLastSibling = false,
                isRigElement = true
            )
            if (joint.id !in collapsedIds) {
                rig.ikHandles.filter { it.targetJointId == joint.id }.forEach { handle ->
                    if (query.isBlank() || handle.name.contains(query, true)) result += SceneTreeItem(
                        id = handle.id, name = handle.name, typeLabel = "IK HANDLE",
                        parentId = joint.id, visible = true, locked = false,
                        selected = selectedId == handle.id, depth = treeDepth(joint) + 1,
                        hasChildren = false, ancestorContinues = List(treeDepth(joint) + 1) { false },
                        isLastSibling = false, isRigElement = true
                    )
                }
                rig.poleTargets.filter { it.targetJointId == joint.id }.forEach { pole ->
                    if (query.isBlank() || pole.name.contains(query, true)) result += SceneTreeItem(
                        id = pole.id, name = pole.name, typeLabel = "POLE TARGET",
                        parentId = joint.id, visible = true, locked = false,
                        selected = selectedId == pole.id, depth = treeDepth(joint) + 1,
                        hasChildren = false, ancestorContinues = List(treeDepth(joint) + 1) { false },
                        isLastSibling = false, isRigElement = true
                    )
                }
            }
        }
        rig.boneHandles.forEach { handle ->
            if (query.isBlank() || handle.name.contains(query, true)) result += SceneTreeItem(
                id = handle.id, name = handle.name, typeLabel = "BONE HANDLE",
                parentId = null, visible = true, locked = false,
                selected = selectedId == handle.id, depth = 0,
                hasChildren = false, ancestorContinues = emptyList(),
                isLastSibling = true, isRigElement = true
            )
        }
        return result
    }

    private fun hasMatchingDescendant(
        id: String,
        byParent: Map<String?, List<SceneObject>>,
        matches: Set<String>,
        visited: MutableSet<String>
    ): Boolean {
        if (!visited.add(id)) return false
        return byParent[id].orEmpty().any {
            it.id in matches || hasMatchingDescendant(it.id, byParent, matches, visited)
        }
    }

    fun addGroup() = scene.performHistoryAction { scene.addGroup() }
    fun addCube() = scene.performHistoryAction { scene.addObject(SceneObject(name = "Cube", type = com.crafts3d.ph.scene.SceneObjectType.SHAPE)) }
    fun select(id: String): Boolean {
        val rig = manualRigSession?.snapshot()
        if (rig != null && (rig.joints.any { it.id == id } ||
                rig.ikHandles.any { it.id == id } || rig.poleTargets.any { it.id == id } ||
                rig.boneHandles.any { it.id == id })) {
            scene.clearSelection()
            lights?.selectLight(null)
            return manualRigSession?.select(id) ?: false
        }
        val light = lights?.allLights()?.firstOrNull { it.id == id }
        return if (light != null) {
            scene.clearSelection()
            lights?.selectLight(id) ?: false
        } else {
            lights?.selectLight(null)
            scene.selectObject(id)
        }
    }
    /** Multi-select a Bone from its separate Scene Tree checkbox. */
    fun toggleJointSelection(id: String): Boolean {
        val session = manualRigSession ?: return false
        val changed = session.toggleJointSelection(id)
        if (changed) {
            scene.clearSelection()
            lights?.selectLight(null)
        }
        return changed
    }

    fun toggleVisibility(id: String): Boolean {
        if (isRigElement(id)) return false
        return scene.performHistoryAction {
            val manager = lights
            if (manager != null && manager.allLights().any { it.id == id })
                manager.toggleLightVisibility(id) else scene.toggleVisibility(id)
        }
    }
    fun toggleLock(id: String): Boolean {
        val joint = manualRigSession?.snapshot()?.joints?.firstOrNull { it.id == id }
        if (joint != null) {
            return joint.role == RigJointRole.ROOT && (manualRigSession?.toggleRootLock() ?: false)
        }
        if (isRigElement(id)) return false
        return scene.performHistoryAction {
            val manager = lights
            if (manager != null && manager.allLights().any { it.id == id })
                manager.toggleLightLock(id) else scene.toggleLock(id)
        }
    }
    fun canSetParent(id: String, parentId: String?): Boolean {
        val session = manualRigSession
        val rig = session?.snapshot()
        val joint = rig?.joints?.firstOrNull { it.id == id }
        if (joint != null) {
            if (parentId != null && rig.joints.none { it.id == parentId }) {
                val parent = scene.allObjects().firstOrNull { it.id == parentId } ?: return false
                // Every Scene Object type can own a Bone in the editor hierarchy.
            }
            return canReparentUnified(id, parentId) &&
                (session?.canSetJointSceneTreeParent(id, parentId) ?: false)
        }
        if (isRigElement(id)) return false
        val sceneObject = scene.allObjects().firstOrNull { it.id == id } ?: return false
        val parentIsJoint = parentId != null && rig?.joints?.any { it.id == parentId } == true
        if (parentId != null && isRigElement(parentId) && !parentIsJoint) return false
        if (!canReparentUnified(id, parentId)) return false
        return when {
            parentIsJoint -> true
            parentId == null && sceneObject.sceneTreeParentOverride -> true
            else -> scene.canSetParent(id, parentId)
        }
    }

    fun setParent(id: String, parentId: String?): Boolean {
        val session = manualRigSession
        val rig = session?.snapshot()
        val joint = rig?.joints?.firstOrNull { it.id == id }
        if (joint != null) {
            if (!canSetParent(id, parentId)) return false
            val parentIsSceneObject = parentId != null && scene.allObjects().any { it.id == parentId }
            if (joint.role == RigJointRole.ROOT && !joint.sceneTreeParentOverride &&
                (parentId == null || parentIsSceneObject)
            ) return session?.setSceneObjectParent(parentId) == true
            return session?.setJointSceneTreeParent(id, parentId) == true
        }
        if (!canSetParent(id, parentId)) return false
        val parentIsJoint = parentId != null && rig?.joints?.any { it.id == parentId } == true
        val sceneObject = scene.allObjects().firstOrNull { it.id == id } ?: return false
        return scene.performHistoryAction {
            when {
                parentIsJoint -> scene.setSceneTreeParentOverride(id, parentId)
                parentId == null && sceneObject.sceneTreeParentOverride ->
                    scene.setSceneTreeParentOverride(id, null)
                else -> scene.setParent(id, parentId)
            }
        }
    }

    fun rename(id: String, name: String): Boolean {
        if (isRigElement(id)) return false
        val light = lights?.allLights()?.firstOrNull { it.id == id }
        if (light != null) {
            val manager = lights ?: return false
            if (name.isBlank() || manager.allLights().any { it.id != id && it.name.equals(name.trim(), true) }) return false
            return manager.updateLight(light.copy(name = name.trim()))
        }
        return scene.performHistoryAction { scene.renameObject(id, name) }
    }
    fun duplicate(id: String): SceneObject? =
        if (isRigElement(id)) null else scene.performHistoryAction { scene.duplicateObject(id) }
    fun duplicateLight(id: String): com.crafts3d.ph.scene.SceneLight? {
        if (isRigElement(id)) return null
        val duplicate = lights?.duplicateLight(id)
        if (duplicate != null) scene.clearSelection()
        return duplicate
    }
    fun resetLight(id: String): com.crafts3d.ph.scene.SceneLight? =
        if (isRigElement(id)) null else lights?.resetLight(id)
    fun delete(id: String): Boolean {
        if (isRigElement(id)) return false
        val manager = lights
        if (manager != null && manager.allLights().any { it.id == id }) {
            return manager.removeLight(id) != null
        }

        // A linked rig is a virtual Scene Tree branch beneath its Shape. Its child
        // Scene Objects may point to Bone IDs through sceneTreeParentId rather than
        // SceneObject.parentId, so include those virtual parents in the same delete.
        val linkedRig = manualRigSession?.snapshot()?.takeIf { rig ->
            rig.sceneObjectParentId == id ||
                rig.rootJoints.any { it.sceneTreeParentOverride && it.sceneTreeParentId == id }
        }
        val virtualParentIds = linkedRig?.joints?.map { it.id }?.toSet().orEmpty()
        val deleted = scene.performHistoryAction {
            scene.removeSubtree(id, virtualParentIds)
        }
        if (deleted && linkedRig != null) {
            // Keep the rig and its Bone hierarchy alive, but detach its roots from
            // the deleted Shape so the remaining rig branch stays visible in SCList.
            manualRigSession?.setSceneObjectParent(null)
        }
        return deleted
    }
    /** Only bones (not IK handles or pole controls) may participate in hierarchy drag-and-drop. */
    fun canDragForParent(id: String): Boolean {
        if (manualRigSession?.snapshot()?.joints?.any { it.id == id } == true) return true
        if (isRigElement(id) || isDefaultCamera(id)) return false
        return lights?.allLights()?.none { it.id == id } ?: true
    }

    fun isRigElement(id: String): Boolean {
        val rig = manualRigSession?.snapshot() ?: return false
        return rig.joints.any { it.id == id } || rig.ikHandles.any { it.id == id } ||
            rig.poleTargets.any { it.id == id } || rig.boneHandles.any { it.id == id }
    }
    fun isDefaultCamera(id: String) = scene.isDefaultCamera(id)
}
