package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareTwoSidedExtrudeTest {
    private val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private val source = run {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun face(index: Int): FloatArray {
        val polygon = topology.faces[index]
        return FloatArray(12).also { out ->
            polygon.vertices.forEachIndexed { vertexIndex, topologyIndex ->
                val point = topology.vertices[topologyIndex]
                out[vertexIndex * 3] = point.x
                out[vertexIndex * 3 + 1] = point.y
                out[vertexIndex * 3 + 2] = point.z
            }
        }
    }

    @Test
    fun extrudesLockedOpposingFacesInwardAndKeepsBothBoundaryLoops() {
        val result = TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(1), face(0), 0.25f
        )

        assertNotNull(result)
        result!!
        assertTrue(result.topology.isValid())
        assertEquals(14, result.topology.faces.size)
        assertEquals(16, result.topology.cutEdges.size)
        assertEquals(source.size + 144, result.positions.size)
        assertEquals(0.75f, result.firstFace[2], 0.0001f)
        assertEquals(-0.75f, result.secondFace[2], 0.0001f)
        assertEquals(0.25f, result.appliedDepth, 0.0001f)
    }

    @Test
    fun allowsOpposingCapsToReachAndCrossTheOriginalOppositeEnds() {
        val result = TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(1), face(0), 3f
        )

        assertNotNull(result)
        result!!
        assertEquals(3f, result.appliedDepth, 0.0001f)
        assertEquals(-2f, result.firstFace[2], 0.0001f)
        assertEquals(2f, result.secondFace[2], 0.0001f)
    }


    @Test
    fun extrudedTopologyRemainsClosedManifoldWithNoDegenerateTriangles() {
        val result = TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(1), face(0), 0.25f
        )!!
        val edgeUse = mutableMapOf<Pair<Int, Int>, Int>()
        result.topology.faces.forEach { polygon ->
            assertTrue(polygon.vertices.size >= 3)
            polygon.vertices.indices.forEach { index ->
                val a = polygon.vertices[index]
                val b = polygon.vertices[(index + 1) % polygon.vertices.size]
                val key = if (a < b) a to b else b to a
                edgeUse[key] = (edgeUse[key] ?: 0) + 1
            }
        }
        assertTrue("Every edge must belong to exactly two faces", edgeUse.values.all { it == 2 })
        assertEquals(result.topology.edges.size, edgeUse.size)

        for (offset in result.positions.indices step 9) {
            val ax = result.positions[offset + 3] - result.positions[offset]
            val ay = result.positions[offset + 4] - result.positions[offset + 1]
            val az = result.positions[offset + 5] - result.positions[offset + 2]
            val bx = result.positions[offset + 6] - result.positions[offset]
            val by = result.positions[offset + 7] - result.positions[offset + 1]
            val bz = result.positions[offset + 8] - result.positions[offset + 2]
            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            val nz = ax * by - ay * bx
            val areaTwice = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("Triangle at float offset $offset must have non-zero area", areaTwice > 0.00001f)
        }
    }

    @Test
    fun bothExtrusionBoundaryLoopsRemainPermanentCutEdges() {
        val result = TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(1), face(0), 0.25f
        )!!
        assertEquals(16, result.topology.cutEdges.size)
        assertTrue(result.topology.cutEdges.all { edge ->
            result.topology.edges.any { candidate ->
                (candidate.a == edge.a && candidate.b == edge.b) ||
                    (candidate.a == edge.b && candidate.b == edge.a)
            }
        })
    }


    @Test
    fun inwardScalePercentageMapsToFullOppositeEndTravel() {
        val first = face(1)
        val second = face(0)
        assertEquals(1f, PairedInwardDepth.calculate(first, second, 50)!!, 0.0001f)
        assertEquals(2f, PairedInwardDepth.calculate(first, second, 100)!!, 0.0001f)
        assertEquals(0.02f, PairedInwardDepth.calculate(first, second, 1)!!, 0.0001f)
    }

    @Test
    fun inwardScalePercentageIsClampedToOneThroughTwoHundred() {
        val first = face(1)
        val second = face(0)
        assertEquals(
            PairedInwardDepth.calculate(first, second, 1)!!,
            PairedInwardDepth.calculate(first, second, 0)!!,
            0.000001f
        )
        assertEquals(
            PairedInwardDepth.calculate(first, second, 200)!!,
            PairedInwardDepth.calculate(first, second, 201)!!,
            0.000001f
        )
    }

    @Test
    fun inwardScaleRejectsMalformedNonFiniteAndCoincidentFaces() {
        val valid = face(1)
        assertNull(PairedInwardDepth.calculate(FloatArray(9), valid, 50))
        assertNull(PairedInwardDepth.calculate(valid, FloatArray(11), 50))
        assertNull(PairedInwardDepth.calculate(valid.copyOf().also { it[0] = Float.NaN }, face(0), 50))
        assertNull(PairedInwardDepth.calculate(valid, valid.copyOf(), 50))
    }

    @Test
    fun inwardScaleCanReachTheOppositeEndWithoutMidpointClamp() {
        val first = face(1)
        val second = face(0)
        for (percent in listOf(1, 10, 25, 50, 75, 100, 150, 200)) {
            val depth = PairedInwardDepth.calculate(first, second, percent)!!
            assertTrue("Travel must be positive", depth > 0f)
        }
        assertEquals(2f, PairedInwardDepth.calculate(first, second, 100)!!, 0.0001f)
        assertEquals(3f, PairedInwardDepth.calculate(first, second, 150)!!, 0.0001f)
        assertEquals(4f, PairedInwardDepth.calculate(first, second, 200)!!, 0.0001f)
    }

    @Test
    fun rejectsAdjacentFacesAndDuplicateFacePair() {
        assertNull(TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(1), face(3), 0.25f
        ))
        assertNull(TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(1), face(1), 0.25f
        ))
    }
    @Test
    fun inwardExtrudeHasConsistentFaceWindingAndNoDegeneratePolygons() {
        val result = TopologyAwareTwoSidedExtrude.extrude(
            source, topology, face(1), face(0), 0.25f
        )!!
        val report = MeshTopologyIntegrity.inspect(result.topology)
        assertTrue("Extruded mesh must remain closed", report.closedManifold)
        assertTrue("Adjacent faces must traverse shared edges in opposite directions", report.consistentWinding)
        assertTrue("Extruded polygons must have non-zero area", report.nonDegenerateFaces)
        assertEquals(0, report.windingConflicts)
        assertEquals(0, report.degenerateFaces)
    }


    @Test
    fun pairedExtrudeFailsClosedForInvalidTopologyAndDegenerateRenderTriangles() {
        val first = face(1)
        val second = face(0)
        val open = topology.copy(faces = topology.faces.dropLast(1))
        assertNull(TopologyAwareTwoSidedExtrude.extrude(source, open, first, second, 0.25f))

        val reversedFaces = topology.faces.toMutableList()
        reversedFaces[0] = com.crafts3d.ph.scene.MeshFace(reversedFaces[0].vertices.reversed())
        val reversed = topology.copy(faces = reversedFaces)
        assertNull(TopologyAwareTwoSidedExtrude.extrude(source, reversed, first, second, 0.25f))

        val degenerateSource = source.copyOf().also {
            it[3] = it[0]
            it[4] = it[1]
            it[5] = it[2]
        }
        assertNull(TopologyAwareTwoSidedExtrude.extrude(degenerateSource, topology, first, second, 0.25f))
    }

}
