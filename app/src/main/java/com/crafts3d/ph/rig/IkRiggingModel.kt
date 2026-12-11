package com.crafts3d.ph.rig

import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

enum class RiggingMode { EASY, ADVANCED }
enum class RiggingTool { AUTO_RIG, BONE, JOINT, MOVE, ROTATE, IK_TARGET, POLE, MIRROR_BONES, LIVE_MIRROR, AUTO_WEIGHT, TEST_POSE }
enum class MirrorDirection { LEFT_TO_RIGHT, RIGHT_TO_LEFT }

data class RigBone(
    val id: String,
    val name: String,
    val parentId: String?,
    val head: Vector3,
    val tail: Vector3,
    val locked: Boolean = false
)

data class IkRigData(
    val ownerId: String,
    val bones: List<RigBone>,
    val mode: RiggingMode = RiggingMode.EASY,
    val liveMirror: Boolean = false
)

/**
 * First-stage rig model. Bone coordinates are owner-local so the rig follows its
 * Character, Shape or Object without taking ownership of the scene transform.
 */
object IkRigFactory {
    fun humanoid(ownerId: String, scale: Vector3): IkRigData {
        val sx = abs(scale.x).coerceAtLeast(0.1f)
        val sy = abs(scale.y).coerceAtLeast(0.1f)
        val sz = abs(scale.z).coerceAtLeast(0.1f)
        fun p(x: Float, y: Float, z: Float = 0f) = Vector3(x * sx, y * sy, z * sz)
        val bones = listOf(
            RigBone("root", "Root", null, p(0f, -0.48f), p(0f, -0.32f)),
            RigBone("pelvis", "Pelvis", "root", p(0f, -0.32f), p(0f, -0.16f)),
            RigBone("spine", "Spine", "pelvis", p(0f, -0.16f), p(0f, 0.13f)),
            RigBone("chest", "Chest", "spine", p(0f, 0.13f), p(0f, 0.27f)),
            RigBone("neck", "Neck", "chest", p(0f, 0.27f), p(0f, 0.36f)),
            RigBone("head", "Head", "neck", p(0f, 0.36f), p(0f, 0.49f)),
            RigBone("upper_arm_l", "UpperArm.L", "chest", p(0.09f, 0.24f), p(0.27f, 0.12f)),
            RigBone("forearm_l", "Forearm.L", "upper_arm_l", p(0.27f, 0.12f), p(0.39f, -0.02f)),
            RigBone("hand_l", "Hand.L", "forearm_l", p(0.39f, -0.02f), p(0.45f, -0.04f)),
            RigBone("upper_arm_r", "UpperArm.R", "chest", p(-0.09f, 0.24f), p(-0.27f, 0.12f)),
            RigBone("forearm_r", "Forearm.R", "upper_arm_r", p(-0.27f, 0.12f), p(-0.39f, -0.02f)),
            RigBone("hand_r", "Hand.R", "forearm_r", p(-0.39f, -0.02f), p(-0.45f, -0.04f)),
            RigBone("thigh_l", "Thigh.L", "pelvis", p(0.08f, -0.25f), p(0.10f, -0.48f)),
            RigBone("shin_l", "Shin.L", "thigh_l", p(0.10f, -0.48f), p(0.10f, -0.70f)),
            RigBone("foot_l", "Foot.L", "shin_l", p(0.10f, -0.70f), p(0.18f, -0.72f)),
            RigBone("thigh_r", "Thigh.R", "pelvis", p(-0.08f, -0.25f), p(-0.10f, -0.48f)),
            RigBone("shin_r", "Shin.R", "thigh_r", p(-0.10f, -0.48f), p(-0.10f, -0.70f)),
            RigBone("foot_r", "Foot.R", "shin_r", p(-0.10f, -0.70f), p(-0.18f, -0.72f))
        )
        return IkRigData(ownerId, bones)
    }

