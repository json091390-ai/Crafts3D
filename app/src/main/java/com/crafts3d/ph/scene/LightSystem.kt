package com.crafts3d.ph.scene

import java.util.UUID

/** Editable light data owned by the scene's LightManager. */
enum class LightType { DIRECTIONAL, POINT, SPOT }

enum class ShadowQuality(val resolution: Int) {
    LOW(256), MEDIUM(512), HIGH(1024), ULTRA(1536)
}

data class LightProperties(
    val color: Int = 0xFFFFFFFF.toInt(),
    val intensity: Float = 1f,
    val range: Float = 10f,
    val innerConeDegrees: Float = 20f,
    val outerConeDegrees: Float = 35f,
    val castShadows: Boolean = true,
    /** 0 = sharp, 4 = broad filtering radius. */
    val shadowSoftness: Float = 1f,
    /** Normalized depth comparison bias; renderer applies type-specific scaling. */
    val shadowBias: Float = 0.001f,
    val shadowQuality: ShadowQuality = ShadowQuality.MEDIUM
) {
    fun isValid(): Boolean =
        intensity.isFinite() && intensity in 0f..100f &&
            range.isFinite() && range in 0.01f..10000f &&
            innerConeDegrees.isFinite() && innerConeDegrees in 0f..89f &&
            outerConeDegrees.isFinite() && outerConeDegrees in innerConeDegrees..89.9f &&
            shadowSoftness.isFinite() && shadowSoftness in 0f..4f &&
            shadowBias.isFinite() && shadowBias in 0.00001f..0.05f
}

data class SceneLight(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: LightType,
    val transform: Transform3D = Transform3D(),
    val properties: LightProperties = LightProperties(),
    val enabled: Boolean = true,
    /** Optional scene-object parent. Transform is stored in parent-local space when set. */
    val parentObjectId: String? = null,
    /** Scene Tree visibility affects only the editor marker, never light contribution. */
    val visible: Boolean = true,
    /** Locked lights remain renderable but cannot be transformed. */
    val locked: Boolean = false
)


/**
 * Resolves a light's local transform through the scene-object parent chain.
 * Scene objects and lights use the editor's XYZ Euler convention. A missing
 * parent safely falls back to the stored transform so legacy scenes stay usable.
 */
object LightTransformResolver {
    fun resolve(light: SceneLight, objects: List<SceneObject>): Transform3D =
        resolveWithIndex(light, objects.associateBy { it.id })

    /** Resolve every light with one shared object index instead of rebuilding it per light. */
    fun resolveAll(lights: List<SceneLight>, objects: List<SceneObject>): Map<String, Transform3D> {
        val byId = objects.associateBy { it.id }
        return lights.associate { it.id to resolveWithIndex(it, byId) }
    }

    private fun resolveWithIndex(light: SceneLight, byId: Map<String, SceneObject>): Transform3D {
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
        for (parent in chain.asReversed()) {
            val scaled = Vector3(position.x * parent.transform.scale.x, position.y * parent.transform.scale.y, position.z * parent.transform.scale.z)
            position = add(parent.transform.position, rotate(scaled, parent.transform.rotation))
            rotation = composeRotation(parent.transform.rotation, rotation)
            scale = Vector3(scale.x * parent.transform.scale.x, scale.y * parent.transform.scale.y, scale.z * parent.transform.scale.z)
        }
        return Transform3D(position, rotation, scale)
    }

    /** Convert a world-space movement delta into the light's stored parent-local space. */
    fun worldVectorToParentSpace(light: SceneLight, worldVector: Vector3, objects: List<SceneObject>): Vector3? {
        val parentId = light.parentObjectId ?: return worldVector
        val parent = resolve(
            SceneLight(name = "Parent Resolver", type = LightType.POINT, parentObjectId = parentId),
            objects
        )
        if (parent.scale.x == 0f || parent.scale.y == 0f || parent.scale.z == 0f) return null
        val local = inverseRotate(worldVector, parent.rotation)
        return Vector3(local.x / parent.scale.x, local.y / parent.scale.y, local.z / parent.scale.z)
            .takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
    }

