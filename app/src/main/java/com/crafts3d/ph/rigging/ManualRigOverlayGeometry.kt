package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import kotlin.math.cos
import kotlin.math.sin

/**
 * CPU-side geometry for the Manual Rig viewport overlay.
 *
 * The renderer can upload these arrays to its existing GLES line/triangle pipeline.
 * Geometry is rebuilt from the current rig snapshot, so links always use the latest
 * joint positions rather than cached positions from the moment a joint was created.
 */
data class ManualRigJointGeometry(val jointId: String, val role: RigJointRole, val positions: FloatArray, val locked: Boolean = false)

/** Separate marker and bend-guide geometry for an independently selectable Pole Target. */
data class ManualRigPoleTargetGeometry(
    val targetId: String,
    val markerLinePositions: FloatArray,
    val bendGuideLinePositions: FloatArray
)

data class ManualRigOverlayGeometry(
    val joints: List<ManualRigJointGeometry>,
    /** Triangle-list XYZ positions for the visible joint spheres. */
    val jointPositions: FloatArray,
    /** Line-list XYZ endpoints for parent-to-child hierarchy links. */
    val hierarchyLinePositions: FloatArray,
    /** Line-list XYZ endpoints for the transparent IK handle wire box. */
    val handleLinePositions: FloatArray,
    /** Camera-oriented 3D cube wireframe geometry for independent Bone Handle controls. */
    val boneHandleGeometry: List<ManualRigJointGeometry>,
    /** Pole controls are kept separate so selection and bend-direction feedback can be styled. */
    val poleTargetGeometry: List<ManualRigPoleTargetGeometry>
) {
    val jointVertexCount: Int get() = jointPositions.size / 3
    val hierarchyLineVertexCount: Int get() = hierarchyLinePositions.size / 3
    val handleLineVertexCount: Int get() = handleLinePositions.size / 3
}

object ManualRigOverlayGeometryBuilder {
    private const val SPHERE_LATITUDE_SEGMENTS = 8
    private const val SPHERE_LONGITUDE_SEGMENTS = 12

    fun build(
        rig: ManualRig,
        jointRadius: Float,
        handleSize: Float = ManualRigVisuals.IK_HANDLE_WORLD_SIZE,
        boneHandleRadius: Float = jointRadius * 2f,
        boneHandleHalfWidth: Float = boneHandleRadius,
        cameraRight: Vector3 = Vector3(1f, 0f, 0f),
        cameraUp: Vector3 = Vector3(0f, 1f, 0f)
    ): ManualRigOverlayGeometry {
        require(rig.isValid()) { "Cannot build overlay geometry for an invalid rig." }
        require(jointRadius.isFinite() && jointRadius > 0f)
        require(handleSize.isFinite() && handleSize > 0f)
        require(boneHandleRadius.isFinite() && boneHandleRadius > 0f)
        require(boneHandleHalfWidth.isFinite() && boneHandleHalfWidth > 0f)
        require(cameraRight.x.isFinite() && cameraRight.y.isFinite() && cameraRight.z.isFinite())
        require(cameraUp.x.isFinite() && cameraUp.y.isFinite() && cameraUp.z.isFinite())

        val joints = rig.joints.associateBy { it.id }
        val sphereVertices = ArrayList<Float>()
        // A Bone Handle is an independent control, not a replacement for its source Bone.
        // Keep the source joint sphere and its parent connection visible after HANDLE creation.
        val jointGeometry = rig.joints.map { joint ->
            val vertices = ArrayList<Float>()
            appendSphere(vertices, joint.position, jointRadius)
            sphereVertices.addAll(vertices)
            ManualRigJointGeometry(joint.id, joint.role, vertices.toFloatArray(), joint.locked)
        }

        val links = ArrayList<Float>()
        rig.joints.forEach { joint ->
            val parent = joint.parentJointId?.let(joints::get) ?: return@forEach
            appendLine(links, parent.position, joint.position)
        }

        val boneHandleGeometry = rig.boneHandles.map { handle ->
            val vertices = ArrayList<Float>()
            appendWireCube(vertices, handle.position, boneHandleHalfWidth, cameraRight, cameraUp)
            ManualRigJointGeometry(handle.id, RigJointRole.END, vertices.toFloatArray())
        }

        val handleLines = ArrayList<Float>()
        val half = handleSize / 2f
        rig.ikHandles.forEach { handle ->
            appendWireBox(handleLines, handle.position, half)
        }
        // Pole targets have a distinct marker and a guide to their chain's bend joint.
        // Keeping them separate from IK handle lines allows selected-state feedback.
        val poleTargetGeometry = rig.poleTargets.mapNotNull { pole ->
            val endpoint = joints[pole.targetJointId] ?: return@mapNotNull null
            val bendJoint = endpoint.parentJointId?.let(joints::get) ?: return@mapNotNull null
            val marker = ArrayList<Float>()
            appendWireBox(marker, pole.position, half * 0.68f)
            val guide = ArrayList<Float>()
            appendLine(guide, bendJoint.position, pole.position)
            ManualRigPoleTargetGeometry(pole.id, marker.toFloatArray(), guide.toFloatArray())
        }

        return ManualRigOverlayGeometry(
            joints = jointGeometry,
            jointPositions = sphereVertices.toFloatArray(),
            hierarchyLinePositions = links.toFloatArray(),
            handleLinePositions = handleLines.toFloatArray(),
            boneHandleGeometry = boneHandleGeometry,
            poleTargetGeometry = poleTargetGeometry
        )
    }

