package com.crafts3d.ph.scene

import android.opengl.Matrix

/**
 * Thread-safe scene registry and selection owner.
 * Rendering and input layers can observe snapshots without owning scene state.
 */
class SceneManager {
    private val lock = Any()
    private val objects = LinkedHashMap<String, SceneObject>()
    private val materials = LinkedHashMap<String, PbrMaterial>()
    private var selectedObjectId: String? = null
    private var activeCameraId: String? = null
    private var projectIdentity = ProjectIdentity()
    private var shadowRevisionValue = 0L

    /** Monotonic revision for changes that can affect cached shadow maps. */
    fun shadowRevision(): Long = synchronized(lock) { shadowRevisionValue }

    /** Returns the stable identity and current display name of this scene's project. */
    fun projectIdentity(): ProjectIdentity = synchronized(lock) { projectIdentity.copy() }

    /** Renames the project without changing its unique identity. */
    fun renameProject(name: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val clean = name.trim()
        if (clean.isEmpty()) return@synchronized false
        projectIdentity = projectIdentity.copy(name = clean)
        true
    }

    /** Assigns a project identity to the scene and links every registered object to it. */
    fun setProjectIdentity(identity: ProjectIdentity): Boolean = synchronized(lock) {
        shadowRevisionValue++
        if (identity.id.isBlank() || identity.name.isBlank()) return@synchronized false
        projectIdentity = identity.copy(name = identity.name.trim())
        objects.replaceAll { _, item -> item.copy(projectId = projectIdentity.id) }
        true
    }

    fun addGroup(name: String = "Group"): SceneObject? = synchronized(lock) {
        shadowRevisionValue++
        val group = SceneObject(name = name, type = SceneObjectType.GROUP, selectable = true, projectId = projectIdentity.id)
        objects[group.id] = group
        group
    }

    /** Ensures every live editor scene has its permanent Default Camera entry. */
    fun ensureDefaultCamera(): SceneObject = synchronized(lock) {
        shadowRevisionValue++
        val existing = objects[CameraPerspectiveState.DEFAULT_CAMERA_ID]
        if (existing != null) {
            require(existing.type == SceneObjectType.CAMERA) { "Reserved Default Camera ID is already in use" }
            if (existing.cameraPerspective == null || existing.meshPositions == null) {
                objects[existing.id] = existing.copy(
                    cameraPerspective = existing.cameraPerspective ?: CameraPerspectiveState(),
                    meshPositions = existing.meshPositions ?: MovieCameraMesh.create(),
                    materialColor = existing.materialColor ?: 0xFF252A31.toInt()
                )
            }
            if (activeCameraId == null || objects[activeCameraId]?.type != SceneObjectType.CAMERA) {
                activeCameraId = existing.id
            }
            return@synchronized objects.getValue(existing.id)
        }
        val camera = SceneObject(
            id = CameraPerspectiveState.DEFAULT_CAMERA_ID,
            name = CameraPerspectiveState.DEFAULT_CAMERA_NAME,
            type = SceneObjectType.CAMERA,
            transform = Transform3D(position = Vector3(-3f, 0f, 0f)),
            selectable = true,
            projectId = projectIdentity.id,
            cameraPerspective = CameraPerspectiveState(),
            meshPositions = MovieCameraMesh.create(),
            materialColor = 0xFF252A31.toInt()
        )
        objects[camera.id] = camera
        if (activeCameraId == null) activeCameraId = camera.id
        camera
    }

    /** Adds a new camera scene object without changing the current Active Camera. */
    fun addCamera(): SceneObject? = synchronized(lock) {
        shadowRevisionValue++
        if (CameraPerspectiveState.DEFAULT_CAMERA_ID !in objects) ensureDefaultCamera()
        val existingNames = objects.values.map { it.name }.toSet()
        var number = 1
        var name: String
        do {
            name = "Camera ${number.toString().padStart(2, '0')}"
            number++
        } while (name in existingNames)
        // Every newly added camera starts from the user's fixed transform defaults.
        val cameraX = 0f
        val cameraY = 2f
        val cameraZ = 5f
        val camera = SceneObject(
            name = name,
            type = SceneObjectType.CAMERA,
            transform = Transform3D(
                position = Vector3(cameraX, cameraY, cameraZ),
                rotation = Vector3(-20f, 0f, 0f)
            ),
            projectId = projectIdentity.id,
            cameraPerspective = CameraPerspectiveState(),
            meshPositions = MovieCameraMesh.create(),
            materialColor = 0xFF252A31.toInt()
        )
        objects[camera.id] = camera
        camera
    }

