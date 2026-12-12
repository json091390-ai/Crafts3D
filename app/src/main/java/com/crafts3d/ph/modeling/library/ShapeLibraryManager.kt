package com.crafts3d.ph.modeling.library

import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType

class ShapeLibraryManager(private val scene: SceneManager) {
    fun addShape(item: ShapeLibraryItem): SceneObject? = scene.performHistoryAction {
        val sameTypeCount = scene.allObjects().count { it.name.startsWith(item.title) }
        val name = if (sameTypeCount == 0) item.title else "${item.title} ${sameTypeCount + 1}"
        val shape = SceneObject(
            name = name,
            type = SceneObjectType.SHAPE,
            primitive = item.primitive,
            materialColor = 0xFFD9DEE7.toInt()
        )
        if (!scene.addObject(shape)) return@performHistoryAction null
        scene.selectObject(shape.id)
        shape
    }
}