    fun attachPreservingWorld(light: SceneLight, targetObjectId: String, objects: List<SceneObject>): SceneLight? {
        if (objects.none { it.id == targetObjectId }) return null
        val world = resolve(light, objects)
        val parent = resolve(SceneLight(name = "Parent Resolver", type = LightType.POINT, parentObjectId = targetObjectId), objects)
        if (parent.scale.x == 0f || parent.scale.y == 0f || parent.scale.z == 0f) return null
        val unrotated = inverseRotate(subtract(world.position, parent.position), parent.rotation)
        val localPosition = Vector3(unrotated.x / parent.scale.x, unrotated.y / parent.scale.y, unrotated.z / parent.scale.z)
        val localRotation = relativeRotation(parent.rotation, world.rotation)
        val localScale = Vector3(world.scale.x / parent.scale.x, world.scale.y / parent.scale.y, world.scale.z / parent.scale.z)
        if (listOf(localPosition.x,localPosition.y,localPosition.z,localRotation.x,localRotation.y,localRotation.z,localScale.x,localScale.y,localScale.z).any { !it.isFinite() } ||
            localScale.x <= 0f || localScale.y <= 0f || localScale.z <= 0f) return null
        return light.copy(parentObjectId = targetObjectId, transform = Transform3D(localPosition, localRotation, localScale))
    }

    fun detachPreservingWorld(light: SceneLight, objects: List<SceneObject>): SceneLight =
        light.copy(parentObjectId = null, transform = resolve(light, objects))

    /** Compose XYZ Euler rotations as quaternions (Rz * Ry * Rx), not by adding angles. */
    private data class Quaternion(val x: Double, val y: Double, val z: Double, val w: Double)

    private fun quaternion(euler: Vector3): Quaternion {
        val hx = Math.toRadians(euler.x.toDouble()) / 2.0
        val hy = Math.toRadians(euler.y.toDouble()) / 2.0
        val hz = Math.toRadians(euler.z.toDouble()) / 2.0
        val sx = kotlin.math.sin(hx); val cx = kotlin.math.cos(hx)
        val sy = kotlin.math.sin(hy); val cy = kotlin.math.cos(hy)
        val sz = kotlin.math.sin(hz); val cz = kotlin.math.cos(hz)
        return Quaternion(
            sx * cy * cz - cx * sy * sz,
            cx * sy * cz + sx * cy * sz,
            cx * cy * sz - sx * sy * cz,
            cx * cy * cz + sx * sy * sz
        )
    }

    private fun multiply(a: Quaternion, b: Quaternion): Quaternion = Quaternion(
        a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
        a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
        a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
        a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z
    )

    private fun toEuler(q: Quaternion): Vector3 {
        val sinX = 2.0 * (q.w * q.x + q.y * q.z)
        val cosX = 1.0 - 2.0 * (q.x * q.x + q.y * q.y)
        val sinY = (2.0 * (q.w * q.y - q.z * q.x)).coerceIn(-1.0, 1.0)
        val sinZ = 2.0 * (q.w * q.z + q.x * q.y)
        val cosZ = 1.0 - 2.0 * (q.y * q.y + q.z * q.z)
        return Vector3(
            Math.toDegrees(kotlin.math.atan2(sinX, cosX)).toFloat(),
            Math.toDegrees(kotlin.math.asin(sinY)).toFloat(),
            Math.toDegrees(kotlin.math.atan2(sinZ, cosZ)).toFloat()
        )
    }

    private fun composeRotation(parent: Vector3, local: Vector3): Vector3 =
        toEuler(multiply(quaternion(parent), quaternion(local)))

    private fun relativeRotation(parent: Vector3, world: Vector3): Vector3 {
        val p = quaternion(parent)
        val inverse = Quaternion(-p.x, -p.y, -p.z, p.w)
        return toEuler(multiply(inverse, quaternion(world)))
    }

