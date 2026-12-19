package com.crafts3d.ph.scene

import android.opengl.Matrix

/**
 * Thread-safe scene registry and selection owner.
 * Rendering and input layers can observe snapshots without owning scene state.
 */
class SceneManager {
    private val lock = Any()
    private val objects = LinkedHashMap<String, SceneObject>()
    private var selectedObjectId: String? = null
    private var activeCameraId: String? = null
    private var projectIdentity = ProjectIdentity()
    private var shadowRevisionValue = 0L

    private data class SceneHistorySnapshot(
        val projectIdentity: ProjectIdentity,
        val objects: List<SceneObject>,
        val selectedObjectId: String?,
        val activeCameraId: String?,
        val externalState: Any?,
        val lights: List<SceneLight>,
        val selectedLightId: String?
    )

    private val undoHistory = java.util.ArrayDeque<SceneHistorySnapshot>()
    private val redoHistory = java.util.ArrayDeque<SceneHistorySnapshot>()
    private var historyTransactionStart: SceneHistorySnapshot? = null
    private var captureExternalHistoryState: (() -> Any?)? = null
    private var restoreExternalHistoryState: ((Any?) -> Unit)? = null
    private var historyLightManager: LightManager? = null
    private val maxHistoryEntries = 20

    /** Attach the scene's canonical light registry so Light edits share this history. */
    fun setLightHistoryManager(manager: LightManager) = synchronized(lock) {
        historyLightManager = manager
        manager.attachHistory(this)
    }

    /** Register editor-owned selection state that must travel with Scene history. */
    fun setHistoryStateHooks(capture: () -> Any?, restore: (Any?) -> Unit) = synchronized(lock) {
        captureExternalHistoryState = capture
        restoreExternalHistoryState = restore
    }

    private fun copyForHistory(item: SceneObject): SceneObject = item.copy(
        meshPositions = item.meshPositions?.toList(),
        meshTopology = item.meshTopology?.let { topology ->
            topology.copy(
                vertices = topology.vertices.toList(),
                edges = topology.edges.toList(),
                faces = topology.faces.map { it.copy(vertices = it.vertices.toList()) },
                cutEdges = topology.cutEdges.toList(),
                subdivisionEdges = topology.subdivisionEdges.toList()
            )
        }
    )

    private fun historySnapshotLocked() = SceneHistorySnapshot(
        projectIdentity = projectIdentity.copy(),
        objects = objects.values.map(::copyForHistory),
        selectedObjectId = selectedObjectId,
        activeCameraId = activeCameraId,
        externalState = captureExternalHistoryState?.invoke(),
        lights = historyLightManager?.allLights().orEmpty(),
        selectedLightId = historyLightManager?.selectedLightId()
    )

    private fun hasSameSceneState(first: SceneHistorySnapshot, second: SceneHistorySnapshot): Boolean =
        first.projectIdentity == second.projectIdentity &&
            first.objects == second.objects &&
            first.selectedObjectId == second.selectedObjectId &&
            first.activeCameraId == second.activeCameraId &&
            first.lights == second.lights &&
            first.selectedLightId == second.selectedLightId

    private fun finishHistoryTransactionLocked() {
        val before = historyTransactionStart ?: return
        historyTransactionStart = null
        val after = historySnapshotLocked()
        if (hasSameSceneState(before, after)) return
        undoHistory.addLast(before)
        while (undoHistory.size > maxHistoryEntries) undoHistory.removeFirst()
        redoHistory.clear()
    }

    /** Group a completed user operation into one Scene Undo/Redo step. */
    fun <T> performHistoryAction(action: () -> T): T = synchronized(lock) {
        val ownsTransaction = historyTransactionStart == null
        if (ownsTransaction) historyTransactionStart = historySnapshotLocked()
        try {
            action()
        } finally {
            if (ownsTransaction) finishHistoryTransactionLocked()
        }
    }

    /** Begin one multi-frame edit, such as a Gizmo drag. */
    fun beginHistoryTransaction() = synchronized(lock) {
        if (historyTransactionStart == null) historyTransactionStart = historySnapshotLocked()
    }

    /** Finish one multi-frame edit and store it as a single history entry. */
    fun endHistoryTransaction() = synchronized(lock) {
        finishHistoryTransactionLocked()
    }

    fun canUndo(): Boolean = synchronized(lock) { undoHistory.isNotEmpty() }
    fun canRedo(): Boolean = synchronized(lock) { redoHistory.isNotEmpty() }

