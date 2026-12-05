package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Full-face extrusion. The selected cap and its four connecting side walls form
 * one extrusion section; no inset perimeter ring is introduced.
 *
 * The returned cap is independently addressable for the later inward pass.
 * The editor is responsible for snapshotting the complete first-stage section
 * after Gizmo alignment before starting that second pass.
 */
object TopologyAwareFaceExtrude {
    data class Result(val positions: FloatArray, val topology: MeshTopology, val extrudedFace: FloatArray)

    private data class PointKey(val x: Int, val y: Int, val z: Int)
    private fun key(x: Float, y: Float, z: Float) = PointKey(
        kotlin.math.round(x * 100000f).toInt(),
        kotlin.math.round(y * 100000f).toInt(),
        kotlin.math.round(z * 100000f).toInt()
    )
    private fun key(values: FloatArray, index: Int) = key(values[index], values[index + 1], values[index + 2])
    private fun key(v: Vector3) = key(v.x, v.y, v.z)

    fun extrude(
        source: FloatArray,
        topology: MeshTopology,
        selectedFace: FloatArray,
        distance: Float,
        insetScale: Float = 1f
    ): Result? {
        if (!topology.isValid() || source.size < 18 || source.size % 9 != 0 ||
            source.any { !it.isFinite() } || selectedFace.size != 12 ||
            selectedFace.any { !it.isFinite() } || !distance.isFinite() || distance <= 0f ||
            !insetScale.isFinite() || insetScale <= 0f
        ) return null

        val selectedKeys = (0 until 12 step 3).map { key(selectedFace, it) }
        if (selectedKeys.distinct().size != 4) return null
        val faceIndex = topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 && face.vertices.map { key(topology.vertices[it]) }.toSet() == selectedKeys.toSet()
        }
        if (faceIndex < 0) return null

        val face = topology.faces[faceIndex]
        val outer = face.vertices.map { topology.vertices[it] }
        val a = outer[0]; val b = outer[1]; val c = outer[2]
        val ux=b.x-a.x; val uy=b.y-a.y; val uz=b.z-a.z
        val vx=c.x-a.x; val vy=c.y-a.y; val vz=c.z-a.z
        val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
        val magnitude=sqrt(nx*nx+ny*ny+nz*nz)
        if (!magnitude.isFinite() || magnitude <= EPSILON) return null
        val normal=floatArrayOf(nx/magnitude,ny/magnitude,nz/magnitude)

        val selectedSet=selectedKeys.toSet()
        val capTriangles=source.indices.step(9).count { i ->
            listOf(key(source,i),key(source,i+3),key(source,i+6)).all { it in selectedSet }
        }
        if (capTriangles != 2) return null

        // Keep the original perimeter vertices as the fixed extrusion base.
        // Duplicate only the terminal cap vertices so its movement never opens
        // the source mesh or changes the side-wall base boundary.
        val moved=outer.map { p ->
            Vector3(p.x+normal[0]*distance,p.y+normal[1]*distance,p.z+normal[2]*distance)
        }
        val firstCapId=topology.vertices.size
        val capIds=(0..3).map { firstCapId+it }
        val vertices=topology.vertices+moved
        val faces=topology.faces.toMutableList().also { it.removeAt(faceIndex) }
        for (i in 0..3) {
            val next=(i+1)%4
            faces += MeshFace(listOf(face.vertices[i],face.vertices[next],capIds[next],capIds[i]))
        }
        faces += MeshFace(capIds)

        val edgePairs=linkedSetOf<Pair<Int,Int>>()
        faces.forEach { polygon -> polygon.vertices.indices.forEach { i ->
            val x=polygon.vertices[i]; val y=polygon.vertices[(i+1)%polygon.vertices.size]
            edgePairs += if(x<y) x to y else y to x
        } }
        val edges=edgePairs.map { MeshEdge(it.first,it.second) }
        fun edgeExists(x:Int,y:Int)=edgePairs.contains(minOf(x,y) to maxOf(x,y))
        val cuts=topology.cutEdges.filter { edgeExists(it.a,it.b) }.toMutableList()
        fun addCut(x:Int,y:Int) {
            if(cuts.none { (it.a==x && it.b==y)||(it.a==y && it.b==x) }) cuts += MeshEdge(x,y)
        }
        for(i in 0..3) {
            val next=(i+1)%4
            addCut(face.vertices[i],face.vertices[next])
            addCut(capIds[i],capIds[next])
        }
        val updated=MeshTopology(
            vertices=vertices,edges=edges,faces=faces,cutEdges=cuts,
            subdivisionEdges=topology.subdivisionEdges.filter { edgeExists(it.a,it.b) },
            subdivisionLevel=topology.subdivisionLevel
        )
        if(!updated.isValid() || !MeshTopologyIntegrity.inspect(updated).isValidClosedSurface) return null
        val mesh=runCatching { PrimitiveMeshFactory.createFromTopology(updated) }.getOrNull() ?: return null
        val buffer=mesh.positions.duplicate()
        val positions=FloatArray(buffer.remaining()).also { buffer.get(it) }
        if(positions.isEmpty() || positions.size%9!=0) return null
        val cap=FloatArray(12)
        moved.forEachIndexed { i,p ->
            cap[i*3]=p.x; cap[i*3+1]=p.y; cap[i*3+2]=p.z
        }
        return Result(positions,updated,cap)
    }

    /** Move only the terminal cap; connecting side walls deform with its boundary. */
    fun moveExtrudedCap(
        topology: MeshTopology,
        originalCap: FloatArray,
        movedCap: FloatArray
    ): Result? {
        if(!topology.isValid() || originalCap.size!=12 || movedCap.size!=12 ||
            originalCap.any { !it.isFinite() } || movedCap.any { !it.isFinite() }) return null
        fun pointKey(x:Float,y:Float,z:Float)=Triple(x.toBits(),y.toBits(),z.toBits())
        val originalKeys=(0..3).map { i -> pointKey(originalCap[i*3],originalCap[i*3+1],originalCap[i*3+2]) }
        val movedPoints=(0..3).map { i -> Vector3(movedCap[i*3],movedCap[i*3+1],movedCap[i*3+2]) }
        if(originalKeys.toSet().size!=4) return null
        val capIndex=topology.faces.indexOfFirst { face ->
            face.vertices.size==4 && face.vertices.map { id ->
                val p=topology.vertices[id]; pointKey(p.x,p.y,p.z)
            }.toSet()==originalKeys.toSet()
        }
        if(capIndex<0) return null
        val movedByOriginal=originalKeys.indices.associate { originalKeys[it] to movedPoints[it] }
        val vertices=topology.vertices.toMutableList()
        topology.faces[capIndex].vertices.forEach { id ->
            val p=vertices[id]
            vertices[id]=movedByOriginal[pointKey(p.x,p.y,p.z)] ?: return null
        }
        val updated=topology.copy(vertices=vertices)
        if(!updated.isValid() || !MeshTopologyIntegrity.inspect(updated).isValidClosedSurface) return null
        val mesh=runCatching { PrimitiveMeshFactory.createFromTopology(updated) }.getOrNull() ?: return null
        val buffer=mesh.positions.duplicate()
        val positions=FloatArray(buffer.remaining()).also { buffer.get(it) }
        if(positions.isEmpty() || positions.size%9!=0) return null
        return Result(positions,updated,movedCap.copyOf())
    }

    private const val EPSILON=0.0001f
}
