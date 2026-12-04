package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3

/**
 * Reconstructs bevel corner boundaries from the adjacency graph of selected
 * edges. Complete cycles are accepted, as are two-arc paths whose endpoints
 * coincide exactly across an un-bevelled coplanar seam. Other partial paths
 * remain incomplete and are never capped with invented geometry.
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

    /**
     * A coplanar seam can leave two selected bevel arcs at a vertex. Their
     * non-shared face endpoints must weld to the same point; only then do the
     * two arcs themselves form a closed boundary without an extra cap.
     */
    private fun twoArcSeamLoop(vertexIndex:Int,arcs:List<Arc>):JunctionLoop? {
        if(arcs.size!=2) return null
        val shared= setOf(arcs[0].firstFace,arcs[0].secondFace)
            .intersect(setOf(arcs[1].firstFace,arcs[1].secondFace))
            .singleOrNull() ?: return null
        val firstEnd=if(arcs[0].firstFace==shared) arcs[0].secondFace else arcs[0].firstFace
        val secondEnd=if(arcs[1].firstFace==shared) arcs[1].secondFace else arcs[1].firstFace
        if(firstEnd==secondEnd) return null
        val first=ordered(arcs[0],firstEnd) ?: return null
        val second=ordered(arcs[1],shared) ?: return null
        if(first.size<2||second.size<2||first.any{!finite(it)}||second.any{!finite(it)}) return null
        if(!close(first.last(),second.first())||!close(second.last(),first.first())) return null
        val boundary=ArrayList<Vector3>()
        first.forEach { point -> if(boundary.isEmpty()||!close(boundary.last(),point)) boundary+=point }
        second.drop(1).forEach { point -> if(boundary.isEmpty()||!close(boundary.last(),point)) boundary+=point }
        if(boundary.size>1&&close(boundary.first(),boundary.last())) boundary.removeAt(boundary.lastIndex)
        if(boundary.size<3||boundary.indices.any{close(boundary[it],boundary[(it+1)%boundary.size])}) return null
        return JunctionLoop(vertexIndex,boundary,listOf(firstEnd,shared,secondEnd))
    }

    private fun loopForVertex(vertexIndex:Int,arcs:List<Arc>):JunctionLoop? {
        if(arcs.size==2) return twoArcSeamLoop(vertexIndex,arcs)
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
            points.forEachIndexed { index,point ->
                if(boundary.isEmpty()||index!=0||!close(boundary.last(),point)) boundary+=point
            }
            used+=nextIndex; incident+=current
            val next=if(arc.firstFace==current) arc.secondFace else arc.firstFace
            previous=nextIndex; current=next
            if(current==start) break
            if(used.size>=arcs.size) return null
        }
        if(used.size!=arcs.size||boundary.size<3) return null
        if(close(boundary.first(),boundary.last())) boundary.removeAt(boundary.lastIndex)
        if(boundary.size<3 || boundary.indices.any { close(boundary[it], boundary[(it + 1) % boundary.size]) }) return null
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
            val loop=loopForVertex(vertex,arcs)
            if(loop==null) incomplete+=vertex else loops+=loop
        }
        return Result(loops.sortedBy{it.vertexIndex},incomplete.sorted())
    }
}
