package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * End-to-end geometry regression for the paired-face workflow:
 * outward Extrude -> paired Scale -> repeated inward Extrude -> Face Delete.
 *
 * This is a pure geometry test; Android gesture routing and viewport appearance
 * still require device testing.
 */
class DualFaceWorkflowSequenceTest {
    private val initialTopology = MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
    private val initialPositions = run {
        val buffer = PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        FloatArray(buffer.remaining()).also { buffer.get(it) }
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

    private fun center(face: FloatArray): FloatArray = FloatArray(3) { axis ->
        (0 until 4).sumOf { face[it * 3 + axis].toDouble() }.toFloat() / 4f
    }

    private fun gap(first: FloatArray, second: FloatArray): Float {
        val a = center(first)
        val b = center(second)
        val dx = a[0] - b[0]
        val dy = a[1] - b[1]
        val dz = a[2] - b[2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun assertHealthy(topology: com.crafts3d.ph.scene.MeshTopology, stage: String) {
        val report = MeshTopologyIntegrity.inspect(topology)
        assertTrue("$stage: topology must remain closed", report.closedManifold)
        assertTrue("$stage: winding must remain consistent", report.consistentWinding)
        assertTrue("$stage: polygons must remain non-degenerate", report.nonDegenerateFaces)
        assertTrue("$stage: no winding conflicts", report.windingConflicts == 0)
        assertTrue("$stage: no degenerate faces", report.degenerateFaces == 0)
    }

    @Test
    fun fullPairedFaceSequenceKeepsMeshValidThroughFaceDelete() {
        var topology = initialTopology
        var positions = initialPositions
        var first = face(topology, 1)
        var second = face(topology, 0)

        // Step 1: paired outward Extrude.
        val outward = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            positions, topology, first, second, 0.5f
        )
        assertNotNull("Paired outward Extrude should succeed", outward)
        outward!!
        topology = outward.topology
        positions = outward.positions
        first = outward.firstFace
        second = outward.secondFace
        assertHealthy(topology, "after outward Extrude")

        // Step 2: paired Scale around the shared pair center.
        val scaled = ComponentGeometryTransform.scale(
            positions, first + second, 1.05f, 1.05f, 1.05f, topology
        )
        assertNotNull("Paired Scale should transform both faces", scaled)
        scaled!!
        topology = scaled.meshTopology!!
        positions = scaled.meshPositions
        first = scaled.selectionPositions.copyOfRange(0, 12)
        second = scaled.selectionPositions.copyOfRange(12, 24)
        assertHealthy(topology, "after paired Scale")

        // Step 3: repeatedly inward-Extrude until the two caps nearly meet.
        var inwardPasses = 0
        while (gap(first, second) > 0.01f && inwardPasses < 8) {
            val depth = PairedInwardDepth.calculate(first, second, 100)
            assertNotNull("A safe inward depth should exist before the caps meet", depth)
            val inward = TopologyAwareTwoSidedExtrude.extrude(
                positions, topology, first, second, depth!!
            )
            assertNotNull("Inward Extrude pass ${inwardPasses + 1} should succeed", inward)
            inward!!
            topology = inward.topology
            positions = inward.positions
            first = inward.firstFace
            second = inward.secondFace
            inwardPasses++
            assertHealthy(topology, "after inward Extrude pass $inwardPasses")
        }
        assertTrue("The workflow should reach the Face Delete threshold", gap(first, second) <= 0.02f)
        assertTrue("Inward Extrude should require a bounded number of passes", inwardPasses in 1..8)

        // Step 4: Face Delete creates a connected through-hole/tunnel.
        val cut = TopologyAwareThroughCut.cutThrough(positions, topology, first, second)
        assertNotNull("Face Delete should create the through-hole", cut)
        cut!!
        assertHealthy(cut.topology, "after Face Delete")
        assertTrue("Through-hole must retain permanent opening boundaries", cut.topology.cutEdges.isNotEmpty())
    }
}