    private fun appendSphere(out: MutableList<Float>, center: Vector3, radius: Float) {
        for (lat in 0 until SPHERE_LATITUDE_SEGMENTS) {
            val theta0 = Math.PI.toFloat() * lat / SPHERE_LATITUDE_SEGMENTS
            val theta1 = Math.PI.toFloat() * (lat + 1) / SPHERE_LATITUDE_SEGMENTS
            for (lon in 0 until SPHERE_LONGITUDE_SEGMENTS) {
                val phi0 = (2.0 * Math.PI * lon / SPHERE_LONGITUDE_SEGMENTS).toFloat()
                val phi1 = (2.0 * Math.PI * (lon + 1) / SPHERE_LONGITUDE_SEGMENTS).toFloat()
                val a = spherePoint(center, radius, theta0, phi0)
                val b = spherePoint(center, radius, theta1, phi0)
                val c = spherePoint(center, radius, theta1, phi1)
                val d = spherePoint(center, radius, theta0, phi1)
                appendTriangle(out, a, b, c)
                appendTriangle(out, a, c, d)
            }
        }
    }

    private fun spherePoint(center: Vector3, radius: Float, theta: Float, phi: Float) =
        Vector3(
            center.x + radius * sin(theta) * cos(phi),
            center.y + radius * cos(theta),
            center.z + radius * sin(theta) * sin(phi)
        )

    private fun appendTriangle(out: MutableList<Float>, a: Vector3, b: Vector3, c: Vector3) {
        appendPoint(out, a)
        appendPoint(out, b)
        appendPoint(out, c)
    }

    private fun appendLine(out: MutableList<Float>, start: Vector3, end: Vector3) {
        appendPoint(out, start)
        appendPoint(out, end)
    }

    private fun appendWireCube(
        out: MutableList<Float>,
        center: Vector3,
        half: Float,
        right: Vector3,
        up: Vector3
    ) {
        // Build a true camera-oriented cube: four corners on the front face,
        // four on the rear face, and four connecting depth edges.
        val forward = Vector3(
            right.y * up.z - right.z * up.y,
            right.z * up.x - right.x * up.z,
            right.x * up.y - right.y * up.x
        )
        fun corner(x: Float, y: Float, z: Float) = Vector3(
            center.x + half * (right.x * x + up.x * y + forward.x * z),
            center.y + half * (right.y * x + up.y * y + forward.y * z),
            center.z + half * (right.z * x + up.z * y + forward.z * z)
        )
        val corners = listOf(
            corner(-1f,-1f,-1f), corner(1f,-1f,-1f), corner(1f,1f,-1f), corner(-1f,1f,-1f),
            corner(-1f,-1f,1f), corner(1f,-1f,1f), corner(1f,1f,1f), corner(-1f,1f,1f)
        )
        val edges = arrayOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7
        )
        edges.forEach { (a, b) -> appendLine(out, corners[a], corners[b]) }
    }

    private fun appendWireBox(out: MutableList<Float>, center: Vector3, half: Float) {
        val corners = listOf(
            Vector3(center.x - half, center.y - half, center.z - half),
            Vector3(center.x + half, center.y - half, center.z - half),
            Vector3(center.x + half, center.y + half, center.z - half),
            Vector3(center.x - half, center.y + half, center.z - half),
            Vector3(center.x - half, center.y - half, center.z + half),
            Vector3(center.x + half, center.y - half, center.z + half),
            Vector3(center.x + half, center.y + half, center.z + half),
            Vector3(center.x - half, center.y + half, center.z + half)
        )
        val edges = arrayOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7
        )
        edges.forEach { (a, b) -> appendLine(out, corners[a], corners[b]) }
    }

    private fun appendPoint(out: MutableList<Float>, point: Vector3) {
        out += point.x
        out += point.y
        out += point.z
    }
}
