package com.crafts3d.ph.engine

import android.graphics.Color
import android.graphics.BitmapFactory
import android.opengl.GLUtils
import android.util.Base64
import com.crafts3d.ph.rigging.ImportedGltfRigDecoder
import com.crafts3d.ph.rigging.ImportedGltfRigStructure
import com.crafts3d.ph.rigging.ImportedGltfSkinningPoseEvaluator
import com.crafts3d.ph.scene.importer.ImportedGltfSkinningData
import com.crafts3d.ph.scene.importer.ImportedGltfSkinningDecoder
import android.util.Log
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.crafts3d.ph.animation.BezierMotionPath
import com.crafts3d.ph.animation.toWorldSpace
import com.crafts3d.ph.input.AxisHit
import com.crafts3d.ph.input.GizmoAxisPicker
import com.crafts3d.ph.rigging.ManualRig
import com.crafts3d.ph.rigging.ManualRigVisuals
import com.crafts3d.ph.rigging.ManualRigOverlayGeometryBuilder
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.CameraCompositionMode
import com.crafts3d.ph.scene.PrimitiveMesh
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt


enum class TransformMode { SELECT, MOVE, ROTATE, SCALE }

class Renderer3D(
    private val camera: Camera3D,
    private val scene: SceneManager,
    private val meshSelection: MeshComponentSelectionState,
    private val lightManager: com.crafts3d.ph.scene.LightManager
) : GLSurfaceView.Renderer {
    @Volatile private var manualRigOverlay: ManualRig? = null
    @Volatile private var selectedRigJointId: String? = null
    @Volatile private var boneHandleControllerSizePx = ManualRigVisuals.BONE_HANDLE_VISIBLE_SIZE_DP

    /** Sets the visible square controller size in physical viewport pixels. */
    fun setBoneHandleControllerSizePx(sizePx: Float) {
        if (sizePx.isFinite() && sizePx > 0f) boneHandleControllerSizePx = sizePx
    }
    // Imported glTF skin payloads are decoded once; only the pose-dependent vertex
    // positions are refreshed when the immutable ManualRig snapshot changes.
    private val importedRigStructures = HashMap<String, ImportedGltfRigStructure>()
    @Volatile private var importedRigStructureOverrides: Map<String, ImportedGltfRigStructure> = emptyMap()
    private val importedSkinningData = HashMap<String, ImportedGltfSkinningData>()
    private val importedSkinnedPositions = HashMap<String, Pair<Int, List<Float>>>()
    private val importedSkinningFailures = HashSet<String>()
    // Rebuilt once per GL frame and shared by visible and shadow skinning passes.
    private val frameImportedRigMetadata = HashMap<String, String>()
    @Volatile private var transformMode = TransformMode.SELECT
    @Volatile private var globalAxis = true
    @Volatile private var editingMode = false
    private data class LoopCutPreview(val objectId: String, val edgePositions: FloatArray)
    /** Identity-based key: scene geometry is stored as immutable snapshots. */
    private class MeshSourceKey(val positions: List<Float>, val normals: List<Float>?) {
        override fun equals(other: Any?): Boolean = other is MeshSourceKey &&
            positions === other.positions && normals === other.normals
        override fun hashCode(): Int = 31 * System.identityHashCode(positions) +
            (normals?.let(System::identityHashCode) ?: 0)
    }
    @Volatile private var loopCutPreview: LoopCutPreview? = null
    @Volatile private var pathMotionPaths: List<BezierMotionPath> = emptyList()
    data class PathGizmoTarget(val pathId: String, val pointIndex: Int, val control: PathControlKind)
    enum class PathControlKind { ANCHOR, INCOMING_HANDLE, OUTGOING_HANDLE }
    @Volatile private var pathGizmoTarget: PathGizmoTarget? = null
    @Volatile private var pathPreviewMarkerPosition: com.crafts3d.ph.scene.Vector3? = null
    private lateinit var previewDiamondPositions: FloatBuffer
    private lateinit var previewDiamondColors: FloatBuffer
    private val lightMarkerColors = mutableMapOf<com.crafts3d.ph.scene.LightType, FloatBuffer>()
    private val lightMarkerPositions = mutableMapOf<com.crafts3d.ph.scene.LightType, FloatBuffer>()
    private var program = 0
    private var texCoordLocation = -1
    private var baseColorTextureLocation = -1
    private var hasBaseColorTextureLocation = -1
    private val importedTextureIds = HashMap<String, Pair<Int, Int>>()
    private val importedTexCoordBuffers = HashMap<String, Pair<List<Float>, FloatBuffer>>()
    private val shadowPerformanceManager = ShadowPerformanceManager()
    // Directional shadow resources are recreated with each GL surface context.
    private var directionalShadowTarget: DirectionalShadowTarget? = null
    private var directionalShadowDepthProgram: DirectionalShadowDepthProgram? = null
    private var directionalShadowViewProjection: FloatArray? = null
    // One active Point Light uses a radial-depth cubemap (six faces) per frame.
    private var pointShadowTarget: PointShadowTarget? = null
    private var pointShadowDepthProgram: PointShadowDepthProgram? = null
    private var pointShadowLightPosition: FloatArray? = null
    // Spot shadows use an independent perspective depth map; directional and point
    // resources remain isolated and unchanged.
    private var spotShadowTarget: DirectionalShadowTarget? = null
    private var spotShadowDepthProgram: DirectionalShadowDepthProgram? = null
    private var spotShadowViewProjection: FloatArray? = null
    // Avoid retrying a failed GPU allocation every frame; retry only after quality/context changes.
    private var attemptedDirectionalShadowResolution = 0
    private var attemptedPointShadowResolution = 0
    private var attemptedSpotShadowResolution = 0
    private var frameSpotShadowLightIndex = -1
    private var spotShadowMapLocation = -1
    private var spotShadowMatrixLocation = -1
    private var spotShadowEnabledLocation = -1
    private var spotShadowLightIndexLocation = -1
    private var pointShadowFarPlane = 0f
    private var framePointShadowLightIndex = -1
    private var pointShadowMapLocation = -1
    private var pointShadowEnabledLocation = -1
    private var pointShadowLightIndexLocation = -1
    private var pointShadowPositionLocation = -1
    private var pointShadowFarPlaneLocation = -1
    private var shadowMapLocation = -1
    private var shadowMatrixLocation = -1
    private var shadowEnabledLocation = -1
    private var directionalShadowParamsLocation = -1
    private var pointShadowParamsLocation = -1
    private var spotShadowParamsLocation = -1
    private var shadowLightIndexLocation = -1
    private var frameShadowLightIndex = -1
    /** One camera-ranked snapshot is shared by shadow passes and the main lighting pass. */
    private var frameRenderableLights: List<com.crafts3d.ph.scene.SceneLight> = emptyList()
    private var frameSceneShadowRevision = 0L
    private var frameLightShadowRevision = 0L
    private var frameShadowCacheAllowed = false
    private var positionLocation = 0
    private var colorLocation = 0
    private var mvpLocation = 0
    private var normalLocation = 0
    private var modelLocation = 0
    private var normalMatrixLocation = 0
    private var lightingLocation = 0
    private var opacityLocation = 0
    private var lightCountLocation = 0
    private var lightColorIntensityLocation = 0
    private var lightPositionRangeLocation = 0
    private var lightDirectionTypeLocation = 0
    private var lightConeLocation = 0
    private lateinit var gridPositions: FloatBuffer
    private lateinit var gridColors: FloatBuffer
    private lateinit var cubePositions: FloatBuffer
    private lateinit var cubeColors: FloatBuffer
    private val primitiveMeshes = mutableMapOf<PrimitiveMesh, MeshData>()
    private val editedMeshes = mutableMapOf<String, Pair<MeshSourceKey, MeshData>>()
    private val importedSkinnedNormals = mutableMapOf<String, Pair<Int, List<Float>>>()
    private val smoothMeshes = mutableMapOf<String, Pair<com.crafts3d.ph.scene.MeshTopology, MeshData>>()
    private data class RecoloredMeshCache(val source: MeshData, val materialColor: Int?, val selected: Boolean, val result: MeshData)
    private val recoloredMeshes = mutableMapOf<String, RecoloredMeshCache>()
    private data class CachedPathGeometry(
        val source: BezierMotionPath,
        val curvePositions: FloatBuffer?,
        val curveColors: FloatBuffer?,
        val curveVertexCount: Int,
        val handlePositions: FloatBuffer?,
        val handleColors: FloatBuffer?,
        val handleVertexCount: Int,
        val markerPositions: FloatBuffer?,
        val markerColors: FloatBuffer?,
        val markerVertexCount: Int
    )
    private val pathGeometryCache = mutableMapOf<String, CachedPathGeometry>()
    private lateinit var gizmoPositions: FloatBuffer
    private lateinit var gizmoColors: FloatBuffer
    private lateinit var rotatePositions: FloatBuffer
    private lateinit var rotateColors: FloatBuffer
    private lateinit var scalePositions: FloatBuffer
    private lateinit var scaleColors: FloatBuffer
    private lateinit var selectionPositions: FloatBuffer
    private lateinit var selectionColors: FloatBuffer
    private lateinit var cameraBrandPositions: FloatBuffer
    private lateinit var cameraBrandColors: FloatBuffer
    private var gridVertexCount = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val viewProjection = FloatArray(16)
    private val mvp = FloatArray(16)
    private val normalMatrix = FloatArray(16)
    private val inverseModel = FloatArray(16)
    private val model = FloatArray(16)
    private var viewportWidth = 1
    private var viewportHeight = 1
    @Volatile private var compositionMode = CameraCompositionMode.FULL_LANDSCAPE
    @Volatile private var fpvCameraId: String? = null
    private var frameWidth = 1
    private var frameHeight = 1
    private var frameLeft = 0
    private var frameBottom = 0
    private var cachedSelectionVersion = -1L
    private var componentPositions: FloatBuffer? = null
    private var componentColors: FloatBuffer? = null
    private var componentVertexCount = 0
    private var componentDrawMode = GLES30.GL_POINTS

    @Volatile private var interactionViewProjection = FloatArray(16)
    @Volatile private var interactionFrame = intArrayOf(0, 0, 1, 1)

    data class PathAnchorHit(val pathId: String, val pointIndex: Int)
    data class PathHandleHit(val pathId: String, val pointIndex: Int, val incoming: Boolean)
    data class PathCurveHit(val pathId: String, val segmentIndex: Int, val t: Float)

    /**
     * Projects the selected object's mesh vertices into the editor viewport and
     * returns unique local-space vertices inside a normalized screen rectangle.
     * Triangle-list duplicates are collapsed by VertexBoxSelection.
     */
    fun verticesInsideScreenRect(objectId: String, rect: VertexSelectionRect): FloatArray {
        val item = scene.getObject(objectId) ?: return FloatArray(0)
        if (!scene.isEffectivelyVisible(objectId) || !item.selectable || item.locked) return FloatArray(0)
        val world = scene.worldMatrix(objectId) ?: return FloatArray(0)
        val mesh = if (item.smoothSurface && item.meshTopology != null) {
            PrimitiveMeshFactory.createFromTopology(item.meshTopology!!)
        } else {
            item.meshPositions?.let { PrimitiveMeshFactory.createFromPositions(item.primitive, it) }
                ?: PrimitiveMeshFactory.create(item.primitive)
        }
        val buffer = mesh.positions.duplicate().apply { position(0) }
        val projected = ArrayList<ProjectedMeshVertex>(buffer.remaining() / 3)
        val local = FloatArray(4)
        val worldPoint = FloatArray(4)
        val clip = FloatArray(4)
        val frame = interactionFrame
        val frameWidth = frame[2].coerceAtLeast(1)
        val frameHeight = frame[3].coerceAtLeast(1)
        val frameLeft = frame[0]
        val screenTop = viewportHeight - (frame[1] + frameHeight)
        while (buffer.remaining() >= 3) {
            local[0] = buffer.get()
            local[1] = buffer.get()
            local[2] = buffer.get()
            local[3] = 1f
            Matrix.multiplyMV(worldPoint, 0, world, 0, local, 0)
            Matrix.multiplyMV(clip, 0, interactionViewProjection, 0, worldPoint, 0)
            if (clip[3] <= 0.000001f || !clip.all { it.isFinite() }) continue
            val ndcX = clip[0] / clip[3]
            val ndcY = clip[1] / clip[3]
            val ndcZ = clip[2] / clip[3]
            projected += ProjectedMeshVertex(
                localX = local[0], localY = local[1], localZ = local[2],
                screenX = frameLeft + (ndcX + 1f) * 0.5f * frameWidth,
                screenY = screenTop + (1f - ndcY) * 0.5f * frameHeight,
                clipDepth = ndcZ
            )
        }
        return VertexBoxSelection.select(projected, rect)
    }

    /**
     * Projects authoritative editable topology faces into screen space and returns
     * every polygon intersecting the drag rectangle. Unlike vertex selection, this
     * keeps each polygon loop intact and never selects render-triangle diagonals.
     */
    fun facesInsideScreenRect(objectId: String, rect: VertexSelectionRect): List<FloatArray> {
        val item = scene.getObject(objectId) ?: return emptyList()
        if (!scene.isEffectivelyVisible(objectId) || !item.selectable || item.locked) return emptyList()
        val world = scene.worldMatrix(objectId) ?: return emptyList()
        val topology = (item.meshTopology ?: if (item.meshPositions == null) {
            MeshTopologyFactory.create(item.primitive)
        } else {
            null
        }) ?: return emptyList()
        if (!topology.isValid()) return emptyList()

        val frame = interactionFrame
        val width = frame[2].coerceAtLeast(1)
        val height = frame[3].coerceAtLeast(1)
        val left = frame[0]
        val screenTop = viewportHeight - (frame[1] + height)
        val projectedFaces = ArrayList<ProjectedMeshFace>(topology.faces.size)
        val worldPoint = FloatArray(4)
        val clip = FloatArray(4)

        for (face in topology.faces) {
            val localPositions = FloatArray(face.vertices.size * 3)
            val screenPositions = FloatArray(face.vertices.size * 2)
            val clipDepths = FloatArray(face.vertices.size)
            var visible = true
            face.vertices.forEachIndexed { index, vertexIndex ->
                val vertex = topology.vertices[vertexIndex]
                val x = vertex.x
                val y = vertex.y
                val z = vertex.z
                localPositions[index * 3] = x
                localPositions[index * 3 + 1] = y
                localPositions[index * 3 + 2] = z
                Matrix.multiplyMV(worldPoint, 0, world, 0, floatArrayOf(x, y, z, 1f), 0)
                Matrix.multiplyMV(clip, 0, interactionViewProjection, 0, worldPoint, 0)
                if (!clip.all { it.isFinite() } || clip[3] <= 0.000001f) {
                    visible = false
                } else {
                    val ndcX = clip[0] / clip[3]
                    val ndcY = clip[1] / clip[3]
                    val ndcZ = clip[2] / clip[3]
                    if (!ndcX.isFinite() || !ndcY.isFinite() || !ndcZ.isFinite() ||
                        ndcZ < -1f || ndcZ > 1f
                    ) {
                        visible = false
                    } else {
                        screenPositions[index * 2] = left + (ndcX + 1f) * 0.5f * width
                        screenPositions[index * 2 + 1] = screenTop + (1f - ndcY) * 0.5f * height
                        clipDepths[index] = ndcZ
                    }
                }
            }
            if (visible) projectedFaces += ProjectedMeshFace(localPositions, screenPositions, clipDepths)
        }
        return FaceBoxSelection.select(projectedFaces, rect)
    }

    /** Converts a screen touch into a world-space point on the editor floor (Y=0). */
    fun screenToFloor(screenX: Float, screenY: Float): com.crafts3d.ph.scene.Vector3? {
        val frame = interactionFrame
        val width = frame[2].coerceAtLeast(1)
        val height = frame[3].coerceAtLeast(1)
        val left = frame[0]
        val bottom = frame[1]
        val screenTop = viewportHeight - (bottom + height)
        if (screenX < left || screenX > left + width ||
            screenY < screenTop || screenY > screenTop + height) return null
        val ndcX = ((screenX - left) / width) * 2f - 1f
        val ndcY = 1f - ((screenY - screenTop) / height) * 2f
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, interactionViewProjection, 0)) return null
        fun unproject(z: Float): FloatArray? {
            val out = FloatArray(4)
            Matrix.multiplyMV(out, 0, inverse, 0, floatArrayOf(ndcX, ndcY, z, 1f), 0)
            if (kotlin.math.abs(out[3]) < 0.000001f) return null
            return floatArrayOf(out[0] / out[3], out[1] / out[3], out[2] / out[3])
        }
        val near = unproject(-1f) ?: return null
        val far = unproject(1f) ?: return null
        val dy = far[1] - near[1]
        if (kotlin.math.abs(dy) < 0.000001f) return null
        val t = -near[1] / dy
        if (t < 0f) return null
        return com.crafts3d.ph.scene.Vector3(
            near[0] + (far[0] - near[0]) * t,
            0f,
            near[2] + (far[2] - near[2]) * t
        )
    }

    /**
     * Converts a viewport touch to the intersection with an arbitrary world-space plane.
     * Used by 3D editor controls so dragging preserves the control's depth instead of
     * incorrectly snapping it to the world floor.
     */
    fun screenToPlane(
        screenX: Float,
        screenY: Float,
        planePoint: com.crafts3d.ph.scene.Vector3,
        planeNormal: com.crafts3d.ph.scene.Vector3
    ): com.crafts3d.ph.scene.Vector3? {
        if (!screenX.isFinite() || !screenY.isFinite() ||
            !planePoint.x.isFinite() || !planePoint.y.isFinite() || !planePoint.z.isFinite() ||
            !planeNormal.x.isFinite() || !planeNormal.y.isFinite() || !planeNormal.z.isFinite()
        ) return null
        val normalLength = kotlin.math.sqrt(
            planeNormal.x * planeNormal.x + planeNormal.y * planeNormal.y + planeNormal.z * planeNormal.z
        )
        if (normalLength < 0.000001f) return null
        val nx = planeNormal.x / normalLength
        val ny = planeNormal.y / normalLength
        val nz = planeNormal.z / normalLength
        val frame = interactionFrame
        val width = frame[2].coerceAtLeast(1)
        val height = frame[3].coerceAtLeast(1)
        val left = frame[0]
        val screenTop = viewportHeight - (frame[1] + height)
        if (screenX < left || screenX > left + width ||
            screenY < screenTop || screenY > screenTop + height
        ) return null
        val ndcX = ((screenX - left) / width) * 2f - 1f
        val ndcY = 1f - ((screenY - screenTop) / height) * 2f
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, interactionViewProjection, 0)) return null
        fun unproject(z: Float): FloatArray? {
            val out = FloatArray(4)
            Matrix.multiplyMV(out, 0, inverse, 0, floatArrayOf(ndcX, ndcY, z, 1f), 0)
            if (!out.all { it.isFinite() } || kotlin.math.abs(out[3]) < 0.000001f) return null
            return floatArrayOf(out[0] / out[3], out[1] / out[3], out[2] / out[3])
        }
        val near = unproject(-1f) ?: return null
        val far = unproject(1f) ?: return null
        val dx = far[0] - near[0]
        val dy = far[1] - near[1]
        val dz = far[2] - near[2]
        val denominator = dx * nx + dy * ny + dz * nz
        if (kotlin.math.abs(denominator) < 0.000001f) return null
        val t = (
            (planePoint.x - near[0]) * nx +
                (planePoint.y - near[1]) * ny +
                (planePoint.z - near[2]) * nz
            ) / denominator
        if (!t.isFinite() || t < 0f) return null
        return com.crafts3d.ph.scene.Vector3(
            near[0] + dx * t,
            near[1] + dy * t,
            near[2] + dz * t
        )
    }

    /** Picks a visible Bezier anchor; the smaller radius leaves most of each path stroke available for curve dragging. */
    fun pickPathAnchor(screenX: Float, screenY: Float): PathAnchorHit? {
        var best: PathAnchorHit? = null
        var bestDistance = 32f
        worldPathMotionPaths().forEach { path ->
            path.points.forEachIndexed { index, point ->
                val projected = projectPathPoint(point.position) ?: return@forEachIndexed
                val distance = kotlin.math.hypot(projected[0] - screenX, projected[1] - screenY)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = PathAnchorHit(path.id, index)
                }
            }
        }
        return best
    }

    /** Picks visible incoming/outgoing Bezier handles for direct viewport dragging. */
    fun pickPathHandle(screenX: Float, screenY: Float): PathHandleHit? {
        var best: PathHandleHit? = null
        var bestDistance = 44f
        worldPathMotionPaths().forEach { path ->
            path.points.forEachIndexed { index, point ->
                val handles = listOf(
                    Triple(point.incomingHandle, true, kotlin.math.sqrt(point.incomingHandle.x * point.incomingHandle.x + point.incomingHandle.y * point.incomingHandle.y + point.incomingHandle.z * point.incomingHandle.z)),
                    Triple(point.outgoingHandle, false, kotlin.math.sqrt(point.outgoingHandle.x * point.outgoingHandle.x + point.outgoingHandle.y * point.outgoingHandle.y + point.outgoingHandle.z * point.outgoingHandle.z))
                )
                handles.forEach handleLoop@{ (offset, incoming, length) ->
                    if (length < 0.0001f) return@handleLoop
                    val world = com.crafts3d.ph.scene.Vector3(
                        point.position.x + offset.x,
                        point.position.y + offset.y,
                        point.position.z + offset.z
                    )
                    val projected = projectPathPoint(world) ?: return@handleLoop
                    val distance = kotlin.math.hypot(projected[0] - screenX, projected[1] - screenY)
                    if (distance < bestDistance) {
                        bestDistance = distance
                        best = PathHandleHit(path.id, index, incoming)
                    }
                }
            }
        }
        return best
    }

    /** Picks any touchable point along a rendered Bezier segment, returning its segment and parameter. */
    fun pickPathCurve(screenX: Float, screenY: Float): PathCurveHit? {
        var best: PathCurveHit? = null
        var bestDistance = 30f
        val steps = 48
        worldPathMotionPaths().forEach { path ->
            for (segment in 0 until path.points.lastIndex) {
                val a = path.points[segment]
                val b = path.points[segment + 1]
                val p0 = a.position
                val p1 = com.crafts3d.ph.scene.Vector3(p0.x + a.outgoingHandle.x, p0.y + a.outgoingHandle.y, p0.z + a.outgoingHandle.z)
                val p3 = b.position
                val p2 = com.crafts3d.ph.scene.Vector3(p3.x + b.incomingHandle.x, p3.y + b.incomingHandle.y, p3.z + b.incomingHandle.z)
                fun pointAt(t: Float): com.crafts3d.ph.scene.Vector3 {
                    val u = 1f - t
                    val uu = u * u
                    val tt = t * t
                    return com.crafts3d.ph.scene.Vector3(
                        p0.x * uu * u + 3f * p1.x * uu * t + 3f * p2.x * u * tt + p3.x * tt * t,
                        p0.y * uu * u + 3f * p1.y * uu * t + 3f * p2.y * u * tt + p3.y * tt * t,
                        p0.z * uu * u + 3f * p1.z * uu * t + 3f * p2.z * u * tt + p3.z * tt * t
                    )
                }
                var previous = projectPathPoint(pointAt(0f)) ?: continue
                for (step in 1..steps) {
                    val t1 = step.toFloat() / steps
                    val current = projectPathPoint(pointAt(t1)) ?: continue
                    val dx = current[0] - previous[0]
                    val dy = current[1] - previous[1]
                    val lengthSquared = dx * dx + dy * dy
                    val fraction = if (lengthSquared <= 0.0001f) 0f else (
                        ((screenX - previous[0]) * dx + (screenY - previous[1]) * dy) / lengthSquared
                    ).coerceIn(0f, 1f)
                    val nearestX = previous[0] + dx * fraction
                    val nearestY = previous[1] + dy * fraction
                    val distance = kotlin.math.hypot(nearestX - screenX, nearestY - screenY)
                    if (distance < bestDistance) {
                        bestDistance = distance
                        val t0 = (step - 1).toFloat() / steps
                        best = PathCurveHit(path.id, segment, t0 + (t1 - t0) * fraction)
                    }
                    previous = current
                }
            }
        }
        return best
    }

    private fun projectPathPoint(point: com.crafts3d.ph.scene.Vector3): FloatArray? {
        val frame = interactionFrame
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, interactionViewProjection, 0,
            floatArrayOf(point.x, point.y, point.z, 1f), 0)
        if (clip[3] <= 0.000001f) return null
        val x = clip[0] / clip[3]
        val y = clip[1] / clip[3]
        val z = clip[2] / clip[3]
        if (z < -1f || z > 1f) return null
        val screenX = frame[0] + (x + 1f) * 0.5f * frame[2]
        val screenY = viewportHeight - (frame[1] + (y + 1f) * 0.5f * frame[3])
        return floatArrayOf(screenX, screenY)
    }

    fun setPathMotionPaths(paths: List<BezierMotionPath>) {
        // Keep canonical owner-local data. Resolve world transforms per frame so
        // moving/rotating/scaling an owner moves its path immediately.
        pathMotionPaths = paths.toList()
    }

    fun setPathPreviewMarker(position: com.crafts3d.ph.scene.Vector3?) {
        pathPreviewMarkerPosition = position?.takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
    }

    fun pathPointAt(path: BezierMotionPath, segmentIndex: Int, parameter: Float): com.crafts3d.ph.scene.Vector3? {
        val world = path.toWorldSpace(scene) ?: return null
        if (segmentIndex !in 0 until world.points.lastIndex) return null
        val a = world.points[segmentIndex]
        val b = world.points[segmentIndex + 1]
        val t = parameter.coerceIn(0f, 1f)
        val u = 1f - t
        val p0 = a.position
        val p1 = com.crafts3d.ph.scene.Vector3(p0.x + a.outgoingHandle.x, p0.y + a.outgoingHandle.y, p0.z + a.outgoingHandle.z)
        val p3 = b.position
        val p2 = com.crafts3d.ph.scene.Vector3(p3.x + b.incomingHandle.x, p3.y + b.incomingHandle.y, p3.z + b.incomingHandle.z)
        return com.crafts3d.ph.scene.Vector3(
            p0.x * u * u * u + 3f * p1.x * u * u * t + 3f * p2.x * u * t * t + p3.x * t * t * t,
            p0.y * u * u * u + 3f * p1.y * u * u * t + 3f * p2.y * u * t * t + p3.y * t * t * t,
            p0.z * u * u * u + 3f * p1.z * u * u * t + 3f * p2.z * u * t * t + p3.z * t * t * t
        )
    }

    private fun worldPathMotionPaths(): List<BezierMotionPath> =
        pathMotionPaths.mapNotNull { it.toWorldSpace(scene) }

    /**
     * Converts an owner-local path to stable Grid Floor world coordinates.
     * Path centerline is lifted by the existing stroke radius; X/Z are preserved
     * in world space, while the path no longer inherits later owner transforms.
     */
    fun pathOnGridFloor(path: BezierMotionPath, floorY: Float): BezierMotionPath? {
        val world = path.toWorldSpace(scene) ?: return null
        return world.copy(
            parentObjectId = null,
            points = world.points.map { point ->
                point.copy(
                    position = com.crafts3d.ph.scene.Vector3(point.position.x, floorY, point.position.z),
                    incomingHandle = com.crafts3d.ph.scene.Vector3(point.incomingHandle.x, 0f, point.incomingHandle.z),
                    outgoingHandle = com.crafts3d.ph.scene.Vector3(point.outgoingHandle.x, 0f, point.outgoingHandle.z)
                )
            }
        )
    }

    fun setPathGizmoTarget(pathId: String?, pointIndex: Int = -1, control: PathControlKind = PathControlKind.ANCHOR) {
        pathGizmoTarget = if (pathId == null || pointIndex < 0) null else PathGizmoTarget(pathId, pointIndex, control)
    }

    fun pathPointToWorld(path: BezierMotionPath, pointIndex: Int): com.crafts3d.ph.scene.Vector3? {
        val local = path.points.getOrNull(pointIndex)?.position ?: return null
        val worldPath = path.toWorldSpace(scene) ?: return null
        return worldPath.points.getOrNull(pointIndex)?.position ?: local.takeIf { path.parentObjectId == null }
    }

    fun pathControlPointToWorld(path: BezierMotionPath, pointIndex: Int, control: PathControlKind): com.crafts3d.ph.scene.Vector3? {
        val world = path.toWorldSpace(scene) ?: return null
        val point = world.points.getOrNull(pointIndex) ?: return null
        val offset = when (control) {
            PathControlKind.ANCHOR -> return point.position
            PathControlKind.INCOMING_HANDLE -> point.incomingHandle
            PathControlKind.OUTGOING_HANDLE -> point.outgoingHandle
        }
        return com.crafts3d.ph.scene.Vector3(point.position.x + offset.x, point.position.y + offset.y, point.position.z + offset.z)
    }

    /** Pick actual selected gizmo handles first, then the compact visible light markers. */
    fun pickLightAtScreen(screenX: Float, screenY: Float): String? {
        val lights = lightManager.allLights().filter { it.visible }
        val selectedId = lightManager.selectedLightId()
        val selected = lights.firstOrNull { it.id == selectedId }
        if (selected != null) {
            val displayMode = if (transformMode == TransformMode.SELECT) TransformMode.MOVE else transformMode
            val handle = pickLightGizmoAxis(
                screenX, screenY, selected.id,
                rotationMode = displayMode == TransformMode.ROTATE,
                scaleMode = displayMode == TransformMode.SCALE,
                globalAxis = globalAxis
            )
            if (handle != null) return selected.id
        }

        // Do not reserve a broad 110px halo around the selected light: that stole
        // ordinary orbit/pan gestures and made nearby objects difficult to touch.
        var bestId: String? = null
        var bestDistance = 28f
        lights.forEach { light ->
            val worldTransform = com.crafts3d.ph.scene.LightTransformResolver.resolve(light, scene.allObjects())
            val projected = projectPathPoint(worldTransform.position) ?: return@forEach
            val distance = kotlin.math.hypot(projected[0] - screenX, projected[1] - screenY)
            if (distance < bestDistance) {
                bestDistance = distance
                bestId = light.id
            }
        }
        return bestId
    }

    /** Hit-tests the selected light's active transform handles. */
    fun pickLightGizmoAxis(
        screenX: Float,
        screenY: Float,
        lightId: String,
        rotationMode: Boolean,
        scaleMode: Boolean,
        globalAxis: Boolean = true,
        preferredRotationAxis: com.crafts3d.ph.input.GizmoAxis? = null
    ): AxisHit? {
        val light = lightManager.allLights().firstOrNull { it.id == lightId && it.visible && !it.locked } ?: return null
        val worldTransform = com.crafts3d.ph.scene.LightTransformResolver.resolve(light, scene.allObjects())
        return pickGizmoAxisAtPosition(
            screenX, screenY, worldTransform.position,
            rotationMode = rotationMode, scaleMode = scaleMode,
            globalAxis = globalAxis, objectRotation = worldTransform.rotation,
            gizmoScaleOverride = (camera.snapshot().distance * 0.055f).coerceIn(0.55f, 2.2f),
            includeOtherHandles = true,
            preferredRotationAxis = preferredRotationAxis
        )
    }

    fun pickPathGizmoAxis(screenX: Float, screenY: Float, pathId: String, pointIndex: Int, control: PathControlKind = PathControlKind.ANCHOR): AxisHit? {
        val path = pathMotionPaths.firstOrNull { it.id == pathId } ?: return null
        val center = pathControlPointToWorld(path, pointIndex, control) ?: return null
        return pickGizmoAxisAtPosition(screenX, screenY, center)
    }

    fun pickPathGizmoAxisAtPosition(screenX: Float, screenY: Float, center: com.crafts3d.ph.scene.Vector3): AxisHit? =
        pickGizmoAxisAtPosition(screenX, screenY, center)

    private fun pickGizmoAxisAtPosition(
        screenX: Float,
        screenY: Float,
        center: com.crafts3d.ph.scene.Vector3,
        rotationMode: Boolean = false,
        scaleMode: Boolean = false,
        globalAxis: Boolean = true,
        objectRotation: com.crafts3d.ph.scene.Vector3 = com.crafts3d.ph.scene.Vector3(),
        gizmoScaleOverride: Float = 0.8f,
        includeOtherHandles: Boolean = false,
        preferredRotationAxis: com.crafts3d.ph.input.GizmoAxis? = null
    ): AxisHit? {
        val frame = interactionFrame
        val width = frame[2].coerceAtLeast(1)
        val height = frame[3].coerceAtLeast(1)
        val screenTop = viewportHeight - (frame[1] + height)
        if (screenX < frame[0] || screenX > frame[0] + width || screenY < screenTop || screenY > screenTop + height) return null
        return GizmoAxisPicker.hitTest(
            camera, center.x, center.y, center.z,
            screenX - frame[0], screenY - screenTop, width, height,
            rotationMode = rotationMode, scaleMode = scaleMode,
            gizmoScaleOverride = gizmoScaleOverride,
            objectRotation = objectRotation, globalAxis = globalAxis,
            viewProjectionOverride = interactionViewProjection,
            preferredRotationAxis = preferredRotationAxis
        )?.let { hit ->
            if (includeOtherHandles || (hit.type == com.crafts3d.ph.input.GizmoHandleType.AXIS && hit.axis != null)) hit else null
        }
    }

    fun worldPointToPathSpace(path: BezierMotionPath, worldPoint: com.crafts3d.ph.scene.Vector3): com.crafts3d.ph.scene.Vector3? {
        val ownerId = path.parentObjectId ?: return worldPoint
        val world = scene.worldMatrix(ownerId) ?: return null
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, world, 0)) return null
        val out = FloatArray(4)
        Matrix.multiplyMV(out, 0, inverse, 0, floatArrayOf(worldPoint.x, worldPoint.y, worldPoint.z, 1f), 0)
        if (kotlin.math.abs(out[3]) < 0.000001f) return null
        return com.crafts3d.ph.scene.Vector3(out[0] / out[3], out[1] / out[3], out[2] / out[3])
    }

    fun worldVectorToPathSpace(path: BezierMotionPath, worldVector: com.crafts3d.ph.scene.Vector3): com.crafts3d.ph.scene.Vector3? {
        val ownerId = path.parentObjectId ?: return worldVector
        val world = scene.worldMatrix(ownerId) ?: return null
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, world, 0)) return null
        val out = FloatArray(4)
        Matrix.multiplyMV(out, 0, inverse, 0, floatArrayOf(worldVector.x, worldVector.y, worldVector.z, 0f), 0)
        return com.crafts3d.ph.scene.Vector3(out[0], out[1], out[2])
    }

    fun setTransformMode(mode: TransformMode) { transformMode = mode }
    fun currentTransformMode(): TransformMode = transformMode
    fun setGlobalAxis(enabled: Boolean) { globalAxis = enabled }
    fun setEditingMode(enabled: Boolean) { editingMode = enabled }

    /** Sets or clears the non-destructive Loop Cut preview for one scene object. */
    fun setLoopCutPreview(objectId: String?, edgePositions: FloatArray? = null) {
        loopCutPreview = if (
            objectId != null && edgePositions != null &&
            edgePositions.isNotEmpty() && edgePositions.size % 6 == 0 &&
            edgePositions.all { it.isFinite() }
        ) LoopCutPreview(objectId, edgePositions.copyOf()) else null
    }
    fun setCompositionMode(mode: CameraCompositionMode) { compositionMode = mode }
    fun setFpvCameraId(id: String?) { fpvCameraId = id }

    /** Approximate touch picking for visible scene-object centers in the active Camera FPV. */
    fun pickObjectAtScreen(screenX: Float, screenY: Float): String? {
        val id = fpvCameraId ?: return null
        val cameraObject = scene.getObject(id) ?: return null
        val world = scene.worldTransform(id) ?: return null
        val orientation = FloatArray(16)
        Matrix.setIdentityM(orientation, 0)
        // Apply yaw before pitch so local -Z points exactly toward the orbit target.
        Matrix.rotateM(orientation, 0, world.rotation.y, 0f, 1f, 0f)
        Matrix.rotateM(orientation, 0, world.rotation.x, 1f, 0f, 0f)
        Matrix.rotateM(orientation, 0, world.rotation.z, 0f, 0f, 1f)
        val forward = FloatArray(4)
        val up = FloatArray(4)
        Matrix.multiplyMV(forward, 0, orientation, 0, floatArrayOf(0f, 0f, -1f, 0f), 0)
        Matrix.multiplyMV(up, 0, orientation, 0, floatArrayOf(0f, 1f, 0f, 0f), 0)
        val viewMatrix = FloatArray(16)
        Matrix.setLookAtM(
            viewMatrix, 0,
            world.position.x, world.position.y, world.position.z,
            world.position.x + forward[0], world.position.y + forward[1], world.position.z + forward[2],
            up[0], up[1], up[2]
        )
        val projectionMatrix = FloatArray(16)
        val perspective = cameraObject.cameraPerspective ?: return null
        val width = viewportWidth.coerceAtLeast(1)
        val height = viewportHeight.coerceAtLeast(1)
        updateProjectionForSceneCamera(
            projectionMatrix, width, height, perspective.target,
            CameraOrbitMath.distance(world.position, perspective.target),
            perspective.fieldOfView
        )
        val viewProjectionMatrix = FloatArray(16)
        Matrix.multiplyMM(viewProjectionMatrix, 0, projectionMatrix, 0, viewMatrix, 0)
        val inverseViewProjection = FloatArray(16)
        if (!Matrix.invertM(inverseViewProjection, 0, viewProjectionMatrix, 0)) return null
        val ndcX = screenX / width * 2f - 1f
        val ndcY = 1f - screenY / height * 2f
        fun unproject(z: Float): FloatArray? {
            val point = FloatArray(4)
            Matrix.multiplyMV(point, 0, inverseViewProjection, 0, floatArrayOf(ndcX, ndcY, z, 1f), 0)
            if (kotlin.math.abs(point[3]) < 0.000001f) return null
            return floatArrayOf(point[0] / point[3], point[1] / point[3], point[2] / point[3], 1f)
        }
        val nearPoint = unproject(-1f) ?: return null
        val farPoint = unproject(1f) ?: return null
        var bestId: String? = null
        var bestDistance = Float.POSITIVE_INFINITY
        scene.allObjects().forEach { item ->
            if (item.id == id || item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA ||
                item.type == com.crafts3d.ph.scene.SceneObjectType.GROUP ||
                !item.selectable || !scene.isEffectivelyVisible(item.id)) return@forEach
            val worldMatrix = scene.worldMatrix(item.id) ?: return@forEach
            val inverseWorld = FloatArray(16)
            if (!Matrix.invertM(inverseWorld, 0, worldMatrix, 0)) return@forEach
            val localNear = FloatArray(4)
            val localFar = FloatArray(4)
            Matrix.multiplyMV(localNear, 0, inverseWorld, 0, nearPoint, 0)
            Matrix.multiplyMV(localFar, 0, inverseWorld, 0, farPoint, 0)
            val origin = floatArrayOf(localNear[0], localNear[1], localNear[2])
            val direction = floatArrayOf(
                localFar[0] - localNear[0],
                localFar[1] - localNear[1],
                localFar[2] - localNear[2]
            )
            val mesh = if (item.smoothSurface && item.meshTopology != null) {
                PrimitiveMeshFactory.createFromTopology(item.meshTopology)
            } else {
                item.meshPositions?.let { PrimitiveMeshFactory.createFromPositions(item.primitive, it) }
                    ?: primitiveMeshes[item.primitive]
                    ?: PrimitiveMeshFactory.create(item.primitive)
            }
            val buffer = mesh.positions.duplicate().apply { position(0) }
            val vertices = FloatArray(buffer.remaining()).also { buffer.get(it) }
            val triangleCount = if (item.meshPositions == null && item.primitive == com.crafts3d.ph.scene.PrimitiveMesh.PLANE) {
                (vertices.size / 3 - 2).coerceAtLeast(0)
            } else vertices.size / 9
            var nearestHit = Float.POSITIVE_INFINITY
            for (triangle in 0 until triangleCount) {
                val a = if (item.meshPositions == null && item.primitive == com.crafts3d.ph.scene.PrimitiveMesh.PLANE) triangle * 3 else triangle * 9
                val b = if (item.meshPositions == null && item.primitive == com.crafts3d.ph.scene.PrimitiveMesh.PLANE) (triangle + 1) * 3 else a + 3
                val c = if (item.meshPositions == null && item.primitive == com.crafts3d.ph.scene.PrimitiveMesh.PLANE) (triangle + 2) * 3 else a + 6
                if (c + 2 >= vertices.size) continue
                val v0 = floatArrayOf(vertices[a], vertices[a + 1], vertices[a + 2])
                val v1 = floatArrayOf(vertices[b], vertices[b + 1], vertices[b + 2])
                val v2 = floatArrayOf(vertices[c], vertices[c + 1], vertices[c + 2])
                val edge1 = floatArrayOf(v1[0] - v0[0], v1[1] - v0[1], v1[2] - v0[2])
                val edge2 = floatArrayOf(v2[0] - v0[0], v2[1] - v0[1], v2[2] - v0[2])
                val p = floatArrayOf(
                    direction[1] * edge2[2] - direction[2] * edge2[1],
                    direction[2] * edge2[0] - direction[0] * edge2[2],
                    direction[0] * edge2[1] - direction[1] * edge2[0]
                )
                val determinant = edge1[0] * p[0] + edge1[1] * p[1] + edge1[2] * p[2]
                if (kotlin.math.abs(determinant) < 0.000001f) continue
                val inverseDeterminant = 1f / determinant
                val tVector = floatArrayOf(origin[0] - v0[0], origin[1] - v0[1], origin[2] - v0[2])
                val u = (tVector[0] * p[0] + tVector[1] * p[1] + tVector[2] * p[2]) * inverseDeterminant
                if (u < 0f || u > 1f) continue
                val q = floatArrayOf(
                    tVector[1] * edge1[2] - tVector[2] * edge1[1],
                    tVector[2] * edge1[0] - tVector[0] * edge1[2],
                    tVector[0] * edge1[1] - tVector[1] * edge1[0]
                )
                val v = (direction[0] * q[0] + direction[1] * q[1] + direction[2] * q[2]) * inverseDeterminant
                if (v < 0f || u + v > 1f) continue
                val distance = (edge2[0] * q[0] + edge2[1] * q[1] + edge2[2] * q[2]) * inverseDeterminant
                if (distance >= 0f && distance < nearestHit) nearestHit = distance
            }
            if (nearestHit < bestDistance) {
                bestDistance = nearestHit
                bestId = item.id
            }
        }
        return bestId
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        shadowPerformanceManager.invalidateAll()
        attemptedDirectionalShadowResolution = 0
        attemptedPointShadowResolution = 0
        attemptedSpotShadowResolution = 0
        importedTextureIds.clear()
        importedTexCoordBuffers.clear()
        GLES30.glClearColor(0.035f, 0.047f, 0.067f, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        directionalShadowTarget = DirectionalShadowTarget().also { target ->
            if (!target.create()) directionalShadowTarget = null
        }
        directionalShadowDepthProgram = DirectionalShadowDepthProgram().also { depth ->
            if (!depth.create()) directionalShadowDepthProgram = null
        }
        pointShadowTarget = PointShadowTarget().also { target ->
            if (!target.create()) pointShadowTarget = null
        }
        pointShadowDepthProgram = PointShadowDepthProgram().also { depth ->
            if (!depth.create()) pointShadowDepthProgram = null
        }
        spotShadowTarget = DirectionalShadowTarget().also { target ->
            if (!target.create()) spotShadowTarget = null
        }
        spotShadowDepthProgram = DirectionalShadowDepthProgram().also { depth ->
            if (!depth.create()) spotShadowDepthProgram = null
        }
        positionLocation = GLES30.glGetAttribLocation(program, "aPosition")
        colorLocation = GLES30.glGetAttribLocation(program, "aColor")
        texCoordLocation = GLES30.glGetAttribLocation(program, "aTexCoord")
        baseColorTextureLocation = GLES30.glGetUniformLocation(program, "uBaseColorTexture")
        hasBaseColorTextureLocation = GLES30.glGetUniformLocation(program, "uHasBaseColorTexture")
        mvpLocation = GLES30.glGetUniformLocation(program, "uMvp")
        normalLocation = GLES30.glGetAttribLocation(program, "aNormal")
        modelLocation = GLES30.glGetUniformLocation(program, "uModel")
        normalMatrixLocation = GLES30.glGetUniformLocation(program, "uNormalMatrix")
        lightingLocation = GLES30.glGetUniformLocation(program, "uUseLighting")
        opacityLocation = GLES30.glGetUniformLocation(program, "uOpacity")
        lightCountLocation = GLES30.glGetUniformLocation(program, "uLightCount")
        lightColorIntensityLocation = GLES30.glGetUniformLocation(program, "uLightColorIntensity[0]")
        lightPositionRangeLocation = GLES30.glGetUniformLocation(program, "uLightPositionRange[0]")
        lightDirectionTypeLocation = GLES30.glGetUniformLocation(program, "uLightDirectionType[0]")
        lightConeLocation = GLES30.glGetUniformLocation(program, "uLightCone[0]")
        shadowMapLocation = GLES30.glGetUniformLocation(program, "uShadowMap")
        shadowMatrixLocation = GLES30.glGetUniformLocation(program, "uShadowMatrix")
        shadowEnabledLocation = GLES30.glGetUniformLocation(program, "uShadowEnabled")
        directionalShadowParamsLocation = GLES30.glGetUniformLocation(program, "uDirectionalShadowParams")
        pointShadowParamsLocation = GLES30.glGetUniformLocation(program, "uPointShadowParams")
        spotShadowParamsLocation = GLES30.glGetUniformLocation(program, "uSpotShadowParams")
        shadowLightIndexLocation = GLES30.glGetUniformLocation(program, "uShadowLightIndex")
        pointShadowMapLocation = GLES30.glGetUniformLocation(program, "uPointShadowMap")
        pointShadowEnabledLocation = GLES30.glGetUniformLocation(program, "uPointShadowEnabled")
        pointShadowLightIndexLocation = GLES30.glGetUniformLocation(program, "uPointShadowLightIndex")
        pointShadowPositionLocation = GLES30.glGetUniformLocation(program, "uPointShadowLightPosition")
        pointShadowFarPlaneLocation = GLES30.glGetUniformLocation(program, "uPointShadowFarPlane")
        spotShadowMapLocation = GLES30.glGetUniformLocation(program, "uSpotShadowMap")
        spotShadowMatrixLocation = GLES30.glGetUniformLocation(program, "uSpotShadowMatrix")
        spotShadowEnabledLocation = GLES30.glGetUniformLocation(program, "uSpotShadowEnabled")
        spotShadowLightIndexLocation = GLES30.glGetUniformLocation(program, "uSpotShadowLightIndex")
        validateShaderInterface()
        // Each shadow sampler has a distinct unit: directional 2D=0, point cube=1,
        // and Spot perspective 2D=2. Three units are within GLES 3 minimum limits.
        GLES30.glUseProgram(program)
        GLES30.glUniform1f(opacityLocation, 1f)
        GLES30.glUniform1i(shadowMapLocation, 0)
        GLES30.glUniform1i(pointShadowMapLocation, 1)
        GLES30.glUniform1i(spotShadowMapLocation, 2)
        GLES30.glUniform1i(baseColorTextureLocation, 3)
        GLES30.glUniform1i(hasBaseColorTextureLocation, 0)
        GLES30.glUseProgram(0)
        buildGrid()
        PrimitiveMesh.values().forEach { primitive ->
            primitiveMeshes[primitive] = PrimitiveMeshFactory.create(primitive)
        }
        buildGizmo()
        buildPreviewDiamond()
        buildLightMarkerColors()
        buildSelectionOutline()
        buildCameraBranding()
    }

    /** Fail early with a useful message if the linked GLES program is missing a required input. */
    private fun validateShaderInterface() {
        val requiredLocations = listOf(
            "aPosition" to positionLocation,
            "aColor" to colorLocation,
            "aNormal" to normalLocation,
            "aTexCoord" to texCoordLocation,
            "uBaseColorTexture" to baseColorTextureLocation,
            "uHasBaseColorTexture" to hasBaseColorTextureLocation,
            "uMvp" to mvpLocation,
            "uModel" to modelLocation,
            "uNormalMatrix" to normalMatrixLocation,
            "uUseLighting" to lightingLocation,
            "uOpacity" to opacityLocation,
            "uLightCount" to lightCountLocation,
            "uLightColorIntensity[0]" to lightColorIntensityLocation,
            "uLightPositionRange[0]" to lightPositionRangeLocation,
            "uLightDirectionType[0]" to lightDirectionTypeLocation,
            "uLightCone[0]" to lightConeLocation,
            "uShadowMap" to shadowMapLocation,
            "uShadowMatrix" to shadowMatrixLocation,
            "uShadowEnabled" to shadowEnabledLocation,
            "uDirectionalShadowParams" to directionalShadowParamsLocation,
            "uPointShadowParams" to pointShadowParamsLocation,
            "uSpotShadowParams" to spotShadowParamsLocation,
            "uShadowLightIndex" to shadowLightIndexLocation,
            "uPointShadowMap" to pointShadowMapLocation,
            "uPointShadowEnabled" to pointShadowEnabledLocation,
            "uPointShadowLightIndex" to pointShadowLightIndexLocation,
            "uPointShadowLightPosition" to pointShadowPositionLocation,
            "uPointShadowFarPlane" to pointShadowFarPlaneLocation,
            "uSpotShadowMap" to spotShadowMapLocation,
            "uSpotShadowMatrix" to spotShadowMatrixLocation,
            "uSpotShadowEnabled" to spotShadowEnabledLocation,
            "uSpotShadowLightIndex" to spotShadowLightIndexLocation
        )
        val missing = requiredLocations.filter { it.second < 0 }.map { it.first }
        check(missing.isEmpty()) {
            "Crafts3D GLES shader is missing required inputs: ${missing.joinToString()}"
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)

    }

    /** Estimate the scene's world-space extent around the active camera focal point. */
    private fun sceneExtentFromTarget(target: com.crafts3d.ph.scene.Vector3): Float =
        scene.allObjects()
            .filter {
                scene.isEffectivelyVisible(it.id) &&
                    it.type != com.crafts3d.ph.scene.SceneObjectType.GROUP &&
                    it.type != com.crafts3d.ph.scene.SceneObjectType.CAMERA
            }
            .mapNotNull { item ->
                val world = scene.worldTransform(item.id) ?: return@mapNotNull null
                val dx = world.position.x - target.x
                val dy = world.position.y - target.y
                val dz = world.position.z - target.z
                val radius = maxOf(
                    kotlin.math.abs(world.scale.x),
                    kotlin.math.abs(world.scale.y),
                    kotlin.math.abs(world.scale.z)
                )
                sqrt(dx * dx + dy * dy + dz * dz) + radius
            }.maxOrNull() ?: 1f

    /** Use one depth-range policy for Internal PerspectiveView, FPV rendering and FPV picking. */
    private fun updateProjectionForSceneCamera(
        out: FloatArray,
        width: Int,
        height: Int,
        target: com.crafts3d.ph.scene.Vector3,
        distance: Float,
        fieldOfView: Float
    ) {
        val range = CameraDepthRangeMath.calculate(distance, sceneExtentFromTarget(target))
        Matrix.perspectiveM(
            out, 0, fieldOfView, width.coerceAtLeast(1).toFloat() / height.coerceAtLeast(1),
            range.near, range.far
        )
    }

    /** Dynamic near/far planes keep close and distant zooms inside the depth range. */
    private fun updateProjectionForCameraDistance(distance: Float) {
        val state = camera.snapshot()
        updateProjectionForSceneCamera(
            projection, frameWidth, frameHeight,
            com.crafts3d.ph.scene.Vector3(state.targetX, state.targetY, state.targetZ),
            distance, state.fieldOfView
        )
    }

    override fun onDrawFrame(gl: GL10?) {
        // Preserve the previous first-match behavior while avoiding a full scene scan
        // for every skinned primitive (positions and normals, visible and shadow pass).
        frameImportedRigMetadata.clear()
        scene.allObjects().forEach { item ->
            val assetId = item.importedRigAssetId?.takeIf { it.isNotBlank() } ?: return@forEach
            val metadata = item.importedRigDataJson ?: return@forEach
            frameImportedRigMetadata.putIfAbsent(assetId, metadata)
        }
        pruneInactiveImportedRigCaches(frameImportedRigMetadata.keys)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val fpvId = fpvCameraId
        val screenAspect = viewportWidth.toFloat() / viewportHeight.toFloat()
        // Camera FPV fills the landscape display; MainViewport keeps its own composition guide.
        val targetAspect = if (fpvId != null) screenAspect else when (compositionMode) {
            CameraCompositionMode.FULL_LANDSCAPE -> screenAspect
            CameraCompositionMode.LANDSCAPE -> 16f / 9f
            CameraCompositionMode.PORTRAIT -> 9f / 16f
        }
        if (screenAspect > targetAspect) {
            frameHeight = viewportHeight
            frameWidth = (frameHeight * targetAspect).toInt().coerceIn(1, viewportWidth)
        } else {
            frameWidth = viewportWidth
            frameHeight = (frameWidth / targetAspect).toInt().coerceIn(1, viewportHeight)
        }
        frameLeft = (viewportWidth - frameWidth) / 2
        frameBottom = (viewportHeight - frameHeight) / 2
        GLES30.glViewport(frameLeft, frameBottom, frameWidth, frameHeight)
        val state = camera.snapshot()
        val internalTarget = com.crafts3d.ph.scene.Vector3(state.targetX, state.targetY, state.targetZ)
        var selectionCameraPosition = CameraOrbitMath.position(internalTarget, state.yaw, state.pitch, state.distance)
        var selectionCameraTarget = internalTarget
        var selectionCameraForward = CameraOrbitMath.directionToTarget(selectionCameraPosition, selectionCameraTarget)
        if (fpvId != null) {
            val fpvObject = scene.getObject(fpvId)
            val world = fpvObject?.let { scene.worldTransform(it.id) }
            if (fpvObject == null || world == null || fpvObject.type != com.crafts3d.ph.scene.SceneObjectType.CAMERA) {
                fpvCameraId = null
            } else {
                val perspective = fpvObject.cameraPerspective
                    ?: com.crafts3d.ph.scene.CameraPerspectiveState()
                updateProjectionForSceneCamera(
                    projection, frameWidth, frameHeight, perspective.target,
                    CameraOrbitMath.distance(world.position, perspective.target),
                    perspective.fieldOfView
                )
                // Match Internal PerspectiveView exactly: look from the Camera's world
                // position toward its persisted orbit target. Never reconstruct the view
                // from decomposed Euler angles, which can wrap at the 90-degree boundary
                // (for example X=143, Y=87, Z=-180) and point the lens away from the scene.
                val forward = CameraOrbitMath.directionToTarget(world.position, perspective.target)
                selectionCameraPosition = world.position
                selectionCameraTarget = perspective.target
                selectionCameraForward = forward
                Matrix.setLookAtM(
                    view, 0,
                    world.position.x, world.position.y, world.position.z,
                    world.position.x + forward.x, world.position.y + forward.y, world.position.z + forward.z,
                    0f, 1f, 0f
                )
            }
        } else {
            updateProjectionForCameraDistance(state.distance)
            val yaw = Math.toRadians(state.yaw.toDouble())
            val pitch = Math.toRadians(state.pitch.toDouble())
            val horizontal = state.distance * cos(pitch).toFloat()
            val eyeX = state.targetX + horizontal * sin(yaw).toFloat()
            val eyeY = state.targetY + state.distance * sin(pitch).toFloat()
            val eyeZ = state.targetZ + horizontal * cos(yaw).toFloat()
            Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, state.targetX, state.targetY, state.targetZ, 0f, 1f, 0f)
        }
        Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
        // Capture revisions around both snapshots. If an editor mutation races this
        // frame, render normally but do not commit a cache entry from a mixed snapshot.
        val sceneRevisionBefore = scene.shadowRevision()
        val lightRevisionBefore = lightManager.shadowRevision()
        val lightSelectionObjects = scene.allObjects()
        frameRenderableLights = lightManager.renderableLights(
            MAX_RENDER_LIGHTS,
            com.crafts3d.ph.scene.LightRenderView(
                selectionCameraPosition, selectionCameraForward, selectionCameraTarget
            ),
            lightSelectionObjects
        )
        frameSceneShadowRevision = scene.shadowRevision()
        frameLightShadowRevision = lightManager.shadowRevision()
        frameShadowCacheAllowed =
            sceneRevisionBefore == frameSceneShadowRevision &&
            lightRevisionBefore == frameLightShadowRevision
        interactionViewProjection = viewProjection.copyOf()
        interactionFrame = intArrayOf(frameLeft, frameBottom, frameWidth, frameHeight)

        // Shadow-map quality changes are applied on the GL thread before any depth pass.
        synchronizeShadowTargetQuality()
        // Render scene geometry from the first enabled directional light before the camera pass.
        renderDirectionalShadowDepthPass(fpvId)
        renderPointShadowDepthPass(fpvId)
        renderSpotShadowDepthPass(fpvId)
        prepareMainViewportPass()
        applySceneLights()
        // The editor grid is an unlit overlay: never inherit material-lighting
        // uniforms or depth/color state from either off-screen shadow pass.
        GLES30.glUniform1i(lightingLocation, 0)
        Matrix.setIdentityM(model, 0)
        setMvp(model)
        if (gridVertexCount > 0) {
            drawGeometry(gridPositions, gridColors, gridVertexCount, GLES30.GL_LINES)
        }

        val selected = scene.selectedObject()
        scene.allObjects().filter {
            scene.isEffectivelyVisible(it.id) &&
                it.type != com.crafts3d.ph.scene.SceneObjectType.GROUP &&
                // The permanent Default Camera is an internal viewport controller, not a scene prop.
                it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID &&
                !(fpvCameraId != null && it.id == fpvCameraId)
        }.forEach { item -> drawSceneObject(item) }
        drawPathMotionPaths()
        drawPathPreviewMarker()
        drawPathEndpointGizmo()
        drawLightGizmos()
        drawManualRigOverlay()
        drawSelectedRigJointGizmo()
        // The active FPV Camera is the viewpoint itself: never draw its own
        // world-space gizmo over the image. Shape gizmos remain available in FPV.
        if (selected != null && selected.id != fpvId) drawGizmo(selected)
        if (fpvCameraId == null) {
            drawMeshComponentSelection()
            drawFacePairSelection()
            if (compositionMode != CameraCompositionMode.FULL_LANDSCAPE) drawCompositionFrame()
        }
    }


    /** Reallocate only the affected depth targets when a per-light quality preset changes. */
    private fun synchronizeShadowTargetQuality() {
        val active = frameRenderableLights
        val directionalResolution = active.firstOrNull { it.type == com.crafts3d.ph.scene.LightType.DIRECTIONAL && it.properties.castShadows }
            ?.properties?.shadowQuality?.resolution ?: com.crafts3d.ph.scene.ShadowQuality.MEDIUM.resolution
        val pointResolution = active.firstOrNull { it.type == com.crafts3d.ph.scene.LightType.POINT && it.properties.castShadows }
            ?.properties?.shadowQuality?.resolution ?: com.crafts3d.ph.scene.ShadowQuality.MEDIUM.resolution
        val spotResolution = active.firstOrNull { it.type == com.crafts3d.ph.scene.LightType.SPOT && it.properties.castShadows }
            ?.properties?.shadowQuality?.resolution ?: com.crafts3d.ph.scene.ShadowQuality.MEDIUM.resolution

        if (directionalShadowTarget?.resolution != directionalResolution &&
            attemptedDirectionalShadowResolution != directionalResolution) {
            directionalShadowTarget?.destroy()
            attemptedDirectionalShadowResolution = directionalResolution
            directionalShadowTarget = DirectionalShadowTarget(directionalResolution).also {
                if (!it.create()) directionalShadowTarget = null
            }
            directionalShadowViewProjection = null
        }
        if (pointShadowTarget?.resolution != pointResolution &&
            attemptedPointShadowResolution != pointResolution) {
            pointShadowTarget?.destroy()
            attemptedPointShadowResolution = pointResolution
            pointShadowTarget = PointShadowTarget(pointResolution).also {
                if (!it.create()) pointShadowTarget = null
            }
            pointShadowLightPosition = null
            pointShadowFarPlane = 0f
        }
        if (spotShadowTarget?.resolution != spotResolution &&
            attemptedSpotShadowResolution != spotResolution) {
            spotShadowTarget?.destroy()
            attemptedSpotShadowResolution = spotResolution
            spotShadowTarget = DirectionalShadowTarget(spotResolution).also {
                if (!it.create()) spotShadowTarget = null
            }
            spotShadowViewProjection = null
        }
    }

    /**
     * Re-establish a known default-framebuffer state after the off-screen shadow passes.
     *
     * The Scene grid must render on the very first empty-scene frame as well as after
     * objects are added. Shadow-map FBOs and depth programs are isolated from this pass:
     * no inherited scissor, stencil, blend, rasterizer-discard, write-mask, depth-function,
     * or polygon-offset state is allowed to suppress the grid draw.
     */
    private fun prepareMainViewportPass() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(frameLeft, frameBottom, frameWidth, frameHeight)
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        GLES30.glDisable(GLES30.GL_STENCIL_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_RASTERIZER_DISCARD)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glColorMask(true, true, true, true)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LESS)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(program)
    }

    /**
     * Populate the directional-light depth texture. This is a depth-only caster pass;
     * the main material shader will sample this texture in the subsequent shadow-lighting step.
     */
    private fun renderDirectionalShadowDepthPass(fpvId: String?) {
        val target = directionalShadowTarget?.takeIf { it.isReady } ?: run {
            directionalShadowViewProjection = null
            return
        }
        val depthProgram = directionalShadowDepthProgram?.takeIf { it.isReady } ?: run {
            directionalShadowViewProjection = null
            return
        }
        val objects = scene.allObjects()
        val directional = frameRenderableLights
            .firstOrNull { it.type == com.crafts3d.ph.scene.LightType.DIRECTIONAL && it.properties.castShadows }
            ?: run {
                directionalShadowViewProjection = null
                return
            }
        val lightTransform = com.crafts3d.ph.scene.LightTransformResolver.resolve(directional, objects)
        val ray = com.crafts3d.ph.scene.LightDirectionMath.directionalRayDirection(lightTransform.rotation)
        val cameraState = camera.snapshot()
        val center = if (fpvId != null) {
            val fpv = scene.getObject(fpvId)
            fpv?.cameraPerspective?.target
                ?: com.crafts3d.ph.scene.Vector3(cameraState.targetX, cameraState.targetY, cameraState.targetZ)
        } else {
            com.crafts3d.ph.scene.Vector3(cameraState.targetX, cameraState.targetY, cameraState.targetZ)
        }
        val extent = sceneExtentFromTarget(center).coerceIn(8f, 80f)
        val lightMatrix = DirectionalShadowMath.viewProjection(
            DirectionalShadowMath.Settings(
                center = center,
                direction = ray,
                halfExtent = extent,
                depthDistance = (extent * 2.5f).coerceAtLeast(20f)
            )
        ) ?: run {
            directionalShadowViewProjection = null
            return
        }

        directionalShadowViewProjection = lightMatrix
        val shadowSignature = listOf(
            frameSceneShadowRevision,
            frameLightShadowRevision,
            target.depthTextureId.toLong(),
            target.resolution.toLong(),
            directional.id.hashCode().toLong(),
            (fpvId?.hashCode() ?: 0).toLong(),
            lightMatrix.contentHashCode().toLong()
        )
        if (frameShadowCacheAllowed && !shadowPerformanceManager.needsRender(ShadowPassKind.DIRECTIONAL, shadowSignature)) return
        // Snapshot every GL state touched by this off-screen pass. The main viewport
        // may be embedded in a non-default framebuffer or use non-default masks.
        val previousFramebuffer = IntArray(1)
        val previousViewport = IntArray(4)
        val previousColorMask = BooleanArray(4)
        val previousDepthMask = BooleanArray(1)
        val previousPolygonOffset = FloatArray(2)
        val cullFaceWasEnabled = GLES30.glIsEnabled(GLES30.GL_CULL_FACE)
        val depthTestWasEnabled = GLES30.glIsEnabled(GLES30.GL_DEPTH_TEST)
        val polygonOffsetWasEnabled = GLES30.glIsEnabled(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, previousFramebuffer, 0)
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, previousViewport, 0)
        GLES30.glGetBooleanv(GLES30.GL_COLOR_WRITEMASK, previousColorMask, 0)
        GLES30.glGetBooleanv(GLES30.GL_DEPTH_WRITEMASK, previousDepthMask, 0)
        GLES30.glGetFloatv(GLES30.GL_POLYGON_OFFSET_FACTOR, previousPolygonOffset, 0)
        GLES30.glGetFloatv(GLES30.GL_POLYGON_OFFSET_UNITS, previousPolygonOffset, 1)
        var depthProgramStarted = false
        var shadowPassSucceeded = false
        try {
            // Keep target binding inside the guarded section so a bind/clear failure
            // cannot bypass the GL-state cleanup below.
            target.bindForDepthPass()
            GLES30.glColorMask(false, false, false, false)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthMask(true)
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(1.5f, 2f)
            depthProgramStarted = depthProgram.begin(lightMatrix)
            if (depthProgramStarted) {
                objects.asSequence().filter { item ->
                    scene.isEffectivelyVisible(item.id) &&
                        item.type != com.crafts3d.ph.scene.SceneObjectType.GROUP &&
                        item.type != com.crafts3d.ph.scene.SceneObjectType.CAMERA &&
                        item.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID &&
                        !(fpvId != null && item.id == fpvId)
                }.forEach { item ->
                    val world = scene.worldMatrix(item.id) ?: return@forEach
                    val mesh = shadowCasterMesh(item)
                    val mode = if (item.meshPositions == null &&
                        item.primitive == PrimitiveMesh.PLANE
                    ) GLES30.GL_TRIANGLE_STRIP else GLES30.GL_TRIANGLES
                    if (item.primitive == PrimitiveMesh.PLANE) GLES30.glDisable(GLES30.GL_CULL_FACE)
                    try {
                        depthProgram.draw(mesh.positions, mesh.vertexCount, world, mode)
                    } finally {
                        // A plane is double-sided; preserve the incoming state for
                        // subsequent casters rather than unconditionally enabling culling.
                        if (cullFaceWasEnabled) GLES30.glEnable(GLES30.GL_CULL_FACE)
                        else GLES30.glDisable(GLES30.GL_CULL_FACE)
                    }
                }
            }
            shadowPassSucceeded = depthProgramStarted
        } finally {
            // A depth-program cleanup failure must never skip restoration of the
            // caller's framebuffer, viewport, masks, and enable states.
            try {
                if (depthProgramStarted) depthProgram.end()
            } finally {
                if (polygonOffsetWasEnabled) GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
                else GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
                GLES30.glPolygonOffset(previousPolygonOffset[0], previousPolygonOffset[1])
                if (cullFaceWasEnabled) GLES30.glEnable(GLES30.GL_CULL_FACE)
                else GLES30.glDisable(GLES30.GL_CULL_FACE)
                if (depthTestWasEnabled) GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                else GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                GLES30.glColorMask(
                    previousColorMask[0], previousColorMask[1],
                    previousColorMask[2], previousColorMask[3]
                )
                GLES30.glDepthMask(previousDepthMask[0])
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previousFramebuffer[0])
                GLES30.glViewport(
                    previousViewport[0], previousViewport[1],
                    previousViewport[2], previousViewport[3]
                )
            }
        }
        if (shadowPassSucceeded && frameShadowCacheAllowed) shadowPerformanceManager.markRendered(ShadowPassKind.DIRECTIONAL, shadowSignature)
    }

    /**
     * Render six radial-depth views around the first enabled Point Light. The
     * point-light position and range are resolved from the same world transform
     * and light snapshot used by the material shader.
     */
    private fun renderPointShadowDepthPass(fpvId: String?) {
        val target = pointShadowTarget?.takeIf { it.isReady } ?: run {
            pointShadowLightPosition = null
            pointShadowFarPlane = 0f
            framePointShadowLightIndex = -1
            return
        }
        val depthProgram = pointShadowDepthProgram?.takeIf { it.isReady } ?: run {
            pointShadowLightPosition = null
            pointShadowFarPlane = 0f
            framePointShadowLightIndex = -1
            return
        }
        val active = frameRenderableLights
        val indexedLight = active.withIndex().firstOrNull {
            it.value.type == com.crafts3d.ph.scene.LightType.POINT && it.value.properties.castShadows
        } ?: run {
            pointShadowLightPosition = null
            pointShadowFarPlane = 0f
            framePointShadowLightIndex = -1
            return
        }
        val light = indexedLight.value
        val lightTransform = com.crafts3d.ph.scene.LightTransformResolver.resolve(light, scene.allObjects())
        val farPlane = light.properties.range.coerceIn(0.1f, 10000f)
        val lightPosition = floatArrayOf(
            lightTransform.position.x, lightTransform.position.y, lightTransform.position.z
        )
        val matrices = PointShadowMath.viewProjections(
            PointShadowMath.Settings(
                position = lightTransform.position,
                nearPlane = minOf(0.05f, farPlane * 0.01f).coerceAtLeast(0.001f),
                farPlane = farPlane
            )
        ) ?: run {
            pointShadowLightPosition = null
            pointShadowFarPlane = 0f
            framePointShadowLightIndex = -1
            return
        }
        pointShadowLightPosition = lightPosition
        pointShadowFarPlane = farPlane
        framePointShadowLightIndex = indexedLight.index
        val shadowSignature = listOf(
            frameSceneShadowRevision,
            frameLightShadowRevision,
            target.depthCubemapId.toLong(),
            target.resolution.toLong(),
            light.id.hashCode().toLong(),
            (fpvId?.hashCode() ?: 0).toLong(),
            lightTransform.position.hashCode().toLong(),
            farPlane.toBits().toLong()
        )
        if (frameShadowCacheAllowed && !shadowPerformanceManager.needsRender(ShadowPassKind.POINT, shadowSignature)) return

        // An empty scene has no shadow casters. Avoid running six cubemap
        // framebuffer passes during the editor's initial empty-viewport state.
        // This keeps the first-frame grid render independent from Point Shadow
        // setup; the pass starts as soon as a visible scene object can cast a shadow.
        val objects = scene.allObjects()
        val shadowCasters = objects.filter { item ->
            scene.isEffectivelyVisible(item.id) &&
                item.type != com.crafts3d.ph.scene.SceneObjectType.GROUP &&
                item.type != com.crafts3d.ph.scene.SceneObjectType.CAMERA &&
                item.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID &&
                !(fpvId != null && item.id == fpvId)
        }
        if (shadowCasters.isEmpty()) {
            pointShadowLightPosition = null
            pointShadowFarPlane = 0f
            framePointShadowLightIndex = -1
            return
        }

        val previousFramebuffer = IntArray(1)
        val previousViewport = IntArray(4)
        val previousColorMask = BooleanArray(4)
        val previousDepthMask = BooleanArray(1)
        val previousPolygonOffset = FloatArray(2)
        val cullFaceWasEnabled = GLES30.glIsEnabled(GLES30.GL_CULL_FACE)
        val depthTestWasEnabled = GLES30.glIsEnabled(GLES30.GL_DEPTH_TEST)
        val polygonOffsetWasEnabled = GLES30.glIsEnabled(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, previousFramebuffer, 0)
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, previousViewport, 0)
        GLES30.glGetBooleanv(GLES30.GL_COLOR_WRITEMASK, previousColorMask, 0)
        GLES30.glGetBooleanv(GLES30.GL_DEPTH_WRITEMASK, previousDepthMask, 0)
        GLES30.glGetFloatv(GLES30.GL_POLYGON_OFFSET_FACTOR, previousPolygonOffset, 0)
        GLES30.glGetFloatv(GLES30.GL_POLYGON_OFFSET_UNITS, previousPolygonOffset, 1)
        var shadowPassSucceeded = true
        try {
            for (face in 0 until PointShadowTarget.FACE_COUNT) {
                var depthProgramStarted = false
                try {
                    target.bindFaceForDepthPass(face)
                    GLES30.glColorMask(false, false, false, false)
                    GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                    GLES30.glDepthMask(true)
                    GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
                    GLES30.glPolygonOffset(1.5f, 2f)
                    depthProgramStarted = depthProgram.begin(
                        matrices[face], lightPosition, farPlane
                    )
                    if (!depthProgramStarted) shadowPassSucceeded = false
                    if (depthProgramStarted) {
                        shadowCasters.forEach { item ->
                            val world = scene.worldMatrix(item.id) ?: return@forEach
                            val mesh = shadowCasterMesh(item)
                            val mode = if (item.meshPositions == null &&
                                item.primitive == PrimitiveMesh.PLANE
                            ) GLES30.GL_TRIANGLE_STRIP else GLES30.GL_TRIANGLES
                            if (item.primitive == PrimitiveMesh.PLANE) GLES30.glDisable(GLES30.GL_CULL_FACE)
                            try {
                                depthProgram.draw(mesh.positions, mesh.vertexCount, world, mode)
                            } finally {
                                if (cullFaceWasEnabled) GLES30.glEnable(GLES30.GL_CULL_FACE)
                                else GLES30.glDisable(GLES30.GL_CULL_FACE)
                            }
                        }
                    }
                } finally {
                    if (depthProgramStarted) depthProgram.end()
                }
            }
        } finally {
            if (polygonOffsetWasEnabled) GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            else GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(previousPolygonOffset[0], previousPolygonOffset[1])
            if (cullFaceWasEnabled) GLES30.glEnable(GLES30.GL_CULL_FACE)
            else GLES30.glDisable(GLES30.GL_CULL_FACE)
            if (depthTestWasEnabled) GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            else GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glColorMask(
                previousColorMask[0], previousColorMask[1],
                previousColorMask[2], previousColorMask[3]
            )
            GLES30.glDepthMask(previousDepthMask[0])
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previousFramebuffer[0])
            GLES30.glViewport(
                previousViewport[0], previousViewport[1],
                previousViewport[2], previousViewport[3]
            )
        }
        if (shadowPassSucceeded && frameShadowCacheAllowed) shadowPerformanceManager.markRendered(ShadowPassKind.POINT, shadowSignature)
    }


    /**
     * Render the first active Spot Light into its own perspective depth map.
     * The map follows the resolved world transform, outer cone and light range.
     * Directional and Point shadow passes/resources are deliberately untouched.
     */
    private fun renderSpotShadowDepthPass(fpvId: String?) {
        val target = spotShadowTarget?.takeIf { it.isReady } ?: run {
            spotShadowViewProjection = null
            frameSpotShadowLightIndex = -1
            return
        }
        val depthProgram = spotShadowDepthProgram?.takeIf { it.isReady } ?: run {
            spotShadowViewProjection = null
            frameSpotShadowLightIndex = -1
            return
        }
        val active = frameRenderableLights
        val indexed = active.withIndex().firstOrNull {
            it.value.type == com.crafts3d.ph.scene.LightType.SPOT && it.value.properties.castShadows
        } ?: run {
            spotShadowViewProjection = null
            frameSpotShadowLightIndex = -1
            return
        }
        val light = indexed.value
        val transform = com.crafts3d.ph.scene.LightTransformResolver.resolve(light, scene.allObjects())
        val forward = com.crafts3d.ph.scene.LightDirectionMath.spotForwardDirection(transform.rotation)
        val range = light.properties.range.coerceIn(0.1f, 10000f)
        val matrix = SpotShadowMath.viewProjection(
            SpotShadowMath.Settings(
                position = transform.position,
                direction = forward,
                outerConeDegrees = light.properties.outerConeDegrees,
                nearPlane = minOf(0.05f, range * 0.01f).coerceAtLeast(0.001f),
                farPlane = range
            )
        ) ?: run {
            spotShadowViewProjection = null
            frameSpotShadowLightIndex = -1
            return
        }
        spotShadowViewProjection = matrix
        frameSpotShadowLightIndex = indexed.index
        val shadowSignature = listOf(
            frameSceneShadowRevision,
            frameLightShadowRevision,
            target.depthTextureId.toLong(),
            target.resolution.toLong(),
            light.id.hashCode().toLong(),
            (fpvId?.hashCode() ?: 0).toLong(),
            matrix.contentHashCode().toLong()
        )
        if (frameShadowCacheAllowed && !shadowPerformanceManager.needsRender(ShadowPassKind.SPOT, shadowSignature)) return
        val objects = scene.allObjects()
        val casters = objects.filter { item ->
            scene.isEffectivelyVisible(item.id) &&
                item.type != com.crafts3d.ph.scene.SceneObjectType.GROUP &&
                item.type != com.crafts3d.ph.scene.SceneObjectType.CAMERA &&
                item.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID &&
                !(fpvId != null && item.id == fpvId)
        }
        if (casters.isEmpty()) {
            spotShadowViewProjection = null
            frameSpotShadowLightIndex = -1
            return
        }

        val previousFramebuffer = IntArray(1)
        val previousViewport = IntArray(4)
        val previousColorMask = BooleanArray(4)
        val previousDepthMask = BooleanArray(1)
        val previousPolygonOffset = FloatArray(2)
        val cullFaceWasEnabled = GLES30.glIsEnabled(GLES30.GL_CULL_FACE)
        val depthTestWasEnabled = GLES30.glIsEnabled(GLES30.GL_DEPTH_TEST)
        val polygonOffsetWasEnabled = GLES30.glIsEnabled(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glGetIntegerv(GLES30.GL_FRAMEBUFFER_BINDING, previousFramebuffer, 0)
        GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, previousViewport, 0)
        GLES30.glGetBooleanv(GLES30.GL_COLOR_WRITEMASK, previousColorMask, 0)
        GLES30.glGetBooleanv(GLES30.GL_DEPTH_WRITEMASK, previousDepthMask, 0)
        GLES30.glGetFloatv(GLES30.GL_POLYGON_OFFSET_FACTOR, previousPolygonOffset, 0)
        GLES30.glGetFloatv(GLES30.GL_POLYGON_OFFSET_UNITS, previousPolygonOffset, 1)
        var started = false
        var shadowPassSucceeded = false
        try {
            target.bindForDepthPass()
            GLES30.glColorMask(false, false, false, false)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthMask(true)
            GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glPolygonOffset(1.5f, 2f)
            started = depthProgram.begin(matrix)
            if (started) {
                casters.forEach { item ->
                    val world = scene.worldMatrix(item.id) ?: return@forEach
                    val mesh = shadowCasterMesh(item)
                    val mode = if (item.meshPositions == null &&
                        item.primitive == PrimitiveMesh.PLANE
                    ) GLES30.GL_TRIANGLE_STRIP else GLES30.GL_TRIANGLES
                    if (item.primitive == PrimitiveMesh.PLANE) GLES30.glDisable(GLES30.GL_CULL_FACE)
                    try {
                        depthProgram.draw(mesh.positions, mesh.vertexCount, world, mode)
                    } finally {
                        if (cullFaceWasEnabled) GLES30.glEnable(GLES30.GL_CULL_FACE)
                        else GLES30.glDisable(GLES30.GL_CULL_FACE)
                    }
                }
                shadowPassSucceeded = true
            }
            spotShadowViewProjection = matrix
            frameSpotShadowLightIndex = indexed.index
        } catch (_: RuntimeException) {
            spotShadowViewProjection = null
            frameSpotShadowLightIndex = -1
        } finally {
            try {
                if (started) depthProgram.end()
            } finally {
                if (polygonOffsetWasEnabled) GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
                else GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
                GLES30.glPolygonOffset(previousPolygonOffset[0], previousPolygonOffset[1])
                if (cullFaceWasEnabled) GLES30.glEnable(GLES30.GL_CULL_FACE)
                else GLES30.glDisable(GLES30.GL_CULL_FACE)
                if (depthTestWasEnabled) GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                else GLES30.glDisable(GLES30.GL_DEPTH_TEST)
                GLES30.glColorMask(previousColorMask[0], previousColorMask[1], previousColorMask[2], previousColorMask[3])
                GLES30.glDepthMask(previousDepthMask[0])
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, previousFramebuffer[0])
                GLES30.glViewport(previousViewport[0], previousViewport[1], previousViewport[2], previousViewport[3])
            }
        }
        if (shadowPassSucceeded && frameShadowCacheAllowed) shadowPerformanceManager.markRendered(ShadowPassKind.SPOT, shadowSignature)
    }

    /** Uses the exact same geometry sources and caches as the visible scene-object pass. */
    private fun shadowCasterMesh(item: SceneObject): MeshData {
        val skinnedPositions = importedSkinnedTrianglePositions(item)
        val sourceNormals = importedSkinnedTriangleNormals(item) ?: item.meshNormals
        return if (item.smoothSurface && item.meshTopology != null) {
            val topology = item.meshTopology
            val cached = smoothMeshes[item.id]
            if (cached != null && cached.first == topology) cached.second
            else PrimitiveMeshFactory.createFromTopology(topology).also {
                smoothMeshes[item.id] = topology to it
            }
        } else {
            (skinnedPositions ?: item.meshPositions)?.let { positions ->
                val cacheKey = MeshSourceKey(positions, sourceNormals)
                val cached = editedMeshes[item.id]
                if (cached != null && cached.first == cacheKey) cached.second
                else (if (item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) {
                    PrimitiveMeshFactory.createFromSmoothPositions(positions)
                } else {
                    PrimitiveMeshFactory.createFromPositions(item.primitive, positions, sourceNormals)
                }).also {
                    editedMeshes[item.id] = cacheKey to it
                }
            } ?: primitiveMeshes[item.primitive] ?: primitiveMeshes[PrimitiveMesh.CUBE]!!
        }
    }

    /**
     * Upload a bounded immutable light snapshot once per frame. The selected
     * enabled light is prioritized, then remaining enabled lights, within mobile GLES limits.
     */
    private fun applySceneLights() {
        val active = frameRenderableLights
        frameShadowLightIndex = active.indexOfFirst { it.type == com.crafts3d.ph.scene.LightType.DIRECTIONAL && it.properties.castShadows }
        framePointShadowLightIndex = active.indexOfFirst { it.type == com.crafts3d.ph.scene.LightType.POINT && it.properties.castShadows }
        frameSpotShadowLightIndex = active.indexOfFirst { it.type == com.crafts3d.ph.scene.LightType.SPOT && it.properties.castShadows }
        val colors = FloatArray(MAX_RENDER_LIGHTS * 4)
        val positions = FloatArray(MAX_RENDER_LIGHTS * 4)
        val directions = FloatArray(MAX_RENDER_LIGHTS * 4)
        val cones = FloatArray(MAX_RENDER_LIGHTS * 2)
        active.forEachIndexed { index, light ->
            val offset4 = index * 4
            val color = light.properties.color
            colors[offset4] = android.graphics.Color.red(color) / 255f
            colors[offset4 + 1] = android.graphics.Color.green(color) / 255f
            colors[offset4 + 2] = android.graphics.Color.blue(color) / 255f
            colors[offset4 + 3] = light.properties.intensity.coerceIn(0f, 100f)
            val worldTransform = com.crafts3d.ph.scene.LightTransformResolver.resolve(light, scene.allObjects())
            positions[offset4] = worldTransform.position.x
            positions[offset4 + 1] = worldTransform.position.y
            positions[offset4 + 2] = worldTransform.position.z
            positions[offset4 + 3] = light.properties.range
            // Direction must use the resolved world rotation so parented lights
            // follow every ancestor's rotation in the rendered frame.
            val direction = when (light.type) {
                com.crafts3d.ph.scene.LightType.DIRECTIONAL -> {
                    val ray = com.crafts3d.ph.scene.LightDirectionMath.directionalRayDirection(worldTransform.rotation)
                    floatArrayOf(ray.x, ray.y, ray.z)
                }
                com.crafts3d.ph.scene.LightType.SPOT -> {
                    val forward = com.crafts3d.ph.scene.LightDirectionMath.spotForwardDirection(worldTransform.rotation)
                    floatArrayOf(forward.x, forward.y, forward.z)
                }
                com.crafts3d.ph.scene.LightType.POINT -> floatArrayOf(0f, -1f, 0f)
            }
            val length = sqrt(direction.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(0.0001f)
            directions[offset4] = direction[0] / length
            directions[offset4 + 1] = direction[1] / length
            directions[offset4 + 2] = direction[2] / length
            directions[offset4 + 3] = when (light.type) {
                com.crafts3d.ph.scene.LightType.DIRECTIONAL -> 0f
                com.crafts3d.ph.scene.LightType.POINT -> 1f
                com.crafts3d.ph.scene.LightType.SPOT -> 2f
            }
            cones[index * 2] = cos(Math.toRadians(light.properties.innerConeDegrees.toDouble())).toFloat()
            cones[index * 2 + 1] = cos(Math.toRadians(light.properties.outerConeDegrees.toDouble())).toFloat()
        }
        GLES30.glUniform1i(lightCountLocation, active.size)
        GLES30.glUniform4fv(lightColorIntensityLocation, MAX_RENDER_LIGHTS, colors, 0)
        GLES30.glUniform4fv(lightPositionRangeLocation, MAX_RENDER_LIGHTS, positions, 0)
        GLES30.glUniform4fv(lightDirectionTypeLocation, MAX_RENDER_LIGHTS, directions, 0)
        GLES30.glUniform2fv(lightConeLocation, MAX_RENDER_LIGHTS, cones, 0)
    }

    /**
     * Draw editor-only light markers in world space. These are deliberately separate
     * from scene meshes: lights remain lightweight scene data and never cast a
     * selectable mesh shadow or alter the renderer's bounded shader-light snapshot.
     */
    private fun buildLightMarkerColors() {
        val palettes = mapOf(
            com.crafts3d.ph.scene.LightType.DIRECTIONAL to floatArrayOf(1.0f, 0.76f, 0.24f),
            com.crafts3d.ph.scene.LightType.POINT to floatArrayOf(0.20f, 0.78f, 1.0f),
            com.crafts3d.ph.scene.LightType.SPOT to floatArrayOf(0.78f, 0.48f, 1.0f)
        )

        fun addSphere(
            positions: ArrayList<Float>,
            colors: ArrayList<Float>,
            center: FloatArray,
            radius: Float,
            rgb: FloatArray,
            latitudes: Int = 8,
            longitudes: Int = 12
        ) {
            fun vertex(lat: Int, lon: Int): FloatArray {
                val theta = Math.PI * lat / latitudes
                val phi = 2.0 * Math.PI * lon / longitudes
                return floatArrayOf(
                    center[0] + (kotlin.math.sin(theta) * kotlin.math.cos(phi) * radius).toFloat(),
                    center[1] + (kotlin.math.cos(theta) * radius).toFloat(),
                    center[2] + (kotlin.math.sin(theta) * kotlin.math.sin(phi) * radius).toFloat()
                )
            }
            for (lat in 0 until latitudes) for (lon in 0 until longitudes) {
                val a = vertex(lat, lon)
                val b = vertex(lat + 1, lon)
                val d = vertex(lat, (lon + 1) % longitudes)
                val e = vertex(lat + 1, (lon + 1) % longitudes)
                addTriangle(positions, colors, a[0],a[1],a[2], b[0],b[1],b[2], d[0],d[1],d[2], rgb[0],rgb[1],rgb[2])
                addTriangle(positions, colors, d[0],d[1],d[2], b[0],b[1],b[2], e[0],e[1],e[2], rgb[0],rgb[1],rgb[2])
            }
        }

        fun addCylinder(
            positions: ArrayList<Float>,
            colors: ArrayList<Float>,
            start: FloatArray,
            end: FloatArray,
            radius: Float,
            rgb: FloatArray,
            segments: Int = 10
        ) {
            val dx = end[0] - start[0]
            val dy = end[1] - start[1]
            val dz = end[2] - start[2]
            val length = kotlin.math.sqrt(dx*dx + dy*dy + dz*dz).coerceAtLeast(0.0001f)
            val axis = floatArrayOf(dx/length, dy/length, dz/length)
            val helper = if (kotlin.math.abs(axis[2]) < 0.9f) floatArrayOf(0f,0f,1f) else floatArrayOf(0f,1f,0f)
            val ux = axis[1]*helper[2] - axis[2]*helper[1]
            val uy = axis[2]*helper[0] - axis[0]*helper[2]
            val uz = axis[0]*helper[1] - axis[1]*helper[0]
            val ul = kotlin.math.sqrt(ux*ux + uy*uy + uz*uz).coerceAtLeast(0.0001f)
            val u = floatArrayOf(ux/ul, uy/ul, uz/ul)
            val v = floatArrayOf(
                axis[1]*u[2] - axis[2]*u[1],
                axis[2]*u[0] - axis[0]*u[2],
                axis[0]*u[1] - axis[1]*u[0]
            )
            for (i in 0 until segments) {
                val a = 2.0 * Math.PI * i / segments
                val b = 2.0 * Math.PI * (i + 1) / segments
                val ca = floatArrayOf((kotlin.math.cos(a)*radius).toFloat(), (kotlin.math.sin(a)*radius).toFloat())
                val cb = floatArrayOf((kotlin.math.cos(b)*radius).toFloat(), (kotlin.math.sin(b)*radius).toFloat())
                fun point(origin: FloatArray, c: FloatArray) = floatArrayOf(
                    origin[0] + u[0]*c[0] + v[0]*c[1],
                    origin[1] + u[1]*c[0] + v[1]*c[1],
                    origin[2] + u[2]*c[0] + v[2]*c[1]
                )
                val a0 = point(start, ca); val b0 = point(start, cb)
                val a1 = point(end, ca); val b1 = point(end, cb)
                addTriangle(positions, colors, a0[0],a0[1],a0[2], a1[0],a1[1],a1[2], b0[0],b0[1],b0[2], rgb[0],rgb[1],rgb[2])
                addTriangle(positions, colors, b0[0],b0[1],b0[2], a1[0],a1[1],a1[2], b1[0],b1[1],b1[2], rgb[0],rgb[1],rgb[2])
            }
        }

        palettes.forEach { (type, rgb) ->
            val positions = ArrayList<Float>()
            val colors = ArrayList<Float>()
            when (type) {
                com.crafts3d.ph.scene.LightType.POINT -> {
                    addSphere(positions, colors, floatArrayOf(0f,0f,0f), 0.62f, rgb)
                }
                com.crafts3d.ph.scene.LightType.SPOT -> {
                    // A real 3D spotlight: rounded lamp housing, circular lens rim,
                    // and a circular beam volume. It is not a flat icon or pyramid.
                    addSphere(positions, colors, floatArrayOf(0f,0f,0.28f), 0.24f, rgb)
                    addCylinder(positions, colors, floatArrayOf(0f,0f,0.02f), floatArrayOf(0f,0f,0.38f), 0.23f, rgb, 16)
                    val rimColor = floatArrayOf(rgb[0]*0.72f, rgb[1]*0.72f, rgb[2]*0.72f)
                    val rimSegments = 20
                    for (i in 0 until rimSegments) {
                        val a = 2.0 * Math.PI * i / rimSegments
                        val b = 2.0 * Math.PI * (i+1) / rimSegments
                        val p0 = floatArrayOf((kotlin.math.cos(a)*0.29).toFloat(), (kotlin.math.sin(a)*0.29).toFloat(), 0.015f)
                        val p1 = floatArrayOf((kotlin.math.cos(b)*0.29).toFloat(), (kotlin.math.sin(b)*0.29).toFloat(), 0.015f)
                        val q0 = floatArrayOf((kotlin.math.cos(a)*0.68).toFloat(), (kotlin.math.sin(a)*0.68).toFloat(), -1.12f)
                        val q1 = floatArrayOf((kotlin.math.cos(b)*0.68).toFloat(), (kotlin.math.sin(b)*0.68).toFloat(), -1.12f)
                        addTriangle(positions, colors, p0[0],p0[1],p0[2], q0[0],q0[1],q0[2], p1[0],p1[1],p1[2], rgb[0]*0.55f,rgb[1]*0.55f,rgb[2]*0.55f)
                        addTriangle(positions, colors, p1[0],p1[1],p1[2], q0[0],q0[1],q0[2], q1[0],q1[1],q1[2], rgb[0]*0.55f,rgb[1]*0.55f,rgb[2]*0.55f)
                        addTriangle(positions, colors, p0[0],p0[1],p0[2], p1[0],p1[1],p1[2], q0[0],q0[1],q0[2], rimColor[0],rimColor[1],rimColor[2])
                    }
                }
                com.crafts3d.ph.scene.LightType.DIRECTIONAL -> {
                    // A spherical sun hub with rays distributed in 3D, so the marker
                    // keeps its volume when viewed from the side or above.
                    addSphere(positions, colors, floatArrayOf(0f,0f,0f), 0.34f, rgb)
                    val rayCount = 14
                    val goldenAngle = Math.PI * (3.0 - kotlin.math.sqrt(5.0))
                    for (i in 0 until rayCount) {
                        val z = 1.0 - 2.0 * (i + 0.5) / rayCount
                        val radial = kotlin.math.sqrt(1.0 - z*z)
                        val angle = i * goldenAngle
                        val direction = floatArrayOf(
                            (kotlin.math.cos(angle)*radial).toFloat(),
                            (kotlin.math.sin(angle)*radial).toFloat(),
                            z.toFloat()
                        )
                        val inner = floatArrayOf(direction[0]*0.43f, direction[1]*0.43f, direction[2]*0.43f)
                        val outer = floatArrayOf(direction[0]*0.88f, direction[1]*0.88f, direction[2]*0.88f)
                        addCylinder(positions, colors, inner, outer, 0.055f, rgb, 7)
                    }
                }
            }
            lightMarkerPositions[type] = floatBuffer(positions.toFloatArray())
            lightMarkerColors[type] = floatBuffer(colors.toFloatArray())
        }
    }

    /** Publish an immutable rig snapshot for rendering on the GL thread. */
    fun setManualRigOverlay(rig: ManualRig?, selectedJointId: String? = null) {
        manualRigOverlay = rig
        selectedRigJointId = selectedJointId
    }

    /**
     * Drop decoded rig data and pose arrays for assets no longer present in the scene.
     * This runs on the GL thread after the frame's active metadata snapshot is built.
     */
    private fun pruneInactiveImportedRigCaches(activeAssetIds: Set<String>) {
        importedRigStructures.keys.removeAll { it !in activeAssetIds }
        importedSkinningData.keys.removeAll { key -> key.substringBefore(':') !in activeAssetIds }
        importedSkinnedPositions.keys.removeAll { key -> key.substringBefore(':') !in activeAssetIds }
        importedSkinnedNormals.keys.removeAll { key -> key.substringBefore(':') !in activeAssetIds }
        importedSkinningFailures.removeAll { key -> key.substringBefore(':') !in activeAssetIds }
    }

    /** Publish an animated glTF node hierarchy for the imported skinning evaluator. */
    fun setImportedGltfStructureOverride(assetId: String, structure: ImportedGltfRigStructure?) {
        if (assetId.isBlank()) return
        importedRigStructureOverrides = importedRigStructureOverrides.toMutableMap().apply {
            if (structure == null) remove(assetId) else put(assetId, structure)
        }
    }

    /**
     * Resolve a rigged imported primitive into the expanded triangle-list positions
     * expected by PrimitiveMeshFactory. Original bind-pose data remains untouched;
     * a failed or unsupported skin safely falls back to the imported static mesh.
     */
    private fun importedSkinnedTrianglePositions(item: SceneObject): List<Float>? {
        val rig = manualRigOverlay ?: return null
        val assetId = item.importedRigAssetId?.takeIf { it.isNotBlank() } ?: return null
        val meshIndex = item.importedGltfMeshIndex ?: return null
        val primitiveIndex = item.importedGltfPrimitiveIndex ?: return null
        val nodeIndex = item.importedGltfNodeIndices.singleOrNull() ?: return null
        val metadata = frameImportedRigMetadata[assetId] ?: return null
        val structure = importedRigStructureOverrides[assetId] ?: try {
            importedRigStructures.getOrPut(assetId) { ImportedGltfRigDecoder.decode(metadata) }
        } catch (failure: Exception) {
            val key = "$assetId:structure"
            if (importedSkinningFailures.add(key)) Log.w("Crafts3D-Skin", "Unable to decode imported rig structure", failure)
            return null
        }
        val node = structure.node(nodeIndex) ?: return null
        if (node.meshIndex != meshIndex) return null
        val skinIndex = node.skinIndex ?: return null
        if (!rig.isValid()) return null
        val skin = structure.skins.getOrNull(skinIndex) ?: return null
        if (skin.jointNodeIndices.any { jointNode ->
                rig.joints.none { it.id == ImportedGltfSkinningPoseEvaluator.stableJointId(assetId, skinIndex, jointNode) }
            }) return null

        val decodeKey = "$assetId:$meshIndex:$primitiveIndex:$skinIndex"
        val skinning = try {
            importedSkinningData.getOrPut(decodeKey) {
                ImportedGltfSkinningDecoder.decode(metadata, meshIndex, primitiveIndex, skinIndex)
            }
        } catch (failure: Exception) {
            if (importedSkinningFailures.add(decodeKey)) Log.w("Crafts3D-Skin", "Unable to decode imported skin attributes", failure)
            return null
        }
        val poseKey = "$decodeKey:$nodeIndex"
        val rigRevision = 31 * rig.hashCode() + structure.hashCode()
        val cached = importedSkinnedPositions[poseKey]
        val deformed = if (cached != null && cached.first == rigRevision) {
            cached.second
        } else {
            try {
                val scenePositions = ImportedGltfSkinningPoseEvaluator.deformToScenePositions(
                    skinning, structure, skinIndex, nodeIndex, rig, assetId
                )
                val expanded = FloatArray(skinning.triangleIndices.size * 3)
                skinning.triangleIndices.forEachIndexed { outputVertex, sourceVertex ->
                    val sourceOffset = sourceVertex * 3
                    val outputOffset = outputVertex * 3
                    expanded[outputOffset] = scenePositions[sourceOffset]
                    expanded[outputOffset + 1] = scenePositions[sourceOffset + 1]
                    expanded[outputOffset + 2] = scenePositions[sourceOffset + 2]
                }
                val expandedList = expanded.asList()
                importedSkinnedPositions[poseKey] = rigRevision to expandedList
                // Keep the GL-thread cache bounded when many imported assets are opened.
                if (importedSkinnedPositions.size > 48) {
                    val oldest = importedSkinnedPositions.keys.firstOrNull { it != poseKey }
                    if (oldest != null) importedSkinnedPositions.remove(oldest)
                }
                expandedList
            } catch (failure: Exception) {
                val failureKey = "$poseKey:$rigRevision"
                if (importedSkinningFailures.add(failureKey)) Log.w("Crafts3D-Skin", "Unable to evaluate imported skin pose", failure)
                return null
            }
        }
        return deformed
    }

    /** Deform imported source normals with the same active skin palette as vertex positions. */
    private fun importedSkinnedTriangleNormals(item: SceneObject): List<Float>? {
        val rig = manualRigOverlay ?: return null
        val assetId = item.importedRigAssetId?.takeIf { it.isNotBlank() } ?: return null
        val meshIndex = item.importedGltfMeshIndex ?: return null
        val primitiveIndex = item.importedGltfPrimitiveIndex ?: return null
        val nodeIndex = item.importedGltfNodeIndices.singleOrNull() ?: return null
        val metadata = frameImportedRigMetadata[assetId] ?: return null
        val structure = importedRigStructureOverrides[assetId] ?: try {
            importedRigStructures.getOrPut(assetId) { ImportedGltfRigDecoder.decode(metadata) }
        } catch (failure: Exception) {
            return null
        }
        val node = structure.node(nodeIndex) ?: return null
        if (node.meshIndex != meshIndex) return null
        val skinIndex = node.skinIndex ?: return null
        if (!rig.isValid()) return null
        val skin = structure.skins.getOrNull(skinIndex) ?: return null
        if (skin.jointNodeIndices.any { jointNode ->
                rig.joints.none { it.id == ImportedGltfSkinningPoseEvaluator.stableJointId(assetId, skinIndex, jointNode) }
            }) return null
        val decodeKey = "$assetId:$meshIndex:$primitiveIndex:$skinIndex"
        val skinning = try {
            importedSkinningData.getOrPut(decodeKey) {
                ImportedGltfSkinningDecoder.decode(metadata, meshIndex, primitiveIndex, skinIndex)
            }
        } catch (failure: Exception) {
            return null
        }
        if (skinning.normals == null) return null
        val poseKey = "$decodeKey:$nodeIndex"
        val rigRevision = 31 * rig.hashCode() + structure.hashCode()
        val cached = importedSkinnedNormals[poseKey]
        val deformed = if (cached != null && cached.first == rigRevision) cached.second else try {
            val sceneNormals = ImportedGltfSkinningPoseEvaluator.deformToSceneNormals(
                skinning, structure, skinIndex, nodeIndex, rig, assetId
            ) ?: return null
            val expanded = FloatArray(skinning.triangleIndices.size * 3)
            skinning.triangleIndices.forEachIndexed { outputVertex, sourceVertex ->
                val sourceOffset = sourceVertex * 3
                val outputOffset = outputVertex * 3
                expanded[outputOffset] = sceneNormals[sourceOffset]
                expanded[outputOffset + 1] = sceneNormals[sourceOffset + 1]
                expanded[outputOffset + 2] = sceneNormals[sourceOffset + 2]
            }
            val expandedList = expanded.asList()
            importedSkinnedNormals[poseKey] = rigRevision to expandedList
            if (importedSkinnedNormals.size > 48) {
                importedSkinnedNormals.keys.firstOrNull { it != poseKey }?.let(importedSkinnedNormals::remove)
            }
            expandedList
        } catch (failure: Exception) {
            return null
        }
        return deformed
    }

    /** Hit-test the active Move gizmo at the currently selected rig joint. */
    fun pickManualRigJointGizmoAxis(screenX: Float, screenY: Float): AxisHit? {
        val rig = manualRigOverlay ?: return null
        val selectedJoint = rig.joints.firstOrNull { it.id == selectedRigJointId }
        val selectedHandle = rig.boneHandles.firstOrNull { it.id == selectedRigJointId }
        val selectedPosition = selectedHandle?.position ?: selectedJoint?.position ?: return null
        // A Bone Handle inherits the orientation of its source joint. A selected
        // Bone uses its own world-space editable rotation for local-axis picking.
        val gizmoRotation = selectedJoint?.rotation
            ?: selectedHandle?.sourceJointId?.let { sourceId ->
                rig.joints.firstOrNull { it.id == sourceId }?.rotation
            }
            ?: com.crafts3d.ph.scene.Vector3()
        // Scale is not a valid operation for Bones or Bone Handles.
        val mode = if (transformMode == TransformMode.SELECT || transformMode == TransformMode.SCALE)
            TransformMode.MOVE else transformMode
        val rotate = mode == TransformMode.ROTATE
        val scale = false
        return pickGizmoAxisAtPosition(
            screenX, screenY, selectedPosition,
            rotationMode = rotate,
            scaleMode = scale,
            objectRotation = gizmoRotation,
            globalAxis = globalAxis,
            gizmoScaleOverride = (camera.snapshot().distance * 0.055f).coerceIn(0.55f, 2.2f),
            includeOtherHandles = rotate
        )
    }

    /**
     * Returns the closest visible Manual Rig control under a viewport touch.
     * The hit radius is supplied in physical pixels by the Android editor so
     * the target remains consistent with the device density.
     */
    fun pickManualRigControlAtScreen(
        screenX: Float,
        screenY: Float,
        hitRadiusPx: Float,
        boneHandleHitRadiusPx: Float = hitRadiusPx
    ): String? {
        val rig = manualRigOverlay ?: return null
        if (!rig.isValid() || !screenX.isFinite() || !screenY.isFinite() ||
            !hitRadiusPx.isFinite() || hitRadiusPx <= 0f ||
            !boneHandleHitRadiusPx.isFinite() || boneHandleHitRadiusPx <= 0f
        ) return null

        var bestId: String? = null
        var bestDistance = Float.POSITIVE_INFINITY

        fun consider(id: String, position: com.crafts3d.ph.scene.Vector3, radius: Float) {
            val projected = projectPathPoint(position) ?: return
            val distance = kotlin.math.hypot(projected[0] - screenX, projected[1] - screenY)
            if (distance <= radius && distance < bestDistance) {
                bestDistance = distance
                bestId = id
            }
        }

        // Test independent Bone Handle controllers first. When a controller overlaps
        // its source joint on screen (especially at zoomed-out distances), the visible
        // controller must win so dragging never selects the underlying bone by accident.
        rig.boneHandles.forEach { consider(it.id, it.position, boneHandleHitRadiusPx) }
        if (bestId != null) return bestId

        // Pole Targets get a slightly larger touch target and win overlap against
        // the endpoint IK handle, matching their smaller visible marker.
        rig.poleTargets.forEach { consider(it.id, it.position, hitRadiusPx * 1.35f) }
        if (bestId != null) return bestId

        // IK handles remain independent controls ahead of joint spheres.
        rig.ikHandles.forEach { consider(it.id, it.position, hitRadiusPx) }
        if (bestId != null) return bestId

        val jointRadius = hitRadiusPx * (ManualRigVisuals.JOINT_HIT_DIAMETER_DP /
            ManualRigVisuals.IK_HANDLE_HIT_SIZE_DP)
        rig.joints.forEach { consider(it.id, it.position, jointRadius) }
        return bestId
    }

    /** Draws the standard XYZ Move gizmo at the selected non-root bone. */
    private fun drawSelectedRigJointGizmo() {
        val rig = manualRigOverlay ?: return
        val joint = rig.joints.firstOrNull { it.id == selectedRigJointId }
        val handle = rig.boneHandles.firstOrNull { it.id == selectedRigJointId }
        val position = handle?.position ?: joint?.position ?: return
        // Bone and Bone Handle controls intentionally support Move and Rotate only.
        // A globally active Scale tool falls back to Move while a rig control is selected.
        val displayMode = if (transformMode == TransformMode.SELECT || transformMode == TransformMode.SCALE)
            TransformMode.MOVE else transformMode
        if (displayMode != TransformMode.MOVE && displayMode != TransformMode.ROTATE) return
        val scale = (camera.snapshot().distance * 0.055f).coerceIn(0.55f, 2.2f)
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, position.x, position.y, position.z)
        // Match the hit-tested local axes: a Bone Handle follows its source Bone.
        val gizmoRotation = joint?.rotation
            ?: handle?.sourceJointId?.let { sourceId ->
                rig.joints.firstOrNull { it.id == sourceId }?.rotation
            }
        if (!globalAxis && gizmoRotation != null) {
            Matrix.rotateM(model, 0, gizmoRotation.x, 1f, 0f, 0f)
            Matrix.rotateM(model, 0, gizmoRotation.y, 0f, 1f, 0f)
            Matrix.rotateM(model, 0, gizmoRotation.z, 0f, 0f, 1f)
        }
        Matrix.scaleM(model, 0, scale, scale, scale)
        setMvp(model)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        when (displayMode) {
            TransformMode.ROTATE -> drawGeometry(rotatePositions, rotateColors, rotatePositions.limit() / 3, GLES30.GL_TRIANGLES)
            TransformMode.SCALE -> drawGeometry(scalePositions, scaleColors, scalePositions.limit() / 3, GLES30.GL_TRIANGLES)
            else -> drawGeometry(gizmoPositions, gizmoColors, gizmoPositions.limit() / 3, GLES30.GL_TRIANGLES)
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    /**
     * Draws the rig as an editor overlay without registering synthetic SceneObjects.
     * Joint radius is derived from camera distance/FOV so the visible sphere stays
     * approximately constant in screen space while zooming.
     */
    private fun drawManualRigOverlay() {
        val rig = manualRigOverlay ?: return
        if (!rig.isValid()) return
        val cameraState = camera.snapshot()
        val fovRadians = Math.toRadians(cameraState.fieldOfView.toDouble() / 2.0)
        val radius = (
            cameraState.distance * kotlin.math.tan(fovRadians) * ManualRigVisuals.JOINT_DIAMETER_PX /
                frameHeight.coerceAtLeast(1)
            ).toFloat().coerceAtLeast(0.0001f)
        val cameraYaw = Math.toRadians(cameraState.yaw.toDouble()).toFloat()
        val cameraPitch = Math.toRadians(cameraState.pitch.toDouble()).toFloat()
        val cameraRight = com.crafts3d.ph.scene.Vector3(
            kotlin.math.cos(cameraYaw), 0f, -kotlin.math.sin(cameraYaw)
        )
        val cameraUp = com.crafts3d.ph.scene.Vector3(
            -kotlin.math.sin(cameraPitch) * kotlin.math.sin(cameraYaw),
            kotlin.math.cos(cameraPitch),
            -kotlin.math.sin(cameraPitch) * kotlin.math.cos(cameraYaw)
        )
        val boneHandleHalfWidth = (
            cameraState.distance * kotlin.math.tan(fovRadians) * boneHandleControllerSizePx /
                frameHeight.coerceAtLeast(1) * 0.5f
            ).toFloat().coerceAtLeast(0.0001f)
        val geometry = ManualRigOverlayGeometryBuilder.build(
            rig = rig,
            jointRadius = radius,
            boneHandleHalfWidth = boneHandleHalfWidth,
            cameraRight = cameraRight,
            cameraUp = cameraUp
        )
        val lineColors = FloatArray(geometry.hierarchyLinePositions.size) { index ->
            when (index % 3) {
                0 -> 0.77f
                1 -> 0.79f
                else -> 0.82f
            }
        }
        val handleColors = FloatArray(geometry.handleLinePositions.size) { index ->
            when (index % 3) {
                0 -> 0.13f
                1 -> 0.77f
                else -> 0.37f
            }
        }

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        Matrix.setIdentityM(model, 0)
        setMvp(model)
        if (geometry.hierarchyLineVertexCount > 0) {
            GLES30.glLineWidth(6f)
            drawGeometry(
                floatBuffer(geometry.hierarchyLinePositions),
                floatBuffer(lineColors),
                geometry.hierarchyLineVertexCount,
                GLES30.GL_LINES
            )
        }
        geometry.joints.forEach { joint ->
            val color = when {
                joint.role == com.crafts3d.ph.rigging.RigJointRole.ROOT -> ManualRigVisuals.ROOT_LOCKED_COLOR
                joint.locked -> ManualRigVisuals.LOCKED_JOINT_COLOR
                joint.jointId == selectedRigJointId -> ManualRigVisuals.SELECTED_JOINT_COLOR
                else -> ManualRigVisuals.JOINT_COLOR
            }
            val red = android.graphics.Color.red(color) / 255f
            val green = android.graphics.Color.green(color) / 255f
            val blue = android.graphics.Color.blue(color) / 255f
            val colors = FloatArray(joint.positions.size) { index ->
                when (index % 3) { 0 -> red; 1 -> green; else -> blue }
            }
            drawGeometry(
                floatBuffer(joint.positions),
                floatBuffer(colors),
                joint.positions.size / 3,
                GLES30.GL_TRIANGLES
            )
        }
        if (geometry.handleLineVertexCount > 0) {
            GLES30.glLineWidth(2f)
            drawGeometry(
                floatBuffer(geometry.handleLinePositions),
                floatBuffer(handleColors),
                geometry.handleLineVertexCount,
                GLES30.GL_LINES
            )
        }
        geometry.boneHandleGeometry.forEach { handle ->
            val color = if (handle.jointId == selectedRigJointId) ManualRigVisuals.SELECTED_JOINT_COLOR
                else ManualRigVisuals.BONE_HANDLE_COLOR
            val colors = FloatArray(handle.positions.size) { index ->
                when (index % 3) {
                    0 -> android.graphics.Color.red(color) / 255f
                    1 -> android.graphics.Color.green(color) / 255f
                    else -> android.graphics.Color.blue(color) / 255f
                }
            }
            GLES30.glLineWidth(if (handle.jointId == selectedRigJointId) 4f else 3f)
            drawGeometry(
                floatBuffer(handle.positions),
                floatBuffer(colors),
                handle.positions.size / 3,
                GLES30.GL_LINES
            )
        }
        geometry.poleTargetGeometry.forEach { pole ->
            val selected = pole.targetId == selectedRigJointId
            val markerColor = if (selected) Color.rgb(255, 190, 70) else Color.rgb(55, 190, 235)
            val guideColor = if (selected) Color.rgb(255, 190, 70) else Color.rgb(48, 112, 145)
            fun colorBuffer(positions: FloatArray, color: Int) = floatBuffer(FloatArray(positions.size) { index ->
                when (index % 3) {
                    0 -> Color.red(color) / 255f
                    1 -> Color.green(color) / 255f
                    else -> Color.blue(color) / 255f
                }
            })
            GLES30.glLineWidth(if (selected) 4f else 1.8f)
            drawGeometry(
                floatBuffer(pole.bendGuideLinePositions),
                colorBuffer(pole.bendGuideLinePositions, guideColor),
                pole.bendGuideLinePositions.size / 3,
                GLES30.GL_LINES
            )
            GLES30.glLineWidth(if (selected) 4.5f else 2.5f)
            drawGeometry(
                floatBuffer(pole.markerLinePositions),
                colorBuffer(pole.markerLinePositions, markerColor),
                pole.markerLinePositions.size / 3,
                GLES30.GL_LINES
            )
        }
        GLES30.glLineWidth(1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawLightGizmos() {
        val lights = lightManager.allLights().filter { it.visible }
        if (lights.isEmpty()) return
        val cameraDistance = camera.snapshot().distance.coerceAtLeast(1f)
        val markerScale = (cameraDistance * 0.018f).coerceIn(0.12f, 0.42f)
        val selectedId = lightManager.selectedLightId()

        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        lights.forEach { light ->
            val worldTransform = com.crafts3d.ph.scene.LightTransformResolver.resolve(light, scene.allObjects())
            val position = worldTransform.position
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, position.x, position.y, position.z)
            Matrix.scaleM(model, 0, markerScale, markerScale, markerScale)
            setMvp(model)
            val markerPositions = lightMarkerPositions[light.type] ?: previewDiamondPositions
            val markerColors = lightMarkerColors[light.type] ?: previewDiamondColors
            if (light.type != com.crafts3d.ph.scene.LightType.POINT) {
                Matrix.rotateM(model, 0, worldTransform.rotation.x, 1f, 0f, 0f)
                Matrix.rotateM(model, 0, worldTransform.rotation.y, 0f, 1f, 0f)
                Matrix.rotateM(model, 0, worldTransform.rotation.z, 0f, 0f, 1f)
                setMvp(model)
            }
            drawGeometry(markerPositions, markerColors, markerPositions.limit() / 3, GLES30.GL_TRIANGLES)

            // The selected light gets the same XYZ transform handles as scene objects.
            // SELECT mode intentionally defaults to MOVE, matching the existing editor.
            if (light.id == selectedId && !light.locked) {
                val displayMode = if (transformMode == TransformMode.SELECT) TransformMode.MOVE else transformMode
                val handleScale = (cameraDistance * 0.055f).coerceIn(0.55f, 2.2f)
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, position.x, position.y, position.z)
                if (!globalAxis) {
                    Matrix.rotateM(model, 0, worldTransform.rotation.x, 1f, 0f, 0f)
                    Matrix.rotateM(model, 0, worldTransform.rotation.y, 0f, 1f, 0f)
                    Matrix.rotateM(model, 0, worldTransform.rotation.z, 0f, 0f, 1f)
                }
                Matrix.scaleM(model, 0, handleScale, handleScale, handleScale)
                setMvp(model)
                when (displayMode) {
                    TransformMode.MOVE -> drawGeometry(gizmoPositions, gizmoColors, gizmoPositions.limit() / 3, GLES30.GL_TRIANGLES)
                    TransformMode.ROTATE -> drawGeometry(rotatePositions, rotateColors, rotatePositions.limit() / 3, GLES30.GL_TRIANGLES)
                    TransformMode.SCALE -> drawGeometry(scalePositions, scaleColors, scalePositions.limit() / 3, GLES30.GL_TRIANGLES)
                    TransformMode.SELECT -> Unit
                }
            }
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawPathPreviewMarker() {
        val center = pathPreviewMarkerPosition ?: return
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, center.x, center.y, center.z)
        Matrix.scaleM(model, 0, 0.24f, 0.24f, 0.24f)
        setMvp(model)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        drawGeometry(previewDiamondPositions, previewDiamondColors, previewDiamondPositions.limit() / 3, GLES30.GL_TRIANGLES)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun buildPreviewDiamond() {
        val p = ArrayList<Float>()
        val c = ArrayList<Float>()
        val top = floatArrayOf(0f, 1f, 0f)
        val bottom = floatArrayOf(0f, -1f, 0f)
        val ring = arrayOf(
            floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, 1f),
            floatArrayOf(-1f, 0f, 0f), floatArrayOf(0f, 0f, -1f)
        )
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[(i + 1) % ring.size]
            addTriangle(p, c, top[0], top[1], top[2], b[0], b[1], b[2], a[0], a[1], a[2], 0.13f, 0.83f, 0.93f)
            addTriangle(p, c, bottom[0], bottom[1], bottom[2], a[0], a[1], a[2], b[0], b[1], b[2], 0.06f, 0.58f, 0.72f)
        }
        previewDiamondPositions = floatBuffer(p.toFloatArray())
        previewDiamondColors = floatBuffer(c.toFloatArray())
    }

    private fun drawPathEndpointGizmo() {
        val previewCenter = pathPreviewMarkerPosition
        val target = pathGizmoTarget
        val center = previewCenter ?: run {
            val selected = target ?: return
            val path = pathMotionPaths.firstOrNull { it.id == selected.pathId } ?: return
            pathControlPointToWorld(path, selected.pointIndex, selected.control) ?: return
        }
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, center.x, center.y, center.z)
        Matrix.scaleM(model, 0, 0.8f, 0.8f, 0.8f)
        setMvp(model)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        drawGeometry(gizmoPositions, gizmoColors, gizmoPositions.limit() / 3, GLES30.GL_TRIANGLES)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    /** Build path-local geometry once; owner transforms are applied separately at draw time. */
    private fun buildPathGeometry(path: BezierMotionPath): CachedPathGeometry {
        val curvePositions = ArrayList<Float>()
        val curveColors = ArrayList<Float>()
        val handlePositions = ArrayList<Float>()
        val handleColors = ArrayList<Float>()
        val markerPositions = ArrayList<Float>()
        val markerColors = ArrayList<Float>()

        for (segment in 0 until path.points.lastIndex) {
            val a = path.points[segment]
            val b = path.points[segment + 1]
            val p0 = a.position
            val p1 = com.crafts3d.ph.scene.Vector3(p0.x + a.outgoingHandle.x, p0.y + a.outgoingHandle.y, p0.z + a.outgoingHandle.z)
            val p3 = b.position
            val p2 = com.crafts3d.ph.scene.Vector3(p3.x + b.incomingHandle.x, p3.y + b.incomingHandle.y, p3.z + b.incomingHandle.z)
            fun pointAt(t: Float): com.crafts3d.ph.scene.Vector3 {
                val u = 1f - t
                val uu = u * u
                val tt = t * t
                return com.crafts3d.ph.scene.Vector3(
                    p0.x * uu * u + 3f * p1.x * uu * t + 3f * p2.x * u * tt + p3.x * tt * t,
                    p0.y * uu * u + 3f * p1.y * uu * t + 3f * p2.y * u * tt + p3.y * tt * t,
                    p0.z * uu * u + 3f * p1.z * uu * t + 3f * p2.z * u * tt + p3.z * tt * t
                )
            }
            var previous = pointAt(0f)
            val curved = listOf(a.outgoingHandle, b.incomingHandle).any { handle ->
                kotlin.math.abs(handle.x) > 0.0001f || kotlin.math.abs(handle.y) > 0.0001f || kotlin.math.abs(handle.z) > 0.0001f
            }
            val lineColor = if (curved) floatArrayOf(1f, 0.65f, 0.08f) else floatArrayOf(0.82f, 0.84f, 0.88f)
            for (step in 1..48) {
                val current = pointAt(step / 48f)
                addTubeSegment(
                    curvePositions, curveColors,
                    previous.x, previous.y, previous.z, current.x, current.y, current.z,
                    0.05f, lineColor[0], lineColor[1], lineColor[2]
                )
                previous = current
            }
        }

        fun addSphere(
            center: com.crafts3d.ph.scene.Vector3,
            radius: Float,
            red: Float,
            green: Float,
            blue: Float
        ) {
            val latitudeSegments = 10
            val longitudeSegments = 16
            fun vertex(latitude: Int, longitude: Int): com.crafts3d.ph.scene.Vector3 {
                val theta = Math.PI * latitude / latitudeSegments
                val phi = 2.0 * Math.PI * longitude / longitudeSegments
                val ring = kotlin.math.sin(theta).toFloat() * radius
                return com.crafts3d.ph.scene.Vector3(
                    center.x + kotlin.math.cos(phi).toFloat() * ring,
                    center.y + kotlin.math.cos(theta).toFloat() * radius,
                    center.z + kotlin.math.sin(phi).toFloat() * ring
                )
            }
            for (lat in 0 until latitudeSegments) {
                for (lon in 0 until longitudeSegments) {
                    val a = vertex(lat, lon)
                    val b = vertex(lat, lon + 1)
                    val c = vertex(lat + 1, lon + 1)
                    val d = vertex(lat + 1, lon)
                    addTriangle(markerPositions, markerColors, a.x, a.y, a.z, b.x, b.y, b.z, d.x, d.y, d.z, red, green, blue)
                    addTriangle(markerPositions, markerColors, b.x, b.y, b.z, c.x, c.y, c.z, d.x, d.y, d.z, red, green, blue)
                }
            }
        }

        path.points.forEachIndexed { index, point ->
            val anchor = point.position
            val incoming = point.incomingHandle
            val outgoing = point.outgoingHandle
            val incomingPoint = com.crafts3d.ph.scene.Vector3(anchor.x + incoming.x, anchor.y + incoming.y, anchor.z + incoming.z)
            val outgoingPoint = com.crafts3d.ph.scene.Vector3(anchor.x + outgoing.x, anchor.y + outgoing.y, anchor.z + outgoing.z)
            if (incoming.x != 0f || incoming.y != 0f || incoming.z != 0f) {
                addTubeSegment(handlePositions, handleColors, anchor.x, anchor.y + 0.01f, anchor.z,
                    incomingPoint.x, incomingPoint.y + 0.01f, incomingPoint.z, 0.026f, 0.95f, 0.62f, 0.20f)
                addSphere(incomingPoint, 0.075f, 0.95f, 0.62f, 0.20f)
            }
            if (outgoing.x != 0f || outgoing.y != 0f || outgoing.z != 0f) {
                addTubeSegment(handlePositions, handleColors, anchor.x, anchor.y + 0.01f, anchor.z,
                    outgoingPoint.x, outgoingPoint.y + 0.01f, outgoingPoint.z, 0.026f, 0.95f, 0.62f, 0.20f)
                addSphere(outgoingPoint, 0.075f, 0.95f, 0.62f, 0.20f)
            }
            val isStart = index == 0
            val isEnd = index == path.points.lastIndex
            addSphere(
                anchor,
                if (isStart || isEnd) 0.16f else 0.13f,
                if (isStart) 0.18f else 1f,
                if (isStart) 1f else if (isEnd) 0.22f else 0.82f,
                if (isStart) 0.42f else if (isEnd) 0.18f else 0.22f
            )
        }

        return CachedPathGeometry(
            source = path,
            curvePositions = curvePositions.takeIf { it.isNotEmpty() }?.let { floatBuffer(it.toFloatArray()) },
            curveColors = curveColors.takeIf { it.isNotEmpty() }?.let { floatBuffer(it.toFloatArray()) },
            curveVertexCount = curvePositions.size / 3,
            handlePositions = handlePositions.takeIf { it.isNotEmpty() }?.let { floatBuffer(it.toFloatArray()) },
            handleColors = handleColors.takeIf { it.isNotEmpty() }?.let { floatBuffer(it.toFloatArray()) },
            handleVertexCount = handlePositions.size / 3,
            markerPositions = markerPositions.takeIf { it.isNotEmpty() }?.let { floatBuffer(it.toFloatArray()) },
            markerColors = markerColors.takeIf { it.isNotEmpty() }?.let { floatBuffer(it.toFloatArray()) },
            markerVertexCount = markerPositions.size / 3
        )
    }

    /** Draw cached Bezier geometry with live owner transforms and normal scene depth testing. */
    private fun drawPathMotionPaths() {
        val paths = pathMotionPaths
        if (paths.isEmpty()) {
            pathGeometryCache.clear()
            return
        }

        pathGeometryCache.keys.retainAll(paths.mapTo(hashSetOf()) { it.id })
        paths.forEach { path ->
            if (!path.isValid()) return@forEach
            val geometry = pathGeometryCache[path.id]?.takeIf { it.source == path }
                ?: buildPathGeometry(path).also { pathGeometryCache[path.id] = it }

            Matrix.setIdentityM(model, 0)
            val ownerId = path.parentObjectId
            if (ownerId != null) {
                val ownerWorld = scene.worldMatrix(ownerId) ?: return@forEach
                System.arraycopy(ownerWorld, 0, model, 0, 16)
            }
            setMvp(model)

            geometry.curvePositions?.let { positions ->
                val colors = geometry.curveColors ?: return@let
                drawGeometry(positions, colors, geometry.curveVertexCount, GLES30.GL_TRIANGLES)
            }
            geometry.handlePositions?.let { positions ->
                val colors = geometry.handleColors ?: return@let
                drawGeometry(positions, colors, geometry.handleVertexCount, GLES30.GL_TRIANGLES)
            }
            geometry.markerPositions?.let { positions ->
                val colors = geometry.markerColors ?: return@let
                drawGeometry(positions, colors, geometry.markerVertexCount, GLES30.GL_TRIANGLES)
            }
        }
    }

    /** Draw a 16:9 or 9:16 guide over the full landscape display without rotating the app. */
    private fun drawCompositionFrame() {
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        Matrix.setIdentityM(viewProjection, 0)
        Matrix.setIdentityM(model, 0)
        setMvp(model)
        val left = frameLeft.toFloat() / viewportWidth * 2f - 1f
        val right = (frameLeft + frameWidth).toFloat() / viewportWidth * 2f - 1f
        val bottom = frameBottom.toFloat() / viewportHeight * 2f - 1f
        val top = (frameBottom + frameHeight).toFloat() / viewportHeight * 2f - 1f
        val vertices = floatArrayOf(
            left,bottom,0f, right,bottom,0f,
            right,bottom,0f, right,top,0f,
            right,top,0f, left,top,0f,
            left,top,0f, left,bottom,0f
        )
        val colors = FloatArray(vertices.size) { if (it % 3 == 2) 0f else 0.45f }
        GLES30.glLineWidth(2f)
        drawGeometry(floatBuffer(vertices), floatBuffer(colors), 8, GLES30.GL_LINES)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    /** Draw the selected vertex, edge, or face directly on the selected primitive. */
    private fun drawMeshComponentSelection() {
        val selection = meshSelection.snapshot() ?: return
        val item = scene.getObject(selection.objectId) ?: return
        if (!scene.isEffectivelyVisible(item.id) || scene.selectedObjectId() != item.id) return
        val world = scene.worldMatrix(item.id) ?: return
        System.arraycopy(world, 0, model, 0, 16)
        setMvp(model)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glLineWidth(4f)
        if (selection.mode == MeshSelectionMode.FACE) {
            // Keep each polygon loop independent; joining loops would draw false
            // connecting edges between unrelated selected faces.
            val faceSet = meshSelection.faceSelectionSnapshot()
            val loops = faceSet?.faces ?: listOf(selection.positions)
            val color = floatArrayOf(1f, 0.72f, 0.84f)
            // Face fill is a subtle 25% overlay; restore every GL state after the pass.
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glUniform1f(opacityLocation, 0.25f)
            loops.forEach { face ->
                if (face.size >= 9 && face.size % 3 == 0) {
                    val count = face.size / 3
                    drawGeometry(
                        floatBuffer(face),
                        floatBuffer(FloatArray(count * 3) { index -> color[index % 3] }),
                        count,
                        GLES30.GL_TRIANGLE_FAN
                    )
                }
            }
            GLES30.glUniform1f(opacityLocation, 1f)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            // Crisp outline is drawn at full opacity on top of the transparent fill.
            loops.forEach { face ->
                if (face.size >= 9 && face.size % 3 == 0) {
                    val count = face.size / 3
                    drawGeometry(
                        floatBuffer(face),
                        floatBuffer(FloatArray(count * 3) { index -> color[index % 3] }),
                        count,
                        GLES30.GL_LINE_LOOP
                    )
                }
            }
        } else {
            val version = meshSelection.version()
            if (version != cachedSelectionVersion) {
                componentPositions = floatBuffer(selection.positions)
                componentVertexCount = selection.positions.size / 3
                componentDrawMode = if (selection.mode == MeshSelectionMode.VERTEX) GLES30.GL_POINTS else GLES30.GL_LINES
                val color = floatArrayOf(1f, 0.72f, 0.84f)
                componentColors = floatBuffer(FloatArray(componentVertexCount * 3) { index -> color[index % 3] })
                cachedSelectionVersion = version
            }
            val buffer = componentPositions ?: return
            val colors = componentColors ?: return
            drawGeometry(buffer, colors, componentVertexCount, componentDrawMode)
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }


    /** Draws persistent pair-lock feedback without changing or exposing mesh geometry. */
    private fun drawFacePairSelection() {
        val pair = meshSelection.facePairSnapshot()
        if (pair.stage == FacePairStage.EMPTY || pair.firstFace == null) return
        val item = scene.getObject(pair.objectId) ?: return
        if (!scene.isEffectivelyVisible(item.id) || scene.selectedObjectId() != item.id) return
        val world = scene.worldMatrix(item.id) ?: return
        System.arraycopy(world, 0, model, 0, 16)
        setMvp(model)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glLineWidth(4f)
        fun drawFace(points: FloatArray, color: FloatArray) {
            val positions = floatBuffer(points)
            val colors = floatBuffer(FloatArray(points.size) { color[it % 3] })
            drawGeometry(positions, colors, points.size / 3, GLES30.GL_LINE_LOOP)
        }
        val firstColor = if (pair.stage == FacePairStage.PAIR_LOCKED)
            floatArrayOf(0.18f, 0.95f, 0.75f) else floatArrayOf(1f, 0.72f, 0.24f)
        drawFace(pair.firstFace, firstColor)
        pair.secondFace?.let { drawFace(it, floatArrayOf(0.22f, 0.82f, 1f)) }
        GLES30.glDepthFunc(GLES30.GL_LESS)
    }

    private fun drawSceneObject(item: SceneObject) {
        val world = scene.worldMatrix(item.id) ?: return
        System.arraycopy(world, 0, model, 0, 16)
        setMvp(model)
        val skinnedPositions = importedSkinnedTrianglePositions(item)
        val sourceNormals = importedSkinnedTriangleNormals(item) ?: item.meshNormals
        val mesh = if (item.smoothSurface && item.meshTopology != null) {
            val topology = item.meshTopology
            val cached = smoothMeshes[item.id]
            if (cached != null && cached.first == topology) cached.second
            else PrimitiveMeshFactory.createFromTopology(topology).also {
                smoothMeshes[item.id] = topology to it
            }
        } else {
            (skinnedPositions ?: item.meshPositions)?.let { positions ->
                val cacheKey = MeshSourceKey(positions, sourceNormals)
                val cached = editedMeshes[item.id]
                if (cached != null && cached.first == cacheKey) cached.second
                else (if (item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) {
                    PrimitiveMeshFactory.createFromSmoothPositions(positions)
                } else {
                    PrimitiveMeshFactory.createFromPositions(item.primitive, positions, sourceNormals)
                }).also {
                    editedMeshes[item.id] = cacheKey to it
                }
            } ?: primitiveMeshes[item.primitive] ?: primitiveMeshes[PrimitiveMesh.CUBE]!!
        }
        // Edited meshes are stored as triangle lists, including the plane.
        val drawMode = if (item.meshPositions == null && item.primitive == PrimitiveMesh.PLANE) GLES30.GL_TRIANGLE_STRIP else GLES30.GL_TRIANGLES
        if (item.primitive == PrimitiveMesh.PLANE) GLES30.glDisable(GLES30.GL_CULL_FACE)
        // Bias filled surfaces slightly away from the camera so the topology
        // wire overlay (including the original extrusion cut boundary) wins
        // depth testing instead of disappearing into z-fighting.
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(1f, 1f)
        val isSelected = scene.selectedObjectId() == item.id
        val displayMesh = if (item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) {
            cameraMaterialMesh(item.id, mesh, isSelected)
        } else if (item.materialColor != null || isSelected) {
            recolorMesh(item.id, mesh, item.materialColor, isSelected)
        } else mesh
        val textureId = item.materialTextureBase64?.let { importedTexture(item.id, it) } ?: 0
        val texCoords = item.meshTexCoords?.takeIf { it.size == displayMesh.vertexCount * 2 }
            ?.let { importedTexCoords(item.id, it) }
        drawLitGeometry(displayMesh, drawMode, texCoords, textureId)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        if (item.primitive == PrimitiveMesh.PLANE) GLES30.glEnable(GLES30.GL_CULL_FACE)
        // Explicit polygon edges are authoritative for edited meshes: this keeps
        // quad boundaries visible and never renders the internal triangulation diagonal.
        if (item.meshTopology != null || item.primitive == PrimitiveMesh.CUBE || item.meshPositions != null) {
            // Surface wireframe/grid overlays are an Editing Mode aid only.
            // Object Mode renders the clean solid mesh; the scene floor grid and
            // axes are drawn independently and are intentionally unaffected.
            val edgeValues = if (editingMode && !item.smoothSurface) {
                item.meshTopology?.let { topology ->
                    buildList {
                        topology.edges.forEach { edge ->
                            val a = topology.vertices[edge.a]
                            val b = topology.vertices[edge.b]
                            add(a.x); add(a.y); add(a.z)
                            add(b.x); add(b.y); add(b.z)
                        }
                    }.toFloatArray()
                } ?: run {
                    val buffer = mesh.positions.duplicate()
                    val raw = FloatArray(buffer.remaining())
                    buffer.get(raw)
                    MeshEdgeExtractor.extract(raw)
                }
            } else null
            if (edgeValues != null && edgeValues.isNotEmpty()) {
                val edgeColors = FloatArray(edgeValues.size) { 0.012f }
                GLES30.glLineWidth(2f)
                GLES30.glDepthFunc(GLES30.GL_LEQUAL)
                drawGeometry(floatBuffer(edgeValues), floatBuffer(edgeColors), edgeValues.size / 3, GLES30.GL_LINES)
                GLES30.glDepthFunc(GLES30.GL_LESS)
            }
            // Extrusion cut boundaries are a separate overlay: visible from either
            // side of the mesh and retained after later extrusions / project reloads.
            val cutValues = item.meshTopology?.takeIf { editingMode }?.let { meshTopology ->
                meshTopology.cutEdges.takeIf { it.isNotEmpty() }?.let { cuts ->
                buildList {
                    cuts.forEach { edge ->
                        val a = meshTopology.vertices[edge.a]
                        val b = meshTopology.vertices[edge.b]
                        add(a.x); add(a.y); add(a.z)
                        add(b.x); add(b.y); add(b.z)
                    }
                }.toFloatArray()
                }
            }
            // Temporary subdivision grid is visible during ordinary editing,
            // but disappears after Smooth. It is never mixed into permanent cuts.
            val subdivisionValues = item.meshTopology?.takeIf { editingMode && !item.smoothSurface }?.let { topology ->
                topology.subdivisionEdges.takeIf { it.isNotEmpty() }?.let { edges ->
                    buildList {
                        edges.forEach { edge ->
                            val a = topology.vertices[edge.a]
                            val b = topology.vertices[edge.b]
                            add(a.x); add(a.y); add(a.z)
                            add(b.x); add(b.y); add(b.z)
                        }
                    }.toFloatArray()
                }
            }
            if (subdivisionValues != null && subdivisionValues.isNotEmpty()) {
                val gridColors = FloatArray(subdivisionValues.size) { 0.012f }
                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                GLES30.glDepthFunc(GLES30.GL_LEQUAL)
                GLES30.glLineWidth(2f)
                drawGeometry(floatBuffer(subdivisionValues), floatBuffer(gridColors), subdivisionValues.size / 3, GLES30.GL_LINES)
                GLES30.glDepthFunc(GLES30.GL_LESS)
            }
            if (cutValues != null && cutValues.isNotEmpty()) {
                // Permanent extrusion boundaries are unlit pure-black lines.
                // Keep depth testing enabled so front-facing solid surfaces occlude
                // recessed and back-side boundaries instead of showing them X-ray style.
                // GL_LEQUAL plus the fill polygon offset keeps coplanar surface edges
                // readable without disabling occlusion for lines inside the volume.
                val cutColors = FloatArray(cutValues.size) { 0f }
                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                GLES30.glDepthFunc(GLES30.GL_LEQUAL)
                GLES30.glLineWidth(2.5f)
                drawGeometry(floatBuffer(cutValues), floatBuffer(cutColors), cutValues.size / 3, GLES30.GL_LINES)
                // Restore renderer defaults for later draw passes.
                GLES30.glLineWidth(2f)
                GLES30.glDepthFunc(GLES30.GL_LESS)
            }
            val preview = loopCutPreview?.takeIf { editingMode && it.objectId == item.id }
            if (preview != null) {
                val previewColors = FloatArray(preview.edgePositions.size) { 0f }
                GLES30.glEnable(GLES30.GL_DEPTH_TEST)
                GLES30.glDepthFunc(GLES30.GL_LEQUAL)
                GLES30.glLineWidth(3.5f)
                drawGeometry(
                    floatBuffer(preview.edgePositions),
                    floatBuffer(previewColors),
                    preview.edgePositions.size / 3,
                    GLES30.GL_LINES
                )
                GLES30.glLineWidth(2f)
                GLES30.glDepthFunc(GLES30.GL_LESS)
            }
        }
        if (scene.selectedObjectId() == item.id) {
        }
        // The C3D mark is a separate silver overlay so it keeps its finish
        // even when the complete camera body receives the selection tint.
        if (item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) {
            drawC3DBranding()
        }
    }

    /** Small silver C3D wordmark placed on the front-right camera fascia. */
    private fun buildCameraBranding() {
        val z = -0.322f
        val positions = floatArrayOf(
            // C
            0.555f,0.165f,z, 0.490f,0.165f,z,
            0.490f,0.165f,z, 0.465f,0.140f,z,
            0.465f,0.140f,z, 0.465f,0.065f,z,
            0.465f,0.065f,z, 0.490f,0.040f,z,
            0.490f,0.040f,z, 0.555f,0.040f,z,
            // 3
            0.575f,0.165f,z, 0.655f,0.165f,z,
            0.655f,0.165f,z, 0.655f,0.105f,z,
            0.655f,0.105f,z, 0.590f,0.105f,z,
            0.655f,0.105f,z, 0.655f,0.040f,z,
            0.655f,0.040f,z, 0.575f,0.040f,z,
            // D
            0.685f,0.165f,z, 0.685f,0.040f,z,
            0.685f,0.165f,z, 0.730f,0.165f,z,
            0.730f,0.165f,z, 0.765f,0.130f,z,
            0.765f,0.130f,z, 0.765f,0.075f,z,
            0.765f,0.075f,z, 0.730f,0.040f,z,
            0.730f,0.040f,z, 0.685f,0.040f,z
        )
        cameraBrandPositions = floatBuffer(positions)
        cameraBrandColors = floatBuffer(FloatArray(positions.size) { index ->
            when (index % 3) {
                0 -> 0.82f
                1 -> 0.86f
                else -> 0.92f
            }
        })
    }

    private fun drawC3DBranding() {
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glLineWidth(2.5f)
        drawGeometry(cameraBrandPositions, cameraBrandColors, cameraBrandPositions.capacity() / 3, GLES30.GL_LINES)
        GLES30.glLineWidth(2f)
        GLES30.glDepthFunc(GLES30.GL_LESS)
    }

    private fun componentCenter(positions: FloatArray): com.crafts3d.ph.scene.Vector3? {
        if (positions.size < 3) return null
        val count = positions.size / 3
        val center = FloatArray(3)
        for (index in positions.indices step 3) {
            center[0] += positions[index] / count
            center[1] += positions[index + 1] / count
            center[2] += positions[index + 2] / count
        }
        return com.crafts3d.ph.scene.Vector3(center[0], center[1], center[2])
    }

    /** Full mesh bounds keep the locked-pair Gizmo at the selected object's center. */
    private fun selectedMeshBoundsCenter(item: SceneObject): com.crafts3d.ph.scene.Vector3? {
        val positions = item.meshPositions?.toFloatArray() ?: run {
            val buffer = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        if (positions.size < 3) return null
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (index in positions.indices step 3) {
            if (index + 2 >= positions.size) break
            val x = positions[index]; val y = positions[index + 1]; val z = positions[index + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            minX = minOf(minX, x); minY = minOf(minY, y); minZ = minOf(minZ, z)
            maxX = maxOf(maxX, x); maxY = maxOf(maxY, y); maxZ = maxOf(maxZ, z)
        }
        if (!minX.isFinite() || !minY.isFinite() || !minZ.isFinite() ||
            !maxX.isFinite() || !maxY.isFinite() || !maxZ.isFinite()) return null
        return com.crafts3d.ph.scene.Vector3(
            (minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f
        )
    }

    private fun drawGizmo(item: SceneObject) {
        // A selected object always displays its Move gizmo until another transform mode is chosen.
        val displayMode = if (transformMode == TransformMode.SELECT) TransformMode.MOVE else transformMode
        if (displayMode == TransformMode.SELECT) return
        val world = scene.worldTransform(item.id) ?: return
        var gizmoPosition = world.position
        val component = meshSelection.snapshot()?.takeIf {
            displayMode != TransformMode.SELECT && it.objectId == item.id && scene.selectedObjectId() == item.id
        }
        if (component != null) {
            val pair = meshSelection.facePairSnapshot()
            val pairedLock = pair.stage == FacePairStage.PAIR_LOCKED &&
                pair.objectId == item.id && pair.firstFace != null && pair.secondFace != null
            val localCenter = if (pairedLock) selectedMeshBoundsCenter(item)
            else componentCenter(component.positions)
            if (localCenter != null) {
                val worldMatrix = scene.worldMatrix(item.id) ?: return
                val worldCenter = FloatArray(4)
                Matrix.multiplyMV(worldCenter, 0, worldMatrix, 0, floatArrayOf(localCenter.x, localCenter.y, localCenter.z, 1f), 0)
                if (kotlin.math.abs(worldCenter[3]) > 0.000001f) {
                    gizmoPosition = com.crafts3d.ph.scene.Vector3(
                        worldCenter[0] / worldCenter[3], worldCenter[1] / worldCenter[3], worldCenter[2] / worldCenter[3]
                    )
                }
            }
        }
        // Camera gizmos sit slightly above and behind the camera housing instead of
        // covering its lens/front face. Shape gizmo placement remains unchanged.
        if (item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) {
            val worldMatrix = scene.worldMatrix(item.id)
            if (worldMatrix != null) {
                val offset = FloatArray(4)
                Matrix.multiplyMV(offset, 0, worldMatrix, 0, floatArrayOf(0f, 0.52f, 0.66f, 1f), 0)
                if (kotlin.math.abs(offset[3]) > 0.000001f) {
                    gizmoPosition = com.crafts3d.ph.scene.Vector3(
                        offset[0] / offset[3], offset[1] / offset[3], offset[2] / offset[3]
                    )
                }
            }
        }
        val p = gizmoPosition
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, p.x, p.y, p.z)
        if (!globalAxis) {
            Matrix.rotateM(model, 0, world.rotation.x, 1f, 0f, 0f)
            Matrix.rotateM(model, 0, world.rotation.y, 0f, 1f, 0f)
            Matrix.rotateM(model, 0, world.rotation.z, 0f, 0f, 1f)
        }
        val objectScale = maxOf(kotlin.math.abs(world.scale.x), kotlin.math.abs(world.scale.y), kotlin.math.abs(world.scale.z)).coerceAtLeast(0.05f)
        // Arrow tips extend just beyond the selected object's half-size.
        val gizmoSize = objectScale * 0.62f
        Matrix.scaleM(model, 0, gizmoSize, gizmoSize, gizmoSize)
        setMvp(model)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        when (displayMode) {
            TransformMode.MOVE -> {
                val count = gizmoPositions.limit() / 3
                // The yellow center hub is useful on Shapes, but obscures the Camera body.
                val visibleCount = if (item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) (count - 192).coerceAtLeast(0) else count
                drawGeometry(gizmoPositions, gizmoColors, visibleCount, GLES30.GL_TRIANGLES)
            }
            TransformMode.ROTATE -> {
                val count = rotatePositions.limit() / 3
                val visibleCount = if (item.type == com.crafts3d.ph.scene.SceneObjectType.CAMERA) (count - 192).coerceAtLeast(0) else count
                drawGeometry(rotatePositions, rotateColors, visibleCount, GLES30.GL_TRIANGLES)
            }
            TransformMode.SCALE -> drawGeometry(scalePositions, scaleColors, scalePositions.limit() / 3, GLES30.GL_TRIANGLES)
            TransformMode.SELECT -> Unit
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun setMvp(modelMatrix: FloatArray) {
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(mvpLocation, 1, false, mvp, 0)
    }

    /**
     * Camera-specific vertex materials separate the optical glass, machined lens
     * rings, matte magnesium housing, rubber grip and rear display. This keeps the
     * single selectable Camera object while avoiding one flat color over the model.
     */
    private fun cameraMaterialMesh(id: String, source: MeshData, selected: Boolean): MeshData {
        val cached = recoloredMeshes[id]
        if (cached != null && cached.source === source && cached.materialColor == null && cached.selected == selected) {
            return cached.result
        }
        val positions = source.positions.duplicate().apply { position(0) }
        val colors = FloatArray(source.vertexCount * 3)
        for (vertex in 0 until source.vertexCount) {
            val x = positions.get(vertex * 3)
            val y = positions.get(vertex * 3 + 1)
            val z = positions.get(vertex * 3 + 2)
            val radius = kotlin.math.sqrt(x * x + y * y)
            val base = when {
                z < -0.88f && radius < 0.19f -> floatArrayOf(0.025f, 0.075f, 0.115f) // optical glass
                z < -0.76f && radius < 0.25f -> floatArrayOf(0.48f, 0.52f, 0.56f) // front retaining ring
                z < -0.34f && radius < 0.34f -> floatArrayOf(0.12f, 0.14f, 0.16f) // lens barrel
                x > 0.60f -> floatArrayOf(0.045f, 0.052f, 0.058f) // rubber grip
                y > 0.48f -> floatArrayOf(0.22f, 0.24f, 0.26f) // top controls / viewfinder
                z > 0.40f && kotlin.math.abs(x) < 0.48f -> floatArrayOf(0.018f, 0.045f, 0.065f) // rear LCD
                else -> floatArrayOf(0.075f, 0.085f, 0.098f) // magnesium alloy body
            }
            val tint = if (selected) 0.12f else 0f
            val highlight = floatArrayOf(0.10f, 0.58f, 0.82f)
            for (channel in 0..2) {
                colors[vertex * 3 + channel] = base[channel] + (highlight[channel] - base[channel]) * tint
            }
        }
        val result = MeshData(source.positions, floatBuffer(colors), source.normals, source.vertexCount)
        recoloredMeshes[id] = RecoloredMeshCache(source, null, selected, result)
        return result
    }

    /** Applies a per-object base material and a cyan whole-object selection tint. */
    private fun recolorMesh(id: String, source: MeshData, materialColor: Int?, selected: Boolean): MeshData {
        val cached = recoloredMeshes[id]
        if (cached != null && cached.source === source &&
            cached.materialColor == materialColor && cached.selected == selected
        ) return cached.result

        val sourceColors = source.colors.duplicate().apply { position(0) }
        val colors = FloatArray(source.vertexCount * 3)
        val base = materialColor?.let {
            floatArrayOf(Color.red(it) / 255f, Color.green(it) / 255f, Color.blue(it) / 255f)
        }
        val highlight = floatArrayOf(0x19 / 255f, 0xB5 / 255f, 0xFF / 255f)
        val tint = if (selected) 0.38f else 0f
        for (vertex in 0 until source.vertexCount) {
            for (channel in 0..2) {
                val original = base?.get(channel) ?: sourceColors.get()
                colors[vertex * 3 + channel] =
                    if (selected) original + (highlight[channel] - original) * tint else original
            }
        }
        val result = MeshData(source.positions, floatBuffer(colors), source.normals, source.vertexCount)
        recoloredMeshes[id] = RecoloredMeshCache(source, materialColor, selected, result)
        return result
    }

    private fun drawLitGeometry(mesh: MeshData, mode: Int, texCoords: FloatBuffer? = null, baseColorTextureId: Int = 0) {
        mesh.positions.position(0)
        mesh.colors.position(0)
        mesh.normals.position(0)
        Matrix.invertM(inverseModel, 0, model, 0)
        Matrix.transposeM(normalMatrix, 0, inverseModel, 0)
        GLES30.glUniformMatrix4fv(modelLocation, 1, false, model, 0)
        GLES30.glUniformMatrix4fv(normalMatrixLocation, 1, false, normalMatrix, 0)
        GLES30.glUniform1i(lightingLocation, 1)
        val shadowMatrix = directionalShadowViewProjection
        val shadowTexture = directionalShadowTarget?.takeIf { it.isReady }?.depthTextureId ?: 0
        val shadowEnabled = shadowMatrix != null && shadowMatrix.size == 16 &&
            shadowTexture != 0 && frameShadowLightIndex >= 0
        val pointTexture = pointShadowTarget?.takeIf { it.isReady }?.depthCubemapId ?: 0
        val pointPosition = pointShadowLightPosition
        val pointShadowEnabled = pointTexture != 0 && pointPosition?.size == 3 &&
            pointShadowFarPlane > 0f && framePointShadowLightIndex >= 0
        val spotMatrix = spotShadowViewProjection
        val spotTexture = spotShadowTarget?.takeIf { it.isReady }?.depthTextureId ?: 0
        val spotShadowEnabled = spotMatrix != null && spotMatrix.size == 16 &&
            spotTexture != 0 && frameSpotShadowLightIndex >= 0
        val activeShadowLights = frameRenderableLights
        val directionalParams = activeShadowLights.firstOrNull { it.type == com.crafts3d.ph.scene.LightType.DIRECTIONAL && it.properties.castShadows }?.properties
        val pointParams = activeShadowLights.firstOrNull { it.type == com.crafts3d.ph.scene.LightType.POINT && it.properties.castShadows }?.properties
        val spotParams = activeShadowLights.firstOrNull { it.type == com.crafts3d.ph.scene.LightType.SPOT && it.properties.castShadows }?.properties
        GLES30.glUniform2f(directionalShadowParamsLocation, directionalParams?.shadowSoftness ?: 1f, directionalParams?.shadowBias ?: 0.001f)
        GLES30.glUniform2f(pointShadowParamsLocation, pointParams?.shadowSoftness ?: 1f, pointParams?.shadowBias ?: 0.001f)
        GLES30.glUniform2f(spotShadowParamsLocation, spotParams?.shadowSoftness ?: 1f, spotParams?.shadowBias ?: 0.001f)
        GLES30.glUniform1i(shadowEnabledLocation, if (shadowEnabled) 1 else 0)
        GLES30.glUniform1i(shadowLightIndexLocation, if (shadowEnabled) frameShadowLightIndex else -1)
        GLES30.glUniform1i(pointShadowEnabledLocation, if (pointShadowEnabled) 1 else 0)
        GLES30.glUniform1i(pointShadowLightIndexLocation, if (pointShadowEnabled) framePointShadowLightIndex else -1)
        GLES30.glUniform1i(spotShadowEnabledLocation, if (spotShadowEnabled) 1 else 0)
        GLES30.glUniform1i(spotShadowLightIndexLocation, if (spotShadowEnabled) frameSpotShadowLightIndex else -1)
        GLES30.glUniform3fv(pointShadowPositionLocation, 1, pointPosition ?: floatArrayOf(0f, 0f, 0f), 0)
        GLES30.glUniform1f(pointShadowFarPlaneLocation, if (pointShadowEnabled) pointShadowFarPlane else 1f)
        GLES30.glUniform1i(shadowMapLocation, 0)
        GLES30.glUniform1i(pointShadowMapLocation, 1)
        GLES30.glUniform1i(spotShadowMapLocation, 2)
        // Preserve bindings on all shadow texture units, including the caller's active unit.
        val previousActiveTexture = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_ACTIVE_TEXTURE, previousActiveTexture, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        val previousTexture0Binding = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, previousTexture0Binding, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        val previousTexture1Binding = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_CUBE_MAP, previousTexture1Binding, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        val previousTexture2Binding = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, previousTexture2Binding, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        val previousTexture3Binding = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, previousTexture3Binding, 0)
        try {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            if (shadowEnabled) {
                GLES30.glUniformMatrix4fv(shadowMatrixLocation, 1, false, shadowMatrix, 0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTexture)
            } else {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            }
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, if (pointShadowEnabled) pointTexture else 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (spotShadowEnabled) spotTexture else 0)
            if (spotShadowEnabled) GLES30.glUniformMatrix4fv(spotShadowMatrixLocation, 1, false, spotMatrix, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, baseColorTextureId)
            GLES30.glUniform1i(hasBaseColorTextureLocation, if (baseColorTextureId != 0 && texCoords != null) 1 else 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glEnableVertexAttribArray(positionLocation)
            GLES30.glEnableVertexAttribArray(colorLocation)
            GLES30.glEnableVertexAttribArray(normalLocation)
            GLES30.glVertexAttribPointer(positionLocation, 3, GLES30.GL_FLOAT, false, 0, mesh.positions)
            GLES30.glVertexAttribPointer(colorLocation, 3, GLES30.GL_FLOAT, false, 0, mesh.colors)
            GLES30.glVertexAttribPointer(normalLocation, 3, GLES30.GL_FLOAT, false, 0, mesh.normals)
            if (baseColorTextureId != 0 && texCoords != null) {
                texCoords.position(0)
                GLES30.glEnableVertexAttribArray(texCoordLocation)
                GLES30.glVertexAttribPointer(texCoordLocation, 2, GLES30.GL_FLOAT, false, 0, texCoords)
            } else {
                GLES30.glDisableVertexAttribArray(texCoordLocation)
                GLES30.glVertexAttrib2f(texCoordLocation, 0f, 0f)
            }
            GLES30.glDrawArrays(mode, 0, mesh.vertexCount)
            GLES30.glDisableVertexAttribArray(positionLocation)
            GLES30.glDisableVertexAttribArray(colorLocation)
            GLES30.glDisableVertexAttribArray(normalLocation)
            GLES30.glDisableVertexAttribArray(texCoordLocation)
        } finally {
            GLES30.glUniform1i(shadowEnabledLocation, 0)
            GLES30.glUniform1i(pointShadowEnabledLocation, 0)
            GLES30.glUniform1i(spotShadowEnabledLocation, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, previousTexture0Binding[0])
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, previousTexture1Binding[0])
            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, previousTexture2Binding[0])
            GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, previousTexture3Binding[0])
            GLES30.glUniform1i(hasBaseColorTextureLocation, 0)
            GLES30.glActiveTexture(previousActiveTexture[0])
            GLES30.glUniform1i(lightingLocation, 0)
        }
    }

    /** Decode and upload an imported image once per object on the GL thread. */
    private fun importedTexture(objectId: String, encoded: String): Int {
        val hash = encoded.hashCode()
        importedTextureIds[objectId]?.let { cached ->
            if (cached.first == hash) return cached.second
            GLES30.glDeleteTextures(1, intArrayOf(cached.second), 0)
            importedTextureIds.remove(objectId)
        }
        val bytes = runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull() ?: return 0
        val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: return 0
        val previousActiveTexture = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_ACTIVE_TEXTURE, previousActiveTexture, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        val previousTextureBinding = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, previousTextureBinding, 0)
        val texture = IntArray(1)
        GLES30.glGenTextures(1, texture, 0)
        if (texture[0] == 0) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, previousTextureBinding[0])
            GLES30.glActiveTexture(previousActiveTexture[0])
            bitmap.recycle()
            return 0
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, previousTextureBinding[0])
        GLES30.glActiveTexture(previousActiveTexture[0])
        bitmap.recycle()
        importedTextureIds[objectId] = hash to texture[0]
        return texture[0]
    }

    private fun importedTexCoords(objectId: String, values: List<Float>): FloatBuffer {
        val cached = importedTexCoordBuffers[objectId]
        if (cached != null && cached.first == values) return cached.second
        return floatBuffer(values.toFloatArray()).also {
            importedTexCoordBuffers[objectId] = values.toList() to it
        }
    }

    private fun drawGeometry(positions: FloatBuffer, colors: FloatBuffer, count: Int, mode: Int) {
        positions.position(0)
        colors.position(0)
        GLES30.glEnableVertexAttribArray(positionLocation)
        GLES30.glEnableVertexAttribArray(colorLocation)
        GLES30.glVertexAttribPointer(positionLocation, 3, GLES30.GL_FLOAT, false, 0, positions)
        GLES30.glVertexAttribPointer(colorLocation, 3, GLES30.GL_FLOAT, false, 0, colors)
        GLES30.glDrawArrays(mode, 0, count)
        GLES30.glDisableVertexAttribArray(positionLocation)
        GLES30.glDisableVertexAttribArray(colorLocation)
    }

    private fun buildGrid() {
        val positions = ArrayList<Float>()
        val colors = ArrayList<Float>()
        for (i in -10..10) {
            val p = i.toFloat()
            addLine(positions, colors, -10f, 0f, p, 10f, 0f, p, 0.19f, 0.24f, 0.31f)
            addLine(positions, colors, p, 0f, -10f, p, 0f, 10f, 0.19f, 0.24f, 0.31f)
        }
        addLine(positions, colors, -10f, 0.002f, 0f, 10f, 0.002f, 0f, 0.85f, 0.29f, 0.29f)
        addLine(positions, colors, 0f, 0.002f, -10f, 0f, 0.002f, 10f, 0.28f, 0.72f, 0.43f)
        gridPositions = floatBuffer(positions.toFloatArray())
        gridColors = floatBuffer(colors.toFloatArray())
        gridVertexCount = positions.size / 3
    }

    private fun buildCube() {
        val faces = arrayOf(
            floatArrayOf(-1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,-1f,1f, 1f,1f,1f, -1f,1f,1f),
            floatArrayOf(1f,-1f,-1f, -1f,-1f,-1f, -1f,1f,-1f, 1f,-1f,-1f, -1f,1f,-1f, 1f,1f,-1f),
            floatArrayOf(-1f,-1f,-1f, -1f,-1f,1f, -1f,1f,1f, -1f,-1f,-1f, -1f,1f,1f, -1f,1f,-1f),
            floatArrayOf(1f,-1f,1f, 1f,-1f,-1f, 1f,1f,-1f, 1f,-1f,1f, 1f,1f,-1f, 1f,1f,1f),
            floatArrayOf(-1f,1f,1f, 1f,1f,1f, 1f,1f,-1f, -1f,1f,1f, 1f,1f,-1f, -1f,1f,-1f),
            floatArrayOf(-1f,-1f,-1f, 1f,-1f,-1f, 1f,-1f,1f, -1f,-1f,-1f, 1f,-1f,1f, -1f,-1f,1f)
        )
        val faceColors = arrayOf(
            floatArrayOf(0.30f,0.67f,0.95f), floatArrayOf(0.20f,0.43f,0.72f),
            floatArrayOf(0.26f,0.58f,0.84f), floatArrayOf(0.16f,0.36f,0.62f),
            floatArrayOf(0.43f,0.76f,0.98f), floatArrayOf(0.13f,0.30f,0.52f)
        )
        val positions = ArrayList<Float>()
        val colors = ArrayList<Float>()
        faces.forEachIndexed { index, face ->
            positions.addAll(face.toList())
            repeat(6) { colors.addAll(faceColors[index].toList()) }
        }
        cubePositions = floatBuffer(positions.toFloatArray())
        cubeColors = floatBuffer(colors.toFloatArray())
    }

    private fun buildGizmo() {
        // Build the visible handles as triangle meshes instead of GL_LINES.
        // This keeps the Gizmo visibly thick on Android GPUs that clamp line width to 1px.
        val p = ArrayList<Float>()
        val c = ArrayList<Float>()

        // Move shafts and arrowheads.
        addTubeSegment(p, c, 0f, 0f, 0f, 1.58f, 0f, 0f, 0.014f, 1f, 0.22f, 0.22f)
        addCone(p, c, 1.8f, 0f, 0f, 1f, 0f, 0f, 0.15f, 0.28f, 1f, 0.22f, 0.22f)
        addTubeSegment(p, c, 0f, 0f, 0f, 0f, 1.58f, 0f, 0.026f, 0.25f, 1f, 0.42f)
        addCone(p, c, 0f, 1.8f, 0f, 0f, 1f, 0f, 0.15f, 0.28f, 0.25f, 1f, 0.42f)
        addTubeSegment(p, c, 0f, 0f, 0f, 0f, 0f, 1.58f, 0.026f, 0.28f, 0.55f, 1f)
        addCone(p, c, 0f, 0f, 1.8f, 0f, 0f, 1f, 0.15f, 0.28f, 0.28f, 0.55f, 1f)
        addHubCircle(p, c, 0.09f, 1f, 0.88f, 0.28f)
        gizmoPositions = floatBuffer(p.toFloatArray())
        gizmoColors = floatBuffer(c.toFloatArray())

        // Rotation rings use the same thick mesh treatment.
        val rp = ArrayList<Float>()
        val rc = ArrayList<Float>()
        val segments = 64
        for (i in 0 until segments) {
            val a = i.toDouble() * 2.0 * Math.PI / segments
            val b = (i + 1).toDouble() * 2.0 * Math.PI / segments
            val x1 = cos(a).toFloat() * 1.35f
            val y1 = sin(a).toFloat() * 1.35f
            val x2 = cos(b).toFloat() * 1.35f
            val y2 = sin(b).toFloat() * 1.35f
            addTubeSegment(rp, rc, 0f, y1, x1, 0f, y2, x2, 0.012f, 1f, 0.28f, 0.28f)
            addTubeSegment(rp, rc, x1, 0f, y1, x2, 0f, y2, 0.026f, 0.28f, 1f, 0.42f)
            addTubeSegment(rp, rc, x1, y1, 0f, x2, y2, 0f, 0.026f, 0.30f, 0.58f, 1f)
        }
        addHubCircle(rp, rc, 0.13f, 1f, 0.88f, 0.28f)
        rotatePositions = floatBuffer(rp.toFloatArray())
        rotateColors = floatBuffer(rc.toFloatArray())

        // Scale axes and end grips are thicker so they remain visible while zoomed out.
        val sp = ArrayList<Float>()
        val sc = ArrayList<Float>()
        addTubeSegment(sp, sc, 0f, 0f, 0f, 1.62f, 0f, 0f, 0.026f, 1f, 0.22f, 0.22f)
        addTubeSegment(sp, sc, 0f, 0f, 0f, 0f, 1.62f, 0f, 0.026f, 0.25f, 1f, 0.42f)
        addTubeSegment(sp, sc, 0f, 0f, 0f, 0f, 0f, 1.62f, 0.026f, 0.28f, 0.55f, 1f)
        // Godot-style square axis grips at the end of each scale axis.
        addBox(sp, sc, 1.78f, 0f, 0f, 0.075f, 1f, 0.22f, 0.22f)
        addBox(sp, sc, 0f, 1.78f, 0f, 0.105f, 0.25f, 1f, 0.42f)
        addBox(sp, sc, 0f, 0f, 1.78f, 0.105f, 0.28f, 0.55f, 1f)
        // Center cube is the uniform-scale handle.
        addBox(sp, sc, 0f, 0f, 0f, 0.09f, 1f, 0.88f, 0.28f)
        scalePositions = floatBuffer(sp.toFloatArray())
        scaleColors = floatBuffer(sc.toFloatArray())
    }

    private fun buildSelectionOutline() {
        val p = ArrayList<Float>()
        val c = ArrayList<Float>()
        val lo = -1.035f
        val hi = 1.035f
        val color = floatArrayOf(0x19 / 255f, 0xB5 / 255f, 0xFF / 255f)
        val corners = arrayOf(
            floatArrayOf(lo,lo,lo), floatArrayOf(hi,lo,lo),
            floatArrayOf(hi,hi,lo), floatArrayOf(lo,hi,lo),
            floatArrayOf(lo,lo,hi), floatArrayOf(hi,lo,hi),
            floatArrayOf(hi,hi,hi), floatArrayOf(lo,hi,hi)
        )
        val edges = arrayOf(
            intArrayOf(0,1), intArrayOf(1,2), intArrayOf(2,3), intArrayOf(3,0),
            intArrayOf(4,5), intArrayOf(5,6), intArrayOf(6,7), intArrayOf(7,4),
            intArrayOf(0,4), intArrayOf(1,5), intArrayOf(2,6), intArrayOf(3,7)
        )
        edges.forEach { edge ->
            val a = corners[edge[0]]
            val b = corners[edge[1]]
            addLine(p, c, a[0], a[1], a[2], b[0], b[1], b[2], color[0], color[1], color[2])
        }
        selectionPositions = floatBuffer(p.toFloatArray())
        selectionColors = floatBuffer(c.toFloatArray())
    }

    private fun addBox(
        positions: MutableList<Float>, colors: MutableList<Float>,
        cx: Float, cy: Float, cz: Float, half: Float,
        red: Float, green: Float, blue: Float
    ) {
        val v = arrayOf(
            floatArrayOf(cx-half,cy-half,cz-half), floatArrayOf(cx+half,cy-half,cz-half),
            floatArrayOf(cx+half,cy+half,cz-half), floatArrayOf(cx-half,cy+half,cz-half),
            floatArrayOf(cx-half,cy-half,cz+half), floatArrayOf(cx+half,cy-half,cz+half),
            floatArrayOf(cx+half,cy+half,cz+half), floatArrayOf(cx-half,cy+half,cz+half)
        )
        val faces = arrayOf(
            intArrayOf(0,1,2,0,2,3), intArrayOf(4,6,5,4,7,6),
            intArrayOf(0,4,5,0,5,1), intArrayOf(3,2,6,3,6,7),
            intArrayOf(1,5,6,1,6,2), intArrayOf(0,3,7,0,7,4)
        )
        faces.forEach { face ->
            for (index in face) positions.addAll(v[index].toList())
            repeat(6) { colors.addAll(listOf(red, green, blue)) }
        }
    }

    private fun addHubCircle(
        positions: MutableList<Float>, colors: MutableList<Float>,
        radius: Float, red: Float, green: Float, blue: Float
    ) {
        val segments = 32
        for (i in 0 until segments) {
            val a = i * 2.0 * Math.PI / segments
            val b = (i + 1) * 2.0 * Math.PI / segments
            addTubeSegment(
                positions, colors,
                (kotlin.math.cos(a) * radius).toFloat(), (kotlin.math.sin(a) * radius).toFloat(), 0f,
                (kotlin.math.cos(b) * radius).toFloat(), (kotlin.math.sin(b) * radius).toFloat(), 0f,
                0.024f, red, green, blue
            )
        }
    }

    private fun addTubeSegment(
        positions: MutableList<Float>, colors: MutableList<Float>,
        x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float,
        radius: Float, red: Float, green: Float, blue: Float
    ) {
        val dx = x2 - x1; val dy = y2 - y1; val dz = z2 - z1
        val length = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.0001f)
        val ux = dx / length; val uy = dy / length; val uz = dz / length
        val hx = if (kotlin.math.abs(ux) < 0.8f) 1f else 0f
        val hy = if (kotlin.math.abs(ux) < 0.8f) 0f else 1f
        val hz = 0f
        var vx = uy * hz - uz * hy
        var vy = uz * hx - ux * hz
        var vz = ux * hy - uy * hx
        val vLength = kotlin.math.sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(0.0001f)
        vx /= vLength; vy /= vLength; vz /= vLength
        val wx = uy * vz - uz * vy
        val wy = uz * vx - ux * vz
        val wz = ux * vy - uy * vx
        val sides = 10
        for (i in 0 until sides) {
            val a = i * 2.0 * Math.PI / sides
            val b = (i + 1) * 2.0 * Math.PI / sides
            val ca = kotlin.math.cos(a).toFloat(); val sa = kotlin.math.sin(a).toFloat()
            val cb = kotlin.math.cos(b).toFloat(); val sb = kotlin.math.sin(b).toFloat()
            val ax = x1 + radius * (vx * ca + wx * sa)
            val ay = y1 + radius * (vy * ca + wy * sa)
            val az = z1 + radius * (vz * ca + wz * sa)
            val bx = x1 + radius * (vx * cb + wx * sb)
            val by = y1 + radius * (vy * cb + wy * sb)
            val bz = z1 + radius * (vz * cb + wz * sb)
            val cx = x2 + radius * (vx * cb + wx * sb)
            val cy = y2 + radius * (vy * cb + wy * sb)
            val cz = z2 + radius * (vz * cb + wz * sb)
            val dx2 = x2 + radius * (vx * ca + wx * sa)
            val dy2 = y2 + radius * (vy * ca + wy * sa)
            val dz2 = z2 + radius * (vz * ca + wz * sa)
            addTriangle(positions, colors, ax, ay, az, bx, by, bz, cx, cy, cz, red, green, blue)
            addTriangle(positions, colors, ax, ay, az, cx, cy, cz, dx2, dy2, dz2, red, green, blue)
        }
    }

    private fun addCone(
        positions: MutableList<Float>, colors: MutableList<Float>,
        tipX: Float, tipY: Float, tipZ: Float,
        directionX: Float, directionY: Float, directionZ: Float,
        radius: Float, length: Float, red: Float, green: Float, blue: Float
    ) {
        val baseX = tipX - directionX * length
        val baseY = tipY - directionY * length
        val baseZ = tipZ - directionZ * length
        val sides = 12
        val helperX = if (kotlin.math.abs(directionX) < 0.8f) 1f else 0f
        val helperY = if (kotlin.math.abs(directionX) < 0.8f) 0f else 1f
        val vx = directionY * 0f - directionZ * helperY
        val vy = directionZ * helperX - directionX * 0f
        val vz = directionX * helperY - directionY * helperX
        val vLen = kotlin.math.sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(0.0001f)
        val nx = vx / vLen; val ny = vy / vLen; val nz = vz / vLen
        val wx = directionY * nz - directionZ * ny
        val wy = directionZ * nx - directionX * nz
        val wz = directionX * ny - directionY * nx
        for (i in 0 until sides) {
            val a = i * 2.0 * Math.PI / sides
            val b = (i + 1) * 2.0 * Math.PI / sides
            val ax = baseX + radius * (nx * kotlin.math.cos(a).toFloat() + wx * kotlin.math.sin(a).toFloat())
            val ay = baseY + radius * (ny * kotlin.math.cos(a).toFloat() + wy * kotlin.math.sin(a).toFloat())
            val az = baseZ + radius * (nz * kotlin.math.cos(a).toFloat() + wz * kotlin.math.sin(a).toFloat())
            val bx = baseX + radius * (nx * kotlin.math.cos(b).toFloat() + wx * kotlin.math.sin(b).toFloat())
            val by = baseY + radius * (ny * kotlin.math.cos(b).toFloat() + wy * kotlin.math.sin(b).toFloat())
            val bz = baseZ + radius * (nz * kotlin.math.cos(b).toFloat() + wz * kotlin.math.sin(b).toFloat())
            addTriangle(positions, colors, ax, ay, az, bx, by, bz, tipX, tipY, tipZ, red, green, blue)
        }
    }

    private fun addTriangle(
        positions: MutableList<Float>, colors: MutableList<Float>,
        ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float, red: Float, green: Float, blue: Float
    ) {
        positions.addAll(listOf(ax, ay, az, bx, by, bz, cx, cy, cz))
        repeat(3) { colors.addAll(listOf(red, green, blue)) }
    }

    private fun addLine(
        positions: MutableList<Float>, colors: MutableList<Float>,
        x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float,
        r: Float, g: Float, b: Float
    ) {
        positions.addAll(listOf(x1, y1, z1, x2, y2, z2))
        repeat(2) { colors.addAll(listOf(r, g, b)) }
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(values)
            position(0)
        }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fragment = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        val result = GLES30.glCreateProgram()
        GLES30.glAttachShader(result, vertex)
        GLES30.glAttachShader(result, fragment)
        GLES30.glLinkProgram(result)
        val status = IntArray(1)
        GLES30.glGetProgramiv(result, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val message = GLES30.glGetProgramInfoLog(result)
            GLES30.glDeleteProgram(result)
            throw IllegalStateException("OpenGL program link failed: $message")
        }
        GLES30.glDeleteShader(vertex)
        GLES30.glDeleteShader(fragment)
        return result
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val message = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("OpenGL shader compile failed: $message")
        }
        return shader
    }

    companion object {
        const val MAX_RENDER_LIGHTS = 4
        private const val VERTEX_SHADER = """#version 300 es
            in vec3 aPosition;
            in vec3 aColor;
            in vec3 aNormal;
            in vec2 aTexCoord;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            uniform mat4 uNormalMatrix;
            out vec3 vColor;
            out vec3 vWorldNormal;
            out vec3 vWorldPosition;
            out vec2 vTexCoord;
            uniform mat4 uShadowMatrix;
            out vec4 vShadowPosition;
            uniform mat4 uSpotShadowMatrix;
            out vec4 vSpotShadowPosition;
            void main() {
                vec4 worldPosition = uModel * vec4(aPosition, 1.0);
                gl_Position = uMvp * vec4(aPosition, 1.0);
                gl_PointSize = 18.0;
                vColor = aColor;
                vWorldPosition = worldPosition.xyz;
                vWorldNormal = normalize((uNormalMatrix * vec4(aNormal, 0.0)).xyz);
                vTexCoord = aTexCoord;
                vShadowPosition = uShadowMatrix * worldPosition;
                vSpotShadowPosition = uSpotShadowMatrix * worldPosition;
            }
        """
        private const val FRAGMENT_SHADER = """#version 300 es
            precision highp float;
            in vec3 vColor;
            in vec3 vWorldNormal;
            in vec3 vWorldPosition;
            in vec2 vTexCoord;
            in vec4 vShadowPosition;
            in vec4 vSpotShadowPosition;
            uniform int uUseLighting;
            uniform int uLightCount;
            uniform vec4 uLightColorIntensity[4];
            uniform vec4 uLightPositionRange[4];
            uniform vec4 uLightDirectionType[4];
            uniform vec2 uLightCone[4];
            uniform sampler2D uShadowMap;
            uniform int uShadowEnabled;
            uniform int uShadowLightIndex;
            uniform vec2 uDirectionalShadowParams;
            uniform samplerCube uPointShadowMap;
            uniform int uPointShadowEnabled;
            uniform int uPointShadowLightIndex;
            uniform vec3 uPointShadowLightPosition;
            uniform float uPointShadowFarPlane;
            uniform vec2 uPointShadowParams;
            uniform sampler2D uSpotShadowMap;
            uniform sampler2D uBaseColorTexture;
            uniform int uHasBaseColorTexture;
            uniform mat4 uSpotShadowMatrix;
            uniform int uSpotShadowEnabled;
            uniform int uSpotShadowLightIndex;
            uniform vec2 uSpotShadowParams;
            uniform float uOpacity;
            out vec4 fragColor;
            float directionalShadow(vec3 normal, vec3 toLight) {
                if (uShadowEnabled == 0) return 1.0;
                vec3 projected = vShadowPosition.xyz / max(vShadowPosition.w, 0.00001);
                vec3 shadowCoord = projected * 0.5 + 0.5;
                if (shadowCoord.x <= 0.0 || shadowCoord.x >= 1.0 ||
                    shadowCoord.y <= 0.0 || shadowCoord.y >= 1.0 ||
                    shadowCoord.z <= 0.0 || shadowCoord.z >= 1.0) return 1.0;
                float bias = max(uDirectionalShadowParams.y * (1.0 - dot(normal, toLight)), uDirectionalShadowParams.y * 0.15);
                vec2 texel = (1.0 / vec2(textureSize(uShadowMap, 0))) * max(uDirectionalShadowParams.x, 0.0);
                float visibility = 0.0;
                for (int x = -1; x <= 1; x++) {
                    for (int y = -1; y <= 1; y++) {
                        float closestDepth = texture(uShadowMap, shadowCoord.xy + vec2(x, y) * texel).r;
                        visibility += (shadowCoord.z - bias <= closestDepth) ? 1.0 : 0.0;
                    }
                }
                return visibility / 9.0;
            }
            float pointShadow(vec3 normal, vec3 toLight) {
                if (uPointShadowEnabled == 0) return 1.0;
                vec3 lightToFragment = vWorldPosition - uPointShadowLightPosition;
                float currentDepth = length(lightToFragment);
                if (currentDepth >= uPointShadowFarPlane) return 1.0;
                float bias = max(uPointShadowParams.y * uPointShadowFarPlane *
                    (1.0 - dot(normal, toLight)), uPointShadowParams.y * uPointShadowFarPlane * 0.1);
                float radius = uPointShadowParams.x * 0.002;
                vec3 direction = normalize(lightToFragment);
                vec3 axisA = normalize(cross(direction, vec3(0.0, 1.0, 0.0)) + vec3(0.0001));
                vec3 axisB = normalize(cross(direction, axisA));
                float visibility = 0.0;
                visibility += currentDepth - bias <= texture(uPointShadowMap, lightToFragment).r * uPointShadowFarPlane ? 1.0 : 0.18;
                visibility += currentDepth - bias <= texture(uPointShadowMap, lightToFragment + axisA * radius).r * uPointShadowFarPlane ? 1.0 : 0.18;
                visibility += currentDepth - bias <= texture(uPointShadowMap, lightToFragment - axisA * radius).r * uPointShadowFarPlane ? 1.0 : 0.18;
                visibility += currentDepth - bias <= texture(uPointShadowMap, lightToFragment + axisB * radius).r * uPointShadowFarPlane ? 1.0 : 0.18;
                visibility += currentDepth - bias <= texture(uPointShadowMap, lightToFragment - axisB * radius).r * uPointShadowFarPlane ? 1.0 : 0.18;
                return visibility / 5.0;
            }
            float spotShadow(vec3 normal, vec3 toLight) {
                if (uSpotShadowEnabled == 0) return 1.0;
                vec3 projected = vSpotShadowPosition.xyz / max(vSpotShadowPosition.w, 0.00001);
                vec3 shadowCoord = projected * 0.5 + 0.5;
                if (shadowCoord.x <= 0.0 || shadowCoord.x >= 1.0 ||
                    shadowCoord.y <= 0.0 || shadowCoord.y >= 1.0 ||
                    shadowCoord.z <= 0.0 || shadowCoord.z >= 1.0) return 1.0;
                float bias = max(uSpotShadowParams.y * (1.0 - dot(normal, toLight)), uSpotShadowParams.y * 0.15);
                vec2 texel = (1.0 / vec2(textureSize(uSpotShadowMap, 0))) * max(uSpotShadowParams.x, 0.0);
                float visibility = 0.0;
                for (int x = -1; x <= 1; x++) {
                    for (int y = -1; y <= 1; y++) {
                        float closestDepth = texture(uSpotShadowMap, shadowCoord.xy + vec2(x, y) * texel).r;
                        visibility += (shadowCoord.z - bias <= closestDepth) ? 1.0 : 0.0;
                    }
                }
                return visibility / 9.0;
            }
            void main() {
                vec3 baseColor = vColor;
                float baseAlpha = 1.0;
                if (uHasBaseColorTexture == 1) {
                    vec4 sampledBaseColor = texture(uBaseColorTexture, vTexCoord);
                    baseColor *= sampledBaseColor.rgb;
                    baseAlpha = sampledBaseColor.a;
                }
                if (uUseLighting == 1) {
                    vec3 normal = normalize(vWorldNormal);
                    vec3 illumination = vec3(0.20);
                    if (uLightCount == 0) {
                        vec3 defaultDirection = normalize(vec3(-0.45, 0.8, 0.55));
                        illumination += vec3(max(dot(normal, defaultDirection), 0.0) * 0.80);
                    } else {
                        for (int i = 0; i < 4; i++) {
                            if (i >= uLightCount) break;
                            vec3 toLight;
                            float attenuation = 1.0;
                            float lightType = uLightDirectionType[i].w;
                            if (lightType < 0.5) {
                                toLight = normalize(-uLightDirectionType[i].xyz);
                            } else {
                                vec3 delta = uLightPositionRange[i].xyz - vWorldPosition;
                                float distanceToLight = length(delta);
                                float range = max(uLightPositionRange[i].w, 0.01);
                                toLight = delta / max(distanceToLight, 0.0001);
                                float falloff = clamp(1.0 - distanceToLight / range, 0.0, 1.0);
                                attenuation = falloff * falloff;
                                if (lightType > 1.5) {
                                    float coneCos = dot(normalize(-toLight), normalize(uLightDirectionType[i].xyz));
                                    attenuation *= smoothstep(uLightCone[i].y, uLightCone[i].x, coneCos);
                                }
                            }
                            float diffuse = max(dot(normal, toLight), 0.0);
                            float visibility = 1.0;
                            if (i == uShadowLightIndex && lightType < 0.5) {
                                visibility = directionalShadow(normal, toLight);
                            } else if (i == uPointShadowLightIndex && lightType > 0.5 && lightType < 1.5) {
                                visibility = pointShadow(normal, toLight);
                            } else if (i == uSpotShadowLightIndex && lightType > 1.5) {
                                visibility = spotShadow(normal, toLight);
                            }
                            illumination += uLightColorIntensity[i].rgb * diffuse * uLightColorIntensity[i].a * attenuation * visibility * 0.35;
                        }
                    }
                    baseColor *= clamp(illumination, vec3(0.0), vec3(3.0));
                }
                fragColor = vec4(baseColor, uOpacity * baseAlpha);
            }
        """
    }
}