    fun activeCameraId(): String? = synchronized(lock) {
        activeCameraId?.takeIf { objects[it]?.type == SceneObjectType.CAMERA }
    }

    /** Switches the viewport camera identity; selecting a row alone does not call this. */
    fun activateCamera(id: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        if (objects[id]?.type != SceneObjectType.CAMERA) return@synchronized false
        activeCameraId = id
        true
    }

    fun isDefaultCamera(id: String): Boolean =
        id == CameraPerspectiveState.DEFAULT_CAMERA_ID

    fun updateCameraPerspective(id: String, state: CameraPerspectiveState): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.type != SceneObjectType.CAMERA || !state.isValid()) return@synchronized false
        objects[id] = current.copy(cameraPerspective = state)
        true
    }

    fun addObject(sceneObject: SceneObject): Boolean = synchronized(lock) {
        shadowRevisionValue++
        if (objects.containsKey(sceneObject.id) ||
            sceneObject.parentId == sceneObject.id ||
            (sceneObject.parentId != null && !objects.containsKey(sceneObject.parentId)) ||
            (sceneObject.projectId != null && sceneObject.projectId != projectIdentity.id) ||
            !isValidTransform(sceneObject.transform) ||
            !isValidMeshPositions(sceneObject.meshPositions) ||
            !isValidMeshTopology(sceneObject.meshTopology) ||
            sceneObject.materialSlots.size > 128 ||
            sceneObject.faceMaterialAssignments.isNotEmpty() && sceneObject.meshTopology == null ||
            sceneObject.materialSlots.any { it !in materials } ||
            (sceneObject.materialSlots.isEmpty() && (sceneObject.activeMaterialSlotIndex != 0 || sceneObject.faceMaterialAssignments.isNotEmpty())) ||
            (sceneObject.materialSlots.isNotEmpty() && sceneObject.activeMaterialSlotIndex !in sceneObject.materialSlots.indices) ||
            sceneObject.faceMaterialAssignments.any { (face, slot) ->
                face < 0 || slot !in sceneObject.materialSlots.indices ||
                    (sceneObject.meshTopology != null && face !in sceneObject.meshTopology.faces.indices)
            } ||
            (sceneObject.type == SceneObjectType.CAMERA && sceneObject.cameraPerspective?.isValid() != true) ||
            (sceneObject.type != SceneObjectType.CAMERA && sceneObject.cameraPerspective != null)
        ) return@synchronized false
        // Independent objects and hierarchy children are both linked to the active project.
        objects[sceneObject.id] = if (sceneObject.projectId == projectIdentity.id) {
            sceneObject
        } else {
            sceneObject.copy(projectId = projectIdentity.id)
        }
        true
    }

    fun removeObject(id: String): SceneObject? = synchronized(lock) {
        shadowRevisionValue++
        val removed = objects[id] ?: return@synchronized null
        if (!removeSubtreeLocked(id)) return@synchronized null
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

    /** Immutable snapshots of the project material library. */
    fun allMaterials(): List<PbrMaterial> = synchronized(lock) { materials.values.toList() }

    fun getMaterial(id: String): PbrMaterial? = synchronized(lock) { materials[id] }

    fun addMaterial(material: PbrMaterial): Boolean = synchronized(lock) {
        if (materials.size >= 1024 || !material.isValid() || materials.containsKey(material.id) ||
            materials.values.any { it.name.equals(material.name.trim(), ignoreCase = true) }) return@synchronized false
        materials[material.id] = material.copy(name = material.name.trim(), textures = material.textures.toMap())
        true
    }

    fun updateMaterial(material: PbrMaterial): Boolean = synchronized(lock) {
        val current = materials[material.id] ?: return@synchronized false
        if (!material.isValid() || materials.values.any {
                it.id != material.id && it.name.equals(material.name.trim(), ignoreCase = true)
            }) return@synchronized false
        materials[material.id] = material.copy(name = material.name.trim(), textures = material.textures.toMap())
        true
    }

    fun duplicateMaterial(id: String): PbrMaterial? = synchronized(lock) {
        val source = materials[id] ?: return@synchronized null
        if (materials.size >= 1024) return@synchronized null
        var suffix = 1
        var name: String
        do {
            name = "${source.name} Copy" + if (suffix == 1) "" else " $suffix"
            suffix++
        } while (materials.values.any { it.name.equals(name, ignoreCase = true) })
        val copy = source.copy(id = java.util.UUID.randomUUID().toString(), name = name, textures = source.textures.toMap())
        materials[copy.id] = copy
        copy
    }

    /** Refuses deletion while any object slot references the material. */
    fun removeMaterial(id: String): Boolean = synchronized(lock) {
        if (objects.values.any { id in it.materialSlots }) return@synchronized false
        materials.remove(id) != null
    }

    fun addMaterialSlot(objectId: String, materialId: String): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        if (item.locked || item.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER) ||
            item.materialSlots.size >= 128 || materialId !in materials) return@synchronized false
        objects[objectId] = item.copy(
            materialSlots = item.materialSlots + materialId,
            activeMaterialSlotIndex = item.materialSlots.size
        )
        true
    }

    fun assignMaterialToSlot(objectId: String, slotIndex: Int, materialId: String): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        if (item.locked || item.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER) ||
            materialId !in materials || slotIndex !in item.materialSlots.indices) return@synchronized false
        objects[objectId] = item.copy(materialSlots = item.materialSlots.toMutableList().also { it[slotIndex] = materialId })
        true
    }

    fun setActiveMaterialSlot(objectId: String, slotIndex: Int): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        if (item.locked || item.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER) ||
            slotIndex !in item.materialSlots.indices) return@synchronized false
        objects[objectId] = item.copy(activeMaterialSlotIndex = slotIndex)
        true
    }

    fun moveMaterialSlot(objectId: String, fromIndex: Int, toIndex: Int): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        if (item.locked || item.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER) ||
            fromIndex !in item.materialSlots.indices || toIndex !in item.materialSlots.indices) return@synchronized false
        if (fromIndex == toIndex) return@synchronized true
        val slots = item.materialSlots.toMutableList()
        val moved = slots.removeAt(fromIndex)
        slots.add(toIndex, moved)
        fun remap(index: Int): Int = when {
            index == fromIndex -> toIndex
            fromIndex < toIndex && index in (fromIndex + 1)..toIndex -> index - 1
            fromIndex > toIndex && index in toIndex until fromIndex -> index + 1
            else -> index
        }
        val assignments = item.faceMaterialAssignments.mapValues { (_, slot) -> remap(slot) }
        objects[objectId] = item.copy(
            materialSlots = slots,
            activeMaterialSlotIndex = remap(item.activeMaterialSlotIndex),
            faceMaterialAssignments = assignments
        )
        true
    }

    fun removeMaterialSlot(objectId: String, slotIndex: Int): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        if (item.locked || item.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER) ||
            slotIndex !in item.materialSlots.indices) return@synchronized false
        val slots = item.materialSlots.toMutableList().also { it.removeAt(slotIndex) }
        val assignments = item.faceMaterialAssignments.mapNotNull { (face, slot) ->
            when {
                slot == slotIndex -> null
                slot > slotIndex -> face to (slot - 1)
                else -> face to slot
            }
        }.toMap()
        val active = when {
            slots.isEmpty() -> 0
            item.activeMaterialSlotIndex > slotIndex -> item.activeMaterialSlotIndex - 1
            item.activeMaterialSlotIndex == slotIndex -> slotIndex.coerceAtMost(slots.lastIndex)
            else -> item.activeMaterialSlotIndex
        }
        objects[objectId] = item.copy(materialSlots = slots, activeMaterialSlotIndex = active, faceMaterialAssignments = assignments)
        true
    }

    fun assignMaterialToFaces(objectId: String, faceIndices: Set<Int>, slotIndex: Int): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        val topology = item.meshTopology ?: return@synchronized false
        if (item.locked || item.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER) ||
            slotIndex !in item.materialSlots.indices || faceIndices.isEmpty() ||
            faceIndices.any { it !in topology.faces.indices }) return@synchronized false
        objects[objectId] = item.copy(faceMaterialAssignments = item.faceMaterialAssignments + faceIndices.associateWith { slotIndex })
        true
    }

    fun clearFaceMaterialAssignments(objectId: String, faceIndices: Set<Int>? = null): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        if (item.locked || item.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER)) return@synchronized false
        val assignments = if (faceIndices == null) emptyMap() else item.faceMaterialAssignments - faceIndices
        if (assignments == item.faceMaterialAssignments) return@synchronized true
        objects[objectId] = item.copy(faceMaterialAssignments = assignments)
        true
    }

    /** Applies the active slot's base color to this object for immediate viewport feedback. */
    fun applyActiveMaterialToObject(objectId: String): Boolean = synchronized(lock) {
        val item = objects[objectId] ?: return@synchronized false
        val materialId = item.materialSlots.getOrNull(item.activeMaterialSlotIndex)
            ?: return@synchronized false
        val material = materials[materialId] ?: return@synchronized false
        objects[objectId] = item.copy(materialColor = material.baseColor)
        true
    }

    /** Refreshes viewport base colors for every object actively using an edited material. */
    fun refreshMaterialColorForMaterial(materialId: String): Int = synchronized(lock) {
        val material = materials[materialId] ?: return@synchronized 0
        var changed = 0
        objects.replaceAll { _, item ->
            if (item.materialSlots.getOrNull(item.activeMaterialSlotIndex) == materialId &&
                item.materialColor != material.baseColor
            ) {
                changed++
                item.copy(materialColor = material.baseColor)
            } else item
        }
        changed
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

    /** Attach generated primitive topology once so Face Mode assignments have stable polygon indices. */
    fun setMeshTopologyIfAbsent(id: String, topology: MeshTopology): Boolean = synchronized(lock) {
        val current = objects[id] ?: return@synchronized false
        if (current.locked || current.type !in setOf(SceneObjectType.SHAPE, SceneObjectType.OBJECT, SceneObjectType.CHARACTER) ||
            current.meshTopology != null || !topology.isValid()
        ) return@synchronized false
        objects[id] = current.copy(meshTopology = topology)
        true
    }

    /** Replace an object's editable triangle-list geometry after validating the complete payload. */
    fun updateMeshPositions(id: String, positions: List<Float>): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked || !isValidMeshPositions(positions)) return@synchronized false
        objects[id] = current.copy(
            meshPositions = positions.toList(),
            meshTopology = null,
            faceMaterialAssignments = emptyMap()
        )
        true
    }

    /** Atomically replace triangle geometry and its matching editable polygon topology. */
    fun updateMeshGeometry(id: String, positions: List<Float>, topology: MeshTopology, smoothSurface: Boolean = false): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked || !isValidMeshPositions(positions) || !topology.isValid()) return@synchronized false
        // Face indices belong to one exact topology snapshot. Clear assignments when
        // topology changes so a material can never silently move to a different polygon.
        val assignments = if (current.meshTopology == topology) current.faceMaterialAssignments else emptyMap()
        objects[id] = current.copy(
            meshPositions = positions.toList(),
            meshTopology = topology,
            smoothSurface = smoothSurface,
            faceMaterialAssignments = assignments
        )
        true
    }

    fun updateTransform(id: String, transform: Transform3D): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked || !isValidTransform(transform)) return@synchronized false
        objects[id] = current.copy(transform = transform)
        true
    }

    /**
     * Applies an animation preview frame as one scene transaction.
     * Missing/locked objects and invalid transforms are ignored; the shadow
     * revision advances once only when at least one live transform changes.
     */
    fun updateTransforms(transforms: Map<String, Transform3D>): Int = synchronized(lock) {
        if (transforms.isEmpty()) return@synchronized 0
        var changed = 0
        transforms.forEach { (id, transform) ->
            val current = objects[id] ?: return@forEach
            if (current.locked || !isValidTransform(transform) || current.transform == transform) return@forEach
            objects[id] = current.copy(transform = transform)
            changed++
        }
        if (changed > 0) shadowRevisionValue++
        changed
    }

    fun toggleLock(id: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        objects[id] = current.copy(locked = !current.locked)
        if (objects[id]!!.locked && selectedObjectId == id) selectedObjectId = null
        true
    }

    fun toggleVisibility(id: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        objects[id] = current.copy(visible = !current.visible)
        if (!objects[id]!!.visible && selectedObjectId == id) selectedObjectId = null
        true
    }

    fun renameObject(id: String, name: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        val clean = name.trim()
        if (clean.isEmpty()) return@synchronized false
        objects[id] = current.copy(name = clean)
        true
    }

    /**
     * Deep-copies the selected object and every descendant.
     * New IDs are generated for the entire copied subtree; internal parent links
     * are remapped to the copied IDs. The copied root keeps the original root's
     * external parent, while the original subtree remains untouched.
     */
    fun duplicateObject(id: String): SceneObject? = synchronized(lock) {
        shadowRevisionValue++
        val root = objects[id] ?: return@synchronized null
        if (root.id == CameraPerspectiveState.DEFAULT_CAMERA_ID) return@synchronized null

        val subtreeIds = mutableListOf<String>()
        val pending = ArrayDeque<String>()
        pending.addLast(id)
        while (pending.isNotEmpty()) {
            val currentId = pending.removeFirst()
            if (currentId in subtreeIds) continue
            val current = objects[currentId] ?: return@synchronized null
            subtreeIds.add(currentId)
            objects.values
                .asSequence()
                .filter { it.parentId == currentId }
                .forEach { pending.addLast(it.id) }
        }

        // Allocate every replacement ID before copying so all internal references
        // can be remapped consistently, including multiple hierarchy levels.
        val idMap = subtreeIds.associateWith { java.util.UUID.randomUUID().toString() }
        val copies = subtreeIds.map { originalId ->
            val original = objects[originalId] ?: return@synchronized null
            val copiedParentId = if (originalId == id) {
                root.parentId
            } else {
                original.parentId?.let { idMap[it] } ?: return@synchronized null
            }
            original.copy(
                id = idMap.getValue(originalId),
                name = if (originalId == id) "${root.name} Copy" else original.name,
                parentId = copiedParentId,
                projectId = projectIdentity.id
            )
        }

        // All validation is complete before mutating the registry.
        if (copies.any { objects.containsKey(it.id) || it.projectId != projectIdentity.id }) {
            return@synchronized null
        }
        copies.forEach { objects[it.id] = it }
        val duplicateRoot = copies.first()
        selectedObjectId = duplicateRoot.id
        duplicateRoot
    }

    fun canSetParent(id: String, parentId: String?): Boolean = synchronized(lock) {
        canSetParentLocked(id, parentId)
    }

    /**
     * Returns the composed world matrix (parent * local) for an object.
     * A fresh array is returned so callers cannot mutate scene state.
     */
    fun worldMatrix(id: String): FloatArray? = synchronized(lock) {
        composeWorldMatrixLocked(id, mutableSetOf())?.copyOf()
    }

    /** Best-fit world-space TRS for UI/gizmo placement; rendering always uses the exact composed matrix. */
    fun worldTransform(id: String): Transform3D? = synchronized(lock) {
        val matrix = composeWorldMatrixLocked(id, mutableSetOf()) ?: return@synchronized null
        decomposeTrs(matrix, rejectShear = false)
    }

    /** Apply world-axis rotation/scale while preserving the selected object's world position. */
    fun updateWorldRotation(id: String, rotation: Vector3): Boolean =
        updateWorldTrs(id) { it.copy(rotation = rotation) }

    fun updateWorldScale(id: String, scale: Vector3): Boolean =
        updateWorldTrs(id) { it.copy(scale = scale) }

    private fun updateWorldTrs(id: String, update: (Transform3D) -> Transform3D): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked) return@synchronized false
        val currentWorldMatrix = composeWorldMatrixLocked(id, mutableSetOf()) ?: return@synchronized false
        val currentWorld = decomposeTrs(currentWorldMatrix) ?: return@synchronized false
        val desiredWorld = update(currentWorld)
        if (!isValidTransform(desiredWorld)) return@synchronized false
        val desiredWorldMatrix = transformMatrix(desiredWorld)
        val parentId = current.parentId
        val parentWorld = if (parentId == null) {
            FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        } else {
            composeWorldMatrixLocked(parentId, mutableSetOf()) ?: return@synchronized false
        }
        val inverseParent = FloatArray(16)
        if (!Matrix.invertM(inverseParent, 0, parentWorld, 0)) return@synchronized false
        val localMatrix = FloatArray(16)
        Matrix.multiplyMM(localMatrix, 0, inverseParent, 0, desiredWorldMatrix, 0)
        val localTransform = decomposeTrs(localMatrix) ?: return@synchronized false
        if (!isValidTransform(localTransform)) return@synchronized false
        objects[id] = current.copy(transform = localTransform)
        true
    }

    private fun transformMatrix(transform: Transform3D): FloatArray {
        val matrix = FloatArray(16)
        Matrix.setIdentityM(matrix, 0)
        Matrix.translateM(matrix, 0, transform.position.x, transform.position.y, transform.position.z)
        Matrix.rotateM(matrix, 0, transform.rotation.x, 1f, 0f, 0f)
        Matrix.rotateM(matrix, 0, transform.rotation.y, 0f, 1f, 0f)
        Matrix.rotateM(matrix, 0, transform.rotation.z, 0f, 0f, 1f)
        Matrix.scaleM(matrix, 0, transform.scale.x, transform.scale.y, transform.scale.z)
        return matrix
    }

    /** Apply a world-space position while keeping the object's local rotation and scale. */
    fun updateWorldPosition(id: String, worldPosition: Vector3): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked || !isFiniteVector(worldPosition)) return@synchronized false
        val parentId = current.parentId
        if (parentId == null) {
            objects[id] = current.copy(transform = current.transform.copy(position = worldPosition))
            return@synchronized true
        }
        val parentWorld = composeWorldMatrixLocked(parentId, mutableSetOf()) ?: return@synchronized false
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, parentWorld, 0)) return@synchronized false
        val local = FloatArray(4)
        Matrix.multiplyMV(local, 0, inverse, 0, floatArrayOf(worldPosition.x, worldPosition.y, worldPosition.z, 1f), 0)
        if (kotlin.math.abs(local[3]) < 0.000001f) return@synchronized false
        val position = Vector3(local[0] / local[3], local[1] / local[3], local[2] / local[3])
        if (!isFiniteVector(position)) return@synchronized false
        objects[id] = current.copy(transform = current.transform.copy(position = position))
        true
    }

    fun setParent(id: String, parentId: String?): Boolean = synchronized(lock) {
        shadowRevisionValue++
        if (!canSetParentLocked(id, parentId)) return@synchronized false
        val current = objects[id] ?: return@synchronized false
        if (current.parentId == parentId) return@synchronized true

        // Keep the existing world matrix unchanged when changing hierarchy.
        val oldWorld = composeWorldMatrixLocked(id, mutableSetOf()) ?: return@synchronized false
        val parentWorld = if (parentId == null) {
            FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        } else {
            composeWorldMatrixLocked(parentId, mutableSetOf()) ?: return@synchronized false
        }
        val inverseParent = FloatArray(16)
        if (!Matrix.invertM(inverseParent, 0, parentWorld, 0)) return@synchronized false
        val newLocalMatrix = FloatArray(16)
        Matrix.multiplyMM(newLocalMatrix, 0, inverseParent, 0, oldWorld, 0)
        // TRS cannot represent shear. Fail closed rather than silently changing the world pose.
        val newLocalTransform = decomposeTrs(newLocalMatrix) ?: return@synchronized false
        if (!isValidTransform(newLocalTransform)) return@synchronized false
        objects[id] = current.copy(parentId = parentId, transform = newLocalTransform)
        true
    }

    private fun composeWorldMatrixLocked(id: String, visiting: MutableSet<String>): FloatArray? {
        if (!visiting.add(id)) return null
        val item = objects[id] ?: return null
        val local = FloatArray(16)
        Matrix.setIdentityM(local, 0)
        val t = item.transform
        Matrix.translateM(local, 0, t.position.x, t.position.y, t.position.z)
        Matrix.rotateM(local, 0, t.rotation.x, 1f, 0f, 0f)
        Matrix.rotateM(local, 0, t.rotation.y, 0f, 1f, 0f)
        Matrix.rotateM(local, 0, t.rotation.z, 0f, 0f, 1f)
        Matrix.scaleM(local, 0, t.scale.x, t.scale.y, t.scale.z)
        if (local.any { !it.isFinite() }) return null
        val parentId = item.parentId ?: return local
        val parent = composeWorldMatrixLocked(parentId, visiting) ?: return null
        val world = FloatArray(16)
        Matrix.multiplyMM(world, 0, parent, 0, local, 0)
        if (world.any { !it.isFinite() }) return null
        return world
    }

    /** Decomposes a column-major affine matrix; rejects shear and singular scale. */
    private fun decomposeTrs(matrix: FloatArray, rejectShear: Boolean = true): Transform3D? {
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
        val r02 = matrix[8] / sz
        val r12 = matrix[9] / sz
        val r22 = matrix[10] / sz
        val r02Clamped = r02.coerceIn(-1f, 1f)
        val ry = kotlin.math.asin(r02Clamped)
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

    private fun canSetParentLocked(id: String, parentId: String?): Boolean {
        if (!objects.containsKey(id)) return false
        if (parentId == id || (parentId != null && !objects.containsKey(parentId))) return false
        var ancestor = parentId
        val visitedAncestors = mutableSetOf<String>()
        while (ancestor != null) {
            if (ancestor == id || !visitedAncestors.add(ancestor)) return false
            ancestor = objects[ancestor]?.parentId
        }
        val current = objects[id] ?: return false
        if (current.parentId == parentId) return true
        val oldWorld = composeWorldMatrixLocked(id, mutableSetOf()) ?: return false
        val parentWorld = if (parentId == null) {
            FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        } else {
            composeWorldMatrixLocked(parentId, mutableSetOf()) ?: return false
        }
        val inverseParent = FloatArray(16)
        if (!Matrix.invertM(inverseParent, 0, parentWorld, 0)) return false
        val localMatrix = FloatArray(16)
        Matrix.multiplyMM(localMatrix, 0, inverseParent, 0, oldWorld, 0)
        // Reject a drop before it is highlighted as valid if exact TRS preservation is impossible.
        val localTransform = decomposeTrs(localMatrix) ?: return false
        return isValidTransform(localTransform)
    }

    fun removeSubtree(id: String): Boolean = synchronized(lock) {
        shadowRevisionValue++
        removeSubtreeLocked(id)
    }

    private fun removeSubtreeLocked(id: String): Boolean {
        if (!objects.containsKey(id)) return false
        val toRemove = mutableSetOf<String>()
        val pending = mutableListOf(id)
        while (pending.isNotEmpty()) {
            val current = pending.removeAt(pending.lastIndex)
            if (toRemove.add(current)) {
                objects.values.filter { it.parentId == current }.forEach { pending.add(it.id) }
            }
        }
        // Never allow deleting the permanent Default Camera, including through
        // deletion of an ancestor that currently owns it in the SCList hierarchy.
        if (CameraPerspectiveState.DEFAULT_CAMERA_ID in toRemove) return false
        toRemove.forEach { objects.remove(it) }
        if (selectedObjectId in toRemove) selectedObjectId = null
        if (activeCameraId in toRemove) activeCameraId = CameraPerspectiveState.DEFAULT_CAMERA_ID.takeIf { it in objects }
        return true
    }

    private fun isValidMeshTopology(topology: MeshTopology?): Boolean =
        topology == null || topology.isValid()

    private fun isValidMeshPositions(positions: List<Float>?): Boolean =
        positions == null || (
            positions.size >= 9 &&
                positions.size % 9 == 0 &&
                positions.size <= 900000 &&
                positions.all { it.isFinite() }
        )

    private fun isValidTransform(transform: Transform3D): Boolean =
        isFiniteVector(transform.position) &&
            isFiniteVector(transform.rotation) &&
            isFiniteVector(transform.scale) &&
            kotlin.math.abs(transform.scale.x) >= 0.001f &&
            kotlin.math.abs(transform.scale.y) >= 0.001f &&
            kotlin.math.abs(transform.scale.z) >= 0.001f

    private fun isFiniteVector(value: Vector3): Boolean =
        value.x.isFinite() && value.y.isFinite() && value.z.isFinite()

    /**
     * Replaces the complete scene only after validating the incoming project and
     * every object reference. A failed validation leaves the current scene intact.
     */
    fun replaceScene(identity: ProjectIdentity, restoredObjects: List<SceneObject>, restoredActiveCameraId: String? = null, restoredMaterials: List<PbrMaterial> = emptyList()): Boolean =
        synchronized(lock) {
            shadowRevisionValue++
            if (identity.id.isBlank() || identity.name.isBlank()) return@synchronized false
            if (restoredObjects.map { it.id }.distinct().size != restoredObjects.size) return@synchronized false
            if (restoredMaterials.size > 1024 ||
                restoredMaterials.any { !it.isValid() } ||
                restoredMaterials.map { it.id }.distinct().size != restoredMaterials.size ||
                restoredMaterials.map { it.name.trim().lowercase() }.distinct().size != restoredMaterials.size
            ) return@synchronized false
            val materialIds = restoredMaterials.map { it.id }.toSet()
            val incoming = restoredObjects.associateBy { it.id }
            if (incoming.size != restoredObjects.size) return@synchronized false

            for (item in restoredObjects) {
                if (item.id.isBlank() || item.name.isBlank() ||
                    item.projectId != identity.id ||
                    !isValidTransform(item.transform) ||
                    !isValidMeshPositions(item.meshPositions) ||
                    !isValidMeshTopology(item.meshTopology) ||
                    item.materialSlots.size > 128 ||
                    item.faceMaterialAssignments.isNotEmpty() && item.meshTopology == null ||
                    item.materialSlots.any { it !in materialIds } ||
                    (item.materialSlots.isEmpty() && (item.activeMaterialSlotIndex != 0 || item.faceMaterialAssignments.isNotEmpty())) ||
                    (item.materialSlots.isNotEmpty() && item.activeMaterialSlotIndex !in item.materialSlots.indices) ||
                    item.faceMaterialAssignments.any { (face, slot) ->
                        face < 0 || slot !in item.materialSlots.indices ||
                            (item.meshTopology != null && face !in item.meshTopology.faces.indices)
                    } ||
                    (item.type == SceneObjectType.CAMERA && item.cameraPerspective?.isValid() != true) ||
                    (item.type != SceneObjectType.CAMERA && item.cameraPerspective != null) ||
                    item.parentId == item.id ||
                    (item.parentId != null && !incoming.containsKey(item.parentId))
                ) return@synchronized false
            }

            // Reject cycles and malformed ancestry before committing the replacement.
            for (item in restoredObjects) {
                val visited = mutableSetOf<String>()
                var parentId = item.parentId
                while (parentId != null) {
                    if (!visited.add(parentId)) return@synchronized false
                    parentId = incoming[parentId]?.parentId ?: break
                }
            }

            objects.clear()
            restoredObjects.forEach { objects[it.id] = it }
            materials.clear()
            restoredMaterials.forEach { materials[it.id] = it.copy(textures = it.textures.toMap()) }
            projectIdentity = identity.copy(name = identity.name.trim())
            selectedObjectId = null
            activeCameraId = restoredActiveCameraId?.takeIf { incoming[it]?.type == SceneObjectType.CAMERA }
                ?: CameraPerspectiveState.DEFAULT_CAMERA_ID.takeIf { incoming[it]?.type == SceneObjectType.CAMERA }
            true
        }

    fun clearSelection() = synchronized(lock) {
        selectedObjectId = null
    }
}