    private fun add(a: Vector3, b: Vector3) = Vector3(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun subtract(a: Vector3, b: Vector3) = Vector3(a.x - b.x, a.y - b.y, a.z - b.z)

    private fun rotate(v: Vector3, r: Vector3): Vector3 {
        val x = Math.toRadians(r.x.toDouble()); val y = Math.toRadians(r.y.toDouble()); val z = Math.toRadians(r.z.toDouble())
        val cx = kotlin.math.cos(x).toFloat(); val sx = kotlin.math.sin(x).toFloat()
        val cy = kotlin.math.cos(y).toFloat(); val sy = kotlin.math.sin(y).toFloat()
        val cz = kotlin.math.cos(z).toFloat(); val sz = kotlin.math.sin(z).toFloat()
        val rx = v.x; val ry = v.y * cx - v.z * sx; val rz = v.y * sx + v.z * cx
        val yx = rx * cy + rz * sy; val yy = ry; val yz = -rx * sy + rz * cy
        return Vector3(yx * cz - yy * sz, yx * sz + yy * cz, yz)
    }

    private fun inverseRotate(v: Vector3, r: Vector3): Vector3 {
        val z = Math.toRadians(-r.z.toDouble()); val y = Math.toRadians(-r.y.toDouble()); val x = Math.toRadians(-r.x.toDouble())
        val cz = kotlin.math.cos(z).toFloat(); val sz = kotlin.math.sin(z).toFloat()
        val cy = kotlin.math.cos(y).toFloat(); val sy = kotlin.math.sin(y).toFloat()
        val cx = kotlin.math.cos(x).toFloat(); val sx = kotlin.math.sin(x).toFloat()
        val rzX = v.x * cz - v.y * sz; val rzY = v.x * sz + v.y * cz; val rzZ = v.z
        // Apply inverse Y rotation (the inverse of the resolver's Ry convention).
        val ryX = rzX * cy + rzZ * sy; val ryY = rzY; val ryZ = -rzX * sy + rzZ * cy
        return Vector3(ryX, ryY * cx - ryZ * sx, ryY * sx + ryZ * cx)
    }
}

/**
 * Camera data used only to rank render candidates. It never changes saved Light data.
 */
data class LightRenderView(
    val cameraPosition: Vector3,
    val cameraForward: Vector3,
    val target: Vector3
)

/**
 * Stable, camera-aware ranking for the renderer's bounded Light budget.
 * Selected Lights remain first; Directional Lights receive a global-coverage
 * preference, while local Lights are ranked by target influence, camera view,
 * and (for Spot Lights) whether their cone points toward the current focal area.
 */
object LightRenderPrioritySelector {
    fun select(
        lights: List<SceneLight>,
        selectedId: String?,
        limit: Int,
        view: LightRenderView,
        objects: List<SceneObject>
    ): List<SceneLight> {
        if (limit <= 0) return emptyList()
        val eligible = lights.filter { it.enabled && it.properties.isValid() }
        if (eligible.isEmpty()) return emptyList()

        val selected = eligible.firstOrNull { it.id == selectedId }
        val worldTransforms = LightTransformResolver.resolveAll(eligible, objects)
        val ranked = eligible.asSequence()
            .filter { it.id != selected?.id }
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<SceneLight>> {
                    score(it.value, worldTransforms.getValue(it.value.id), view)
                }.thenBy { it.index }
            )
            .take((limit - if (selected == null) 0 else 1).coerceAtLeast(0))
            .map { it.value }
            .toList()

        return buildList {
            if (selected != null) add(selected)
            addAll(ranked)
        }
    }

    private fun score(light: SceneLight, transform: Transform3D, view: LightRenderView): Float {
        val intensity = light.properties.intensity.coerceIn(0f, 100f)
        if (light.type == LightType.DIRECTIONAL) return 10_000f + intensity

        val dx = view.target.x - transform.position.x
        val dy = view.target.y - transform.position.y
        val dz = view.target.z - transform.position.z
        val targetDistance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.001f)
        val range = light.properties.range.coerceIn(0.01f, 10_000f)
        val rangeInfluence = range / (targetDistance + 1f)

        val cameraDx = transform.position.x - view.cameraPosition.x
        val cameraDy = transform.position.y - view.cameraPosition.y
        val cameraDz = transform.position.z - view.cameraPosition.z
        val cameraDistance = kotlin.math.sqrt(
            cameraDx * cameraDx + cameraDy * cameraDy + cameraDz * cameraDz
        )
        val viewRelevance = if (cameraDistance <= 0.001f) {
            1f
        } else {
            val facing = (
                (cameraDx * view.cameraForward.x + cameraDy * view.cameraForward.y +
                    cameraDz * view.cameraForward.z) / cameraDistance
                ).coerceIn(-1f, 1f)
            0.35f + 0.65f * ((facing + 1f) * 0.5f)
        }

        val aimRelevance = if (light.type == LightType.SPOT) {
            val direction = LightDirectionMath.spotForwardDirection(transform.rotation)
            val toTargetX = dx / targetDistance
            val toTargetY = dy / targetDistance
            val toTargetZ = dz / targetDistance
            val alignment = (direction.x * toTargetX + direction.y * toTargetY +
                direction.z * toTargetZ).coerceIn(-1f, 1f)
            val coneCosine = kotlin.math.cos(
                Math.toRadians(light.properties.outerConeDegrees.toDouble())
            ).toFloat()
            val coneCoverage = ((alignment - coneCosine) / (1f - coneCosine).coerceAtLeast(0.001f))
                .coerceIn(0f, 1f)
            0.2f + 0.8f * coneCoverage
        } else {
            1f
        }

        return intensity * rangeInfluence * viewRelevance * aimRelevance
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
    private var shadowRevisionValue = 0L

    /** Monotonic revision for light changes that can affect shadow selection or maps. */
    fun shadowRevision(): Long = synchronized(lock) { shadowRevisionValue }

    fun add(type: LightType, name: String? = null): SceneLight = synchronized(lock) {
        shadowRevisionValue++
        check(lights.size < MAX_PROJECT_LIGHTS) { "Project light limit reached ($MAX_PROJECT_LIGHTS)" }
        val label = name?.trim()?.takeIf { it.isNotEmpty() } ?: nextNameLocked(type)
        val light = SceneLight(name = label, type = type)
        lights[light.id] = light
        selectedId = light.id
        light
    }