    /** Mirror the selected side across the owner's local X centerline. */
    fun mirrorSide(rig: IkRigData, direction: MirrorDirection): IkRigData {
        val sourceSuffix = if (direction == MirrorDirection.LEFT_TO_RIGHT) "_l" else "_r"
        val targetSuffix = if (direction == MirrorDirection.LEFT_TO_RIGHT) "_r" else "_l"
        val sourceName = if (direction == MirrorDirection.LEFT_TO_RIGHT) ".L" else ".R"
        val targetName = if (direction == MirrorDirection.LEFT_TO_RIGHT) ".R" else ".L"
        val sourceBones = rig.bones.filter { it.id.endsWith(sourceSuffix) }
        if (sourceBones.isEmpty()) return rig
        val mirrored = sourceBones.associate { bone ->
            val targetId = bone.id.removeSuffix(sourceSuffix) + targetSuffix
            val targetParent = bone.parentId?.let { parent ->
                if (parent.endsWith(sourceSuffix)) parent.removeSuffix(sourceSuffix) + targetSuffix else parent
            }
            targetId to bone.copy(
                id = targetId,
                name = if (bone.name.endsWith(sourceName)) bone.name.removeSuffix(sourceName) + targetName else bone.name + targetName,
                parentId = targetParent,
                head = bone.head.copy(x = -bone.head.x),
                tail = bone.tail.copy(x = -bone.tail.x)
            )
        }
        val existing = rig.bones.map { it.id }.toSet()
        val updated = rig.bones.map { mirrored[it.id] ?: it }.toMutableList()
        mirrored.values.filter { it.id !in existing }.forEach(updated::add)
        return rig.copy(mode = RiggingMode.ADVANCED, bones = updated)
    }

    /** Update one bone and optionally reflect its edit to the opposite side. */
    fun updateBone(rig: IkRigData, edited: RigBone, liveMirror: Boolean = rig.liveMirror): IkRigData {
        val updated = rig.bones.map { if (it.id == edited.id) edited else it }.toMutableList()
        if (liveMirror) {
            val left = edited.id.endsWith("_l")
            val right = edited.id.endsWith("_r")
            if (left || right) {
                val fromSuffix = if (left) "_l" else "_r"
                val toSuffix = if (left) "_r" else "_l"
                val fromName = if (left) ".L" else ".R"
                val toName = if (left) ".R" else ".L"
                val mirroredId = edited.id.removeSuffix(fromSuffix) + toSuffix
                val mirroredParent = edited.parentId?.let { parent ->
                    if (parent.endsWith(fromSuffix)) parent.removeSuffix(fromSuffix) + toSuffix else parent
                }
                val mirrored = edited.copy(
                    id = mirroredId,
                    name = if (edited.name.endsWith(fromName)) edited.name.removeSuffix(fromName) + toName else edited.name + toName,
                    parentId = mirroredParent,
                    head = edited.head.copy(x = -edited.head.x),
                    tail = edited.tail.copy(x = -edited.tail.x)
                )
                val index = updated.indexOfFirst { it.id == mirroredId }
                if (index >= 0) updated[index] = mirrored else updated += mirrored
            }
        }
        return rig.copy(bones = updated, liveMirror = liveMirror, mode = RiggingMode.ADVANCED)
    }

    fun solveChain(rig: IkRigData, rootBoneId: String, effectorBoneId: String, target: Vector3): IkRigData {
        val byId = rig.bones.associateBy { it.id }
        val chain = mutableListOf<RigBone>()
        var current = byId[effectorBoneId] ?: return rig
        while (true) {
            chain += current
            if (current.id == rootBoneId) break
            current = byId[current.parentId] ?: return rig
        }
        chain.reverse()
        if (chain.size < 2) return rig
        val points = listOf(chain.first().head) + chain.map { it.tail }
        val solved = IkFabrikSolver.solve(points, target)
        val updates = chain.mapIndexed { index, bone ->
            bone.id to bone.copy(head = solved[index], tail = solved[index + 1])
        }.toMap()
        return rig.copy(bones = rig.bones.map { updates[it.id] ?: it })
    }

