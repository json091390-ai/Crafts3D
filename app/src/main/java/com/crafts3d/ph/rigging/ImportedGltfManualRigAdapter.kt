package com.crafts3d.ph.rigging

import com.crafts3d.ph.scene.Vector3
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.asin
import kotlin.math.sqrt

/**
 * Converts one glTF skin's joint-node subset into the editor's ManualRig data model.
 * Non-joint transform nodes are traversed for exact world transforms; bone links
 * connect to the nearest ancestor that is itself listed in the skin's joints array.
 */
object ImportedGltfManualRigAdapter {
    fun toCombinedManualRig(
        structure: ImportedGltfRigStructure,
        skinIndices: Collection<Int>,
        assetId: String,
        sceneObjectParentId: String? = null
    ): ManualRig {
        val requested = skinIndices.toList()
        require(requested.isNotEmpty() && requested.distinct().size == requested.size) {
            "Imported model has no unique glTF skins to convert"
        }
        val converted = requested.map { toManualRig(structure, it, assetId, sceneObjectParentId) }
        val combined = ManualRig(
            id = stableId("$assetId:combined-manual-rig"),
            name = converted.map { it.name }.distinct().let { if ( it.size == 1) it.single() else "Imported Character Rig" },
            joints = converted.flatMap { it.joints },
            sceneObjectParentId = sceneObjectParentId
        )
        require(combined.isValid()) { "Imported glTF skins cannot be combined into one editable Crafts3D rig" }
        return combined
    }

    fun toManualRig(
        structure: ImportedGltfRigStructure,
        skinIndex: Int,
        assetId: String,
        sceneObjectParentId: String? = null
    ): ManualRig {
        require(assetId.isNotBlank()) { "Imported rig asset ID is missing" }
        require(sceneObjectParentId?.isNotBlank() != false) { "Scene object parent ID is invalid" }
        val skin = structure.skins.getOrNull(skinIndex)
            ?: throw IllegalArgumentException("Imported glTF skin does not exist")
        val jointNodeSet = skin.jointNodeIndices.toSet()
        val parentJointByNode = skin.jointNodeIndices.associateWith { nodeIndex ->
            var ancestor = structure.node(nodeIndex)?.parentNodeIndex
            val visited = HashSet<Int>()
            var nearest: Int? = null
            while (ancestor != null) {
                require(visited.add(ancestor)) { "glTF node hierarchy contains a cycle" }
                if (ancestor in jointNodeSet) { nearest = ancestor; break }
                ancestor = structure.node(ancestor)?.parentNodeIndex
            }
            nearest
        }
        val childCounts = parentJointByNode.values.filterNotNull().groupingBy { it }.eachCount()
        val idByNode = skin.jointNodeIndices.associateWith { stableId("$assetId:skin:$skinIndex:node:$it") }
        val joints = skin.jointNodeIndices.map { nodeIndex ->
            val node = structure.node(nodeIndex)
                ?: throw IllegalArgumentException("Imported skin references a missing node")
            val parentNode = parentJointByNode[nodeIndex]
            val role = when {
                parentNode == null -> RigJointRole.ROOT
                childCounts[nodeIndex].orZero() > 0 -> RigJointRole.MIDDLE
                else -> RigJointRole.END
            }
            val world = worldTransform(structure, nodeIndex)
            RigJoint(
                id = idByNode.getValue(nodeIndex),
                name = node.name.ifBlank { "Bone ${nodeIndex + 1}" },
                position = world.translation,
                parentJointId = parentNode?.let(idByNode::get),
                role = role,
                locked = role == RigJointRole.ROOT,
                rotation = quaternionToEulerDegrees(world.rotation),
                scale = world.scale,
                bindWorldMatrix = world.matrix.toList(),
                bindPoseMatrix = world.bindPoseMatrix.toList()
            )
        }
        val rig = ManualRig(
            id = stableId("$assetId:skin:$skinIndex:manual-rig"),
            name = skin.name.ifBlank { "Imported Rig ${skinIndex + 1}" },
            joints = joints,
            sceneObjectParentId = sceneObjectParentId
        )
        require(rig.isValid()) { "Imported glTF skeleton cannot be represented as an editable rig" }
        return rig
    }

    private data class WorldTransform(
        val translation: Vector3,
        val rotation: FloatArray,
        val scale: Vector3,
        val matrix: FloatArray,
        val bindPoseMatrix: FloatArray
    )

