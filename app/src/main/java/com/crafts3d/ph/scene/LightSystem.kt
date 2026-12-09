package com.crafts3d.ph.scene

import java.util.UUID

/** Editable light data owned by the scene's LightManager. */
enum class LightType { DIRECTIONAL, POINT, SPOT }

data class LightProperties(
    val color: Int = 0xFFFFFFFF.toInt(),
    val intensity: Float = 1f,
    val range: Float = 10f,
    val innerConeDegrees: Float = 20f,
    val outerConeDegrees: Float = 35f
) {
    fun isValid(): Boolean =
        intensity.isFinite() && intensity in 0f..100f &&
            range.isFinite() && range in 0.01f..10000f &&
            innerConeDegrees.isFinite() && innerConeDegrees in 0f..89f &&
            outerConeDegrees.isFinite() && outerConeDegrees in innerConeDegrees..89.9f
}

data class SceneLight(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: LightType,
    val transform: Transform3D = Transform3D(),
    val properties: LightProperties = LightProperties(),
    val enabled: Boolean = true,
    /** Optional scene-object parent. Transform is stored in parent-local space when set. */
    val parentObjectId: String? = null
)


/**
 * Resolves a light's local transform through the scene-object parent chain.
 * Scene objects and lights use the editor's XYZ Euler convention. A missing
 * parent safely falls back to the stored transform so legacy scenes stay usable.
 */
object LightTransformResolver {
    fun resolve(light: SceneLight, objects: List<SceneObject>): Transform3D {
        val byId = objects.associateBy { it.id }
        val chain = mutableListOf<SceneObject>()
        val visited = mutableSetOf<String>()
        var parentId = light.parentObjectId
        while (parentId != null) {
            if (!visited.add(parentId)) return light.transform
            val parent = byId[parentId] ?: return light.transform
            chain.add(parent)
            parentId = parent.parentId
        }
        var position = light.transform.position
        var rotation = light.transform.rotation
        var scale = light.transform.scale
        // Apply ancestors from the root down to the direct parent.
        for (parent in chain.asReversed()) {
            val scaled = Vector3(position.x * parent.transform.scale.x, position.y * parent.transform.scale.y, position.z * parent.transform.scale.z)
            position = add(parent.transform.position, rotate(scaled, parent.transform.rotation))
            rotation = Vector3(rotation.x + parent.transform.rotation.x, rotation.y + parent.transform.rotation.y, rotation.z + parent.transform.rotation.z)
            scale = Vector3(scale.x * parent.transform.scale.x, scale.y * parent.transform.scale.y, scale.z * parent.transform.scale.z)
        }
        return Transform3D(position, rotation, scale)
    }

    private fun add(a: Vector3, b: Vector3) = Vector3(a.x + b.x, a.y + b.y, a.z + b.z)

    private fun rotate(v: Vector3, r: Vector3): Vector3 {
        val x = Math.toRadians(r.x.toDouble()); val y = Math.toRadians(r.y.toDouble()); val z = Math.toRadians(r.z.toDouble())
        val cx = kotlin.math.cos(x).toFloat(); val sx = kotlin.math.sin(x).toFloat()
        val cy = kotlin.math.cos(y).toFloat(); val sy = kotlin.math.sin(y).toFloat()
        val cz = kotlin.math.cos(z).toFloat(); val sz = kotlin.math.sin(z).toFloat()
        val rx = v.x; val ry = v.y * cx - v.z * sx; val rz = v.y * sx + v.z * cx
        val yx = rx * cy + rz * sy; val yy = ry; val yz = -rx * sy + rz * cy
        return Vector3(yx * cz - yy * sz, yx * sz + yy * cz, yz)
    }
}

/**
 * Thread-safe light registry. The renderer consumes immutable snapshots so
 * editor mutations never expose the registry's internal collection.
 */
class LightRegistry {
    companion object { const val MAX_PROJECT_LIGHTS = 256 }
    private val lock = Any()
    private val lights = LinkedHashMap<String, SceneLight>()
    private var selectedId: String? = null

    fun add(type: LightType, name: String? = null): SceneLight = synchronized(lock) {
        check(lights.size < MAX_PROJECT_LIGHTS) { "Project light limit reached ($MAX_PROJECT_LIGHTS)" }
        val label = name?.trim()?.takeIf { it.isNotEmpty() } ?: nextNameLocked(type)
        val light = SceneLight(name = label, type = type)
        lights[light.id] = light
        selectedId = light.id
        light
    }

    fun tryAdd(type: LightType, name: String? = null): SceneLight? = synchronized(lock) {
        if (lights.size >= MAX_PROJECT_LIGHTS) return@synchronized null
        val label = name?.trim()?.takeIf { it.isNotEmpty() } ?: nextNameLocked(type)
        val light = SceneLight(name = label, type = type)
        lights[light.id] = light
        selectedId = light.id
        light
    }

    fun remove(id: String): SceneLight? = synchronized(lock) {
        val removed = lights.remove(id) ?: return@synchronized null
        if (selectedId == id) selectedId = lights.keys.lastOrNull()
        removed
    }

