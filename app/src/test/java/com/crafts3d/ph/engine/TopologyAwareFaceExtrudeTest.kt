package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareFaceExtrudeTest {
    private fun cubePositions(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private val frontFace = floatArrayOf(
        -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
    )

    @Test fun extrusionCreatesInsetCenterFaceAndStationarySurroundingRing() {
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val result = TopologyAwareFaceExtrude.extrude(cubePositions(), topology, frontFace, 0.5f)
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertTrue(MeshTopologyIntegrity.inspect(result.topology).isValidClosedSurface)

        // Cube vertices + four inset-base vertices + four raised center-cap vertices.
        assertEquals(16, result.topology.vertices.size)
        assertEquals(28, result.topology.edges.size)
        assertEquals(14, result.topology.faces.size)
        assertEquals(28 * 9, result.positions.size)
        assertEquals(12, result.extrudedFace.size)
        assertEquals(12, result.topology.cutEdges.size)

        // Center cap is 82% of the original face width and sits 0.5 units outward.
        assertEquals(-0.82f, result.extrudedFace[0], 0.0001f)
        assertEquals(-0.82f, result.extrudedFace[1], 0.0001f)
        assertEquals(1.5f, result.extrudedFace[2], 0.0001f)
        assertEquals(0.82f, result.extrudedFace[3], 0.0001f)

        // The four perimeter-ring faces connect original corners to the inset base loop.
        val ringFaces = result.topology.faces.filter { face ->
            face.vertices.size == 4 && face.vertices.any { it < 8 } &&
                face.vertices.any { it in 8..11 }
        }
        assertEquals(4, ringFaces.size)
        // Four connecting walls join the inset base loop to the raised center cap.
        val walls = result.topology.faces.filter { face ->
            face.vertices.size == 4 && face.vertices.any { it in 8..11 } &&
                face.vertices.any { it in 12..15 }
        }
        assertEquals(4, walls.size)
        val capFace = result.topology.faces.single { face ->
            face.vertices.size == 4 && face.vertices.all { it in 12..15 }
        }
        for (i in 0..3) {
            val a = capFace.vertices[i]
            val b = capFace.vertices[(i + 1) % 4]
            assertTrue(result.topology.cutEdges.any {
                (it.a == a && it.b == b) || (it.a == b && it.b == a)
            })
        }
        // The original perimeter remains a real boundary between the fixed ring and adjacent faces.
        val originalFront = topology.faces.first { face ->
            face.vertices.map { topology.vertices[it].z }.all { it == 1f }
        }
        for (i in originalFront.vertices.indices) {
            val a = originalFront.vertices[i]
            val b = originalFront.vertices[(i + 1) % originalFront.vertices.size]
            assertTrue(result.topology.cutEdges.any {
                (it.a == a && it.b == b) || (it.a == b && it.b == a)
            })
        }
        // No quad's internal triangulation diagonal is stored as an editable topology edge.
        result.topology.faces.forEach { face ->
            for (i in 0 until face.vertices.size) {
                for (j in i + 1 until face.vertices.size) {
                    if (j == i + 1 || (i == 0 && j == face.vertices.lastIndex)) continue
                    val a = face.vertices[i]
                    val b = face.vertices[j]
                    assertTrue(result.topology.edges.none {
                        (it.a == a && it.b == b) || (it.a == b && it.b == a)
                    })
                }
            }
        }
    }

    private fun facePositions(topology: MeshTopology, faceIndex: Int): FloatArray {
        val face = topology.faces[faceIndex]
        return FloatArray(face.vertices.size * 3).also { values ->
            face.vertices.forEachIndexed { index, vertexIndex ->
                val p = topology.vertices[vertexIndex]
                values[index * 3] = p.x
                values[index * 3 + 1] = p.y
                values[index * 3 + 2] = p.z
            }
        }
    }

    @Test fun everyOriginalCubeFaceCanBeExtruded() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        for (faceIndex in topology.faces.indices) {
            val result = TopologyAwareFaceExtrude.extrude(
                source, topology, facePositions(topology, faceIndex), 0.5f
            )
            assertNotNull("Cube face $faceIndex should extrude", result)
            assertTrue(result!!.topology.isValid())
            assertTrue(MeshTopologyIntegrity.inspect(result.topology).isValidClosedSurface)
        }
    }

    @Test fun canExtrudeRemainingOriginalFacesAfterFirstExtrusionAndKeepsCutEdges() {
        var positions = cubePositions()
        var topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val originalFaceIds = topology.faces.map { it.vertices }.toList()
        for (faceIds in originalFaceIds) {
            val faceIndex = topology.faces.indexOfFirst { it.vertices == faceIds }
            if (faceIndex < 0) continue
            val result = TopologyAwareFaceExtrude.extrude(
                positions, topology, facePositions(topology, faceIndex), 0.25f
            )
            assertNotNull("Original face $faceIds should remain extrudable", result)
            result!!
            positions = result.positions
            topology = result.topology
            for (i in faceIds.indices) {
                val a = faceIds[i]
                val b = faceIds[(i + 1) % faceIds.size]
                assertTrue(topology.edges.any {
                    (it.a == a && it.b == b) || (it.a == b && it.b == a)
                })
                assertTrue(topology.cutEdges.any {
                    (it.a == a && it.b == b) || (it.a == b && it.b == a)
                })
            }
        }
        assertTrue(topology.isValid())
        assertTrue("Each extrusion retains its perimeter and inset/cap loops", topology.cutEdges.size >= 12)
        assertTrue(topology.cutEdges.all { edge ->
            topology.edges.any { (it.a == edge.a && it.b == edge.b) || (it.a == edge.b && it.b == edge.a) }
        })
        assertTrue(MeshTopologyIntegrity.inspect(topology).isValidClosedSurface)
    }

    @Test fun rejectsAmbiguousOrUnsupportedFaceWithoutChangingMesh() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        assertNull(TopologyAwareFaceExtrude.extrude(source, topology, FloatArray(12), 0.5f))
        assertNull(TopologyAwareFaceExtrude.extrude(source, topology, frontFace, Float.NaN))
        assertNull(TopologyAwareFaceExtrude.extrude(source.copyOfRange(9, source.size), topology, frontFace, 0.5f))
        assertNull(TopologyAwareFaceExtrude.extrude(source, topology, frontFace, 0.5f, 1f))
    }

    @Test fun gizmoScaleChangesOnlyInsetCenterFaceAndLeavesOuterRingFixed() {
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extruded = TopologyAwareFaceExtrude.extrude(cubePositions(), topology, frontFace, 0.5f)!!
        val originalRing = extruded.topology.vertices.take(12)
        val scaled = ComponentGeometryTransform.scale(
            extruded.positions, extruded.extrudedFace,
            scaleX = 0.5f, scaleY = 0.5f, scaleZ = 1f,
            topology = extruded.topology
        )
        assertNotNull("Gizmo scale should transform the selected center cap", scaled)
        scaled!!
        val scaledTopology = scaled.meshTopology ?: error("Scaled center cap must retain mesh topology")
        assertTrue(MeshTopologyIntegrity.inspect(scaledTopology).isValidClosedSurface)
        originalRing.forEachIndexed { index, point ->
            val actual = scaledTopology.vertices[index]
            assertEquals(point.x, actual.x, 0.0001f)
            assertEquals(point.y, actual.y, 0.0001f)
            assertEquals(point.z, actual.z, 0.0001f)
        }
        assertEquals(-0.41f, scaled.selectionPositions[0], 0.0001f)
        assertEquals(-0.41f, scaled.selectionPositions[1], 0.0001f)
        assertEquals(1.5f, scaled.selectionPositions[2], 0.0001f)
    }

    @Test fun movingCenterCapChangesOnlyCapAndKeepsRingStationary() {
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extruded = TopologyAwareFaceExtrude.extrude(cubePositions(), topology, frontFace, 0.5f)!!
        val stationary = extruded.topology.vertices.take(12)
        val movedCap = extruded.extrudedFace.copyOf().also { cap ->
            for (i in 0..3) cap[i * 3 + 2] = 2.0f
        }
        val preview = TopologyAwareFaceExtrude.moveExtrudedCap(
            extruded.topology, extruded.extrudedFace, movedCap
        )
        assertNotNull(preview)
        preview!!
        assertTrue(MeshTopologyIntegrity.inspect(preview.topology).isValidClosedSurface)
        stationary.forEachIndexed { index, point ->
            assertEquals(point.x, preview.topology.vertices[index].x, 0.0001f)
            assertEquals(point.y, preview.topology.vertices[index].y, 0.0001f)
            assertEquals(point.z, preview.topology.vertices[index].z, 0.0001f)
        }
        assertEquals(2.0f, preview.extrudedFace[2], 0.0001f)
        assertEquals(1.5f, extruded.extrudedFace[2], 0.0001f)
    }

    @Test fun movingExtrudedCapRebuildsFromStableBaselineWithoutTopologyDrift() {
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extruded = TopologyAwareFaceExtrude.extrude(cubePositions(), topology, frontFace, 0.5f)!!
        fun capAt(z: Float) = extruded.extrudedFace.copyOf().also { cap ->
            for (i in 0..3) cap[i * 3 + 2] = z
        }
        val first = TopologyAwareFaceExtrude.moveExtrudedCap(extruded.topology, extruded.extrudedFace, capAt(2f))
        val second = TopologyAwareFaceExtrude.moveExtrudedCap(extruded.topology, extruded.extrudedFace, capAt(2.75f))
        assertNotNull(first)
        assertNotNull(second)
        first!!
        second!!
        assertEquals(extruded.topology.faces, first.topology.faces)
        assertEquals(extruded.topology.faces, second.topology.faces)
        assertEquals(extruded.topology.edges, first.topology.edges)
        assertEquals(extruded.topology.edges, second.topology.edges)
        assertEquals(2f, first.extrudedFace[2], 0.0001f)
        assertEquals(2.75f, second.extrudedFace[2], 0.0001f)
        assertEquals(1.5f, extruded.extrudedFace[2], 0.0001f)
    }

    @Test fun movingExtrudedCapRejectsInvalidOrCollapsedPreview() {
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extruded = TopologyAwareFaceExtrude.extrude(cubePositions(), topology, frontFace, 0.5f)!!
        assertNull(TopologyAwareFaceExtrude.moveExtrudedCap(extruded.topology, extruded.extrudedFace, FloatArray(12)))
        val collapsed = extruded.extrudedFace.copyOf().also { cap ->
            for (i in 0..3) {
                cap[i * 3] = 0f
                cap[i * 3 + 1] = 0f
                cap[i * 3 + 2] = 1.5f
            }
        }
        assertNull(TopologyAwareFaceExtrude.moveExtrudedCap(extruded.topology, extruded.extrudedFace, collapsed))
    }
}
