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
                    hasMatchingDescendant(item.id, byParent, visibleIds)
                ) {
                    flat += Triple(item, depth, ancestors)
                }
                if (item.id !in collapsedIds) {
                    append(item.id, depth + 1, ancestors + item.id)
                }
            }
        }
        append(null, 0, emptyList())

        return flat.mapIndexed { index, entry ->
            val item = entry.first
            val depth = entry.second
            val ancestors = entry.third
            val siblings = byParent[item.parentId].orEmpty()
            val siblingIndex = siblings.indexOfFirst { it.id == item.id }
            val ancestorContinues = ancestors.map { ancestorId ->
                val ancestor = byId[ancestorId]
                val ancestorSiblings = ancestor?.let { byParent[it.parentId].orEmpty() }.orEmpty()
                val ancestorIndex = ancestorSiblings.indexOfFirst { it.id == ancestorId }
                val hasLaterSibling = ancestorIndex >= 0 && ancestorIndex < ancestorSiblings.lastIndex
                val hasLaterDescendant = flat.drop(index + 1).any { ancestorId in it.third }
                hasLaterSibling || hasLaterDescendant
            }
            SceneTreeItem(
                item.id, item.name, item.type.name, item.parentId,
                item.visible, item.locked, item.id == selected, depth,
                item.id in parentIds, ancestorContinues,
                siblingIndex >= 0 && siblingIndex == siblings.lastIndex
            )
        }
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
