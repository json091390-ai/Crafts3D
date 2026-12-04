package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import org.junit.Assert.*
import org.junit.Test

class MeshBevelOperationTest {
    private val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!

    private fun hollowSquareTube(): com.crafts3d.ph.scene.MeshTopology {
        val points = listOf(
            com.crafts3d.ph.scene.Vector3(-2f,-2f,-1f), com.crafts3d.ph.scene.Vector3(2f,-2f,-1f),
            com.crafts3d.ph.scene.Vector3(2f,2f,-1f), com.crafts3d.ph.scene.Vector3(-2f,2f,-1f),
            com.crafts3d.ph.scene.Vector3(-1f,-1f,-1f), com.crafts3d.ph.scene.Vector3(1f,-1f,-1f),
            com.crafts3d.ph.scene.Vector3(1f,1f,-1f), com.crafts3d.ph.scene.Vector3(-1f,1f,-1f),
            com.crafts3d.ph.scene.Vector3(-2f,-2f,1f), com.crafts3d.ph.scene.Vector3(2f,-2f,1f),
            com.crafts3d.ph.scene.Vector3(2f,2f,1f), com.crafts3d.ph.scene.Vector3(-2f,2f,1f),
            com.crafts3d.ph.scene.Vector3(-1f,-1f,1f), com.crafts3d.ph.scene.Vector3(1f,-1f,1f),
            com.crafts3d.ph.scene.Vector3(1f,1f,1f), com.crafts3d.ph.scene.Vector3(-1f,1f,1f)
        )
        val faces = ArrayList<com.crafts3d.ph.scene.MeshFace>()
        for (i in 0..3) {
            val n=(i+1)%4
            faces += com.crafts3d.ph.scene.MeshFace(listOf(i,4+i,4+n,n))
            faces += com.crafts3d.ph.scene.MeshFace(listOf(8+i,8+n,12+n,12+i))
            faces += com.crafts3d.ph.scene.MeshFace(listOf(i,n,8+n,8+i))
            faces += com.crafts3d.ph.scene.MeshFace(listOf(4+i,12+i,12+n,4+n))
        }
        val keys=linkedSetOf<Pair<Int,Int>>()
        faces.forEach { face -> face.vertices.indices.forEach { i ->
            val a=face.vertices[i]; val b=face.vertices[(i+1)%face.vertices.size]
            keys += if(a<b) a to b else b to a
        } }
        return com.crafts3d.ph.scene.MeshTopology(
            points, keys.map { com.crafts3d.ph.scene.MeshEdge(it.first,it.second) }, faces
        )
    }


