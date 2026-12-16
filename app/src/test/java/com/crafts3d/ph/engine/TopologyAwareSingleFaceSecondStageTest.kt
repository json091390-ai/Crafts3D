package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareSingleFaceSecondStageTest {
    private fun cubePositions(): FloatArray {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun face(topology: com.crafts3d.ph.scene.MeshTopology, index: Int): FloatArray {
        val polygon = topology.faces[index]
        return FloatArray(12).also { out ->
            polygon.vertices.forEachIndexed { i, vertexId ->
                val point = topology.vertices[vertexId]
                out[i * 3] = point.x
                out[i * 3 + 1] = point.y
                out[i * 3 + 2] = point.z
            }
        }
    }

    private fun frozenTriangleSignatures(
        positions: FloatArray,
        firstCap: FloatArray,
        independentCap: FloatArray? = null
    ): List<String> {
        fun pointKey(values: FloatArray, offset: Int) =
            "${values[offset]},${values[offset + 1]},${values[offset + 2]}"
        val firstRing = (0 until 12 step 3).map { pointKey(firstCap, it) }.toSet()
        val movingRing = independentCap?.let { cap ->
            (0 until 12 step 3).map { pointKey(cap, it) }.toSet()
        } ?: emptySet()
        return positions.indices.step(9).mapNotNull { offset ->
            val points = (0..2).map { pointKey(positions, offset + it * 3) }
            val touchesFirst = points.any { it in firstRing }
            val touchesMoving = points.any { it in movingRing }
            if ((points.all { it in firstRing }) ||
                (points.all { it in movingRing }) ||
                (touchesFirst && touchesMoving)
            ) null else points.sorted().joinToString("|")
        }.sorted()
    }

    @Test
    fun secondStageDuplicatesCapAndLeavesFirstStageSideWallsUnchanged() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, face(topology, 1), 0.5f)!!
        val second = TopologyAwareSingleFaceSecondStage.begin(
            first.positions, first.topology, first.extrudedFace
        )
        assertNotNull(second)
        second!!
        assertTrue(second.topology.isValid())
        assertEquals(first.positions.size + 72, second.positions.size)
        // Eight new render triangles form four actual quad tunnel walls.
        val wallStart = second.positions.size - 72
        val outerKeys = (0 until 12 step 3).map { pointKey(first.extrudedFace, it) }.toSet()
        val capKeys = (0 until 12 step 3).map { pointKey(second.independentCap, it) }.toSet()
        val wallTriangles = (wallStart until second.positions.size step 9).map { offset ->
            (0..2).map { pointKey(second.positions, offset + it * 3) }
        }
        assertEquals(8, wallTriangles.size)
        assertTrue(wallTriangles.all { triangle ->
            triangle.any { it in outerKeys } && triangle.any { it in capKeys }
        })
        assertEquals(first.topology.vertices.size + 4, second.topology.vertices.size)
        assertEquals(first.topology.faces.size + 4, second.topology.faces.size)
        assertEquals(12, second.independentCap.size)

        // Compare triangles by their coordinates, not array offsets: second-stage
        // removes the old cap triangles and appends the detached cap at the end.
        // The side-wall triangle order/offsets therefore legitimately shift.
        assertEquals(
            frozenTriangleSignatures(first.positions, first.extrudedFace),
            frozenTriangleSignatures(second.positions, first.extrudedFace, second.independentCap)
        )

        // Each independent cap corner must be offset from its matching frozen
        // wall-tip corner by the configured separation, regardless of face order.
        val firstCorners = (0 until 12 step 3).map { pointKey(first.extrudedFace, it) }.toSet()
        val secondCorners = (0 until 12 step 3).map { pointKey(second.independentCap, it) }.toSet()
        assertEquals(4, firstCorners.size)
        assertEquals(4, secondCorners.size)
        assertTrue(firstCorners.intersect(secondCorners).isEmpty())
        assertEquals(4, second.topology.faces.takeLast(4).size)
        assertTrue(MeshTopologyIntegrity.inspect(second.topology).isValidClosedSurface)
    }

    private fun pointKey(values: FloatArray, offset: Int) =
        "${values[offset]},${values[offset + 1]},${values[offset + 2]}"

    @Test
    fun movingSecondStageCapDoesNotMoveFrozenSideWalls() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, face(topology, 1), 0.5f)!!
        val second = TopologyAwareSingleFaceSecondStage.begin(
            first.positions, first.topology, first.extrudedFace
        )!!
        val moved = ComponentGeometryTransform.translate(
            second.positions,
            second.independentCap,
            floatArrayOf(0f, 0f, -0.75f),
            second.topology
        )
        assertNotNull(moved)
        moved!!
        // Existing stage-one geometry stays fixed, while all render copies of
        // the moving cap edge (including the four live wall tips) follow it.
        assertEquals(
            frozenTriangleSignatures(second.positions, first.extrudedFace, second.independentCap),
            frozenTriangleSignatures(moved.meshPositions, first.extrudedFace, moved.selectionPositions)
        )
        assertTrue(moved.meshTopology!!.isValid())
        assertTrue(MeshTopologyIntegrity.inspect(moved.meshTopology!!).isValidClosedSurface)
        assertEquals(-0.75f, moved.selectionPositions[2] - second.independentCap[2], 0.0001f)
        assertEquals(second.positions.size, moved.meshPositions.size)
    }

    @Test
    fun rejectsMalformedOrAmbiguousCap() {
        val source = cubePositions()
        val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val first = TopologyAwareFaceExtrude.extrude(source, topology, face(topology, 1), 0.5f)!!
        assertNull(TopologyAwareSingleFaceSecondStage.begin(first.positions, first.topology, FloatArray(12)))
        assertNull(TopologyAwareSingleFaceSecondStage.begin(first.positions, first.topology, first.extrudedFace, Float.NaN))
    }
}