package com.crafts3d.ph.scene.tree

import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject

class SceneTreeManager(private val scene: SceneManager) {
    fun items(): List<SceneTreeItem> {
        val all = scene.allObjects()
        val selected = scene.selectedObjectId()
        val byParent = all.groupBy { it.parentId }
        val result = mutableListOf<SceneTreeItem>()
        val visited = mutableSetOf<String>()
        fun append(parent: String?, depth: Int) {
            byParent[parent].orEmpty().forEach { item ->
                if (!visited.add(item.id)) return@forEach
                result += SceneTreeItem(item.id, item.name, item.type.name, item.parentId, item.visible, item.id == selected, depth)
                append(item.id, depth + 1)
            }
        }
        append(null, 0)
        all.filter { visited.add(it.id) }.forEach {
            result += SceneTreeItem(it.id, it.name, it.type.name, it.parentId, it.visible, it.id == selected, 0)
        }
        return result
    }
    fun select(id: String) = scene.selectObject(id)
    fun toggleVisibility(id: String) = scene.toggleVisibility(id)
    fun rename(id: String, name: String) = scene.renameObject(id, name)
    fun duplicate(id: String): SceneObject? = scene.duplicateObject(id)
    fun delete(id: String) = scene.removeSubtree(id)
}