    @Test fun previewAllBevelsExtrudedCubeAndRemapsBothPermanentCutLoops() {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        val positions = FloatArray(buffer.remaining()).also { buffer.get(it) }
        val sourceTopology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val front = floatArrayOf(
            -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
        )
        val extruded = TopologyAwareFaceExtrude.extrude(
            positions, sourceTopology, front, 0.5f
        )
        assertNotNull("Extrusion fixture must be valid", extruded)
        val source = extruded!!.topology
        assertEquals("Original and cap perimeter overlays must both remain", 8, source.cutEdges.size)

        val plan = MeshBevelAdjacencyPlanner.planAll(source, 0.05f, 2)
        assertNotNull("Extruded mesh adjacency planning must succeed", plan)
        val profiles = MeshBevelProfileBuilder.build(source, plan!!)
        assertNotNull("Extruded mesh circular profiles must be constructible", profiles)
        val junctions = MeshBevelJunctionBuilder.build(source, profiles!!)
        assertNotNull("Extruded mesh bevel junction analysis must complete", junctions)
        println("EXTRUDED_BEVEL_JUNCTION_DIAGNOSTIC incomplete=${junctions!!.incompleteVertexIndices} loops=${junctions.loops.map { it.vertexIndex to it.boundary.size }}")
        junctions.loops.forEach { junction ->
            val boundaryTrace = junction.boundary.mapIndexed { index, point ->
                "$index:${point.x},${point.y},${point.z}"
            }
            println("EXTRUDED_BEVEL_JUNCTION_BOUNDARY vertex=${junction.vertexIndex} points=$boundaryTrace")
        }
        junctions.incompleteVertexIndices.forEach { vertex ->
            val incident = profiles!!.filter { it.edge.a == vertex || it.edge.b == vertex }
            val details = incident.map { profile ->
                val endpoint = if (profile.edge.a == vertex) profile.pointsAtA else profile.pointsAtB
                val first = endpoint.first(); val second = endpoint.last()
                "edge=${profile.edge.a}-${profile.edge.b},faces=${profile.firstFaceIndex}/${profile.secondFaceIndex}," +
                    "first=${profile.firstFaceIndex}:${first.x},${first.y},${first.z}," +
                    "second=${profile.secondFaceIndex}:${second.x},${second.y},${second.z}"
            }
            val faceEndpoints = incident.flatMap { profile ->
                val endpoint = if (profile.edge.a == vertex) profile.pointsAtA else profile.pointsAtB
                listOf(profile.firstFaceIndex to endpoint.first(), profile.secondFaceIndex to endpoint.last())
            }.groupBy({ it.first }, { it.second })
            val gaps = faceEndpoints.map { (face, points) ->
                val distances = points.indices.flatMap { i ->
                    (i + 1 until points.size).map { j ->
                        val a = points[i]; val b = points[j]
                        val dx = a.x - b.x; val dy = a.y - b.y; val dz = a.z - b.z
                        kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                    }
                }
                "face=$face endpointCount=${points.size} pairDistances=$distances"
            }
            println("EXTRUDED_BEVEL_VERTEX_DETAIL vertex=$vertex profiles=$details faceGaps=$gaps")
        }
        assertTrue(
            "Extruded mesh must have complete bevel corner junctions; incomplete vertices: ${junctions!!.incompleteVertexIndices}",
            junctions.incompleteVertexIndices.isEmpty()
        )

        val preview = MeshBevelOperation.previewAll(source, 0.05f, 2)
        assertNotNull("Bevel must assemble the real extruded mesh, not only isolated overlay edges", preview)
        val result = preview!!.replacement
        val report = MeshTopologyIntegrity.inspect(result)
        assertTrue("Extruded bevel must remain a closed manifold", report.isValidClosedSurface)
        assertEquals(0, report.boundaryEdges)
        assertEquals(0, report.nonManifoldEdges)
        assertTrue("Every remapped cut overlay must reference a real result edge", result.cutEdges.all { cut ->
            result.edges.any { edge ->
                (edge.a == cut.a && edge.b == cut.b) || (edge.a == cut.b && edge.b == cut.a)
            }
        })
        val cutDegree = result.cutEdges.flatMap { listOf(it.a, it.b) }.groupingBy { it }.eachCount()
        val cutTrace = result.cutEdges.map { edge ->
            val a = result.vertices[edge.a]
            val b = result.vertices[edge.b]
            "${edge.a}-${edge.b}:[${a.x},${a.y},${a.z}]->[${b.x},${b.y},${b.z}]"
        }
        println("EXTRUDED_BEVEL_RESULT_CUTS count=${result.cutEdges.size} degrees=$cutDegree edges=$cutTrace")
        val openCutVertices = cutDegree.filterValues { it == 1 }.keys
        val possibleCornerClosures = openCutVertices.flatMap { a ->
            openCutVertices.filter { b -> b > a }.mapNotNull { b ->
                if (result.edges.any { (it.a == a && it.b == b) || (it.a == b && it.b == a) }) {
                    "edge=$a-$b points=${result.vertices[a]}|${result.vertices[b]}"
                } else null
            }
        }
        println("EXTRUDED_BEVEL_CUT_CLOSURES candidates=$possibleCornerClosures")
        assertTrue("Both permanent cut loops must survive bevel", result.cutEdges.size >= 16)
        assertTrue("Every remapped permanent cut loop must be closed", cutDegree.values.all { it == 2 })
        assertTrue("No open cut-loop endpoints may remain", openCutVertices.isEmpty())
        assertEquals("Preview must not mutate the extruded source", 8, source.cutEdges.size)
        assertTrue(MeshTopologyIntegrity.inspect(source).isValidClosedSurface)
    }

