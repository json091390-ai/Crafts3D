package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType

/** Read-only inventory of every mesh in the selected character's scene subtree. */
data class CharacterMeshScanItem(
    val objectId: String,
    val name: String,
    val type: SceneObjectType,
    val parentId: String?,
    val vertexCount: Int?,
    val visible: Boolean,
    val locked: Boolean,
    val requiresTopologyConversion: Boolean,
    val rigidBoneParentId: String? = null
)

data class CharacterMeshScanReport(
    val rootObjectId: String,
    val rootName: String,
    val meshes: List<CharacterMeshScanItem>,
    val ignoredObjects: List<String>
) {
    val meshCount: Int get() = meshes.size
    val hiddenMeshCount: Int get() = meshes.count { !it.visible }
    val lockedMeshCount: Int get() = meshes.count { it.locked }
    val topologyConversionCount: Int get() = meshes.count { it.requiresTopologyConversion }
}

/**
 * Scans the complete selected asset hierarchy, not just the selected mesh.
 * The scan is intentionally read-only: it never changes selection, geometry, locks or materials.
 */
object CharacterMeshScanner {
    fun scan(objects: List<SceneObject>, selectedObjectId: String): CharacterMeshScanReport? {
        if (selectedObjectId.isBlank()) return null
        val byId = objects.associateBy { it.id }
        if (selectedObjectId !in byId) return null

        // Resolve the top-most valid parent so sibling mesh nodes under an imported
        // asset/group root are included in the same character scan.
        var root = byId.getValue(selectedObjectId)
        val ancestors = mutableSetOf<String>()
        while (root.parentId != null && ancestors.add(root.id)) {
            root = byId[root.parentId] ?: break
        }

        val children = objects.groupBy { it.parentId }
        val subtree = mutableListOf<SceneObject>()
        val visited = mutableSetOf<String>()
        fun visit(item: SceneObject) {
            if (!visited.add(item.id)) return
            subtree += item
            children[item.id].orEmpty().forEach(::visit)
        }
        visit(root)

        val meshItems = subtree.filter {
            it.type == SceneObjectType.SHAPE ||
                it.type == SceneObjectType.OBJECT ||
                it.type == SceneObjectType.CHARACTER
        }.map { item ->
            CharacterMeshScanItem(
                objectId = item.id,
                name = item.name,
                type = item.type,
                parentId = item.parentId,
                vertexCount = item.meshPositions?.size?.div(3),
                visible = item.visible,
                locked = item.locked,
                requiresTopologyConversion = item.meshTopology != null,
                rigidBoneParentId = item.sceneTreeParentId.takeIf { item.sceneTreeParentOverride && item.rigidBoneAttachment }
            )
        }
        // The selected asset/group root is a traversal boundary, not an imported
        // part to review. Keep reporting non-mesh descendants such as cameras.
        val ignored = subtree.asSequence()
            .filterNot { it.id == root.id }
            .filterNot {
                it.type == SceneObjectType.SHAPE ||
                    it.type == SceneObjectType.OBJECT ||
                    it.type == SceneObjectType.CHARACTER
            }
            .map { it.name }
            .toList()
        return CharacterMeshScanReport(root.id, root.name, meshItems, ignored)
    }
}
