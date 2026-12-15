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

    fun items(): List<SceneTreeItem> {
        val all = scene.allObjects()
        val selected = scene.selectedObjectId()
        val activeCamera = scene.activeCameraId()
        val currentRig = manualRigSession?.snapshot()
        val parentIds = all.mapNotNull { it.parentId }.toSet() +
            listOfNotNull(currentRig?.sceneObjectParentId) +
            currentRig?.joints.orEmpty().filter { it.sceneTreeParentOverride }
                .mapNotNull { it.sceneTreeParentId }.toSet()
        val visibleIds = if (searchQuery.isBlank()) null else all
            .filter { it.name.contains(searchQuery, ignoreCase = true) }
            .map { it.id }.toSet()
        val byParent = all.groupBy { it.parentId }
        val byId = all.associateBy { it.id }
        val flat = mutableListOf<Triple<SceneObject, Int, List<String>>>()
        val visited = mutableSetOf<String>()

        fun append(parent: String?, depth: Int, ancestors: List<String>) {
            byParent[parent].orEmpty().forEach { item ->
                if (!visited.add(item.id)) return@forEach
                if (visibleIds == null || item.id in visibleIds ||
                    hasMatchingDescendant(item.id, byParent, visibleIds, mutableSetOf())
                ) flat += Triple(item, depth, ancestors)
                if (item.id !in collapsedIds) append(item.id, depth + 1, ancestors + item.id)
            }
        }
        append(null, 0, emptyList())

        val objectItems = flat.mapIndexed { index, entry ->
            val item = entry.first
            val depth = entry.second
            val ancestors = entry.third
            val ancestorContinues = ancestors.map { ancestorId ->
                val ancestor = byId[ancestorId]
                val hasLaterSibling = ancestor?.let { ancestorObject ->
                    flat.drop(index + 1).any {
                        it.first.parentId == ancestorObject.parentId && it.first.id != ancestorId
                    }
                } ?: false
                val hasLaterDescendant = flat.drop(index + 1).any { ancestorId in it.third }
                hasLaterSibling || hasLaterDescendant
            }
            SceneTreeItem(
                item.id, item.name, item.type.name, item.parentId,
                item.visible, item.locked, item.id == selected, depth,
                item.id in parentIds, ancestorContinues,
                !flat.drop(index + 1).any { it.first.parentId == item.parentId },
                item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA && item.id == activeCamera
            )
        }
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
        val rigRows = rigItems()
        val rigRowsByParent = rigRows.groupBy { it.parentId }
        val combinedRows = mutableListOf<SceneTreeItem>()
        val emittedRigIds = mutableSetOf<String>()
        fun appendRigChildren(parentId: String?) {
            rigRowsByParent[parentId].orEmpty().forEach { rigItem ->
                if (!emittedRigIds.add(rigItem.id)) return@forEach
                combinedRows += rigItem
                appendRigChildren(rigItem.id)
            }
        }
        objectItems.forEach { objectItem ->
            combinedRows += objectItem
            appendRigChildren(objectItem.id)
        }
        appendRigChildren(null)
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
            if (joint.role == RigJointRole.ROOT) {
                if (parentId == null) return true
                val parent = scene.allObjects().firstOrNull { it.id == parentId } ?: return false
                return parent.type == com.crafts3d.ph.scene.SceneObjectType.SHAPE ||
                    parent.type == com.crafts3d.ph.scene.SceneObjectType.OBJECT ||
                    parent.type == com.crafts3d.ph.scene.SceneObjectType.CHARACTER
            }
            if (parentId != null && rig.joints.none { it.id == parentId }) {
                val parent = scene.allObjects().firstOrNull { it.id == parentId } ?: return false
                if (parent.type != com.crafts3d.ph.scene.SceneObjectType.SHAPE &&
                    parent.type != com.crafts3d.ph.scene.SceneObjectType.OBJECT &&
                    parent.type != com.crafts3d.ph.scene.SceneObjectType.CHARACTER
                ) return false
            }
            return session.canSetJointSceneTreeParent(id, parentId)
        }
        return !isRigElement(id) && (parentId == null || !isRigElement(parentId)) &&
            scene.canSetParent(id, parentId)
    }
    fun setParent(id: String, parentId: String?): Boolean {
        val session = manualRigSession
        val joint = session?.snapshot()?.joints?.firstOrNull { it.id == id }
        if (joint != null) {
            if (joint.role == RigJointRole.ROOT) return canSetParent(id, parentId) &&
                session.setSceneObjectParent(parentId)
            return canSetParent(id, parentId) && session.setJointSceneTreeParent(id, parentId)
        }
        return if (!canSetParent(id, parentId)) false
        else scene.performHistoryAction { scene.setParent(id, parentId) }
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
        return if (manager != null && manager.allLights().any { it.id == id })
            manager.removeLight(id) != null else scene.performHistoryAction { scene.removeSubtree(id) }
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
