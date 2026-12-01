package com.crafts3d.ph.scene

/**
 * Thread-safe scene registry and selection owner.
 * Rendering and input layers can observe snapshots without owning scene state.
 */
class SceneManager {
    private val lock = Any()
    private val objects = LinkedHashMap<String, SceneObject>()
    private var selectedObjectId: String? = null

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
        selectedObjectId?.let(objects::get)
    }

    fun selectedObjectId(): String? = synchronized(lock) {
        selectedObjectId
    }

    fun selectObject(id: String?): Boolean = synchronized(lock) {
        if (id == null) {
            selectedObjectId = null
            return@synchronized true
        }
        val candidate = objects[id] ?: return@synchronized false
        if (!candidate.selectable || !candidate.visible) return@synchronized false
        selectedObjectId = id
        true
    }

    fun updateTransform(id: String, transform: Transform3D): Boolean = synchronized(lock) {
        val current = objects[id] ?: return@synchronized false
        objects[id] = current.copy(transform = transform)
        true
    }

    fun clearSelection() = synchronized(lock) {
        selectedObjectId = null
    }
}
