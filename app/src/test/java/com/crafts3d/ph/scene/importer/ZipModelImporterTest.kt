package com.crafts3d.ph.scene.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipModelImporterTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { stream ->
            entries.forEach { (name, value) ->
                stream.putNextEntry(ZipEntry(name))
                stream.write(value.toByteArray(Charsets.UTF_8))
                stream.closeEntry()
            }
        }
        return output.toByteArray()
    }

    @Test
    fun importsObjQuadFromZipAsTwoTriangles() {
        val obj = """
            o Test Plane
            v -1 0 -1
            v 1 0 -1
            v 1 0 1
            v -1 0 1
            f 1 2 3 4
        """.trimIndent()
        val imported = ZipModelImporter.read(ByteArrayInputStream(zip("models/plane.obj" to obj)))
        assertEquals(1, imported.size)
        assertEquals("Test Plane", imported.single().name)
        assertEquals(18, imported.single().positions.size)
        assertTrue(imported.single().positions.all { it.isFinite() })
    }

    @Test
    fun rejectsZipWithoutSupportedModel() {
        val failure = runCatching {
            ZipModelImporter.read(ByteArrayInputStream(zip("readme.txt" to "not a model")))
        }.exceptionOrNull()
        assertTrue(failure?.message?.contains("no supported", ignoreCase = true) == true)
    }

    @Test
    fun importsDirectObjFile() {
        val obj = """
            o Direct Model
            v 0 0 0
            v 1 0 0
            v 0 1 0
            f 1 2 3
        """.trimIndent()
        val imported = ZipModelImporter.readDocument(
            ByteArrayInputStream(obj.toByteArray(Charsets.UTF_8)),
            "direct.obj"
        )
        assertEquals("Direct Model", imported.single().name)
        assertEquals(9, imported.single().positions.size)
    }

    @Test
    fun preservesRiggedGltfSkinHierarchyAndAnimationSource() {
        val gltf = """{
            "asset":{"version":"2.0"},
            "buffers":[{"uri":"data:application/octet-stream;base64,AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","byteLength":60}],
            "bufferViews":[{"buffer":0,"byteLength":36},{"buffer":0,"byteLength":12},{"buffer":0,"byteLength":48}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":1,"componentType":5121,"count":3,"type":"VEC4"},{"bufferView":2,"componentType":5126,"count":3,"type":"VEC4"}],
            "materials":[{"pbrMetallicRoughness":{"baseColorFactor":[0.2,0.4,0.6,1.0]}}],
            "meshes":[{"name":"CharacterMesh","primitives":[{"attributes":{"POSITION":0,"JOINTS_0":1,"WEIGHTS_0":2},"material":0}]}],
            "nodes":[
                {"name":"RootJoint","translation":[1,0,0],"children":[1,2]},
                {"name":"Character","mesh":0,"skin":0,"translation":[2,0,0]},
                {"name":"CharacterClone","mesh":0,"skin":0,"translation":[0,3,0]}
            ],
            "skins":[{"name":"CharacterRig","joints":[0],"skeleton":0}],
            "animations":[{"name":"Idle","samplers":[],"channels":[]}]
        }"""
        val imported = ZipModelImporter.readDocument(
            ByteArrayInputStream(gltf.toByteArray(Charsets.UTF_8)),
            "character.gltf"
        )
        assertEquals(2, imported.size)
        val rigData = imported.first().rigDataJson
        assertTrue(imported.all { it.rigAssetId?.isNotBlank() == true })
        assertEquals(0, imported.first().sourceMeshIndex)
        assertEquals(0, imported.first().sourcePrimitiveIndex)
        assertEquals(listOf(1), imported.first().sourceNodeIndices)
        assertEquals(listOf(2), imported.last().sourceNodeIndices)
        assertEquals(3f, imported.first().positions[0], 0.0001f)
        assertEquals(1f, imported.last().positions[0], 0.0001f)
        assertEquals(3f, imported.last().positions[1], 0.0001f)
        assertEquals(0xFF336699.toInt(), imported.first().materialColor)
        assertTrue(rigData?.contains("CharacterRig") == true)
        assertTrue(rigData?.contains("RootJoint") == true)
        assertTrue(rigData?.contains("Idle") == true)
        assertTrue(rigData?.contains("data:application/octet-stream;base64,") == true)
    }

    @Test
    fun rejectsNodeSkinReferenceEvenWhenSkinArrayIsMissing() {
        val gltf = """{"asset":{"version":"2.0"},"nodes":[{"mesh":0,"skin":0}]}"""
        val failure = runCatching {
            ZipModelImporter.readDocument(
                ByteArrayInputStream(gltf.toByteArray(Charsets.UTF_8)),
                "invalid-skin.gltf"
            )
        }.exceptionOrNull()
        assertTrue(failure?.message?.contains("missing skin array") == true)
    }

    @Test
    fun rejectsRequiredGltfExtensionsInsteadOfImportingIncompleteGeometry() {
        val gltf = """{"asset":{"version":"2.0"},"extensionsRequired":["KHR_draco_mesh_compression"]}"""
        val failure = runCatching {
            ZipModelImporter.readDocument(
                ByteArrayInputStream(gltf.toByteArray(Charsets.UTF_8)),
                "compressed.gltf"
            )
        }.exceptionOrNull()
        assertTrue(failure?.message?.contains("extension") == true)
    }

    @Test
    fun rejectsPercentEncodedTraversalInGltfBufferUri() {
        val gltf = """{"asset":{"version":"2.0"},"buffers":[{"uri":"%2e%2e/outside.bin","byteLength":1}]}"""
        val archive = zip("models/character.gltf" to gltf)
        val failure = runCatching {
            ZipModelImporter.read(ByteArrayInputStream(archive))
        }.exceptionOrNull()
        assertTrue(failure?.message?.contains("unsafe buffer path") == true)
    }

    @Test
    fun rejectsSparseGltfVertexAccessorInsteadOfMisreadingIt() {
        val gltf = """{
            "asset":{"version":"2.0"},
            "buffers":[{"uri":"data:application/octet-stream;base64,AAAAAAAAAAAAAAAA","byteLength":12}],
            "bufferViews":[{"buffer":0,"byteLength":12}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":1,"type":"VEC3","sparse":{"count":1}}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0}}]}]
        }"""
        val failure = runCatching {
            ZipModelImporter.readDocument(
                ByteArrayInputStream(gltf.toByteArray(Charsets.UTF_8)),
                "sparse.gltf"
            )
        }.exceptionOrNull()
        assertTrue(failure?.message?.contains("unsupported normalized or sparse") == true)
    }

    @Test
    fun rejectsZipPathTraversal() {
        val failure = runCatching {
            ZipModelImporter.read(ByteArrayInputStream(zip("../outside.obj" to "not allowed")))
        }.exceptionOrNull()
        assertTrue(failure?.message?.contains("unsafe file path") == true)
    }

    @Test
    fun importsExtractedGltfFolderWithRelativeSidecarBuffer() {
        val gltf = """{
            "asset":{"version":"2.0"},
            "buffers":[{"uri":"mesh.bin","byteLength":36}],
            "bufferViews":[{"buffer":0,"byteLength":36}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"}],
            "meshes":[{"name":"Folder Model","primitives":[{"attributes":{"POSITION":0}}]}],
            "nodes":[{"name":"ModelNode","mesh":0,"translation":[4,0,0]}]
        }"""
        val imported = ZipModelImporter.readAssets(
            mapOf(
                "character/model.gltf" to gltf.toByteArray(Charsets.UTF_8),
                "character/mesh.bin" to ByteArray(36)
            )
        )

        assertEquals(1, imported.size)
        assertEquals("Folder Model", imported.single().name)
        assertEquals(4f, imported.single().positions[0], 0.0001f)
        assertEquals(listOf(0), imported.single().sourceNodeIndices)
    }

    @Test
    fun importsObjDiffuseMaterialColorFromMtlSidecar() {
        val obj = """
            mtllib materials/finish.mtl
            o Painted Triangle
            v 0 0 0
            v 1 0 0
            v 0 1 0
            usemtl Blue
            f 1 2 3
        """.trimIndent()
        val mtl = """
            newmtl Blue
            Kd 0.1 0.2 0.8
        """.trimIndent()
        val imported = ZipModelImporter.read(
            ByteArrayInputStream(zip(
                "models/triangle.obj" to obj,
                "models/materials/finish.mtl" to mtl
            ))
        )

        assertEquals(1, imported.size)
        assertEquals("Painted Triangle", imported.single().name)
        assertEquals(0xFF1A33CC.toInt(), imported.single().materialColor)
    }
}
