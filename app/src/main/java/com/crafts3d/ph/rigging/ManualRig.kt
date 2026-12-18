package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import java.util.UUID

/**
 * Data-only foundation for Crafts3D Manual IK Rigging.
 *
 * Rendering, Scene Tree registration, solving, and project persistence are deliberately
 * separate layers so rig data can be tested without changing the existing scene engine.
 */
enum class RigJointRole {
    ROOT,
    MIDDLE,
    END
}

data class RigJoint(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val position: Vector3,
    val parentJointId: String? = null,
    val role: RigJointRole,
    /** Root joints are anchored by the rig system, not by SceneObject.locked. */
    val locked: Boolean = role == RigJointRole.ROOT,
    /**
     * Optional Scene Tree-only parent override. The IK parentJointId remains the
     * authoritative bone connection; this field changes only the editor hierarchy.
     * A true override with a null ID places the Bone at Scene Tree root.
     */
    val sceneTreeParentOverride: Boolean = false,
    val sceneTreeParentId: String? = null,
    /** Editable local Euler rotation in degrees. */
    val rotation: Vector3 = Vector3(0f, 0f, 0f),
    /** Editable local scale; zero components are not permitted. */
    val scale: Vector3 = Vector3(1f, 1f, 1f),
    /** Exact imported bind-pose joint world matrix (column-major affine 4x4). */
    val bindWorldMatrix: List<Float> = emptyList(),
    /** TRS approximation used only as the editable pose reference for bindWorldMatrix. */
    val bindPoseMatrix: List<Float> = emptyList(),
    /** Optional per-joint rotation limits and axis locks. */
    val constraints: RigJointConstraints = RigJointConstraints(),
    /** Optional per-axis world-space translation limits for direct Bone editing. */
    val positionConstraints: RigJointPositionConstraints = RigJointPositionConstraints()
)

data class RigIkHandle(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "IK Handle",
    /** The end joint whose chain this handle solves. */
    val targetJointId: String,
    /** Independent world-space control position; intentionally offset from the end joint. */
    val position: Vector3
)

data class RigPoleTarget(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Pole Target",
    val targetJointId: String,
    val position: Vector3
)

/** Independent top-level sphere control bound to a source bone by stable joint ID. */
data class RigBoneHandle(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Bone Handle",
    val sourceJointId: String,
    /** World-space control position; it may be offset from the mesh and source bone. */
    val position: Vector3,
    /** Follows the source joint until the user starts dragging this control. */
    val followsSource: Boolean = false,
    /** World-space offset from the source joint, retained while following. */
    val sourceOffset: Vector3 = Vector3(0f, 0f, 0f)
)

