package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadFacePickerTest {
    private fun cubePositions(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun facePositions(topology: com.crafts3d.ph.scene.MeshTopology, face: com.crafts3d.ph.scene.MeshFace): FloatArray =
        FloatArray(face.vertices.size * 3).also { output ->
            face.vertices.forEachIndexed { index, vertexIndex ->
                val point = topology.vertices[vertexIndex]
                output[index * 3] = point.x
                output[index * 3 + 1] = point.y
                output[index * 3 + 2] = point.z
            }
        }

    private fun triangleCenter(values: FloatArray, start: Int) = Vector3(
        (values[start] + values[start + 3] + values[start + 6]) / 3f,
        (values[start + 1] + values[start + 4] + values[start + 7]) / 3f,
        (values[start + 2] + values[start + 5] + values[start + 8]) / 3f
    )

    @Test fun everyRenderedTriangleResolvesToOneQuadAfterSequentialFaceExtrusions() {
        var positions = cubePositions()
        var topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val originalFaces = topology.faces.toList()
        var previousCutEdges = emptySet<com.crafts3d.ph.scene.MeshEdge>()

        for (originalFace in originalFaces) {
            val target = topology.faces.firstOrNull {
                it.vertices.toSet() == originalFace.vertices.toSet()
            } ?: continue
            val result = TopologyAwareFaceExtrude.extrude(
                positions,
                topology,
                facePositions(topology, target),
                0.5f
            )
            assertNotNull("Every original cube face must remain extrudable", result)
            result!!
            positions = result.positions
            topology = result.topology

            // This covers every visible render triangle, including the new cap and
            // both triangles of every wall. No triangle may become an editable face.
            for (start in positions.indices step 9) {
                val face = QuadFacePicker.resolve(topology, triangleCenter(positions, start))
                assertNotNull("Render triangle at offset $start must resolve to a quad", face)
                assertEquals(4, face!!.vertices.size)
            }

            assertTrue("Previously created cut boundaries must never disappear",
                topology.cutEdges.containsAll(previousCutEdges))
            assertTrue("Every cut boundary must remain a real topology edge",
                topology.cutEdges.all { cut ->
                    topology.edges.any { edge ->
                        (edge.a == cut.a && edge.b == cut.b) ||
                            (edge.a == cut.b && edge.b == cut.a)
                    }
                })
            previousCutEdges = topology.cutEdges.toSet()
        }

        // Keep the 12 original cube edges plus 4 new cap-perimeter edges
        // for each of the cube's 6 sequential face extrusions.
        assertEquals(36, topology.cutEdges.size)
    }
}
