package com.crafts3d.ph.scene

import com.crafts3d.ph.animation.AnimationChannel
import com.crafts3d.ph.animation.AnimationClip
import com.crafts3d.ph.animation.AnimationInterpolation
import com.crafts3d.ph.animation.AnimationKeyframe
import com.crafts3d.ph.animation.AnimationTrack
import com.crafts3d.ph.animation.AnimationState
import com.crafts3d.ph.animation.AnimationStateMode
import org.json.JSONArray
import org.json.JSONObject

/** Versioned, deterministic JSON representation of a complete Crafts3D scene. */
data class SceneProjectDocument(
    val identity: ProjectIdentity,
    val objects: List<SceneObject>,
    val activeCameraId: String? = null,
    val animationClips: List<AnimationClip> = emptyList(),
    val activeAnimationClipId: String? = animationClips.firstOrNull()?.id,
    val animationStates: List<AnimationState> = emptyList()
)

object SceneProjectCodec {
    const val CURRENT_SCHEMA_VERSION = 8
    const val FILE_EXTENSION = "c3d"
    const val MIME_TYPE = "application/x-c3d"

    fun encode(
        identity: ProjectIdentity,
        objects: List<SceneObject>,
        activeCameraId: String? = null,
        animationClips: List<AnimationClip> = emptyList(),
        activeAnimationClipId: String? = animationClips.firstOrNull()?.id,
        animationStates: List<AnimationState> = emptyList()
    ): String {
        require(identity.id.isNotBlank() && identity.name.isNotBlank())
        require(objects.all { it.projectId == identity.id })
        require(animationClips.size <= 256) { "Too many animation clips" }
        require(animationStates.size <= 256) { "Too many animation States" }
        require(animationStates.map { it.id }.distinct().size == animationStates.size) { "Animation State IDs must be unique" }
        require(animationClips.map { it.id }.distinct().size == animationClips.size) { "Animation clip IDs must be unique" }
        require(if (animationClips.isEmpty()) activeAnimationClipId == null else animationClips.any { it.id == activeAnimationClipId }) {
            "Active animation clip ID must reference a saved clip"
        }
        val objectById = objects.associateBy { it.id }
        val totalTracks = animationClips.sumOf { it.tracks.size }
        val totalKeyframes = animationClips.sumOf { clip -> clip.tracks.sumOf { it.keyframes.size } }
        require(totalTracks <= 4096 && totalKeyframes <= 100_000) { "Animation data exceeds project limits" }
        require(animationClips.all { clip -> clip.tracks.all { track ->
            val target = objectById[track.objectId]
            target != null && target.type != SceneObjectType.CAMERA && target.type != SceneObjectType.GROUP &&
                track.keyframes.all { it.frame in clip.startFrame..clip.endFrame }
        } }) { "Animation data references invalid scene objects or frame ranges" }
        val totalStateTracks = animationStates.sumOf { it.tracks.size }
        val totalStateKeyframes = animationStates.sumOf { state -> state.tracks.sumOf { it.keyframes.size } }
        require(totalStateTracks <= 4096 && totalStateKeyframes <= 100_000) { "Animation State data exceeds project limits" }
        require(animationStates.all { state ->
            state.initialPose.keys.all { objectById.containsKey(it) } &&
                state.tracks.all { track ->
                    val target = objectById[track.objectId]
                    target != null && target.type != SceneObjectType.CAMERA && target.type != SceneObjectType.GROUP
                }
        }) { "Animation State references invalid scene objects" }
        val root = JSONObject()
            .put("format", "crafts3d")
            .put("schemaVersion", CURRENT_SCHEMA_VERSION)
            .put("project", JSONObject()
                .put("id", identity.id)
                .put("name", identity.name))
            .put("activeCameraId", activeCameraId ?: JSONObject.NULL)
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
                .put("meshPositions", item.meshPositions?.let { positions -> JSONArray().apply { positions.forEach { put(it.toDouble()) } } } ?: JSONObject.NULL)
                .put("meshTopology", item.meshTopology?.let(::topologyJson) ?: JSONObject.NULL)
                .put("materialColor", item.materialColor ?: JSONObject.NULL)
                .put("smoothSurface", item.smoothSurface)
                .put("cameraPerspective", item.cameraPerspective?.let(::cameraPerspectiveJson) ?: JSONObject.NULL))
        }
        root.put("objects", items)
        root.put("animationClips", JSONArray().apply { animationClips.forEach { put(animationClipJson(it)) } })
        root.put("activeAnimationClipId", activeAnimationClipId ?: JSONObject.NULL)
        root.put("animationStates", JSONArray().apply { animationStates.forEach { put(animationStateJson(it)) } })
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

        val activeCameraValue = root.opt("activeCameraId")
        val activeCameraId = if (activeCameraValue == null || activeCameraValue === JSONObject.NULL) null else activeCameraValue as String
        val array = root.getJSONArray("objects")
        val restored = ArrayList<SceneObject>(array.length())
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val transform = item.getJSONObject("transform")
            val parent = item.opt("parentId")
            val projectId = item.getString("projectId")
            val objectType = SceneObjectType.valueOf(item.getString("type"))
            if (projectId != identity.id) return null
            val cameraPerspective = if (objectType == SceneObjectType.CAMERA) {
                readCameraPerspective(item.optJSONObject("cameraPerspective") ?: return null) ?: return null
            } else {
                if (item.has("cameraPerspective") && !item.isNull("cameraPerspective")) return null
                null
            }
            restored += SceneObject(
                id = item.getString("id"),
                name = item.getString("name"),
                type = objectType,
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
                },
                meshTopology = if (item.has("meshTopology") && !item.isNull("meshTopology")) {
                    readTopology(item.optJSONObject("meshTopology") ?: return null)?.also {
                        if (!it.isValid()) return null
                    } ?: return null
                } else null,
                materialColor = if (item.has("materialColor") && !item.isNull("materialColor")) item.getInt("materialColor") else null,
                smoothSurface = item.optBoolean("smoothSurface", false),
                cameraPerspective = cameraPerspective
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
        if (activeCameraId != null && restored.none { it.id == activeCameraId && it.type == SceneObjectType.CAMERA }) return null
        // A missing field is valid for legacy projects. If present, it must be an array;
        // silently treating malformed animation data as empty would lose user-authored clips.
        val animationClipsJson = if (root.has("animationClips")) {
            root.optJSONArray("animationClips") ?: return null
        } else {
            JSONArray()
        }
        val animationClips = readAnimationClips(animationClipsJson, restored.associate { it.id to it.type }) ?: return null
        val activeClipValue = root.opt("activeAnimationClipId")
        val activeAnimationClipId = when {
            !root.has("activeAnimationClipId") -> animationClips.firstOrNull()?.id // older v7 files
            activeClipValue == null || activeClipValue === JSONObject.NULL -> null
            activeClipValue is String -> activeClipValue
            else -> return null
        }
        if (if (animationClips.isEmpty()) activeAnimationClipId != null else animationClips.none { it.id == activeAnimationClipId }) return null
        val animationStatesJson = if (root.has("animationStates")) {
            root.optJSONArray("animationStates") ?: return null
        } else JSONArray()
        val animationStates = readAnimationStates(animationStatesJson, restored.associate { it.id to it.type }) ?: return null
        SceneProjectDocument(identity, restored, activeCameraId, animationClips, activeAnimationClipId, animationStates)
        } catch (_: Exception) {
            null
        }
    }

    private fun animationStateJson(state: AnimationState): JSONObject {
        val pose = JSONObject().apply {
            state.initialPose.forEach { (objectId, transform) ->
                put(objectId, JSONObject()
                    .put("position", vectorJson(transform.position))
                    .put("rotation", vectorJson(transform.rotation))
                    .put("scale", vectorJson(transform.scale)))
            }
        }
        val tracks = JSONArray().apply {
            state.tracks.forEach { track ->
                put(JSONObject().put("objectId", track.objectId).put("channel", track.channel.name)
                    .put("keyframes", JSONArray().apply {
                        track.keyframes.forEach { keyframe ->
                            put(JSONObject().put("frame", keyframe.frame)
                                .put("value", vectorJson(keyframe.value))
                                .put("interpolation", keyframe.interpolation.name))
                        }
                    }))
            }
        }
        return JSONObject().put("id", state.id).put("name", state.name)
            .put("mode", state.mode.name).put("startFrame", state.startFrame)
            .put("endFrame", state.endFrame).put("initialPose", pose).put("tracks", tracks)
    }

    private fun readAnimationStates(values: JSONArray, objectTypes: Map<String, SceneObjectType>): List<AnimationState>? {
        if (values.length() > 256) return null
        return try {
            var totalTracks = 0
            var totalKeyframes = 0
            val states = ArrayList<AnimationState>(values.length())
            for (stateIndex in 0 until values.length()) {
                val value = values.getJSONObject(stateIndex)
                val startFrame = value.getInt("startFrame")
                val endFrame = value.getInt("endFrame")
                val poseJson = value.optJSONObject("initialPose") ?: return null
                if (poseJson.length() > objectTypes.size) return null
                val pose = LinkedHashMap<String, Transform3D>()
                val poseKeys = poseJson.keys()
                while (poseKeys.hasNext()) {
                    val objectId = poseKeys.next()
                    val type = objectTypes[objectId] ?: return null
                    if (type == SceneObjectType.CAMERA || type == SceneObjectType.GROUP) return null
                    val transform = poseJson.optJSONObject(objectId) ?: return null
                    pose[objectId] = Transform3D(
                        position = readVector(transform.getJSONObject("position")),
                        rotation = readVector(transform.getJSONObject("rotation")),
                        scale = readVector(transform.getJSONObject("scale"))
                    )
                }
                val tracksJson = value.getJSONArray("tracks")
                totalTracks += tracksJson.length()
                if (totalTracks > 4096) return null
                val tracks = ArrayList<AnimationTrack>(tracksJson.length())
                for (trackIndex in 0 until tracksJson.length()) {
                    val trackJson = tracksJson.getJSONObject(trackIndex)
                    val objectId = trackJson.getString("objectId")
                    val targetType = objectTypes[objectId] ?: return null
                    if (targetType == SceneObjectType.CAMERA || targetType == SceneObjectType.GROUP) return null
                    val channel = AnimationChannel.valueOf(trackJson.getString("channel"))
                    val keysJson = trackJson.getJSONArray("keyframes")
                    totalKeyframes += keysJson.length()
                    if (totalKeyframes > 100_000) return null
                    val keys = ArrayList<AnimationKeyframe>(keysJson.length())
                    for (keyIndex in 0 until keysJson.length()) {
                        val key = keysJson.getJSONObject(keyIndex)
                        keys += AnimationKeyframe(
                            key.getInt("frame"),
                            readVector(key.getJSONObject("value")),
                            AnimationInterpolation.valueOf(key.optString("interpolation", AnimationInterpolation.LINEAR.name))
                        )
                    }
                    if (keys.any { it.frame !in startFrame..endFrame }) return null
                    tracks += AnimationTrack(objectId, channel, keys)
                }
                states += AnimationState(
                    id = value.getString("id"),
                    name = value.getString("name"),
                    mode = AnimationStateMode.valueOf(value.getString("mode")),
                    startFrame = startFrame,
                    endFrame = endFrame,
                    initialPose = pose,
                    tracks = tracks
                )
            }
            if (states.map { it.id }.distinct().size != states.size) return null
            states
        } catch (_: Exception) { null }
    }

    private fun animationClipJson(clip: AnimationClip): JSONObject {
        val tracks = JSONArray().apply {
            clip.tracks.forEach { track ->
                put(JSONObject().put("objectId", track.objectId).put("channel", track.channel.name)
                    .put("keyframes", JSONArray().apply {
                        track.keyframes.forEach { keyframe ->
                            put(JSONObject().put("frame", keyframe.frame)
                                .put("value", vectorJson(keyframe.value))
                                .put("interpolation", keyframe.interpolation.name))
                        }
                    }))
            }
        }
        return JSONObject().put("id", clip.id).put("name", clip.name)
            .put("framesPerSecond", clip.framesPerSecond).put("startFrame", clip.startFrame)
            .put("endFrame", clip.endFrame).put("tracks", tracks)
    }

    /** Missing animationClips means a legacy project and is intentionally valid. */
    private fun readAnimationClips(values: JSONArray?, objectTypes: Map<String, SceneObjectType>): List<AnimationClip>? {
        if (values == null) return emptyList()
        if (values.length() > 256) return null
        return try {
            var totalTracks = 0
            var totalKeyframes = 0
            val clips = ArrayList<AnimationClip>(values.length())
            for (clipIndex in 0 until values.length()) {
                val value = values.getJSONObject(clipIndex)
                val tracksJson = value.getJSONArray("tracks")
                totalTracks += tracksJson.length()
                if (totalTracks > 4096) return null
                val tracks = ArrayList<AnimationTrack>(tracksJson.length())
                for (trackIndex in 0 until tracksJson.length()) {
                    val trackJson = tracksJson.getJSONObject(trackIndex)
                    val objectId = trackJson.getString("objectId")
                    val targetType = objectTypes[objectId] ?: return null
                    if (targetType == SceneObjectType.CAMERA || targetType == SceneObjectType.GROUP) return null
                    val channel = AnimationChannel.valueOf(trackJson.getString("channel"))
                    val keysJson = trackJson.getJSONArray("keyframes")
                    totalKeyframes += keysJson.length()
                    if (totalKeyframes > 100_000) return null
                    val keys = ArrayList<AnimationKeyframe>(keysJson.length())
                    for (keyIndex in 0 until keysJson.length()) {
                        val key = keysJson.getJSONObject(keyIndex)
                        keys += AnimationKeyframe(key.getInt("frame"), readVector(key.getJSONObject("value")),
                            AnimationInterpolation.valueOf(key.optString("interpolation", AnimationInterpolation.LINEAR.name)))
                    }
                    if (keys.any { it.frame !in value.getInt("startFrame")..value.getInt("endFrame") }) return null
                    tracks += AnimationTrack(objectId, channel, keys)
                }
                clips += AnimationClip(value.getString("id"), value.getString("name"),
                    value.getInt("framesPerSecond"), value.getInt("startFrame"), value.getInt("endFrame"), tracks)
            }
            if (clips.map { it.id }.distinct().size != clips.size) return null
            clips
        } catch (_: Exception) { null }
    }
    private fun cameraPerspectiveJson(state: CameraPerspectiveState): JSONObject {
        require(state.isValid())
        return JSONObject()
            .put("yaw", state.yaw.toDouble())
            .put("pitch", state.pitch.toDouble())
            .put("distance", state.distance.toDouble())
            .put("target", vectorJson(state.target))
            .put("fieldOfView", state.fieldOfView.toDouble())
            .put("landscapeProfile", compositionProfileJson(state.landscapeProfile))
            .put("portraitProfile", compositionProfileJson(state.portraitProfile))
            .put("selectedComposition", state.selectedComposition.name)
    }

    private fun compositionProfileJson(profile: CameraCompositionProfile) = JSONObject()
        .put("positionX", profile.positionX.toDouble())
        .put("positionY", profile.positionY.toDouble())
        .put("zoom", profile.zoom.toDouble())
        .put("fieldOfView", profile.fieldOfView.toDouble())

    private fun readCompositionProfile(value: JSONObject?): CameraCompositionProfile? {
        if (value == null) return CameraCompositionProfile()
        return try {
            CameraCompositionProfile(
                positionX = value.optDouble("positionX", 0.0).toFloat(),
                positionY = value.optDouble("positionY", 0.0).toFloat(),
                zoom = value.optDouble("zoom", 1.0).toFloat(),
                fieldOfView = value.optDouble("fieldOfView", 45.0).toFloat()
            ).takeIf { it.isValid() }
        } catch (_: Exception) { null }
    }

    private fun readCameraPerspective(value: JSONObject): CameraPerspectiveState? {
        return try {
            val landscape = readCompositionProfile(value.optJSONObject("landscapeProfile")) ?: return null
            val portrait = readCompositionProfile(value.optJSONObject("portraitProfile")) ?: return null
            val selected = runCatching {
                CameraCompositionMode.valueOf(value.optString("selectedComposition", "LANDSCAPE"))
            }.getOrNull() ?: return null
            CameraPerspectiveState(
                yaw = value.getDouble("yaw").toFloat(),
                pitch = value.getDouble("pitch").toFloat(),
                distance = value.getDouble("distance").toFloat(),
                target = readVector(value.getJSONObject("target")),
                fieldOfView = value.getDouble("fieldOfView").toFloat(),
                landscapeProfile = landscape,
                portraitProfile = portrait,
                selectedComposition = selected
            ).takeIf { it.isValid() }
        } catch (_: Exception) {
            null
        }
    }

    private fun topologyJson(topology: MeshTopology): JSONObject {
        require(topology.isValid())
        val vertices = JSONArray().apply {
            topology.vertices.forEach { put(vectorJson(it)) }
        }
        val edges = JSONArray().apply {
            topology.edges.forEach { edge -> put(JSONArray().put(edge.a).put(edge.b)) }
        }
        val faces = JSONArray().apply {
            topology.faces.forEach { face -> put(JSONArray().apply { face.vertices.forEach { put(it) } }) }
        }
        val cutEdges = JSONArray().apply { topology.cutEdges.forEach { edge -> put(JSONArray().put(edge.a).put(edge.b)) } }
        val subdivisionEdges = JSONArray().apply { topology.subdivisionEdges.forEach { edge -> put(JSONArray().put(edge.a).put(edge.b)) } }
        return JSONObject().put("vertices", vertices).put("edges", edges).put("faces", faces)
            .put("cutEdges", cutEdges).put("subdivisionEdges", subdivisionEdges)
            .put("subdivisionLevel", topology.subdivisionLevel)
    }

    private fun readTopology(value: JSONObject): MeshTopology? {
        return try {
            val verticesJson = value.getJSONArray("vertices")
            val edgesJson = value.getJSONArray("edges")
            val facesJson = value.getJSONArray("faces")
            if (verticesJson.length() !in 3..MeshTopology.MAX_VERTICES ||
                edgesJson.length() > MeshTopology.MAX_EDGES ||
                facesJson.length() !in 1..MeshTopology.MAX_FACES
            ) return null
            val vertices = List(verticesJson.length()) { readVector(verticesJson.getJSONObject(it)) }
            val edges = List(edgesJson.length()) { index ->
                val edge = edgesJson.getJSONArray(index)
                if (edge.length() != 2) return null
                MeshEdge(edge.getInt(0), edge.getInt(1))
            }
            val faces = List(facesJson.length()) { index ->
                val face = facesJson.getJSONArray(index)
                if (face.length() < 3 || face.length() > vertices.size) return null
                MeshFace(List(face.length()) { face.getInt(it) })
            }
            val cutEdgesJson = value.optJSONArray("cutEdges")
            val cutEdges = cutEdgesJson?.let { array -> List(array.length()) { index ->
                val edge = array.getJSONArray(index)
                if (edge.length() != 2) return null
                MeshEdge(edge.getInt(0), edge.getInt(1))
            } } ?: emptyList()
            val subdivisionEdgesJson = value.optJSONArray("subdivisionEdges")
            val subdivisionEdges = subdivisionEdgesJson?.let { array -> List(array.length()) { index ->
                val edge = array.getJSONArray(index)
                if (edge.length() != 2) return null
                MeshEdge(edge.getInt(0), edge.getInt(1))
            } } ?: emptyList()
            val subdivisionLevel = value.optInt("subdivisionLevel", 0)
            MeshTopology(vertices, edges, faces, cutEdges, subdivisionEdges, subdivisionLevel).takeIf { it.isValid() }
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