data class ManualRig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Manual Rig",
    val joints: List<RigJoint>,
    val ikHandles: List<RigIkHandle> = emptyList(),
    val poleTargets: List<RigPoleTarget> = emptyList(),
    val boneHandles: List<RigBoneHandle> = emptyList(),
    /** Scene object that owns the root bone in the Main Viewport Scene Tree. */
    val sceneObjectParentId: String? = null
) {
    val rootJoint: RigJoint?
        get() = rootJoints.firstOrNull()

    val rootJoints: List<RigJoint>
        get() = joints.filter { it.role == RigJointRole.ROOT }

    val endJoints: List<RigJoint>
        get() {
            val parentIds = joints.mapNotNull { it.parentJointId }.toSet()
            return joints.filter { it.role != RigJointRole.ROOT && it.id !in parentIds }
        }

    /**
     * Returns one complete connected chain from its Root through the requested End joint.
     * Branches are resolved by stable joint IDs; unrelated sibling branches are excluded.
     */
    fun chainToEndpoint(endpointJointId: String): List<RigJoint>? {
        if (endpointJointId.isBlank() || !isValid()) return null
        val byId = joints.associateBy { it.id }
        val endpoint = byId[endpointJointId]?.takeIf { it.role == RigJointRole.END } ?: return null
        val chain = mutableListOf<RigJoint>()
        val visited = mutableSetOf<String>()
        var current: RigJoint? = endpoint
        while (current != null) {
            if (!visited.add(current.id)) return null
            chain.add(current)
            current = current.parentJointId?.let(byId::get)
        }
        chain.reverse()
        return chain.takeIf { it.size >= 2 && it.first().role == RigJointRole.ROOT }
    }

    /**
     * Appends to the current chain tip. The former End becomes Middle and the new
     * joint becomes End, producing an implicit parent-child hierarchy line.
     */
    fun appendJoint(
        position: Vector3,
        name: String = "Joint ${joints.size + 1}",
        id: String = UUID.randomUUID().toString()
    ): ManualRig? {
        val tip = endJoints.singleOrNull() ?: run {
            if (endJoints.isEmpty()) rootJoint else null
        } ?: return null
        return appendJointTo(tip.id, position, name, id)
    }

    /**
     * Adds a child to an explicitly selected joint. This supports branching
     * skeletons such as a torso with separate arm and leg chains.
     */
    fun appendJointTo(
        parentJointId: String,
        position: Vector3,
        name: String = "Joint ${joints.size + 1}",
        id: String = UUID.randomUUID().toString()
    ): ManualRig? {
        if (!position.isFinite() || !isValid() || parentJointId.isBlank()) return null
        val parent = joints.firstOrNull { it.id == parentJointId } ?: return null
        if (parent.role == RigJointRole.END && parent.id !in endJoints.map { it.id }) return null
        if (id.isBlank() || joints.any { it.id == id } || name.isBlank() ||
            ikHandles.any { it.id == id } || poleTargets.any { it.id == id }) return null
        val updated = joints.map { joint ->
            when {
                joint.id == parent.id && joint.role != RigJointRole.ROOT ->
                    joint.copy(role = RigJointRole.MIDDLE)
                else -> joint
            }
        } + RigJoint(
            id = id,
            name = name.trim(),
            position = position,
            parentJointId = parent.id,
            role = RigJointRole.END
        )
        // If the previous chain tip already had an IK handle, keep that control
        // attached to the new endpoint so extending the chain does not invalidate the rig.
        val retargetedHandles = ikHandles.map { handle ->
            if (handle.targetJointId == parent.id) handle.copy(targetJointId = id) else handle
        }
        return copy(joints = updated, ikHandles = retargetedHandles).takeIf { it.isValid() }
    }

    /** Add another independent root branch, e.g. a shoulder or leg rig root. */
    fun addRootJoint(
        position: Vector3,
        name: String = "Root Joint",
        id: String = UUID.randomUUID().toString()
    ): ManualRig? {
        if (!position.isFinite() || !isValid() || name.isBlank() || id.isBlank()) return null
        if (joints.any { it.id == id } || ikHandles.any { it.id == id } ||
            poleTargets.any { it.id == id } || boneHandles.any { it.id == id }
        ) return null
        val root = RigJoint(
            id = id,
            name = name.trim(),
            position = position,
            parentJointId = null,
            role = RigJointRole.ROOT,
            locked = true
        )
        return copy(joints = joints + root).takeIf { it.isValid() }
    }

    /** Adds an independently selectable control outside the endpoint, linked by ID. */
    fun createIkHandle(
        position: Vector3,
        name: String = "IK Handle",
        id: String = UUID.randomUUID().toString()
    ): ManualRig? {
        val end = endJoints.singleOrNull() ?: return null
        return createIkHandleForJoint(end.id, position, name, id)
    }

    /** Creates an IK control for one explicitly selected branch endpoint. */
    fun createIkHandleForJoint(
        targetJointId: String,
        position: Vector3,
        name: String = "IK Handle",
        id: String = UUID.randomUUID().toString()
    ): ManualRig? {
        if (!position.isFinite() || !isValid() || name.isBlank() || id.isBlank()) return null
        val end = endJoints.firstOrNull { it.id == targetJointId } ?: return null
        if (ikHandles.any { it.id == id } || joints.any { it.id == id } ||
            poleTargets.any { it.id == id } || boneHandles.any { it.id == id }) return null
        val handle = RigIkHandle(
            id = id,
            name = name.trim(),
            targetJointId = end.id,
            position = position
        )
        return copy(ikHandles = ikHandles + handle).takeIf { it.isValid() }
    }

    /** Creates a pole control for one IK chain endpoint. */
    fun createPoleTargetForJoint(
        targetJointId: String,
        position: Vector3,
        name: String = "Pole Target",
        id: String = UUID.randomUUID().toString()
    ): ManualRig? {
        if (!position.isFinite() || !isValid() || name.isBlank() || id.isBlank()) return null
        if (endJoints.none { it.id == targetJointId }) return null
        if (joints.any { it.id == id } || ikHandles.any { it.id == id } ||
            poleTargets.any { it.id == id } || boneHandles.any { it.id == id }) return null
        val pole = RigPoleTarget(id = id, name = name.trim(), targetJointId = targetJointId, position = position)
        return copy(poleTargets = poleTargets.filterNot { it.targetJointId == targetJointId } + pole)
            .takeIf { it.isValid() }
    }

    /**
     * Creates an independent Bone Handle for a selected non-root bone. The caller
     * supplies a nearby, clear world-space position; the binding itself is ID-based.
     */
    fun createBoneHandleForJoint(
        sourceJointId: String,
        position: Vector3,
        name: String = "BoneHandle",
        id: String = UUID.randomUUID().toString()
    ): ManualRig? {
        if (!position.isFinite() || !isValid() || name.isBlank() || id.isBlank()) return null
        val source = joints.firstOrNull { it.id == sourceJointId } ?: return null
        if (source.role == RigJointRole.ROOT) return null
        // Each source joint may have only one independent Bone Handle control.
        if (boneHandles.any { it.sourceJointId == source.id }) return null
        if (joints.any { it.id == id } || ikHandles.any { it.id == id } ||
            poleTargets.any { it.id == id } || boneHandles.any { it.id == id }) return null
        val handle = RigBoneHandle(
            id = id,
            name = name.trim(),
            sourceJointId = source.id,
            position = position,
            followsSource = true,
            sourceOffset = Vector3(
                position.x - source.position.x,
                position.y - source.position.y,
                position.z - source.position.z
            )
        )
        return copy(boneHandles = boneHandles + handle).takeIf { it.isValid() }
    }

    /**
     * Create one independent top-level Bone Handle for each selected non-root Bone.
     * The operation is atomic: any invalid or already-handled selection rejects all.
     */
    fun createBoneHandlesForJoints(
        sourceJointIds: Collection<String>,
        offset: Float = 0.08f
    ): ManualRig? {
        val selectedIds = sourceJointIds.toList()
        if (selectedIds.isEmpty() || selectedIds.any { it.isBlank() } ||
            selectedIds.distinct().size != selectedIds.size ||
            !offset.isFinite() || offset <= 0f || !isValid()
        ) return null

        val selected = selectedIds.map { id -> joints.firstOrNull { it.id == id } ?: return null }
        if (selected.any { joint ->
                joint.role == RigJointRole.ROOT ||
                    boneHandles.any { handle -> handle.sourceJointId == joint.id }
            }
        ) return null

        var updated = this
        for (joint in selected) {
            val parent = joints.firstOrNull { it.id == joint.parentJointId } ?: return null
            val direction = Vector3(
                joint.position.x - parent.position.x,
                joint.position.y - parent.position.y,
                joint.position.z - parent.position.z
            )
            val length = kotlin.math.sqrt(
                direction.x * direction.x + direction.y * direction.y + direction.z * direction.z
            )
            if (!length.isFinite() || length <= 0.000001f) return null
            val axis = Vector3(direction.x / length, direction.y / length, direction.z / length)
            // Place the handle beside the source bone, not beyond its endpoint.
            // The offset scales with bone length and is capped for large world units.
            val reference = if (kotlin.math.abs(axis.y) < 0.85f) {
                Vector3(0f, 1f, 0f)
            } else Vector3(1f, 0f, 0f)
            val perpendicular = Vector3(
                axis.y * reference.z - axis.z * reference.y,
                axis.z * reference.x - axis.x * reference.z,
                axis.x * reference.y - axis.y * reference.x
            )
            val perpendicularLength = kotlin.math.sqrt(
                perpendicular.x * perpendicular.x +
                    perpendicular.y * perpendicular.y +
                    perpendicular.z * perpendicular.z
            )
            if (!perpendicularLength.isFinite() || perpendicularLength <= 1e-6f) return null
            val distance = minOf(length * 0.12f, offset)
            val handlePosition = Vector3(
                joint.position.x + perpendicular.x / perpendicularLength * distance,
                joint.position.y + perpendicular.y / perpendicularLength * distance,
                joint.position.z + perpendicular.z / perpendicularLength * distance
            )
            updated = updated.createBoneHandleForJoint(
                sourceJointId = joint.id,
                position = handlePosition,
                name = joint.name.replace(" ", "") + "HandleBone"
            ) ?: return null
        }
        return updated.takeIf { it.isValid() }
    }

    fun isValid(): Boolean = ManualRigValidator.isValid(this)

    companion object {
        fun create(
            rootPosition: Vector3,
            name: String = "Manual Rig",
            rootName: String = "Root Joint"
        ): ManualRig? {
            if (!rootPosition.isFinite() || name.isBlank() || rootName.isBlank()) return null
            val root = RigJoint(
                name = rootName.trim(),
                position = rootPosition,
                role = RigJointRole.ROOT,
                locked = true
            )
            return ManualRig(name = name.trim(), joints = listOf(root))
        }
    }
}

