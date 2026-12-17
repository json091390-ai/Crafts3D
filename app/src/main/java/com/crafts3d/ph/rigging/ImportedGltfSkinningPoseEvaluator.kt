package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.scene.importer.ImportedGltfSkinningData
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

/**
 * Builds the glTF skin palette from the editable Crafts3D ManualRig pose.
 *
 * ImportedRigAdapter stores each joint's editable pose in scene/world coordinates
 * alongside exact affine bind-world and editable bind-pose matrices. Non-joint
 * intermediary glTF nodes retain their original local matrix or TRS.
 * Output vertices are returned in the same glTF scene-space convention
 * used by ZipModelImporter when it bakes a mesh node's world transform into positions.
 */
object ImportedGltfSkinningPoseEvaluator {
    fun deformToScenePositions(
        skinning: ImportedGltfSkinningData,
        structure: ImportedGltfRigStructure,
        skinIndex: Int,
        meshNodeIndex: Int,
        rig: ManualRig,
        assetId: String
    ): FloatArray {
        require(assetId.isNotBlank()) { "Imported rig asset ID is missing" }
        val skin = structure.skins.getOrNull(skinIndex)
            ?: throw IllegalArgumentException("Imported glTF skin does not exist")
        val meshNode = structure.node(meshNodeIndex)
            ?: throw IllegalArgumentException("Imported glTF mesh node does not exist")
        require(meshNode.meshIndex != null && meshNode.skinIndex == skinIndex) {
            "Imported glTF node is not attached to the requested skin"
        }

        val rigById = rig.joints.associateBy { it.id }
        val jointByNode = skin.jointNodeIndices.associateWith { nodeIndex ->
            val id = stableJointId(assetId, skinIndex, nodeIndex)
            rigById[id] ?: throw IllegalArgumentException("Imported rig is missing joint node $nodeIndex")
        }
        val worldCache = HashMap<Int, FloatArray>()
        val visiting = HashSet<Int>()

        fun worldMatrix(nodeIndex: Int): FloatArray {
            worldCache[nodeIndex]?.let { return it }
            require(visiting.add(nodeIndex)) { "glTF node hierarchy contains a cycle" }
            val node = structure.node(nodeIndex)
                ?: throw IllegalArgumentException("glTF node hierarchy references a missing node")
            val parentWorld = node.parentNodeIndex?.let(::worldMatrix) ?: identity()
            val joint = jointByNode[nodeIndex]
            // The adapter exposes editable joint transforms in world space. Building
            // a joint from those absolute values avoids applying ancestor rotation or
            // scale twice; intermediary non-joint nodes still compose hierarchically.
            val world = if (joint == null) {
                // Non-joint intermediary nodes must retain matrix-authored affine
                // transforms too; rebuilding from extracted TRS drops shear.
                multiply(parentWorld, composeNodeLocal(node))
            } else if (joint.bindWorldMatrix.size == 16 && joint.bindPoseMatrix.size == 16) {
                // Apply the editable world-space TRS delta to the exact imported
                // affine bind matrix. This preserves shear and other matrix-authored
                // residuals while allowing the joint to move, rotate, and scale.
                val currentPose = composeTrs(
                    joint.position,
                    eulerDegreesToQuaternion(joint.rotation),
                    joint.scale
                )
                val bindPose = joint.bindPoseMatrix.toFloatArray()
                val bindWorld = joint.bindWorldMatrix.toFloatArray()
                multiply(multiply(currentPose, invert(bindPose)), bindWorld)
            } else {
                composeTrs(joint.position, eulerDegreesToQuaternion(joint.rotation), joint.scale)
            }
            visiting.remove(nodeIndex)
            worldCache[nodeIndex] = world
            return world
        }

        val meshWorld = worldMatrix(meshNodeIndex)
        val inverseMeshWorld = invert(meshWorld)
        val palette = skin.jointNodeIndices.mapIndexed { slot, nodeIndex ->
            val jointWorld = worldMatrix(nodeIndex)
            multiply(multiply(inverseMeshWorld, jointWorld), skinning.inverseBindMatrices[slot])
        }
        val deformedMeshLocal = skinning.deform(palette)
        return FloatArray(deformedMeshLocal.size).also { output ->
            for (vertex in 0 until deformedMeshLocal.size / 3) {
                val point = transformPoint(
                    meshWorld,
                    Vector3(
                        deformedMeshLocal[vertex * 3],
                        deformedMeshLocal[vertex * 3 + 1],
                        deformedMeshLocal[vertex * 3 + 2]
                    )
                )
                output[vertex * 3] = point.x
                output[vertex * 3 + 1] = point.y
                output[vertex * 3 + 2] = point.z
            }
        }
    }

