package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairedFaceComponentTransformTest {
    private val topology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private val mesh = run {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        FloatArray(buffer.remaining()).also { buffer.get(it) }
    }
    private val first = face(1)
    private val second = face(0)
    private val pair = first + second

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

    private fun center(points: FloatArray): FloatArray {
        val result = FloatArray(3)
        val count = points.size / 3
        for (index in points.indices step 3) {
            result[0] += points[index] / count
            result[1] += points[index + 1] / count
            result[2] += points[index + 2] / count
        }
        return result
    }

    private fun pairMidpoint(points: FloatArray): FloatArray {
        val a = center(points.copyOfRange(0, 12))
        val b = center(points.copyOfRange(12, 24))
        return FloatArray(3) { (a[it] + b[it]) * 0.5f }
    }

    @Test
    fun moveTransformsBothLockedFacesTogetherAndPreservesTheirMidpointOffset() {
        val result = ComponentGeometryTransform.translate(
            mesh, pair, floatArrayOf(0.2f, -0.1f, 0.3f), topology
        )
        assertNotNull(result)
        result!!
        val a = center(result.selectionPositions.copyOfRange(0, 12))
        val b = center(result.selectionPositions.copyOfRange(12, 24))
        assertEquals(0.2f, a[0], 0.0001f)
        assertEquals(-0.1f, a[1], 0.0001f)
        assertEquals(1.3f, a[2], 0.0001f)
        assertEquals(0.2f, b[0], 0.0001f)
        assertEquals(-0.1f, b[1], 0.0001f)
        assertEquals(-0.7f, b[2], 0.0001f)
        assertTrue(MeshTopologyIntegrity.inspect(result.meshTopology!!).isValidClosedSurface)
    }

    @Test
    fun rotateTransformsBothLockedFacesAroundTheirSharedCenter() {
        val result = ComponentGeometryTransform.rotate(
            mesh, pair, ComponentAxis.Y, 90f, topology
        )
        assertNotNull(result)
        result!!
        val midpoint = pairMidpoint(result.selectionPositions)
        assertEquals(0f, midpoint[0], 0.0001f)
        assertEquals(0f, midpoint[1], 0.0001f)
        assertEquals(0f, midpoint[2], 0.0001f)
        val a = center(result.selectionPositions.copyOfRange(0, 12))
        val b = center(result.selectionPositions.copyOfRange(12, 24))
        assertEquals(1f, kotlin.math.abs(a[0]), 0.0001f)
        assertEquals(1f, kotlin.math.abs(b[0]), 0.0001f)
        assertTrue(MeshTopologyIntegrity.inspect(result.meshTopology!!).isValidClosedSurface)
    }

    @Test
    fun scaleTransformsBothLockedFacesAndKeepsSharedCenter() {
        val result = ComponentGeometryTransform.scale(
            mesh, pair, 1.2f, 1.2f, 1.2f, topology
        )
        assertNotNull(result)
        result!!
        val midpoint = pairMidpoint(result.selectionPositions)
        assertEquals(0f, midpoint[0], 0.0001f)
        assertEquals(0f, midpoint[1], 0.0001f)
        assertEquals(0f, midpoint[2], 0.0001f)
        val a = center(result.selectionPositions.copyOfRange(0, 12))
        val b = center(result.selectionPositions.copyOfRange(12, 24))
        assertEquals(1.2f, kotlin.math.abs(a[2]), 0.0001f)
        assertEquals(1.2f, kotlin.math.abs(b[2]), 0.0001f)
        assertTrue(MeshTopologyIntegrity.inspect(result.meshTopology!!).isValidClosedSurface)
    }
    @Test
    fun scaleAxisCanPullBothLockedOpposingFacesInwardTogether() {
        // The selected pair is the opposing front/back (+Z/-Z) faces.
        // A factor below one on Z must pull both caps toward the object's center.
        val result = ComponentGeometryTransform.scale(
            mesh, pair, 1f, 1f, 0.6f, topology
        )
        assertNotNull(result)
        result!!
        val a = center(result.selectionPositions.copyOfRange(0, 12))
        val b = center(result.selectionPositions.copyOfRange(12, 24))
        assertEquals(0.6f, kotlin.math.abs(a[2]), 0.0001f)
        assertEquals(0.6f, kotlin.math.abs(b[2]), 0.0001f)
        val midpoint = pairMidpoint(result.selectionPositions)
        assertEquals(0f, midpoint[0], 0.0001f)
        assertEquals(0f, midpoint[1], 0.0001f)
        assertEquals(0f, midpoint[2], 0.0001f)
        assertTrue(MeshTopologyIntegrity.inspect(result.meshTopology!!).isValidClosedSurface)
    }

}