/**
 * Rig visual defaults are authored in screen pixels for stable visibility at different
 * camera distances. Hit targets are intentionally larger than the visible joint glyph.
 */
object ManualRigVisuals {
    const val JOINT_DIAMETER_PX = 11f
    const val JOINT_HIT_DIAMETER_DP = 36f
    const val HIERARCHY_LINE_WIDTH_PX = 6f
    const val IK_HANDLE_HIT_SIZE_DP = 44f
    const val BONE_HANDLE_VISIBLE_SIZE_DP = 44f
    const val BONE_HANDLE_HIT_SIZE_DP = 56f
    const val IK_HANDLE_WORLD_SIZE = 0.16f
    const val BONE_HANDLE_WORLD_RADIUS = 0.13f

    const val JOINT_COLOR: Int = 0xFF38A9E8.toInt()
    const val HIERARCHY_LINE_COLOR: Int = 0xFFC4C9D1.toInt()
    const val IK_HANDLE_COLOR: Int = 0xFF22C55E.toInt()
    const val BONE_HANDLE_COLOR: Int = 0xFF14B8A6.toInt()
    const val SELECTED_JOINT_COLOR: Int = 0xFFF59E0B.toInt()
    const val ROOT_LOCKED_COLOR: Int = 0xFFEF4444.toInt()
    const val LOCKED_JOINT_COLOR: Int = 0xFFFF5722.toInt()
}

