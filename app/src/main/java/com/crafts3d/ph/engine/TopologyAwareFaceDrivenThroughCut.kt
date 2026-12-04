package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Commits a face-driven through-cut for a congruent, parallel target quad.
 * Smaller, rotated, non-planar, or ambiguous intersections deliberately fail closed.
 */
object TopologyAwareFaceDrivenThroughCut {
    data class Result(val positions: FloatArray, val topology: MeshTopology, val targetFaceIndex: Int)

    private fun sub(a: Vector3, b: Vector3) = Vector3(a.x-b.x, a.y-b.y, a.z-b.z)
    private fun add(a: Vector3, b: Vector3) = Vector3(a.x+b.x, a.y+b.y, a.z+b.z)
    private fun mul(a: Vector3, s: Float) = Vector3(a.x*s, a.y*s, a.z*s)
    private fun dot(a: Vector3, b: Vector3) = a.x*b.x+a.y*b.y+a.z*b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(a.y*b.z-a.z*b.y, a.z*b.x-a.x*b.z, a.x*b.y-a.y*b.x)
    private fun length(a: Vector3) = sqrt(dot(a,a))
    private fun near(a: Vector3,b: Vector3) = length(sub(a,b)) <= EPS
    private fun edgeKey(a:Int,b:Int):Long {
        val lo=minOf(a,b); val hi=maxOf(a,b)
        return (lo.toLong() shl 32) or (hi.toLong() and 0xffffffffL)
    }

