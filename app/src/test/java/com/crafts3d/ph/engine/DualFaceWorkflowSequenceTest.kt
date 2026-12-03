package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.PrimitiveMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * End-to-end geometry regression for the exact two-stage paired-face workflow:
 * first outward Extrude -> paired Scale adjustment -> second outward Extrude ->
 * full inward Scale travel through the center -> Face Delete.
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

    private fun distance(a: FloatArray, b: FloatArray): Float {
        val dx = a[0] - b[0]
        val dy = a[1] - b[1]
        val dz = a[2] - b[2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun gap(first: FloatArray, second: FloatArray): Float =
        distance(center(first), center(second))

    private fun selectedFaceIds(
        topology: com.crafts3d.ph.scene.MeshTopology,
        selected: FloatArray
    ): Set<Int> {
        val points = (0 until 12 step 3).map { offset ->
            floatArrayOf(selected[offset], selected[offset + 1], selected[offset + 2])
        }
        val face = topology.faces.firstOrNull { candidate ->
            candidate.vertices.size == 4 && candidate.vertices.all { vertexId ->
                val point = topology.vertices[vertexId]
                points.any { selectedPoint ->
                    distance(
                        floatArrayOf(point.x, point.y, point.z),
                        selectedPoint
                    ) <= 0.0001f
                }
            }
        } ?: error("Selected cap face must exist in the second-outward baseline")
        return face.vertices.toSet()
    }

    private fun assertWithinBounds(
        reference: com.crafts3d.ph.scene.MeshTopology,
        candidate: com.crafts3d.ph.scene.MeshTopology,
        stage: String
    ) {
        val minX = reference.vertices.minOf { it.x } - 0.0002f
        val minY = reference.vertices.minOf { it.y } - 0.0002f
        val minZ = reference.vertices.minOf { it.z } - 0.0002f
        val maxX = reference.vertices.maxOf { it.x } + 0.0002f
        val maxY = reference.vertices.maxOf { it.y } + 0.0002f
        val maxZ = reference.vertices.maxOf { it.z } + 0.0002f
        candidate.vertices.forEach { point ->
            assertTrue("$stage: x must stay within the original outer ends", point.x in minX..maxX)
            assertTrue("$stage: y must stay within the original outer ends", point.y in minY..maxY)
            assertTrue("$stage: z must stay within the original outer ends", point.z in minZ..maxZ)
        }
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
    fun fullTwoStagePairedFaceSequenceKeepsMeshValidThroughFaceDelete() {
        var topology = initialTopology
        var positions = initialPositions
        var first = face(topology, 1)
        var second = face(topology, 0)

        // Step 1: first paired outward Extrude.
        val firstOutward = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            positions, topology, first, second, 0.5f
        )
        assertNotNull("First paired outward Extrude should succeed", firstOutward)
        firstOutward!!
        topology = firstOutward.topology
        positions = firstOutward.positions
        first = firstOutward.firstFace
        second = firstOutward.secondFace
        assertHealthy(topology, "after first outward Extrude")

        // Step 2: resize the locked pair together before the second Extrude.
        val adjusted = ComponentGeometryTransform.scale(
            positions, first + second, 1.05f, 1.05f, 1.05f, topology
        )
        assertNotNull("Paired Scale adjustment should transform both faces", adjusted)
        adjusted!!
        topology = adjusted.meshTopology!!
        positions = adjusted.meshPositions
        first = adjusted.selectionPositions.copyOfRange(0, 12)
        second = adjusted.selectionPositions.copyOfRange(12, 24)
        assertHealthy(topology, "after first paired Scale")

        // Step 3: second paired outward Extrude, using the adjusted face geometry.
        val secondOutward = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            positions, topology, first, second, 0.5f
        )
        assertNotNull("Second paired outward Extrude should succeed", secondOutward)
        secondOutward!!
        topology = secondOutward.topology
        positions = secondOutward.positions
        first = secondOutward.firstFace
        second = secondOutward.secondFace
        assertHealthy(topology, "after second outward Extrude")

        // Face Delete must use this exact second-outward baseline, not preview walls.
        val tunnelBaselinePositions = positions.copyOf()
        val tunnelBaselineTopology = topology
        val tunnelBaselineFirst = first.copyOf()
        val tunnelBaselineSecond = second.copyOf()
        val originalGap = gap(first, second)

        // Step 4: Scale-axis travel is user-controlled and is not capped at 200%.
        // Simulate dragging well beyond the opposite ends (3.25x the original gap).
        val requestedTravel = originalGap * 3.25f
        val inward = TopologyAwareTwoSidedExtrude.extrude(
            positions, topology, first, second, requestedTravel
        )
        assertNotNull("Both opposing caps must pass through and beyond the opposite ends", inward)
        inward!!
        val firstTravel = distance(center(first), center(inward.firstFace))
        val secondTravel = distance(center(second), center(inward.secondFace))
        assertEquals("First cap must follow the full user-controlled travel", requestedTravel, firstTravel, 0.0001f)
        assertEquals("Second cap must follow the full user-controlled travel", requestedTravel, secondTravel, 0.0001f)
        assertHealthy(inward.topology, "after unbounded inward travel")

        // Step 5: Face Delete removes the caps and connects a clean through-tunnel.
        val cut = TopologyAwareThroughCut.cutThrough(
            tunnelBaselinePositions,
            tunnelBaselineTopology,
            tunnelBaselineFirst,
            tunnelBaselineSecond
        )
        assertNotNull("Face Delete should create the through-hole", cut)
        cut!!
        assertHealthy(cut.topology, "after Face Delete")
        assertTrue("Through-hole must retain permanent opening boundaries", cut.topology.cutEdges.isNotEmpty())
        val removedFirstCapIds = selectedFaceIds(tunnelBaselineTopology, tunnelBaselineFirst)
        val removedSecondCapIds = selectedFaceIds(tunnelBaselineTopology, tunnelBaselineSecond)
        assertTrue("Face Delete must not leave the first solid cap blocking the opening",
            cut.topology.faces.none { it.vertices.toSet() == removedFirstCapIds })
        assertTrue("Face Delete must not leave the opposite solid cap blocking the opening",
            cut.topology.faces.none { it.vertices.toSet() == removedSecondCapIds })
    }
    @Test
    fun secondOutwardExtensionsRetractWithCapsAndDeleteUsesCleanPreSecondBaseline() {
        var topology = initialTopology
        var positions = initialPositions
        var first = face(topology, 1)
        var second = face(topology, 0)

        val firstOutward = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            positions, topology, first, second, 0.5f
        )
        assertNotNull(firstOutward)
        firstOutward!!
        topology = firstOutward.topology
        positions = firstOutward.positions
        first = firstOutward.firstFace
        second = firstOutward.secondFace

        val adjusted = ComponentGeometryTransform.scale(
            positions, first + second, 1.05f, 1.05f, 1.05f, topology
        )
        assertNotNull(adjusted)
        adjusted!!
        topology = adjusted.meshTopology!!
        positions = adjusted.meshPositions
        first = adjusted.selectionPositions.copyOfRange(0, 12)
        second = adjusted.selectionPositions.copyOfRange(12, 24)

        // This is the clean geometry to which the second outward extensions attach.
        val retractBasePositions = positions.copyOf()
        val retractBaseTopology = topology
        val retractBaseFirst = first.copyOf()
        val retractBaseSecond = second.copyOf()

        val secondOutward = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
            positions, topology, first, second, 0.5f
        )
        assertNotNull(secondOutward)
        secondOutward!!
        val outerGap = gap(secondOutward.firstFace, secondOutward.secondFace)

        // At this travel both moving caps reach the opposite outer ends.
        // The signed extrusion is measured from the pre-second-extrude roots,
        // so the second outward walls are regenerated and pulled inward with them.
        val requestedTravel = outerGap
        val signedDepth = requestedTravel - secondOutward.appliedDepth
        assertTrue("The pass-through target must lie beyond the opposite root faces", signedDepth > 0f)
        val inward = TopologyAwareTwoSidedExtrude.extrude(
            retractBasePositions,
            retractBaseTopology,
            retractBaseFirst,
            retractBaseSecond,
            signedDepth
        )
        assertNotNull("Both outward extensions must retract with their locked caps", inward)
        inward!!
        assertHealthy(inward.topology, "after extension retraction and pass-through")
        assertWithinBounds(secondOutward.topology, inward.topology, "after extension retraction")
        assertEquals(
            "First moving cap must reach the opposite outward end",
            requestedTravel,
            distance(center(secondOutward.firstFace), center(inward.firstFace)),
            0.0002f
        )
        assertEquals(
            "Second moving cap must reach the opposite outward end",
            requestedTravel,
            distance(center(secondOutward.secondFace), center(inward.secondFace)),
            0.0002f
        )

        // Face Delete is rebuilt from the pre-second-extrude mesh, so none of the
        // second outward extension geometry survives the final through-hole.
        val cut = TopologyAwareThroughCut.cutThrough(
            retractBasePositions,
            retractBaseTopology,
            retractBaseFirst,
            retractBaseSecond
        )
        assertNotNull("Face Delete should create a clear tunnel from the clean baseline", cut)
        cut!!
        assertHealthy(cut.topology, "after clean-baseline Face Delete")
        assertWithinBounds(retractBaseTopology, cut.topology, "after Face Delete")
        assertTrue("Permanent black cutting boundaries must remain", cut.topology.cutEdges.isNotEmpty())
        assertTrue(
            "First solid cap must be removed",
            cut.topology.faces.none { it.vertices.toSet() == selectedFaceIds(retractBaseTopology, retractBaseFirst) }
        )
        assertTrue(
            "Opposite solid cap must be removed",
            cut.topology.faces.none { it.vertices.toSet() == selectedFaceIds(retractBaseTopology, retractBaseSecond) }
        )
    }

}
