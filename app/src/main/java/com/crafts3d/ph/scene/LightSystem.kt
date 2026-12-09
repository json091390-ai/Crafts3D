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
    /** Resolve the light through the complete object hierarchy using the renderer's matrix convention. */
    fun resolve(light: SceneLight, objects: List<SceneObject>): Transform3D {
        val world = lightWorldMatrix(light, objects) ?: return light.transform
        return decomposeTrs(world, rejectShear = false) ?: light.transform
    }

    /**
     * Re-parent a light without moving it in world space. Returns null when the
     * target is invalid or the resulting local matrix cannot be represented as TRS.
     */
    fun attachPreservingWorld(
        light: SceneLight,
        targetObjectId: String,
        objects: List<SceneObject>
    ): SceneLight? {
        val world = lightWorldMatrix(light, objects) ?: return null
        val byId = objects.associateBy { it.id }
        if (targetObjectId !in byId) return null
        val parentWorld = objectWorldMatrix(targetObjectId, byId, mutableSetOf()) ?: return null
        val inverseParent = FloatArray(16)
        if (!android.opengl.Matrix.invertM(inverseParent, 0, parentWorld, 0)) return null
        val local = FloatArray(16)
        android.opengl.Matrix.multiplyMM(local, 0, inverseParent, 0, world, 0)
        val transform = decomposeTrs(local, rejectShear = true) ?: return null
        return light.copy(parentObjectId = targetObjectId, transform = transform)
    }

    /** Detach a light while retaining its resolved world-space transform. */
    fun detachPreservingWorld(light: SceneLight, objects: List<SceneObject>): SceneLight =
        light.copy(parentObjectId = null, transform = resolve(light, objects))

    private fun lightWorldMatrix(light: SceneLight, objects: List<SceneObject>): FloatArray? {
        val byId = objects.associateBy { it.id }
        val parentId = light.parentObjectId
        val parentWorld = if (parentId == null) identity() else
            objectWorldMatrix(parentId, byId, mutableSetOf()) ?: return null
        val local = transformMatrix(light.transform)
        return FloatArray(16).also { android.opengl.Matrix.multiplyMM(it, 0, parentWorld, 0, local, 0) }
            .takeIf { matrix -> matrix.all(Float::isFinite) }
    }

    private fun objectWorldMatrix(
        id: String,
        objects: Map<String, SceneObject>,
        visiting: MutableSet<String>
    ): FloatArray? {
        if (!visiting.add(id)) return null
        val item = objects[id] ?: return null
        val local = transformMatrix(item.transform)
        val parentId = item.parentId ?: return local
        val parent = objectWorldMatrix(parentId, objects, visiting) ?: return null
        return FloatArray(16).also { android.opengl.Matrix.multiplyMM(it, 0, parent, 0, local, 0) }
            .takeIf { matrix -> matrix.all(Float::isFinite) }
    }

    private fun identity() = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }

    private fun transformMatrix(transform: Transform3D): FloatArray {
        val matrix = identity()
        android.opengl.Matrix.translateM(matrix, 0, transform.position.x, transform.position.y, transform.position.z)
        android.opengl.Matrix.rotateM(matrix, 0, transform.rotation.x, 1f, 0f, 0f)
        android.opengl.Matrix.rotateM(matrix, 0, transform.rotation.y, 0f, 1f, 0f)
        android.opengl.Matrix.rotateM(matrix, 0, transform.rotation.z, 0f, 0f, 1f)
        android.opengl.Matrix.scaleM(matrix, 0, transform.scale.x, transform.scale.y, transform.scale.z)
        return matrix
    }

    private fun decomposeTrs(matrix: FloatArray, rejectShear: Boolean): Transform3D? {
        if (matrix.size < 16 || matrix.any { !it.isFinite() }) return null
        val sx = kotlin.math.sqrt(matrix[0] * matrix[0] + matrix[1] * matrix[1] + matrix[2] * matrix[2])
        val sy = kotlin.math.sqrt(matrix[4] * matrix[4] + matrix[5] * matrix[5] + matrix[6] * matrix[6])
        val sz = kotlin.math.sqrt(matrix[8] * matrix[8] + matrix[9] * matrix[9] + matrix[10] * matrix[10])
        if (sx < 0.000001f || sy < 0.000001f || sz < 0.000001f) return null
        val x0 = matrix[0] / sx; val x1 = matrix[1] / sx; val x2 = matrix[2] / sx
        val y0 = matrix[4] / sy; val y1 = matrix[5] / sy; val y2 = matrix[6] / sy
        val z0 = matrix[8] / sz; val z1 = matrix[9] / sz; val z2 = matrix[10] / sz
        val shearXY = x0 * y0 + x1 * y1 + x2 * y2
        val shearXZ = x0 * z0 + x1 * z1 + x2 * z2
        val shearYZ = y0 * z0 + y1 * z1 + y2 * z2
        if (rejectShear && maxOf(kotlin.math.abs(shearXY), kotlin.math.abs(shearXZ), kotlin.math.abs(shearYZ)) > 0.001f) return null
        val determinant = x0 * (y1 * z2 - y2 * z1) - y0 * (x1 * z2 - x2 * z1) + z0 * (x1 * y2 - x2 * y1)
        val signedSx = if (determinant < 0f) -sx else sx
        val r00 = matrix[0] / signedSx
        val r01 = matrix[4] / sy
        val r02 = (matrix[8] / sz).coerceIn(-1f, 1f)
        val r12 = matrix[9] / sz
        val r22 = matrix[10] / sz
        val ry = kotlin.math.asin(r02)
        val cy = kotlin.math.cos(ry)
        val rx: Float
        val rz: Float
        if (kotlin.math.abs(cy) > 0.0001f) {
            rx = kotlin.math.atan2(-r12, r22)
            rz = kotlin.math.atan2(-r01, r00)
        } else {
            rx = kotlin.math.atan2(matrix[6] / sy, matrix[5] / sy)
            rz = 0f
        }
        val degrees = (180.0 / Math.PI).toFloat()
        return Transform3D(
            position = Vector3(matrix[12], matrix[13], matrix[14]),
            rotation = Vector3(rx * degrees, ry * degrees, rz * degrees),
            scale = Vector3(signedSx, sy, sz)
        )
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