    fun deformToSceneNormals(
        skinning: ImportedGltfSkinningData,
        structure: ImportedGltfRigStructure,
        skinIndex: Int,
        meshNodeIndex: Int,
        rig: ManualRig,
        assetId: String
    ): FloatArray? {
        require(assetId.isNotBlank()) { "Imported rig asset ID is missing" }
        val skin = structure.skins.getOrNull(skinIndex)
            ?: throw IllegalArgumentException("Imported glTF skin does not exist")
        val meshNode = structure.node(meshNodeIndex)
            ?: throw IllegalArgumentException("Imported glTF mesh node does not exist")
        require(meshNode.meshIndex != null && meshNode.skinIndex == skinIndex) {
            "Imported glTF node is not attached to the requested skin"
        }

        val rigById = rig.joints.associateBy { it.id }
        val jointByNode = skin.jointNodeIndices.associateWith { nodeIndex ->
            val id = stableJointId(assetId, skinIndex, nodeIndex)
            rigById[id] ?: throw IllegalArgumentException("Imported rig is missing joint node $nodeIndex")
        }
        val worldCache = HashMap<Int, FloatArray>()
        val visiting = HashSet<Int>()

        fun worldMatrix(nodeIndex: Int): FloatArray {
            worldCache[nodeIndex]?.let { return it }
            require(visiting.add(nodeIndex)) { "glTF node hierarchy contains a cycle" }
            val node = structure.node(nodeIndex)
                ?: throw IllegalArgumentException("glTF node hierarchy references a missing node")
            val parentWorld = node.parentNodeIndex?.let(::worldMatrix) ?: identity()
            val joint = jointByNode[nodeIndex]
            // The adapter exposes editable joint transforms in world space. Building
            // a joint from those absolute values avoids applying ancestor rotation or
            // scale twice; intermediary non-joint nodes still compose hierarchically.
            val world = if (joint == null) {
                // Non-joint intermediary nodes must retain matrix-authored affine
                // transforms too; rebuilding from extracted TRS drops shear.
                multiply(parentWorld, composeNodeLocal(node))
            } else if (joint.bindWorldMatrix.size == 16 && joint.bindPoseMatrix.size == 16) {
                // Apply the editable world-space TRS delta to the exact imported
                // affine bind matrix. This preserves shear and other matrix-authored
                // residuals while allowing the joint to move, rotate, and scale.
                val currentPose = composeTrs(
                    joint.position,
                    eulerDegreesToQuaternion(joint.rotation),
                    joint.scale
                )
                val bindPose = joint.bindPoseMatrix.toFloatArray()
                val bindWorld = joint.bindWorldMatrix.toFloatArray()
                multiply(multiply(currentPose, invert(bindPose)), bindWorld)
            } else {
                composeTrs(joint.position, eulerDegreesToQuaternion(joint.rotation), joint.scale)
            }
            visiting.remove(nodeIndex)
            worldCache[nodeIndex] = world
            return world
        }

        val meshWorld = worldMatrix(meshNodeIndex)
        val inverseMeshWorld = invert(meshWorld)
        val palette = skin.jointNodeIndices.mapIndexed { slot, nodeIndex ->
            val jointWorld = worldMatrix(nodeIndex)
            multiply(multiply(inverseMeshWorld, jointWorld), skinning.inverseBindMatrices[slot])
        }
        val deformedMeshLocal = skinning.deformNormals(palette) ?: return null
        return FloatArray(deformedMeshLocal.size).also { output ->
            for (vertex in 0 until deformedMeshLocal.size / 3) {
                val offset = vertex * 3
                val transformed = transformNormal(
                    meshWorld,
                    deformedMeshLocal[offset], deformedMeshLocal[offset + 1], deformedMeshLocal[offset + 2]
                )
                output[offset] = transformed[0]
                output[offset + 1] = transformed[1]
                output[offset + 2] = transformed[2]
            }
        }
    }

    fun stableJointId(assetId: String, skinIndex: Int, nodeIndex: Int): String =
        UUID.nameUUIDFromBytes("$assetId:skin:$skinIndex:node:$nodeIndex".toByteArray(StandardCharsets.UTF_8)).toString()

    private fun eulerDegreesToQuaternion(rotation: Vector3): FloatArray {
        val hx = Math.toRadians(rotation.x.toDouble()).toFloat() * 0.5f
        val hy = Math.toRadians(rotation.y.toDouble()).toFloat() * 0.5f
        val hz = Math.toRadians(rotation.z.toDouble()).toFloat() * 0.5f
        val sx = sin(hx); val cx = cos(hx)
        val sy = sin(hy); val cy = cos(hy)
        val sz = sin(hz); val cz = cos(hz)
        // q = qz * qy * qx (XYZ Euler application).
        return floatArrayOf(
            sx * cy * cz - cx * sy * sz,
            cx * sy * cz + sx * cy * sz,
            cx * cy * sz - sx * sy * cz,
            cx * cy * cz + sx * sy * sz
        )
    }

    private fun composeNodeLocal(node: ImportedGltfNode): FloatArray {
        if (node.localMatrix.isNotEmpty()) {
            require(node.localMatrix.size == 16 && node.localMatrix.all { it.isFinite() }) {
                "Imported glTF intermediary node has an invalid authored matrix"
            }
            return node.localMatrix.toFloatArray()
        }
        return composeTrs(node.translation, node.rotation.toFloatArray(), node.scale)
    }