    @Test fun previewAllPreservesOpenBoreOnHollowTube() {
        val tube=hollowSquareTube()
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
        val plan=MeshBevelAdjacencyPlanner.planAll(tube,0.05f,2)
        val profiles=plan?.let { MeshBevelProfileBuilder.build(tube,it) }
        val facePatches=profiles?.let { MeshBevelFaceTrimmer.build(tube,it) }
        val strips=profiles?.let { MeshBevelStripBuilder.build(tube,it) }
        val junctions=profiles?.let { MeshBevelJunctionBuilder.build(tube,it) }
        println("TUBE_BEVEL_DIAGNOSTIC edges=${plan?.edges?.size} profiles=${profiles?.size} patches=${facePatches?.patches?.size} strips=${strips?.quadCount} junctions=${junctions?.loops?.map { it.vertexIndex to it.boundary.size }} incomplete=${junctions?.incompleteVertexIndices}")
        profiles?.let { allProfiles ->
            junctions?.incompleteVertexIndices.orEmpty().forEach { vertex ->
                val incident = allProfiles.filter { it.edge.a == vertex || it.edge.b == vertex }
                val degrees = incident.flatMap { listOf(it.firstFaceIndex, it.secondFaceIndex) }
                    .groupingBy { it }.eachCount()
                val endpointDetails = incident.map { profile ->
                    val points = if (profile.edge.a == vertex) profile.pointsAtA else profile.pointsAtB
                    "edge=${profile.edge.a}-${profile.edge.b},faces=${profile.firstFaceIndex}/${profile.secondFaceIndex}," +
                        "pFirst=${points.first().x},${points.first().y},${points.first().z}," +
                        "pLast=${points.last().x},${points.last().y},${points.last().z}"
                }
                println("TUBE_BEVEL_VERTEX vertex=$vertex arcCount=${incident.size} faceDegrees=$degrees arcs=$endpointDetails")
            }
        }
        val assembled=profiles?.let { MeshBevelTopologyAssembler.build(tube,it) }
        println("TUBE_BEVEL_ASSEMBLY result=${assembled!=null} vertices=${assembled?.vertices?.size} edges=${assembled?.edges?.size} faces=${assembled?.faces?.size}")
        val preview=MeshBevelOperation.previewAll(tube,0.05f,2)
        assertNotNull("Preview pipeline must bevel outer and inner tunnel rims",preview)
        val result=preview!!.replacement
        val report=MeshTopologyIntegrity.inspect(result)
        assertTrue(report.isValidClosedSurface)
        assertEquals(0,report.boundaryEdges)
        assertEquals(0,report.nonManifoldEdges)
        assertEquals(0,result.vertices.size-result.edges.size+result.faces.size)
        assertTrue(MeshTopologyIntegrity.inspect(tube).isValidClosedSurface)
    }

    @Test fun previewBuildsDetachedReplacementWithoutMutatingSource() {
        val before = cube.copy(
            vertices = cube.vertices.toList(),
            edges = cube.edges.toList(),
            faces = cube.faces.toList(),
            cutEdges = cube.cutEdges.toList(),
            subdivisionEdges = cube.subdivisionEdges.toList()
        )
        val preview = MeshBevelOperation.previewAll(cube, 0.1f, 3)
        assertNotNull(preview)
        assertEquals(before, cube)
        assertNotEquals(cube, preview!!.replacement)
        assertTrue(MeshTopologyIntegrity.inspect(preview.replacement).isValidClosedSurface)
    }

