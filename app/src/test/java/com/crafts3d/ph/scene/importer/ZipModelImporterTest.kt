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
}