    fun commit(topology: MeshTopology, extrudedCap: FloatArray): Result? {
        if (!topology.isValid() || extrudedCap.size != 12 || extrudedCap.any { !it.isFinite() }) return null
        val capPoints=(0..3).map { i -> Vector3(extrudedCap[i*3],extrudedCap[i*3+1],extrudedCap[i*3+2]) }
        if (capPoints.indices.any { i -> (i+1..3).any { j -> near(capPoints[i],capPoints[j]) } }) return null
        val capKeys=capPoints.map { Triple(it.x.toBits(),it.y.toBits(),it.z.toBits()) }.toSet()
        val capIndex=topology.faces.indexOfFirst { f ->
            f.vertices.size==4 && f.vertices.map { v ->
                val p=topology.vertices[v]; Triple(p.x.toBits(),p.y.toBits(),p.z.toBits())
            }.toSet()==capKeys
        }
        if (capIndex<0) return null
        val capIds=topology.faces[capIndex].vertices
        val walls=topology.faces.indices.filter { i ->
            if (i==capIndex) false else {
                val ids=topology.faces[i].vertices
                ids.size==4 && ids.count { it in capIds }==2
            }
        }
        if (walls.size!=4) return null
        val capEdges=capIds.indices.map { edgeKey(capIds[it],capIds[(it+1)%4]) }.toSet()
        val wallCapEdges=walls.mapNotNull { i ->
            val pair=topology.faces[i].vertices.filter { it in capIds }
            if(pair.size==2) edgeKey(pair[0],pair[1]) else null
        }.toSet()
        if(wallCapEdges!=capEdges) return null

        // Recover the original loop from the four connecting side walls.
        val baseForCap=LinkedHashMap<Int,Int>()
        for (capId in capIds) {
            val adjacent=walls.flatMap { topology.faces[it].vertices }.filter { it!=capId && it !in capIds }
            val candidates=adjacent.distinct().filter { baseId ->
                walls.any { wi ->
                    val ids=topology.faces[wi].vertices
                    capId in ids && baseId in ids && ids.size==4
                }
            }
            // Each cap corner belongs to two walls; their shared non-cap vertex is its base corner.
            val exact=candidates.filter { baseId ->
                val sharedWalls=walls.filter { wi ->
                    val ids=topology.faces[wi].vertices
                    capId in ids && baseId in ids
                }
                sharedWalls.size==2 && sharedWalls.all { wi ->
                    topology.faces[wi].vertices.count { it in capIds }==2
                }
            }
            if(exact.size!=1) return null
            baseForCap[capId]=exact.single()
        }
        if(baseForCap.values.toSet().size!=4) return null
        val delta=sub(topology.vertices[capIds.first()],topology.vertices[baseForCap.getValue(capIds.first())])
        val distance=length(delta)
        if(distance<=EPS) return null
        val direction=mul(delta,1f/distance)
        for(capId in capIds) {
            if(!near(sub(topology.vertices[capId],topology.vertices[baseForCap.getValue(capId)]),delta)) return null
        }

        val baseIds=baseForCap.values.toSet()
        val capPlane=dot(topology.vertices[capIds.first()],direction)
        val basePlane=dot(topology.vertices[baseForCap.getValue(capIds.first())],direction)
        if(capPlane<=basePlane+EPS) return null

        var targetIndex=-1
        var capToTarget:Map<Int,Int>?=null
        for(fi in topology.faces.indices) {
            if(fi==capIndex || fi in walls) continue
            val face=topology.faces[fi]
            if(face.vertices.size!=4 || face.vertices.any { it in capIds || it in baseIds }) continue
            val pts=face.vertices.map { topology.vertices[it] }
            val n=cross(sub(pts[1],pts[0]),sub(pts[2],pts[0]))
            val nl=length(n)
            if(nl<=EPS || abs(dot(mul(n,1f/nl),direction))<0.9999f) continue
            val plane=dot(pts[0],direction)
            if(plane<=basePlane+EPS || plane>=capPlane-EPS) continue
            val mapped=LinkedHashMap<Int,Int>()
            var valid=true
            for(capId in capIds) {
                val origin=topology.vertices[baseForCap.getValue(capId)]
                val t=(plane-dot(origin,direction))/dot(delta,direction)
                val hit=add(origin,mul(delta,t))
                val matches=face.vertices.filter { near(topology.vertices[it],hit) }
                if(matches.size!=1) { valid=false; break }
                mapped[capId]=matches.single()
            }
            if(valid && mapped.values.toSet().size==4) {
                if(targetIndex>=0) return null
                targetIndex=fi; capToTarget=mapped
            }
        }
        if(targetIndex<0) return null
        val mapping=capToTarget ?: return null

        // Replace the cap edge of each tunnel wall with the exact target perimeter.
        val removed=setOf(capIndex,targetIndex)
        val outputFaces=topology.faces.mapIndexedNotNull { i, face ->
            when {
                i in removed -> null
                i in walls -> MeshFace(face.vertices.map { mapping[it] ?: it })
                else -> face
            }
        }
        // Compact the vertex table so the removed cap cannot leave orphan vertices.
        val usedIds=outputFaces.flatMap { it.vertices }.toSortedSet()
        val remap=usedIds.withIndex().associate { it.value to it.index }
        val compactVertices=usedIds.map { topology.vertices[it] }
        val compactFaces=outputFaces.map { face -> MeshFace(face.vertices.map { remap.getValue(it) }) }
        val pairs=linkedSetOf<Pair<Int,Int>>()
        compactFaces.forEach { f -> f.vertices.indices.forEach { i ->
            val a=f.vertices[i]; val b=f.vertices[(i+1)%f.vertices.size]
            pairs += if(a<b) a to b else b to a
        } }
        val edges=pairs.map { MeshEdge(it.first,it.second) }
        val edgeKeys=pairs.map { edgeKey(it.first,it.second) }.toSet()
        val cuts=topology.cutEdges.mapNotNull { e ->
            val a=remap[e.a] ?: return@mapNotNull null
            val b=remap[e.b] ?: return@mapNotNull null
            if(edgeKey(a,b) in edgeKeys) MeshEdge(a,b) else null
        }.toMutableList()
        val target=topology.faces[targetIndex]
        target.vertices.indices.forEach { i ->
            val a=remap[target.vertices[i]] ?: return null
            val b=remap[target.vertices[(i+1)%target.vertices.size]] ?: return null
            if(cuts.none { edgeKey(it.a,it.b)==edgeKey(a,b) }) cuts += MeshEdge(a,b)
        }
        val updated=MeshTopology(
            vertices=compactVertices, edges=edges, faces=compactFaces, cutEdges=cuts,
            subdivisionEdges=topology.subdivisionEdges.mapNotNull { e ->
                val a=remap[e.a] ?: return@mapNotNull null
                val b=remap[e.b] ?: return@mapNotNull null
                if(edgeKey(a,b) in edgeKeys) MeshEdge(a,b) else null
            },
            subdivisionLevel=topology.subdivisionLevel
        )
        if(!updated.isValid() || !MeshTopologyIntegrity.inspect(updated).isValidClosedSurface) return null
        val mesh=runCatching { PrimitiveMeshFactory.createFromTopology(updated) }.getOrNull() ?: return null
        val buffer=mesh.positions.duplicate()
        val positions=FloatArray(buffer.remaining()).also { buffer.get(it) }
        if(positions.isEmpty() || positions.size%9!=0) return null
        return Result(positions,updated,targetIndex)
    }

    private const val EPS=0.0001f
}