object ManualRigValidator {
    private fun isValidAffineBindMatrix(matrix: List<Float>): Boolean {
        if (matrix.size != 16 || matrix.any { !it.isFinite() } ||
            kotlin.math.abs(matrix[3]) > 1e-5f ||
            kotlin.math.abs(matrix[7]) > 1e-5f ||
            kotlin.math.abs(matrix[11]) > 1e-5f ||
            kotlin.math.abs(matrix[15] - 1f) > 1e-5f
        ) return false
        val determinant =
            matrix[0] * (matrix[5] * matrix[10] - matrix[9] * matrix[6]) -
            matrix[4] * (matrix[1] * matrix[10] - matrix[9] * matrix[2]) +
            matrix[8] * (matrix[1] * matrix[6] - matrix[5] * matrix[2])
        return determinant.isFinite() && kotlin.math.abs(determinant) > 1e-10f
    }

    fun isValid(rig: ManualRig): Boolean {
        if (rig.id.isBlank() || rig.name.isBlank() || rig.joints.isEmpty() ||
            rig.sceneObjectParentId?.isBlank() == true) return false
        if (rig.joints.map { it.id }.any { it.isBlank() } ||
            rig.joints.map { it.id }.distinct().size != rig.joints.size
        ) return false
        if (rig.joints.any {
                it.name.isBlank() || !it.position.isFinite() || !it.rotation.isFinite() || !it.constraints.isValid() ||
                    !it.positionConstraints.isValid() ||
                    !it.scale.isFinite() || kotlin.math.abs(it.scale.x) < 0.000001f ||
                    kotlin.math.abs(it.scale.y) < 0.000001f || kotlin.math.abs(it.scale.z) < 0.000001f ||
                    it.sceneTreeParentId?.isBlank() == true ||
                    (!it.sceneTreeParentOverride && it.sceneTreeParentId != null) ||
                    (it.bindWorldMatrix.isEmpty() != it.bindPoseMatrix.isEmpty()) ||
                    (it.bindWorldMatrix.isNotEmpty() &&
                        (!isValidAffineBindMatrix(it.bindWorldMatrix) ||
                            !isValidAffineBindMatrix(it.bindPoseMatrix)))
            }) return false

        val roots = rig.joints.filter { it.role == RigJointRole.ROOT }
        if (roots.isEmpty() || roots.any { it.parentJointId != null }) return false

        val byId = rig.joints.associateBy { it.id }

        // Validate the independent Scene Tree graph without altering IK parent links.
        for (joint in rig.joints) {
            val visitedTreeIds = mutableSetOf<String>()
            var treeParentId: String? = if (joint.sceneTreeParentOverride) {
                joint.sceneTreeParentId
            } else {
                joint.parentJointId ?: if (joint.role == RigJointRole.ROOT) rig.sceneObjectParentId else null
            }
            while (treeParentId != null) {
                if (treeParentId == joint.id || !visitedTreeIds.add(treeParentId)) return false
                val treeParent = byId[treeParentId] ?: break // A Scene Object is an external tree parent.
                treeParentId = if (treeParent.sceneTreeParentOverride) {
                    treeParent.sceneTreeParentId
                } else {
                    treeParent.parentJointId ?: if (treeParent.role == RigJointRole.ROOT) rig.sceneObjectParentId else null
                }
            }
        }

        if (rig.joints.any { joint ->
                joint.role != RigJointRole.ROOT &&
                    (joint.parentJointId == null || joint.parentJointId !in byId || joint.parentJointId == joint.id)
            }
        ) return false

        // Reject cycles and disconnected joints; each branch must terminate at one ROOT.
        for (joint in rig.joints) {
            val visited = mutableSetOf<String>()
            var current: RigJoint? = joint
            while (current != null && current.role != RigJointRole.ROOT) {
                if (!visited.add(current.id)) return false
                current = current.parentJointId?.let(byId::get) ?: return false
            }
            if (current == null || current.parentJointId != null) return false
        }

        val parentIds = rig.joints.mapNotNull { it.parentJointId }.toSet()
        val leaves = rig.joints.filter { it.role != RigJointRole.ROOT && it.id !in parentIds }
        val leafIds = leaves.map { it.id }.toSet()
        if (leaves.isEmpty() && rig.joints.any { it.role != RigJointRole.ROOT }) return false
        if (leaves.any { it.role != RigJointRole.END }) return false
        if (rig.joints.any {
                it.role != RigJointRole.ROOT && it.id !in leafIds && it.role != RigJointRole.MIDDLE
            }
        ) return false

        val allControlIds = rig.ikHandles.map { it.id } + rig.poleTargets.map { it.id } + rig.boneHandles.map { it.id }
        if (allControlIds.any { it.isBlank() } || allControlIds.distinct().size != allControlIds.size) return false
        if (allControlIds.any { controlId -> byId.containsKey(controlId) }) return false
        if (rig.ikHandles.any {
                it.name.isBlank() || !it.position.isFinite() ||
                    byId[it.targetJointId]?.role != RigJointRole.END
            }
        ) return false
        if (rig.poleTargets.any {
                it.name.isBlank() || !it.position.isFinite() ||
                    it.targetJointId !in byId
            }
        ) return false
        if (rig.boneHandles.map { it.sourceJointId }.distinct().size != rig.boneHandles.size) return false
        if (rig.boneHandles.any {
                it.name.isBlank() || !it.position.isFinite() || !it.sourceOffset.isFinite() ||
                    it.sourceJointId !in byId || byId[it.sourceJointId]?.role == RigJointRole.ROOT
            }
        ) return false
        return true
    }
}

