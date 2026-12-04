package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.Vector3
import kotlin.math.roundToLong

/**
 * Stitches the detached bevel patches into one replacement polygon topology.
 *
 * This first safe assembly path accepts only selections for which every
 * touched vertex has a complete bevel junction cycle. It deliberately rejects
 * partial endpoint junctions and any permanent overlay edge that would be
 * destroyed by beveling; it never fills an opening or guesses a replacement.
 */
object MeshBevelTopologyAssembler {
    private const val WELD_TOLERANCE = 0.00001f

    private data class PointKey(val x: Long, val y: Long, val z: Long)
    private data class EdgeKey(val low: Int, val high: Int)
    private data class EdgeUse(val faceIndex: Int, val forward: Boolean)

    private fun pointKey(point: Vector3) = PointKey(
        (point.x / WELD_TOLERANCE).roundToLong(),
        (point.y / WELD_TOLERANCE).roundToLong(),
        (point.z / WELD_TOLERANCE).roundToLong()
    )
    private fun edgeKey(a: Int, b: Int) = EdgeKey(minOf(a, b), maxOf(a, b))

    /** Signed volume is a global winding check for a closed oriented surface. */
    private fun signedVolume(topology: MeshTopology): Double {
        var sixVolume = 0.0
        topology.faces.forEach { face ->
            val origin = topology.vertices[face.vertices[0]]
            for (i in 1 until face.vertices.lastIndex) {
                val b = topology.vertices[face.vertices[i]]
                val c = topology.vertices[face.vertices[i + 1]]
                sixVolume += origin.x.toDouble() * (b.y.toDouble() * c.z - b.z.toDouble() * c.y) +
                    origin.y.toDouble() * (b.z.toDouble() * c.x - b.x.toDouble() * c.z) +
                    origin.z.toDouble() * (b.x.toDouble() * c.y - b.y.toDouble() * c.x)
            }
        }
        return sixVolume / 6.0
    }