    fun tryAdd(type: LightType, name: String? = null): SceneLight? = synchronized(lock) {
        shadowRevisionValue++
        if (lights.size >= MAX_PROJECT_LIGHTS) return@synchronized null
        val label = name?.trim()?.takeIf { it.isNotEmpty() } ?: nextNameLocked(type)
        val light = SceneLight(name = label, type = type)
        lights[light.id] = light
        selectedId = light.id
        light
    }

    fun remove(id: String): SceneLight? = synchronized(lock) {
        shadowRevisionValue++
        val removed = lights.remove(id) ?: return@synchronized null
        if (selectedId == id) selectedId = lights.keys.lastOrNull()
        removed
    }

    fun duplicate(id: String): SceneLight? = synchronized(lock) {
        shadowRevisionValue++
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
        shadowRevisionValue++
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
        shadowRevisionValue++
        if (light.id !in lights || light.id.isBlank() || light.name.isBlank() ||
            !light.properties.isValid() || !isValidTransform(light.transform)
        ) return@synchronized false
        lights[light.id] = light.copy(name = light.name.trim())
        true
    }

    fun select(id: String?): Boolean = synchronized(lock) {
        shadowRevisionValue++
        if (id != null && (lights[id] == null || !lights[id]!!.visible)) return@synchronized false
        selectedId = id
        true
    }

    fun toggleVisibility(id: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = lights[id] ?: return@synchronized false
        val updated = current.copy(visible = !current.visible)
        lights[id] = updated
        if (!updated.visible && selectedId == id) selectedId = null
        true
    }

    fun toggleLock(id: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = lights[id] ?: return@synchronized false
        lights[id] = current.copy(locked = !current.locked)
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

    /** Camera-aware render snapshot; the registry and saved Light order remain untouched. */
    fun renderableSnapshot(limit: Int, view: LightRenderView, objects: List<SceneObject>): List<SceneLight> {
        if (limit <= 0) return emptyList()
        val (candidates, selected) = synchronized(lock) {
            lights.values.toList() to selectedId
        }
        return LightRenderPrioritySelector.select(candidates, selected, limit, view, objects)
    }

    fun count(): Int = synchronized(lock) { lights.size }

    /** Atomically replace the registry from validated project data. */
    fun replaceAll(restored: List<SceneLight>, restoredSelectedId: String?): Boolean = synchronized(lock) {
        shadowRevisionValue++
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
    @Volatile private var beforeMutationListener: (() -> Unit)? = null

    /** Connects light edits to the editor-wide history coordinator. */
    fun setBeforeMutationListener(listener: (() -> Unit)?) {
        beforeMutationListener = listener
    }

    fun addLight(type: LightType, name: String? = null): SceneLight {
        beforeMutationListener?.invoke()
        return registry.add(type, name)
    }
    fun tryAddLight(type: LightType, name: String? = null): SceneLight? {
        beforeMutationListener?.invoke()
        return registry.tryAdd(type, name)
    }
    fun removeLight(id: String): SceneLight? {
        beforeMutationListener?.invoke()
        return registry.remove(id)
    }
    fun duplicateLight(id: String): SceneLight? {
        beforeMutationListener?.invoke()
        return registry.duplicate(id)
    }
    fun resetLight(id: String): SceneLight? {
        beforeMutationListener?.invoke()
        return registry.reset(id)
    }
    fun updateLight(light: SceneLight): Boolean {
        beforeMutationListener?.invoke()
        return registry.update(light)
    }
    fun selectLight(id: String?): Boolean {
        beforeMutationListener?.invoke()
        return registry.select(id)
    }
    fun toggleLightVisibility(id: String): Boolean {
        beforeMutationListener?.invoke()
        return registry.toggleVisibility(id)
    }
    fun toggleLightLock(id: String): Boolean {
        beforeMutationListener?.invoke()
        return registry.toggleLock(id)
    }
    fun selectedLight(): SceneLight? = registry.selected()
    fun selectedLightId(): String? = registry.selectedId()
    fun allLights(): List<SceneLight> = registry.snapshot()
    fun renderableLights(limit: Int): List<SceneLight> = registry.renderableSnapshot(limit)
    fun renderableLights(limit: Int, view: LightRenderView, objects: List<SceneObject>): List<SceneLight> =
        registry.renderableSnapshot(limit, view, objects)
    fun lightCount(): Int = registry.count()
    fun shadowRevision(): Long = registry.shadowRevision()
    fun restoreLights(lights: List<SceneLight>, selectedId: String?): Boolean = registry.replaceAll(lights, selectedId)
}