    fun undo(): Boolean = synchronized(lock) {
        finishHistoryTransactionLocked()
        val previous = undoHistory.pollLast() ?: return@synchronized false
        redoHistory.addLast(historySnapshotLocked())
        restoreHistorySnapshotLocked(previous)
        true
    }

    fun redo(): Boolean = synchronized(lock) {
        finishHistoryTransactionLocked()
        val next = redoHistory.pollLast() ?: return@synchronized false
        undoHistory.addLast(historySnapshotLocked())
        restoreHistorySnapshotLocked(next)
        true
    }

    private fun restoreHistorySnapshotLocked(snapshot: SceneHistorySnapshot) {
        objects.clear()
        snapshot.objects.forEach { item -> objects[item.id] = copyForHistory(item) }
        projectIdentity = snapshot.projectIdentity.copy()
        selectedObjectId = snapshot.selectedObjectId?.takeIf { it in objects }
        activeCameraId = snapshot.activeCameraId?.takeIf { objects[it]?.type == SceneObjectType.CAMERA }
        restoreExternalHistoryState?.invoke(snapshot.externalState)
        historyLightManager?.restoreLights(snapshot.lights, snapshot.selectedLightId)
        shadowRevisionValue++
    }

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
            sceneObject.skeletonBones.size > 65536 ||
            (sceneObject.skeletonBones.isNotEmpty() && sceneObject.type != SceneObjectType.GROUP) ||
            sceneObject.skeletonBones.any { !it.isValid() } ||
            sceneObject.skeletonBones.map { it.nodeIndex }.distinct().size != sceneObject.skeletonBones.size ||
            (sceneObject.skeletonNormalizationMatrix != null &&
                (sceneObject.skeletonNormalizationMatrix.size != 16 || sceneObject.skeletonNormalizationMatrix.any { !it.isFinite() })) ||
            (sceneObject.skinningData != null && (sceneObject.meshPositions == null || !sceneObject.skinningData.isValid(sceneObject.meshPositions.size / 3))) ||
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

