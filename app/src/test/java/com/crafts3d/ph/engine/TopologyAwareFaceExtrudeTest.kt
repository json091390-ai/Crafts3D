package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareFaceExtrudeTest {
    private fun cubePositions(): FloatArray {
        val buffer=PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private val frontFace=floatArrayOf(
        -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
    )

    @Test fun extrudesCubeFaceAndPreservesQuadConnectivity() {
        val source=cubePositions()
        val topology=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val result=TopologyAwareFaceExtrude.extrude(source,topology,frontFace,0.5f)
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(12,result.topology.vertices.size)
        assertEquals(20,result.topology.edges.size)
        assertEquals(10,result.topology.faces.size)
        assertEquals(20*9,result.positions.size)
        assertEquals(12,result.extrudedFace.size)
        assertEquals(8,result.topology.cutEdges.size)
        assertEquals(1.5f,result.extrudedFace[2],0.0001f)
        // Both the original cut loop and the moved cap loop are permanent cuts.
        val capFace = result.topology.faces.last { face ->
            face.vertices.size == 4 && face.vertices.all { it >= 8 }
        }
        for (i in 0..3) {
            val a = capFace.vertices[i]
            val b = capFace.vertices[(i + 1) % 4]
            assertTrue(result.topology.cutEdges.any {
                (it.a == a && it.b == b) || (it.a == b && it.b == a)
            })
        }
        // No quad's internal triangulation diagonal is stored as a topology edge.
        result.topology.faces.filter { it.vertices.size == 4 }.forEach { face ->
            for (i in 0..1) {
                val a = face.vertices[i]
                val b = face.vertices[i + 2]
                assertTrue(result.topology.edges.none {
                    (it.a == a && it.b == b) || (it.a == b && it.b == a)
                })
            }
        }
        // Both triangles of each side wall must be coplanar (same normal).
        for (wall in 0..3) {
            val start = result.positions.size - 72 + wall * 18
            val first = triangleNormal(result.positions, start)
            val second = triangleNormal(result.positions, start + 9)
            assertEquals(first[0], second[0], 0.0001f)
            assertEquals(first[1], second[1], 0.0001f)
            assertEquals(first[2], second[2], 0.0001f)
        }
    }

    private fun triangleNormal(values: FloatArray, start: Int): FloatArray {
        val ax=values[start+3]-values[start]; val ay=values[start+4]-values[start+1]; val az=values[start+5]-values[start+2]
        val bx=values[start+6]-values[start]; val by=values[start+7]-values[start+1]; val bz=values[start+8]-values[start+2]
        val nx=ay*bz-az*by; val ny=az*bx-ax*bz; val nz=ax*by-ay*bx
        val length=kotlin.math.sqrt(nx*nx+ny*ny+nz*nz)
        return floatArrayOf(nx/length,ny/length,nz/length)
    }

    private fun facePositions(topology: com.crafts3d.ph.scene.MeshTopology, faceIndex: Int): FloatArray {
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
        }
    }

    @Test fun canExtrudeRemainingOriginalFacesAfterFirstExtrusionAndKeepsCutEdges() {
        var positions = cubePositions()
        var topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val originalFaceIds = topology.faces.map { it.vertices }.toList()
        for (faceIds in originalFaceIds) {
            val faceIndex = topology.faces.indexOfFirst { it.vertices == faceIds }
            if (faceIndex < 0) continue
            val selected = facePositions(topology, faceIndex)
            val result = TopologyAwareFaceExtrude.extrude(positions, topology, selected, 0.25f)
            assertNotNull("Original face $faceIds should remain extrudable", result)
            result!!
            positions = result.positions
            topology = result.topology
            // Original perimeter is retained separately for the through-visible cut overlay.
            for (i in 0..3) {
                val a = faceIds[i]
                val b = faceIds[(i + 1) % 4]
                assertTrue(topology.edges.any {
                    (it.a == a && it.b == b) || (it.a == b && it.b == a)
                })
                assertTrue(topology.cutEdges.any {
                    (it.a == a && it.b == b) || (it.a == b && it.b == a)
                })
            }
        }
        assertTrue(topology.isValid())
        assertTrue("Every extrusion must retain earlier cut edges", topology.cutEdges.size >= 8)
        assertTrue(topology.cutEdges.all { edge ->
            topology.edges.any { (it.a == edge.a && it.b == edge.b) || (it.a == edge.b && it.b == edge.a) }
        })
    }

    @Test fun rejectsAmbiguousOrUnsupportedFaceWithoutChangingMesh() {
        val source=cubePositions()
        val topology=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        assertNull(TopologyAwareFaceExtrude.extrude(source,topology,FloatArray(12),0.5f))
        assertNull(TopologyAwareFaceExtrude.extrude(source,topology,frontFace,Float.NaN))
        assertNull(TopologyAwareFaceExtrude.extrude(source.copyOfRange(9,source.size),topology,frontFace,0.5f))
    }
}

    @Test fun movingExtrudedCapRebuildsFromStableBaselineWithoutTopologyDrift() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extruded = TopologyAwareFaceExtrude.extrude(source, topology, frontFace, 0.5f)
        assertNotNull(extruded)
        extruded!!

        fun capAt(z: Float) = extruded.extrudedFace.copyOf().also { cap ->
            for (i in 0..3) cap[i * 3 + 2] = z
        }

        val firstPreview = TopologyAwareFaceExtrude.moveExtrudedCap(
            extruded.topology, extruded.extrudedFace, capAt(2.0f)
        )
        val secondPreview = TopologyAwareFaceExtrude.moveExtrudedCap(
            extruded.topology, extruded.extrudedFace, capAt(2.75f)
        )

        assertNotNull(firstPreview)
        assertNotNull(secondPreview)
        firstPreview!!
        secondPreview!!
        assertTrue(firstPreview.topology.isValid())
        assertTrue(secondPreview.topology.isValid())
        assertEquals(extruded.topology.faces, firstPreview.topology.faces)
        assertEquals(extruded.topology.faces, secondPreview.topology.faces)
        assertEquals(extruded.topology.edges, firstPreview.topology.edges)
        assertEquals(extruded.topology.edges, secondPreview.topology.edges)
        assertEquals(2.0f, firstPreview.extrudedFace[2], 0.0001f)
        assertEquals(2.75f, secondPreview.extrudedFace[2], 0.0001f)
        // Repeated preview updates must not mutate or accumulate into the baseline.
        assertEquals(1.5f, extruded.extrudedFace[2], 0.0001f)
        assertEquals(1.5f, extruded.topology.vertices.last().z, 0.0001f)
    }

    @Test fun movingExtrudedCapRejectsInvalidOrCollapsedPreview() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extruded = TopologyAwareFaceExtrude.extrude(source, topology, frontFace, 0.5f)!!
        assertNull(
            TopologyAwareFaceExtrude.moveExtrudedCap(
                extruded.topology, extruded.extrudedFace, FloatArray(12)
            )
        )
        val collapsed = extruded.extrudedFace.copyOf().also { cap ->
            for (i in 0..3) {
                cap[i * 3] = 0f
                cap[i * 3 + 1] = 0f
                cap[i * 3 + 2] = 1.5f
            }
        }
        assertNull(
            TopologyAwareFaceExtrude.moveExtrudedCap(
                extruded.topology, extruded.extrudedFace, collapsed
            )
        )
    }

