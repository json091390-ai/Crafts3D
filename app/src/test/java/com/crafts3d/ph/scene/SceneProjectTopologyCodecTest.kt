package com.crafts3d.ph.scene

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class SceneProjectTopologyCodecTest {
    private fun cubeTopology(): MeshTopology {
        val vertices=listOf(
            Vector3(-1f,-1f,-1f),Vector3(1f,-1f,-1f),Vector3(1f,1f,-1f),Vector3(-1f,1f,-1f),
            Vector3(-1f,-1f,1f),Vector3(1f,-1f,1f),Vector3(1f,1f,1f),Vector3(-1f,1f,1f)
        )
        val faces=listOf(
            MeshFace(listOf(0,3,2,1)),MeshFace(listOf(4,5,6,7)),
            MeshFace(listOf(0,4,7,3)),MeshFace(listOf(1,2,6,5)),
            MeshFace(listOf(3,7,6,2)),MeshFace(listOf(0,1,5,4))
        )
        val edgePairs=linkedSetOf<Pair<Int,Int>>()
        faces.forEach { face -> face.vertices.indices.forEach { i ->
            val a=face.vertices[i]; val b=face.vertices[(i+1)%face.vertices.size]
            edgePairs += if(a<b) a to b else b to a
        } }
        return MeshTopology(vertices,edgePairs.map{MeshEdge(it.first,it.second)},faces)
    }

    @Test fun currentSchemaRoundTripsExplicitTopology() {
        val identity=ProjectIdentity.create("Topology Test")
        val item=SceneObject(name="Cube",type=SceneObjectType.SHAPE,projectId=identity.id,meshTopology=cubeTopology())
        val decoded=SceneProjectCodec.decode(SceneProjectCodec.encode(identity,listOf(item)))
        assertNotNull(decoded)
        assertEquals(SceneProjectCodec.CURRENT_SCHEMA_VERSION, JSONObject(SceneProjectCodec.encode(identity,listOf(item))).getInt("schemaVersion"))
        assertEquals(cubeTopology(),decoded!!.objects.single().meshTopology)
        val withCut = cubeTopology().copy(cutEdges = listOf(MeshEdge(4,5), MeshEdge(5,6), MeshEdge(6,7), MeshEdge(7,4)))
        val cutItem = item.copy(meshTopology = withCut)
        val cutDecoded = SceneProjectCodec.decode(SceneProjectCodec.encode(identity,listOf(cutItem)))
        assertEquals(withCut, cutDecoded!!.objects.single().meshTopology)
    }

    @Test fun schemaThreeWithExplicitTopologyRemainsLoadable() {
        val identity = ProjectIdentity.create("Schema Three")
        val item = SceneObject(name = "Cube", type = SceneObjectType.SHAPE, projectId = identity.id, meshTopology = cubeTopology())
        val json = JSONObject(SceneProjectCodec.encode(identity, listOf(item)))
        json.put("schemaVersion", 3)
        json.getJSONArray("objects").getJSONObject(0).remove("smoothSurface")

        val decoded = SceneProjectCodec.decode(json.toString())
        assertNotNull(decoded)
        assertEquals(cubeTopology(), decoded!!.objects.single().meshTopology)
        assertEquals(false, decoded.objects.single().smoothSurface)
    }

    @Test fun schemaTwoWithoutTopologyRemainsLoadable() {
        val identity=ProjectIdentity.create("Legacy")
        val item=SceneObject(name="Cube",type=SceneObjectType.SHAPE,projectId=identity.id)
        val json=JSONObject(SceneProjectCodec.encode(identity,listOf(item)))
        json.put("schemaVersion",2)
        json.getJSONArray("objects").getJSONObject(0).remove("meshTopology")
        val decoded=SceneProjectCodec.decode(json.toString())
        assertNotNull(decoded)
        assertNull(decoded!!.objects.single().meshTopology)
    }

    @Test fun rejectsInvalidPersistedTopology() {
        val identity=ProjectIdentity.create("Invalid")
        val item=SceneObject(name="Cube",type=SceneObjectType.SHAPE,projectId=identity.id,meshTopology=cubeTopology())
        val json=JSONObject(SceneProjectCodec.encode(identity,listOf(item)))
        val topology=json.getJSONArray("objects").getJSONObject(0).getJSONObject("meshTopology")
        topology.getJSONArray("faces").getJSONArray(0).put(99)
        assertNull(SceneProjectCodec.decode(json.toString()))
        assertTrue(cubeTopology().isValid())
    }
}
