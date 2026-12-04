package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.sqrt

/**
 * Reconstructs bevel corner boundaries from the adjacency graph of selected
 * edges. Complete cycles are accepted. Open paths are accepted only when
 * their endpoint faces share a real coplanar seam at this vertex and the
 * bevel-offset endpoints coincide exactly; no tunnel cap is inferred.
 */
object MeshBevelJunctionBuilder {
    data class JunctionLoop(
        val vertexIndex: Int,
        val boundary: List<Vector3>,
        val incidentFaceIndices: List<Int>
    )
    data class Result(
        val loops: List<JunctionLoop>,
        val incompleteVertexIndices: List<Int>
    )
    private data class Arc(val firstFace:Int,val secondFace:Int,val points:List<Vector3>)
    private data class EdgeKey(val low:Int,val high:Int)
    private fun key(a:Int,b:Int)=EdgeKey(minOf(a,b),maxOf(a,b))
    private fun distanceSquared(a:Vector3,b:Vector3):Float {
        val x=a.x-b.x; val y=a.y-b.y; val z=a.z-b.z
        return x*x+y*y+z*z
    }
    private fun close(a:Vector3,b:Vector3)=distanceSquared(a,b)<=0.00000001f
    private fun finite(p:Vector3)=p.x.isFinite()&&p.y.isFinite()&&p.z.isFinite()

    private fun ordered(arc:Arc,fromFace:Int):List<Vector3>? = when(fromFace) {
        arc.firstFace -> arc.points
        arc.secondFace -> arc.points.asReversed()
        else -> null
    }

    private fun faceNormal(topology:MeshTopology,faceIndex:Int):Vector3? {
        val face=topology.faces.getOrNull(faceIndex)?:return null
        var nx=0f; var ny=0f; var nz=0f
        face.vertices.indices.forEach { i ->
            val a=topology.vertices[face.vertices[i]]
            val b=topology.vertices[face.vertices[(i+1)%face.vertices.size]]
            nx+=(a.y-b.y)*(a.z+b.z)
            ny+=(a.z-b.z)*(a.x+b.x)
            nz+=(a.x-b.x)*(a.y+b.y)
        }
        val length=sqrt(nx*nx+ny*ny+nz*nz)
        if(!length.isFinite()||length<=0.00001f) return null
        return Vector3(nx/length,ny/length,nz/length)
    }

    /** Endpoint faces must share an actual edge containing this vertex. */
    private fun shareCoplanarSeam(
        topology:MeshTopology,vertexIndex:Int,firstFace:Int,secondFace:Int
    ):Boolean {
        val first=topology.faces.getOrNull(firstFace)?:return false
        val second=topology.faces.getOrNull(secondFace)?:return false
        val firstEdges=first.vertices.indices.map { i ->
            key(first.vertices[i],first.vertices[(i+1)%first.vertices.size])
        }.toSet()
        val sharesVertexEdge=second.vertices.indices.any { i ->
            val a=second.vertices[i]
            val b=second.vertices[(i+1)%second.vertices.size]
            vertexIndex in listOf(a,b) && key(a,b) in firstEdges
        }
        if(!sharesVertexEdge) return false
        val a=faceNormal(topology,firstFace)?:return false
        val b=faceNormal(topology,secondFace)?:return false
        val cosine=a.x*b.x+a.y*b.y+a.z*b.z
        return cosine.isFinite()&&cosine>=0.99999f
    }

    /**
     * Walks a degree-two path of bevel arcs. Its two endpoint faces must meet
     * along an un-bevelled coplanar seam, and the two offset endpoints must
     * coincide. This closes only the local corner boundary, never a bore.
     */
    private fun coplanarSeamPathLoop(
        topology:MeshTopology,vertexIndex:Int,arcs:List<Arc>
    ):JunctionLoop? {
        if(arcs.size<2) return null
        val byFace=HashMap<Int,MutableList<Int>>()
        arcs.forEachIndexed { i,arc ->
            byFace.getOrPut(arc.firstFace){mutableListOf()}.add(i)
            byFace.getOrPut(arc.secondFace){mutableListOf()}.add(i)
        }
        if(byFace.values.any{it.size !in 1..2}) return null
        val endpoints=byFace.filterValues{it.size==1}.keys.toList()
        if(endpoints.size!=2||!shareCoplanarSeam(topology,vertexIndex,endpoints[0],endpoints[1])) return null

        val used=HashSet<Int>()
        val boundary=ArrayList<Vector3>()
        val incident=ArrayList<Int>()
        var current=endpoints[0]
        var previousArc=-1
        while(true) {
            val nextArc=(byFace[current]?:return null)
                .firstOrNull{it!=previousArc&&it !in used}?:break
            val arc=arcs[nextArc]
            val points=ordered(arc,current)?:return null
            if(points.size<2||points.any{!finite(it)}) return null
            points.forEach { point ->
                if(boundary.isEmpty()||!close(boundary.last(),point)) boundary+=point
            }
            used+=nextArc
            incident+=current
            current=if(arc.firstFace==current) arc.secondFace else arc.firstFace
            previousArc=nextArc
            if(current==endpoints[1]) break
            if(used.size>=arcs.size) return null
        }
        if(current!=endpoints[1]||used.size!=arcs.size||boundary.size<3) return null
        if(!close(boundary.first(),boundary.last())) return null
        boundary.removeAt(boundary.lastIndex)
        if(boundary.size<3||boundary.indices.any{close(boundary[it],boundary[(it+1)%boundary.size])}) return null
        incident+=endpoints[1]
        return JunctionLoop(vertexIndex,boundary,incident.distinct())
    }