enum class RigDiagnosticSeverity { ERROR, WARNING, INFO }

data class RigDiagnosticFinding(
    val severity: RigDiagnosticSeverity,
    val message: String
)

data class RigDiagnosticReport(
    val rootCount: Int,
    val childBoneCount: Int,
    val endBoneCount: Int,
    val ikTargetCount: Int,
    val poleTargetCount: Int,
    val boneHandleCount: Int,
    val findings: List<RigDiagnosticFinding>
) {
    val errorCount: Int get() = findings.count { it.severity == RigDiagnosticSeverity.ERROR }
    val warningCount: Int get() = findings.count { it.severity == RigDiagnosticSeverity.WARNING }
    val isHealthy: Boolean get() = errorCount == 0
}

/**
 * Read-only diagnostics for a Manual IK rig. It never repairs or mutates rig data.
 * Structural checks mirror the validator's graph rules and add actionable control
 * coverage findings for endpoints that do not yet have an IK Target.
 */
object ManualRigDiagnostics {
    fun inspect(rig: ManualRig): RigDiagnosticReport {
        val findings = mutableListOf<RigDiagnosticFinding>()
        fun error(message: String) {
            if (findings.none { it.severity == RigDiagnosticSeverity.ERROR && it.message == message }) {
                findings += RigDiagnosticFinding(RigDiagnosticSeverity.ERROR, message)
            }
        }
        fun info(message: String) {
            if (findings.none { it.message == message }) {
                findings += RigDiagnosticFinding(RigDiagnosticSeverity.INFO, message)
            }
        }

        val byId = rig.joints.associateBy { it.id }
        val roots = rig.joints.filter { it.role == RigJointRole.ROOT }
        val ends = rig.joints.filter { it.role == RigJointRole.END }
        val childrenByParent = rig.joints.filter { it.parentJointId != null }.groupBy { it.parentJointId }

        if (rig.joints.isEmpty()) error("Rig has no Bones. Add a Root Bone to begin.")
        if (roots.isEmpty()) error("No Root Bone found.")
        if (rig.joints.any { it.id.isBlank() } || rig.joints.map { it.id }.distinct().size != rig.joints.size) {
            error("Bone IDs are blank or duplicated; hierarchy links may be ambiguous.")
        }

        rig.joints.forEach { joint ->
            if (joint.name.isBlank()) error("A Bone has an empty name.")
            if (!joint.position.isFinite() || !joint.rotation.isFinite() || !joint.scale.isFinite()) {
                error("Bone '${joint.name.ifBlank { joint.id }}' has a non-finite transform.")
            }
            if (joint.role == RigJointRole.ROOT) {
                if (joint.parentJointId != null) error("Root '${joint.name}' must not have a parent Bone.")
            } else {
                val parentId = joint.parentJointId
                if (parentId.isNullOrBlank() || parentId !in byId) {
                    error("Bone '${joint.name}' is disconnected: its parent Bone is missing.")
                }
            }

            val hasChildren = childrenByParent[joint.id].orEmpty().isNotEmpty()
            if (joint.role == RigJointRole.END && hasChildren) {
                error("End Bone '${joint.name}' has child Bones; its role should be Middle.")
            } else if (joint.role == RigJointRole.MIDDLE && !hasChildren) {
                error("Middle Bone '${joint.name}' has no child; check whether it should be an End Bone.")
            }
        }

        // Walk each parent chain independently to catch cycles and branches that never reach a Root.
        rig.joints.forEach { start ->
            val visited = mutableSetOf<String>()
            var current: RigJoint? = start
            var reachedRoot = false
            while (current != null) {
                if (!visited.add(current.id)) {
                    error("Hierarchy cycle detected near Bone '${current.name}'.")
                    break
                }
                if (current.role == RigJointRole.ROOT) {
                    reachedRoot = true
                    break
                }
                current = current.parentJointId?.let(byId::get)
            }
            if (!reachedRoot && visited.size == rig.joints.size.coerceAtLeast(1)) {
                error("A Bone branch does not terminate at a Root Bone.")
            }
        }

        rig.ikHandles.forEach { handle ->
            if (byId[handle.targetJointId]?.role != RigJointRole.END) {
                error("IK Target '${handle.name}' is not linked to a valid End Bone.")
            }
        }
        rig.poleTargets.forEach { pole ->
            if (pole.targetJointId !in byId) {
                error("Pole Target '${pole.name}' references a missing Bone.")
            }
        }
        rig.boneHandles.forEach { handle ->
            if (handle.sourceJointId !in byId) {
                error("Bone Handle '${handle.name}' references a missing source Bone.")
            }
        }

        if (ends.isNotEmpty()) {
            val targetedEndIds = rig.ikHandles.map { it.targetJointId }.toSet()
            val withoutTargets = ends.count { it.id !in targetedEndIds }
            if (withoutTargets > 0) {
                info("$withoutTargets End Bone(s) have no IK Target yet. Add a target only to chains you want to solve with IK.")
            }
        }
        if (rig.joints.isNotEmpty() && !rig.isValid() && findings.none { it.severity == RigDiagnosticSeverity.ERROR }) {
            error("Rig failed structural validation. Check joint constraints, Scene Tree links, control IDs, and bind-pose data.")
        }
        if (findings.isEmpty()) info("No structural issues found. Rig hierarchy and controls passed validation.")

        return RigDiagnosticReport(
            rootCount = roots.size,
            childBoneCount = rig.joints.count { it.role != RigJointRole.ROOT },
            endBoneCount = ends.size,
            ikTargetCount = rig.ikHandles.size,
            poleTargetCount = rig.poleTargets.size,
            boneHandleCount = rig.boneHandles.size,
            findings = findings
        )
    }
}

private fun Vector3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
