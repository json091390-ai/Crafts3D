package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareSubdivideTest {
    @Test fun subdividesPlaneIntoFourConnectedQuadFaces() {
        val source = MeshTopologyFactory.create(PrimitiveMesh.PLANE)
        assertNotNull(source)
        source!!
        assertTrue(source.isValid())
        assertEquals(1, source.faces.size)
        assertEquals(4, source.faces.single().vertices.size)

        val result = TopologyAwareSubdivide.subdivide(source)
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(9, result.topology.vertices.size)
        assertEquals(12, result.topology.edges.size)
        assertEquals(4, result.topology.faces.size)
        assertEquals(4, result.topology.subdivisionEdges.size)
        assertEquals(4 * 18, result.positions.size)
        assertTrue(result.topology.faces.all { it.vertices.size == 4 })
    }

    @Test fun subdividesAllSixCubeFacesAsOneConnectedMesh() {
        val source = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val result = TopologyAwareSubdivide.subdivide(source)
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(2, result.divisionsPerFaceSide)
        assertEquals(26, result.topology.vertices.size)
        assertEquals(48, result.topology.edges.size)
        assertEquals(24, result.topology.faces.size)
        assertTrue(result.topology.cutEdges.isEmpty())
        assertEquals(24, result.topology.subdivisionEdges.size)
        assertEquals(24 * 18, result.positions.size)

        result.topology.faces.forEach { face ->
            assertEquals(4, face.vertices.size)
            face.vertices.indices.forEach { index ->
                val a = face.vertices[index]
                val b = face.vertices[(index + 1) % face.vertices.size]
                assertTrue(result.topology.edges.any {
                    (it.a == a && it.b == b) || (it.a == b && it.b == a)
                })
            }
        }
        result.topology.faces.forEach { face ->
            val a = face.vertices[0]
            val c = face.vertices[2]
            assertFalse(result.topology.edges.any {
                (it.a == a && it.b == c) || (it.a == c && it.b == a)
            })
        }
    }

    @Test fun preservesExistingCutEdgesAndSubdividesAnExtrudedCube() {
        val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val front = floatArrayOf(
            -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f
        )
        val extruded = TopologyAwareFaceExtrude.extrude(
            PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.let { buffer ->
                FloatArray(buffer.remaining()).also { buffer.get(it) }
            },
            cube,
            front,
            0.5f
        )!!
        val result = TopologyAwareSubdivide.subdivide(extruded.topology)
        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(40, result.topology.faces.size)
        assertTrue(result.topology.cutEdges.size > extruded.topology.cutEdges.size)
        extruded.topology.cutEdges.forEach { old ->
            val start = extruded.topology.vertices[old.a]
            val end = extruded.topology.vertices[old.b]
            val segments = result.topology.cutEdges.count { edge ->
                val a = result.topology.vertices[edge.a]
                val b = result.topology.vertices[edge.b]
                (samePoint(a, start) && samePoint(b, end)) ||
                    (samePoint(a, end) && samePoint(b, start)) ||
                    pointOnSegment(a, start, end) || pointOnSegment(b, start, end)
            }
            assertTrue("Previous extrusion cut should remain represented", segments > 0)
        }
    }

    @Test fun rejectsUnsupportedOrInvalidTopologyWithoutPartialResult() {
        val cube = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        assertNull(TopologyAwareSubdivide.subdivide(cube, 0))
        assertNull(TopologyAwareSubdivide.subdivide(cube, 5))
        val unsupported = cube.copy(faces = listOf(MeshFace(listOf(0, 1, 2))) + cube.faces.drop(1))
        assertNull(TopologyAwareSubdivide.subdivide(unsupported))
        assertNull(TopologyAwareSubdivide.subdivide(cube.copy(edges = emptyList())))
    }

    private fun samePoint(a: com.crafts3d.ph.scene.Vector3, b: com.crafts3d.ph.scene.Vector3) =
        kotlin.math.abs(a.x - b.x) < 0.0001f &&
            kotlin.math.abs(a.y - b.y) < 0.0001f &&
            kotlin.math.abs(a.z - b.z) < 0.0001f

    private fun pointOnSegment(
        point: com.crafts3d.ph.scene.Vector3,
        start: com.crafts3d.ph.scene.Vector3,
        end: com.crafts3d.ph.scene.Vector3
    ): Boolean {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val dz = end.z - start.z
        val lengthSquared = dx * dx + dy * dy + dz * dz
        if (lengthSquared <= 0.000001f) return false
        val t = ((point.x - start.x) * dx + (point.y - start.y) * dy + (point.z - start.z) * dz) / lengthSquared
        if (t < -0.0001f || t > 1.0001f) return false
        val x = start.x + t * dx
        val y = start.y + t * dy
        val z = start.z + t * dz
        return kotlin.math.abs(point.x - x) < 0.0001f &&
            kotlin.math.abs(point.y - y) < 0.0001f &&
            kotlin.math.abs(point.z - z) < 0.0001f
    }
}