    private fun polygonsAreOrientable(polygons: List<List<Int>>): List<List<Int>>? {
        val uses = HashMap<EdgeKey, MutableList<EdgeUse>>()
        polygons.forEachIndexed { faceIndex, polygon ->
            if (polygon.size < 3 || polygon.distinct().size != polygon.size) return null
            polygon.indices.forEach { i ->
                val a = polygon[i]
                val b = polygon[(i + 1) % polygon.size]
                if (a == b) return null
                uses.getOrPut(edgeKey(a, b)) { mutableListOf() }
                    .add(EdgeUse(faceIndex, a < b))
            }
        }
        val invalidUses = uses.entries.filter { it.value.size != 2 }
        if (invalidUses.isNotEmpty()) {
            invalidUses.forEach { (edge, edgeUses) ->
                val details = edgeUses.joinToString(";") { use ->
                    "face=${use.faceIndex},forward=${use.forward},polygon=${polygons[use.faceIndex]}"
                }
                println(
                    "BEVEL_EDGE_USE_CONFLICT edge=${edge.low}-${edge.high} " +
                        "useCount=${edgeUses.size} uses=[${details}]"
                )
            }
            println(
                "BEVEL_EDGE_USE_SUMMARY invalidEdges=${invalidUses.size} " +
                    "counts=${invalidUses.groupingBy { it.value.size }.eachCount()}"
            )
            return null
        }

        val adjacency = Array(polygons.size) { mutableListOf<Pair<Int, Boolean>>() }
        uses.forEach { (edge, pair) ->
            val first = pair[0]
            val second = pair[1]
            // If both uses currently have the same direction, exactly one
            // polygon must be reversed; otherwise both keep their winding.
            val mustDiffer = first.forward == second.forward
            adjacency[first.faceIndex] += second.faceIndex to mustDiffer
            adjacency[second.faceIndex] += first.faceIndex to mustDiffer
        }

        val flips = arrayOfNulls<Boolean>(polygons.size)
        for (root in polygons.indices) {
            if (flips[root] != null) continue
            flips[root] = false
            val queue = ArrayDeque<Int>()
            queue.add(root)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                val currentFlip = flips[current]!!
                adjacency[current].forEach { (neighbor, mustDiffer) ->
                    val expected = currentFlip xor mustDiffer
                    val existing = flips[neighbor]
                    if (existing == null) {
                        flips[neighbor] = expected
                        queue.add(neighbor)
                    } else if (existing != expected) {
                        val sharedEdge = uses.entries.firstOrNull { (_, pair) ->
                            pair.size == 2 &&
                                pair.any { it.faceIndex == current } &&
                                pair.any { it.faceIndex == neighbor }
                        }?.key
                        println(
                            "BEVEL_ORIENTABILITY_CONFLICT current=$current neighbor=$neighbor " +
                                "edge=$sharedEdge currentFlip=$currentFlip neighborFlip=$existing " +
                                "requiredNeighborFlip=$expected currentPolygon=${polygons[current]} " +
                                "neighborPolygon=${polygons[neighbor]}"
                        )
                        return null
                    }
                }
            }
        }
        return polygons.mapIndexed { index, polygon ->
            if (flips[index] == true) polygon.asReversed() else polygon
        }
    }

    fun build(
        source: MeshTopology,
        profiles: List<MeshBevelProfileBuilder.EdgeProfile>
    ): MeshTopology? {
        if (!source.isValid() || profiles.isEmpty()) { println("BEVEL_ASSEMBLY_REJECT stage=input"); return null }
        val facePatches = MeshBevelFaceTrimmer.build(source, profiles) ?: run { println("BEVEL_ASSEMBLY_REJECT stage=face-patches"); return null }
        val strips = MeshBevelStripBuilder.build(source, profiles) ?: run { println("BEVEL_ASSEMBLY_REJECT stage=strips"); return null }
        val junctions = MeshBevelJunctionBuilder.build(source, profiles) ?: run { println("BEVEL_ASSEMBLY_REJECT stage=junctions"); return null }
        // Until partial endpoint transition patches are implemented, fail
        // closed rather than leaving an open boundary or inventing a cap.
        if (junctions.incompleteVertexIndices.isNotEmpty() ||
            junctions.loops.isEmpty()
        ) { println("BEVEL_ASSEMBLY_REJECT stage=incomplete-junctions loops=${junctions.loops.size} incomplete=${junctions.incompleteVertexIndices}"); return null }

        val selectedKeys = profiles.map { edgeKey(it.edge.a, it.edge.b) }.toSet()
        val profileByEdge = profiles.associateBy { edgeKey(it.edge.a, it.edge.b) }

        val vertices = ArrayList<Vector3>()
        val indexByPoint = HashMap<PointKey, Int>()
        val weldAliasByPoint = HashMap<PointKey, PointKey>()
        junctions.loops.forEach { loop ->
            loop.weldAliases.forEach { (canonical, alias) ->
                val canonicalKey = pointKey(canonical)
                val aliasKey = pointKey(alias)
                if (canonicalKey != aliasKey) {
                    val existing = weldAliasByPoint.put(aliasKey, canonicalKey)
                    if (existing != null && existing != canonicalKey) return null
                }
            }
        }
        fun canonicalPointKey(point: Vector3): PointKey {
            var key = pointKey(point)
            val visited = HashSet<PointKey>()
            while (visited.add(key)) key = weldAliasByPoint[key] ?: return key
            return key
        }
        fun vertexIndex(point: Vector3): Int? {
            if (!point.x.isFinite() || !point.y.isFinite() || !point.z.isFinite()) return null
            val rawKey = pointKey(point)
            val key = canonicalPointKey(point)
            val existing = indexByPoint[key]
            if (existing != null) {
                val stored = vertices[existing]
                val dx = stored.x - point.x
                val dy = stored.y - point.y
                val dz = stored.z - point.z
                val tolerance = if (rawKey != key) 0.0001f else WELD_TOLERANCE
                if (dx * dx + dy * dy + dz * dz > tolerance * tolerance * 3f) return null
                return existing
            }
            val index = vertices.size
            vertices += point
            indexByPoint[key] = index
            return index
        }

        val rawPolygons = ArrayList<List<Int>>()
        fun addPolygon(points: List<Vector3>): Boolean {
            val polygon = ArrayList<Int>(points.size)
            points.forEach { point ->
                val index = vertexIndex(point) ?: run { println("BEVEL_ASSEMBLY_REJECT stage=vertex-weld point=$point"); return false }
                if (polygon.lastOrNull() != index) polygon += index
            }
            if (polygon.size > 1 && polygon.first() == polygon.last()) polygon.removeAt(polygon.lastIndex)
            if (polygon.size < 3 || polygon.distinct().size != polygon.size) { println("BEVEL_ASSEMBLY_REJECT stage=polygon-invalid size=${polygon.size} distinct=${polygon.distinct().size}"); return false }
            rawPolygons += polygon
            return true
        }

        facePatches.patches.forEach { if (!addPolygon(it.boundary)) { println("BEVEL_ASSEMBLY_REJECT stage=face-patch face=${it.sourceFaceIndex} points=${it.boundary.size}"); return null } }
        strips.strips.forEach { strip ->
            strip.quads.forEachIndexed { qi, q -> if (!addPolygon(q.vertices)) { println("BEVEL_ASSEMBLY_REJECT stage=strip edge=${strip.edge} quad=$qi"); return null } }
        }
        junctions.loops.forEach { junction ->
            if (!addPolygon(junction.boundary)) {
                val coordinates = junction.boundary.mapIndexed { index, point ->
                    "$index:${point.x},${point.y},${point.z}"
                }
                println(
                    "BEVEL_ASSEMBLY_REJECT stage=junction vertex=${junction.vertexIndex} " +
                        "points=${junction.boundary.size} coordinates=$coordinates"
                )
                return null
            }
        }

        if (source.vertices.size == 16 && profiles.size == 2) {
            val edgeUses = HashMap<EdgeKey, MutableList<Int>>()
            rawPolygons.forEachIndexed { faceIndex, polygon ->
                polygon.indices.forEach { i ->
                    edgeUses.getOrPut(edgeKey(polygon[i], polygon[(i + 1) % polygon.size])) { mutableListOf() } += faceIndex
                }
            }
            val components = ArrayList<Set<Int>>()
            val remaining = rawPolygons.indices.toMutableSet()
            while (remaining.isNotEmpty()) {
                val component = linkedSetOf<Int>()
                val queue = ArrayDeque<Int>()
                queue.add(remaining.first())
                while (queue.isNotEmpty()) {
                    val current = queue.removeFirst()
                    if (!component.add(current)) continue
                    remaining.remove(current)
                    edgeUses.values.filter { current in it }.flatten().forEach { neighbor ->
                        if (neighbor in remaining) queue.add(neighbor)
                    }
                }
                components += component
            }
            println("BEVEL_POLYGON_DIAG V=${vertices.size} E=${edgeUses.size} F=${rawPolygons.size} chi=${vertices.size-edgeUses.size+rawPolygons.size} components=${components.map{it.size}} polygons=${rawPolygons.mapIndexed{i,p->"${i}:${p}"}} coords=${vertices.mapIndexed{i,p->"${i}:${p.x},${p.y},${p.z}"}}")
        }
        val oriented = polygonsAreOrientable(rawPolygons) ?: run { println("BEVEL_ASSEMBLY_REJECT stage=orientability polygons=${rawPolygons.size}"); return null }
        val faces = oriented.map { MeshFace(it) }
        val edgeSet = linkedSetOf<EdgeKey>()
        faces.forEach { face ->
            face.vertices.indices.forEach { i ->
                edgeSet += edgeKey(face.vertices[i], face.vertices[(i + 1) % face.vertices.size])
            }
        }
        val edges = edgeSet.map { MeshEdge(it.low, it.high) }

        fun remapOverlay(
            overlay: List<MeshEdge>,
            closeOpenLoops: Boolean = false
        ): List<MeshEdge>? {
            val result = ArrayList<MeshEdge>(overlay.size * 2)
            var profiled = 0
            var direct = 0
            var generated = 0
            overlay.forEach { edge ->
                val sourceKey = edgeKey(edge.a, edge.b)
                val profile = profileByEdge[sourceKey]
                if (profile != null) {
                    profiled++
                    // A beveled source edge becomes a rounded strip. Preserve
                    // its permanent overlay on both longitudinal strip rims
                    // rather than dropping metadata or pointing at a vanished
                    // source edge.
                    val boundaryPairs = listOf(
                        profile.pointsAtA.first() to profile.pointsAtB.first(),
                        profile.pointsAtA.last() to profile.pointsAtB.last()
                    )
                    boundaryPairs.forEach { (aPoint, bPoint) ->
                        val a = indexByPoint[pointKey(aPoint)] ?: return null
                        val b = indexByPoint[pointKey(bPoint)] ?: return null
                        if (a == b || edges.none { edgeKey(it.a, it.b) == edgeKey(a, b) }) return null
                        if (result.none { edgeKey(it.a, it.b) == edgeKey(a, b) }) { result += MeshEdge(a, b); generated++ }
                    }
                } else {
                    direct++
                    val a = indexByPoint[pointKey(source.vertices[edge.a])] ?: return null
                    val b = indexByPoint[pointKey(source.vertices[edge.b])] ?: return null
                    if (a == b || edges.none { edgeKey(it.a, it.b) == edgeKey(a, b) }) return null
                    if (result.none { edgeKey(it.a, it.b) == edgeKey(a, b) }) result += MeshEdge(a, b)
                }
            }
            if (closeOpenLoops && overlay.isNotEmpty()) {
                // The remapped cut overlay may have open endpoints where the
                // bevel strip rims meet a corner junction. Derive them from
                // the actual remapped edges before adding junction boundary
                // paths; never infer or synthesize vertices from source IDs.
                val overlayDegree = result.flatMap { listOf(it.a, it.b) }
                    .groupingBy { it }.eachCount()
                val openVertices = overlayDegree.filterValues { it == 1 }.keys
                // Only close overlays that represented complete source loops.
                // A single selected cut edge is a valid open overlay and must
                // remain two strip rims rather than being forced into a loop.
                val sourceDegree = overlay.flatMap { listOf(it.a, it.b) }
                    .groupingBy { it }.eachCount()
                val sourceIsClosedLoop = sourceDegree.values.all { it == 2 }
                if (sourceIsClosedLoop) {
                    // A bevel corner patch may connect the two open strip-rim
                    // endpoints through one or more intermediate vertices on
                    // its actual polygon boundary. Add that real boundary path
                    // to the overlay; never synthesize an edge that is absent
                    // from the assembled mesh.
                    val coveredEndpoints = HashSet<Int>()
                    junctions.loops.forEach { junction ->
                        val boundaryVertices = junction.boundary.map { point ->
                            indexByPoint[pointKey(point)] ?: return null
                        }
                        if (boundaryVertices.size < 3 || boundaryVertices.distinct().size != boundaryVertices.size) {
                            return null
                        }
                        val endpointIndices = boundaryVertices.indices.filter { boundaryVertices[it] in openVertices }
                        if (endpointIndices.isEmpty()) return@forEach
                        if (endpointIndices.size != 2) {
                            println("BEVEL_CUT_LOOP_REJECT junction=${junction.vertexIndex} endpoints=${endpointIndices.map { boundaryVertices[it] }}")
                            return null
                        }
                        val first = endpointIndices[0]
                        val second = endpointIndices[1]
                        fun boundaryPath(step: Int): List<Int> {
                            val path = ArrayList<Int>()
                            var index = first
                            path += boundaryVertices[index]
                            while (index != second) {
                                index = (index + step + boundaryVertices.size) % boundaryVertices.size
                                path += boundaryVertices[index]
                                if (path.size > boundaryVertices.size) return emptyList()
                            }
                            return path
                        }
                        val forward = boundaryPath(1)
                        val backward = boundaryPath(-1)
                        if (forward.isEmpty() || backward.isEmpty() || forward.size == backward.size) {
                            println("BEVEL_CUT_LOOP_REJECT junction=${junction.vertexIndex} ambiguousBoundaryPaths forward=${forward.size} backward=${backward.size}")
                            return null
                        }
                        val selectedPath = if (forward.size < backward.size) forward else backward
                        selectedPath.zipWithNext().forEach { (a, b) ->
                            val key = edgeKey(a, b)
                            if (edges.none { edgeKey(it.a, it.b) == key }) {
                                println("BEVEL_CUT_LOOP_REJECT junction=${junction.vertexIndex} missingRealBoundaryEdge=$key")
                                return null
                            }
                            if (result.none { edgeKey(it.a, it.b) == key }) {
                                result += MeshEdge(key.low, key.high)
                                generated++
                            }
                        }
                        coveredEndpoints += boundaryVertices[first]
                        coveredEndpoints += boundaryVertices[second]
                    }
                    if (coveredEndpoints != openVertices) {
                        println("BEVEL_CUT_LOOP_REJECT uncoveredEndpoints=${openVertices - coveredEndpoints} unexpected=${coveredEndpoints - openVertices}")
                        return null
                    }
                    val closedDegree = result.flatMap { listOf(it.a, it.b) }
                        .groupingBy { it }.eachCount()
                    if (closedDegree.values.any { it != 2 }) {
                        println("BEVEL_CUT_LOOP_REJECT finalDegrees=$closedDegree")
                        return null
                    }
                }
            }
            println("BEVEL_OVERLAY_REMAP input=${overlay.size} profiled=$profiled direct=$direct generated=$generated output=${result.size} closeOpenLoops=$closeOpenLoops")
            return result
        }
        val cutProfileTrace = source.cutEdges.joinToString(";") { edge ->
            val key = edgeKey(edge.a, edge.b)
            val profile = profileByEdge[key]
            if (profile == null) "edge=${edge.a}-${edge.b},key=${key.low}-${key.high}:MISSING" else
                "edge=${edge.a}-${edge.b},key=${key.low}-${key.high}:PROFILE(edge=${profile.edge.a}-${profile.edge.b},faces=${profile.firstFaceIndex}/${profile.secondFaceIndex})"
        }
        val profileTrace = profiles.joinToString(";") { profile ->
            val key = edgeKey(profile.edge.a, profile.edge.b)
            "${profile.edge.a}-${profile.edge.b},key=${key.low}-${key.high}(faces=${profile.firstFaceIndex}/${profile.secondFaceIndex})"
        }
        // Emit one atomic line: parallel JVM tests can interleave separate println calls.
        println("BEVEL_OVERLAY_ATOMIC sourceIdentity=${System.identityHashCode(source)} cutCount=${source.cutEdges.size} profileCount=${profiles.size} mapCount=${profileByEdge.size} cutTrace=[$cutProfileTrace] profileTrace=[$profileTrace]")
        val cutEdges = remapOverlay(source.cutEdges, closeOpenLoops = true) ?: run { println("BEVEL_ASSEMBLY_REJECT stage=cut-overlay"); return null }
        val subdivisionEdges = remapOverlay(source.subdivisionEdges) ?: run { println("BEVEL_ASSEMBLY_REJECT stage=subdivision-overlay"); return null }
        val result = MeshTopology(
            vertices = vertices,
            edges = edges,
            faces = faces,
            cutEdges = cutEdges,
            subdivisionEdges = subdivisionEdges,
            subdivisionLevel = source.subdivisionLevel
        )
        if (!result.isValid() || !MeshTopologyIntegrity.inspect(result).isValidClosedSurface) { val report=MeshTopologyIntegrity.inspect(result); println("BEVEL_ASSEMBLY_REJECT stage=topology-valid valid=${result.isValid()} report=$report"); return null }
        // Local edge consistency alone cannot distinguish a globally inverted
        // shell. Preserve the source solid's signed-volume orientation and
        // reject collapsed/near-zero-volume output rather than accepting it.
        val sourceVolume = signedVolume(source)
        val resultVolume = signedVolume(result)
        if (!sourceVolume.isFinite() || !resultVolume.isFinite() ||
            kotlin.math.abs(sourceVolume) <= 0.000001 ||
            kotlin.math.abs(resultVolume) <= 0.000001 ||
            sourceVolume * resultVolume <= 0.0
        ) { println("BEVEL_ASSEMBLY_REJECT stage=volume source=$sourceVolume result=$resultVolume"); return null }
        println("BEVEL_ASSEMBLY_ACCEPT vertices=${result.vertices.size} edges=${result.edges.size} faces=${result.faces.size}")
        return result
    }
}
