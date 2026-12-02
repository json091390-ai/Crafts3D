package com.crafts3d.ph.scene

import org.json.JSONArray
import org.json.JSONObject

/** Versioned, deterministic JSON representation of a complete Crafts3D scene. */
data class SceneProjectDocument(
    val identity: ProjectIdentity,
    val objects: List<SceneObject>
)

object SceneProjectCodec {
    const val CURRENT_SCHEMA_VERSION = 2
    const val FILE_EXTENSION = "c3d"
    const val MIME_TYPE = "application/x-c3d"

    fun encode(identity: ProjectIdentity, objects: List<SceneObject>): String {
        require(identity.id.isNotBlank() && identity.name.isNotBlank())
        require(objects.all { it.projectId == identity.id })
        val root = JSONObject()
            .put("format", "crafts3d")
            .put("schemaVersion", CURRENT_SCHEMA_VERSION)
            .put("project", JSONObject()
                .put("id", identity.id)
                .put("name", identity.name))
        val items = JSONArray()
        objects.forEach { item ->
            val transform = item.transform
            items.put(JSONObject()
                .put("id", item.id)
                .put("name", item.name)
                .put("type", item.type.name)
                .put("primitive", item.primitive.name)
                .put("selectable", item.selectable)
                .put("visible", item.visible)
                .put("locked", item.locked)
                .put("parentId", item.parentId ?: JSONObject.NULL)
                .put("projectId", item.projectId)
                .put("transform", JSONObject()
                    .put("position", vectorJson(transform.position))
                    .put("rotation", vectorJson(transform.rotation))
                    .put("scale", vectorJson(transform.scale)))
                .put("meshPositions", item.meshPositions?.let { positions -> JSONArray().apply { positions.forEach { put(it.toDouble()) } } } ?: JSONObject.NULL))
        }
        root.put("objects", items)
        return root.toString()
    }

    /** Returns null for malformed, unsupported, or internally inconsistent files. */
    fun decode(source: String): SceneProjectDocument? {
        return try {
        val root = JSONObject(source)
        if (root.getString("format") != "crafts3d" ||
            root.getInt("schemaVersion") !in 1..CURRENT_SCHEMA_VERSION
        ) return null

        val project = root.getJSONObject("project")
        val identity = ProjectIdentity(
            id = project.getString("id"),
            name = project.getString("name")
        )
        if (identity.id.isBlank() || identity.name.isBlank()) return null

        val array = root.getJSONArray("objects")
        val restored = ArrayList<SceneObject>(array.length())
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val transform = item.getJSONObject("transform")
            val parent = item.opt("parentId")
            val projectId = item.getString("projectId")
            if (projectId != identity.id) return null
            restored += SceneObject(
                id = item.getString("id"),
                name = item.getString("name"),
                type = SceneObjectType.valueOf(item.getString("type")),
                primitive = PrimitiveMesh.valueOf(item.getString("primitive")),
                transform = Transform3D(
                    position = readVector(transform.getJSONObject("position")),
                    rotation = readVector(transform.getJSONObject("rotation")),
                    scale = readVector(transform.getJSONObject("scale"))
                ),
                selectable = item.getBoolean("selectable"),
                visible = item.getBoolean("visible"),
                locked = item.getBoolean("locked"),
                parentId = if (parent == null || parent === JSONObject.NULL) null else parent as String,
                projectId = projectId,
                meshPositions = item.optJSONArray("meshPositions")?.let { values ->
                    if (values.length() < 9 || values.length() % 9 != 0 || values.length() > 900000) return null
                    List(values.length()) { values.getDouble(it).toFloat().also { value -> if (!value.isFinite()) return null } }
                }
            )
        }
        if (restored.map { it.id }.distinct().size != restored.size) return null
        if (restored.any { it.id.isBlank() || it.name.isBlank() || it.parentId == it.id }) return null
        val byId = restored.associateBy { it.id }
        if (restored.any { it.parentId != null && !byId.containsKey(it.parentId) }) return null
        for (item in restored) {
            val visited = mutableSetOf<String>()
            var parentId = item.parentId
            while (parentId != null) {
                if (!visited.add(parentId)) return null
                parentId = byId[parentId]?.parentId
            }
        }
        SceneProjectDocument(identity, restored)
        } catch (_: Exception) {
            null
        }
    }

    private fun vectorJson(value: Vector3) = JSONObject()
        .put("x", value.x.toDouble())
        .put("y", value.y.toDouble())
        .put("z", value.z.toDouble())

    private fun readVector(value: JSONObject) = Vector3(
        x = value.getDouble("x").toFloat(),
        y = value.getDouble("y").toFloat(),
        z = value.getDouble("z").toFloat()
    )
}
