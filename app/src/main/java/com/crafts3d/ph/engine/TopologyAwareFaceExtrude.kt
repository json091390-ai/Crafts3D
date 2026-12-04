package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import kotlin.math.sqrt

/** Strict quad extrusion that updates render triangles and editable polygon topology together. */
object TopologyAwareFaceExtrude {
    data class Result(val positions: FloatArray, val topology: MeshTopology, val extrudedFace: FloatArray)

    private data class PointKey(val x:Int,val y:Int,val z:Int)
    private fun key(x:Float,y:Float,z:Float)=PointKey(
        kotlin.math.round(x*100000f).toInt(),
        kotlin.math.round(y*100000f).toInt(),
        kotlin.math.round(z*100000f).toInt()
    )
    private fun key(values:FloatArray,index:Int)=key(values[index],values[index+1],values[index+2])
    private fun key(v:com.crafts3d.ph.scene.Vector3)=key(v.x,v.y,v.z)

    fun extrude(source:FloatArray, topology:MeshTopology, selectedFace:FloatArray, distance:Float):Result? {
        if (!topology.isValid() || source.size<18 || source.size%9!=0 ||
            source.any{!it.isFinite()} || selectedFace.size!=12 ||
            selectedFace.any{!it.isFinite()} || !distance.isFinite() || distance<=0f) return null

        val selectedKeys=(0 until 12 step 3).map { key(selectedFace,it) }
        if(selectedKeys.distinct().size!=4) return null
        val faceIndex=topology.faces.indexOfFirst { face ->
            face.vertices.size==4 && face.vertices.map { key(topology.vertices[it]) }.toSet()==selectedKeys.toSet()
        }
        if(faceIndex<0) return null
        val face=topology.faces[faceIndex]
        val original=face.vertices.map { topology.vertices[it] }
        val a=original[0]; val b=original[1]; val c=original[2]
        val ux=b.x-a.x; val uy=b.y-a.y; val uz=b.z-a.z
        val vx=c.x-a.x; val vy=c.y-a.y; val vz=c.z-a.z
        val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
        val length=sqrt(nx*nx+ny*ny+nz*nz)
        if(length<=0.0001f) return null
        val normal=floatArrayOf(nx/length,ny/length,nz/length)

        val selectedSet=selectedKeys.toSet()
        val capTriangles=mutableListOf<Int>()
        for(i in source.indices step 9) {
            val keys=listOf(key(source,i),key(source,i+3),key(source,i+6))
            if(keys.all { it in selectedSet }) capTriangles += i
        }
        // A quad cap must be represented by exactly two non-degenerate triangles
        // covering all four corners. Never delete ambiguous or partial geometry.
        if(capTriangles.size!=2) return null
        val covered=capTriangles.flatMap { i -> listOf(key(source,i),key(source,i+3),key(source,i+6)) }.toSet()
        if(covered!=selectedSet) return null

        val moved=original.map { p ->
            com.crafts3d.ph.scene.Vector3(
                p.x+normal[0]*distance,p.y+normal[1]*distance,p.z+normal[2]*distance
            )
        }
        val out=ArrayList<Float>(source.size+72)
        for(i in source.indices step 9) if(i !in capTriangles) {
            for(j in 0..8) out += source[i+j]
        }
        fun tri(p:List<com.crafts3d.ph.scene.Vector3>,i:Int,j:Int,k:Int) {
            listOf(p[i],p[j],p[k]).forEach { out+=it.x; out+=it.y; out+=it.z }
        }
        // Preserve selected cap winding and create two triangles per quad wall.
        tri(moved,0,1,2); tri(moved,0,2,3)
        for(i in 0..3) {
            val n=(i+1)%4
            tri(original+moved,i,n,n+4)
            tri(original+moved,i,n+4,i+4)
        }

        val vertices=topology.vertices+moved
        val edges=topology.edges.toMutableList()
        val cutEdges=topology.cutEdges.toMutableList()
        fun addCutEdge(x:Int,y:Int) {
            if(cutEdges.none { (it.a==x&&it.b==y)||(it.a==y&&it.b==x) }) cutEdges += MeshEdge(x,y)
        }
        // Keep both permanent boundary loops: the original cut ring and the
        // newly extruded cap ring. The four connecting edges remain regular
        // topology edges and are rendered by the authoritative mesh wireframe.
        for(i in 0..3) {
            addCutEdge(face.vertices[i], face.vertices[(i+1)%4])
        }
        val ids=face.vertices
        val movedIds=(0..3).map { topology.vertices.size+it }
        for(i in 0..3) {
            addCutEdge(movedIds[i], movedIds[(i+1)%4])
        }
        fun addEdge(x:Int,y:Int) {
            if(edges.none { (it.a==x&&it.b==y)||(it.a==y&&it.b==x) }) edges += MeshEdge(x,y)
        }
        for(i in 0..3) {
            addEdge(ids[i],movedIds[i])
            addEdge(movedIds[i],movedIds[(i+1)%4])
        }
        val faces=topology.faces.toMutableList().also { it.removeAt(faceIndex) }
        faces += MeshFace(movedIds)
        for(i in 0..3) {
            val n=(i+1)%4
            faces += MeshFace(listOf(ids[i],ids[n],movedIds[n],movedIds[i]))
        }
        val updated=MeshTopology(vertices,edges,faces,cutEdges)
        if(!updated.isValid()) return null
        val cap=FloatArray(12)
        moved.forEachIndexed { i,p -> cap[i*3]=p.x; cap[i*3+1]=p.y; cap[i*3+2]=p.z }
        return Result(out.toFloatArray(),updated,cap)
    }
    /**
     * Rebuild an extruded preview from its immutable topology while moving only
     * the four cap vertices. The original face and side-wall identities remain
     * stable across drag updates, so callers never accumulate floating-point drift.
     */
    fun moveExtrudedCap(
        topology: MeshTopology,
        originalCap: FloatArray,
        movedCap: FloatArray
    ): Result? {
        if (!topology.isValid() || originalCap.size != 12 || movedCap.size != 12 ||
            originalCap.any { !it.isFinite() } || movedCap.any { !it.isFinite() }
        ) return null

        fun pointKey(x: Float, y: Float, z: Float) =
            Triple(x.toBits(), y.toBits(), z.toBits())
        val originalKeys = (0..3).map { i ->
            pointKey(originalCap[i * 3], originalCap[i * 3 + 1], originalCap[i * 3 + 2])
        }
        val movedPoints = (0..3).map { i ->
            com.crafts3d.ph.scene.Vector3(
                movedCap[i * 3], movedCap[i * 3 + 1], movedCap[i * 3 + 2]
            )
        }
        if (originalKeys.toSet().size != 4 || movedPoints.indices.any { i ->
                (i + 1..3).any { j ->
                    val a = movedPoints[i]
                    val b = movedPoints[j]
                    kotlin.math.abs(a.x - b.x) <= 0.0001f &&
                        kotlin.math.abs(a.y - b.y) <= 0.0001f &&
                        kotlin.math.abs(a.z - b.z) <= 0.0001f
                }
            }
        ) return null

        val capIndex = topology.faces.indexOfFirst { face ->
            face.vertices.size == 4 && face.vertices.map { id ->
                val p = topology.vertices[id]
                pointKey(p.x, p.y, p.z)
            }.toSet() == originalKeys.toSet()
        }
        if (capIndex < 0) return null

        val movedByOriginal = originalKeys.indices.associate { originalKeys[it] to movedPoints[it] }
        val vertices = topology.vertices.toMutableList()
        topology.faces[capIndex].vertices.forEach { id ->
            val p = vertices[id]
            vertices[id] = movedByOriginal[pointKey(p.x, p.y, p.z)] ?: return null
        }
        val updated = topology.copy(vertices = vertices)
        if (!updated.isValid()) return null
        val mesh = runCatching { PrimitiveMeshFactory.createFromTopology(updated) }.getOrNull() ?: return null
        val buffer = mesh.positions.duplicate()
        val positions = FloatArray(buffer.remaining()).also { buffer.get(it) }
        if (positions.isEmpty() || positions.size % 9 != 0) return null
        return Result(positions, updated, movedCap.copyOf())
    }

}