    fun addBone(rig: IkRigData, name: String, parentId: String?, head: Vector3, tail: Vector3): IkRigData {
        require(name.isNotBlank()) { "Bone name cannot be blank" }
        require(rig.bones.none { it.name.equals(name, ignoreCase = true) }) { "Bone name already exists" }
        require(parentId == null || rig.bones.any { it.id == parentId }) { "Parent bone does not exist" }
        val id = name.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_")
        return rig.copy(mode = RiggingMode.ADVANCED, bones = rig.bones + RigBone(id, name.trim(), parentId, head, tail))
    }
}

/** Stable FABRIK position solver shared by Easy and Advanced rigging modes. */
object IkFabrikSolver {
    fun solve(points: List<Vector3>, target: Vector3, iterations: Int = 20, tolerance: Float = 0.001f): List<Vector3> {
        require(points.size >= 2) { "An IK chain needs at least two joints" }
        val original = points.map { it.copy() }
        val lengths = original.zipWithNext { a, b -> distance(a, b) }
        val totalLength = lengths.sum()
        val root = original.first()
        if (distance(root, target) >= totalLength) {
            return placeStraight(original, lengths, root, target)
        }
        val result = original.toMutableList()
        repeat(iterations.coerceIn(1, 64)) {
            result[result.lastIndex] = target
            for (i in result.lastIndex - 1 downTo 0) {
                result[i] = placeAtDistance(result[i + 1], result[i], lengths[i])
            }
            result[0] = root
            for (i in 0 until result.lastIndex) {
                result[i + 1] = placeAtDistance(result[i], result[i + 1], lengths[i])
            }
            if (distance(result.last(), target) <= tolerance) return result
        }
        return result
    }

    private fun placeStraight(points: List<Vector3>, lengths: List<Float>, root: Vector3, target: Vector3): List<Vector3> {
        val direction = normalized(target - root)
        val out = mutableListOf(root)
        lengths.forEach { length -> out += out.last() + direction * length }
        return out
    }

    private fun placeAtDistance(origin: Vector3, point: Vector3, length: Float): Vector3 {
        val direction = normalized(point - origin)
        return origin + direction * length
    }

    private fun normalized(v: Vector3): Vector3 {
        val d = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
        return if (d <= 0.000001f) Vector3(0f, 1f, 0f) else Vector3(v.x / d, v.y / d, v.z / d)
    }

    private fun distance(a: Vector3, b: Vector3): Float = sqrt(
        (a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y) + (a.z - b.z) * (a.z - b.z)
    )

    private operator fun Vector3.minus(other: Vector3) = Vector3(x - other.x, y - other.y, z - other.z)
    private operator fun Vector3.plus(other: Vector3) = Vector3(x + other.x, y + other.y, z + other.z)
    private operator fun Vector3.times(value: Float) = Vector3(x * value, y * value, z * value)
}


/**
 * Independent rig-edit history. It stores immutable rig snapshots so IK Undo/Redo
 * never consumes or rewinds the SceneManager's object-edit history.
 */
class IkRigHistory {
    private val undoStack = mutableListOf<Pair<IkRigData, IkRigData>>()
    private val redoStack = mutableListOf<Pair<IkRigData, IkRigData>>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun record(before: IkRigData, after: IkRigData) {
        if (before == after) return
        undoStack += before to after
        redoStack.clear()
    }

    fun undo(): IkRigData? {
        val entry = undoStack.removeLastOrNull() ?: return null
        redoStack += entry
        return entry.first
    }

    fun redo(): IkRigData? {
        val entry = redoStack.removeLastOrNull() ?: return null
        undoStack += entry
        return entry.second
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}