    /** Replace an object's editable triangle-list geometry after validating the complete payload. */
    fun updateMeshPositions(id: String, positions: List<Float>): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked || !isValidMeshPositions(positions)) return@synchronized false
        objects[id] = current.copy(meshPositions = positions.toList(), meshTopology = null)
        true
    }

    /** Atomically replace a character's joint pose matrices without changing its bind mesh or weights. */
    fun updateSkinningData(id: String, data: SkinningData): Boolean = synchronized(lock) {
        val current = objects[id] ?: return@synchronized false
        val positions = current.meshPositions ?: return@synchronized false
        if (current.locked || !data.isValid(positions.size / 3)) return@synchronized false
        shadowRevisionValue++
        objects[id] = current.copy(skinningData = data)
        true
    }

    /** Attach the complete imported node hierarchy to its character group. */
    fun setSkeletonBones(rigOwnerId: String, bones: List<SkeletonBoneState>, normalizationMatrix: List<Float>? = null): Boolean = synchronized(lock) {
        val owner = objects[rigOwnerId] ?: return@synchronized false
        if (owner.type != SceneObjectType.GROUP || owner.locked || bones.size > 65536 ||
            (normalizationMatrix != null && (normalizationMatrix.size != 16 || normalizationMatrix.any { !it.isFinite() })) ||
            bones.any { !it.isValid() } || bones.map { it.nodeIndex }.distinct().size != bones.size
        ) return@synchronized false
        val byNode = bones.associateBy { it.nodeIndex }
        if (bones.any { it.parentNodeIndex != null && it.parentNodeIndex !in byNode }) return@synchronized false
        for (bone in bones) {
            val visited = mutableSetOf<Int>()
            var parent = bone.parentNodeIndex
            while (parent != null) {
                if (!visited.add(parent)) return@synchronized false
                parent = byNode[parent]?.parentNodeIndex
            }
        }
        objects[rigOwnerId] = owner.copy(skeletonBones = bones.toList(), skeletonNormalizationMatrix = normalizationMatrix?.toList())
        shadowRevisionValue++
        true
    }

    /** Change one imported bone's local pose matrix; locked bones reject edits. */
    fun updateBonePose(rigOwnerId: String, nodeIndex: Int, poseLocalMatrix: List<Float>): Boolean = synchronized(lock) {
        val owner = objects[rigOwnerId] ?: return@synchronized false
        if (owner.locked || poseLocalMatrix.size != 16 || poseLocalMatrix.any { !it.isFinite() }) return@synchronized false
        val index = owner.skeletonBones.indexOfFirst { it.nodeIndex == nodeIndex }
        if (index < 0 || owner.skeletonBones[index].locked) return@synchronized false
        val bone = owner.skeletonBones[index]
        fun basisLength(matrix: List<Float>, offset: Int): Float =
            kotlin.math.sqrt(matrix[offset] * matrix[offset] +
                matrix[offset + 1] * matrix[offset + 1] +
                matrix[offset + 2] * matrix[offset + 2])
        for (offset in listOf(0, 4, 8)) {
            val bindLength = basisLength(bone.bindLocalMatrix, offset)
            val poseLength = basisLength(poseLocalMatrix, offset)
            if (!bindLength.isFinite() || !poseLength.isFinite() ||
                kotlin.math.abs(bindLength - poseLength) > maxOf(0.0001f, bindLength * 0.001f)
            ) return@synchronized false
        }
        val updated = owner.skeletonBones.toMutableList()
        updated[index] = updated[index].copy(poseLocalMatrix = poseLocalMatrix.toList())
        objects[rigOwnerId] = owner.copy(skeletonBones = updated)
        shadowRevisionValue++
        true
    }

    /** Bone locks are independent of the mesh object's lock and are preserved in project history. */
    fun toggleBoneLock(rigOwnerId: String, nodeIndex: Int): Boolean = synchronized(lock) {
        val owner = objects[rigOwnerId] ?: return@synchronized false
        val index = owner.skeletonBones.indexOfFirst { it.nodeIndex == nodeIndex }
        if (index < 0) return@synchronized false
        val updated = owner.skeletonBones.toMutableList()
        updated[index] = updated[index].copy(locked = !updated[index].locked)
        objects[rigOwnerId] = owner.copy(skeletonBones = updated)
        shadowRevisionValue++
        true
    }

    /**
     * Create an editable manual bone under an existing rig node.
     * Manual bones are hierarchy helpers (jointIndex=null) and never invent skin weights.
     */
    fun addManualBone(
        rigOwnerId: String,
        name: String,
        parentNodeIndex: Int?,
        localPosition: Vector3 = Vector3(0f, 0.25f, 0f)
    ): Int? = synchronized(lock) {
        val owner = objects[rigOwnerId] ?: return@synchronized null
        if (owner.type != SceneObjectType.GROUP || owner.locked ||
            owner.skeletonBones.size >= 65536 || name.isBlank() ||
            !localPosition.x.isFinite() || !localPosition.y.isFinite() || !localPosition.z.isFinite()
        ) return@synchronized null
        if (parentNodeIndex != null &&
            (owner.skeletonBones.none { it.nodeIndex == parentNodeIndex } ||
                owner.skeletonBones.first { it.nodeIndex == parentNodeIndex }.locked)
        ) return@synchronized null
        val nextIndex = (owner.skeletonBones.maxOfOrNull { it.nodeIndex } ?: -1) + 1
        if (nextIndex < 0) return@synchronized null
        val matrix = List(16) { index ->
            when (index) {
                0, 5, 10, 15 -> 1f
                12 -> localPosition.x
                13 -> localPosition.y
                14 -> localPosition.z
                else -> 0f
            }
        }
        val bone = SkeletonBoneState(
            name = name.trim(),
            nodeIndex = nextIndex,
            parentNodeIndex = parentNodeIndex,
            jointIndex = null,
            bindLocalMatrix = matrix,
            poseLocalMatrix = matrix
        )
        if (!bone.isValid()) return@synchronized null
        objects[rigOwnerId] = owner.copy(skeletonBones = owner.skeletonBones + bone)
        shadowRevisionValue++
        nextIndex
    }

    /**
     * Reparent a manual or imported bone while preserving its current world-space pose.
     * Rejects self-parenting, missing parents, locked child bones, and hierarchy cycles.
     */
    fun setBoneParent(rigOwnerId: String, nodeIndex: Int, newParentNodeIndex: Int?): Boolean = synchronized(lock) {
        val owner = objects[rigOwnerId] ?: return@synchronized false
        if (owner.type != SceneObjectType.GROUP || owner.locked) return@synchronized false
        val bones = owner.skeletonBones
        val byNode = bones.associateBy { it.nodeIndex }
        val child = byNode[nodeIndex] ?: return@synchronized false
        if (child.locked || newParentNodeIndex == nodeIndex ||
            (newParentNodeIndex != null && newParentNodeIndex !in byNode)
        ) return@synchronized false
        var cursor = newParentNodeIndex
        val visited = mutableSetOf<Int>()
        while (cursor != null) {
            if (cursor == nodeIndex || !visited.add(cursor)) return@synchronized false
            cursor = byNode[cursor]?.parentNodeIndex
        }

        fun worldMatrix(index: Int, visiting: MutableSet<Int>, bindPose: Boolean): FloatArray? {
            if (!visiting.add(index)) return null
            val bone = byNode[index] ?: return null
            val source = if (bindPose) bone.bindLocalMatrix else bone.poseLocalMatrix
            val local = FloatArray(16) { source[it] }
            val parent = bone.parentNodeIndex ?: return local
            val parentWorld = worldMatrix(parent, visiting, bindPose) ?: return null
            return FloatArray(16).also { Matrix.multiplyMM(it, 0, parentWorld, 0, local, 0) }
        }
        fun reparentLocal(world: FloatArray, bindPose: Boolean): FloatArray? {
            if (newParentNodeIndex == null) return world
            val parentWorld = worldMatrix(newParentNodeIndex, mutableSetOf(), bindPose) ?: return null
            val inverseParent = FloatArray(16)
            if (!Matrix.invertM(inverseParent, 0, parentWorld, 0)) return null
            return FloatArray(16).also { Matrix.multiplyMM(it, 0, inverseParent, 0, world, 0) }
        }
        val childPoseWorld = worldMatrix(nodeIndex, mutableSetOf(), false) ?: return@synchronized false
        val childBindWorld = worldMatrix(nodeIndex, mutableSetOf(), true) ?: return@synchronized false
        val newPoseLocal = reparentLocal(childPoseWorld, false) ?: return@synchronized false
        val newBindLocal = reparentLocal(childBindWorld, true) ?: return@synchronized false
        val updated = bones.toMutableList()
        val index = updated.indexOfFirst { it.nodeIndex == nodeIndex }
        updated[index] = child.copy(
            parentNodeIndex = newParentNodeIndex,
            bindLocalMatrix = newBindLocal.toList(),
            poseLocalMatrix = newPoseLocal.toList()
        )
        // Validate the complete replacement before committing.
        val candidateByNode = updated.associateBy { it.nodeIndex }
        for (bone in updated) {
            val chain = mutableSetOf<Int>()
            var parent = bone.parentNodeIndex
            while (parent != null) {
                if (!chain.add(parent)) return@synchronized false
                parent = candidateByNode[parent]?.parentNodeIndex
            }
        }
        objects[rigOwnerId] = owner.copy(skeletonBones = updated)
        shadowRevisionValue++
        true
    }

    /** Atomically replace triangle geometry and its matching editable polygon topology. */
    fun updateMeshGeometry(id: String, positions: List<Float>, topology: MeshTopology, smoothSurface: Boolean = false): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked || !isValidMeshPositions(positions) || !topology.isValid()) return@synchronized false
        objects[id] = current.copy(meshPositions = positions.toList(), meshTopology = topology, smoothSurface = smoothSurface)
        true
    }

    fun updateTransform(id: String, transform: Transform3D): Boolean = synchronized(lock) {
        shadowRevisionValue++
        val current = objects[id] ?: return@synchronized false
        if (current.locked || !isValidTransform(transform)) return@synchronized false
        objects[id] = current.copy(transform = transform)
        true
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
    fun replaceScene(identity: ProjectIdentity, restoredObjects: List<SceneObject>, restoredActiveCameraId: String? = null): Boolean =
        synchronized(lock) {
            shadowRevisionValue++
            if (identity.id.isBlank() || identity.name.isBlank()) return@synchronized false
            if (restoredObjects.map { it.id }.distinct().size != restoredObjects.size) return@synchronized false
            val incoming = restoredObjects.associateBy { it.id }
            if (incoming.size != restoredObjects.size) return@synchronized false

            for (item in restoredObjects) {
                if (item.id.isBlank() || item.name.isBlank() ||
                    item.projectId != identity.id ||
                    !isValidTransform(item.transform) ||
                    !isValidMeshPositions(item.meshPositions) ||
                    !isValidMeshTopology(item.meshTopology) ||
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
            projectIdentity = identity.copy(name = identity.name.trim())
            selectedObjectId = null
            activeCameraId = restoredActiveCameraId?.takeIf { incoming[it]?.type == SceneObjectType.CAMERA }
                ?: CameraPerspectiveState.DEFAULT_CAMERA_ID.takeIf { incoming[it]?.type == SceneObjectType.CAMERA }
            // Loading/replacing a project starts a fresh history boundary.
            undoHistory.clear()
            redoHistory.clear()
            historyTransactionStart = null
            true
        }

    fun clearSelection() = synchronized(lock) {
        selectedObjectId = null
    }
}
