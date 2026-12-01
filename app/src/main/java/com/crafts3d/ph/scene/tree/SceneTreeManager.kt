package com.crafts3d.ph.scene.tree

import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject

class SceneTreeManager(private val scene: SceneManager) {
    private val collapsedIds = mutableSetOf<String>()
    fun toggleExpanded(id: String) { if (!collapsedIds.add(id)) collapsedIds.remove(id) }
    fun items(): List<SceneTreeItem> {
        val all = scene.allObjects()
        val selected = scene.selectedObjectId()
        val parentIds = all.mapNotNull { it.parentId }.toSet()
        val byParent = all.groupBy { it.parentId }
        val result = mutableListOf<SceneTreeItem>()
        val visited = mutableSetOf<String>()
        fun append(parent: String?, depth: Int) {
            byParent[parent].orEmpty().forEach { item ->
                if (!visited.add(item.id)) return@forEach
                result += SceneTreeItem(item.id, item.name, item.type.name, item.parentId, item.visible, item.locked, item.id == selected, depth, item.id in parentIds)
                if (item.id !in collapsedIds) append(item.id, depth + 1)
            }
        }
        append(null, 0)
        all.filter { visited.add(it.id) }.forEach {
            result += SceneTreeItem(it.id, it.name, it.type.name, it.parentId, it.visible, it.locked, it.id == selected, 0, it.id in parentIds)
        }
        return result
    }
    fun select(id: String) = scene.selectObject(id)
    fun toggleVisibility(id: String) = scene.toggleVisibility(id)
    fun toggleLock(id: String) = scene.toggleLock(id)
    fun setParent(id: String, parentId: String?) = scene.setParent(id, parentId)
    fun rename(id: String, name: String) = scene.renameObject(id, name)
    fun duplicate(id: String): SceneObject? = scene.duplicateObject(id)
    fun delete(id: String) = scene.removeSubtree(id)
}