    /**
     * Compose the exact authored column-major matrices (or generated TRS matrices)
     * in hierarchy order before decomposing. The previous component-wise TRS accumulation lost shear caused
     * by rotated children beneath non-uniformly-scaled ancestors and silently
     * produced incorrect joint orientations.
     */
    private fun worldTransform(structure: ImportedGltfRigStructure, nodeIndex: Int): WorldTransform {
        val chain = mutableListOf<ImportedGltfNode>()
        val visited = HashSet<Int>()
        var cursor: ImportedGltfNode? = structure.node(nodeIndex)
            ?: throw IllegalArgumentException("Imported glTF node does not exist")
        while (cursor != null) {
            require(visited.add(cursor.index)) { "glTF node hierarchy contains a cycle" }
            chain += cursor
            cursor = cursor.parentNodeIndex?.let { structure.node(it) }
        }
        var world = identity()
        chain.asReversed().forEach { node ->
            world = multiply(world, composeLocal(node))
        }
        return decomposeWorld(world)
    }

    private fun composeLocal(node: ImportedGltfNode): FloatArray {
        if (node.localMatrix.isNotEmpty()) {
            require(node.localMatrix.size == 16 && node.localMatrix.all { it.isFinite() }) {
                "Imported glTF node has an invalid authored matrix"
            }
            return node.localMatrix.toFloatArray()
        }
        val q = normalizeQuaternion(node.rotation.toFloatArray())
        val x=q[0]; val y=q[1]; val z=q[2]; val w=q[3]
        val xx=x*x; val yy=y*y; val zz=z*z
        val xy=x*y; val xz=x*z; val yz=y*z
        val wx=w*x; val wy=w*y; val wz=w*z
        val sx=node.scale.x; val sy=node.scale.y; val sz=node.scale.z
        require(listOf(node.translation.x,node.translation.y,node.translation.z,sx,sy,sz).all { it.isFinite() } &&
            kotlin.math.abs(sx)>1e-6f && kotlin.math.abs(sy)>1e-6f && kotlin.math.abs(sz)>1e-6f) {
            "Imported glTF joint has an invalid local transform"
        }
        return identity().apply {
            this[0]=(1f-2f*(yy+zz))*sx; this[1]=(2f*(xy+wz))*sx; this[2]=(2f*(xz-wy))*sx
            this[4]=(2f*(xy-wz))*sy; this[5]=(1f-2f*(xx+zz))*sy; this[6]=(2f*(yz+wx))*sy
            this[8]=(2f*(xz+wy))*sz; this[9]=(2f*(yz-wx))*sz; this[10]=(1f-2f*(xx+yy))*sz
            this[12]=node.translation.x; this[13]=node.translation.y; this[14]=node.translation.z
        }
    }

    /**
     * QR-decomposes the linear part into an editable orthonormal TRS reference.
     * Any upper-triangular shear residual remains in matrix and is never discarded:
     * the skinning evaluator applies pose deltas to this exact bind-world matrix.
     */
    private fun decomposeWorld(m: FloatArray): WorldTransform {
        require(m.size == 16 && m.all { it.isFinite() } &&
            kotlin.math.abs(m[3]) < 1e-5f && kotlin.math.abs(m[7]) < 1e-5f &&
            kotlin.math.abs(m[11]) < 1e-5f && kotlin.math.abs(m[15]-1f) < 1e-5f) {
            "Imported glTF joint world matrix is invalid"
        }
        fun dot(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) =
            ax*bx + ay*by + az*bz
        fun length(x: Float, y: Float, z: Float) = sqrt(x*x + y*y + z*z)
        val sx = length(m[0],m[1],m[2])
        require(sx > 1e-6f) { "Imported glTF joint has a zero world scale" }
        val x0=m[0]/sx; val x1=m[1]/sx; val x2=m[2]/sx
        val projection=dot(x0,x1,x2,m[4],m[5],m[6])
        val yRaw0=m[4]-x0*projection
        val yRaw1=m[5]-x1*projection
        val yRaw2=m[6]-x2*projection
        val sy=length(yRaw0,yRaw1,yRaw2)
        require(sy > 1e-6f) { "Imported glTF joint has a singular world transform" }
        val y0=yRaw0/sy; val y1=yRaw1/sy; val y2=yRaw2/sy
        var z0=x1*y2-x2*y1
        var z1=x2*y0-x0*y2
        var z2=x0*y1-x1*y0
        val zLength=length(z0,z1,z2)
        require(zLength > 1e-6f) { "Imported glTF joint has a singular world transform" }
        z0/=zLength; z1/=zLength; z2/=zLength
        val sz=dot(z0,z1,z2,m[8],m[9],m[10])
        require(kotlin.math.abs(sz) > 1e-6f) { "Imported glTF joint has a zero world scale" }

        // Rotation columns are orthonormal by construction; signed Z scale
        // carries reflections while the exact shear remains in the bind matrix.
        val r00=x0; val r10=x1; val r20=x2
        val r01=y0; val r11=y1; val r21=y2
        val r02=z0; val r12=z1; val r22=z2
        val trace=r00+r11+r22
        val q=FloatArray(4)
        if (trace>0f) {
            val f=sqrt(trace+1f)*2f; q[3]=0.25f*f; q[0]=(r21-r12)/f; q[1]=(r02-r20)/f; q[2]=(r10-r01)/f
        } else if (r00>r11 && r00>r22) {
            val f=sqrt(1f+r00-r11-r22)*2f; q[3]=(r21-r12)/f; q[0]=0.25f*f; q[1]=(r01+r10)/f; q[2]=(r02+r20)/f
        } else if (r11>r22) {
            val f=sqrt(1f+r11-r00-r22)*2f; q[3]=(r02-r20)/f; q[0]=(r01+r10)/f; q[1]=0.25f*f; q[2]=(r12+r21)/f
        } else {
            val f=sqrt(1f+r22-r00-r11)*2f; q[3]=(r10-r01)/f; q[0]=(r02+r20)/f; q[1]=(r12+r21)/f; q[2]=0.25f*f
        }
        val normalized=normalizeQuaternion(q)
        val translation=Vector3(m[12],m[13],m[14])
        val scale=Vector3(sx,sy,sz)
        val bindPose=composeTrs(translation,normalized,scale)
        return WorldTransform(translation,normalized,scale,m.copyOf(),bindPose)
    }