    @Test fun applyCommitsOnlyAgainstTheExactSourceSnapshot() {
        val preview = MeshBevelOperation.previewAll(cube, 0.1f, 3)!!
        val applied = MeshBevelOperation.apply(cube, preview)
        assertNotNull(applied)
        assertEquals(preview.replacement, applied)
        val changed = cube.copy(subdivisionLevel = cube.subdivisionLevel + 1)
        assertNull(MeshBevelOperation.apply(changed, preview))
    }

    private fun trianglePositions(topology: com.crafts3d.ph.scene.MeshTopology): List<Float> = buildList {
        topology.faces.forEach { face ->
            for (index in 1 until face.vertices.size - 1) {
                listOf(face.vertices[0], face.vertices[index], face.vertices[index + 1]).forEach { vertexIndex ->
                    val vertex = topology.vertices[vertexIndex]
                    add(vertex.x)
                    add(vertex.y)
                    add(vertex.z)
                }
            }
        }
    }

    @Test fun applyPreservesSceneIdentitySmoothingAndTopologyOverlays() {
        val source = cube.copy(
            cutEdges = listOf(cube.edges.first()),
            subdivisionEdges = listOf(cube.edges.last())
        )
        val preview = MeshBevelOperation.previewAll(source, 0.08f, 2)
        assertNotNull("Overlay-bearing source must produce a complete bevel preview", preview)
        val replacement = MeshBevelOperation.apply(source, preview!!)!!
        assertTrue("Cut-edge overlays must be remapped onto real result edges", replacement.cutEdges.isNotEmpty())
        assertTrue("Subdivision overlays must be remapped onto real result edges", replacement.subdivisionEdges.isNotEmpty())
        assertTrue((replacement.cutEdges + replacement.subdivisionEdges).all { overlay ->
            replacement.edges.any { edge ->
                (edge.a == overlay.a && edge.b == overlay.b) || (edge.a == overlay.b && edge.b == overlay.a)
            }
        })

        val scene = SceneManager()
        val parent = SceneObject(name = "Parent", type = SceneObjectType.GROUP)
        assertTrue(scene.addObject(parent))
        val item = SceneObject(
            name = "Bevel Target",
            type = SceneObjectType.SHAPE,
            parentId = parent.id,
            meshPositions = trianglePositions(source),
            meshTopology = source,
            smoothSurface = true
        )
        assertTrue(scene.addObject(item))
        assertTrue(scene.selectObject(item.id))
        val projectIdAfterAdd = scene.getObject(item.id)!!.projectId

        val committedPositions = trianglePositions(replacement)
        assertTrue("Committed render positions must be a triangle list", committedPositions.size >= 9 && committedPositions.size % 9 == 0)
        assertTrue(scene.updateMeshGeometry(item.id, committedPositions, replacement, item.smoothSurface))

        val updated = scene.getObject(item.id)!!
        assertEquals("Scene object identity must not change on Apply", item.id, updated.id)
        assertEquals("Scene Tree name must remain stable", item.name, updated.name)
        assertEquals("Scene Tree parent must remain stable", parent.id, updated.parentId)
        assertEquals("Project membership must remain stable after insertion", projectIdAfterAdd, updated.projectId)
        assertTrue("Smooth shading must remain enabled after Apply", updated.smoothSurface)
        assertEquals(replacement.cutEdges, updated.meshTopology!!.cutEdges)
        assertEquals(replacement.subdivisionEdges, updated.meshTopology!!.subdivisionEdges)
        assertEquals(item.id, scene.selectedObjectId())
    }

    @Test fun cancelKeepsTheCurrentSourceTopologyUnchanged() {
        val preview = MeshBevelOperation.previewAll(cube, 0.1f, 3)!!
        assertSame(cube, MeshBevelOperation.cancel(cube, preview))
        val changed = cube.copy(subdivisionLevel = cube.subdivisionLevel + 1)
        assertNull(MeshBevelOperation.cancel(changed, preview))
        assertEquals(0, cube.subdivisionLevel)
    }

