package com.crafts3d.ph.scene

/**
 * Thread-safe scene registry and selection owner.
 * Rendering and input layers can observe snapshots without owning scene state.
 */
class SceneManager {
    private val lock = Any()
    private val objects = LinkedHashMap<String, SceneObject>()
    private var selectedObjectId: String? = null

    fun addGroup(name: String = "Group"): SceneObject? = synchronized(lock) {
        val group = SceneObject(name = name, type = SceneObjectType.GROUP, selectable = false)
        objects[group.id] = group
        group
    }

    fun addObject(sceneObject: SceneObject): Boolean = synchronized(lock) {
        if (objects.containsKey(sceneObject.id)) return@synchronized false
        objects[sceneObject.id] = sceneObject
        true
    }

    fun removeObject(id: String): SceneObject? = synchronized(lock) {
        val removed = objects.remove(id)
        if (selectedObjectId == id) selectedObjectId = null
        removed
    }

    fun getObject(id: String): SceneObject? = synchronized(lock) {
        objects[id]
    }

    fun allObjects(): List<SceneObject> = synchronized(lock) {
        objects.values.toList()
    }

    fun selectedObject(): SceneObject? = synchronized(lock) {
        selectedObjectId?.let { id -> objects[id]?.takeIf { isEffectivelyVisibleLocked(id) } }
    }

    fun selectedObjectId(): String? = synchronized(lock) {
        selectedObjectId
    }

    /** A child is renderable only when it and every ancestor are visible. */
    fun isEffectivelyVisible(id: String): Boolean = synchronized(lock) {
        isEffectivelyVisibleLocked(id)
    }

    private fun isEffectivelyVisibleLocked(id: String): Boolean {
        var current = objects[id] ?: return false
        if (!current.visible) return false
        val visited = mutableSetOf<String>()
        while (current.parentId != null) {
            val parentId = current.parentId ?: break
            if (!visited.add(parentId)) return false
            current = objects[parentId] ?: return false
            if (!current.visible) return false
        }
        return true
    }

    fun selectObject(id: String?): Boolean = synchronized(lock) {
        if (id == null) {
            selectedObjectId = null
            return@synchronized true
        }
        val candidate = objects[id] ?: return@synchronized false
        if (!candidate.selectable || !isEffectivelyVisibleLocked(id) || candidate.locked) return@synchronized false
        selectedObjectId = id
        true
    }

    fun updateTransform(id: String, transform: Transform3D): Boolean = synchronized(lock) {
        val current = objects[id] ?: return@synchronized false
        if (current.locked) return@synchronized false
        objects[id] = current.copy(transform = transform)
        true
    }

    fun toggleLock(id: String): Boolean = synchronized(lock) {
        val current = objects[id] ?: return@synchronized false
        objects[id] = current.copy(locked = !current.locked)
        if (objects[id]!!.locked && selectedObjectId == id) selectedObjectId = null
        true
    }

    fun toggleVisibility(id: String): Boolean = synchronized(lock) {
        val current = objects[id] ?: return@synchronized false
        objects[id] = current.copy(visible = !current.visible)
        if (!objects[id]!!.visible && selectedObjectId == id) selectedObjectId = null
        true
    }

    fun renameObject(id: String, name: String): Boolean = synchronized(lock) {
        val current = objects[id] ?: return@synchronized false
        val clean = name.trim()
        if (clean.isEmpty()) return@synchronized false
        objects[id] = current.copy(name = clean)
        true
    }

    fun duplicateObject(id: String): SceneObject? = synchronized(lock) {
        val current = objects[id] ?: return@synchronized null
        val duplicate = current.copy(id = java.util.UUID.randomUUID().toString(), name = "${current.name} Copy", parentId = current.parentId)
        objects[duplicate.id] = duplicate
        selectedObjectId = duplicate.id
        duplicate
    }

    fun canSetParent(id: String, parentId: String?): Boolean = synchronized(lock) {
        canSetParentLocked(id, parentId)
    }

    fun setParent(id: String, parentId: String?): Boolean = synchronized(lock) {
        if (!canSetParentLocked(id, parentId)) return@synchronized false
        val current = objects[id] ?: return@synchronized false
        objects[id] = current.copy(parentId = parentId)
        true
    }

    private fun canSetParentLocked(id: String, parentId: String?): Boolean {
        if (!objects.containsKey(id)) return false
        if (parentId == id || (parentId != null && !objects.containsKey(parentId))) return false
        var ancestor = parentId
        while (ancestor != null) {
            if (ancestor == id) return false
            ancestor = objects[ancestor]?.parentId
        }
        return true
    }

    fun removeSubtree(id: String): Boolean = synchronized(lock) {
        if (!objects.containsKey(id)) return@synchronized false
        val toRemove = mutableSetOf<String>()
        fun collect(parent: String) {
            toRemove.add(parent)
            objects.values.filter { it.parentId == parent }.forEach { collect(it.id) }
        }
        collect(id)
        toRemove.forEach { objects.remove(it) }
        if (selectedObjectId in toRemove) selectedObjectId = null
        true
    }

    fun clearSelection() = synchronized(lock) {
        selectedObjectId = null
    }
}