    private fun composeTrs(translation: Vector3, q: FloatArray, scale: Vector3): FloatArray {
        require(q.size == 4 && q.all { it.isFinite() } &&
            listOf(translation.x, translation.y, translation.z, scale.x, scale.y, scale.z).all { it.isFinite() }) {
            "Imported rig pose contains a non-finite transform"
        }
        val x=q[0]; val y=q[1]; val z=q[2]; val w=q[3]
        val xx=x*x; val yy=y*y; val zz=z*z
        val xy=x*y; val xz=x*z; val yz=y*z
        val wx=w*x; val wy=w*y; val wz=w*z
        return identity().apply {
            this[0]=(1f-2f*(yy+zz))*scale.x
            this[1]=(2f*(xy+wz))*scale.x
            this[2]=(2f*(xz-wy))*scale.x
            this[4]=(2f*(xy-wz))*scale.y
            this[5]=(1f-2f*(xx+zz))*scale.y
            this[6]=(2f*(yz+wx))*scale.y
            this[8]=(2f*(xz+wy))*scale.z
            this[9]=(2f*(yz-wx))*scale.z
            this[10]=(1f-2f*(xx+yy))*scale.z
            this[12]=translation.x; this[13]=translation.y; this[14]=translation.z
        }
    }

    private fun identity() = FloatArray(16).also {
        it[0]=1f; it[5]=1f; it[10]=1f; it[15]=1f
    }

    private fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out=FloatArray(16)
        for (column in 0..3) for (row in 0..3) {
            var value=0f
            for (k in 0..3) value += a[k*4+row]*b[column*4+k]
            out[column*4+row]=value
        }
        return out
    }

    /** General 4x4 inverse using pivoted Gauss-Jordan elimination. */
    private fun invert(matrix: FloatArray): FloatArray {
        require(matrix.size == 16 && matrix.all { it.isFinite() }) { "glTF transform matrix is invalid" }
        val rows = Array(4) { row -> DoubleArray(8) { column ->
            when {
                column < 4 -> matrix[column * 4 + row].toDouble()
                column - 4 == row -> 1.0
                else -> 0.0
            }
        } }
        for (pivot in 0..3) {
            var best = pivot
            for (row in pivot + 1..3) if (kotlin.math.abs(rows[row][pivot]) > kotlin.math.abs(rows[best][pivot])) best = row
            require(kotlin.math.abs(rows[best][pivot]) > 1e-10) { "glTF transform matrix is not invertible" }
            val swap = rows[pivot]; rows[pivot] = rows[best]; rows[best] = swap
            val divisor = rows[pivot][pivot]
            for (column in 0..7) rows[pivot][column] /= divisor
            for (row in 0..3) if (row != pivot) {
                val factor = rows[row][pivot]
                for (column in 0..7) rows[row][column] -= factor * rows[pivot][column]
            }
        }
        return FloatArray(16) { index -> rows[index % 4][4 + index / 4].toFloat() }
            .also { require(it.all(Float::isFinite)) { "glTF inverse transform is not finite" } }
    }

    private fun transformNormal(matrix: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        val a=matrix[0]; val b=matrix[4]; val c=matrix[8]
        val d=matrix[1]; val e=matrix[5]; val f=matrix[9]
        val g=matrix[2]; val h=matrix[6]; val i=matrix[10]
        val c00=e*i-f*h; val c01=f*g-d*i; val c02=d*h-e*g
        val c10=c*h-b*i; val c11=a*i-c*g; val c12=b*g-a*h
        val c20=b*f-c*e; val c21=c*d-a*f; val c22=a*e-b*d
        val determinant=a*c00+b*c01+c*c02
        require(determinant.isFinite() && kotlin.math.abs(determinant)>1e-10f) {
            "glTF mesh-node normal transform is singular"
        }
        var nx=(c00*x+c01*y+c02*z)/determinant
        var ny=(c10*x+c11*y+c12*z)/determinant
        var nz=(c20*x+c21*y+c22*z)/determinant
        val length=kotlin.math.sqrt(nx*nx+ny*ny+nz*nz)
        if (length.isFinite() && length>1e-8f) { nx/=length; ny/=length; nz/=length }
        else { nx=0f; ny=1f; nz=0f }
        return floatArrayOf(nx,ny,nz)
    }

    private fun transformPoint(matrix: FloatArray, point: Vector3): Vector3 {
        val x=matrix[0]*point.x+matrix[4]*point.y+matrix[8]*point.z+matrix[12]
        val y=matrix[1]*point.x+matrix[5]*point.y+matrix[9]*point.z+matrix[13]
        val z=matrix[2]*point.x+matrix[6]*point.y+matrix[10]*point.z+matrix[14]
        val w=matrix[3]*point.x+matrix[7]*point.y+matrix[11]*point.z+matrix[15]
        require(w.isFinite() && kotlin.math.abs(w) > 1e-8f) { "glTF transform produced an invalid homogeneous coordinate" }
        return Vector3(x/w,y/w,z/w).also {
            require(it.x.isFinite() && it.y.isFinite() && it.z.isFinite()) { "glTF transform produced a non-finite vertex" }
        }
    }
}