    private fun composeTrs(translation: Vector3, q: FloatArray, scale: Vector3): FloatArray {
        val x=q[0]; val y=q[1]; val z=q[2]; val w=q[3]
        val xx=x*x; val yy=y*y; val zz=z*z
        val xy=x*y; val xz=x*z; val yz=y*z
        val wx=w*x; val wy=w*y; val wz=w*z
        return identity().apply {
            this[0]=(1f-2f*(yy+zz))*scale.x; this[1]=(2f*(xy+wz))*scale.x; this[2]=(2f*(xz-wy))*scale.x
            this[4]=(2f*(xy-wz))*scale.y; this[5]=(1f-2f*(xx+zz))*scale.y; this[6]=(2f*(yz+wx))*scale.y
            this[8]=(2f*(xz+wy))*scale.z; this[9]=(2f*(yz-wx))*scale.z; this[10]=(1f-2f*(xx+yy))*scale.z
            this[12]=translation.x; this[13]=translation.y; this[14]=translation.z
        }
    }

    private fun multiply(a: FloatArray,b: FloatArray): FloatArray {
        val out=FloatArray(16)
        for (column in 0..3) for (row in 0..3) {
            var v=0f
            for (k in 0..3) v += a[k*4+row]*b[column*4+k]
            out[column*4+row]=v
        }
        return out
    }
    private fun identity()=FloatArray(16).also { it[0]=1f;it[5]=1f;it[10]=1f;it[15]=1f }
    private fun normalizeQuaternion(q: FloatArray): FloatArray {
        require(q.size==4 && q.all { it.isFinite() }) { "Imported glTF node has an invalid rotation quaternion" }
        val length=sqrt(q.sumOf { it.toDouble()*it.toDouble() }).toFloat()
        require(length.isFinite() && length>1e-8f) { "Imported glTF node has an invalid rotation quaternion" }
        return FloatArray(4) { q[it]/length }
    }
    private fun quaternionToEulerDegrees(q: FloatArray): Vector3 {
        val x=q[0];val y=q[1];val z=q[2];val w=q[3]
        val sinr=2f*(w*x+y*z); val cosr=1f-2f*(x*x+y*y)
        val sinp=2f*(w*y-z*x); val siny=2f*(w*z+x*y); val cosy=1f-2f*(y*y+z*z)
        return Vector3(
            Math.toDegrees(atan2(sinr,cosr).toDouble()).toFloat(),
            Math.toDegrees(asin(sinp.coerceIn(-1f,1f).toDouble())).toFloat(),
            Math.toDegrees(atan2(siny,cosy).toDouble()).toFloat()
        )
    }
    private fun stableId(value: String)=UUID.nameUUIDFromBytes(value.toByteArray(StandardCharsets.UTF_8)).toString()
    private fun Int?.orZero()=this ?: 0
}