    private fun completeCycleLoop(vertexIndex:Int,arcs:List<Arc>):JunctionLoop? {
        if(arcs.size<3||arcs.any{it.points.size<2}) return null
        val byFace=HashMap<Int,MutableList<Int>>()
        arcs.forEachIndexed { i,arc ->
            byFace.getOrPut(arc.firstFace){mutableListOf()}.add(i)
            byFace.getOrPut(arc.secondFace){mutableListOf()}.add(i)
        }
        if(byFace.values.any{it.size!=2}) return null
        val used=HashSet<Int>(); val boundary=ArrayList<Vector3>(); val incident=ArrayList<Int>()
        val start=arcs.first().firstFace
        var current=start; var previous=-1
        while(true) {
            val nextIndex=(byFace[current]?:return null).firstOrNull{it!=previous&&it !in used}?:return null
            val arc=arcs[nextIndex]
            val points=ordered(arc,current)?:return null
            if(points.any{!finite(it)}) return null
            points.forEach { point ->
                if(boundary.isEmpty()||!close(boundary.last(),point)) boundary+=point
            }
            used+=nextIndex; incident+=current
            current=if(arc.firstFace==current) arc.secondFace else arc.firstFace
            previous=nextIndex
            if(current==start) break
            if(used.size>=arcs.size) return null
        }
        if(used.size!=arcs.size||boundary.size<3) return null
        if(close(boundary.first(),boundary.last())) boundary.removeAt(boundary.lastIndex)
        if(boundary.size<3||boundary.indices.any{close(boundary[it],boundary[(it+1)%boundary.size])}) return null
        return JunctionLoop(vertexIndex,boundary,incident.distinct())
    }

    fun build(topology:MeshTopology,profiles:List<MeshBevelProfileBuilder.EdgeProfile>):Result? {
        if(!topology.isValid()||profiles.isEmpty()) return null
        val adjacentByEdge=HashMap<EdgeKey,MutableSet<Int>>()
        topology.faces.forEachIndexed { faceIndex,face ->
            face.vertices.indices.forEach { i ->
                val a=face.vertices[i]; val b=face.vertices[(i+1)%face.vertices.size]
                adjacentByEdge.getOrPut(key(a,b)){linkedSetOf()}.add(faceIndex)
            }
        }
        val arcsByVertex=HashMap<Int,MutableList<Arc>>()
        val seenEdges=HashSet<EdgeKey>()
        profiles.forEach { profile ->
            val edge=profile.edge
            if(edge.a !in topology.vertices.indices||edge.b !in topology.vertices.indices||edge.a==edge.b||
                profile.firstFaceIndex !in topology.faces.indices||profile.secondFaceIndex !in topology.faces.indices||
                profile.firstFaceIndex==profile.secondFaceIndex||profile.pointsAtA.size<2||
                profile.pointsAtA.size!=profile.pointsAtB.size||
                profile.pointsAtA.any{!finite(it)}||profile.pointsAtB.any{!finite(it)}) return null
            val edgeKey=key(edge.a,edge.b)
            val adjacent=adjacentByEdge[edgeKey]?:return null
            if(adjacent.size!=2||adjacent!=setOf(profile.firstFaceIndex,profile.secondFaceIndex)||
                !seenEdges.add(edgeKey)||topology.edges.none{key(it.a,it.b)==edgeKey}) return null
            arcsByVertex.getOrPut(edge.a){mutableListOf()}.add(Arc(profile.firstFaceIndex,profile.secondFaceIndex,profile.pointsAtA))
            arcsByVertex.getOrPut(edge.b){mutableListOf()}.add(Arc(profile.firstFaceIndex,profile.secondFaceIndex,profile.pointsAtB))
        }
        val loops=ArrayList<JunctionLoop>(); val incomplete=ArrayList<Int>()
        arcsByVertex.forEach { (vertex,arcs) ->
            val loop=completeCycleLoop(vertex,arcs)
                ?:coplanarSeamPathLoop(topology,vertex,arcs)
            if(loop==null) incomplete+=vertex else loops+=loop
        }
        return Result(loops.sortedBy{it.vertexIndex},incomplete.sorted())
    }
}
