package com.crafts3d.ph.engine

import com.crafts3d.ph.scene.MeshEdge
import com.crafts3d.ph.scene.MeshFace
import com.crafts3d.ph.scene.MeshTopology
import com.crafts3d.ph.scene.PrimitiveMesh
import com.crafts3d.ph.scene.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TopologyAwareFaceDrivenThroughCutTest {
    private fun cubePositions(): FloatArray {
        val b=PrimitiveMeshFactory.create(PrimitiveMesh.CUBE).positions.duplicate()
        return FloatArray(b.remaining()).also { b.get(it) }
    }

    private val frontInset=floatArrayOf(
        -0.4f,-0.4f,1f, 0.4f,-0.4f,1f, 0.4f,0.4f,1f, -0.4f,0.4f,1f
    )

    private fun insetCube(): MeshTopology {
        val cube=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val vertices=cube.vertices+listOf(
            Vector3(-0.4f,-0.4f,1f), Vector3(0.4f,-0.4f,1f),
            Vector3(0.4f,0.4f,1f), Vector3(-0.4f,0.4f,1f)
        )
        val outer=listOf(4,5,6,7)
        val inner=listOf(8,9,10,11)
        val faces=cube.faces.filterNot { it.vertices==outer }.toMutableList()
        for(i in 0..3) {
            val next=(i+1)%4
            faces += MeshFace(listOf(outer[i],outer[next],inner[next],inner[i]))
        }
        faces += MeshFace(inner)
        val pairs=linkedSetOf<Pair<Int,Int>>()
        faces.forEach { face -> face.vertices.indices.forEach { i ->
            val a=face.vertices[i]; val b=face.vertices[(i+1)%face.vertices.size]
            pairs += if(a<b) a to b else b to a
        } }
        return MeshTopology(vertices,pairs.map { MeshEdge(it.first,it.second) },faces)
    }

    private fun extrudedAndDraggedThroughInsetCube(): Pair<MeshTopology,FloatArray> {
        val initial=insetCube()
        assertTrue(initial.isValid())
        val source=PrimitiveMeshFactory.createFromTopology(initial).positions.duplicate()
        val sourcePositions=FloatArray(source.remaining()).also { source.get(it) }
        val extrusion=TopologyAwareFaceExtrude.extrude(sourcePositions,initial,frontInset,0.5f)!!
        val cap=extrusion.extrudedFace.copyOf()
        for(i in 0..3) cap[i*3+2] = -1.5f
        val capKeys=(0..3).map { i -> Triple(cap[i*3].toBits(),cap[i*3+1].toBits(),cap[i*3+2].toBits()) }.toSet()
        val capFace=extrusion.topology.faces.single { face ->
            face.vertices.size==4 && face.vertices.map { id ->
                val p=extrusion.topology.vertices[id]
                Triple(p.x.toBits(),p.y.toBits(),p.z.toBits())
            }.toSet()==(0..3).map { i ->
                val p=extrusion.extrudedFace
                Triple(p[i*3].toBits(),p[i*3+1].toBits(),p[i*3+2].toBits())
            }.toSet()
        }
        val moved=extrusion.topology.vertices.toMutableList()
        capFace.vertices.forEachIndexed { i,id ->
            moved[id]=Vector3(cap[i*3],cap[i*3+1],cap[i*3+2])
        }
        return extrusion.topology.copy(vertices=moved) to cap
    }

    @Test fun splitsLargerTargetQuadAndCommitsInsetThroughHole() {
        val (topology,cap)=extrudedAndDraggedThroughInsetCube()
        val result=TopologyAwareFaceDrivenThroughCut.commit(topology,cap)
        assertNotNull(result)
        result!!
        assertEquals(16,result.topology.faces.size)
        val integrity=MeshTopologyIntegrity.inspect(result.topology)
        assertTrue("expected closed manifold, got $integrity",integrity.isValidClosedSurface)
        assertTrue(result.positions.isNotEmpty())
        assertEquals(0,result.positions.size%9)
    }

    @Test fun rejectsCapThatHasNotPassedTargetFace() {
        val initial=MeshTopologyFactory.create(PrimitiveMesh.CUBE)!!
        val extrusion=TopologyAwareFaceExtrude.extrude(cubePositions(),initial,
            floatArrayOf(-1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,1f,1f),0.5f)!!
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(extrusion.topology,extrusion.extrudedFace))
    }

    @Test fun rejectsAmbiguousOrMalformedCap() {
        val (topology,cap)=extrudedAndDraggedThroughInsetCube()
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(topology,FloatArray(12)))
        assertNull(TopologyAwareFaceDrivenThroughCut.commit(topology,cap.copyOfRange(0,9)))
    }
}
