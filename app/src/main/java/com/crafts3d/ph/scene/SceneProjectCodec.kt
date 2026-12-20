package com.crafts3d.ph.scene

import org.json.JSONArray
import org.json.JSONObject
import com.crafts3d.ph.animation.AnimationFrameRange
import com.crafts3d.ph.animation.AnimationProjectData
import com.crafts3d.ph.animation.AnimationStateSnapshot
import com.crafts3d.ph.animation.TransformAnimationTrack
import com.crafts3d.ph.animation.TransformKeyframe
import com.crafts3d.ph.animation.InterpolationMode
import com.crafts3d.ph.animation.InterpolationCurve
import com.crafts3d.ph.animation.InterpolationSettings
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.BezierPathPoint
import com.crafts3d.ph.animation.PathMotionAttachment
import com.crafts3d.ph.animation.PathMotionProjectData

/** Versioned, deterministic JSON representation of a complete Crafts3D scene. */
data class SceneProjectDocument(
    val identity: ProjectIdentity,
    val objects: List<SceneObject>,
    val activeCameraId: String? = null,
    val animation: AnimationProjectData = AnimationProjectData(),
    val pathMotion: PathMotionProjectData = PathMotionProjectData(),
    val lights: List<SceneLight> = emptyList(),
    val selectedLightId: String? = null
)

object SceneProjectCodec {
    const val CURRENT_SCHEMA_VERSION = 11
    const val FILE_EXTENSION = "c3d"
    const val MIME_TYPE = "application/x-c3d"

    fun encode(identity: ProjectIdentity, objects: List<SceneObject>, activeCameraId: String? = null, animation: AnimationProjectData = AnimationProjectData(), pathMotion: PathMotionProjectData = PathMotionProjectData(), lights: List<SceneLight> = emptyList(), selectedLightId: String? = null): String {
        require(identity.id.isNotBlank() && identity.name.isNotBlank())
        require(objects.all { it.projectId == identity.id })
        require(lights.size <= LightRegistry.MAX_PROJECT_LIGHTS)
        require(lights.map { it.id }.distinct().size == lights.size)
        require(lights.map { it.name.trim() }.distinct().size == lights.size)
        require(lights.all(::isValidSceneLight))
        require(selectedLightId == null || lights.any { it.id == selectedLightId })
        val root = JSONObject()
            .put("format", "crafts3d")
            .put("schemaVersion", CURRENT_SCHEMA_VERSION)
            .put("project", JSONObject()
                .put("id", identity.id)
                .put("name", identity.name))
            .put("activeCameraId", activeCameraId ?: JSONObject.NULL)
            .put("animation", animationJson(animation))
            .put("pathMotion", pathMotionJson(pathMotion, objects))
            .put("lights", lightsJson(lights))
            .put("selectedLightId", selectedLightId ?: JSONObject.NULL)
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
                .put("meshUvs", item.meshUvs?.let { values -> JSONArray().apply { values.forEach { put(it.toDouble()) } } } ?: JSONObject.NULL)
                .put("meshNormals", item.meshNormals?.let { values -> JSONArray().apply { values.forEach { put(it.toDouble()) } } } ?: JSONObject.NULL)
                .put("materialColor", item.materialColor ?: JSONObject.NULL)
                .put("smoothSurface", item.smoothSurface)
                .put("cameraPerspective", item.cameraPerspective?.let(::cameraPerspectiveJson) ?: JSONObject.NULL)
                .put("skinningData", item.skinningData?.let(::skinningDataJson) ?: JSONObject.NULL)
                .put("skeletonBones", skeletonBonesJson(item.skeletonBones))
                .put("skeletonNormalizationMatrix", item.skeletonNormalizationMatrix?.let(::floatArrayJson) ?: JSONObject.NULL)
                .put("importedMaterialName", item.importedMaterialName ?: JSONObject.NULL)
                .put("baseColorTextureMimeType", item.baseColorTextureMimeType ?: JSONObject.NULL)
                .put("baseColorTextureBase64", item.baseColorTextureBase64 ?: JSONObject.NULL))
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

