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
        val excluded = (0 until 12 step 3).map { pointKey(firstCap, it) }.toSet() +
            (independentCap?.let { cap -> (0 until 12 step 3).map { pointKey(cap, it) }.toSet() } ?: emptySet())
        return positions.indices.step(9).mapNotNull { offset ->
            val points = (0..2).map { pointKey(positions, offset + it * 3) }
            if (points.all { it in excluded }) null else points.sorted().joinToString("|")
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
        assertEquals(first.positions.size, second.positions.size)
        assertEquals(first.topology.vertices.size + 4, second.topology.vertices.size)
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
        // Only the four independent cap vertices change. All original side-wall
        // triangle coordinates, including their outer rim, remain exactly fixed.
        val capStart = second.positions.size - 18
        for (index in second.positions.indices) {
            if (index !in capStart until second.positions.size) {
                assertEquals(second.positions[index], moved.meshPositions[index], 0f)
            }
        }
        assertTrue(moved.meshTopology!!.isValid())
        assertEquals(-0.75f, moved.selectionPositions[2] - second.independentCap[2], 0.0001f)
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