    fun duplicate(id: String): SceneLight? = synchronized(lock) {
        if (lights.size >= MAX_PROJECT_LIGHTS) return@synchronized null
        val source = lights[id] ?: return@synchronized null
        val baseName = "Copy of ${source.name}"
        val existing = lights.values.map { it.name }.toSet()
        var name = baseName
        var suffix = 2
        while (name in existing) {
            name = "$baseName ($suffix)"
            suffix++
        }
        val copy = source.copy(id = UUID.randomUUID().toString(), name = name)
        lights[copy.id] = copy
        selectedId = copy.id
        copy
    }

    fun reset(id: String): SceneLight? = synchronized(lock) {
        val current = lights[id] ?: return@synchronized null
        val reset = current.copy(
            transform = Transform3D(),
            properties = LightProperties(),
            enabled = true
        )
        lights[id] = reset
        reset
    }

    fun update(light: SceneLight): Boolean = synchronized(lock) {
        if (light.id !in lights || light.id.isBlank() || light.name.isBlank() ||
            !light.properties.isValid() || !isValidTransform(light.transform)
        ) return@synchronized false
        lights[light.id] = light.copy(name = light.name.trim())
        true
    }

    fun select(id: String?): Boolean = synchronized(lock) {
        if (id != null && id !in lights) return@synchronized false
        selectedId = id
        true
    }

    fun selected(): SceneLight? = synchronized(lock) { selectedId?.let(lights::get) }
    fun selectedId(): String? = synchronized(lock) { selectedId }
    fun snapshot(): List<SceneLight> = synchronized(lock) { lights.values.toList() }

    /** Returns enabled valid lights in stable order, prioritizing the selected light. */
    fun renderableSnapshot(limit: Int): List<SceneLight> = synchronized(lock) {
        if (limit <= 0) return@synchronized emptyList()
        val selected = selectedId?.let(lights::get)
            ?.takeIf { it.enabled && it.properties.isValid() }
        buildList {
            if (selected != null) add(selected)
            lights.values.asSequence()
                .filter { it.id != selected?.id && it.enabled && it.properties.isValid() }
                .take(limit - size)
                .forEach(::add)
        }
    }

    fun count(): Int = synchronized(lock) { lights.size }

    /** Atomically replace the registry from validated project data. */
    fun replaceAll(restored: List<SceneLight>, restoredSelectedId: String?): Boolean = synchronized(lock) {
        if (restored.size > MAX_PROJECT_LIGHTS ||
            restored.any { !isValidLight(it) } ||
            restored.map { it.id }.distinct().size != restored.size ||
            restored.map { it.name.trim() }.distinct().size != restored.size ||
            (restoredSelectedId != null && restored.none { it.id == restoredSelectedId })
        ) return@synchronized false
        lights.clear()
        restored.forEach { light -> lights[light.id] = light.copy(name = light.name.trim()) }
        selectedId = restoredSelectedId
        true
    }

    private fun isValidLight(light: SceneLight): Boolean =
        light.id.isNotBlank() && light.name.isNotBlank() &&
            light.properties.isValid() && isValidTransform(light.transform)

    private fun nextNameLocked(type: LightType): String {
        val prefix = type.name.lowercase().replaceFirstChar { it.uppercase() }
        val existing = lights.values.map { it.name }.toSet()
        var index = 1
        while ("$prefix $index" in existing) index++
        return "$prefix $index"
    }

    private fun isValidTransform(value: Transform3D): Boolean {
        val values = listOf(
            value.position.x, value.position.y, value.position.z,
            value.rotation.x, value.rotation.y, value.rotation.z,
            value.scale.x, value.scale.y, value.scale.z
        )
        return values.all { it.isFinite() } &&
            value.scale.x > 0f && value.scale.y > 0f && value.scale.z > 0f
    }
}

/** Public façade used by editor tools; keeps UI code independent of storage details. */
class LightManager(private val registry: LightRegistry = LightRegistry()) {
    fun addLight(type: LightType, name: String? = null): SceneLight = registry.add(type, name)
    fun tryAddLight(type: LightType, name: String? = null): SceneLight? = registry.tryAdd(type, name)
    fun removeLight(id: String): SceneLight? = registry.remove(id)
    fun duplicateLight(id: String): SceneLight? = registry.duplicate(id)
    fun resetLight(id: String): SceneLight? = registry.reset(id)
    fun updateLight(light: SceneLight): Boolean = registry.update(light)
    fun selectLight(id: String?): Boolean = registry.select(id)
    fun selectedLight(): SceneLight? = registry.selected()
    fun selectedLightId(): String? = registry.selectedId()
    fun allLights(): List<SceneLight> = registry.snapshot()
    fun renderableLights(limit: Int): List<SceneLight> = registry.renderableSnapshot(limit)
    fun lightCount(): Int = registry.count()
    fun restoreLights(lights: List<SceneLight>, selectedId: String?): Boolean = registry.replaceAll(lights, selectedId)
}