        val activeCameraValue = root.opt("activeCameraId")
        val activeCameraId = if (activeCameraValue == null || activeCameraValue === JSONObject.NULL) null else activeCameraValue as String
        val animation = if (root.has("animation") && !root.isNull("animation")) {
            readAnimation(root.optJSONObject("animation") ?: return null) ?: return null
        } else AnimationProjectData()
        val pathMotion = if (root.has("pathMotion") && !root.isNull("pathMotion")) {
            readPathMotion(root.optJSONObject("pathMotion") ?: return null) ?: return null
        } else PathMotionProjectData()
        val lights = if (root.has("lights") && !root.isNull("lights")) {
            readLights(root.optJSONArray("lights") ?: return null) ?: return null
        } else emptyList()
        val selectedLightValue = root.opt("selectedLightId")
        val selectedLightId = if (selectedLightValue == null || selectedLightValue === JSONObject.NULL) null else selectedLightValue as String
        if (selectedLightId != null && lights.none { it.id == selectedLightId }) return null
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
                meshUvs = item.optJSONArray("meshUvs")?.let { values ->
                    if (values.length() == 0 || values.length() % 6 != 0 || values.length() > 600000) return null
                    List(values.length()) { values.getDouble(it).toFloat().also { value -> if (!value.isFinite()) return null } }
                },
                meshNormals = item.optJSONArray("meshNormals")?.let { values ->
                    if (values.length() == 0 || values.length() % 9 != 0 || values.length() > 900000) return null
                    List(values.length()) { values.getDouble(it).toFloat().also { value -> if (!value.isFinite()) return null } }
                },
                meshTopology = if (item.has("meshTopology") && !item.isNull("meshTopology")) {
                    readTopology(item.optJSONObject("meshTopology") ?: return null)?.also {
                        if (!it.isValid()) return null
                    } ?: return null
                } else null,
                materialColor = if (item.has("materialColor") && !item.isNull("materialColor")) item.getInt("materialColor") else null,
                smoothSurface = item.optBoolean("smoothSurface", false),
                cameraPerspective = cameraPerspective,
                skinningData = if (item.has("skinningData") && !item.isNull("skinningData")) {
                    readSkinningData(item.optJSONObject("skinningData") ?: return null,
                        item.optJSONArray("meshPositions")?.length()?.div(3) ?: return null) ?: return null
                } else null,
                skeletonBones = if (item.has("skeletonBones") && !item.isNull("skeletonBones")) {
                    readSkeletonBones(item.optJSONArray("skeletonBones") ?: return null) ?: return null
                } else emptyList(),
                skeletonNormalizationMatrix = if (item.has("skeletonNormalizationMatrix") && !item.isNull("skeletonNormalizationMatrix")) {
                    readFloatArray(item.optJSONArray("skeletonNormalizationMatrix") ?: return null, 16) ?: return null
                } else null,
                importedMaterialName = item.optString("importedMaterialName").takeIf { it.isNotBlank() },
                baseColorTextureMimeType = item.optString("baseColorTextureMimeType").takeIf { it.isNotBlank() },
                baseColorTextureBase64 = item.optString("baseColorTextureBase64").takeIf { it.isNotBlank() }?.also { encoded ->
                    if (encoded.length > 12 * 1024 * 1024 ||
                        item.optString("baseColorTextureMimeType") !in setOf("image/png", "image/jpeg") ||
                        !android.util.Base64.decode(encoded, android.util.Base64.DEFAULT).isNotEmpty()
                    ) return null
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
        val objectIds = restored.map { it.id }.toSet()
        if (lights.any { it.parentObjectId != null && it.parentObjectId !in objectIds }) return null
        if (activeCameraId != null && restored.none { it.id == activeCameraId && it.type == SceneObjectType.CAMERA }) return null
        val pathMotionTargetIds = restored.asSequence().filter { it.type != SceneObjectType.GROUP && !(it.type == SceneObjectType.CAMERA && it.id == CameraPerspectiveState.DEFAULT_CAMERA_ID) }.map { it.id }.toSet()
        if (!pathMotion.isValid(pathMotionTargetIds)) return null
        if (animation.activeStateId != null) {
            val activeState = animation.states.firstOrNull { it.stateId == animation.activeStateId } ?: return null
            if (animation.activeFrame != null && animation.activeFrame !in activeState.frameRange.start..activeState.frameRange.end) return null
        } else if (animation.activeFrame != null) return null
        SceneProjectDocument(identity, restored, activeCameraId, animation, pathMotion, lights, selectedLightId)
        } catch (_: Exception) {
            null
        }
    }

    private fun lightsJson(lights: List<SceneLight>): JSONArray = JSONArray().apply {
        lights.forEach { light ->
            require(isValidSceneLight(light))
            put(JSONObject()
                .put("id", light.id)
                .put("name", light.name.trim())
                .put("type", light.type.name)
                .put("enabled", light.enabled)
                .put("visible", light.visible)
                .put("locked", light.locked)
                .put("parentObjectId", light.parentObjectId ?: JSONObject.NULL)
                .put("transform", transformJson(light.transform))
                .put("properties", JSONObject()
                    .put("color", light.properties.color)
                    .put("intensity", light.properties.intensity.toDouble())
                    .put("range", light.properties.range.toDouble())
                    .put("innerConeDegrees", light.properties.innerConeDegrees.toDouble())
                    .put("outerConeDegrees", light.properties.outerConeDegrees.toDouble())
                    .put("castShadows", light.properties.castShadows)
                    .put("shadowSoftness", light.properties.shadowSoftness.toDouble())
                    .put("shadowBias", light.properties.shadowBias.toDouble())
                    .put("shadowQuality", light.properties.shadowQuality.name)))
        }
    }

    private fun readLights(array: JSONArray): List<SceneLight>? {
        if (array.length() > LightRegistry.MAX_PROJECT_LIGHTS) return null
        val restored = ArrayList<SceneLight>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: return null
            val transform = readTransform(item.optJSONObject("transform") ?: return null) ?: return null
            val propertiesJson = item.optJSONObject("properties") ?: return null
            val properties = LightProperties(
                color = propertiesJson.optInt("color", 0xFFFFFFFF.toInt()),
                intensity = propertiesJson.optDouble("intensity", Double.NaN).toFloat(),
                range = propertiesJson.optDouble("range", Double.NaN).toFloat(),
                innerConeDegrees = propertiesJson.optDouble("innerConeDegrees", Double.NaN).toFloat(),
                outerConeDegrees = propertiesJson.optDouble("outerConeDegrees", Double.NaN).toFloat(),
                castShadows = propertiesJson.optBoolean("castShadows", true),
                shadowSoftness = propertiesJson.optDouble("shadowSoftness", 1.0).toFloat(),
                shadowBias = propertiesJson.optDouble("shadowBias", 0.001).toFloat(),
                shadowQuality = try {
                    com.crafts3d.ph.scene.ShadowQuality.valueOf(propertiesJson.optString("shadowQuality", "MEDIUM"))
                } catch (_: IllegalArgumentException) { return null }
            )
            val light = SceneLight(
                id = item.optString("id"),
                name = item.optString("name"),
                type = try { LightType.valueOf(item.optString("type")) } catch (_: IllegalArgumentException) { return null },
                transform = transform,
                properties = properties,
                enabled = item.optBoolean("enabled", true),
                parentObjectId = item.opt("parentObjectId")?.let { if (it === JSONObject.NULL) null else it as String },
                visible = item.optBoolean("visible", true),
                locked = item.optBoolean("locked", false)
            )
            if (!isValidSceneLight(light) || restored.any { it.id == light.id || it.name == light.name }) return null
            restored += light
        }
        return restored
    }

    private fun isValidSceneLight(light: SceneLight): Boolean {
        val values = listOf(
            light.transform.position.x, light.transform.position.y, light.transform.position.z,
            light.transform.rotation.x, light.transform.rotation.y, light.transform.rotation.z,
            light.transform.scale.x, light.transform.scale.y, light.transform.scale.z
        )
        return light.id.isNotBlank() && light.name.isNotBlank() &&
            light.properties.isValid() && values.all { it.isFinite() } &&
            light.transform.scale.x > 0f && light.transform.scale.y > 0f && light.transform.scale.z > 0f
    }

    private fun animationJson(animation: AnimationProjectData): JSONObject {
        require(animation.states.size <= com.crafts3d.ph.animation.AnimationEngine.MAX_PROJECT_STATES)
        require(animation.states.map { it.stateId }.distinct().size == animation.states.size)
        val activeState = animation.activeStateId?.let { id -> animation.states.firstOrNull { it.stateId == id } }
        require(animation.activeStateId == null || activeState != null)
        require(animation.activeFrame == null || (activeState != null && animation.activeFrame in activeState.frameRange.start..activeState.frameRange.end))
        val states = JSONArray()
        var totalKeyframes = 0
        animation.states.forEach { state ->
            require(state.stateId.isNotBlank())
            require(state.tracks.size <= com.crafts3d.ph.animation.AnimationEngine.MAX_TRACKS_PER_STATE)
            val tracks = JSONArray()
            require(state.tracks.map { it.objectId }.distinct().size == state.tracks.size)
            state.tracks.forEach { track ->
                require(track.objectId.isNotBlank())
                val frames = JSONArray()
                require(track.keyframes.map { it.frame }.distinct().size == track.keyframes.size)
                track.keyframes.sortedBy { it.frame }.forEach { keyframe ->
                    require(keyframe.frame in state.frameRange.start..state.frameRange.end)
                    require(isValidAnimationTransform(keyframe.transform))
                    frames.put(JSONObject()
                        .put("frame", keyframe.frame)
                        .put("transform", transformJson(keyframe.transform))
                        .put("interpolation", JSONObject()
                            .put("mode", keyframe.interpolation.mode.name)
                            .put("x1", keyframe.interpolation.curve.x1.toDouble())
                            .put("y1", keyframe.interpolation.curve.y1.toDouble())
                            .put("x2", keyframe.interpolation.curve.x2.toDouble())
                            .put("y2", keyframe.interpolation.curve.y2.toDouble())))
                    totalKeyframes++
                    require(totalKeyframes <= com.crafts3d.ph.animation.AnimationEngine.MAX_PROJECT_KEYFRAMES)
                }
                tracks.put(JSONObject().put("objectId", track.objectId).put("keyframes", frames))
            }
            states.put(JSONObject()
                .put("stateId", state.stateId)
                .put("startFrame", state.frameRange.start)
                .put("endFrame", state.frameRange.end)
                .put("tracks", tracks))
        }
        return JSONObject()
            .put("activeStateId", animation.activeStateId ?: JSONObject.NULL)
            .put("activeFrame", animation.activeFrame ?: JSONObject.NULL)
            .put("states", states)
    }

    private fun readAnimation(value: JSONObject): AnimationProjectData? {
        return try {
            val statesJson = value.getJSONArray("states")
            if (statesJson.length() > com.crafts3d.ph.animation.AnimationEngine.MAX_PROJECT_STATES) return null
            val states = ArrayList<AnimationStateSnapshot>(statesJson.length())
            var totalKeyframes = 0
            for (stateIndex in 0 until statesJson.length()) {
                val stateJson = statesJson.getJSONObject(stateIndex)
                val stateId = stateJson.getString("stateId")
                if (stateId.isBlank() || states.any { it.stateId == stateId }) return null
                val range = AnimationFrameRange(
                    stateJson.getInt("startFrame"),
                    stateJson.getInt("endFrame")
                )
                val tracksJson = stateJson.getJSONArray("tracks")
                if (tracksJson.length() > com.crafts3d.ph.animation.AnimationEngine.MAX_TRACKS_PER_STATE) return null
                val tracks = ArrayList<TransformAnimationTrack>(tracksJson.length())
                for (trackIndex in 0 until tracksJson.length()) {
                    val trackJson = tracksJson.getJSONObject(trackIndex)
                    val objectId = trackJson.getString("objectId")
                    if (objectId.isBlank() || tracks.any { it.objectId == objectId }) return null
                    val keyframesJson = trackJson.getJSONArray("keyframes")
                    if (keyframesJson.length() > com.crafts3d.ph.animation.AnimationEngine.MAX_PROJECT_KEYFRAMES - totalKeyframes) return null
                    val keyframes = ArrayList<TransformKeyframe>(keyframesJson.length())
                    val seenFrames = mutableSetOf<Int>()
                    for (keyframeIndex in 0 until keyframesJson.length()) {
                        val keyframeJson = keyframesJson.getJSONObject(keyframeIndex)
                        val frame = keyframeJson.getInt("frame")
                        if (frame !in range.start..range.end || !seenFrames.add(frame)) return null
                        val transform = readTransform(keyframeJson.getJSONObject("transform")) ?: return null
                        val interpolationJson = keyframeJson.optJSONObject("interpolation")
                        val interpolation = if (interpolationJson == null) {
                            InterpolationSettings()
                        } else {
                            val mode = try {
                                InterpolationMode.valueOf(interpolationJson.optString("mode", "LINEAR"))
                            } catch (_: IllegalArgumentException) { return null }
                            val curve = InterpolationCurve(
                                interpolationJson.optDouble("x1", 0.25).toFloat(),
                                interpolationJson.optDouble("y1", 0.10).toFloat(),
                                interpolationJson.optDouble("x2", 0.25).toFloat(),
                                interpolationJson.optDouble("y2", 1.0).toFloat()
                            )
                            if (!curve.isValid()) return null
                            InterpolationSettings(mode, curve)
                        }
                        keyframes += TransformKeyframe(frame, transform, interpolation)
                        totalKeyframes++
                    }
                    tracks += TransformAnimationTrack(objectId, keyframes.sortedBy { it.frame })
                }
                states += AnimationStateSnapshot(stateId, range, tracks)
            }
            val activeIdValue = value.opt("activeStateId")
            val activeStateId = if (activeIdValue == null || activeIdValue === JSONObject.NULL) null else activeIdValue as String
            val activeFrameValue = value.opt("activeFrame")
            val activeFrame = if (activeFrameValue == null || activeFrameValue === JSONObject.NULL) null else (activeFrameValue as Number).toInt()
            if (activeStateId != null && states.none { it.stateId == activeStateId }) return null
            if (activeFrame != null) {
                val activeState = states.firstOrNull { it.stateId == activeStateId } ?: return null
                if (activeFrame !in activeState.frameRange.start..activeState.frameRange.end) return null
            }
            AnimationProjectData(states, activeStateId, activeFrame)
        } catch (_: Exception) {
            null
        }
    }

    private fun pathMotionJson(data: PathMotionProjectData, objects: List<SceneObject>): JSONObject {
        val pathMotionTargetIds = objects.asSequence().filter { it.type != SceneObjectType.GROUP && !(it.type == SceneObjectType.CAMERA && it.id == CameraPerspectiveState.DEFAULT_CAMERA_ID) }.map { it.id }.toSet()
        require(data.isValid(pathMotionTargetIds))
        val paths = JSONArray()
        data.paths.forEach { path ->
            val points = JSONArray()
            path.points.forEach { point ->
                points.put(JSONObject().put("position", vectorJson(point.position)).put("incomingHandle", vectorJson(point.incomingHandle)).put("outgoingHandle", vectorJson(point.outgoingHandle)))
            }
            paths.put(JSONObject().put("id", path.id).put("name", path.name).put("points", points).put("parentObjectId", path.parentObjectId))
        }
        val attachments = JSONArray()
        data.attachments.forEach { a ->
            attachments.put(JSONObject().put("targetId", a.targetId).put("cameraId", a.targetId).put("pathId", a.pathId).put("startFrame", a.startFrame).put("endFrame", a.endFrame).put("speed", a.speed.toDouble()).put("loop", a.loop).put("reverse", a.reverse).put("lookAhead", a.lookAhead).put("lookAheadDistance", a.lookAheadDistance.toDouble()).put("rotationOffset", vectorJson(a.rotationOffset)).put("groundContactOffset", a.groundContactOffset.toDouble()))
        }
        return JSONObject().put("paths", paths).put("attachments", attachments)
    }

    private fun readPathMotion(value: JSONObject): PathMotionProjectData? {
        return try {
            val pathsJson = value.getJSONArray("paths")
            val attachmentsJson = value.getJSONArray("attachments")
            if (pathsJson.length() > PathMotionProjectData.MAX_PATHS || attachmentsJson.length() > PathMotionProjectData.MAX_ATTACHMENTS) return null
            val paths = ArrayList<BezierMotionPath>(pathsJson.length())
            for (i in 0 until pathsJson.length()) {
                val item = pathsJson.getJSONObject(i)
                val pointsJson = item.getJSONArray("points")
                if (pointsJson.length() !in 2..BezierMotionPath.MAX_PATH_POINTS) return null
                val points = ArrayList<BezierPathPoint>(pointsJson.length())
                for (j in 0 until pointsJson.length()) {
                    val point = pointsJson.getJSONObject(j)
                    points += BezierPathPoint(readVector(point.getJSONObject("position")), readVector(point.getJSONObject("incomingHandle")), readVector(point.getJSONObject("outgoingHandle")))
                }
                val parentObjectId = item.optString("parentObjectId").takeIf { it.isNotBlank() }
                val path = BezierMotionPath(item.getString("id"), item.getString("name"), points, parentObjectId)
                if (!path.isValid() || paths.any { it.id == path.id }) return null
                paths += path
            }
            val attachments = ArrayList<PathMotionAttachment>(attachmentsJson.length())
            for (i in 0 until attachmentsJson.length()) {
                val item = attachmentsJson.getJSONObject(i)
                val attachment = PathMotionAttachment(item.optString("targetId", item.optString("cameraId")), item.getString("pathId"), item.getInt("startFrame"), item.getInt("endFrame"), item.getDouble("speed").toFloat(), item.getBoolean("loop"), item.getBoolean("reverse"), item.getBoolean("lookAhead"), item.getDouble("lookAheadDistance").toFloat(), readVector(item.getJSONObject("rotationOffset")), item.optDouble("groundContactOffset", 0.0).toFloat())
                if (!attachment.isValid() || attachments.any { it.targetId == attachment.targetId }) return null
                attachments += attachment
            }
            PathMotionProjectData(paths, attachments)
        } catch (_: Exception) { null }
    }
    private fun floatArrayJson(values: List<Float>): JSONArray = JSONArray().apply {
        values.forEach { put(it.toDouble()) }
    }

    private fun readFloatArray(values: JSONArray, expectedSize: Int): List<Float>? {
        if (values.length() != expectedSize) return null
        return List(expectedSize) { values.getDouble(it).toFloat().also { number -> if (!number.isFinite()) return null } }
    }

    private fun skeletonBonesJson(bones: List<SkeletonBoneState>): JSONArray {
        require(bones.size <= 65536 && bones.all { it.isValid() })
        require(bones.map { it.nodeIndex }.distinct().size == bones.size)
        return JSONArray().apply {
            bones.forEach { bone ->
                put(JSONObject()
                    .put("name", bone.name)
                    .put("nodeIndex", bone.nodeIndex)
                    .put("parentNodeIndex", bone.parentNodeIndex ?: JSONObject.NULL)
                    .put("jointIndex", bone.jointIndex ?: JSONObject.NULL)
                    .put("bindLocalMatrix", JSONArray().apply { bone.bindLocalMatrix.forEach { put(it.toDouble()) } })
                    .put("poseLocalMatrix", JSONArray().apply { bone.poseLocalMatrix.forEach { put(it.toDouble()) } })
                    .put("locked", bone.locked))
            }
        }
    }

    private fun readSkeletonBones(array: JSONArray): List<SkeletonBoneState>? {
        return try {
        if (array.length() > 65536) return null
        val bones = List(array.length()) { index ->
            val item = array.getJSONObject(index)
            val parent = item.opt("parentNodeIndex")
            val joint = item.opt("jointIndex")
            val bind = item.getJSONArray("bindLocalMatrix")
            val pose = item.getJSONArray("poseLocalMatrix")
            if (bind.length() != 16 || pose.length() != 16) return null
            SkeletonBoneState(
                name = item.getString("name"),
                nodeIndex = item.getInt("nodeIndex"),
                parentNodeIndex = if (parent == null || parent === JSONObject.NULL) null else parent as Int,
                jointIndex = if (joint == null || joint === JSONObject.NULL) null else joint as Int,
                bindLocalMatrix = List(16) { bind.getDouble(it).toFloat() },
                poseLocalMatrix = List(16) { pose.getDouble(it).toFloat() },
                locked = item.optBoolean("locked", false)
            )
        }
        if (bones.any { !it.isValid() } || bones.map { it.nodeIndex }.distinct().size != bones.size) return null
        val byNode = bones.associateBy { it.nodeIndex }
        if (bones.any { it.parentNodeIndex != null && it.parentNodeIndex !in byNode }) return null
        for (bone in bones) {
            val visited = mutableSetOf<Int>()
            var parent = bone.parentNodeIndex
            while (parent != null) {
                if (!visited.add(parent)) return null
                parent = byNode[parent]?.parentNodeIndex
            }
        }
        bones
        } catch (_: Exception) { null }
    }

    private fun skinningDataJson(data: SkinningData): JSONObject {
        require(data.isValid(data.vertexInfluences.size))
        require(data.jointMatrices.size <= 65536 && data.vertexInfluences.size <= 900000)
        val matrices = JSONArray().apply {
            data.jointMatrices.forEach { matrix ->
                put(JSONArray().apply { matrix.forEach { put(it.toDouble()) } })
            }
        }
        val influences = JSONArray().apply {
            data.vertexInfluences.forEach { influence ->
                put(JSONObject()
                    .put("joints", JSONArray().apply { influence.joints.forEach { put(it) } })
                    .put("weights", JSONArray().apply { influence.weights.forEach { put(it.toDouble()) } }))
            }
        }
        return JSONObject().put("jointMatrices", matrices).put("vertexInfluences", influences)
            .put("jointNodeIndices", JSONArray().apply { data.jointNodeIndices.forEach { put(it) } })
    }

    private fun readSkinningData(value: JSONObject, vertexCount: Int): SkinningData? {
        return try {
            val matricesJson = value.getJSONArray("jointMatrices")
            val influencesJson = value.getJSONArray("vertexInfluences")
            if (matricesJson.length() !in 1..65536 || influencesJson.length() != vertexCount ||
                influencesJson.length() > 900000) return null
            val matrices = List(matricesJson.length()) { index ->
                val matrix = matricesJson.getJSONArray(index)
                if (matrix.length() != 16) return null
                List(16) { matrix.getDouble(it).toFloat().also { number -> if (!number.isFinite()) return null } }
            }
            val influences = List(influencesJson.length()) { index ->
                val item = influencesJson.getJSONObject(index)
                val joints = item.getJSONArray("joints")
                val weights = item.getJSONArray("weights")
                if (joints.length() != 4 || weights.length() != 4) return null
                VertexSkinWeights(
                    List(4) { joints.getInt(it) },
                    List(4) { weights.getDouble(it).toFloat().also { number -> if (!number.isFinite()) return null } }
                )
            }
            val nodeIndices = value.optJSONArray("jointNodeIndices")?.let { nodes -> List(nodes.length()) { nodes.getInt(it) } }.orEmpty()
            SkinningData(matrices, influences, nodeIndices).takeIf { it.isValid(vertexCount) }
        } catch (_: Exception) {
            null
        }
    }

    private fun transformJson(transform: Transform3D): JSONObject = JSONObject()
        .put("position", vectorJson(transform.position))
        .put("rotation", vectorJson(transform.rotation))
        .put("scale", vectorJson(transform.scale))

    private fun readTransform(value: JSONObject): Transform3D? = try {
        val transform = Transform3D(
            position = readVector(value.getJSONObject("position")),
            rotation = readVector(value.getJSONObject("rotation")),
            scale = readVector(value.getJSONObject("scale"))
        )
        transform.takeIf { isValidAnimationTransform(it) }
    } catch (_: Exception) { null }

    private fun isValidAnimationTransform(value: Transform3D): Boolean {
        fun finite(vector: Vector3) = vector.x.isFinite() && vector.y.isFinite() && vector.z.isFinite()
        return finite(value.position) && finite(value.rotation) && finite(value.scale) &&
            kotlin.math.abs(value.scale.x) >= 0.001f &&
            kotlin.math.abs(value.scale.y) >= 0.001f &&
            kotlin.math.abs(value.scale.z) >= 0.001f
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
