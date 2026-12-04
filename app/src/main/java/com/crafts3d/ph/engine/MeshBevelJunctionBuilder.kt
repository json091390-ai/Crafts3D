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
        val incidentFaceIndices: List<Int>,
        /** Explicitly matched endpoints that must share one welded vertex. */
        val weldAliases: List<Pair<Vector3, Vector3>> = emptyList()
    )
    data class Result(
        val loops: List<JunctionLoop>,
        val incompleteVertexIndices: List<Int>
    )
    private data class Arc(val firstFace:Int,val secondFace:Int,val points:List<Vector3>)
    private data class SeamCycleResult(val loop:JunctionLoop?, val redundantProfile:Boolean=false)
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
        return cosine.isFinite()&&kotlin.math.abs(cosine)>=0.99999f
    }

    /**
     * Closes disconnected bevel-arc components only through verified coplanar
     * seams whose two offset endpoints coincide. This supports extruded corners
     * where two bevel arcs are separated by two coplanar side-wall seams.
     */
    private fun coplanarSeamCycleLoop(
        topology:MeshTopology,vertexIndex:Int,arcs:List<Arc>
    ):SeamCycleResult? {
        if(arcs.size<2) return null
        data class Link(val toFace:Int,val arcIndex:Int?,val id:Int)
        val links=HashMap<Int,MutableList<Link>>()
        val endpointPoint=HashMap<Int,Vector3>()
        var nextLinkId=0
        arcs.forEachIndexed { index,arc ->
            if(arc.points.size<2||arc.points.any{!finite(it)}) return null
            val id=nextLinkId++
            links.getOrPut(arc.firstFace){mutableListOf()}
                .add(Link(arc.secondFace,index,id))
            links.getOrPut(arc.secondFace){mutableListOf()}
                .add(Link(arc.firstFace,index,id))
            endpointPoint[arc.firstFace]=arc.points.first()
            endpointPoint[arc.secondFace]=arc.points.last()
        }
        val degrees=links.mapValues { it.value.size }.toSortedMap()
        println("BEVEL_CYCLE_STAGE vertex=$vertexIndex stage=graph arcs=${arcs.size} degrees=$degrees")
        if(links.values.any{it.size !in 1..2}) {
            println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=graph-degree-invalid degrees=$degrees")
            return null
        }
        val endpoints=links.filterValues{it.size==1}.keys.sorted()
        println("BEVEL_CYCLE_STAGE vertex=$vertexIndex stage=endpoints faces=$endpoints count=${endpoints.size}")
        if(endpoints.size<2||endpoints.size%2!=0) {
            println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=endpoint-count-invalid faces=$endpoints")
            return null
        }

        val candidates=HashMap<Int,List<Int>>()
        endpoints.forEach { face ->
            val point=endpointPoint[face]?:run {
                println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=missing-endpoint-point face=$face")
                return null
            }
            val matches=endpoints.filter { other ->
                other!=face &&
                    shareCoplanarSeam(topology,vertexIndex,face,other) &&
                    endpointPoint[other]?.let{close(point,it)}==true
            }
            println("BEVEL_CYCLE_STAGE vertex=$vertexIndex stage=seam-match face=$face candidates=$matches")
            if(matches.size!=1) {
                val seamCandidates=endpoints.filter { other ->
                    other!=face && shareCoplanarSeam(topology,vertexIndex,face,other)
                }
                println("BEVEL_SEAM_DIAG vertex=$vertexIndex face=$face point=${point.x},${point.y},${point.z} endpoints=$endpoints seamCandidates=$seamCandidates matches=$matches")
                return null
            }
            candidates[face]=matches
        }
        println("BEVEL_CYCLE_STAGE vertex=$vertexIndex stage=all-seam-matches candidates=$candidates")
        val paired=HashSet<Int>()
        endpoints.forEach { face ->
            if(face in paired) return@forEach
            val other=candidates[face]?.singleOrNull()?:run {
                println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=missing-pair face=$face")
                return null
            }
            if(candidates[other]?.singleOrNull()!=face||!paired.add(face)||!paired.add(other)) {
                println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=nonreciprocal-or-duplicate-pair face=$face other=$other paired=$paired")
                return null
            }
            val id=nextLinkId++
            links.getOrPut(face){mutableListOf()}.add(Link(other,null,id))
            links.getOrPut(other){mutableListOf()}.add(Link(face,null,id))
        }
        val pairedDegrees=links.mapValues { it.value.size }.toSortedMap()
        println("BEVEL_CYCLE_STAGE vertex=$vertexIndex stage=paired-graph paired=$paired endpoints=${endpoints.size} degrees=$pairedDegrees")
        if(paired.size!=endpoints.size||links.values.any{it.size!=2}) {
            println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=paired-graph-invalid paired=$paired endpoints=$endpoints degrees=$pairedDegrees")
            return null
        }

        val startFace=links.keys.minOrNull()?:return null
        var current=startFace
        var previousLink=-1
        val used=HashSet<Int>()
        val boundary=ArrayList<Vector3>()
        val incident=ArrayList<Int>()
        var redundantProfile=false
        while(true) {
            val currentLinks=links[current]?:run {
                println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-missing-current-links current=$current")
                return null
            }
            val link=currentLinks.firstOrNull{it.id!=previousLink&&it.id !in used}?:break
            if(link.arcIndex!=null) {
                val points=ordered(arcs[link.arcIndex],current)?:run {
                    println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-arc-order current=$current arc=${link.arcIndex}")
                    return null
                }
                if(points.size<2||points.any{!finite(it)}) {
                    println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-arc-invalid current=$current arc=${link.arcIndex} points=${points.size}")
                    return null
                }
                // Two distinct bevel arcs can describe the exact same corner
                // profile in opposite traversal directions (common at an
                // extruded coplanar seam). In that case the second arc closes
                // the existing polygon; replaying its interior points creates
                // a repeated midpoint and a zero-area junction.
                val closesExistingProfile = boundary.size >= 2 &&
                    points.size == boundary.size &&
                    close(points.first(), boundary.last()) &&
                    close(points.last(), boundary.first()) &&
                    points.indices.all { index ->
                        close(points[index], boundary[boundary.lastIndex - index])
                    }
                if (closesExistingProfile) {
                    // Both arcs describe the same bevel profile in reverse.
                    // This is a coplanar seam, not a missing corner surface.
                    // Mark it as resolved without emitting a zero-area/extra face.
                    redundantProfile=true
                    boundary += points.last()
                } else {
                    points.forEach { point ->
                        if(boundary.isEmpty()||!close(boundary.last(),point)) boundary+=point
                    }
                }
            } else {
                val here=endpointPoint[current]?:run {
                    println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-seam-missing-here current=$current to=${link.toFace}")
                    return null
                }
                val there=endpointPoint[link.toFace]?:run {
                    println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-seam-missing-there current=$current to=${link.toFace}")
                    return null
                }
                if(boundary.isEmpty()||!close(boundary.last(),here)||!close(here,there)) {
                    println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-seam-disconnected current=$current to=${link.toFace} boundaryLast=${boundary.lastOrNull()} here=$here there=$there")
                    return null
                }
            }
            used+=link.id
            incident+=current
            current=link.toFace
            previousLink=link.id
            if(current==startFace) break
            if(used.size>=nextLinkId) {
                println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-used-all-before-close current=$current start=$startFace used=${used.size}/$nextLinkId")
                return null
            }
        }
        println("BEVEL_CYCLE_STAGE vertex=$vertexIndex stage=walk current=$current start=$startFace used=${used.size}/$nextLinkId boundary=${boundary.size}")
        if(current!=startFace||used.size!=nextLinkId||boundary.size<3) {
            println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=walk-incomplete")
            return null
        }
        if(!close(boundary.first(),boundary.last())) {
            println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=boundary-not-closed first=${boundary.first()} last=${boundary.last()}")
            return null
        }
        boundary.removeAt(boundary.lastIndex)
        val repeatedPoints = boundary.indices.flatMap { first ->
            (first + 1 until boundary.size).mapNotNull { second ->
                if (close(boundary[first], boundary[second])) {
                    "$first:$second@${boundary[first].x},${boundary[first].y},${boundary[first].z}"
                } else null
            }
        }
        if (repeatedPoints.isNotEmpty()) {
            val arcDetails = arcs.mapIndexed { index, arc ->
                val points = arc.points.joinToString(";") { "${it.x},${it.y},${it.z}" }
                "$index:${arc.firstFace}->${arc.secondFace}[$points]"
            }
            println("BEVEL_CYCLE_REPEATED_POINT vertex=$vertexIndex pairs=$repeatedPoints boundary=${boundary.map { "${it.x},${it.y},${it.z}" }} arcs=$arcDetails")
        }
        if(boundary.size<3||boundary.indices.any{close(boundary[it],boundary[(it+1)%boundary.size])}) {
            println("BEVEL_CYCLE_REJECT vertex=$vertexIndex stage=boundary-degenerate size=${boundary.size}")
            return null
        }
        if (redundantProfile) {
            println("BEVEL_CYCLE_RESOLVED vertex=$vertexIndex reason=duplicate-reversed-profile no-junction-face=true")
            return SeamCycleResult(null, redundantProfile=true)
        }
        println("BEVEL_CYCLE_ACCEPT vertex=$vertexIndex boundary=${boundary.size} faces=${incident.distinct()}")
        return SeamCycleResult(JunctionLoop(vertexIndex,boundary,incident.distinct()))
    }

    /**
     * Builds the corner patch for exactly two selected edges meeting at a
     * manifold vertex. Their bevel arcs share one source face; the remaining
     * endpoint faces must meet along the unselected source edge at this vertex.
     * The patch boundary follows arc A, the original corner, then arc B in
     * reverse. This closes the corner without inventing a coplanar seam.
     */
    private fun twoArcCornerLoop(
        topology:MeshTopology,vertexIndex:Int,arcs:List<Arc>
    ):JunctionLoop? {
        if(arcs.size!=2||arcs.any{it.points.size<2||it.points.any{p->!finite(p)}}) return null
        val sharedFaces=setOf(arcs[0].firstFace,arcs[0].secondFace)
            .intersect(setOf(arcs[1].firstFace,arcs[1].secondFace))
        val original=topology.vertices.getOrNull(vertexIndex)?:return null
        val boundary=ArrayList<Vector3>()
        val incident:List<Int>
        val weldAliases=ArrayList<Pair<Vector3,Vector3>>()

        if(sharedFaces.size==1) {
            val commonFace=sharedFaces.single()
            val outerFaceA=if(arcs[0].firstFace==commonFace) arcs[0].secondFace else arcs[0].firstFace
            val outerFaceB=if(arcs[1].firstFace==commonFace) arcs[1].secondFace else arcs[1].firstFace
            if(outerFaceA==outerFaceB) return null
            val faceA=topology.faces.getOrNull(outerFaceA)?:return null
            val faceB=topology.faces.getOrNull(outerFaceB)?:return null
            if(vertexIndex !in faceA.vertices||vertexIndex !in faceB.vertices) return null
            val first=ordered(arcs[0],commonFace)?:return null
            val second=ordered(arcs[1],outerFaceB)?:return null
            if(first.size<2||second.size<2||!close(first.first(),second.last())) return null
            first.forEach { if(boundary.isEmpty()||!close(boundary.last(),it)) boundary+=it }
            if(!close(boundary.last(),original)) boundary+=original
            second.forEach { if(boundary.isEmpty()||!close(boundary.last(),it)) boundary+=it }
            incident=listOf(commonFace,outerFaceA,outerFaceB)
        } else if(sharedFaces.isEmpty() && topology.cutEdges.isEmpty()) {
            data class Endpoint(val arcIndex:Int,val face:Int,val point:Vector3)
            val endpoints=arcs.flatMapIndexed { index,arc ->
                listOf(Endpoint(index,arc.firstFace,arc.points.first()),
                    Endpoint(index,arc.secondFace,arc.points.last()))
            }
            val matches=endpoints.flatMapIndexed { index,a ->
                endpoints.drop(index+1).filter { b ->
                    a.arcIndex!=b.arcIndex&&
                        shareCoplanarSeam(topology,vertexIndex,a.face,b.face)&&
                        close(a.point,b.point)
                }.map { b -> a to b }
            }
            if(matches.size!=1) return null
            val (matchA,matchB)=matches.single()
            val unmatchedA=endpoints.singleOrNull { it.arcIndex==matchA.arcIndex&&it.face!=matchA.face }?:return null
            val unmatchedB=endpoints.singleOrNull { it.arcIndex==matchB.arcIndex&&it.face!=matchB.face }?:return null
            val faceA=topology.faces.getOrNull(unmatchedA.face)?:return null
            val faceB=topology.faces.getOrNull(unmatchedB.face)?:return null
            if(vertexIndex !in faceA.vertices||vertexIndex !in faceB.vertices) return null

            // Traverse arc A from the matched coplanar seam toward its unmatched
            // face, then the original corner, then arc B back to the matched seam.
            val first=ordered(arcs[matchA.arcIndex],matchA.face)?:return null
            val second=ordered(arcs[matchB.arcIndex],unmatchedB.face)?:return null
            if(first.size<2||second.size<2||!close(first.first(),second.last())) return null
            weldAliases += first.first() to second.last()
            first.forEach { if(boundary.isEmpty()||!close(boundary.last(),it)) boundary+=it }
            // The unmatched faces share one unselected source edge at
            // this corner. Its far endpoint remains part of both face patches,
            // so the corner patch must follow that real edge endpoint rather
            // than bridge the two offset points directly.
            val unmatchedFaceA=topology.faces[unmatchedA.face]
            val unmatchedFaceB=topology.faces[unmatchedB.face]
            val sharedEdgeEnds=unmatchedFaceA.vertices.indices.mapNotNull { i ->
                val a=unmatchedFaceA.vertices[i]
                val b=unmatchedFaceA.vertices[(i+1)%unmatchedFaceA.vertices.size]
                if(vertexIndex !in listOf(a,b)) null
                else if(unmatchedFaceB.vertices.indices.any { j ->
                    val c=unmatchedFaceB.vertices[j]
                    val d=unmatchedFaceB.vertices[(j+1)%unmatchedFaceB.vertices.size]
                    (a==c&&b==d)||(a==d&&b==c)
                }) if(a==vertexIndex) b else a else null
            }.distinct()
            if(sharedEdgeEnds.size!=1) return null
            val farEndpoint=topology.vertices.getOrNull(sharedEdgeEnds.single())?:return null
            if(!finite(farEndpoint)) return null
            if(!close(boundary.last(),farEndpoint)) boundary+=farEndpoint
            second.forEach { if(boundary.isEmpty()||!close(boundary.last(),it)) boundary+=it }
            incident=listOf(matchA.face,unmatchedA.face,unmatchedB.face,matchB.face)
            println("BEVEL_TWO_ARC_ACCEPT vertex=$vertexIndex match=${matchA.face}/${matchB.face} unmatched=${unmatchedA.face}/${unmatchedB.face} first=${first.first()} secondLast=${second.last()} boundary=$boundary aliases=$weldAliases")
        } else return null

        if(boundary.size>1&&close(boundary.first(),boundary.last())) boundary.removeAt(boundary.lastIndex)
        if(boundary.size<3||boundary.any{!finite(it)}||
            boundary.indices.any { i -> (i+1 until boundary.size).any { j -> close(boundary[i],boundary[j]) } }
        ) return null
        val origin=boundary.first()
        var areaTwice=0f
        for(i in 1 until boundary.lastIndex) {
            val a=boundary[i]; val b=boundary[i+1]
            val ux=a.x-origin.x; val uy=a.y-origin.y; val uz=a.z-origin.z
            val vx=b.x-origin.x; val vy=b.y-origin.y; val vz=b.z-origin.z
            val nx=uy*vz-uz*vy; val ny=uz*vx-ux*vz; val nz=ux*vy-uy*vx
            areaTwice+=sqrt(nx*nx+ny*ny+nz*nz)
        }
        if(!areaTwice.isFinite()||areaTwice<=0.000001f) return null
        return JunctionLoop(vertexIndex,boundary,incident.distinct(),weldAliases)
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
            if (arcs.size == 1) {
                // A single selected edge ends at a source vertex. The endpoint
                // transition must follow every sampled bevel-arc segment before
                // returning to the original vertex; using only the two arc
                // endpoints creates a long chord that cannot stitch to the
                // segmented bevel strip.
                val arc = arcs.single()
                val boundary = arc.points.toMutableList()
                val original = topology.vertices[vertex]
                if (boundary.size >= 2 && close(boundary.last(), original)) {
                    boundary.removeAt(boundary.lastIndex)
                }
                boundary += original
                var areaTwice = 0f
                if (boundary.size >= 3 && boundary.all { finite(it) } &&
                    boundary.indices.all { i ->
                        (i + 1 until boundary.size).all { j -> !close(boundary[i], boundary[j]) }
                    }
                ) {
                    val origin = boundary.first()
                    for (i in 1 until boundary.lastIndex) {
                        val a = boundary[i]
                        val b = boundary[i + 1]
                        val ux = a.x - origin.x; val uy = a.y - origin.y; val uz = a.z - origin.z
                        val vx = b.x - origin.x; val vy = b.y - origin.y; val vz = b.z - origin.z
                        val nx = uy * vz - uz * vy
                        val ny = uz * vx - ux * vz
                        val nz = ux * vy - uy * vx
                        areaTwice += sqrt(nx * nx + ny * ny + nz * nz)
                    }
                }
                if (boundary.size >= 3 && areaTwice.isFinite() && areaTwice > 0.000001f) {
                    loops += JunctionLoop(vertex, boundary, listOf(arc.firstFace, arc.secondFace))
                } else {
                    incomplete += vertex
                }
            } else {
                val corner=if(arcs.size==2) twoArcCornerLoop(topology,vertex,arcs) else null
                val complete=corner?:completeCycleLoop(vertex,arcs)
                if (complete != null) {
                    loops += complete
                } else {
                    val seamResult=coplanarSeamCycleLoop(topology,vertex,arcs)
                    when {
                        seamResult == null -> incomplete += vertex
                        seamResult.redundantProfile -> Unit
                        seamResult.loop != null -> loops += seamResult.loop
                        else -> incomplete += vertex
                    }
                }
            }
        }
        return Result(loops.sortedBy{it.vertexIndex},incomplete.sorted())
    }
}
