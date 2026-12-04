package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Commits a face-driven through-cut when the dragged cap passes through one
 * larger, planar, convex target quad. The target quad is split into a four-quad
 * ring; the tunnel walls terminate on the newly-created inner loop.
 *
 * Unsupported, non-planar, non-convex, boundary-touching, or ambiguous cuts
 * deliberately fail closed.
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

    private fun signedArea(points: List<Vector3>, normal: Vector3): Float {
        var area=0f
        points.indices.forEach { i -> area += dot(cross(points[i],points[(i+1)%points.size]),normal) }
        return area
    }

    /** Returns the target face's unit normal only for a planar, strictly convex quad. */
    private fun convexQuadNormal(points: List<Vector3>): Vector3? {
        if(points.size!=4) return null
        val raw=cross(sub(points[1],points[0]),sub(points[2],points[0]))
        val magnitude=length(raw)
        if(!magnitude.isFinite() || magnitude<=EPS) return null
        val normal=mul(raw,1f/magnitude)
        if(points.any { abs(dot(sub(it,points[0]),normal))>EPS }) return null
        for(i in 0..3) {
            val first=sub(points[(i+1)%4],points[i])
            val second=sub(points[(i+2)%4],points[(i+1)%4])
            if(dot(cross(first,second),normal)<=EPS) return null
        }
        return normal
    }

    private fun isStrictlyInsideConvexQuad(point: Vector3, quad: List<Vector3>, normal: Vector3): Boolean {
        for(i in 0..3) {
            val edge=sub(quad[(i+1)%4],quad[i])
            val offset=sub(point,quad[i])
            if(dot(cross(edge,offset),normal)<=EPS) return false
        }
        return true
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

        // Recover the original inset face loop from its four connecting walls.
        val baseForCap=LinkedHashMap<Int,Int>()
        for (capId in capIds) {
            val candidates=walls.flatMap { topology.faces[it].vertices }
                .filter { it!=capId && it !in capIds }.distinct()
                .filter { baseId ->
                    walls.count { wi ->
                        val ids=topology.faces[wi].vertices
                        capId in ids && baseId in ids
                    }==2
                }
            if(candidates.size!=1) return null
            baseForCap[capId]=candidates.single()
        }
        if(baseForCap.values.toSet().size!=4) return null
        val delta=sub(topology.vertices[capIds.first()],topology.vertices[baseForCap.getValue(capIds.first())])
        val distance=length(delta)
        if(!distance.isFinite() || distance<=EPS) return null
        val direction=mul(delta,1f/distance)
        for(capId in capIds) {
            if(!near(sub(topology.vertices[capId],topology.vertices[baseForCap.getValue(capId)]),delta)) return null
        }

        val basePlane=dot(topology.vertices[baseForCap.getValue(capIds.first())],direction)
        val capPlane=dot(topology.vertices[capIds.first()],direction)
        if(capPlane<=basePlane+EPS) return null

        var targetIndex=-1
        var targetHits: Map<Int,Vector3>?=null
        var targetNormal: Vector3?=null
        for(fi in topology.faces.indices) {
            if(fi==capIndex || fi in walls) continue
            val face=topology.faces[fi]
            if(face.vertices.size!=4 || face.vertices.any { it in capIds || it in baseForCap.values }) continue
            val points=face.vertices.map { topology.vertices[it] }
            val normal=convexQuadNormal(points) ?: continue
            if(abs(dot(normal,direction))<0.9999f) continue
            val plane=dot(points[0],direction)
            if(plane<=basePlane+EPS || plane>=capPlane-EPS) continue

            val hits=LinkedHashMap<Int,Vector3>()
            var valid=true
            for(capId in capIds) {
                val origin=topology.vertices[baseForCap.getValue(capId)]
                val denominator=dot(delta,direction)
                if(abs(denominator)<=EPS) { valid=false; break }
                val t=(plane-dot(origin,direction))/denominator
                if(t<=EPS || t>=1f-EPS) { valid=false; break }
                val hit=add(origin,mul(delta,t))
                if(!isStrictlyInsideConvexQuad(hit,points,normal)) { valid=false; break }
                hits[capId]=hit
            }
            if(!valid || hits.size!=4) continue

            val orderedHits=capIds.map { hits.getValue(it) }
            val area=signedArea(orderedHits,normal)
            if(abs(area)<=EPS) continue
            val turns=(0..3).map { i ->
                dot(cross(sub(orderedHits[(i+1)%4],orderedHits[i]),
                    sub(orderedHits[(i+2)%4],orderedHits[(i+1)%4])),normal)
            }
            if(turns.any { abs(it)<=EPS } || !(turns.all { it>EPS } || turns.all { it< -EPS })) continue

            if(targetIndex>=0) return null
            targetIndex=fi
            targetHits=hits
            targetNormal=normal
        }
        if(targetIndex<0) return null
        val hits=targetHits ?: return null
        val normal=targetNormal ?: return null
        val targetFace=topology.faces[targetIndex]

        // Create one target-plane vertex for each cap corner. The inner loop is
        // ordered to match the target face winding, independent of extrusion direction.
        val innerIdByCap=LinkedHashMap<Int,Int>()
        val appended=ArrayList<Vector3>(4)
        capIds.forEach { capId ->
            innerIdByCap[capId]=topology.vertices.size+appended.size
            appended += hits.getValue(capId)
        }
        val capLoopArea=signedArea(capIds.map { hits.getValue(it) },normal)
        if(abs(capLoopArea)<=EPS) return null
        val innerLoop=if(capLoopArea>0f) capIds.map { innerIdByCap.getValue(it) }
            else capIds.asReversed().map { innerIdByCap.getValue(it) }

        // Replace the cap edge of each tunnel wall with its exact projected target edge.
        val removed=setOf(capIndex,targetIndex)
        val outputFaces=topology.faces.mapIndexedNotNull { i, face ->
            when {
                i in removed -> null
                i in walls -> MeshFace(face.vertices.map { innerIdByCap[it] ?: it })
                else -> face
            }
        }.toMutableList()
        for(i in 0..3) {
            val next=(i+1)%4
            outputFaces += MeshFace(listOf(
                targetFace.vertices[i], targetFace.vertices[next], innerLoop[next], innerLoop[i]
            ))
        }

        val usedIds=outputFaces.flatMap { it.vertices }.toSortedSet()
        val remap=usedIds.withIndex().associate { it.value to it.index }
        val compactVertices=(topology.vertices+appended).let { all -> usedIds.map { all[it] } }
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
        // The newly-created inner loop is the visible boundary of the through-hole.
        innerLoop.indices.forEach { i ->
            val a=remap[innerLoop[i]] ?: return null
            val b=remap[innerLoop[(i+1)%4]] ?: return null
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