    @Test fun selectedPreviewBuildsDetachedSingleEdgeManifoldWithoutMutation() {
        val before = cube
        assertNull(MeshBevelOperation.previewSelected(cube, emptyList(), 0.1f, 3))
        assertNull(MeshBevelOperation.previewSelected(cube, listOf(cube.edges.first()), 0f, 3))
        assertNull(MeshBevelOperation.previewSelected(cube, listOf(cube.edges.first()), 0.1f, 0))
        val preview=MeshBevelOperation.previewSelected(cube, listOf(cube.edges.first()), 0.1f, 3)
        assertNotNull("Single-edge preview must contain a closed manifold replacement",preview)
        assertTrue(MeshTopologyIntegrity.inspect(preview!!.replacement).isValidClosedSurface)
        assertEquals(before,cube)
    }

    @Test fun allEdgeTunnelBevelPreservesBothThroughBoreRimCutLoops() {
        val base = hollowSquareTube()
        val innerRimCuts = listOf(
            MeshEdge(4, 5), MeshEdge(5, 6), MeshEdge(6, 7), MeshEdge(7, 4),
            MeshEdge(12, 13), MeshEdge(13, 14), MeshEdge(14, 15), MeshEdge(15, 12)
        )
        val source = base.copy(cutEdges = innerRimCuts)
        val original = source.copy(
            vertices = source.vertices.toList(),
            edges = source.edges.toList(),
            faces = source.faces.toList(),
            cutEdges = source.cutEdges.toList()
        )
        assertTrue(MeshTopologyIntegrity.inspect(source).isValidClosedSurface)

        val preview = MeshBevelOperation.previewAll(source, 0.025f, 2)
        assertNotNull("All-edge bevel must retain both open-bore rim overlays", preview)
        val replacement = preview!!.replacement
        val report = MeshTopologyIntegrity.inspect(replacement)
        assertTrue("Beveled tunnel must remain a closed manifold: $report", report.isValidClosedSurface)
        assertEquals(0, report.boundaryEdges)
        assertEquals(0, report.nonManifoldEdges)
        assertEquals(0, report.windingConflicts)
        assertEquals("The through-bore genus must remain one", 0,
            replacement.vertices.size - replacement.edges.size + replacement.faces.size)

        assertTrue("Every remapped bore-rim overlay must reference a real mesh edge", replacement.cutEdges.all { cut ->
            replacement.edges.any { edge ->
                (edge.a == cut.a && edge.b == cut.b) || (edge.a == cut.b && edge.b == cut.a)
            }
        })
        // Each source bore rim remains represented by two closed bevel-boundary
        // loops. Corner junctions can merge spans, so loop lengths need not match.
        assertEquals("Both bore rims must retain both bevel-boundary loops", 32, replacement.cutEdges.size)
        val degrees = replacement.cutEdges.flatMap { listOf(it.a, it.b) }.groupingBy { it }.eachCount()
        assertTrue("Every remapped bore-rim boundary must remain closed", degrees.values.all { it == 2 })

        val remaining = replacement.cutEdges.indices.toMutableSet()
        val componentSizes = ArrayList<Int>()
        while (remaining.isNotEmpty()) {
            val componentEdges = linkedSetOf<Int>()
            val componentVertices = linkedSetOf<Int>()
            val seed = remaining.first()
            val seedEdge = replacement.cutEdges[seed]
            componentVertices += seedEdge.a
            componentVertices += seedEdge.b
            var expanded: Boolean
            do {
                expanded = false
                remaining.toList().forEach { edgeIndex ->
                    val edge = replacement.cutEdges[edgeIndex]
                    if (edge.a in componentVertices || edge.b in componentVertices) {
                        remaining.remove(edgeIndex)
                        componentEdges += edgeIndex
                        componentVertices += edge.a
                        componentVertices += edge.b
                        expanded = true
                    }
                }
            } while (expanded)
            componentSizes += componentEdges.size
        }
        assertEquals("Two bore rims must remain as four separate bevel-boundary loops",
            4, componentSizes.size)
        assertEquals("All four bevel-boundary loops must contain edges",
            true, componentSizes.all { it > 0 })
        assertEquals("Preview must not mutate source cut metadata", original, source)
    }


}
