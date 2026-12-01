package com.crafts3d.ph.scene.tree

import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject

class SceneTreeManager(private val scene: SceneManager) {
    private val collapsedIds = mutableSetOf<String>()
    private var searchQuery: String = ""
    fun setSearchQuery(value: String) { searchQuery = value.trim() }
    fun toggleExpanded(id: String) { if (!collapsedIds.add(id)) collapsedIds.remove(id) }
    fun isExpanded(id: String): Boolean = id !in collapsedIds
    fun items(): List<SceneTreeItem> {
        val all = scene.allObjects()
        val selected = scene.selectedObjectId()
        val parentIds = all.mapNotNull { it.parentId }.toSet()
        val visibleIds = if (searchQuery.isBlank()) null else all.filter { it.name.contains(searchQuery, ignoreCase = true) }.map { it.id }.toSet()
        val byParent = all.groupBy { it.parentId }
        val result = mutableListOf<SceneTreeItem>()
        val visited = mutableSetOf<String>()
        fun append(parent: String?, depth: Int, ancestorContinues: List<Boolean>) {
            val siblings = byParent[parent].orEmpty()
            siblings.forEachIndexed { index, item ->
                if (!visited.add(item.id)) return@forEachIndexed
                val lastSibling = index == siblings.lastIndex
                if (visibleIds == null || item.id in visibleIds || hasMatchingDescendant(item.id, byParent, visibleIds)) {
                    result += SceneTreeItem(
                        item.id, item.name, item.type.name, item.parentId,
                        item.visible, item.locked, item.id == selected, depth,
                        item.id in parentIds, ancestorContinues, lastSibling
                    )
                }
                if (item.id !in collapsedIds) {
                    append(item.id, depth + 1, ancestorContinues + (index < siblings.lastIndex))
                }
            }
        }
        append(null, 0, emptyList())
        // Do not append unvisited descendants as root rows: they may be hidden
        // intentionally because one of their ancestors is collapsed.
        return result
    }
    private fun hasMatchingDescendant(id: String, byParent: Map<String?, List<SceneObject>>, matches: Set<String>): Boolean =
        byParent[id].orEmpty().any { it.id in matches || hasMatchingDescendant(it.id, byParent, matches) }

    fun addGroup() = scene.addGroup()
    fun addCube() = scene.addObject(SceneObject(name = "Cube", type = com.crafts3d.ph.scene.SceneObjectType.SHAPE))
    fun select(id: String) = scene.selectObject(id)
    fun toggleVisibility(id: String) = scene.toggleVisibility(id)
    fun toggleLock(id: String) = scene.toggleLock(id)
    fun canSetParent(id: String, parentId: String?) = scene.canSetParent(id, parentId)
    fun setParent(id: String, parentId: String?) = scene.setParent(id, parentId)
    fun rename(id: String, name: String) = scene.renameObject(id, name)
    fun duplicate(id: String): SceneObject? = scene.duplicateObject(id)
    fun delete(id: String) = scene.removeSubtree(id)
}
