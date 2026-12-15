package com.crafts3d.ph.editor

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.crafts3d.ph.R
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.engine.CameraOrbitMath
import com.crafts3d.ph.engine.FaceExtrudeGeometry
import com.crafts3d.ph.engine.PrimitiveMeshFactory
import com.crafts3d.ph.engine.MeshTopologyFactory
import com.crafts3d.ph.engine.TopologyAwareFaceExtrude
import com.crafts3d.ph.engine.MultiFaceTopologyAwareExtrude
import com.crafts3d.ph.engine.TopologyAwareSingleFaceSecondStage
import com.crafts3d.ph.engine.TopologyAwareSingleFaceThroughCut
import com.crafts3d.ph.engine.TopologyAwareTwoSidedExtrude
import com.crafts3d.ph.engine.TopologyAwareTwoSidedOutwardExtrude
import com.crafts3d.ph.engine.TopologyAwareThroughCut
import com.crafts3d.ph.engine.TopologyAwarePairedFaceRetraction
import com.crafts3d.ph.engine.TopologyAwareSingleFaceDelete
import com.crafts3d.ph.engine.TopologyAwareSubdivide
import com.crafts3d.ph.engine.TopologyAwareLoopCut
import com.crafts3d.ph.engine.TopologyAwareSmooth
import com.crafts3d.ph.engine.MeshComponentSelectionState
import com.crafts3d.ph.engine.MeshSelectionMode
import com.crafts3d.ph.engine.VertexSelectionRect
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.engine.TransformMode
import com.crafts3d.ph.animation.AnimationEngine
import com.crafts3d.ph.animation.AnimationProjectData
import com.crafts3d.ph.animation.AnimationFrameRange
import com.crafts3d.ph.animation.AnimationRecorder
import com.crafts3d.ph.animation.InterpolationSettings
import com.crafts3d.ph.animation.PathMotionProjectData
import com.crafts3d.ph.animation.PathMotionProjectStore
import com.crafts3d.ph.animation.PathMotionRuntime
import com.crafts3d.ph.input.CameraInputController
import com.crafts3d.ph.input.LightInputController
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.LightManager
import com.crafts3d.ph.scene.LightType
import com.crafts3d.ph.scene.LightPreset
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.SceneProjectCodec
import com.crafts3d.ph.scene.CameraCompositionMode
import com.crafts3d.ph.scene.CameraCompositionProfile
import com.crafts3d.ph.modeling.library.ShapeLibrary
import com.crafts3d.ph.modeling.library.ShapeLibraryManager
import com.crafts3d.ph.scene.tree.SceneTree
import com.crafts3d.ph.rigging.ManualRigSession
import com.crafts3d.ph.rigging.ManualRig
import com.crafts3d.ph.rigging.ManualRigSolver
import com.crafts3d.ph.ui.GlossyIcon
import com.crafts3d.ph.ui.GlossyIconView

class FullscreenEditor(
    context: Context,
    private val onSaveRequested: (String) -> Unit = {},
    private val onLoadRequested: () -> Unit = {}
) : FrameLayout(context) {
    private val camera = Camera3D()
    private val scene = SceneManager()
    private val animationEngine = AnimationEngine()
    private val pathMotionStore = PathMotionProjectStore()
    private val pathMotionRuntime = PathMotionRuntime(scene, pathMotionStore)
    private val animationRecorder = AnimationRecorder(animationEngine)
    private val meshSelectionState = MeshComponentSelectionState()
    private val lightManager = LightManager()
    private val manualRigSession = ManualRigSession()
    /** Immutable rest-pose binding for the currently attached mesh. */
    private var manualRigSkinBinding: com.crafts3d.ph.rigging.ManualRigSkinBinding? = null
    /** Rig controls are shown only after the floating Rigging System icon is enabled. */
    private var manualRigViewportEnabled = false
    private lateinit var manualRigControls: HorizontalScrollView
    /** Keeps the whole touch sequence captured after a rig control is tapped. */
    private var rigTouchCaptured = false
    private data class RigHandleDrag(
        val handleId: String,
        val isBoneHandle: Boolean = false,
        val planePoint: com.crafts3d.ph.scene.Vector3,
        val planeNormal: com.crafts3d.ph.scene.Vector3,
        val grabOffset: com.crafts3d.ph.scene.Vector3
    )
    private var rigHandleDrag: RigHandleDrag? = null
    private data class RigJointAxisDrag(
        val jointId: String,
        val isBoneHandle: Boolean = false,
        val axis: com.crafts3d.ph.input.AxisHit,
        val startX: Float,
        val startY: Float,
        val startPosition: com.crafts3d.ph.scene.Vector3
    )
    private var rigJointAxisDrag: RigJointAxisDrag? = null
    private data class RigJointRotationDrag(
        val jointId: String,
        val axis: com.crafts3d.ph.input.AxisHit,
        val pivot: com.crafts3d.ph.scene.Vector3,
        var lastVector: com.crafts3d.ph.scene.Vector3
    )
    private var rigJointRotationDrag: RigJointRotationDrag? = null
    private val renderer = Renderer3D(camera, scene, meshSelectionState, lightManager)
    private val lightInput = LightInputController(camera, lightManager, renderer, scene)
    private val glView = GLSurfaceView(context)
    private val vertexBoxOverlay = VertexBoxSelectionOverlay(context)
    private val cameraInput = CameraInputController(
        camera = camera,
        scene = scene,
        meshSelection = meshSelectionState,
        onPairedScaleDrag = { inwardDeltaPixels ->
            post {
                // The Scale-axis drag directly controls paired inward travel.
                // There is deliberately no center/200% clamp: the user decides when to stop.
                val nextDepth = (inwardTravelDepth + inwardDeltaPixels * 0.005f).coerceAtLeast(0f)
                // The user controls the full travel range. Face Delete is never
                // gated by a calculated boundary distance or an over-travel warning.
                if (nextDepth.isFinite() && updateInwardPreview(nextDepth)) {
                    inwardTravelDepth = nextDepth
                }
            }
        },
        onObjectTransformCommitted = { objectId, transform ->
            recordAnimationTransform(objectId, transform)
        },
        onVertexBoxSelection = { objectId, rect -> renderer.verticesInsideScreenRect(objectId, rect) },
        onVertexBoxPreviewChanged = { rect -> post { vertexBoxOverlay.setSelectionRect(rect) } },
        onFaceBoxSelection = { objectId, rect -> renderer.facesInsideScreenRect(objectId, rect) }
    )
    private val shapeLibraryManager = ShapeLibraryManager(scene)
    private lateinit var shapeLibrary: ShapeLibrary
    private lateinit var transformMenu: LinearLayout
    private lateinit var projectMenu: LinearLayout
    private lateinit var projectNameInput: EditText
    private lateinit var selectionLabel: TextView
    private lateinit var sceneTree: SceneTree
    private lateinit var transformInspector: TransformInspector
    private lateinit var cameraListPanel: LinearLayout
    private lateinit var lightsPanel: ScrollView
    private var lightsPanelExpanded = false
    private var lightPropertiesSectionExpanded = false
    private lateinit var cameraSettingsPanel: LinearLayout
    private lateinit var cameraSettingsScroll: ScrollView
    private lateinit var animationPanel: AnimationPanel
    private lateinit var interpolationPanel: InterpolationPanel
    private lateinit var pathMotionPanel: PathMotionPanel
    private lateinit var pathViewportEditor: PathMotionViewportEditor
    private lateinit var bezierActionToolbar: LinearLayout
    private var cameraListExpanded = false
    private var cameraSettingsExpanded = false
    private var selectedComposition = CameraCompositionMode.FULL_LANDSCAPE
    private var lastActiveCameraId: String? = com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
    private var menuExpanded = false
    private var globalAxis = true
    private var editingModeExpanded = false
    private var faceSelectedSection = false
    /** Live inward travel controlled continuously by the paired Scale-axis Gizmo. */
    private var inwardTravelDepth = 0f
    /** True after the paired caps have completed their first outward Extrude. */
    private var pairedOutwardExtrudeObjectId: String? = null
    private var pairedSecondOutwardExtrudeObjectId: String? = null
    /** Frozen first-stage geometry captured at the exact moment the second Extrude begins. */
    private var pairedTunnelReady: InwardPreviewState? = null
    private data class InwardPreviewState(
        val objectId: String,
        val originalPositions: List<Float>,
        val originalTopology: com.crafts3d.ph.scene.MeshTopology,
        val originalSmoothSurface: Boolean,
        val originalFirstFace: FloatArray,
        val originalSecondFace: FloatArray,
        val firstOutwardDepth: Float = 0f,
        val secondOutwardDepth: Float = 0f,
        val oppositeFaceDistance: Float = 0f,
        val result: TopologyAwarePairedFaceRetraction.Result? = null,
        val travelDepth: Float = 0f
    )
    /** Pre-first-stage reference retained only to reset an unfinished paired operation. */
    private var pairedSourceBaseline: InwardPreviewState? = null
    private var inwardPreview: InwardPreviewState? = null
    /** Single-face extrusion progresses from a connected first stage to a frozen-wall second stage. */
    private data class SingleFaceExtrudeState(
        val objectId: String,
        val stage: Int,
        val capFace: FloatArray,
        val frozenStageOnePositions: List<Float>? = null,
        val frozenStageOneTopology: com.crafts3d.ph.scene.MeshTopology? = null,
        val frozenCapFace: FloatArray? = null,
        val smoothSurface: Boolean = false
    )
    private var singleFaceExtrudeState: SingleFaceExtrudeState? = null
    /** Object whose complete face set is armed for the Subdivide Tools action. */
    private var subdivideSelectAllObjectId: String? = null
    private data class LoopCutEditState(
        val objectId: String,
        val sourcePositions: FloatArray,
        val topology: com.crafts3d.ph.scene.MeshTopology,
        val selectedFace: FloatArray,
        val selectedEdge: FloatArray,
        val entryEdgeIndex: Int,
        val smoothSurface: Boolean,
        var previewResult: TopologyAwareLoopCut.Result? = null
    )
    private var loopCutEditState: LoopCutEditState? = null
    private var loopCutPanel: LinearLayout? = null
    private var loopCutApplyButton: TextView? = null
    private lateinit var editingModePanel: HorizontalScrollView
    private lateinit var editingToolsRow: LinearLayout
    private lateinit var editingModeToggle: GlossyIconView
    private lateinit var viewportHint: View
    private val meshModeButtons = mutableMapOf<MeshSelectionMode, GlossyIconView>()
    private lateinit var cameraFpvToolbar: LinearLayout
    private lateinit var cameraFpvSwitchIcon: GlossyIconView
    private var cameraFpvCameraId: String? = null
    /** Orbit target is retained while the active Camera itself becomes the Scene selection. */
    private var cameraFpvOrbitTargetId: String? = null
    /** Remembers the last selected Shape even after the user selects a Camera to enter FPV. */
    private var lastNonCameraSelectionId: String? = null
    private var cameraFpvLastX = 0f
    private var cameraFpvLastY = 0f
    private var cameraFpvGestureMoved = false
    /** Pan offset is applied equally to the orbit target and Camera, like Camera3D.pan(). */
    private var cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
    private var cameraFpvMultiTouchGesture = false
    private var cameraFpvLastPinchDistance = 0f
    private var cameraFpvLastLeftX = 0f
    private var cameraFpvLastRightX = 0f
    private var cameraFpvLastMidX = 0f
    private var cameraFpvLastMidY = 0f
    private var cameraFpvPreviousComposition: CameraCompositionMode? = null
    /** 0 = undecided, 1 = horizontal, 2 = vertical; locks MOVE to one straight axis per swipe. */
    private var cameraFpvSavedVisibility: List<Pair<View, Int>>? = null

    init {
        scene.setLightHistoryManager(lightManager)
        manualRigSession.addListener {
            if (manualRigViewportEnabled) {
                renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
            }
            glView.requestRender()
            if (::sceneTree.isInitialized) sceneTree.refresh()
        }
        scene.setHistoryStateHooks(
            capture = { meshSelectionState.historySnapshot() },
            restore = { snapshot ->
                (snapshot as? com.crafts3d.ph.engine.MeshComponentSelectionHistorySnapshot)
                    ?.let(meshSelectionState::restoreHistorySnapshot)
            }
        )
        setBackgroundColor(Color.rgb(9, 13, 22))
        // A fresh editor opens with an empty user scene. The internal Default Camera
        // remains available for MainViewport rendering but is hidden from the SCList.
        scene.ensureDefaultCamera()
        pathViewportEditor = PathMotionViewportEditor(
            renderer = renderer,
            readProject = { pathMotionStore.snapshot() },
            writeProject = { data -> updatePathMotionProject(data) },
            selectedOwnerId = {
                scene.selectedObject()?.takeIf {
                    it.type != SceneObjectType.GROUP &&
                        !(it.type == SceneObjectType.CAMERA && it.id == com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID)
                }?.id
            },
            onPreviewStateChanged = { visible ->
                post {
                    if (::bezierActionToolbar.isInitialized) {
                        bezierActionToolbar.visibility = if (visible) View.VISIBLE else View.GONE
                        if (visible) bezierActionToolbar.bringToFront()
                    }
                }
            }
        )
        renderer.setPathMotionPaths(pathMotionStore.snapshot().paths)
        glView.apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        glView.setOnTouchListener { view, event ->
            cameraInput.setViewportSize(view.width, view.height)
            val handled = if (cameraFpvCameraId != null) {
                handleCameraFpvTouch(event)
            } else {
                val capturedRigGesture = rigTouchCaptured
                val pathHandled = if (capturedRigGesture) false else pathViewportEditor.onTouch(event)
                val activeRigForGizmo = manualRigSession.snapshot()
                val selectedRigJoint = activeRigForGizmo?.joints
                    ?.firstOrNull { it.id == manualRigSession.selectedId() }
                val selectedBoneHandle = activeRigForGizmo?.boneHandles
                    ?.firstOrNull { it.id == manualRigSession.selectedId() }
                val jointAxisHit = if (!pathHandled && event.actionMasked == MotionEvent.ACTION_DOWN &&
                    (selectedRigJoint != null || selectedBoneHandle != null)
                ) renderer.pickManualRigJointGizmoAxis(event.x, event.y) else null
                val rigHitId = if (!pathHandled && jointAxisHit == null &&
                    event.actionMasked == MotionEvent.ACTION_DOWN
                ) renderer.pickManualRigControlAtScreen(event.x, event.y, dp(22).toFloat()) else null
                val rigHandled = when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        rigTouchCaptured = false
                        rigHandleDrag = null
                        rigJointAxisDrag = null
                        rigJointRotationDrag = null
                        if (jointAxisHit != null && selectedRigJoint != null &&
                            jointAxisHit.type == com.crafts3d.ph.input.GizmoHandleType.ROTATION_RING &&
                            jointAxisHit.axis != null
                        ) {
                            val axisVector = com.crafts3d.ph.scene.Vector3(
                                jointAxisHit.worldAxisX, jointAxisHit.worldAxisY, jointAxisHit.worldAxisZ
                            )
                            val pivot = selectedRigJoint.position
                            val hit = renderer.screenToPlane(event.x, event.y, pivot, axisVector)
                            val initialVector = hit?.let {
                                com.crafts3d.ph.scene.Vector3(
                                    it.x - pivot.x, it.y - pivot.y, it.z - pivot.z
                                )
                            }
                            if (initialVector != null) {
                                rigTouchCaptured = true
                                rigJointRotationDrag = RigJointRotationDrag(
                                    selectedRigJoint.id, jointAxisHit, pivot, initialVector
                                )
                                true
                            } else false
                        } else if (jointAxisHit != null &&
                            (selectedRigJoint != null || selectedBoneHandle != null) &&
                            jointAxisHit.axis != null &&
                            jointAxisHit.type == com.crafts3d.ph.input.GizmoHandleType.AXIS
                        ) {
                            val selectedId = selectedBoneHandle?.id ?: selectedRigJoint!!.id
                            val selectedPosition = selectedBoneHandle?.position ?: selectedRigJoint!!.position
                            rigTouchCaptured = true
                            rigJointAxisDrag = RigJointAxisDrag(
                                jointId = selectedId,
                                isBoneHandle = selectedBoneHandle != null,
                                axis = jointAxisHit,
                                startX = event.x,
                                startY = event.y,
                                startPosition = selectedPosition
                            )
                            true
                        } else if (rigHitId == null) false else {
                            scene.clearSelection()
                            lightManager.selectLight(null)
                            manualRigSession.select(rigHitId).also { selected ->
                                rigTouchCaptured = selected
                                if (selected) {
                                    renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
                                    val liveRigForHandle = manualRigSession.snapshot()
                                    val handle = liveRigForHandle?.ikHandles?.firstOrNull { it.id == rigHitId }
                                    val boneHandle = liveRigForHandle?.boneHandles?.firstOrNull { it.id == rigHitId }
                                    val controlPosition = handle?.position ?: boneHandle?.position
                                    if (controlPosition != null) {
                                        val state = camera.snapshot()
                                        val yaw = Math.toRadians(state.yaw.toDouble())
                                        val pitch = Math.toRadians(state.pitch.toDouble())
                                        val horizontal = kotlin.math.cos(pitch).toFloat()
                                        val normal = com.crafts3d.ph.scene.Vector3(
                                            kotlin.math.sin(yaw).toFloat() * horizontal,
                                            kotlin.math.sin(pitch).toFloat(),
                                            kotlin.math.cos(yaw).toFloat() * horizontal
                                        )
                                        val hit = renderer.screenToPlane(
                                            event.x, event.y, controlPosition, normal
                                        ) ?: controlPosition
                                        rigHandleDrag = RigHandleDrag(
                                            handleId = rigHitId,
                                            isBoneHandle = boneHandle != null,
                                            planePoint = controlPosition,
                                            planeNormal = normal,
                                            grabOffset = com.crafts3d.ph.scene.Vector3(
                                                controlPosition.x - hit.x,
                                                controlPosition.y - hit.y,
                                                controlPosition.z - hit.z
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                    MotionEvent.ACTION_MOVE -> capturedRigGesture.also { captured ->
                        val rotationDrag = rigJointRotationDrag
                        if (captured && rotationDrag != null) {
                            val axisVector = com.crafts3d.ph.scene.Vector3(
                                rotationDrag.axis.worldAxisX,
                                rotationDrag.axis.worldAxisY,
                                rotationDrag.axis.worldAxisZ
                            )
                            val hit = renderer.screenToPlane(
                                event.x, event.y, rotationDrag.pivot, axisVector
                            )
                            val currentVector = hit?.let {
                                com.crafts3d.ph.scene.Vector3(
                                    it.x - rotationDrag.pivot.x,
                                    it.y - rotationDrag.pivot.y,
                                    it.z - rotationDrag.pivot.z
                                )
                            }
                            val previous = rotationDrag.lastVector
                            val deltaRadians = if (currentVector != null) {
                                val crossX = previous.y * currentVector.z - previous.z * currentVector.y
                                val crossY = previous.z * currentVector.x - previous.x * currentVector.z
                                val crossZ = previous.x * currentVector.y - previous.y * currentVector.x
                                val dot = previous.x * currentVector.x +
                                    previous.y * currentVector.y + previous.z * currentVector.z
                                val signed = axisVector.x * crossX + axisVector.y * crossY + axisVector.z * crossZ
                                kotlin.math.atan2(signed, dot)
                            } else 0f
                            if (currentVector != null) rotationDrag.lastVector = currentVector
                            val rotated = currentVector != null && manualRigSession.rotateJoint(
                                rotationDrag.jointId,
                                rotationDrag.axis.worldAxisX,
                                rotationDrag.axis.worldAxisY,
                                rotationDrag.axis.worldAxisZ,
                                Math.toDegrees(deltaRadians.toDouble()).toFloat()
                            )
                            if (rotated) {
                                val liveRig = manualRigSession.snapshot()
                                if (liveRig != null) {
                                    renderer.setManualRigOverlay(liveRig, manualRigSession.selectedId())
                                    applyManualRigSkinning(liveRig)
                                    glView.requestRender()
                                }
                            }
                        } else {
                        val axisDrag = rigJointAxisDrag
                        if (captured && axisDrag != null) {
                            val hit = axisDrag.axis
                            val projectedPixels =
                                (event.x - axisDrag.startX) * hit.screenUnitX +
                                    (event.y - axisDrag.startY) * hit.screenUnitY
                            val worldDelta = projectedPixels * hit.worldUnitsPerPixel
                            val targetPosition = com.crafts3d.ph.scene.Vector3(
                                axisDrag.startPosition.x + hit.worldAxisX * worldDelta,
                                axisDrag.startPosition.y + hit.worldAxisY * worldDelta,
                                axisDrag.startPosition.z + hit.worldAxisZ * worldDelta
                            )
                            val moved = if (axisDrag.isBoneHandle) {
                                manualRigSession.moveBoneHandle(axisDrag.jointId, targetPosition)
                            } else {
                                manualRigSession.moveJoint(axisDrag.jointId, targetPosition)
                            }
                            if (moved) {
                                val liveRig = manualRigSession.snapshot()
                                if (liveRig != null) {
                                    renderer.setManualRigOverlay(liveRig, manualRigSession.selectedId())
                                    applyManualRigSkinning(liveRig)
                                    glView.requestRender()
                                }
                            }
                        } else {
                        val drag = rigHandleDrag
                        if (captured && drag != null) {
                            renderer.screenToPlane(
                                event.x, event.y, drag.planePoint, drag.planeNormal
                            )?.let { hit ->
                                val targetPosition = com.crafts3d.ph.scene.Vector3(
                                    hit.x + drag.grabOffset.x,
                                    hit.y + drag.grabOffset.y,
                                    hit.z + drag.grabOffset.z
                                )
                                val moved = if (drag.isBoneHandle) {
                                    manualRigSession.moveBoneHandle(drag.handleId, targetPosition)
                                } else {
                                    manualRigSession.moveIkHandle(drag.handleId, targetPosition)
                                }
                                if (moved) {
                                    val liveRig = manualRigSession.snapshot()
                                    if (drag.isBoneHandle && liveRig != null) {
                                        applyManualRigSkinning(liveRig)
                                        renderer.setManualRigOverlay(liveRig, manualRigSession.selectedId())
                                        glView.requestRender()
                                    } else {
                                        // Existing IK Handle continues to drive the IK solver.
                                        val liveHandle = liveRig?.ikHandles?.firstOrNull { it.id == drag.handleId }
                                        val liveSolve = if (liveRig != null && liveHandle != null) {
                                            ManualRigSolver.solve(liveRig, liveHandle.id)
                                        } else null
                                        if (liveSolve != null) {
                                            manualRigSession.setRig(liveSolve.rig)
                                            applyManualRigSkinning(liveSolve.rig)
                                            renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
                                            glView.requestRender()
                                        }
                                    }
                                }
                            }
                        }
                        }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> capturedRigGesture.also {
                        rigTouchCaptured = false
                        rigHandleDrag = null
                        rigJointAxisDrag = null
                        rigJointRotationDrag = null
                    }
                    else -> capturedRigGesture
                }
                val lightHandled = if (pathHandled || rigHandled) false else lightInput.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_DOWN && !pathHandled && !lightHandled &&
                    renderer.pickLightAtScreen(event.x, event.y) == null
                ) {
                    // A viewport tap on a scene object or empty space deselects the prior Light.
                    lightManager.selectLight(null)
                }
                val normalHandled = if (pathHandled || rigHandled) true else if (lightHandled) true else cameraInput.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    // Keep Scene List, viewport selection and the visible Gizmo on the
                    // same authoritative SceneManager selection after every completed touch.
                    if (::sceneTree.isInitialized) sceneTree.refresh()
                    if (::pathMotionPanel.isInitialized && pathViewportEditor.isEnabled()) {
                        pathMotionPanel.setProjectData(pathMotionStore.snapshot())
                    }
                    refreshSelectionState()
                    if (::lightsPanel.isInitialized && lightsPanelExpanded) refreshLightsPanel()
                    if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
                }
                normalHandled
            }
            handled
        }
        addView(glView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // A non-interactive overlay draws the live selection marquee above the GL viewport.
        addView(vertexBoxOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        shapeLibrary = ShapeLibrary(context) { item ->
            val added = shapeLibraryManager.addShape(item)
            if (added != null) {
                lightManager.selectLight(null)
                val p = added.transform.position
                camera.setOrbitTarget(p.x, p.y, p.z)
                refreshSelectionState()
            }
        }
        editingModeToggle = buildEditingModeToggle()
        val topToolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP or Gravity.END
            addView(buildCameraPerspectiveToolbar())
            addView(editingModeToggle, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginEnd = dp(4)
            })
            // Rigging System opens the manual-rig controls directly in the 3D viewport.
            addView(GlossyIconView(
                context, GlossyIcon.GROUP, "Rigging System",
                graphicSizeDp = 20f,
                minimumTouchTargetDp = 44
            ).apply {
                setOnClickListener {
                    manualRigViewportEnabled = !manualRigViewportEnabled
                    renderer.setManualRigOverlay(
                        if (manualRigViewportEnabled) manualRigSession.snapshot() else null,
                        if (manualRigViewportEnabled) manualRigSession.selectedId() else null
                    )
                    isSelected = manualRigViewportEnabled
                    if (::manualRigControls.isInitialized) {
                        manualRigControls.visibility = if (manualRigViewportEnabled) View.VISIBLE else View.GONE
                        if (manualRigViewportEnabled) manualRigControls.bringToFront()
                    }
                    viewportHint.visibility = View.GONE
                    glView.requestRender()
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginEnd = dp(4)
            })
            // Animation Panel toggle sits immediately LEFT of the Gizmo Control Axis icon.
            addView(iconButton("▤", "Animation Panel") {
                animationPanel.visibility =
                    if (animationPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                if (animationPanel.visibility != View.VISIBLE && ::pathMotionPanel.isInitialized) pathMotionPanel.visibility = View.GONE
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginEnd = dp(4)
            })
            addView(buildTransformToolbar())
        }
        addView(topToolbar, topRightParams())
        manualRigControls = buildManualRigControls().apply { visibility = View.GONE }
        addView(manualRigControls, manualRigControlsParams())
        cameraListPanel = buildCameraListPanel().apply { visibility = View.GONE }
        addView(cameraListPanel, cameraListPanelParams())
        cameraSettingsPanel = buildCameraSettingsPanel()
        cameraSettingsScroll = ScrollView(context).apply {
            addView(cameraSettingsPanel)
            visibility = View.GONE
            isFillViewport = true
        }
        addView(cameraSettingsScroll, cameraSettingsPanelParams())
        lightsPanel = buildLightsPanel().apply { visibility = View.GONE }
        addView(lightsPanel, lightsPanelParams())
        projectMenu = buildProjectMenuPanel().apply { visibility = View.GONE }
        addView(projectMenu, projectMenuParams())
        shapeLibrary.visibility = View.GONE
        addView(shapeLibrary, shapeLibraryParams())
        transformInspector = TransformInspector(
            context,
            scene,
            onTransformChanged = {
                // Keep the camera fixed and avoid rebuilding Scene Tree rows for every typed digit.
                transformInspector.refresh()
            },
            onTransformCommitted = {
                scene.selectedObject()?.let { recordAnimationTransform(it.id, it.transform) }
            }
        ).apply { visibility = View.GONE }
        addView(transformInspector, transformInspectorParams())
        sceneTree = SceneTree(
            context = context,
            scene = scene,
            onSelectionChanged = {
                // Selecting a camera for editing never changes the Active Camera.
                syncCameraFocusToSelection()
                refreshSelectionState()
            },
            onActivateCamera = { id ->
                enterCameraFpv(id)
            },
            onSceneChanged = {
                // Keep the single Scene Tree, rig overlay and shared selection in sync
                // after bone Parent/Unparent gestures as well as ordinary scene edits.
                renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
                glView.requestRender()
                if (::lightsPanel.isInitialized && lightsPanelExpanded) refreshLightsPanel()
                pruneDeletedObjectEditingState()
                animationEngine.removeTracksForMissingObjects(scene.allObjects().map { it.id }.toSet())
                val currentActiveId = scene.activeCameraId()
                if (currentActiveId != lastActiveCameraId) {
                    // Active-camera metadata must never replace the untouched MainViewport rig.
                    lastActiveCameraId = currentActiveId
                }
                refreshCameraListPanel()
                if (::pathMotionPanel.isInitialized) {
                    prunePathMotionAttachments()
                    pathMotionPanel.refresh()
                }
            },
            lightManager = lightManager,
            manualRigSession = manualRigSession
        ).apply { visibility = View.GONE }
        addView(sceneTree, sceneTreeParams())
        addView(projectMenuIcon())
        addView(iconButton("☷", "Scene Tree") {
            val opening = sceneTree.visibility != View.VISIBLE
            sceneTree.visibility = if (opening) View.VISIBLE else View.GONE
            if (opening) {
                projectMenu.visibility = View.GONE
                shapeLibrary.visibility = View.GONE
                transformInspector.visibility = View.GONE
                sceneTree.refresh()
            }
        }, sceneTreeIconParams())
        // The viewport itself must be a drop target. A parent FrameLayout alone
        // does not receive DROP when the full-screen GLSurfaceView is underneath it.
        val viewportDropListener = View.OnDragListener { _, event ->
            when (event.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED ->
                    event.clipDescription?.hasMimeType("text/plain") == true
                android.view.DragEvent.ACTION_DRAG_ENTERED,
                android.view.DragEvent.ACTION_DRAG_LOCATION,
                android.view.DragEvent.ACTION_DRAG_EXITED -> true
                android.view.DragEvent.ACTION_DROP -> {
                    val draggedId = event.clipData?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.text?.toString()
                    val success = draggedId != null &&
                        scene.performHistoryAction { scene.setParent(draggedId, null) }
                    android.widget.Toast.makeText(
                        context,
                        if (success) "Object unparented to Scene Tree root" else "Could not unparent object",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    if (success) refreshSelectionState()
                    true
                }
                else -> true
            }
        }
        setOnDragListener(viewportDropListener)
        glView.setOnDragListener(viewportDropListener)
        addView(iconButton("✣", "Transform Inspector") {
            val opening = transformInspector.visibility != View.VISIBLE
            transformInspector.visibility = if (opening) View.VISIBLE else View.GONE
            if (opening) {
                projectMenu.visibility = View.GONE
                sceneTree.visibility = View.GONE
                shapeLibrary.visibility = View.GONE
                transformInspector.refresh()
            }
        }, transformInspectorIconParams())
        addView(iconButton("⬡", "Shape Library") {
            val opening = shapeLibrary.visibility != View.VISIBLE
            shapeLibrary.visibility = if (opening) View.VISIBLE else View.GONE
            if (opening) {
                projectMenu.visibility = View.GONE
                sceneTree.visibility = View.GONE
                transformInspector.visibility = View.GONE
            }
        }, shapeLibraryIconParams())
        // Keep Scene History controls beside Shape Library in the floating left icon row.
        addView(iconButton("↶", "Undo") {
            performSceneUndo()
        }, floatingHistoryIconParams(204))
        addView(iconButton("↷", "Redo") {
            performSceneRedo()
        }, floatingHistoryIconParams(252))
        selectionLabel = buildSelectionLabel().apply { visibility = View.GONE }
        meshSelectionState.setFacePairChangeListener {
            post {
                // Any reset/new first-face selection starts a fresh paired Extrude cycle.
                val currentPair = meshSelectionState.facePairSnapshot()
                if (currentPair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED) {
                    // Restore the clean second-outward mesh before discarding its baseline.
                    if (inwardPreview != null) cancelInwardPreview()
                    pairedOutwardExtrudeObjectId = null
                    pairedSecondOutwardExtrudeObjectId = null
                    cameraInput.setPairedScaleInwardEnabled(false)
                    pairedSourceBaseline = null
                    pairedTunnelReady = null
                    inwardTravelDepth = 0f
                }
                singleFaceExtrudeState?.let { state ->
                    if (currentPair.stage != com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED ||
                        currentPair.objectId != state.objectId
                    ) {
                        singleFaceExtrudeState = null
                    } else {
                        val selected = meshSelectionState.snapshot()
                        val lockedFace = currentPair.firstFace
                        if (selected?.objectId == state.objectId && lockedFace != null) {
                            if (selected.positions.contentEquals(lockedFace)) {
                                singleFaceExtrudeState = state.copy(capFace = lockedFace.copyOf())
                            } else {
                                // A different face was tapped; do not treat it as the staged cap.
                                singleFaceExtrudeState = null
                            }
                        }
                    }
                }
                if (::selectionLabel.isInitialized) refreshSelectionState()
                if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
            }
        }
        addView(selectionLabel, bottomLeftParams())
        cameraFpvSwitchIcon = buildCameraFpvSwitchIcon().apply { visibility = View.GONE }
        addView(cameraFpvSwitchIcon, LayoutParams(dp(44), dp(44)).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(dp(8), 0, dp(8), dp(12))
        })
        viewportHint = buildHint().apply { visibility = View.GONE }
        addView(viewportHint, bottomCenterParams())
        editingModePanel = buildEditingModePanel().apply { visibility = View.GONE }
        val editingModeDock = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // The panel remains independently positioned; the toggle lives beside Gizmo Control Axis.
            addView(editingModePanel, LinearLayout.LayoutParams(
                dp(minOf(300, ((resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - 24).coerceAtLeast(180))),
                dp(56)
            ).apply { topMargin = dp(4) })
        }
        addView(editingModeDock, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setMargins(dp(8), dp(8), dp(8), 0)
        })

        cameraFpvToolbar = buildCameraFpvToolbar().apply { visibility = View.GONE }
        addView(cameraFpvToolbar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, dp(10), dp(10), 0)
        })
        // Transparent 90dp Animation System dock; opened from the top-right toolbar toggle.
        animationPanel = AnimationPanel(
            context = context,
            onAddKeyframe = { stateId, frame, start, end ->
                val selected = scene.selectedObject()
                if (selected == null || selected.locked) {
                    false
                } else {
                    val range = AnimationFrameRange(start, end)
                    animationEngine.ensureState(stateId, range)
                    animationEngine.setFrameRange(stateId, range)
                    animationEngine.addKeyframe(stateId, selected.id, frame, selected.transform)
                }
            },
            onDeleteKeyframe = { stateId, frame ->
                animationEngine.deleteKeyframesAtFrame(stateId, frame)
            },
            onFrameChanged = { stateId, frame ->
                val tracks = animationEngine.snapshot(stateId)?.tracks.orEmpty()
                var changed = false
                tracks.forEach { track ->
                    val evaluated = animationEngine.evaluate(stateId, track.objectId, frame)
                    if (evaluated != null && scene.updateTransform(track.objectId, evaluated)) {
                        changed = true
                    }
                }
                // Path Motion is evaluated from the same playhead after regular object tracks,
                // so attached FPV cameras follow their own paths on every scrub/playback frame.
                if (pathMotionRuntime.applyFrame(frame) > 0) changed = true
                if (changed) glView.requestRender()
            },
            onFrameRangeChanged = { stateId, start, end ->
                val range = AnimationFrameRange(start, end)
                animationEngine.ensureState(stateId, range)
                animationEngine.setFrameRange(stateId, range)
            },
            onUndoRequested = { stateId -> animationEngine.undo(stateId) },
            onRedoRequested = { stateId -> animationEngine.redo(stateId) },
            onCopyRequested = { stateId, sourceFrame, targetFrame ->
                if (animationEngine.copyKeyframesAtFrame(stateId, sourceFrame, targetFrame)) {
                    animationEngine.snapshot(stateId)
                } else {
                    null
                }
            },
            onRecordToggle = { enabled -> animationRecorder.setRecording(enabled) },
            onInterpolationClick = { showInterpolationPanel() },
            onPathMotionClick = { togglePathMotionPanel() }
        ).apply { visibility = View.GONE }
        addView(
            animationPanel,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.START
            }
        )
        interpolationPanel = InterpolationPanel(
            context = context,
            onSettingsChanged = { settings ->
                val target = animationPanel.activeInterpolationTarget()
                val objectId = scene.selectedObject()?.id
                if (target != null && objectId != null &&
                    animationEngine.setInterpolation(target.first, objectId, target.second, settings)
                ) {
                    glView.requestRender()
                    true
                } else {
                    Toast.makeText(context, "Select a keyframe for the selected object first.", Toast.LENGTH_SHORT).show()
                    false
                }
            },
            onClose = { interpolationPanel.visibility = View.GONE }
        ).apply { visibility = View.GONE }
        addView(interpolationPanel, LayoutParams(dp(252), LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, dp(58), dp(12), 0)
        })
        pathMotionPanel = PathMotionPanel(
            context = context,
            initialData = pathMotionStore.snapshot(),
            targetsProvider = { scene.allObjects().filter { it.type != SceneObjectType.GROUP && it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID } },
            selectedTargetProvider = { scene.selectedObject()?.takeIf { it.type != SceneObjectType.GROUP && it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID } },
            targetPositionProvider = { id ->
                scene.worldTransform(id)?.position
                    ?: scene.getObject(id)?.transform?.position
            },
            onProjectChanged = { data ->
                val saved = updatePathMotionProject(data)
                if (saved) {
                    // Path edits may change the owner's bind pose; recapture it before evaluation.
                    pathMotionRuntime.resetOwnerReferenceTransforms()
                    val frame = if (::animationPanel.isInitialized) {
                        animationPanel.activeTimelineSnapshot()?.currentFrame ?: 0
                    } else 0
                    pathMotionRuntime.applyFrame(frame)
                    glView.requestRender()
                }
                saved
            },
            contentHeightDp = 150,
            onClose = {
                // Closing the floating panel only hides its UI. Draw/Edit mode
                // remains active in the viewport until Done explicitly exits it.
                pathMotionPanel.visibility = View.GONE
            },
            onViewportModeChanged = { enabled, drawing ->
                pathViewportEditor.setActivePathId(pathMotionPanel.selectedPathId())
                pathViewportEditor.setEnabled(enabled)
                pathViewportEditor.setDrawing(drawing)
                glView.requestRender()
            }
        ).apply { visibility = View.GONE }
        val screenWidthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
        addView(pathMotionPanel, LayoutParams(dp(minOf(300, (screenWidthDp - 24).coerceAtLeast(180))), LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, dp(58), dp(12), 0)
        })
        bezierActionToolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.argb(225, 12, 18, 30))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0x665B6B82)
            }
            elevation = dp(14).toFloat()
            addView(ImageButton(context).apply {
                contentDescription = "Add Bezier"
                setImageResource(R.drawable.ic_bezier_confirm)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(22, 163, 74))
                }
                setOnClickListener {
                    if (pathViewportEditor.confirmPreview()) {
                        pathMotionPanel.setProjectData(pathMotionStore.snapshot())
                        glView.requestRender()
                    } else {
                        Toast.makeText(context, "Could not add the Bezier point.", Toast.LENGTH_SHORT).show()
                    }
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(4) })
            addView(ImageButton(context).apply {
                contentDescription = "Cancel Bezier placement"
                setImageResource(R.drawable.ic_bezier_cancel)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(71, 85, 105))
                }
                setOnClickListener {
                    pathViewportEditor.cancelPreview()
                    glView.requestRender()
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            visibility = View.GONE
        }
        addView(bezierActionToolbar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setMargins(0, dp(62), 0, 0)
        })
        refreshSelectionState()
    }

    private fun showInterpolationPanel() {
        val target = animationPanel.activeInterpolationTarget()
        val objectId = scene.selectedObject()?.id
        if (target == null || objectId == null) {
            Toast.makeText(context, "Select a State, object, and keyframe first.", Toast.LENGTH_SHORT).show()
            return
        }
        val current = animationEngine.interpolationSettings(target.first, objectId, target.second)
        if (current == null) {
            Toast.makeText(context, "Select an existing keyframe for this object first.", Toast.LENGTH_SHORT).show()
            return
        }
        val isApplied = animationEngine.hasExplicitInterpolation(target.first, objectId, target.second)
        interpolationPanel.setInterpolation(current, isApplied)
        interpolationPanel.visibility = View.VISIBLE
        interpolationPanel.bringToFront()
    }

    fun onResume() = glView.onResume()
    fun onPause() {
        if (::animationPanel.isInitialized) animationPanel.stopPlayback()
        glView.onPause()
    }

    /** Ask the Activity to launch Android's SAF create-document picker. */
    fun requestSaveProject(projectName: String) {
        if (!scene.renameProject(projectName)) {
            Toast.makeText(context, "Project name cannot be empty", Toast.LENGTH_SHORT).show()
            return
        }
        val safeName = scene.projectIdentity().name
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .ifBlank { "Untitled Project" }
        onSaveRequested("$safeName.${SceneProjectCodec.FILE_EXTENSION}")
    }

    /** Ask the Activity to launch Android's SAF open-document picker. */
    fun requestLoadProject() = onLoadRequested()

    /** Current project Path Motion data, exposed for the upcoming editor controls. */
    fun pathMotionProjectSnapshot(): PathMotionProjectData = pathMotionStore.snapshot()

    /** Replace Path Motion data only when every attachment targets an existing transformable scene object. */
    fun updatePathMotionProject(data: PathMotionProjectData): Boolean {
        val restored = pathMotionStore.restore(data, pathMotionTargetIds(scene.allObjects()))
        if (restored) {
            renderer.setPathMotionPaths(pathMotionStore.snapshot().paths)
            glView.requestRender()
        }
        return restored
    }

    private fun pathMotionTargetIds(objects: List<SceneObject>): Set<String> =
        objects.asSequence()
            .filter { it.type != SceneObjectType.GROUP && !(it.type == SceneObjectType.CAMERA && it.id == com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID) }
            .map { it.id }
            .toSet()

    private fun prunePathMotionAttachments() {
        val current = pathMotionStore.snapshot()
        val validIds = pathMotionTargetIds(scene.allObjects())
        val cleaned = current.copy(attachments = current.attachments.filter { it.targetId in validIds })
        if (cleaned != current) pathMotionStore.restore(cleaned, validIds)
    }

    private fun togglePathMotionPanel() {
        pathMotionPanel.visibility = if (pathMotionPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (pathMotionPanel.visibility == View.VISIBLE) pathMotionPanel.bringToFront()
    }

    /** A Camera Object owns its FPV; opening it never activates or replaces MainViewport's camera rig. */
    private fun enterCameraFpv(id: String) {
        val item = scene.getObject(id) ?: return
        if (item.type != SceneObjectType.CAMERA || item.cameraPerspective == null) return
        if (cameraFpvCameraId == id) return
        if (cameraFpvCameraId != null) exitCameraFpv()
        cameraFpvSavedVisibility = (0 until childCount).map { getChildAt(it) to getChildAt(it).visibility }
        cameraFpvPreviousComposition = selectedComposition
        selectedComposition = item.cameraPerspective.selectedComposition
        // Preserve the previously selected Shape as the orbit center before selecting the Camera.
        cameraFpvOrbitTargetId = scene.selectedObject()?.takeIf {
            it.id != id && it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP
        }?.id ?: lastNonCameraSelectionId?.takeIf { targetId ->
            scene.getObject(targetId)?.let { it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP } == true
        }
        cameraFpvCameraId = id
        scene.selectObject(id)
        setFpvOrbitTarget(id, cameraFpvOrbitTargetId)
        renderer.setFpvCameraId(id)
        cameraFpvSavedVisibility?.forEach { (child, _) ->
            if (child !== glView && child !== cameraFpvToolbar) child.visibility = View.GONE
        }
        glView.visibility = View.VISIBLE
        cameraFpvToolbar.visibility = View.VISIBLE
        glView.requestRender()
    }

    private fun exitCameraFpv() {
        renderer.setFpvCameraId(null)
        cameraFpvCameraId = null
        cameraFpvOrbitTargetId = null
        cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
        selectedComposition = cameraFpvPreviousComposition ?: CameraCompositionMode.FULL_LANDSCAPE
        cameraFpvPreviousComposition = null
        cameraFpvSavedVisibility?.forEach { (child, visibility) ->
            if (child !== cameraFpvToolbar) child.visibility = visibility
        }
        cameraFpvSavedVisibility = null
        cameraFpvToolbar.visibility = View.GONE
        refreshSelectionState()
        glView.requestRender()
    }

    private fun buildCameraFpvToolbar(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = roundedBackground(Color.argb(205, 12, 18, 30), 12)
        addView(GlossyIconView(context, GlossyIcon.SETTINGS, "Camera View Adjustment").apply {
            setOnClickListener {
                cameraSettingsExpanded = !cameraSettingsExpanded
                cameraSettingsScroll.visibility = if (cameraSettingsExpanded) View.VISIBLE else View.GONE
                if (cameraSettingsExpanded) refreshCameraSettingsPanel()
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(GlossyIconView(context, GlossyIcon.CLOSE, "Exit Camera FPV").apply {
            setOnClickListener { exitCameraFpv() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    /** Camera-only gestures: orbit, translation and pinch are deliberately separated. */
    private fun handleCameraFpvTouch(event: MotionEvent): Boolean {
        val id = cameraFpvCameraId ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cameraFpvLastX = event.x
                cameraFpvLastY = event.y
                cameraFpvGestureMoved = false
                cameraFpvMultiTouchGesture = false
                cameraFpvLastPinchDistance = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                cameraFpvGestureMoved = true
                cameraFpvMultiTouchGesture = true
                if (event.pointerCount >= 2) {
                    cameraFpvLastPinchDistance = kotlin.math.hypot(
                        event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)
                    )
                    cameraFpvLastMidX = (event.getX(0) + event.getX(1)) * 0.5f
                    cameraFpvLastMidY = (event.getY(0) + event.getY(1)) * 0.5f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val world = scene.worldTransform(id) ?: return true
                val perspective = scene.getObject(id)?.cameraPerspective ?: return true
                if (event.pointerCount >= 2) {
                    val distance = kotlin.math.hypot(
                        event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)
                    )
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    val panX = midX - cameraFpvLastMidX
                    val panY = midY - cameraFpvLastMidY

                    // Match MainViewport's two-finger workflow: pinch changes camera
                    // distance (dolly), while midpoint movement pans independently.
                    if (cameraFpvLastPinchDistance > 0f && distance > 0f) {
                        val zoomAmount = (cameraFpvLastPinchDistance - distance) * 0.0055f
                        dollyFpvCamera(id, perspective, zoomAmount)
                    }
                    if (kotlin.math.abs(panX) > 0.01f || kotlin.math.abs(panY) > 0.01f) {
                        panFpvCamera(id, panX, panY, perspective)
                    }
                    cameraFpvLastPinchDistance = distance
                    cameraFpvLastMidX = midX
                    cameraFpvLastMidY = midY
                    cameraFpvGestureMoved = true
                } else if (!cameraFpvMultiTouchGesture) {
                    val dx = event.x - cameraFpvLastX
                    val dy = event.y - cameraFpvLastY
                    if (kotlin.math.abs(dx) > 1f || kotlin.math.abs(dy) > 1f) {
                        cameraFpvGestureMoved = true
                    }
                    if (cameraFpvGestureMoved) {
                        // Use the exact same yaw/pitch orbit response as Internal PerspectiveView.
                        // Both swipe axes orbit the focal point; neither translates the Camera.
                        orbitFpvCamera(id, dx, dy, perspective)
                    }
                }
                cameraFpvLastX = event.x
                cameraFpvLastY = event.y
                glView.requestRender()
            }
            MotionEvent.ACTION_UP -> {
                if (!cameraFpvGestureMoved && !cameraFpvMultiTouchGesture) {
                    val hitId = renderer.pickObjectAtScreen(event.x, event.y)
                    if (hitId != null && hitId != id && scene.selectObject(hitId)) {
                        val hit = scene.getObject(hitId)
                        cameraFpvOrbitTargetId = hit?.takeIf {
                            it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP
                                && scene.isEffectivelyVisible(it.id)
                        }?.id
                        if (cameraFpvOrbitTargetId != null) lastNonCameraSelectionId = cameraFpvOrbitTargetId
                        setFpvOrbitTarget(id, cameraFpvOrbitTargetId)
                        sceneTree.refresh()
                        refreshSelectionState()
                    }
                }
                cameraFpvLastPinchDistance = 0f
                cameraFpvGestureMoved = false
                cameraFpvMultiTouchGesture = false
                glView.requestRender()
            }
            MotionEvent.ACTION_CANCEL -> {
                cameraFpvLastPinchDistance = 0f
                cameraFpvGestureMoved = false
                cameraFpvMultiTouchGesture = false
            }
        }
        return true
    }

    /**
     * The orbit center uses the same transformed mesh-bounds center as Internal
     * PerspectiveView. The active FPV Camera itself is never an orbit target.
     */
    private fun fpvOrbitBaseCenter(targetId: String?): com.crafts3d.ph.scene.Vector3 {
        val item = targetId?.let { scene.getObject(it) }?.takeIf {
            it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP &&
                scene.isEffectivelyVisible(it.id)
        } ?: return com.crafts3d.ph.scene.Vector3()

        val positions = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(generated.remaining()).also { generated.get(it) }
        }
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (index in positions.indices step 3) {
            if (index + 2 >= positions.size) break
            val x = positions[index]
            val y = positions[index + 1]
            val z = positions[index + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            minX = minOf(minX, x); minY = minOf(minY, y); minZ = minOf(minZ, z)
            maxX = maxOf(maxX, x); maxY = maxOf(maxY, y); maxZ = maxOf(maxZ, z)
        }
        if (!minX.isFinite() || !minY.isFinite() || !minZ.isFinite() ||
            !maxX.isFinite() || !maxY.isFinite() || !maxZ.isFinite()
        ) return scene.worldTransform(item.id)?.position ?: item.transform.position

        val localCenter = floatArrayOf((minX + maxX) * 0.5f, (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f, 1f)
        val worldMatrix = scene.worldMatrix(item.id) ?: return scene.worldTransform(item.id)?.position
            ?: item.transform.position
        val transformed = FloatArray(4)
        Matrix.multiplyMV(transformed, 0, worldMatrix, 0, localCenter, 0)
        if (transformed.any { !it.isFinite() } || kotlin.math.abs(transformed[3]) < 0.000001f) {
            return scene.worldTransform(item.id)?.position ?: item.transform.position
        }
        return com.crafts3d.ph.scene.Vector3(
            transformed[0] / transformed[3],
            transformed[1] / transformed[3],
            transformed[2] / transformed[3]
        )
    }

    /** Re-anchor the independent FPV Camera while preserving its relative viewing offset. */
    private fun setFpvOrbitTarget(id: String, targetId: String?) {
        val item = scene.getObject(id) ?: return
        val perspective = item.cameraPerspective ?: return
        val world = scene.worldTransform(id) ?: return
        val center = fpvOrbitBaseCenter(targetId)
        cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
        val shiftX = center.x - perspective.target.x
        val shiftY = center.y - perspective.target.y
        val shiftZ = center.z - perspective.target.z
        val position = world.position.copy(
            x = world.position.x + shiftX,
            y = world.position.y + shiftY,
            z = world.position.z + shiftZ
        )
        val distance = CameraOrbitMath.distance(position, center)
        val angles = CameraOrbitMath.angles(position, center)
        if (!scene.updateWorldPosition(id, position)) return
        scene.updateWorldRotation(id, CameraOrbitMath.lookRotationEuler(position, center))
        scene.updateCameraPerspective(id, perspective.copy(
            yaw = angles.yaw, pitch = angles.pitch, distance = distance, target = center
        ))
    }

    /** Orbit only this Added Camera using the same math and sensitivity as Camera3D.orbit(). */
    private fun orbitFpvCamera(
        id: String,
        deltaX: Float,
        deltaY: Float,
        perspective: com.crafts3d.ph.scene.CameraPerspectiveState
    ) {
        if (!deltaX.isFinite() || !deltaY.isFinite()) return
        val targetExists = cameraFpvOrbitTargetId?.let { targetId ->
            scene.getObject(targetId)?.let {
                it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP &&
                    scene.isEffectivelyVisible(it.id)
            } == true
        } ?: false
        if (!targetExists && cameraFpvOrbitTargetId != null) {
            cameraFpvOrbitTargetId = null
            cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
        }
        val baseCenter = fpvOrbitBaseCenter(cameraFpvOrbitTargetId)
        val center = com.crafts3d.ph.scene.Vector3(
            baseCenter.x + cameraFpvPanOffset.x,
            baseCenter.y + cameraFpvPanOffset.y,
            baseCenter.z + cameraFpvPanOffset.z
        )
        val world = scene.worldTransform(id) ?: return
        val distance = CameraOrbitMath.distance(world.position, center)
        val current = CameraOrbitMath.angles(world.position, center)
        val next = CameraOrbitMath.orbit(current.yaw, current.pitch, deltaX, deltaY)
        val position = CameraOrbitMath.position(center, next.yaw, next.pitch, distance)
        if (!scene.updateWorldPosition(id, position)) return
        if (!scene.updateWorldRotation(id, CameraOrbitMath.lookRotationEuler(position, center))) return
        scene.updateCameraPerspective(id, perspective.copy(
            yaw = next.yaw, pitch = next.pitch, distance = distance, target = center
        ))
    }

    /** Match Camera3D.pan(): translate both the focal point and Camera by one shared offset. */
    private fun panFpvCamera(
        id: String,
        deltaX: Float,
        deltaY: Float,
        perspective: com.crafts3d.ph.scene.CameraPerspectiveState
    ) {
        val world = scene.worldTransform(id) ?: return
        if (!deltaX.isFinite() || !deltaY.isFinite()) return
        val angles = CameraOrbitMath.angles(world.position, perspective.target)
        val distance = CameraOrbitMath.distance(world.position, perspective.target)
        val offset = CameraOrbitMath.panOffset(angles.yaw, angles.pitch, deltaX, deltaY, distance)
        val position = world.position.copy(
            x = world.position.x + offset.x,
            y = world.position.y + offset.y,
            z = world.position.z + offset.z
        )
        val target = com.crafts3d.ph.scene.Vector3(
            perspective.target.x + offset.x,
            perspective.target.y + offset.y,
            perspective.target.z + offset.z
        )
        if (!scene.updateWorldPosition(id, position)) return
        cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3(
            cameraFpvPanOffset.x + offset.x,
            cameraFpvPanOffset.y + offset.y,
            cameraFpvPanOffset.z + offset.z
        )
        scene.updateCameraPerspective(id, perspective.copy(target = target, distance = distance))
    }

    /** Match Camera3D.zoom(): change radius around the focal point, not FOV or camera aim. */
    private fun dollyFpvCamera(
        id: String,
        perspective: com.crafts3d.ph.scene.CameraPerspectiveState,
        zoomAmount: Float
    ) {
        val world = scene.worldTransform(id) ?: return
        if (!zoomAmount.isFinite()) return
        val distance = CameraOrbitMath.distance(world.position, perspective.target)
        val nextDistance = (distance * kotlin.math.exp(zoomAmount.toDouble()).toFloat())
            .coerceIn(0.0001f, 1_000_000f)
        val angles = CameraOrbitMath.angles(world.position, perspective.target)
        val position = CameraOrbitMath.position(perspective.target, angles.yaw, angles.pitch, nextDistance)
        if (!scene.updateWorldPosition(id, position)) return
        scene.updateWorldRotation(id, CameraOrbitMath.lookRotationEuler(position, perspective.target))
        scene.updateCameraPerspective(id, perspective.copy(
            yaw = angles.yaw, pitch = angles.pitch, distance = nextDistance
        ))
    }

    private fun buildCameraPerspectiveToolbar(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(GlossyIconView(context, GlossyIcon.CAMERA, "Camera List").apply {
            setOnClickListener {
                cameraListExpanded = !cameraListExpanded
                cameraListPanel.visibility = if (cameraListExpanded) View.VISIBLE else View.GONE
                if (cameraListExpanded) {
                    cameraSettingsScroll.visibility = View.GONE
                    cameraSettingsExpanded = false
                    projectMenu.visibility = View.GONE
                    shapeLibrary.visibility = View.GONE
                    sceneTree.visibility = View.GONE
                    transformInspector.visibility = View.GONE
                    refreshCameraListPanel()
                }
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(GlossyIconView(context, GlossyIcon.SUN, "Lights Panel").apply {
            setOnClickListener {
                lightsPanelExpanded = !lightsPanelExpanded
                lightsPanel.visibility = if (lightsPanelExpanded) View.VISIBLE else View.GONE
                if (lightsPanelExpanded) {
                    cameraListExpanded = false
                    cameraListPanel.visibility = View.GONE
                    cameraSettingsExpanded = false
                    cameraSettingsScroll.visibility = View.GONE
                    projectMenu.visibility = View.GONE
                    shapeLibrary.visibility = View.GONE
                    sceneTree.visibility = View.GONE
                    transformInspector.visibility = View.GONE
                    refreshLightsPanel()
                    manualRigSkinBinding = null
                }
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun buildLightsPanel(): ScrollView = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = roundedBackground(Color.argb(242, 17, 24, 38), 12)
        })
        refreshLightsPanel()
    }

    private fun refreshLightsPanel() {
        if (!::lightsPanel.isInitialized) return
        // Rebuilding the panel removes its EditTexts. Defer refresh while a numeric
        // field owns focus so every typed digit remains in the same live input.
        val focusedView = lightsPanel.findFocus()
        if (focusedView is EditText && focusedView.hasFocus()) return
        val content = lightsPanel.getChildAt(0) as? LinearLayout ?: return
        content.removeAllViews()
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "LIGHTS"
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, dp(28), 1f))
            addView(GlossyIconView(context, GlossyIcon.CLOSE, "Close Lights Panel").apply {
                setOnClickListener {
                    lightsPanelExpanded = false
                    lightsPanel.visibility = View.GONE
                }
            }, LinearLayout.LayoutParams(dp(32), dp(32)))
        }
        content.addView(heading)

        fun section(title: String, expanded: Boolean, onToggle: () -> Unit) {
            content.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(5), 0, dp(5), 0)
                background = roundedBackground(Color.rgb(34, 47, 64), 6)
                isClickable = true
                isFocusable = true
                setOnClickListener { onToggle() }
                addView(TextView(context).apply {
                    text = title
                    textSize = 11f
                    setTextColor(Color.WHITE)
                }, LinearLayout.LayoutParams(0, dp(32), 1f))
                addView(GlossyIconView(context, if (expanded) GlossyIcon.CHEVRON_DOWN else GlossyIcon.COLLAPSE, title),
                    LinearLayout.LayoutParams(dp(28), dp(28)))
            }, LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(5) })
        }

        val lightSnapshot = lightManager.allLights()
        val enabledRenderableLights = lightSnapshot.count { it.enabled && it.properties.isValid() }
        val renderedLightCount = enabledRenderableLights.coerceAtMost(Renderer3D.MAX_RENDER_LIGHTS)
        val overflowLightCount = (enabledRenderableLights - Renderer3D.MAX_RENDER_LIGHTS).coerceAtLeast(0)
        content.addView(TextView(context).apply {
            text = buildString {
                append("Renderer: $renderedLightCount/${Renderer3D.MAX_RENDER_LIGHTS} rendered  ·  Enabled: $enabledRenderableLights")
                if (overflowLightCount > 0) append("\\n$overflowLightCount enabled light(s) not rendered — selected enabled light is prioritized.")
            }
            textSize = 9f
            setTextColor(if (overflowLightCount > 0) Color.rgb(255, 190, 105) else Color.LTGRAY)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = roundedBackground(Color.rgb(27, 37, 51), 5)
        }, LinearLayout.LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        content.addView(TextView(context).apply {
            text = "Add Light"
            textSize = 10f
            setTextColor(Color.LTGRAY)
            setPadding(dp(4), dp(7), 0, dp(3))
        })
        val addRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addLightButton(label: String, type: LightType) {
            addRow.addView(TextView(context).apply {
                text = "+ $label"
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.rgb(42, 91, 132), 6)
                setOnClickListener {
                    val added = lightManager.tryAddLight(type)
                    if (added == null) {
                        Toast.makeText(context, "Maximum of 256 lights reached", Toast.LENGTH_SHORT).show()
                    } else {
                        scene.clearSelection()
                        glView.requestRender()
                        if (::sceneTree.isInitialized) sceneTree.refresh()
                    }
                    refreshLightsPanel()
                }
            }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(4) })
        }
        addLightButton("Directional", LightType.DIRECTIONAL)
        addLightButton("Point", LightType.POINT)
        addLightButton("Spot", LightType.SPOT)
        content.addView(addRow, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(4) })

        section("Light Properties", lightPropertiesSectionExpanded) {
            lightPropertiesSectionExpanded = !lightPropertiesSectionExpanded
            refreshLightsPanel()
        }
        if (lightPropertiesSectionExpanded) {
            val selected = lightManager.selectedLight()
            if (selected == null) {
                content.addView(TextView(context).apply {
                    text = "Select a light to view its properties."
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                })
            } else {
                content.addView(TextView(context).apply {
                    text = "${selected.name} · ${selected.type.name.lowercase().replaceFirstChar { it.uppercase() }}"
                    textSize = 10f
                    setTextColor(Color.WHITE)
                    setPadding(dp(4), dp(6), dp(4), 0)
                })

                content.addView(TextView(context).apply {
                    text = "Edit Transform  ·  Position / Rotation / Scale"
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.rgb(42, 91, 132), 6)
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Edit selected light transform"
                    setOnClickListener { showLightTransformDialog(selected) }
                }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(5) })

                val parentObject = selected.parentObjectId?.let { id -> scene.getObject(id) }
                content.addView(TextView(context).apply {
                    text = if (parentObject == null) "Parent: None (World Space)" else "Parent: ${parentObject.name}"
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(8), dp(4), dp(2))
                })
                val parentingRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                parentingRow.addView(TextView(context).apply {
                    text = if (selected.parentObjectId == null) "Attach to Object" else "Change Parent"
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.rgb(42, 91, 132), 6)
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val candidates = scene.allObjects().filter {
                            it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP
                        }
                        if (candidates.isEmpty()) {
                            Toast.makeText(context, "Add a scene object first.", Toast.LENGTH_SHORT).show()
                        } else {
                            val labels = candidates.map { "${it.name} · ${it.type.name.lowercase()}" }.toTypedArray()
                            android.app.AlertDialog.Builder(context)
                                .setTitle("Attach Light to Object")
                                .setItems(labels) { _, which ->
                                    val target = candidates[which]
                                    val attached = com.crafts3d.ph.scene.LightTransformResolver.attachPreservingWorld(
                                        selected, target.id, scene.allObjects()
                                    )
                                    if (attached != null && lightManager.updateLight(attached)) {
                                        Toast.makeText(context, "Attached to ${target.name} — world position preserved.", Toast.LENGTH_SHORT).show()
                                        refreshLightsPanel()
                                    } else {
                                        Toast.makeText(context, "Cannot attach without changing the light's world transform.", Toast.LENGTH_LONG).show()
                                    }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }
                }, LinearLayout.LayoutParams(0, dp(34), 1f))
                if (selected.parentObjectId != null) {
                    parentingRow.addView(TextView(context).apply {
                        text = "Detach"
                        textSize = 10f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.rgb(91, 65, 48), 6)
                        setPadding(dp(8), dp(7), dp(8), dp(7))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            val detached = com.crafts3d.ph.scene.LightTransformResolver.detachPreservingWorld(selected, scene.allObjects())
                            if (lightManager.updateLight(detached)) {
                                refreshLightsPanel()
                            }
                        }
                    }, LinearLayout.LayoutParams(dp(82), dp(34)).apply { leftMargin = dp(6) })
                }
                content.addView(parentingRow, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(5) })

                val matchingPresets = com.crafts3d.ph.scene.LightPreset.values()
                    .filter { it.lightType == selected.type }
                content.addView(TextView(context).apply {
                    text = "Presets"
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(7), 0, dp(3))
                })
                val presetRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                matchingPresets.forEach { preset ->
                    presetRow.addView(TextView(context).apply {
                        text = preset.displayName
                        textSize = 9f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        setPadding(dp(7), 0, dp(7), 0)
                        background = roundedBackground(Color.rgb(55, 82, 112), 6)
                        contentDescription = "Apply ${preset.displayName} light preset"
                        setOnClickListener {
                            val updated = preset.applyTo(selected)
                            if (updated != null && lightManager.updateLight(updated)) {
                                glView.requestRender()
                                refreshLightsPanel()
                                Toast.makeText(context, "${preset.displayName} preset applied", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Could not apply light preset", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                        marginEnd = dp(5)
                    })
                }
                content.addView(presetRow, LinearLayout.LayoutParams(-1, dp(34)))

                fun propertySlider(
                    label: String,
                    minValue: Float,
                    maxValue: Float,
                    step: Float,
                    currentValue: Float,
                    onChange: (Float) -> Unit
                ) {
                    val safeValue = currentValue.coerceIn(minValue, maxValue)
                    val sliderSteps = (((maxValue - minValue) / step) + 0.5f).toInt().coerceAtLeast(1)
                    val valueInput = EditText(context).apply {
                        setSingleLine(true)
                        setSelectAllOnFocus(true)
                        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                        inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                            android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or
                            android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                        textSize = 10f
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        setPadding(dp(2), 0, dp(2), 0)
                        background = roundedBackground(Color.rgb(37, 51, 68), 5)
                        setText(String.format(java.util.Locale.US, "%.2f", safeValue))
                        contentDescription = "$label numeric value"
                    }
                    val slider = SeekBar(context).apply {
                        max = sliderSteps
                        progress = (((safeValue - minValue) / step) + 0.5f).toInt().coerceIn(0, sliderSteps)
                    }
                    fun commitNumericValue() {
                        val parsed = valueInput.text.toString().trim().toFloatOrNull()
                        if (parsed == null || !parsed.isFinite()) {
                            valueInput.setText(String.format(java.util.Locale.US, "%.2f", safeValue))
                            return
                        }
                        val normalized = parsed.coerceIn(minValue, maxValue)
                        onChange(normalized)
                        slider.progress = (((normalized - minValue) / step) + 0.5f).toInt().coerceIn(0, sliderSteps)
                        valueInput.setText(String.format(java.util.Locale.US, "%.2f", normalized))
                        glView.requestRender()
                        post { refreshLightsPanel() }
                    }
                    valueInput.setOnFocusChangeListener { _, hasFocus ->
                        if (!hasFocus) commitNumericValue()
                    }
                    valueInput.setOnEditorActionListener { _, actionId, _ ->
                        if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                            actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO
                        ) {
                            commitNumericValue()
                            valueInput.clearFocus()
                            true
                        } else false
                    }
                    slider.isEnabled = true
                    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                            if (!fromUser) return
                            val next = (minValue + progress * step).coerceIn(minValue, maxValue)
                            onChange(next)
                            valueInput.setText(String.format(java.util.Locale.US, "%.2f", next))
                            glView.requestRender()
                        }
                        override fun onStartTrackingTouch(seekBar: SeekBar?) {
                            scene.beginHistoryTransaction()
                        }
                        override fun onStopTrackingTouch(seekBar: SeekBar?) {
                            scene.endHistoryTransaction()
                            refreshLightsPanel()
                        }
                    })
                    content.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(TextView(context).apply {
                            text = label
                            textSize = 10f
                            setTextColor(Color.LTGRAY)
                        }, LinearLayout.LayoutParams(dp(76), dp(34)))
                        addView(slider, LinearLayout.LayoutParams(0, dp(34), 1f))
                        addView(valueInput, LinearLayout.LayoutParams(dp(58), dp(30)).apply {
                            marginStart = dp(5)
                        })
                    }, LinearLayout.LayoutParams(-1, dp(36)))
                }

                content.addView(TextView(context).apply {
                    text = "Color"
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(5), 0, dp(2))
                })
                val colorRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                listOf(
                    Color.WHITE, Color.rgb(255, 224, 170), Color.rgb(255, 90, 70),
                    Color.rgb(80, 170, 255), Color.rgb(130, 255, 170), Color.rgb(190, 130, 255)
                ).forEach { color ->
                    colorRow.addView(TextView(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(5).toFloat()
                            setColor(color)
                            setStroke(dp(if (selected.properties.color == color) 3 else 1),
                                if (selected.properties.color == color) Color.WHITE else Color.DKGRAY)
                        }
                        contentDescription = "Set light color"
                        setOnClickListener {
                            lightManager.updateLight(selected.copy(
                                properties = selected.properties.copy(color = color)
                            ))
                            glView.requestRender()
                            refreshLightsPanel()
                        }
                    }, LinearLayout.LayoutParams(dp(27), dp(24)).apply { marginEnd = dp(6) })
                }
                colorRow.addView(TextView(context).apply {
                    text = "Custom RGB"
                    textSize = 9f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setPadding(dp(6), 0, dp(6), 0)
                    background = roundedBackground(Color.rgb(55, 82, 112), 5)
                    contentDescription = "Choose custom RGB light color"
                    setOnClickListener {
                        var red = Color.red(selected.properties.color)
                        var green = Color.green(selected.properties.color)
                        var blue = Color.blue(selected.properties.color)
                        val editor = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(18), dp(8), dp(18), dp(4))
                        }
                        val preview = TextView(context).apply {
                            gravity = Gravity.CENTER
                            textSize = 12f
                            setTextColor(Color.WHITE)
                            setPadding(dp(8), dp(8), dp(8), dp(8))
                        }
                        fun updatePreview() {
                            val color = Color.rgb(red, green, blue)
                            preview.text = "#%02X%02X%02X".format(red, green, blue)
                            preview.background = roundedBackground(color, 7)
                        }
                        editor.addView(preview, LinearLayout.LayoutParams(-1, dp(42)).apply {
                            bottomMargin = dp(8)
                        })
                        fun addChannel(label: String, initial: Int, update: (Int) -> Unit) {
                            val valueLabel = TextView(context).apply {
                                text = initial.toString()
                                textSize = 10f
                                setTextColor(Color.WHITE)
                                gravity = Gravity.CENTER
                            }
                            editor.addView(LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                addView(TextView(context).apply {
                                    text = label
                                    textSize = 11f
                                    setTextColor(Color.LTGRAY)
                                }, LinearLayout.LayoutParams(dp(30), dp(36)))
                                addView(SeekBar(context).apply {
                                    max = 255
                                    progress = initial
                                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                                        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                                            if (!fromUser) return
                                            update(progress)
                                            valueLabel.text = progress.toString()
                                            updatePreview()
                                        }
                                        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                                        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                                    })
                                }, LinearLayout.LayoutParams(0, dp(36), 1f))
                                addView(valueLabel, LinearLayout.LayoutParams(dp(34), dp(36)))
                            })
                        }
                        addChannel("R", red) { red = it }
                        addChannel("G", green) { green = it }
                        addChannel("B", blue) { blue = it }
                        updatePreview()
                        android.app.AlertDialog.Builder(context)
                            .setTitle("Custom RGB Color")
                            .setView(editor)
                            .setPositiveButton("Apply") { _, _ ->
                                lightManager.updateLight(selected.copy(
                                    properties = selected.properties.copy(color = Color.rgb(red, green, blue))
                                ))
                                glView.requestRender()
                                refreshLightsPanel()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }, LinearLayout.LayoutParams(dp(76), dp(26)).apply { marginStart = dp(2) })
                content.addView(colorRow, LinearLayout.LayoutParams(-1, dp(30)))

                propertySlider(
                    "Intensity", 0f, 100f, 0.1f, selected.properties.intensity
                ) { value ->
                    lightManager.updateLight(selected.copy(
                        properties = selected.properties.copy(intensity = value)
                    ))
                }

                if (selected.type != LightType.DIRECTIONAL) {
                    propertySlider(
                        "Range", 0.01f, 100f, 0.01f, selected.properties.range.coerceIn(0.01f, 100f)
                    ) { value ->
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(range = value)
                        ))
                    }
                }

                if (selected.type == LightType.SPOT) {
                    propertySlider(
                        "Inner Cone", 0f, 89f, 0.1f, selected.properties.innerConeDegrees
                    ) { value ->
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(
                                innerConeDegrees = value,
                                outerConeDegrees = selected.properties.outerConeDegrees.coerceAtLeast(value)
                            )
                        ))
                    }
                    propertySlider(
                        "Outer Cone", selected.properties.innerConeDegrees, 89.9f, 0.1f,
                        selected.properties.outerConeDegrees
                    ) { value ->
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(
                                outerConeDegrees = value.coerceAtLeast(selected.properties.innerConeDegrees)
                            )
                        ))
                    }
                }

                content.addView(TextView(context).apply {
                    text = "Note: One shadow-casting light per type is rendered at a time."
                    textSize = 9f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(2), dp(4), dp(2), dp(4))
                }, LinearLayout.LayoutParams(-1, LayoutParams.WRAP_CONTENT))

                val shadowToggle = TextView(context).apply {
                    text = if (selected.properties.castShadows) "Cast Shadows: ON" else "Cast Shadows: OFF"
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = roundedBackground(
                        if (selected.properties.castShadows) Color.rgb(42, 91, 68) else Color.rgb(75, 65, 58), 6
                    )
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Toggle shadows for selected light"
                    setOnClickListener {
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(castShadows = !selected.properties.castShadows)
                        ))
                        glView.requestRender()
                        refreshLightsPanel()
                    }
                }
                content.addView(shadowToggle, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(8) })

                propertySlider(
                    "Shadow Softness", 0f, 4f, 0.1f, selected.properties.shadowSoftness
                ) { value ->
                    lightManager.updateLight(selected.copy(
                        properties = selected.properties.copy(shadowSoftness = value)
                    ))
                }
                propertySlider(
                    "Shadow Bias", 0.001f, 0.05f, 0.001f, selected.properties.shadowBias
                ) { value ->
                    lightManager.updateLight(selected.copy(
                        properties = selected.properties.copy(shadowBias = value)
                    ))
                }

                val qualityRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply {
                        text = "Shadow Quality"
                        textSize = 10f
                        setTextColor(Color.LTGRAY)
                    }, LinearLayout.LayoutParams(dp(76), dp(34)))
                    addView(TextView(context).apply {
                        text = selected.properties.shadowQuality.name.lowercase().replaceFirstChar { it.uppercase() }
                        textSize = 10f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.rgb(55, 82, 112), 6)
                        setPadding(dp(8), dp(5), dp(8), dp(5))
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Choose shadow map quality"
                        setOnClickListener {
                            val options = com.crafts3d.ph.scene.ShadowQuality.values()
                            android.app.AlertDialog.Builder(context)
                                .setTitle("Shadow Quality")
                                .setItems(options.map { "${it.name.lowercase().replaceFirstChar { ch -> ch.uppercase() }} · ${it.resolution}px" }.toTypedArray()) { _, which ->
                                    lightManager.updateLight(selected.copy(
                                        properties = selected.properties.copy(shadowQuality = options[which])
                                    ))
                                    glView.requestRender()
                                    refreshLightsPanel()
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }, LinearLayout.LayoutParams(0, dp(30), 1f))
                }
                content.addView(qualityRow, LinearLayout.LayoutParams(-1, dp(36)))
            }
        }
    }

    private fun showLightTransformDialog(light: com.crafts3d.ph.scene.SceneLight) {
        val original = light.transform
        val fields = linkedMapOf<String, EditText>()
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }

        fun addVectorSection(title: String, values: com.crafts3d.ph.scene.Vector3, prefix: String) {
            form.addView(TextView(context).apply {
                text = title
                textSize = 12f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, dp(7), 0, dp(3))
            })
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            listOf("X" to values.x, "Y" to values.y, "Z" to values.z).forEach { (axis, value) ->
                val key = "$prefix$axis"
                val input = EditText(context).apply {
                    setSingleLine(true)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                        android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or
                        android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setText(value.toString())
                    hint = axis
                    contentDescription = "$title $axis"
                }
                fields[key] = input
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply {
                        text = axis
                        textSize = 9f
                        gravity = Gravity.CENTER
                        setTextColor(Color.LTGRAY)
                    })
                    addView(input, LinearLayout.LayoutParams(-1, dp(42)))
                }, LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                    if (axis != "Z") marginEnd = dp(7)
                })
            }
            form.addView(row)
        }

        addVectorSection("Position", original.position, "p")
        addVectorSection("Rotation (degrees)", original.rotation, "r")
        addVectorSection("Scale (positive values)", original.scale, "s")

        val dialog = android.app.AlertDialog.Builder(context)
            .setTitle("Light Transform · ${light.name}")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                fun read(key: String): Float? = fields[key]?.text?.toString()?.trim()
                    ?.toFloatOrNull()?.takeIf { it.isFinite() }
                val values = listOf("pX", "pY", "pZ", "rX", "rY", "rZ", "sX", "sY", "sZ")
                    .map { read(it) }
                if (values.any { it == null }) {
                    Toast.makeText(context, "Enter a valid number in every field.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val v = values.filterNotNull()
                if (v[6] <= 0f || v[7] <= 0f || v[8] <= 0f) {
                    Toast.makeText(context, "Scale values must be greater than zero.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val nextTransform = original.copy(
                    position = com.crafts3d.ph.scene.Vector3(v[0], v[1], v[2]),
                    rotation = com.crafts3d.ph.scene.Vector3(v[3], v[4], v[5]),
                    scale = com.crafts3d.ph.scene.Vector3(v[6], v[7], v[8])
                )
                if (!lightManager.updateLight(light.copy(transform = nextTransform))) {
                    Toast.makeText(context, "Could not apply light transform.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                glView.requestRender()
                refreshLightsPanel()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun lightsPanelParams() = LayoutParams(dp(248), dp(280)).apply {
        gravity = Gravity.TOP or Gravity.END
        setMargins(0, dp(104), dp(12), 0)
    }

    private fun buildCameraListPanel(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), dp(5), dp(6), dp(5))
        background = roundedBackground(Color.argb(238, 17, 24, 38), 10)
        addView(TextView(context).apply {
            text = "CAMERAS"
            setTextColor(Color.WHITE)
            textSize = 10f
        }, LinearLayout.LayoutParams(-1, dp(20)))
        refreshCameraListPanel()
    }

    private fun refreshCameraListPanel() {
        if (!::cameraListPanel.isInitialized) return
        while (cameraListPanel.childCount > 1) cameraListPanel.removeViewAt(1)
        val addCameraAction = {
            val added = scene.performHistoryAction {
                scene.addCamera()?.also { scene.selectObject(it.id) }
            }
            if (added != null) {
                // The new Camera is a real Scene object and becomes selected for placement.
                sceneTree.refresh()
                refreshSelectionState()
                refreshCameraListPanel()
            } else {
                Toast.makeText(context, "Could not add Camera", Toast.LENGTH_SHORT).show()
            }
        }
        val add = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Add Camera"
            isClickable = true
            isFocusable = true
            setOnClickListener { addCameraAction() }
            addView(GlossyIconView(context, GlossyIcon.CAMERA, "Add Camera").apply {
                setOnClickListener { addCameraAction() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(TextView(context).apply {
                text = "+"
                textSize = 16f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = roundedBackground(Color.rgb(35, 118, 190), 7)
                setOnClickListener { addCameraAction() }
            }, LinearLayout.LayoutParams(dp(24), dp(28)).apply {
                marginStart = dp(3)
            })
        }
        cameraListPanel.addView(add, LinearLayout.LayoutParams(-1, dp(38)))
        scene.allObjects()
            .filter {
                it.type == SceneObjectType.CAMERA &&
                    it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            }
            .forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val isDefaultCamera = item.id == com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            val name = TextView(context).apply {
                text = (if (item.id == scene.activeCameraId()) "● " else "○ ") + item.name
                setTextColor(if (item.id == scene.activeCameraId()) Color.rgb(110, 195, 255) else Color.WHITE)
                textSize = 11f
                setOnClickListener {
                    scene.selectObject(item.id)
                    sceneTree.refresh()
                    refreshSelectionState()
                    refreshCameraListPanel()
                }
            }
            row.addView(name, LinearLayout.LayoutParams(0, dp(40), 1f))
            // Added cameras get scalable SVG visibility and delete controls.
            // The permanent Default Camera is protected from both actions.
            if (!isDefaultCamera) {
                val eyeMarkup = if (item.visible) {
                    com.crafts3d.ph.ui.CameraListSvgIconView.EYE_VISIBLE
                } else {
                    com.crafts3d.ph.ui.CameraListSvgIconView.EYE_HIDDEN
                }
                val eye = com.crafts3d.ph.ui.CameraListSvgIconView(
                    context,
                    eyeMarkup,
                    if (item.visible) "Hide ${item.name}" else "Show ${item.name}"
                ).apply {
                    setOnClickListener {
                        if (cameraFpvCameraId == item.id && item.visible) exitCameraFpv()
                        if (scene.performHistoryAction { scene.toggleVisibility(item.id) }) {
                            sceneTree.refresh()
                            refreshSelectionState()
                            refreshCameraListPanel()
                            glView.requestRender()
                        }
                    }
                }
                row.addView(eye, LinearLayout.LayoutParams(dp(44), dp(44)))

                val delete = com.crafts3d.ph.ui.CameraListSvgIconView(
                    context,
                    com.crafts3d.ph.ui.CameraListSvgIconView.DELETE,
                    "Delete ${item.name}"
                ).apply {
                    setOnClickListener {
                        android.app.AlertDialog.Builder(context)
                            .setTitle("Delete Camera")
                            .setMessage("Delete \"${item.name}\"? This cannot be undone.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                if (cameraFpvCameraId == item.id) exitCameraFpv()
                                if (scene.performHistoryAction { scene.removeObject(item.id) } != null) {
                                    animationEngine.removeTracksForMissingObjects(scene.allObjects().map { it.id }.toSet())
                                    lastActiveCameraId = scene.activeCameraId()
                                    sceneTree.refresh()
                                    refreshSelectionState()
                                    refreshCameraListPanel()
                                    glView.requestRender()
                                    Toast.makeText(context, "Camera deleted", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Camera could not be deleted", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .show()
                    }
                }
                row.addView(delete, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            cameraListPanel.addView(row)
        }
    }

    private fun buildCameraSettingsPanel(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = roundedBackground(Color.argb(240, 17, 24, 38), 12)
        refreshCameraSettingsPanel()
    }

    private fun refreshCameraSettingsPanel() {
        if (!::cameraSettingsPanel.isInitialized) return
        cameraSettingsPanel.removeAllViews()
        val heading = TextView(context).apply {
            text = "CAMERA VIEW ADJUSTMENT"
            setTextColor(Color.WHITE)
            textSize = 11f
        }
        cameraSettingsPanel.addView(heading)
        val modes = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun modeButton(mode: CameraCompositionMode, label: String) {
            val button = TextView(context).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = roundedBackground(
                    if (selectedComposition == mode) Color.rgb(40, 93, 140) else Color.rgb(35, 45, 60), 7
                )
                setOnClickListener {
                    selectedComposition = mode
                    applySelectedComposition()
                    refreshCameraSettingsPanel()
                }
            }
            modes.addView(button, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        }
        modeButton(CameraCompositionMode.LANDSCAPE, "Landscape 16:9")
        modeButton(CameraCompositionMode.PORTRAIT, "Portrait 9:16")
        cameraSettingsPanel.addView(modes)
        val state = activeCameraPerspective() ?: return
        val profile = if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        addCameraAdjustmentSlider("Position X", -100, 100, (profile.positionX * 10f).toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(positionX = v / 10f), refreshPanel = false)
        }
        addCameraAdjustmentSlider("Position Y", -100, 100, (profile.positionY * 10f).toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(positionY = v / 10f), refreshPanel = false)
        }
        addCameraAdjustmentSlider("Zoom", 25, 400, (profile.zoom * 100f).toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(zoom = v / 100f), refreshPanel = false)
        }
        addCameraAdjustmentSlider("Field of View", 10, 120, profile.fieldOfView.toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(fieldOfView = v.toFloat()), refreshPanel = false)
        }
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: String, onClick: () -> Unit) {
            val button = TextView(context).apply {
                text = label; gravity = Gravity.CENTER; textSize = 10f; setTextColor(Color.WHITE)
                background = roundedBackground(Color.rgb(42, 55, 72), 7)
                setOnClickListener { onClick() }
            }
            actions.addView(button, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        }
        action("Center") { updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(positionX = 0f, positionY = 0f)) }
        action("Fit Subject") {
            val selected = scene.selectedObject()?.takeIf { it.type != SceneObjectType.CAMERA }
            val world = selected?.let { scene.worldTransform(it.id) }
            if (world != null) {
                val base = activeCameraPerspective() ?: return@action
                val currentProfile = selectedCompositionProfile() ?: profile
                val radius = maxOf(
                    kotlin.math.abs(world.scale.x),
                    kotlin.math.abs(world.scale.y),
                    kotlin.math.abs(world.scale.z),
                    0.5f
                )
                val halfFov = Math.toRadians(currentProfile.fieldOfView.toDouble() * 0.5)
                val fitDistance = (radius / kotlin.math.tan(halfFov) * 1.35).toFloat().coerceAtLeast(0.01f)
                val fitZoom = (base.distance / fitDistance).coerceIn(0.25f, 4f)
                updateSelectedProfile(currentProfile.copy(
                    positionX = (world.position.x - base.target.x).coerceIn(-10f, 10f),
                    positionY = (world.position.y - base.target.y).coerceIn(-10f, 10f),
                    zoom = fitZoom
                ))
            }
        }
        action("Reset") { updateSelectedProfile(CameraCompositionProfile()) }
        cameraSettingsPanel.addView(actions)
    }

    private fun addCameraAdjustmentSlider(label: String, min: Int, max: Int, initial: Int, changed: (Int) -> Unit) {
        val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(context).apply {
            text = "$label: $initial"
            setTextColor(Color.LTGRAY)
            textSize = 10f
        }
        row.addView(title)
        val slider = SeekBar(context).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, this.max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = min + progress
                    title.text = "$label: $value"
                    if (fromUser) changed(value)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        row.addView(slider)
        cameraSettingsPanel.addView(row)
    }

    private fun activeCameraPerspective() =
        (cameraFpvCameraId ?: scene.activeCameraId())?.let { scene.getObject(it)?.cameraPerspective }

    private fun selectedCompositionProfile(): CameraCompositionProfile? {
        val state = activeCameraPerspective() ?: return null
        return if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
    }

    private fun updateSelectedProfile(profile: CameraCompositionProfile, refreshPanel: Boolean = true) {
        val id = cameraFpvCameraId ?: scene.activeCameraId() ?: return
        val current = scene.getObject(id)?.cameraPerspective ?: return
        val previousProfile = if (selectedComposition != CameraCompositionMode.PORTRAIT) current.landscapeProfile else current.portraitProfile
        val next = if (selectedComposition != CameraCompositionMode.PORTRAIT)
            current.copy(landscapeProfile = profile, selectedComposition = selectedComposition, fieldOfView = (profile.fieldOfView * previousProfile.zoom / profile.zoom).coerceIn(10f, 120f))
        else current.copy(portraitProfile = profile, selectedComposition = selectedComposition, fieldOfView = (profile.fieldOfView * previousProfile.zoom / profile.zoom).coerceIn(10f, 120f))
        scene.updateCameraPerspective(id, next)
        if (cameraFpvCameraId != null) {
            val world = scene.worldTransform(id)
            if (world != null) {
                val yaw = Math.toRadians(world.rotation.y.toDouble())
                val dx = profile.positionX - previousProfile.positionX
                val dy = profile.positionY - previousProfile.positionY
                scene.updateWorldPosition(id, world.position.copy(
                    x = world.position.x + kotlin.math.cos(yaw).toFloat() * dx - kotlin.math.sin(yaw).toFloat() * dy,
                    y = world.position.y + dy,
                    z = world.position.z - kotlin.math.sin(yaw).toFloat() * dx
                ))
            }
        } else {
            val view = camera.snapshot()
            camera.restore(view.copy(
                targetX = view.targetX + profile.positionX - previousProfile.positionX,
                targetY = view.targetY + profile.positionY - previousProfile.positionY,
                distance = (view.distance * previousProfile.zoom / profile.zoom).coerceIn(0.0001f, 1_000_000f),
                fieldOfView = profile.fieldOfView
            ))
        }
        if (refreshPanel) refreshCameraSettingsPanel()
    }

    private fun applySelectedComposition() {
        val state = activeCameraPerspective() ?: return
        val previousMode = state.selectedComposition
        val previous = if (previousMode != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        val profile = if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        val targetId = cameraFpvCameraId ?: scene.activeCameraId() ?: return
        val nextState = state.copy(selectedComposition = selectedComposition, fieldOfView = (profile.fieldOfView * previous.zoom / profile.zoom).coerceIn(10f, 120f))
        scene.updateCameraPerspective(targetId, nextState)
        if (cameraFpvCameraId != null) {
            val world = scene.worldTransform(targetId)
            if (world != null) {
                val yaw = Math.toRadians(world.rotation.y.toDouble())
                val dx = profile.positionX - previous.positionX
                val dy = profile.positionY - previous.positionY
                scene.updateWorldPosition(targetId, world.position.copy(
                    x = world.position.x + kotlin.math.cos(yaw).toFloat() * dx - kotlin.math.sin(yaw).toFloat() * dy,
                    y = world.position.y + dy,
                    z = world.position.z - kotlin.math.sin(yaw).toFloat() * dx
                ))
            }
        } else {
            val view = camera.snapshot()
            camera.restore(view.copy(
                targetX = view.targetX - previous.positionX + profile.positionX,
                targetY = view.targetY - previous.positionY + profile.positionY,
                distance = (view.distance * previous.zoom / profile.zoom).coerceIn(0.0001f, 1_000_000f),
                fieldOfView = profile.fieldOfView
            ))
            renderer.setCompositionMode(selectedComposition)
            cameraInput.setCompositionMode(selectedComposition)
        }
    }

    private fun cameraListPanelParams() = LayoutParams(dp(188), LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.END
        setMargins(0, dp(104), dp(12), 0)
    }
    private fun cameraSettingsPanelParams() = LayoutParams(dp(286), dp(236)).apply {
        gravity = Gravity.TOP or Gravity.END
        setMargins(0, dp(104), dp(12), 0)
    }
    /** Copy the current viewport rig into the Active Camera's persisted scene data. */
    private fun syncActiveCameraPerspectiveToScene() {
        val id = scene.activeCameraId() ?: return
        val view = camera.snapshot()
        val current = scene.getObject(id)?.cameraPerspective ?: return
        val profile = if (current.selectedComposition != CameraCompositionMode.PORTRAIT) current.landscapeProfile else current.portraitProfile
        scene.updateCameraPerspective(
            id,
            current.copy(
                yaw = view.yaw,
                pitch = view.pitch,
                distance = (view.distance * profile.zoom).coerceIn(0.0001f, 1_000_000f),
                target = com.crafts3d.ph.scene.Vector3(
                    view.targetX - profile.positionX,
                    view.targetY - profile.positionY,
                    view.targetZ
                )
            )
        )
    }

    /** Restore the viewport rig from the Active Camera after project load or a camera switch. */
    private fun restoreActiveCameraPerspectiveFromScene() {
        val state = scene.activeCameraId()?.let { scene.getObject(it)?.cameraPerspective } ?: return
        selectedComposition = state.selectedComposition
        renderer.setCompositionMode(selectedComposition)
        cameraInput.setCompositionMode(selectedComposition)
        val profile = if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        camera.restore(
            com.crafts3d.ph.engine.CameraSnapshot(
                yaw = state.yaw,
                pitch = state.pitch,
                distance = (state.distance / profile.zoom).coerceIn(0.0001f, 1_000_000f),
                targetX = state.target.x + profile.positionX,
                targetY = state.target.y + profile.positionY,
                targetZ = state.target.z,
                fieldOfView = profile.fieldOfView
            )
        )
        if (::cameraSettingsPanel.isInitialized && cameraSettingsExpanded) refreshCameraSettingsPanel()
    }

    /** Serialize a stable scene snapshot and write it to the selected SAF URI. */
    fun saveProjectTo(uri: Uri, resolver: ContentResolver) {
        val identity = scene.projectIdentity()
        syncActiveCameraPerspectiveToScene()
        val snapshot = scene.allObjects()
        val timeline = if (::animationPanel.isInitialized) animationPanel.activeTimelineSnapshot() else null
        val animationData = AnimationProjectData(
            states = animationEngine.snapshots(),
            activeStateId = timeline?.stateId,
            activeFrame = timeline?.currentFrame
        )
        val pathMotionData = pathMotionStore.snapshot()
        val payload = runCatching {
            SceneProjectCodec.encode(identity, snapshot, scene.activeCameraId(), animationData, pathMotionData, lightManager.allLights(), lightManager.selectedLightId(), manualRigSession.snapshot())
        }
            .getOrElse {
                Toast.makeText(context, "Could not prepare project file", Toast.LENGTH_LONG).show()
                return
            }
        Thread {
            val result = runCatching {
                val output = resolver.openOutputStream(uri, "wt")
                    ?: error("Unable to open destination")
                output.bufferedWriter(Charsets.UTF_8).use { it.write(payload) }
            }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    context,
                    if (result.isSuccess) "Project saved" else "Save failed",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    /** Decode and validate completely before replacing the live scene. */
    fun loadProjectFrom(uri: Uri, resolver: ContentResolver) {
        Thread {
            val decoded = runCatching {
                val input = resolver.openInputStream(uri) ?: error("Unable to open project")
                val source = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                SceneProjectCodec.decode(source) ?: error("Invalid or unsupported Crafts3D project")
            }
            Handler(Looper.getMainLooper()).post {
                val document = decoded.getOrNull()
                val previousIdentity = scene.projectIdentity()
                val previousObjects = scene.allObjects()
                val previousActiveCameraId = scene.activeCameraId()
                val previousAnimation = animationEngine.snapshots()
                val previousPathMotion = pathMotionStore.snapshot()
                val previousLights = lightManager.allLights()
                val previousSelectedLightId = lightManager.selectedLightId()
                val previousManualRig = manualRigSession.snapshot()
                val previousPathMotionTargetIds = pathMotionTargetIds(previousObjects)
                val incomingPathMotionTargetIds = document?.let { pathMotionTargetIds(it.objects) }.orEmpty()
                val animationPayloadValid = document != null &&
                    animationEngine.canRestoreSnapshots(document.animation.states)
                val pathMotionPayloadValid = document != null &&
                    pathMotionStore.canRestore(document.pathMotion, incomingPathMotionTargetIds)
                val sceneReplaced = animationPayloadValid && pathMotionPayloadValid &&
                    scene.replaceScene(document!!.identity, document.objects, document.activeCameraId)
                val animationRestored = sceneReplaced &&
                    animationEngine.restoreSnapshots(document!!.animation.states)
                val pathMotionRestored = sceneReplaced && animationRestored &&
                    pathMotionStore.restore(document!!.pathMotion, incomingPathMotionTargetIds)
                val lightsRestored = sceneReplaced &&
                    lightManager.restoreLights(document!!.lights, document.selectedLightId)
                val restored = sceneReplaced && animationRestored && pathMotionRestored && lightsRestored && manualRigSession.setRig(document!!.manualRig)
                if (sceneReplaced && !restored) {
                    // Roll back all project data owners if any restore step unexpectedly fails.
                    scene.replaceScene(previousIdentity, previousObjects, previousActiveCameraId)
                    animationEngine.restoreSnapshots(previousAnimation)
                    pathMotionStore.restore(previousPathMotion, previousPathMotionTargetIds)
                    lightManager.restoreLights(previousLights, previousSelectedLightId)
                    manualRigSession.setRig(previousManualRig)
                }
                // Keep the GL renderer aligned with either the newly loaded project or rollback state.
                renderer.setPathMotionPaths(pathMotionStore.snapshot().paths)
                glView.requestRender()
                if (restored) {
                    scene.ensureDefaultCamera()
                    scene.activateCamera(
                        document!!.activeCameraId ?: com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
                    )
                    if (::animationPanel.isInitialized) {
                        animationPanel.restoreAnimationStates(
                            document.animation.states,
                            document.animation.activeStateId,
                            document.animation.activeFrame
                        )
                    }
                    if (::pathMotionPanel.isInitialized) {
                        pathMotionPanel.setProjectData(pathMotionStore.snapshot())
                    }
                    refreshLightsPanel()
                    // Loading project camera metadata does not switch the original MainViewport.
                    lastActiveCameraId = scene.activeCameraId()
                    projectNameInput.setText(document.identity.name)
                    refreshSelectionState()
                }
                Toast.makeText(
                    context,
                    if (restored) "Project loaded" else "Load failed — current scene was kept",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }


    private fun buildProjectMenuPanel(): LinearLayout {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = roundedBackground(Color.argb(235, 17, 24, 38), 12)
        }

        val settingsHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        settingsHeader.addView(TextView(context).apply {
            text = "Settings"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        settingsHeader.addView(projectActionButton("×", "Close Settings") {
            panel.visibility = View.GONE
        }, LinearLayout.LayoutParams(dp(32), dp(32)))
        panel.addView(settingsHeader)

        val sectionHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sectionHeader.addView(TextView(context).apply {
            text = "Save & Import"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        val saveLoadContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val collapseButton = TextView(context).apply {
            text = "⌄"
            contentDescription = "Collapse Save & Import"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(5), 0, dp(5), 0)
            minWidth = dp(28)
            minHeight = dp(28)
            background = roundedBackground(Color.argb(205, 28, 39, 58), 7)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val expanded = saveLoadContent.visibility != View.VISIBLE
                saveLoadContent.visibility = if (expanded) View.VISIBLE else View.GONE
                text = if (expanded) "⌄" else "⌃"
                contentDescription = if (expanded) "Collapse Save & Import" else "Expand Save & Import"
            }
        }
        sectionHeader.addView(collapseButton, LinearLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT, dp(28)
        ))
        panel.addView(sectionHeader)

        saveLoadContent.addView(TextView(context).apply {
            text = "Save or Create Project"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(6))
        })

        val saveRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        projectNameInput = EditText(context).apply {
            setSingleLine(true)
            setText("Untitled Project")
            hint = "Project Name"
            setHintTextColor(Color.LTGRAY)
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(8), 0, dp(8), 0)
            background = roundedBackground(Color.argb(180, 9, 13, 22), 8)
        }
        saveRow.addView(projectNameInput, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
            marginEnd = dp(6)
        })
        saveRow.addView(projectActionButton("↓", "Save project") {
            requestSaveProject(projectNameInput.text?.toString().orEmpty())
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        saveLoadContent.addView(saveRow)

        val importLabel = TextView(context).apply {
            text = "Import Project"
            contentDescription = "Import Project"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = roundedBackground(Color.argb(205, 28, 39, 58), 8)
            isClickable = true
            isFocusable = true
            setOnClickListener { requestLoadProject() }
        }
        saveLoadContent.addView(importLabel, LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        panel.addView(saveLoadContent)
        return panel
    }

    private fun projectMenuIcon(): View =
        GlossyIconView(context, GlossyIcon.SETTINGS, "Settings").apply {
            setOnClickListener {
                val opening = projectMenu.visibility != View.VISIBLE
                projectMenu.visibility = if (opening) View.VISIBLE else View.GONE
                if (opening) {
                    sceneTree.visibility = View.GONE
                    transformInspector.visibility = View.GONE
                    shapeLibrary.visibility = View.GONE
                }
            }
            layoutParams = projectMenuIconParams()
        }

    private fun projectActionButton(label: String, description: String, action: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            contentDescription = description
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = if (label == "LOAD PROJECT") 11f else 19f
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = roundedBackground(Color.argb(205, 28, 39, 58), 9)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun buildTransformToolbar(): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = roundedBackground(Color.argb(190, 17, 24, 38), 14)
        }
        transformMenu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        transformMenu.addView(iconButton("↖", "Select tool") {
            renderer.setTransformMode(TransformMode.SELECT)
            cameraInput.setTransformMode(TransformMode.SELECT)
            lightInput.setTransformMode(TransformMode.SELECT)
        }, toolParams())
        transformMenu.addView(iconButton("⊕", "Global axis") {
            setAxisMode(true)
        }, toolParams())
        transformMenu.addView(iconButton("◇", "Local axis") {
            setAxisMode(false)
        }, toolParams())
        transformMenu.addView(iconButton("↔", "Move tool") {
            activateTransformMode(TransformMode.MOVE)
        }, toolParams())
        transformMenu.addView(iconButton("⟳", "Rotate tool") {
            activateTransformMode(TransformMode.ROTATE)
        }, toolParams())
        transformMenu.addView(iconButton("⤢", "Scale tool") {
            activateTransformMode(TransformMode.SCALE)
        }, toolParams())
        wrapper.addView(transformMenu)
        wrapper.addView(iconButton("✣", "Transform tools") {
            menuExpanded = !menuExpanded
            transformMenu.visibility = if (menuExpanded) View.VISIBLE else View.GONE
        }, toolParams())
        return wrapper
    }

    private fun performSceneUndo() {
        if (!scene.undo()) return
        pruneDeletedObjectEditingState()
        if (::sceneTree.isInitialized) sceneTree.refresh()
        if (::transformInspector.isInitialized) transformInspector.refresh()
        if (::cameraListPanel.isInitialized) refreshCameraListPanel()
        if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
        refreshSelectionState()
        glView.requestRender()
    }

    private fun performSceneRedo() {
        if (!scene.redo()) return
        pruneDeletedObjectEditingState()
        if (::sceneTree.isInitialized) sceneTree.refresh()
        if (::transformInspector.isInitialized) transformInspector.refresh()
        if (::cameraListPanel.isInitialized) refreshCameraListPanel()
        if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
        refreshSelectionState()
        glView.requestRender()
    }

    private fun setAxisMode(global: Boolean) {
        globalAxis = global
        renderer.setGlobalAxis(global)
        cameraInput.setGlobalAxis(global)
        lightInput.setGlobalAxis(global)
    }

    private fun activateTransformMode(mode: TransformMode) {
        if (scene.selectedObject() == null) {
            val first = scene.allObjects().firstOrNull {
                it.selectable && scene.isEffectivelyVisible(it.id) && it.type != SceneObjectType.GROUP && !it.locked
            }
            if (first != null) scene.selectObject(first.id)
        }
        renderer.setTransformMode(mode)
        cameraInput.setTransformMode(mode)
        lightInput.setTransformMode(mode)
        refreshSelectionState()
    }

    private fun buildSelectionLabel() = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 11f
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = roundedBackground(Color.argb(175, 17, 24, 38), 10)
        visibility = View.GONE
    }

    private fun buildCameraFpvSwitchIcon() = GlossyIconView(
        context, GlossyIcon.CAMERA, "Enter selected Camera FPV"
    ).apply {
        setOnClickListener {
            val selectedCamera = scene.selectedObject()?.takeIf {
                it.type == SceneObjectType.CAMERA &&
                    it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            }
            selectedCamera?.let { enterCameraFpv(it.id) }
        }
    }

    /**
     * Clear mesh/gizmo workflow state when its owning object or an ancestor
     * has been deleted. This prevents stale component selections from leaking
     * into the next object selected in the Scene List.
     */
    private fun pruneDeletedObjectEditingState() {
        val trackedIds = listOfNotNull(
            meshSelectionState.snapshot()?.objectId,
            meshSelectionState.facePairSnapshot().objectId,
            singleFaceExtrudeState?.objectId,
            pairedOutwardExtrudeObjectId,
            pairedSecondOutwardExtrudeObjectId,
            pairedTunnelReady?.objectId,
            pairedSourceBaseline?.objectId,
            inwardPreview?.objectId,
            subdivideSelectAllObjectId
        ).distinct()
        val removedId = trackedIds.firstOrNull { scene.getObject(it) == null } ?: return

        meshSelectionState.clear()
        meshSelectionState.unlockFacePair()
        singleFaceExtrudeState = null
        pairedOutwardExtrudeObjectId = null
        pairedSecondOutwardExtrudeObjectId = null
        pairedTunnelReady = null
        pairedSourceBaseline = null
        inwardPreview = null
        inwardTravelDepth = 0f
        subdivideSelectAllObjectId = null
        cameraInput.setPairedScaleInwardEnabled(false)
        faceSelectedSection = false
        cameraInput.setComponentSelectionEnabled(false)
        // The removed ID is intentionally read above to ensure cleanup is
        // triggered only by an object that no longer exists in SceneManager.
        @Suppress("UNUSED_VARIABLE")
        val deletedObjectId = removedId
    }

    private fun syncCameraFocusToSelection() {
        val selected = scene.selectedObject() ?: return
        // Selecting a Camera in SCList is for editing its object/properties only.
        // Viewport perspective changes only through an explicit Active Camera switch.
        if (selected.type == SceneObjectType.CAMERA) return
        val center = scene.worldTransform(selected.id)?.position ?: selected.transform.position
        camera.setOrbitTarget(center.x, center.y, center.z)
    }

    private fun refreshSelectionState() {
        val selected = scene.selectedObject()
        // Keep the last Shape selection when the user next selects an Added Camera.
        if (selected != null && selected.type != SceneObjectType.CAMERA && selected.type != SceneObjectType.GROUP) {
            lastNonCameraSelectionId = selected.id
        } else if (selected == null || selected.type == SceneObjectType.GROUP) {
            // An explicit empty selection means the next Added Camera orbits World Origin.
            // Selecting an Added Camera itself still preserves the prior Shape target.
            lastNonCameraSelectionId = null
        }
        selectionLabel.visibility = View.GONE
        if (::cameraFpvSwitchIcon.isInitialized) {
            val selectedAddedCamera = selected?.type == SceneObjectType.CAMERA &&
                selected.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            cameraFpvSwitchIcon.visibility = if (selectedAddedCamera && cameraFpvCameraId == null) View.VISIBLE else View.GONE
            cameraFpvSwitchIcon.isEnabled = selectedAddedCamera && cameraFpvCameraId == null
        }
        val pair = meshSelectionState.facePairSnapshot()
        val pairStatus = if (faceSelectedSection && pair.objectId == selected?.id) {
            when (pair.stage) {
                com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_SELECTED -> " • Face selected — double tap to lock"
                com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED -> " • ${pair.message ?: "1 face LOCKED — tap opposite face for Dual Face Lock"}"
                com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED -> " • 2 faces LOCKED"
                else -> ""
            }
        } else ""
        selectionLabel.text = selected?.let { "Selected: ${it.name}$pairStatus" } ?: ""
        // Scene View and SCList share SceneManager.selectedObjectId.
        // Refresh the list after viewport taps without changing camera focus.
        if (::sceneTree.isInitialized) sceneTree.refresh()
        if (::transformInspector.isInitialized) transformInspector.refresh()
    }


    /** One floating Edit Mode icon opens the complete horizontally scrolling tool strip. */
    private fun buildEditingModeToggle() = GlossyIconView(
        context, GlossyIcon.EDIT, "Editing Mode",
        graphicSizeDp = 16f,
        minimumTouchTargetDp = 36
    ).apply {
        setOnClickListener {
            editingModeExpanded = !editingModeExpanded
            cameraInput.setComponentSelectionEnabled(editingModeExpanded && faceSelectedSection)
            renderer.setEditingMode(editingModeExpanded)
            if (!editingModeExpanded && loopCutEditState != null) closeLoopCutPanel()
            glView.requestRender()
            editingModePanel.visibility = if (editingModeExpanded) View.VISIBLE else View.GONE
            viewportHint.visibility = View.GONE
            if (editingModeExpanded) {
                projectMenu.visibility = View.GONE
                sceneTree.visibility = View.GONE
                transformInspector.visibility = View.GONE
                shapeLibrary.visibility = View.GONE
                refreshEditingModePanel()
            }
            isSelected = editingModeExpanded
        }
    }

    private fun buildEditingModePanel(): HorizontalScrollView {
        editingToolsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        panel.addView(
            GlossyIconView(
                context, GlossyIcon.CLOSE, "Close Rigging System panel",
                graphicSizeDp = 20f,
                minimumTouchTargetDp = 44
            ).apply {
                setOnClickListener {
                    if (::manualRigControls.isInitialized) manualRigControls.visibility = View.GONE
                }
            },
            LinearLayout.LayoutParams(dp(44), dp(44))
        )
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            clipToPadding = false
            background = roundedBackground(Color.argb(225, 17, 24, 38), 12)
            addView(editingToolsRow, android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT))
            contentDescription = "Editing Mode System Panel"
        }
    }

    private fun refreshEditingModePanel() {
        editingToolsRow.removeAllViews()
        meshModeButtons.clear()

        fun addIcon(
            icon: GlossyIcon,
            description: String,
            selected: Boolean = false,
            enabled: Boolean = true,
            action: () -> Unit
        ) {
            val shortLabel = when {
                description.startsWith("Select All") -> "Select All"
                description.startsWith("Selected Object") -> "Object"
                description.startsWith("Face Mode") -> "Face"
                description.startsWith("Smooth") -> "Smooth"
                description.startsWith("Subdivide") -> "Subdivide"
                description.startsWith("Loop Cut") || description.startsWith("Insert centered Loop Cut") -> "Loop Cut"
                description.contains("Vertex") -> "Vertex"
                description.contains("Edge") -> "Edge"
                description.contains("Face Pair") || description.contains("paired faces") -> "Pair"
                description.contains("Face Delete") -> "Delete"
                description.contains("Extrude") -> "Extrude"
                description.contains("Confirm inward") -> "Confirm"
                description.contains("Cancel inward") -> "Cancel"
                else -> description.substringBefore(" —").substringBefore(":").take(10)
            }
            val iconView = GlossyIconView(
                context, icon, description,
                graphicSizeDp = 16f,
                minimumTouchTargetDp = 36
            ).apply {
                isSelected = selected
                isClickable = false
                isFocusable = false
            }
            val label = TextView(context).apply {
                text = shortLabel
                setTextColor(Color.rgb(220, 228, 240))
                textSize = 8f
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
            }
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                contentDescription = description
                isClickable = enabled
                isFocusable = enabled
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.42f
                addView(iconView, LinearLayout.LayoutParams(dp(36), dp(36)))
                addView(label, LinearLayout.LayoutParams(dp(56), dp(12)))
                setOnClickListener {
                    if (enabled) action()
                    refreshEditingModePanel()
                }
            }
            editingToolsRow.addView(item, LinearLayout.LayoutParams(dp(60), dp(52)))
        }
        fun addDivider() {
            val divider = View(context).apply { setBackgroundColor(Color.argb(90, 190, 205, 225)) }
            editingToolsRow.addView(divider, LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                marginStart = dp(2); marginEnd = dp(2)
            })
        }

        addIcon(GlossyIcon.SELECT, "Selected Object", !faceSelectedSection) {
            faceSelectedSection = false
            cameraInput.setComponentSelectionEnabled(false)
            meshSelectionState.clear()
            meshSelectionState.unlockFacePair()
            singleFaceExtrudeState = null
            pairedOutwardExtrudeObjectId = null
        }
        addIcon(GlossyIcon.FACE_SELECT, "Face Mode", faceSelectedSection) {
            faceSelectedSection = true
            cameraInput.setComponentSelectionEnabled(editingModeExpanded)
            meshSelectionState.setMode(MeshSelectionMode.FACE)
        }
        addDivider()

        // Permanent toolbar: every editor tool keeps its slot regardless of
        // current mode, selection, or operation state. Context checks belong
        // inside actions; they must never remove or hide the clickable icon.
        val selectedId = scene.selectedObject()?.id

        addIcon(GlossyIcon.SELECT, "Select All — Subdivide Tools",
            selectedId != null && subdivideSelectAllObjectId == selectedId
        ) {
            val selected = scene.selectedObject()
            if (selected == null || selected.type == SceneObjectType.GROUP || selected.locked) {
                subdivideSelectAllObjectId = null
                Toast.makeText(context, "Select an editable shape first", Toast.LENGTH_SHORT).show()
            } else {
                subdivideSelectAllObjectId = selected.id
                Toast.makeText(context, "All faces selected for Subdivide", Toast.LENGTH_SHORT).show()
            }
        }
        addIcon(GlossyIcon.SUBDIVIDE, "Subdivide selected shape") {
            if (selectedId != null && !faceSelectedSection) performObjectSubdivide()
            else Toast.makeText(context, "Switch to Object Mode and select an editable shape", Toast.LENGTH_SHORT).show()
        }
        addIcon(GlossyIcon.SMOOTH, "Smooth selected shape") {
            if (!faceSelectedSection) performObjectSmooth()
            else Toast.makeText(context, "Switch to Object Mode to Smooth the selected shape", Toast.LENGTH_SHORT).show()
        }
        addIcon(GlossyIcon.LOOP_CUT, "Insert Loop Cut from a selected edge") {
            if (faceSelectedSection && meshSelectionState.mode() == MeshSelectionMode.EDGE &&
                meshSelectionState.snapshot()?.positions?.size == 6
            ) performLoopCut()
            else Toast.makeText(context, "Enter Edge Mode and select one edge first", Toast.LENGTH_SHORT).show()
        }
        addDivider()

        val modes = listOf(
            MeshSelectionMode.VERTEX to GlossyIcon.VERTEX_SELECT,
            MeshSelectionMode.EDGE to GlossyIcon.EDGE_SELECT,
            MeshSelectionMode.FACE to GlossyIcon.FACE_SELECT
        )
        modes.forEach { (mode, icon) ->
            addIcon(icon, mode.label + " selection", meshSelectionState.mode() == mode) {
                if (faceSelectedSection) meshSelectionState.setMode(mode)
                else Toast.makeText(context, "Enter Edit Mode to use component selection", Toast.LENGTH_SHORT).show()
            }
        }
        addDivider()

        // Extrude and Face Delete are fixed permanent controls. Neither is
        // conditional on a face selection, paired-face stage, or pending preview.
        addIcon(GlossyIcon.EXTRUDE, "Extrude selected face(s)") {
            if (faceSelectedSection && meshSelectionState.mode() == MeshSelectionMode.FACE &&
                meshSelectionState.snapshot() != null
            ) performFaceExtrude()
            else Toast.makeText(context, "Enter Face Mode and select a face to Extrude", Toast.LENGTH_SHORT).show()
        }
        addDivider()
        addIcon(GlossyIcon.FACE_CUT, "Face Delete — remove selected face or create a clear through-hole") {
            if (!faceSelectedSection || meshSelectionState.mode() != MeshSelectionMode.FACE ||
                meshSelectionState.snapshot() == null
            ) {
                Toast.makeText(context, "Enter Face Mode and select a face first", Toast.LENGTH_SHORT).show()
            } else if (pairedTunnelReady != null) {
                performThroughCut()
            } else if (singleFaceExtrudeState?.stage == 2) {
                performSingleFaceThroughCut()
            } else {
                performSingleFaceDelete()
            }
        }
    }

    /**
     * Rebuild the live inward preview from the immutable second-outward baseline.
     * Scale-axis drag controls depth directly; Face Delete later commits a clean
     * through-opening from the untouched baseline, not from intersecting preview walls.
     */
    private fun updateInwardPreview(depth: Float): Boolean {
        val baseline = pairedTunnelReady ?: return false
        val result = TopologyAwarePairedFaceRetraction.rebuild(
            baseline.originalPositions.toFloatArray(),
            baseline.originalTopology,
            baseline.originalFirstFace,
            baseline.originalSecondFace,
            baseline.firstOutwardDepth,
            baseline.secondOutwardDepth,
            depth
        ) ?: return false
        if (!scene.updateMeshGeometry(
                baseline.objectId,
                result.positions.toList(),
                result.topology,
                smoothSurface = baseline.originalSmoothSurface
            )
        ) return false
        meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
        meshSelectionState.select(baseline.objectId, result.firstFace)
        inwardPreview = if (depth <= 0.0001f) null else baseline.copy(
            result = result,
            travelDepth = depth
        )
        return true
    }

    /** Restore the untouched two-stage outward state if the user unlocks mid-drag. */
    private fun cancelInwardPreview() {
        if (pairedTunnelReady == null) return
        updateInwardPreview(0f)
        inwardTravelDepth = 0f
        inwardPreview = null
    }

    /** Apply one topology-preserving vertex-smoothing pass to the whole selected object. */
    private fun performObjectSmooth() {
        scene.beginHistoryTransaction()
        try {
        val item = scene.selectedObject()
        if (item == null) {
            Toast.makeText(context, "Select an object first", Toast.LENGTH_SHORT).show()
            return
        }
        if (item.type == SceneObjectType.GROUP || item.locked) {
            Toast.makeText(context, "Selected object cannot be smoothed", Toast.LENGTH_SHORT).show()
            return
        }
        val topology = item.meshTopology
        if (topology == null) {
            Toast.makeText(context, "Subdivide the shape first, then use Smooth", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSmooth.smooth(topology)
        if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
            Toast.makeText(context, "Smooth failed — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        Toast.makeText(context, "Smooth applied — one vertex-smoothing pass", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /** Subdivide the complete selected object without requiring component selection. */
    private fun performObjectSubdivide() {
        scene.beginHistoryTransaction()
        try {
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.selectedObject()
        if (item == null) {
            Toast.makeText(context, "Select an object first", Toast.LENGTH_SHORT).show()
            return
        }
        if (item.type == SceneObjectType.GROUP || item.locked) {
            Toast.makeText(context, "Selected object cannot be subdivided", Toast.LENGTH_SHORT).show()
            return
        }
        if (subdivideSelectAllObjectId != item.id) {
            Toast.makeText(context, "Tap Select All in Subdivide Tools first", Toast.LENGTH_SHORT).show()
            return
        }
        // Primitive topology is safe only before the object has been edited.
        // Edited geometry must carry its own matching explicit topology.
        val topology = item.meshTopology ?: if (item.meshPositions == null) {
            MeshTopologyFactory.create(item.primitive)
        } else {
            null
        }
        if (topology == null) {
            Toast.makeText(context, "Subdivide requires supported quad topology", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSubdivide.subdivide(topology)
        if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
            Toast.makeText(context, "Subdivide failed — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        subdivideSelectAllObjectId = null
        Toast.makeText(context, "Object subdivided — 2 × 2 per face", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /** Open a non-destructive position preview from one selected edge in Edge Mode. */
    private fun performLoopCut() {
        val selection = meshSelectionState.snapshot()
        if (meshSelectionState.mode() != MeshSelectionMode.EDGE ||
            selection == null || selection.mode != MeshSelectionMode.EDGE || selection.positions.size != 6
        ) {
            Toast.makeText(context, "Select one edge in Edge Mode first", Toast.LENGTH_SHORT).show()
            return
        }
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
        if (loopCutEditState != null) closeLoopCutPanel()
        val item = scene.getObject(selection.objectId)
        if (item == null || item.locked || item.type == SceneObjectType.GROUP) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val source = item.meshPositions?.toFloatArray() ?: run {
            val buffer = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val topology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        if (topology == null) {
            Toast.makeText(context, "Loop Cut requires supported quad topology", Toast.LENGTH_SHORT).show()
            return
        }
        val anchor = TopologyAwareLoopCut.resolveSelectedEdge(topology, selection.positions)
        if (anchor == null) {
            Toast.makeText(context, "Selected edge is not part of a supported quad face", Toast.LENGTH_SHORT).show()
            return
        }
        val face = anchor.facePositions
        val entryEdgeIndex = anchor.entryEdgeIndex
        loopCutEditState = LoopCutEditState(
            item.id, source, topology, face, selection.positions.copyOf(), entryEdgeIndex, item.smoothSurface
        )
        buildLoopCutPanel()
        updateLoopCutPreview(45)
    }

    private fun buildLoopCutPanel() {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(7))
            background = roundedBackground(Color.argb(238, 17, 24, 38), 14)
            elevation = dp(12).toFloat()
        }
        val title = TextView(context).apply {
            text = "Loop Cut"
            setTextColor(Color.rgb(238, 243, 250))
            textSize = 11f
            gravity = Gravity.CENTER
        }
        val slider = SeekBar(context).apply {
            max = 90
            progress = 45
            contentDescription = "Adjust Loop Cut position"
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val cancel = TextView(context).apply {
            text = "Cancel"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(230, 235, 244))
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = roundedBackground(Color.argb(190, 64, 72, 88), 9)
            setOnClickListener { closeLoopCutPanel() }
        }
        val apply = TextView(context).apply {
            text = "Apply"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(5), dp(14), dp(5))
            background = roundedBackground(Color.rgb(37, 103, 177), 9)
            setOnClickListener { applyLoopCutPreview() }
        }
        actions.addView(cancel, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        })
        actions.addView(apply, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        panel.addView(slider, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(26)))
        panel.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateLoopCutPreview(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        loopCutPanel = panel
        loopCutApplyButton = apply
        addView(panel, LayoutParams(dp(224), LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(dp(8), 0, dp(8), dp(10))
        })
        panel.bringToFront()
    }

    /** Rebuild the candidate mesh without mutating the scene, then render only its new loop edges. */
    private fun updateLoopCutPreview(progress: Int) {
        val state = loopCutEditState ?: return
        val position = ((progress.coerceIn(0, 90) + 5) / 100f).coerceIn(0.05f, 0.95f)
        val result = TopologyAwareLoopCut.cut(
            state.sourcePositions, state.topology, state.selectedFace, position, state.entryEdgeIndex
        )
        state.previewResult = result
        val edgePositions = result?.let { candidate ->
            buildList {
                candidate.loopEdges.forEach { edge ->
                    val a = candidate.topology.vertices[edge.a]
                    val b = candidate.topology.vertices[edge.b]
                    add(a.x); add(a.y); add(a.z)
                    add(b.x); add(b.y); add(b.z)
                }
            }.toFloatArray()
        }
        renderer.setLoopCutPreview(state.objectId, edgePositions)
        loopCutApplyButton?.apply {
            isEnabled = result != null
            alpha = if (isEnabled) 1f else 0.45f
        }
        glView.requestRender()
    }

    /** Commit exactly the topology that produced the currently visible preview. */
    private fun applyLoopCutPreview() {
        scene.beginHistoryTransaction()
        try {
        val state = loopCutEditState ?: return
        val result = state.previewResult
        val selection = meshSelectionState.snapshot()
        val item = scene.getObject(state.objectId)
        val selectionStillMatches = scene.selectedObjectId() == state.objectId &&
            selection != null &&
            selection.objectId == state.objectId &&
            selection.mode == MeshSelectionMode.EDGE &&
            selection.positions.contentEquals(state.selectedEdge)
        if (!selectionStillMatches) {
            Toast.makeText(context, "Loop Cut cancelled because the selected edge changed", Toast.LENGTH_SHORT).show()
            closeLoopCutPanel()
            return
        }
        if (result == null || item == null || item.locked) {
            Toast.makeText(context, "Loop Cut could not be applied — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        // Reject a preview if the underlying object geometry or Smooth state changed
        // after the preview was created. Never overwrite newer edits with stale data.
        val currentPositions = item.meshPositions?.toFloatArray() ?: run {
            val buffer = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val currentTopology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        val sourceStillMatches = currentPositions.contentEquals(state.sourcePositions) &&
            currentTopology == state.topology &&
            item.smoothSurface == state.smoothSurface
        if (!sourceStillMatches) {
            Toast.makeText(context, "Loop Cut cancelled because the mesh changed during preview", Toast.LENGTH_SHORT).show()
            closeLoopCutPanel()
            return
        }
        if (!scene.updateMeshGeometry(
                state.objectId,
                result.positions.toList(),
                result.topology,
                smoothSurface = state.smoothSurface
            )
        ) {
            Toast.makeText(context, "Loop Cut could not be applied — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        closeLoopCutPanel()
        meshSelectionState.clear()
        meshSelectionState.unlockFacePair()
        refreshEditingModePanel()
        Toast.makeText(
            context,
            "Loop Cut applied — ${result.splitFaceCount} connected quad faces split",
            Toast.LENGTH_SHORT
        ).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    private fun closeLoopCutPanel() {
        loopCutPanel?.let { panel ->
            if (panel.parent === this) removeView(panel)
        }
        loopCutPanel = null
        loopCutApplyButton = null
        loopCutEditState = null
        renderer.setLoopCutPreview(null)
        glView.requestRender()
    }

    /** Extrude a selected quad only when render geometry and explicit topology agree. */
    private fun performFaceExtrude() {
        scene.beginHistoryTransaction()
        try {
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
        val selection = meshSelectionState.snapshot()
        if (meshSelectionState.mode() != MeshSelectionMode.FACE ||
            selection == null || selection.mode != MeshSelectionMode.FACE
        ) {
            Toast.makeText(context, "Select a face first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(selection.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val source = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive)
            val buffer = generated.positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val topology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        if (topology == null) {
            Toast.makeText(context, "Extrude requires supported polygon topology", Toast.LENGTH_SHORT).show()
            return
        }
        val pair = meshSelectionState.facePairSnapshot()
        val multiFaceSelection = meshSelectionState.faceSelectionSnapshot()
        if (multiFaceSelection != null && multiFaceSelection.objectId == item.id &&
            multiFaceSelection.faces.size > 1 &&
            pair.stage != com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED &&
            pair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED
        ) {
            // The Extrude Tools icon opens this explicit settings step. No geometry
            // changes until the user confirms Apply in the dialog.
            showMultiFaceExtrudeDialog(item.id, multiFaceSelection.faces.map { it.copyOf() })
            return
        }
        if (pair.stage == com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED && pair.objectId == item.id) {
            val currentState = singleFaceExtrudeState?.takeIf { state ->
                state.objectId == item.id && state.capFace.contentEquals(selection.positions)
            }
            if (currentState == null) {
                val result = TopologyAwareFaceExtrude.extrude(source, topology, selection.positions, 0.5f)
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    Toast.makeText(context, "First single-face Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                    return
                }
                singleFaceExtrudeState = SingleFaceExtrudeState(
                    objectId = item.id,
                    stage = 1,
                    capFace = result.extrudedFace.copyOf()
                )
                if (pair.stage == com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED &&
                    pair.objectId == item.id
                ) meshSelectionState.updateSingleLockedFaceGeometry(result.extrudedFace)
                meshSelectionState.select(item.id, result.extrudedFace)
                Toast.makeText(context, "1st Extrude complete — Cap Face and Side Walls move/scale together", Toast.LENGTH_SHORT).show()
                return
            }

            if (currentState.stage == 1) {
                // Snapshot the exact first-stage geometry now, after the user's
                // Gizmo alignment and scaling. The second-stage cap is detached
                // from the wall tips so subsequent transforms cannot move them.
                val result = TopologyAwareSingleFaceSecondStage.begin(
                    source, topology, selection.positions
                )
                if (result == null || !scene.updateMeshGeometry(
                        item.id, result.positions.toList(), result.topology, smoothSurface = item.smoothSurface
                    )
                ) {
                    Toast.makeText(context, "2nd Extrude could not freeze the aligned Side Walls — mesh was preserved", Toast.LENGTH_SHORT).show()
                    return
                }
                singleFaceExtrudeState = currentState.copy(
                    stage = 2,
                    capFace = result.independentCap.copyOf(),
                    frozenStageOnePositions = source.toList(),
                    frozenStageOneTopology = topology,
                    frozenCapFace = selection.positions.copyOf(),
                    smoothSurface = item.smoothSurface
                )
                if (pair.stage == com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED &&
                    pair.objectId == item.id
                ) meshSelectionState.updateSingleLockedFaceGeometry(result.independentCap)
                meshSelectionState.select(item.id, result.independentCap)
                Toast.makeText(context, "2nd Extrude active — Side Walls frozen; only Cap Face moves inward", Toast.LENGTH_SHORT).show()
                return
            }

            Toast.makeText(context, "2nd Extrude is active — move the Cap Face inward; Side Walls stay frozen", Toast.LENGTH_SHORT).show()
            return
        }
        if (pair.stage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED &&
            pair.objectId == item.id && pair.firstFace != null && pair.secondFace != null
        ) {
            if (pairedOutwardExtrudeObjectId != item.id) pairedOutwardExtrudeObjectId = null
            if (pairedOutwardExtrudeObjectId == null) {
                // Capture the untouched source before either outward extension is created.
                pairedSourceBaseline = InwardPreviewState(
                    objectId = item.id,
                    originalPositions = source.toList(),
                    originalTopology = topology,
                    originalSmoothSurface = item.smoothSurface,
                    originalFirstFace = pair.firstFace.copyOf(),
                    originalSecondFace = pair.secondFace.copyOf()
                )
                val result = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                    source, topology, pair.firstFace, pair.secondFace, 0.5f
                )
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    pairedSourceBaseline = null
                    Toast.makeText(context, "First dual-face outward Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                    return
                }
                pairedSourceBaseline = pairedSourceBaseline?.copy(firstOutwardDepth = result.appliedDepth)
                pairedOutwardExtrudeObjectId = item.id
                meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
                meshSelectionState.select(item.id, result.firstFace)
                Toast.makeText(context, "First outward Extrude complete — adjust both locked faces with Scale", Toast.LENGTH_SHORT).show()
                return
            }

            if (pairedSecondOutwardExtrudeObjectId == null) {
                // Freeze the exact first-stage mesh as it exists NOW, after all
                // user Gizmo movement/scale adjustments and immediately before
                // the second Extrude. Never fall back to the pre-first-extrude cube.
                val firstCenter = faceCenterForCut(pair.firstFace)
                val secondCenter = faceCenterForCut(pair.secondFace)
                val dx = secondCenter[0] - firstCenter[0]
                val dy = secondCenter[1] - firstCenter[1]
                val dz = secondCenter[2] - firstCenter[2]
                val oppositeDistance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                val frozenFirstStage = InwardPreviewState(
                    objectId = item.id,
                    originalPositions = source.toList(),
                    originalTopology = topology,
                    originalSmoothSurface = item.smoothSurface,
                    originalFirstFace = pair.firstFace.copyOf(),
                    originalSecondFace = pair.secondFace.copyOf(),
                    firstOutwardDepth = 0f,
                    oppositeFaceDistance = oppositeDistance
                )

                val result = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                    source, topology, pair.firstFace, pair.secondFace, 0.5f
                )
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    Toast.makeText(context, "Second dual-face outward Extrude failed — first extension was preserved", Toast.LENGTH_SHORT).show()
                    return
                }

                pairedSecondOutwardExtrudeObjectId = item.id
                pairedTunnelReady = frozenFirstStage.copy(secondOutwardDepth = result.appliedDepth)
                meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
                meshSelectionState.select(item.id, result.firstFace)
                inwardTravelDepth = 0f
                inwardPreview = null
                cameraInput.setPairedScaleInwardEnabled(true)
                Toast.makeText(context, "Second outward Extrude complete — first extension is frozen; only the second extension moves", Toast.LENGTH_SHORT).show()
                refreshEditingModePanel()
                return
            }

            Toast.makeText(context, "Use Scale Axis to finish the inward pass, then Face Delete", Toast.LENGTH_SHORT).show()
            return
        }

        val result = TopologyAwareFaceExtrude.extrude(source, topology, selection.positions, 0.5f)
        if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
            Toast.makeText(context, "Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.select(item.id, result.extrudedFace)
        Toast.makeText(context, "Face extruded", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    private fun faceCenterForCut(face: FloatArray): FloatArray {
        val center = FloatArray(3)
        val count = (face.size / 3).coerceAtLeast(1)
        for (index in face.indices step 3) {
            center[0] += face[index] / count
            center[1] += face[index + 1] / count
            center[2] += face[index + 2] / count
        }
        return center
    }

    /** Delete one selected quad face when no locked dual-face tunnel is active. */
    private fun performSingleFaceDelete() {
        scene.beginHistoryTransaction()
        try {
        val selection = meshSelectionState.snapshot()
        if (selection == null || selection.mode != MeshSelectionMode.FACE) {
            Toast.makeText(context, "Select one face first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(selection.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val source = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive)
            val buffer = generated.positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val topology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        if (topology == null) {
            Toast.makeText(context, "Face Delete requires supported polygon topology", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSingleFaceDelete.delete(source, topology, selection.positions)
        if (result == null || !scene.updateMeshGeometry(
                item.id,
                result.positions.toList(),
                result.topology,
                smoothSurface = item.smoothSurface
            )
        ) {
            Toast.makeText(context, "Face Delete failed — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        refreshEditingModePanel()
        Toast.makeText(context, "Face Delete completed — selected face opened", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /**
     * Commit the single-face tunnel from the exact frozen first-stage mesh.
     * The moving cap is only the crossing control; the tunnel is connected
     * from the frozen outer cap loop to the opposing cube face, preserving
     * every aligned first-stage Side Wall.
     */
    private fun performSingleFaceThroughCut() {
        scene.beginHistoryTransaction()
        try {
        val state = singleFaceExtrudeState?.takeIf { it.stage == 2 }
        if (state == null || state.frozenStageOnePositions == null ||
            state.frozenStageOneTopology == null || state.frozenCapFace == null
        ) {
            Toast.makeText(context, "Complete both single-face Extrude stages first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(state.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSingleFaceThroughCut.commit(
            state.frozenStageOnePositions.toFloatArray(),
            state.frozenStageOneTopology,
            state.frozenCapFace,
            state.capFace
        )
        if (result == null || !scene.updateMeshGeometry(
                item.id,
                result.cut.positions.toList(),
                result.cut.topology,
                smoothSurface = state.smoothSurface
            )
        ) {
            Toast.makeText(context, "Move the Cap Face completely through the opposite face first — mesh was preserved", Toast.LENGTH_LONG).show()
            return
        }
        meshSelectionState.unlockFacePair()
        meshSelectionState.clear()
        singleFaceExtrudeState = null
        refreshEditingModePanel()
        Toast.makeText(context, "Face Delete completed — through-hole committed; frozen Side Walls preserved", Toast.LENGTH_LONG).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /**
     * Configure multi-face extrusion after the user explicitly taps Extrude Tools.
     * Positive distance moves outward; negative distance moves inward.
     */
    private fun showMultiFaceExtrudeDialog(objectId: String, selectedFaces: List<FloatArray>) {
        if (selectedFaces.size < 2) return
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 4)
        }
        val directionLabel = TextView(context).apply {
            text = "Direction: Outward"
            textSize = 14f
        }
        panel.addView(directionLabel)
        val directionGroup = android.widget.RadioGroup(context).apply {
            orientation = android.widget.RadioGroup.HORIZONTAL
        }
        val outward = android.widget.RadioButton(context).apply {
            text = "Outward"
            id = View.generateViewId()
            isChecked = true
        }
        val inward = android.widget.RadioButton(context).apply {
            text = "Inward"
            id = View.generateViewId()
        }
        directionGroup.addView(outward)
        directionGroup.addView(inward)
        panel.addView(directionGroup)
        val distanceLabel = TextView(context).apply {
            text = "Distance: 0.50"
            textSize = 14f
            setPadding(0, 12, 0, 4)
        }
        panel.addView(distanceLabel)
        val distanceSlider = SeekBar(context).apply {
            max = 199
            progress = 49
        }
        panel.addView(distanceSlider)
        distanceSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val magnitude = (progress + 1) * 0.01f
                distanceLabel.text = "Distance: " + String.format(java.util.Locale.US, "%.2f", magnitude)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        directionGroup.setOnCheckedChangeListener { _, checkedId ->
            directionLabel.text = if (checkedId == inward.id) "Direction: Inward" else "Direction: Outward"
        }
        val dialog = android.app.AlertDialog.Builder(context)
            .setTitle("Multi-Face Extrude")
            .setMessage("${selectedFaces.size} faces selected")
            .setView(panel)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val magnitude = (distanceSlider.progress + 1) * 0.01f
                val distance = if (inward.isChecked) -magnitude else magnitude
                val currentSelection = meshSelectionState.faceSelectionSnapshot()
                val currentObject = scene.getObject(objectId)
                if (meshSelectionState.mode() != MeshSelectionMode.FACE ||
                    currentObject == null || currentObject.locked ||
                    currentSelection == null || currentSelection.objectId != objectId ||
                    currentSelection.faces.size != selectedFaces.size ||
                    currentSelection.faces.indices.any { index ->
                        !currentSelection.faces[index].contentEquals(selectedFaces[index])
                    }
                ) {
                    Toast.makeText(context, "Face selection changed — select the faces again", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    return@setOnClickListener
                }
                val source = currentObject.meshPositions?.toFloatArray() ?: run {
                    val generated = PrimitiveMeshFactory.create(currentObject.primitive)
                    val buffer = generated.positions.duplicate()
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
                val topology = currentObject.meshTopology ?: MeshTopologyFactory.create(currentObject.primitive)
                if (topology == null) {
                    Toast.makeText(context, "Extrude requires supported polygon topology", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                scene.beginHistoryTransaction()
                try {
                    val result = MultiFaceTopologyAwareExtrude.extrude(source, topology, selectedFaces, distance)
                    if (result == null || !scene.updateMeshGeometry(
                            objectId, result.positions.toList(), result.topology,
                            smoothSurface = currentObject.smoothSurface
                        )
                    ) {
                        Toast.makeText(context, "Multi-face Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    meshSelectionState.select(objectId, result.extrudedFaces.first())
                    if (result.extrudedFaces.size > 1) {
                        meshSelectionState.selectFaces(objectId, result.extrudedFaces.drop(1))
                    }
                    val direction = if (distance < 0f) "inward" else "outward"
                    Toast.makeText(context, "${result.extrudedFaces.size} faces extruded $direction", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                } finally {
                    scene.endHistoryTransaction()
                }
            }
        }
        dialog.show()
    }

    /** Remove both locked caps and connect their boundary loops with real tunnel walls. */
    private fun performThroughCut() {
        scene.beginHistoryTransaction()
        try {
        val pair = meshSelectionState.facePairSnapshot()
        val baseline = pairedTunnelReady
        if (pair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED ||
            baseline == null || baseline.objectId != pair.objectId ||
            pairedSecondOutwardExtrudeObjectId != pair.objectId
        ) {
            Toast.makeText(context, "Complete the second outward Extrude before Face Delete", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(pair.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }

        // Commit from the frozen first-stage mesh. This preserves the user's
        // first-extension alignment while removing both caps for the through-opening.
        val result = TopologyAwareThroughCut.cutThrough(
            baseline.originalPositions.toFloatArray(),
            baseline.originalTopology,
            baseline.originalFirstFace,
            baseline.originalSecondFace
        )
        if (result == null || !scene.updateMeshGeometry(
                item.id,
                result.positions.toList(),
                result.topology,
                smoothSurface = baseline.originalSmoothSurface
            )
        ) {
            Toast.makeText(context, "Face Delete failed — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.unlockFacePair()
        meshSelectionState.clear()
        pairedOutwardExtrudeObjectId = null
        pairedSecondOutwardExtrudeObjectId = null
        cameraInput.setPairedScaleInwardEnabled(false)
        // A committed Face Delete completes the pending operation. Clear every
        // preview/baseline flag so Select All + Subdivide works immediately.
        inwardPreview = null
        pairedSourceBaseline = null
        pairedTunnelReady = null
        inwardTravelDepth = 0f
        subdivideSelectAllObjectId = null
        refreshEditingModePanel()
        Toast.makeText(context, "Face Delete completed — clean through-tunnel created", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    private fun refreshMeshSelectionToolbar() {
        meshModeButtons.forEach { (mode, button) ->
            button.isSelected = mode == meshSelectionState.mode()
            button.invalidate()
        }
    }


    /** Floating, functional Manual IK controls for the live 3D viewport. */
    private fun buildManualRigControls(): HorizontalScrollView {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = roundedBackground(Color.argb(225, 13, 20, 33), 12)
            elevation = dp(8).toFloat()
        }

        fun addAction(
            label: String,
            icon: GlossyIcon = GlossyIcon.TRANSFORM,
            action: () -> Unit
        ) {
            val button = GlossyIconView(
                context, icon, label,
                graphicSizeDp = 20f,
                minimumTouchTargetDp = 44
            ).apply {
                setOnClickListener { action() }
            }
            panel.addView(button, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginEnd = dp(5)
            })
        }

        fun activateRig(rig: ManualRig) {
            if (!manualRigSession.setRig(rig)) {
                Toast.makeText(context, "Could not update Manual Rig", Toast.LENGTH_SHORT).show()
                return
            }
            manualRigViewportEnabled = true
            renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
            if (::manualRigControls.isInitialized) manualRigControls.visibility = View.VISIBLE
            glView.requestRender()
        }

        addAction("ROOT", GlossyIcon.SHAPE_LIBRARY) {
            val selected = scene.selectedObject()
            val supportedShape = selected?.takeIf {
                it.type == SceneObjectType.SHAPE ||
                    it.type == SceneObjectType.OBJECT ||
                    it.type == SceneObjectType.CHARACTER
            }
            if (supportedShape == null) {
                Toast.makeText(context, "Select a Shape, Object, or Character first", Toast.LENGTH_SHORT).show()
            } else {
                val position = scene.worldTransform(supportedShape.id)?.position
                val rig = position?.let { ManualRig.create(it) }
                if (rig == null) {
                    Toast.makeText(context, "Could not create ROOT for this Shape", Toast.LENGTH_SHORT).show()
                } else {
                    activateRig(rig)
                    Toast.makeText(context, "ROOT BONES created for " + supportedShape.name, Toast.LENGTH_SHORT).show()
                }
            }
        }
        addAction("ROOT LINK", GlossyIcon.GROUP) {
            val rig = manualRigSession.snapshot()
            val target = scene.selectedObject()?.takeIf {
                it.type == SceneObjectType.SHAPE ||
                    it.type == SceneObjectType.OBJECT ||
                    it.type == SceneObjectType.CHARACTER
            } ?: lastNonCameraSelectionId?.let { id -> scene.allObjects().firstOrNull { it.id == id } }?.takeIf {
                it.type == SceneObjectType.SHAPE ||
                    it.type == SceneObjectType.OBJECT ||
                    it.type == SceneObjectType.CHARACTER
            }
            if (rig?.rootJoint == null || target == null) {
                Toast.makeText(context, "Select a Shape and create ROOT BONES first", Toast.LENGTH_SHORT).show()
            } else if (manualRigSession.setSceneObjectParent(target.id)) {
                Toast.makeText(context, "ROOT BONES linked to " + target.name, Toast.LENGTH_SHORT).show()
                glView.requestRender()
            } else {
                Toast.makeText(context, "Could not link ROOT BONES to this Shape", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("ADD BONES", GlossyIcon.ADD) {
            val rig = manualRigSession.snapshot()
            if (rig == null) {
                Toast.makeText(context, "Create ROOT first", Toast.LENGTH_SHORT).show()
            } else {
                val selectedJoint = rig.joints.firstOrNull { it.id == manualRigSession.selectedId() }
                val parent = selectedJoint ?: rig.endJoints.singleOrNull()
                val next = parent?.position?.let {
                    com.crafts3d.ph.scene.Vector3(it.x, it.y + 1f, it.z)
                }
                val updated = if (parent != null && next != null) {
                    rig.appendJointTo(parent.id, next, "Bone " + rig.joints.size)
                } else null
                if (updated == null) {
                    Toast.makeText(context, "Select a Bone or create ROOT first", Toast.LENGTH_SHORT).show()
                } else {
                    activateRig(updated)
                    updated.joints.lastOrNull()?.let { manualRigSession.select(it.id) }
                    Toast.makeText(context, "Child Bone added to " + (parent?.name ?: "Bone"), Toast.LENGTH_SHORT).show()
                }
            }
        }
package com.crafts3d.ph.editor

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.crafts3d.ph.R
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.engine.CameraOrbitMath
import com.crafts3d.ph.engine.FaceExtrudeGeometry
import com.crafts3d.ph.engine.PrimitiveMeshFactory
import com.crafts3d.ph.engine.MeshTopologyFactory
import com.crafts3d.ph.engine.TopologyAwareFaceExtrude
import com.crafts3d.ph.engine.MultiFaceTopologyAwareExtrude
import com.crafts3d.ph.engine.TopologyAwareSingleFaceSecondStage
import com.crafts3d.ph.engine.TopologyAwareSingleFaceThroughCut
import com.crafts3d.ph.engine.TopologyAwareTwoSidedExtrude
import com.crafts3d.ph.engine.TopologyAwareTwoSidedOutwardExtrude
import com.crafts3d.ph.engine.TopologyAwareThroughCut
import com.crafts3d.ph.engine.TopologyAwarePairedFaceRetraction
import com.crafts3d.ph.engine.TopologyAwareSingleFaceDelete
import com.crafts3d.ph.engine.TopologyAwareSubdivide
import com.crafts3d.ph.engine.TopologyAwareLoopCut
import com.crafts3d.ph.engine.TopologyAwareSmooth
import com.crafts3d.ph.engine.MeshComponentSelectionState
import com.crafts3d.ph.engine.MeshSelectionMode
import com.crafts3d.ph.engine.VertexSelectionRect
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.engine.TransformMode
import com.crafts3d.ph.animation.AnimationEngine
import com.crafts3d.ph.animation.AnimationProjectData
import com.crafts3d.ph.animation.AnimationFrameRange
import com.crafts3d.ph.animation.AnimationRecorder
import com.crafts3d.ph.animation.InterpolationSettings
import com.crafts3d.ph.animation.PathMotionProjectData
import com.crafts3d.ph.animation.PathMotionProjectStore
import com.crafts3d.ph.animation.PathMotionRuntime
import com.crafts3d.ph.input.CameraInputController
import com.crafts3d.ph.input.LightInputController
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.LightManager
import com.crafts3d.ph.scene.LightType
import com.crafts3d.ph.scene.LightPreset
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.SceneProjectCodec
import com.crafts3d.ph.scene.CameraCompositionMode
import com.crafts3d.ph.scene.CameraCompositionProfile
import com.crafts3d.ph.modeling.library.ShapeLibrary
import com.crafts3d.ph.modeling.library.ShapeLibraryManager
import com.crafts3d.ph.scene.tree.SceneTree
import com.crafts3d.ph.rigging.ManualRigSession
import com.crafts3d.ph.rigging.ManualRig
import com.crafts3d.ph.rigging.ManualRigSolver
import com.crafts3d.ph.ui.GlossyIcon
import com.crafts3d.ph.ui.GlossyIconView

class FullscreenEditor(
    context: Context,
    private val onSaveRequested: (String) -> Unit = {},
    private val onLoadRequested: () -> Unit = {}
) : FrameLayout(context) {
    private val camera = Camera3D()
    private val scene = SceneManager()
    private val animationEngine = AnimationEngine()
    private val pathMotionStore = PathMotionProjectStore()
    private val pathMotionRuntime = PathMotionRuntime(scene, pathMotionStore)
    private val animationRecorder = AnimationRecorder(animationEngine)
    private val meshSelectionState = MeshComponentSelectionState()
    private val lightManager = LightManager()
    private val manualRigSession = ManualRigSession()
    /** Immutable rest-pose binding for the currently attached mesh. */
    private var manualRigSkinBinding: com.crafts3d.ph.rigging.ManualRigSkinBinding? = null
    /** Rig controls are shown only after the floating Rigging System icon is enabled. */
    private var manualRigViewportEnabled = false
    private lateinit var manualRigControls: HorizontalScrollView
    /** Keeps the whole touch sequence captured after a rig control is tapped. */
    private var rigTouchCaptured = false
    private data class RigHandleDrag(
        val handleId: String,
        val isBoneHandle: Boolean = false,
        val planePoint: com.crafts3d.ph.scene.Vector3,
        val planeNormal: com.crafts3d.ph.scene.Vector3,
        val grabOffset: com.crafts3d.ph.scene.Vector3
    )
    private var rigHandleDrag: RigHandleDrag? = null
    private data class RigJointAxisDrag(
        val jointId: String,
        val isBoneHandle: Boolean = false,
        val axis: com.crafts3d.ph.input.AxisHit,
        val startX: Float,
        val startY: Float,
        val startPosition: com.crafts3d.ph.scene.Vector3
    )
    private var rigJointAxisDrag: RigJointAxisDrag? = null
    private data class RigJointRotationDrag(
        val jointId: String,
        val axis: com.crafts3d.ph.input.AxisHit,
        val pivot: com.crafts3d.ph.scene.Vector3,
        var lastVector: com.crafts3d.ph.scene.Vector3
    )
    private var rigJointRotationDrag: RigJointRotationDrag? = null
    private val renderer = Renderer3D(camera, scene, meshSelectionState, lightManager)
    private val lightInput = LightInputController(camera, lightManager, renderer, scene)
    private val glView = GLSurfaceView(context)
    private val vertexBoxOverlay = VertexBoxSelectionOverlay(context)
    private val cameraInput = CameraInputController(
        camera = camera,
        scene = scene,
        meshSelection = meshSelectionState,
        onPairedScaleDrag = { inwardDeltaPixels ->
            post {
                // The Scale-axis drag directly controls paired inward travel.
                // There is deliberately no center/200% clamp: the user decides when to stop.
                val nextDepth = (inwardTravelDepth + inwardDeltaPixels * 0.005f).coerceAtLeast(0f)
                // The user controls the full travel range. Face Delete is never
                // gated by a calculated boundary distance or an over-travel warning.
                if (nextDepth.isFinite() && updateInwardPreview(nextDepth)) {
                    inwardTravelDepth = nextDepth
                }
            }
        },
        onObjectTransformCommitted = { objectId, transform ->
            recordAnimationTransform(objectId, transform)
        },
        onVertexBoxSelection = { objectId, rect -> renderer.verticesInsideScreenRect(objectId, rect) },
        onVertexBoxPreviewChanged = { rect -> post { vertexBoxOverlay.setSelectionRect(rect) } },
        onFaceBoxSelection = { objectId, rect -> renderer.facesInsideScreenRect(objectId, rect) }
    )
    private val shapeLibraryManager = ShapeLibraryManager(scene)
    private lateinit var shapeLibrary: ShapeLibrary
    private lateinit var transformMenu: LinearLayout
    private lateinit var projectMenu: LinearLayout
    private lateinit var projectNameInput: EditText
    private lateinit var selectionLabel: TextView
    private lateinit var sceneTree: SceneTree
    private lateinit var transformInspector: TransformInspector
    private lateinit var cameraListPanel: LinearLayout
    private lateinit var lightsPanel: ScrollView
    private var lightsPanelExpanded = false
    private var lightPropertiesSectionExpanded = false
    private lateinit var cameraSettingsPanel: LinearLayout
    private lateinit var cameraSettingsScroll: ScrollView
    private lateinit var animationPanel: AnimationPanel
    private lateinit var interpolationPanel: InterpolationPanel
    private lateinit var pathMotionPanel: PathMotionPanel
    private lateinit var pathViewportEditor: PathMotionViewportEditor
    private lateinit var bezierActionToolbar: LinearLayout
    private var cameraListExpanded = false
    private var cameraSettingsExpanded = false
    private var selectedComposition = CameraCompositionMode.FULL_LANDSCAPE
    private var lastActiveCameraId: String? = com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
    private var menuExpanded = false
    private var globalAxis = true
    private var editingModeExpanded = false
    private var faceSelectedSection = false
    /** Live inward travel controlled continuously by the paired Scale-axis Gizmo. */
    private var inwardTravelDepth = 0f
    /** True after the paired caps have completed their first outward Extrude. */
    private var pairedOutwardExtrudeObjectId: String? = null
    private var pairedSecondOutwardExtrudeObjectId: String? = null
    /** Frozen first-stage geometry captured at the exact moment the second Extrude begins. */
    private var pairedTunnelReady: InwardPreviewState? = null
    private data class InwardPreviewState(
        val objectId: String,
        val originalPositions: List<Float>,
        val originalTopology: com.crafts3d.ph.scene.MeshTopology,
        val originalSmoothSurface: Boolean,
        val originalFirstFace: FloatArray,
        val originalSecondFace: FloatArray,
        val firstOutwardDepth: Float = 0f,
        val secondOutwardDepth: Float = 0f,
        val oppositeFaceDistance: Float = 0f,
        val result: TopologyAwarePairedFaceRetraction.Result? = null,
        val travelDepth: Float = 0f
    )
    /** Pre-first-stage reference retained only to reset an unfinished paired operation. */
    private var pairedSourceBaseline: InwardPreviewState? = null
    private var inwardPreview: InwardPreviewState? = null
    /** Single-face extrusion progresses from a connected first stage to a frozen-wall second stage. */
    private data class SingleFaceExtrudeState(
        val objectId: String,
        val stage: Int,
        val capFace: FloatArray,
        val frozenStageOnePositions: List<Float>? = null,
        val frozenStageOneTopology: com.crafts3d.ph.scene.MeshTopology? = null,
        val frozenCapFace: FloatArray? = null,
        val smoothSurface: Boolean = false
    )
    private var singleFaceExtrudeState: SingleFaceExtrudeState? = null
    /** Object whose complete face set is armed for the Subdivide Tools action. */
    private var subdivideSelectAllObjectId: String? = null
    private data class LoopCutEditState(
        val objectId: String,
        val sourcePositions: FloatArray,
        val topology: com.crafts3d.ph.scene.MeshTopology,
        val selectedFace: FloatArray,
        val selectedEdge: FloatArray,
        val entryEdgeIndex: Int,
        val smoothSurface: Boolean,
        var previewResult: TopologyAwareLoopCut.Result? = null
    )
    private var loopCutEditState: LoopCutEditState? = null
    private var loopCutPanel: LinearLayout? = null
    private var loopCutApplyButton: TextView? = null
    private lateinit var editingModePanel: HorizontalScrollView
    private lateinit var editingToolsRow: LinearLayout
    private lateinit var editingModeToggle: GlossyIconView
    private lateinit var viewportHint: View
    private val meshModeButtons = mutableMapOf<MeshSelectionMode, GlossyIconView>()
    private lateinit var cameraFpvToolbar: LinearLayout
    private lateinit var cameraFpvSwitchIcon: GlossyIconView
    private var cameraFpvCameraId: String? = null
    /** Orbit target is retained while the active Camera itself becomes the Scene selection. */
    private var cameraFpvOrbitTargetId: String? = null
    /** Remembers the last selected Shape even after the user selects a Camera to enter FPV. */
    private var lastNonCameraSelectionId: String? = null
    private var cameraFpvLastX = 0f
    private var cameraFpvLastY = 0f
    private var cameraFpvGestureMoved = false
    /** Pan offset is applied equally to the orbit target and Camera, like Camera3D.pan(). */
    private var cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
    private var cameraFpvMultiTouchGesture = false
    private var cameraFpvLastPinchDistance = 0f
    private var cameraFpvLastLeftX = 0f
    private var cameraFpvLastRightX = 0f
    private var cameraFpvLastMidX = 0f
    private var cameraFpvLastMidY = 0f
    private var cameraFpvPreviousComposition: CameraCompositionMode? = null
    /** 0 = undecided, 1 = horizontal, 2 = vertical; locks MOVE to one straight axis per swipe. */
    private var cameraFpvSavedVisibility: List<Pair<View, Int>>? = null

    init {
        scene.setLightHistoryManager(lightManager)
        manualRigSession.addListener {
            if (manualRigViewportEnabled) {
                renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
            }
            glView.requestRender()
            if (::sceneTree.isInitialized) sceneTree.refresh()
        }
        scene.setHistoryStateHooks(
            capture = { meshSelectionState.historySnapshot() },
            restore = { snapshot ->
                (snapshot as? com.crafts3d.ph.engine.MeshComponentSelectionHistorySnapshot)
                    ?.let(meshSelectionState::restoreHistorySnapshot)
            }
        )
        setBackgroundColor(Color.rgb(9, 13, 22))
        // A fresh editor opens with an empty user scene. The internal Default Camera
        // remains available for MainViewport rendering but is hidden from the SCList.
        scene.ensureDefaultCamera()
        pathViewportEditor = PathMotionViewportEditor(
            renderer = renderer,
            readProject = { pathMotionStore.snapshot() },
            writeProject = { data -> updatePathMotionProject(data) },
            selectedOwnerId = {
                scene.selectedObject()?.takeIf {
                    it.type != SceneObjectType.GROUP &&
                        !(it.type == SceneObjectType.CAMERA && it.id == com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID)
                }?.id
            },
            onPreviewStateChanged = { visible ->
                post {
                    if (::bezierActionToolbar.isInitialized) {
                        bezierActionToolbar.visibility = if (visible) View.VISIBLE else View.GONE
                        if (visible) bezierActionToolbar.bringToFront()
                    }
                }
            }
        )
        renderer.setPathMotionPaths(pathMotionStore.snapshot().paths)
        glView.apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        glView.setOnTouchListener { view, event ->
            cameraInput.setViewportSize(view.width, view.height)
            val handled = if (cameraFpvCameraId != null) {
                handleCameraFpvTouch(event)
            } else {
                val capturedRigGesture = rigTouchCaptured
                val pathHandled = if (capturedRigGesture) false else pathViewportEditor.onTouch(event)
                val activeRigForGizmo = manualRigSession.snapshot()
                val selectedRigJoint = activeRigForGizmo?.joints
                    ?.firstOrNull { it.id == manualRigSession.selectedId() }
                val selectedBoneHandle = activeRigForGizmo?.boneHandles
                    ?.firstOrNull { it.id == manualRigSession.selectedId() }
                val jointAxisHit = if (!pathHandled && event.actionMasked == MotionEvent.ACTION_DOWN &&
                    (selectedRigJoint != null || selectedBoneHandle != null)
                ) renderer.pickManualRigJointGizmoAxis(event.x, event.y) else null
                val rigHitId = if (!pathHandled && jointAxisHit == null &&
                    event.actionMasked == MotionEvent.ACTION_DOWN
                ) renderer.pickManualRigControlAtScreen(event.x, event.y, dp(22).toFloat()) else null
                val rigHandled = when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        rigTouchCaptured = false
                        rigHandleDrag = null
                        rigJointAxisDrag = null
                        rigJointRotationDrag = null
                        if (jointAxisHit != null && selectedRigJoint != null &&
                            jointAxisHit.type == com.crafts3d.ph.input.GizmoHandleType.ROTATION_RING &&
                            jointAxisHit.axis != null
                        ) {
                            val axisVector = com.crafts3d.ph.scene.Vector3(
                                jointAxisHit.worldAxisX, jointAxisHit.worldAxisY, jointAxisHit.worldAxisZ
                            )
                            val pivot = selectedRigJoint.position
                            val hit = renderer.screenToPlane(event.x, event.y, pivot, axisVector)
                            val initialVector = hit?.let {
                                com.crafts3d.ph.scene.Vector3(
                                    it.x - pivot.x, it.y - pivot.y, it.z - pivot.z
                                )
                            }
                            if (initialVector != null) {
                                rigTouchCaptured = true
                                rigJointRotationDrag = RigJointRotationDrag(
                                    selectedRigJoint.id, jointAxisHit, pivot, initialVector
                                )
                                true
                            } else false
                        } else if (jointAxisHit != null &&
                            (selectedRigJoint != null || selectedBoneHandle != null) &&
                            jointAxisHit.axis != null &&
                            jointAxisHit.type == com.crafts3d.ph.input.GizmoHandleType.AXIS
                        ) {
                            val selectedId = selectedBoneHandle?.id ?: selectedRigJoint!!.id
                            val selectedPosition = selectedBoneHandle?.position ?: selectedRigJoint!!.position
                            rigTouchCaptured = true
                            rigJointAxisDrag = RigJointAxisDrag(
                                jointId = selectedId,
                                isBoneHandle = selectedBoneHandle != null,
                                axis = jointAxisHit,
                                startX = event.x,
                                startY = event.y,
                                startPosition = selectedPosition
                            )
                            true
                        } else if (rigHitId == null) false else {
                            scene.clearSelection()
                            lightManager.selectLight(null)
                            manualRigSession.select(rigHitId).also { selected ->
                                rigTouchCaptured = selected
                                if (selected) {
                                    renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
                                    val liveRigForHandle = manualRigSession.snapshot()
                                    val handle = liveRigForHandle?.ikHandles?.firstOrNull { it.id == rigHitId }
                                    val boneHandle = liveRigForHandle?.boneHandles?.firstOrNull { it.id == rigHitId }
                                    val controlPosition = handle?.position ?: boneHandle?.position
                                    if (controlPosition != null) {
                                        val state = camera.snapshot()
                                        val yaw = Math.toRadians(state.yaw.toDouble())
                                        val pitch = Math.toRadians(state.pitch.toDouble())
                                        val horizontal = kotlin.math.cos(pitch).toFloat()
                                        val normal = com.crafts3d.ph.scene.Vector3(
                                            kotlin.math.sin(yaw).toFloat() * horizontal,
                                            kotlin.math.sin(pitch).toFloat(),
                                            kotlin.math.cos(yaw).toFloat() * horizontal
                                        )
                                        val hit = renderer.screenToPlane(
                                            event.x, event.y, controlPosition, normal
                                        ) ?: controlPosition
                                        rigHandleDrag = RigHandleDrag(
                                            handleId = rigHitId,
                                            isBoneHandle = boneHandle != null,
                                            planePoint = controlPosition,
                                            planeNormal = normal,
                                            grabOffset = com.crafts3d.ph.scene.Vector3(
                                                controlPosition.x - hit.x,
                                                controlPosition.y - hit.y,
                                                controlPosition.z - hit.z
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                    MotionEvent.ACTION_MOVE -> capturedRigGesture.also { captured ->
                        val rotationDrag = rigJointRotationDrag
                        if (captured && rotationDrag != null) {
                            val axisVector = com.crafts3d.ph.scene.Vector3(
                                rotationDrag.axis.worldAxisX,
                                rotationDrag.axis.worldAxisY,
                                rotationDrag.axis.worldAxisZ
                            )
                            val hit = renderer.screenToPlane(
                                event.x, event.y, rotationDrag.pivot, axisVector
                            )
                            val currentVector = hit?.let {
                                com.crafts3d.ph.scene.Vector3(
                                    it.x - rotationDrag.pivot.x,
                                    it.y - rotationDrag.pivot.y,
                                    it.z - rotationDrag.pivot.z
                                )
                            }
                            val previous = rotationDrag.lastVector
                            val deltaRadians = if (currentVector != null) {
                                val crossX = previous.y * currentVector.z - previous.z * currentVector.y
                                val crossY = previous.z * currentVector.x - previous.x * currentVector.z
                                val crossZ = previous.x * currentVector.y - previous.y * currentVector.x
                                val dot = previous.x * currentVector.x +
                                    previous.y * currentVector.y + previous.z * currentVector.z
                                val signed = axisVector.x * crossX + axisVector.y * crossY + axisVector.z * crossZ
                                kotlin.math.atan2(signed, dot)
                            } else 0f
                            if (currentVector != null) rotationDrag.lastVector = currentVector
                            val rotated = currentVector != null && manualRigSession.rotateJoint(
                                rotationDrag.jointId,
                                rotationDrag.axis.worldAxisX,
                                rotationDrag.axis.worldAxisY,
                                rotationDrag.axis.worldAxisZ,
                                Math.toDegrees(deltaRadians.toDouble()).toFloat()
                            )
                            if (rotated) {
                                val liveRig = manualRigSession.snapshot()
                                if (liveRig != null) {
                                    renderer.setManualRigOverlay(liveRig, manualRigSession.selectedId())
                                    applyManualRigSkinning(liveRig)
                                    glView.requestRender()
                                }
                            }
                        } else {
                        val axisDrag = rigJointAxisDrag
                        if (captured && axisDrag != null) {
                            val hit = axisDrag.axis
                            val projectedPixels =
                                (event.x - axisDrag.startX) * hit.screenUnitX +
                                    (event.y - axisDrag.startY) * hit.screenUnitY
                            val worldDelta = projectedPixels * hit.worldUnitsPerPixel
                            val targetPosition = com.crafts3d.ph.scene.Vector3(
                                axisDrag.startPosition.x + hit.worldAxisX * worldDelta,
                                axisDrag.startPosition.y + hit.worldAxisY * worldDelta,
                                axisDrag.startPosition.z + hit.worldAxisZ * worldDelta
                            )
                            val moved = if (axisDrag.isBoneHandle) {
                                manualRigSession.moveBoneHandle(axisDrag.jointId, targetPosition)
                            } else {
                                manualRigSession.moveJoint(axisDrag.jointId, targetPosition)
                            }
                            if (moved) {
                                val liveRig = manualRigSession.snapshot()
                                if (liveRig != null) {
                                    renderer.setManualRigOverlay(liveRig, manualRigSession.selectedId())
                                    applyManualRigSkinning(liveRig)
                                    glView.requestRender()
                                }
                            }
                        } else {
                        val drag = rigHandleDrag
                        if (captured && drag != null) {
                            renderer.screenToPlane(
                                event.x, event.y, drag.planePoint, drag.planeNormal
                            )?.let { hit ->
                                val targetPosition = com.crafts3d.ph.scene.Vector3(
                                    hit.x + drag.grabOffset.x,
                                    hit.y + drag.grabOffset.y,
                                    hit.z + drag.grabOffset.z
                                )
                                val moved = if (drag.isBoneHandle) {
                                    manualRigSession.moveBoneHandle(drag.handleId, targetPosition)
                                } else {
                                    manualRigSession.moveIkHandle(drag.handleId, targetPosition)
                                }
                                if (moved) {
                                    val liveRig = manualRigSession.snapshot()
                                    if (drag.isBoneHandle && liveRig != null) {
                                        applyManualRigSkinning(liveRig)
                                        renderer.setManualRigOverlay(liveRig, manualRigSession.selectedId())
                                        glView.requestRender()
                                    } else {
                                        // Existing IK Handle continues to drive the IK solver.
                                        val liveHandle = liveRig?.ikHandles?.firstOrNull { it.id == drag.handleId }
                                        val liveSolve = if (liveRig != null && liveHandle != null) {
                                            ManualRigSolver.solve(liveRig, liveHandle.id)
                                        } else null
                                        if (liveSolve != null) {
                                            manualRigSession.setRig(liveSolve.rig)
                                            applyManualRigSkinning(liveSolve.rig)
                                            renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
                                            glView.requestRender()
                                        }
                                    }
                                }
                            }
                        }
                        }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> capturedRigGesture.also {
                        rigTouchCaptured = false
                        rigHandleDrag = null
                        rigJointAxisDrag = null
                        rigJointRotationDrag = null
                    }
                    else -> capturedRigGesture
                }
                val lightHandled = if (pathHandled || rigHandled) false else lightInput.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_DOWN && !pathHandled && !lightHandled &&
                    renderer.pickLightAtScreen(event.x, event.y) == null
                ) {
                    // A viewport tap on a scene object or empty space deselects the prior Light.
                    lightManager.selectLight(null)
                }
                val normalHandled = if (pathHandled || rigHandled) true else if (lightHandled) true else cameraInput.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    // Keep Scene List, viewport selection and the visible Gizmo on the
                    // same authoritative SceneManager selection after every completed touch.
                    if (::sceneTree.isInitialized) sceneTree.refresh()
                    if (::pathMotionPanel.isInitialized && pathViewportEditor.isEnabled()) {
                        pathMotionPanel.setProjectData(pathMotionStore.snapshot())
                    }
                    refreshSelectionState()
                    if (::lightsPanel.isInitialized && lightsPanelExpanded) refreshLightsPanel()
                    if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
                }
                normalHandled
            }
            handled
        }
        addView(glView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // A non-interactive overlay draws the live selection marquee above the GL viewport.
        addView(vertexBoxOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        shapeLibrary = ShapeLibrary(context) { item ->
            val added = shapeLibraryManager.addShape(item)
            if (added != null) {
                lightManager.selectLight(null)
                val p = added.transform.position
                camera.setOrbitTarget(p.x, p.y, p.z)
                refreshSelectionState()
            }
        }
        editingModeToggle = buildEditingModeToggle()
        val topToolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP or Gravity.END
            addView(buildCameraPerspectiveToolbar())
            addView(editingModeToggle, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginEnd = dp(4)
            })
            // Rigging System opens the manual-rig controls directly in the 3D viewport.
            addView(GlossyIconView(
                context, GlossyIcon.GROUP, "Rigging System",
                graphicSizeDp = 20f,
                minimumTouchTargetDp = 44
            ).apply {
                setOnClickListener {
                    manualRigViewportEnabled = !manualRigViewportEnabled
                    renderer.setManualRigOverlay(
                        if (manualRigViewportEnabled) manualRigSession.snapshot() else null,
                        if (manualRigViewportEnabled) manualRigSession.selectedId() else null
                    )
                    isSelected = manualRigViewportEnabled
                    if (::manualRigControls.isInitialized) {
                        manualRigControls.visibility = if (manualRigViewportEnabled) View.VISIBLE else View.GONE
                        if (manualRigViewportEnabled) manualRigControls.bringToFront()
                    }
                    viewportHint.visibility = View.GONE
                    glView.requestRender()
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginEnd = dp(4)
            })
            // Animation Panel toggle sits immediately LEFT of the Gizmo Control Axis icon.
            addView(iconButton("▤", "Animation Panel") {
                animationPanel.visibility =
                    if (animationPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                if (animationPanel.visibility != View.VISIBLE && ::pathMotionPanel.isInitialized) pathMotionPanel.visibility = View.GONE
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginEnd = dp(4)
            })
            addView(buildTransformToolbar())
        }
        addView(topToolbar, topRightParams())
        manualRigControls = buildManualRigControls().apply { visibility = View.GONE }
        addView(manualRigControls, manualRigControlsParams())
        cameraListPanel = buildCameraListPanel().apply { visibility = View.GONE }
        addView(cameraListPanel, cameraListPanelParams())
        cameraSettingsPanel = buildCameraSettingsPanel()
        cameraSettingsScroll = ScrollView(context).apply {
            addView(cameraSettingsPanel)
            visibility = View.GONE
            isFillViewport = true
        }
        addView(cameraSettingsScroll, cameraSettingsPanelParams())
        lightsPanel = buildLightsPanel().apply { visibility = View.GONE }
        addView(lightsPanel, lightsPanelParams())
        projectMenu = buildProjectMenuPanel().apply { visibility = View.GONE }
        addView(projectMenu, projectMenuParams())
        shapeLibrary.visibility = View.GONE
        addView(shapeLibrary, shapeLibraryParams())
        transformInspector = TransformInspector(
            context,
            scene,
            onTransformChanged = {
                // Keep the camera fixed and avoid rebuilding Scene Tree rows for every typed digit.
                transformInspector.refresh()
            },
            onTransformCommitted = {
                scene.selectedObject()?.let { recordAnimationTransform(it.id, it.transform) }
            }
        ).apply { visibility = View.GONE }
        addView(transformInspector, transformInspectorParams())
        sceneTree = SceneTree(
            context = context,
            scene = scene,
            onSelectionChanged = {
                // Selecting a camera for editing never changes the Active Camera.
                syncCameraFocusToSelection()
                refreshSelectionState()
            },
            onActivateCamera = { id ->
                enterCameraFpv(id)
            },
            onSceneChanged = {
                // Keep the single Scene Tree, rig overlay and shared selection in sync
                // after bone Parent/Unparent gestures as well as ordinary scene edits.
                renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
                glView.requestRender()
                if (::lightsPanel.isInitialized && lightsPanelExpanded) refreshLightsPanel()
                pruneDeletedObjectEditingState()
                animationEngine.removeTracksForMissingObjects(scene.allObjects().map { it.id }.toSet())
                val currentActiveId = scene.activeCameraId()
                if (currentActiveId != lastActiveCameraId) {
                    // Active-camera metadata must never replace the untouched MainViewport rig.
                    lastActiveCameraId = currentActiveId
                }
                refreshCameraListPanel()
                if (::pathMotionPanel.isInitialized) {
                    prunePathMotionAttachments()
                    pathMotionPanel.refresh()
                }
            },
            lightManager = lightManager,
            manualRigSession = manualRigSession
        ).apply { visibility = View.GONE }
        addView(sceneTree, sceneTreeParams())
        addView(projectMenuIcon())
        addView(iconButton("☷", "Scene Tree") {
            val opening = sceneTree.visibility != View.VISIBLE
            sceneTree.visibility = if (opening) View.VISIBLE else View.GONE
            if (opening) {
                projectMenu.visibility = View.GONE
                shapeLibrary.visibility = View.GONE
                transformInspector.visibility = View.GONE
                sceneTree.refresh()
            }
        }, sceneTreeIconParams())
        // The viewport itself must be a drop target. A parent FrameLayout alone
        // does not receive DROP when the full-screen GLSurfaceView is underneath it.
        val viewportDropListener = View.OnDragListener { _, event ->
            when (event.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED ->
                    event.clipDescription?.hasMimeType("text/plain") == true
                android.view.DragEvent.ACTION_DRAG_ENTERED,
                android.view.DragEvent.ACTION_DRAG_LOCATION,
                android.view.DragEvent.ACTION_DRAG_EXITED -> true
                android.view.DragEvent.ACTION_DROP -> {
                    val draggedId = event.clipData?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.text?.toString()
                    val success = draggedId != null &&
                        scene.performHistoryAction { scene.setParent(draggedId, null) }
                    android.widget.Toast.makeText(
                        context,
                        if (success) "Object unparented to Scene Tree root" else "Could not unparent object",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                    if (success) refreshSelectionState()
                    true
                }
                else -> true
            }
        }
        setOnDragListener(viewportDropListener)
        glView.setOnDragListener(viewportDropListener)
        addView(iconButton("✣", "Transform Inspector") {
            val opening = transformInspector.visibility != View.VISIBLE
            transformInspector.visibility = if (opening) View.VISIBLE else View.GONE
            if (opening) {
                projectMenu.visibility = View.GONE
                sceneTree.visibility = View.GONE
                shapeLibrary.visibility = View.GONE
                transformInspector.refresh()
            }
        }, transformInspectorIconParams())
        addView(iconButton("⬡", "Shape Library") {
            val opening = shapeLibrary.visibility != View.VISIBLE
            shapeLibrary.visibility = if (opening) View.VISIBLE else View.GONE
            if (opening) {
                projectMenu.visibility = View.GONE
                sceneTree.visibility = View.GONE
                transformInspector.visibility = View.GONE
            }
        }, shapeLibraryIconParams())
        // Keep Scene History controls beside Shape Library in the floating left icon row.
        addView(iconButton("↶", "Undo") {
            performSceneUndo()
        }, floatingHistoryIconParams(204))
        addView(iconButton("↷", "Redo") {
            performSceneRedo()
        }, floatingHistoryIconParams(252))
        selectionLabel = buildSelectionLabel().apply { visibility = View.GONE }
        meshSelectionState.setFacePairChangeListener {
            post {
                // Any reset/new first-face selection starts a fresh paired Extrude cycle.
                val currentPair = meshSelectionState.facePairSnapshot()
                if (currentPair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED) {
                    // Restore the clean second-outward mesh before discarding its baseline.
                    if (inwardPreview != null) cancelInwardPreview()
                    pairedOutwardExtrudeObjectId = null
                    pairedSecondOutwardExtrudeObjectId = null
                    cameraInput.setPairedScaleInwardEnabled(false)
                    pairedSourceBaseline = null
                    pairedTunnelReady = null
                    inwardTravelDepth = 0f
                }
                singleFaceExtrudeState?.let { state ->
                    if (currentPair.stage != com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED ||
                        currentPair.objectId != state.objectId
                    ) {
                        singleFaceExtrudeState = null
                    } else {
                        val selected = meshSelectionState.snapshot()
                        val lockedFace = currentPair.firstFace
                        if (selected?.objectId == state.objectId && lockedFace != null) {
                            if (selected.positions.contentEquals(lockedFace)) {
                                singleFaceExtrudeState = state.copy(capFace = lockedFace.copyOf())
                            } else {
                                // A different face was tapped; do not treat it as the staged cap.
                                singleFaceExtrudeState = null
                            }
                        }
                    }
                }
                if (::selectionLabel.isInitialized) refreshSelectionState()
                if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
            }
        }
        addView(selectionLabel, bottomLeftParams())
        cameraFpvSwitchIcon = buildCameraFpvSwitchIcon().apply { visibility = View.GONE }
        addView(cameraFpvSwitchIcon, LayoutParams(dp(44), dp(44)).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(dp(8), 0, dp(8), dp(12))
        })
        viewportHint = buildHint().apply { visibility = View.GONE }
        addView(viewportHint, bottomCenterParams())
        editingModePanel = buildEditingModePanel().apply { visibility = View.GONE }
        val editingModeDock = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // The panel remains independently positioned; the toggle lives beside Gizmo Control Axis.
            addView(editingModePanel, LinearLayout.LayoutParams(
                dp(minOf(300, ((resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt() - 24).coerceAtLeast(180))),
                dp(56)
            ).apply { topMargin = dp(4) })
        }
        addView(editingModeDock, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setMargins(dp(8), dp(8), dp(8), 0)
        })

        cameraFpvToolbar = buildCameraFpvToolbar().apply { visibility = View.GONE }
        addView(cameraFpvToolbar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, dp(10), dp(10), 0)
        })
        // Transparent 90dp Animation System dock; opened from the top-right toolbar toggle.
        animationPanel = AnimationPanel(
            context = context,
            onAddKeyframe = { stateId, frame, start, end ->
                val selected = scene.selectedObject()
                if (selected == null || selected.locked) {
                    false
                } else {
                    val range = AnimationFrameRange(start, end)
                    animationEngine.ensureState(stateId, range)
                    animationEngine.setFrameRange(stateId, range)
                    animationEngine.addKeyframe(stateId, selected.id, frame, selected.transform)
                }
            },
            onDeleteKeyframe = { stateId, frame ->
                animationEngine.deleteKeyframesAtFrame(stateId, frame)
            },
            onFrameChanged = { stateId, frame ->
                val tracks = animationEngine.snapshot(stateId)?.tracks.orEmpty()
                var changed = false
                tracks.forEach { track ->
                    val evaluated = animationEngine.evaluate(stateId, track.objectId, frame)
                    if (evaluated != null && scene.updateTransform(track.objectId, evaluated)) {
                        changed = true
                    }
                }
                // Path Motion is evaluated from the same playhead after regular object tracks,
                // so attached FPV cameras follow their own paths on every scrub/playback frame.
                if (pathMotionRuntime.applyFrame(frame) > 0) changed = true
                if (changed) glView.requestRender()
            },
            onFrameRangeChanged = { stateId, start, end ->
                val range = AnimationFrameRange(start, end)
                animationEngine.ensureState(stateId, range)
                animationEngine.setFrameRange(stateId, range)
            },
            onUndoRequested = { stateId -> animationEngine.undo(stateId) },
            onRedoRequested = { stateId -> animationEngine.redo(stateId) },
            onCopyRequested = { stateId, sourceFrame, targetFrame ->
                if (animationEngine.copyKeyframesAtFrame(stateId, sourceFrame, targetFrame)) {
                    animationEngine.snapshot(stateId)
                } else {
                    null
                }
            },
            onRecordToggle = { enabled -> animationRecorder.setRecording(enabled) },
            onInterpolationClick = { showInterpolationPanel() },
            onPathMotionClick = { togglePathMotionPanel() }
        ).apply { visibility = View.GONE }
        addView(
            animationPanel,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.BOTTOM or Gravity.START
            }
        )
        interpolationPanel = InterpolationPanel(
            context = context,
            onSettingsChanged = { settings ->
                val target = animationPanel.activeInterpolationTarget()
                val objectId = scene.selectedObject()?.id
                if (target != null && objectId != null &&
                    animationEngine.setInterpolation(target.first, objectId, target.second, settings)
                ) {
                    glView.requestRender()
                    true
                } else {
                    Toast.makeText(context, "Select a keyframe for the selected object first.", Toast.LENGTH_SHORT).show()
                    false
                }
            },
            onClose = { interpolationPanel.visibility = View.GONE }
        ).apply { visibility = View.GONE }
        addView(interpolationPanel, LayoutParams(dp(252), LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, dp(58), dp(12), 0)
        })
        pathMotionPanel = PathMotionPanel(
            context = context,
            initialData = pathMotionStore.snapshot(),
            targetsProvider = { scene.allObjects().filter { it.type != SceneObjectType.GROUP && it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID } },
            selectedTargetProvider = { scene.selectedObject()?.takeIf { it.type != SceneObjectType.GROUP && it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID } },
            targetPositionProvider = { id ->
                scene.worldTransform(id)?.position
                    ?: scene.getObject(id)?.transform?.position
            },
            onProjectChanged = { data ->
                val saved = updatePathMotionProject(data)
                if (saved) {
                    // Path edits may change the owner's bind pose; recapture it before evaluation.
                    pathMotionRuntime.resetOwnerReferenceTransforms()
                    val frame = if (::animationPanel.isInitialized) {
                        animationPanel.activeTimelineSnapshot()?.currentFrame ?: 0
                    } else 0
                    pathMotionRuntime.applyFrame(frame)
                    glView.requestRender()
                }
                saved
            },
            contentHeightDp = 150,
            onClose = {
                // Closing the floating panel only hides its UI. Draw/Edit mode
                // remains active in the viewport until Done explicitly exits it.
                pathMotionPanel.visibility = View.GONE
            },
            onViewportModeChanged = { enabled, drawing ->
                pathViewportEditor.setActivePathId(pathMotionPanel.selectedPathId())
                pathViewportEditor.setEnabled(enabled)
                pathViewportEditor.setDrawing(drawing)
                glView.requestRender()
            }
        ).apply { visibility = View.GONE }
        val screenWidthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
        addView(pathMotionPanel, LayoutParams(dp(minOf(300, (screenWidthDp - 24).coerceAtLeast(180))), LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END
            setMargins(0, dp(58), dp(12), 0)
        })
        bezierActionToolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.argb(225, 12, 18, 30))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0x665B6B82)
            }
            elevation = dp(14).toFloat()
            addView(ImageButton(context).apply {
                contentDescription = "Add Bezier"
                setImageResource(R.drawable.ic_bezier_confirm)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(22, 163, 74))
                }
                setOnClickListener {
                    if (pathViewportEditor.confirmPreview()) {
                        pathMotionPanel.setProjectData(pathMotionStore.snapshot())
                        glView.requestRender()
                    } else {
                        Toast.makeText(context, "Could not add the Bezier point.", Toast.LENGTH_SHORT).show()
                    }
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(4) })
            addView(ImageButton(context).apply {
                contentDescription = "Cancel Bezier placement"
                setImageResource(R.drawable.ic_bezier_cancel)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.rgb(71, 85, 105))
                }
                setOnClickListener {
                    pathViewportEditor.cancelPreview()
                    glView.requestRender()
                }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            visibility = View.GONE
        }
        addView(bezierActionToolbar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setMargins(0, dp(62), 0, 0)
        })
        refreshSelectionState()
    }

    private fun showInterpolationPanel() {
        val target = animationPanel.activeInterpolationTarget()
        val objectId = scene.selectedObject()?.id
        if (target == null || objectId == null) {
            Toast.makeText(context, "Select a State, object, and keyframe first.", Toast.LENGTH_SHORT).show()
            return
        }
        val current = animationEngine.interpolationSettings(target.first, objectId, target.second)
        if (current == null) {
            Toast.makeText(context, "Select an existing keyframe for this object first.", Toast.LENGTH_SHORT).show()
            return
        }
        val isApplied = animationEngine.hasExplicitInterpolation(target.first, objectId, target.second)
        interpolationPanel.setInterpolation(current, isApplied)
        interpolationPanel.visibility = View.VISIBLE
        interpolationPanel.bringToFront()
    }

    fun onResume() = glView.onResume()
    fun onPause() {
        if (::animationPanel.isInitialized) animationPanel.stopPlayback()
        glView.onPause()
    }

    /** Ask the Activity to launch Android's SAF create-document picker. */
    fun requestSaveProject(projectName: String) {
        if (!scene.renameProject(projectName)) {
            Toast.makeText(context, "Project name cannot be empty", Toast.LENGTH_SHORT).show()
            return
        }
        val safeName = scene.projectIdentity().name
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .ifBlank { "Untitled Project" }
        onSaveRequested("$safeName.${SceneProjectCodec.FILE_EXTENSION}")
    }

    /** Ask the Activity to launch Android's SAF open-document picker. */
    fun requestLoadProject() = onLoadRequested()

    /** Current project Path Motion data, exposed for the upcoming editor controls. */
    fun pathMotionProjectSnapshot(): PathMotionProjectData = pathMotionStore.snapshot()

    /** Replace Path Motion data only when every attachment targets an existing transformable scene object. */
    fun updatePathMotionProject(data: PathMotionProjectData): Boolean {
        val restored = pathMotionStore.restore(data, pathMotionTargetIds(scene.allObjects()))
        if (restored) {
            renderer.setPathMotionPaths(pathMotionStore.snapshot().paths)
            glView.requestRender()
        }
        return restored
    }

    private fun pathMotionTargetIds(objects: List<SceneObject>): Set<String> =
        objects.asSequence()
            .filter { it.type != SceneObjectType.GROUP && !(it.type == SceneObjectType.CAMERA && it.id == com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID) }
            .map { it.id }
            .toSet()

    private fun prunePathMotionAttachments() {
        val current = pathMotionStore.snapshot()
        val validIds = pathMotionTargetIds(scene.allObjects())
        val cleaned = current.copy(attachments = current.attachments.filter { it.targetId in validIds })
        if (cleaned != current) pathMotionStore.restore(cleaned, validIds)
    }

    private fun togglePathMotionPanel() {
        pathMotionPanel.visibility = if (pathMotionPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (pathMotionPanel.visibility == View.VISIBLE) pathMotionPanel.bringToFront()
    }

    /** A Camera Object owns its FPV; opening it never activates or replaces MainViewport's camera rig. */
    private fun enterCameraFpv(id: String) {
        val item = scene.getObject(id) ?: return
        if (item.type != SceneObjectType.CAMERA || item.cameraPerspective == null) return
        if (cameraFpvCameraId == id) return
        if (cameraFpvCameraId != null) exitCameraFpv()
        cameraFpvSavedVisibility = (0 until childCount).map { getChildAt(it) to getChildAt(it).visibility }
        cameraFpvPreviousComposition = selectedComposition
        selectedComposition = item.cameraPerspective.selectedComposition
        // Preserve the previously selected Shape as the orbit center before selecting the Camera.
        cameraFpvOrbitTargetId = scene.selectedObject()?.takeIf {
            it.id != id && it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP
        }?.id ?: lastNonCameraSelectionId?.takeIf { targetId ->
            scene.getObject(targetId)?.let { it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP } == true
        }
        cameraFpvCameraId = id
        scene.selectObject(id)
        setFpvOrbitTarget(id, cameraFpvOrbitTargetId)
        renderer.setFpvCameraId(id)
        cameraFpvSavedVisibility?.forEach { (child, _) ->
            if (child !== glView && child !== cameraFpvToolbar) child.visibility = View.GONE
        }
        glView.visibility = View.VISIBLE
        cameraFpvToolbar.visibility = View.VISIBLE
        glView.requestRender()
    }

    private fun exitCameraFpv() {
        renderer.setFpvCameraId(null)
        cameraFpvCameraId = null
        cameraFpvOrbitTargetId = null
        cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
        selectedComposition = cameraFpvPreviousComposition ?: CameraCompositionMode.FULL_LANDSCAPE
        cameraFpvPreviousComposition = null
        cameraFpvSavedVisibility?.forEach { (child, visibility) ->
            if (child !== cameraFpvToolbar) child.visibility = visibility
        }
        cameraFpvSavedVisibility = null
        cameraFpvToolbar.visibility = View.GONE
        refreshSelectionState()
        glView.requestRender()
    }

    private fun buildCameraFpvToolbar(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(4), dp(4), dp(4))
        background = roundedBackground(Color.argb(205, 12, 18, 30), 12)
        addView(GlossyIconView(context, GlossyIcon.SETTINGS, "Camera View Adjustment").apply {
            setOnClickListener {
                cameraSettingsExpanded = !cameraSettingsExpanded
                cameraSettingsScroll.visibility = if (cameraSettingsExpanded) View.VISIBLE else View.GONE
                if (cameraSettingsExpanded) refreshCameraSettingsPanel()
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(GlossyIconView(context, GlossyIcon.CLOSE, "Exit Camera FPV").apply {
            setOnClickListener { exitCameraFpv() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    /** Camera-only gestures: orbit, translation and pinch are deliberately separated. */
    private fun handleCameraFpvTouch(event: MotionEvent): Boolean {
        val id = cameraFpvCameraId ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cameraFpvLastX = event.x
                cameraFpvLastY = event.y
                cameraFpvGestureMoved = false
                cameraFpvMultiTouchGesture = false
                cameraFpvLastPinchDistance = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                cameraFpvGestureMoved = true
                cameraFpvMultiTouchGesture = true
                if (event.pointerCount >= 2) {
                    cameraFpvLastPinchDistance = kotlin.math.hypot(
                        event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)
                    )
                    cameraFpvLastMidX = (event.getX(0) + event.getX(1)) * 0.5f
                    cameraFpvLastMidY = (event.getY(0) + event.getY(1)) * 0.5f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val world = scene.worldTransform(id) ?: return true
                val perspective = scene.getObject(id)?.cameraPerspective ?: return true
                if (event.pointerCount >= 2) {
                    val distance = kotlin.math.hypot(
                        event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)
                    )
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    val panX = midX - cameraFpvLastMidX
                    val panY = midY - cameraFpvLastMidY

                    // Match MainViewport's two-finger workflow: pinch changes camera
                    // distance (dolly), while midpoint movement pans independently.
                    if (cameraFpvLastPinchDistance > 0f && distance > 0f) {
                        val zoomAmount = (cameraFpvLastPinchDistance - distance) * 0.0055f
                        dollyFpvCamera(id, perspective, zoomAmount)
                    }
                    if (kotlin.math.abs(panX) > 0.01f || kotlin.math.abs(panY) > 0.01f) {
                        panFpvCamera(id, panX, panY, perspective)
                    }
                    cameraFpvLastPinchDistance = distance
                    cameraFpvLastMidX = midX
                    cameraFpvLastMidY = midY
                    cameraFpvGestureMoved = true
                } else if (!cameraFpvMultiTouchGesture) {
                    val dx = event.x - cameraFpvLastX
                    val dy = event.y - cameraFpvLastY
                    if (kotlin.math.abs(dx) > 1f || kotlin.math.abs(dy) > 1f) {
                        cameraFpvGestureMoved = true
                    }
                    if (cameraFpvGestureMoved) {
                        // Use the exact same yaw/pitch orbit response as Internal PerspectiveView.
                        // Both swipe axes orbit the focal point; neither translates the Camera.
                        orbitFpvCamera(id, dx, dy, perspective)
                    }
                }
                cameraFpvLastX = event.x
                cameraFpvLastY = event.y
                glView.requestRender()
            }
            MotionEvent.ACTION_UP -> {
                if (!cameraFpvGestureMoved && !cameraFpvMultiTouchGesture) {
                    val hitId = renderer.pickObjectAtScreen(event.x, event.y)
                    if (hitId != null && hitId != id && scene.selectObject(hitId)) {
                        val hit = scene.getObject(hitId)
                        cameraFpvOrbitTargetId = hit?.takeIf {
                            it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP
                                && scene.isEffectivelyVisible(it.id)
                        }?.id
                        if (cameraFpvOrbitTargetId != null) lastNonCameraSelectionId = cameraFpvOrbitTargetId
                        setFpvOrbitTarget(id, cameraFpvOrbitTargetId)
                        sceneTree.refresh()
                        refreshSelectionState()
                    }
                }
                cameraFpvLastPinchDistance = 0f
                cameraFpvGestureMoved = false
                cameraFpvMultiTouchGesture = false
                glView.requestRender()
            }
            MotionEvent.ACTION_CANCEL -> {
                cameraFpvLastPinchDistance = 0f
                cameraFpvGestureMoved = false
                cameraFpvMultiTouchGesture = false
            }
        }
        return true
    }

    /**
     * The orbit center uses the same transformed mesh-bounds center as Internal
     * PerspectiveView. The active FPV Camera itself is never an orbit target.
     */
    private fun fpvOrbitBaseCenter(targetId: String?): com.crafts3d.ph.scene.Vector3 {
        val item = targetId?.let { scene.getObject(it) }?.takeIf {
            it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP &&
                scene.isEffectivelyVisible(it.id)
        } ?: return com.crafts3d.ph.scene.Vector3()

        val positions = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(generated.remaining()).also { generated.get(it) }
        }
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (index in positions.indices step 3) {
            if (index + 2 >= positions.size) break
            val x = positions[index]
            val y = positions[index + 1]
            val z = positions[index + 2]
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
            minX = minOf(minX, x); minY = minOf(minY, y); minZ = minOf(minZ, z)
            maxX = maxOf(maxX, x); maxY = maxOf(maxY, y); maxZ = maxOf(maxZ, z)
        }
        if (!minX.isFinite() || !minY.isFinite() || !minZ.isFinite() ||
            !maxX.isFinite() || !maxY.isFinite() || !maxZ.isFinite()
        ) return scene.worldTransform(item.id)?.position ?: item.transform.position

        val localCenter = floatArrayOf((minX + maxX) * 0.5f, (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f, 1f)
        val worldMatrix = scene.worldMatrix(item.id) ?: return scene.worldTransform(item.id)?.position
            ?: item.transform.position
        val transformed = FloatArray(4)
        Matrix.multiplyMV(transformed, 0, worldMatrix, 0, localCenter, 0)
        if (transformed.any { !it.isFinite() } || kotlin.math.abs(transformed[3]) < 0.000001f) {
            return scene.worldTransform(item.id)?.position ?: item.transform.position
        }
        return com.crafts3d.ph.scene.Vector3(
            transformed[0] / transformed[3],
            transformed[1] / transformed[3],
            transformed[2] / transformed[3]
        )
    }

    /** Re-anchor the independent FPV Camera while preserving its relative viewing offset. */
    private fun setFpvOrbitTarget(id: String, targetId: String?) {
        val item = scene.getObject(id) ?: return
        val perspective = item.cameraPerspective ?: return
        val world = scene.worldTransform(id) ?: return
        val center = fpvOrbitBaseCenter(targetId)
        cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
        val shiftX = center.x - perspective.target.x
        val shiftY = center.y - perspective.target.y
        val shiftZ = center.z - perspective.target.z
        val position = world.position.copy(
            x = world.position.x + shiftX,
            y = world.position.y + shiftY,
            z = world.position.z + shiftZ
        )
        val distance = CameraOrbitMath.distance(position, center)
        val angles = CameraOrbitMath.angles(position, center)
        if (!scene.updateWorldPosition(id, position)) return
        scene.updateWorldRotation(id, CameraOrbitMath.lookRotationEuler(position, center))
        scene.updateCameraPerspective(id, perspective.copy(
            yaw = angles.yaw, pitch = angles.pitch, distance = distance, target = center
        ))
    }

    /** Orbit only this Added Camera using the same math and sensitivity as Camera3D.orbit(). */
    private fun orbitFpvCamera(
        id: String,
        deltaX: Float,
        deltaY: Float,
        perspective: com.crafts3d.ph.scene.CameraPerspectiveState
    ) {
        if (!deltaX.isFinite() || !deltaY.isFinite()) return
        val targetExists = cameraFpvOrbitTargetId?.let { targetId ->
            scene.getObject(targetId)?.let {
                it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP &&
                    scene.isEffectivelyVisible(it.id)
            } == true
        } ?: false
        if (!targetExists && cameraFpvOrbitTargetId != null) {
            cameraFpvOrbitTargetId = null
            cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3()
        }
        val baseCenter = fpvOrbitBaseCenter(cameraFpvOrbitTargetId)
        val center = com.crafts3d.ph.scene.Vector3(
            baseCenter.x + cameraFpvPanOffset.x,
            baseCenter.y + cameraFpvPanOffset.y,
            baseCenter.z + cameraFpvPanOffset.z
        )
        val world = scene.worldTransform(id) ?: return
        val distance = CameraOrbitMath.distance(world.position, center)
        val current = CameraOrbitMath.angles(world.position, center)
        val next = CameraOrbitMath.orbit(current.yaw, current.pitch, deltaX, deltaY)
        val position = CameraOrbitMath.position(center, next.yaw, next.pitch, distance)
        if (!scene.updateWorldPosition(id, position)) return
        if (!scene.updateWorldRotation(id, CameraOrbitMath.lookRotationEuler(position, center))) return
        scene.updateCameraPerspective(id, perspective.copy(
            yaw = next.yaw, pitch = next.pitch, distance = distance, target = center
        ))
    }

    /** Match Camera3D.pan(): translate both the focal point and Camera by one shared offset. */
    private fun panFpvCamera(
        id: String,
        deltaX: Float,
        deltaY: Float,
        perspective: com.crafts3d.ph.scene.CameraPerspectiveState
    ) {
        val world = scene.worldTransform(id) ?: return
        if (!deltaX.isFinite() || !deltaY.isFinite()) return
        val angles = CameraOrbitMath.angles(world.position, perspective.target)
        val distance = CameraOrbitMath.distance(world.position, perspective.target)
        val offset = CameraOrbitMath.panOffset(angles.yaw, angles.pitch, deltaX, deltaY, distance)
        val position = world.position.copy(
            x = world.position.x + offset.x,
            y = world.position.y + offset.y,
            z = world.position.z + offset.z
        )
        val target = com.crafts3d.ph.scene.Vector3(
            perspective.target.x + offset.x,
            perspective.target.y + offset.y,
            perspective.target.z + offset.z
        )
        if (!scene.updateWorldPosition(id, position)) return
        cameraFpvPanOffset = com.crafts3d.ph.scene.Vector3(
            cameraFpvPanOffset.x + offset.x,
            cameraFpvPanOffset.y + offset.y,
            cameraFpvPanOffset.z + offset.z
        )
        scene.updateCameraPerspective(id, perspective.copy(target = target, distance = distance))
    }

    /** Match Camera3D.zoom(): change radius around the focal point, not FOV or camera aim. */
    private fun dollyFpvCamera(
        id: String,
        perspective: com.crafts3d.ph.scene.CameraPerspectiveState,
        zoomAmount: Float
    ) {
        val world = scene.worldTransform(id) ?: return
        if (!zoomAmount.isFinite()) return
        val distance = CameraOrbitMath.distance(world.position, perspective.target)
        val nextDistance = (distance * kotlin.math.exp(zoomAmount.toDouble()).toFloat())
            .coerceIn(0.0001f, 1_000_000f)
        val angles = CameraOrbitMath.angles(world.position, perspective.target)
        val position = CameraOrbitMath.position(perspective.target, angles.yaw, angles.pitch, nextDistance)
        if (!scene.updateWorldPosition(id, position)) return
        scene.updateWorldRotation(id, CameraOrbitMath.lookRotationEuler(position, perspective.target))
        scene.updateCameraPerspective(id, perspective.copy(
            yaw = angles.yaw, pitch = angles.pitch, distance = nextDistance
        ))
    }

    private fun buildCameraPerspectiveToolbar(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(GlossyIconView(context, GlossyIcon.CAMERA, "Camera List").apply {
            setOnClickListener {
                cameraListExpanded = !cameraListExpanded
                cameraListPanel.visibility = if (cameraListExpanded) View.VISIBLE else View.GONE
                if (cameraListExpanded) {
                    cameraSettingsScroll.visibility = View.GONE
                    cameraSettingsExpanded = false
                    projectMenu.visibility = View.GONE
                    shapeLibrary.visibility = View.GONE
                    sceneTree.visibility = View.GONE
                    transformInspector.visibility = View.GONE
                    refreshCameraListPanel()
                }
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(GlossyIconView(context, GlossyIcon.SUN, "Lights Panel").apply {
            setOnClickListener {
                lightsPanelExpanded = !lightsPanelExpanded
                lightsPanel.visibility = if (lightsPanelExpanded) View.VISIBLE else View.GONE
                if (lightsPanelExpanded) {
                    cameraListExpanded = false
                    cameraListPanel.visibility = View.GONE
                    cameraSettingsExpanded = false
                    cameraSettingsScroll.visibility = View.GONE
                    projectMenu.visibility = View.GONE
                    shapeLibrary.visibility = View.GONE
                    sceneTree.visibility = View.GONE
                    transformInspector.visibility = View.GONE
                    refreshLightsPanel()
                    manualRigSkinBinding = null
                }
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun buildLightsPanel(): ScrollView = ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(8), dp(9), dp(8))
            background = roundedBackground(Color.argb(242, 17, 24, 38), 12)
        })
        refreshLightsPanel()
    }

    private fun refreshLightsPanel() {
        if (!::lightsPanel.isInitialized) return
        // Rebuilding the panel removes its EditTexts. Defer refresh while a numeric
        // field owns focus so every typed digit remains in the same live input.
        val focusedView = lightsPanel.findFocus()
        if (focusedView is EditText && focusedView.hasFocus()) return
        val content = lightsPanel.getChildAt(0) as? LinearLayout ?: return
        content.removeAllViews()
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "LIGHTS"
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, dp(28), 1f))
            addView(GlossyIconView(context, GlossyIcon.CLOSE, "Close Lights Panel").apply {
                setOnClickListener {
                    lightsPanelExpanded = false
                    lightsPanel.visibility = View.GONE
                }
            }, LinearLayout.LayoutParams(dp(32), dp(32)))
        }
        content.addView(heading)

        fun section(title: String, expanded: Boolean, onToggle: () -> Unit) {
            content.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(5), 0, dp(5), 0)
                background = roundedBackground(Color.rgb(34, 47, 64), 6)
                isClickable = true
                isFocusable = true
                setOnClickListener { onToggle() }
                addView(TextView(context).apply {
                    text = title
                    textSize = 11f
                    setTextColor(Color.WHITE)
                }, LinearLayout.LayoutParams(0, dp(32), 1f))
                addView(GlossyIconView(context, if (expanded) GlossyIcon.CHEVRON_DOWN else GlossyIcon.COLLAPSE, title),
                    LinearLayout.LayoutParams(dp(28), dp(28)))
            }, LinearLayout.LayoutParams(-1, dp(32)).apply { topMargin = dp(5) })
        }

        val lightSnapshot = lightManager.allLights()
        val enabledRenderableLights = lightSnapshot.count { it.enabled && it.properties.isValid() }
        val renderedLightCount = enabledRenderableLights.coerceAtMost(Renderer3D.MAX_RENDER_LIGHTS)
        val overflowLightCount = (enabledRenderableLights - Renderer3D.MAX_RENDER_LIGHTS).coerceAtLeast(0)
        content.addView(TextView(context).apply {
            text = buildString {
                append("Renderer: $renderedLightCount/${Renderer3D.MAX_RENDER_LIGHTS} rendered  ·  Enabled: $enabledRenderableLights")
                if (overflowLightCount > 0) append("\\n$overflowLightCount enabled light(s) not rendered — selected enabled light is prioritized.")
            }
            textSize = 9f
            setTextColor(if (overflowLightCount > 0) Color.rgb(255, 190, 105) else Color.LTGRAY)
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = roundedBackground(Color.rgb(27, 37, 51), 5)
        }, LinearLayout.LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })

        content.addView(TextView(context).apply {
            text = "Add Light"
            textSize = 10f
            setTextColor(Color.LTGRAY)
            setPadding(dp(4), dp(7), 0, dp(3))
        })
        val addRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addLightButton(label: String, type: LightType) {
            addRow.addView(TextView(context).apply {
                text = "+ $label"
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.rgb(42, 91, 132), 6)
                setOnClickListener {
                    val added = lightManager.tryAddLight(type)
                    if (added == null) {
                        Toast.makeText(context, "Maximum of 256 lights reached", Toast.LENGTH_SHORT).show()
                    } else {
                        scene.clearSelection()
                        glView.requestRender()
                        if (::sceneTree.isInitialized) sceneTree.refresh()
                    }
                    refreshLightsPanel()
                }
            }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(4) })
        }
        addLightButton("Directional", LightType.DIRECTIONAL)
        addLightButton("Point", LightType.POINT)
        addLightButton("Spot", LightType.SPOT)
        content.addView(addRow, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(4) })

        section("Light Properties", lightPropertiesSectionExpanded) {
            lightPropertiesSectionExpanded = !lightPropertiesSectionExpanded
            refreshLightsPanel()
        }
        if (lightPropertiesSectionExpanded) {
            val selected = lightManager.selectedLight()
            if (selected == null) {
                content.addView(TextView(context).apply {
                    text = "Select a light to view its properties."
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(6), dp(4), dp(6))
                })
            } else {
                content.addView(TextView(context).apply {
                    text = "${selected.name} · ${selected.type.name.lowercase().replaceFirstChar { it.uppercase() }}"
                    textSize = 10f
                    setTextColor(Color.WHITE)
                    setPadding(dp(4), dp(6), dp(4), 0)
                })

                content.addView(TextView(context).apply {
                    text = "Edit Transform  ·  Position / Rotation / Scale"
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.rgb(42, 91, 132), 6)
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Edit selected light transform"
                    setOnClickListener { showLightTransformDialog(selected) }
                }, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(5) })

                val parentObject = selected.parentObjectId?.let { id -> scene.getObject(id) }
                content.addView(TextView(context).apply {
                    text = if (parentObject == null) "Parent: None (World Space)" else "Parent: ${parentObject.name}"
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(8), dp(4), dp(2))
                })
                val parentingRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                parentingRow.addView(TextView(context).apply {
                    text = if (selected.parentObjectId == null) "Attach to Object" else "Change Parent"
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = roundedBackground(Color.rgb(42, 91, 132), 6)
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val candidates = scene.allObjects().filter {
                            it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP
                        }
                        if (candidates.isEmpty()) {
                            Toast.makeText(context, "Add a scene object first.", Toast.LENGTH_SHORT).show()
                        } else {
                            val labels = candidates.map { "${it.name} · ${it.type.name.lowercase()}" }.toTypedArray()
                            android.app.AlertDialog.Builder(context)
                                .setTitle("Attach Light to Object")
                                .setItems(labels) { _, which ->
                                    val target = candidates[which]
                                    val attached = com.crafts3d.ph.scene.LightTransformResolver.attachPreservingWorld(
                                        selected, target.id, scene.allObjects()
                                    )
                                    if (attached != null && lightManager.updateLight(attached)) {
                                        Toast.makeText(context, "Attached to ${target.name} — world position preserved.", Toast.LENGTH_SHORT).show()
                                        refreshLightsPanel()
                                    } else {
                                        Toast.makeText(context, "Cannot attach without changing the light's world transform.", Toast.LENGTH_LONG).show()
                                    }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }
                }, LinearLayout.LayoutParams(0, dp(34), 1f))
                if (selected.parentObjectId != null) {
                    parentingRow.addView(TextView(context).apply {
                        text = "Detach"
                        textSize = 10f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.rgb(91, 65, 48), 6)
                        setPadding(dp(8), dp(7), dp(8), dp(7))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            val detached = com.crafts3d.ph.scene.LightTransformResolver.detachPreservingWorld(selected, scene.allObjects())
                            if (lightManager.updateLight(detached)) {
                                refreshLightsPanel()
                            }
                        }
                    }, LinearLayout.LayoutParams(dp(82), dp(34)).apply { leftMargin = dp(6) })
                }
                content.addView(parentingRow, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(5) })

                val matchingPresets = com.crafts3d.ph.scene.LightPreset.values()
                    .filter { it.lightType == selected.type }
                content.addView(TextView(context).apply {
                    text = "Presets"
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(7), 0, dp(3))
                })
                val presetRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                matchingPresets.forEach { preset ->
                    presetRow.addView(TextView(context).apply {
                        text = preset.displayName
                        textSize = 9f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        setPadding(dp(7), 0, dp(7), 0)
                        background = roundedBackground(Color.rgb(55, 82, 112), 6)
                        contentDescription = "Apply ${preset.displayName} light preset"
                        setOnClickListener {
                            val updated = preset.applyTo(selected)
                            if (updated != null && lightManager.updateLight(updated)) {
                                glView.requestRender()
                                refreshLightsPanel()
                                Toast.makeText(context, "${preset.displayName} preset applied", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Could not apply light preset", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                        marginEnd = dp(5)
                    })
                }
                content.addView(presetRow, LinearLayout.LayoutParams(-1, dp(34)))

                fun propertySlider(
                    label: String,
                    minValue: Float,
                    maxValue: Float,
                    step: Float,
                    currentValue: Float,
                    onChange: (Float) -> Unit
                ) {
                    val safeValue = currentValue.coerceIn(minValue, maxValue)
                    val sliderSteps = (((maxValue - minValue) / step) + 0.5f).toInt().coerceAtLeast(1)
                    val valueInput = EditText(context).apply {
                        setSingleLine(true)
                        setSelectAllOnFocus(true)
                        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                        inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                            android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or
                            android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                        textSize = 10f
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        setPadding(dp(2), 0, dp(2), 0)
                        background = roundedBackground(Color.rgb(37, 51, 68), 5)
                        setText(String.format(java.util.Locale.US, "%.2f", safeValue))
                        contentDescription = "$label numeric value"
                    }
                    val slider = SeekBar(context).apply {
                        max = sliderSteps
                        progress = (((safeValue - minValue) / step) + 0.5f).toInt().coerceIn(0, sliderSteps)
                    }
                    fun commitNumericValue() {
                        val parsed = valueInput.text.toString().trim().toFloatOrNull()
                        if (parsed == null || !parsed.isFinite()) {
                            valueInput.setText(String.format(java.util.Locale.US, "%.2f", safeValue))
                            return
                        }
                        val normalized = parsed.coerceIn(minValue, maxValue)
                        onChange(normalized)
                        slider.progress = (((normalized - minValue) / step) + 0.5f).toInt().coerceIn(0, sliderSteps)
                        valueInput.setText(String.format(java.util.Locale.US, "%.2f", normalized))
                        glView.requestRender()
                        post { refreshLightsPanel() }
                    }
                    valueInput.setOnFocusChangeListener { _, hasFocus ->
                        if (!hasFocus) commitNumericValue()
                    }
                    valueInput.setOnEditorActionListener { _, actionId, _ ->
                        if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                            actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO
                        ) {
                            commitNumericValue()
                            valueInput.clearFocus()
                            true
                        } else false
                    }
                    slider.isEnabled = true
                    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                            if (!fromUser) return
                            val next = (minValue + progress * step).coerceIn(minValue, maxValue)
                            onChange(next)
                            valueInput.setText(String.format(java.util.Locale.US, "%.2f", next))
                            glView.requestRender()
                        }
                        override fun onStartTrackingTouch(seekBar: SeekBar?) {
                            scene.beginHistoryTransaction()
                        }
                        override fun onStopTrackingTouch(seekBar: SeekBar?) {
                            scene.endHistoryTransaction()
                            refreshLightsPanel()
                        }
                    })
                    content.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(TextView(context).apply {
                            text = label
                            textSize = 10f
                            setTextColor(Color.LTGRAY)
                        }, LinearLayout.LayoutParams(dp(76), dp(34)))
                        addView(slider, LinearLayout.LayoutParams(0, dp(34), 1f))
                        addView(valueInput, LinearLayout.LayoutParams(dp(58), dp(30)).apply {
                            marginStart = dp(5)
                        })
                    }, LinearLayout.LayoutParams(-1, dp(36)))
                }

                content.addView(TextView(context).apply {
                    text = "Color"
                    textSize = 10f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(4), dp(5), 0, dp(2))
                })
                val colorRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                listOf(
                    Color.WHITE, Color.rgb(255, 224, 170), Color.rgb(255, 90, 70),
                    Color.rgb(80, 170, 255), Color.rgb(130, 255, 170), Color.rgb(190, 130, 255)
                ).forEach { color ->
                    colorRow.addView(TextView(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(5).toFloat()
                            setColor(color)
                            setStroke(dp(if (selected.properties.color == color) 3 else 1),
                                if (selected.properties.color == color) Color.WHITE else Color.DKGRAY)
                        }
                        contentDescription = "Set light color"
                        setOnClickListener {
                            lightManager.updateLight(selected.copy(
                                properties = selected.properties.copy(color = color)
                            ))
                            glView.requestRender()
                            refreshLightsPanel()
                        }
                    }, LinearLayout.LayoutParams(dp(27), dp(24)).apply { marginEnd = dp(6) })
                }
                colorRow.addView(TextView(context).apply {
                    text = "Custom RGB"
                    textSize = 9f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setPadding(dp(6), 0, dp(6), 0)
                    background = roundedBackground(Color.rgb(55, 82, 112), 5)
                    contentDescription = "Choose custom RGB light color"
                    setOnClickListener {
                        var red = Color.red(selected.properties.color)
                        var green = Color.green(selected.properties.color)
                        var blue = Color.blue(selected.properties.color)
                        val editor = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(18), dp(8), dp(18), dp(4))
                        }
                        val preview = TextView(context).apply {
                            gravity = Gravity.CENTER
                            textSize = 12f
                            setTextColor(Color.WHITE)
                            setPadding(dp(8), dp(8), dp(8), dp(8))
                        }
                        fun updatePreview() {
                            val color = Color.rgb(red, green, blue)
                            preview.text = "#%02X%02X%02X".format(red, green, blue)
                            preview.background = roundedBackground(color, 7)
                        }
                        editor.addView(preview, LinearLayout.LayoutParams(-1, dp(42)).apply {
                            bottomMargin = dp(8)
                        })
                        fun addChannel(label: String, initial: Int, update: (Int) -> Unit) {
                            val valueLabel = TextView(context).apply {
                                text = initial.toString()
                                textSize = 10f
                                setTextColor(Color.WHITE)
                                gravity = Gravity.CENTER
                            }
                            editor.addView(LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                addView(TextView(context).apply {
                                    text = label
                                    textSize = 11f
                                    setTextColor(Color.LTGRAY)
                                }, LinearLayout.LayoutParams(dp(30), dp(36)))
                                addView(SeekBar(context).apply {
                                    max = 255
                                    progress = initial
                                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                                        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                                            if (!fromUser) return
                                            update(progress)
                                            valueLabel.text = progress.toString()
                                            updatePreview()
                                        }
                                        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                                        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                                    })
                                }, LinearLayout.LayoutParams(0, dp(36), 1f))
                                addView(valueLabel, LinearLayout.LayoutParams(dp(34), dp(36)))
                            })
                        }
                        addChannel("R", red) { red = it }
                        addChannel("G", green) { green = it }
                        addChannel("B", blue) { blue = it }
                        updatePreview()
                        android.app.AlertDialog.Builder(context)
                            .setTitle("Custom RGB Color")
                            .setView(editor)
                            .setPositiveButton("Apply") { _, _ ->
                                lightManager.updateLight(selected.copy(
                                    properties = selected.properties.copy(color = Color.rgb(red, green, blue))
                                ))
                                glView.requestRender()
                                refreshLightsPanel()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }, LinearLayout.LayoutParams(dp(76), dp(26)).apply { marginStart = dp(2) })
                content.addView(colorRow, LinearLayout.LayoutParams(-1, dp(30)))

                propertySlider(
                    "Intensity", 0f, 100f, 0.1f, selected.properties.intensity
                ) { value ->
                    lightManager.updateLight(selected.copy(
                        properties = selected.properties.copy(intensity = value)
                    ))
                }

                if (selected.type != LightType.DIRECTIONAL) {
                    propertySlider(
                        "Range", 0.01f, 100f, 0.01f, selected.properties.range.coerceIn(0.01f, 100f)
                    ) { value ->
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(range = value)
                        ))
                    }
                }

                if (selected.type == LightType.SPOT) {
                    propertySlider(
                        "Inner Cone", 0f, 89f, 0.1f, selected.properties.innerConeDegrees
                    ) { value ->
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(
                                innerConeDegrees = value,
                                outerConeDegrees = selected.properties.outerConeDegrees.coerceAtLeast(value)
                            )
                        ))
                    }
                    propertySlider(
                        "Outer Cone", selected.properties.innerConeDegrees, 89.9f, 0.1f,
                        selected.properties.outerConeDegrees
                    ) { value ->
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(
                                outerConeDegrees = value.coerceAtLeast(selected.properties.innerConeDegrees)
                            )
                        ))
                    }
                }

                content.addView(TextView(context).apply {
                    text = "Note: One shadow-casting light per type is rendered at a time."
                    textSize = 9f
                    setTextColor(Color.LTGRAY)
                    setPadding(dp(2), dp(4), dp(2), dp(4))
                }, LinearLayout.LayoutParams(-1, LayoutParams.WRAP_CONTENT))

                val shadowToggle = TextView(context).apply {
                    text = if (selected.properties.castShadows) "Cast Shadows: ON" else "Cast Shadows: OFF"
                    textSize = 10f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = roundedBackground(
                        if (selected.properties.castShadows) Color.rgb(42, 91, 68) else Color.rgb(75, 65, 58), 6
                    )
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Toggle shadows for selected light"
                    setOnClickListener {
                        lightManager.updateLight(selected.copy(
                            properties = selected.properties.copy(castShadows = !selected.properties.castShadows)
                        ))
                        glView.requestRender()
                        refreshLightsPanel()
                    }
                }
                content.addView(shadowToggle, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(8) })

                propertySlider(
                    "Shadow Softness", 0f, 4f, 0.1f, selected.properties.shadowSoftness
                ) { value ->
                    lightManager.updateLight(selected.copy(
                        properties = selected.properties.copy(shadowSoftness = value)
                    ))
                }
                propertySlider(
                    "Shadow Bias", 0.001f, 0.05f, 0.001f, selected.properties.shadowBias
                ) { value ->
                    lightManager.updateLight(selected.copy(
                        properties = selected.properties.copy(shadowBias = value)
                    ))
                }

                val qualityRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(context).apply {
                        text = "Shadow Quality"
                        textSize = 10f
                        setTextColor(Color.LTGRAY)
                    }, LinearLayout.LayoutParams(dp(76), dp(34)))
                    addView(TextView(context).apply {
                        text = selected.properties.shadowQuality.name.lowercase().replaceFirstChar { it.uppercase() }
                        textSize = 10f
                        gravity = Gravity.CENTER
                        setTextColor(Color.WHITE)
                        background = roundedBackground(Color.rgb(55, 82, 112), 6)
                        setPadding(dp(8), dp(5), dp(8), dp(5))
                        isClickable = true
                        isFocusable = true
                        contentDescription = "Choose shadow map quality"
                        setOnClickListener {
                            val options = com.crafts3d.ph.scene.ShadowQuality.values()
                            android.app.AlertDialog.Builder(context)
                                .setTitle("Shadow Quality")
                                .setItems(options.map { "${it.name.lowercase().replaceFirstChar { ch -> ch.uppercase() }} · ${it.resolution}px" }.toTypedArray()) { _, which ->
                                    lightManager.updateLight(selected.copy(
                                        properties = selected.properties.copy(shadowQuality = options[which])
                                    ))
                                    glView.requestRender()
                                    refreshLightsPanel()
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }, LinearLayout.LayoutParams(0, dp(30), 1f))
                }
                content.addView(qualityRow, LinearLayout.LayoutParams(-1, dp(36)))
            }
        }
    }

    private fun showLightTransformDialog(light: com.crafts3d.ph.scene.SceneLight) {
        val original = light.transform
        val fields = linkedMapOf<String, EditText>()
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }

        fun addVectorSection(title: String, values: com.crafts3d.ph.scene.Vector3, prefix: String) {
            form.addView(TextView(context).apply {
                text = title
                textSize = 12f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(0, dp(7), 0, dp(3))
            })
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            listOf("X" to values.x, "Y" to values.y, "Z" to values.z).forEach { (axis, value) ->
                val key = "$prefix$axis"
                val input = EditText(context).apply {
                    setSingleLine(true)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                        android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or
                        android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setText(value.toString())
                    hint = axis
                    contentDescription = "$title $axis"
                }
                fields[key] = input
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply {
                        text = axis
                        textSize = 9f
                        gravity = Gravity.CENTER
                        setTextColor(Color.LTGRAY)
                    })
                    addView(input, LinearLayout.LayoutParams(-1, dp(42)))
                }, LinearLayout.LayoutParams(0, dp(62), 1f).apply {
                    if (axis != "Z") marginEnd = dp(7)
                })
            }
            form.addView(row)
        }

        addVectorSection("Position", original.position, "p")
        addVectorSection("Rotation (degrees)", original.rotation, "r")
        addVectorSection("Scale (positive values)", original.scale, "s")

        val dialog = android.app.AlertDialog.Builder(context)
            .setTitle("Light Transform · ${light.name}")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                fun read(key: String): Float? = fields[key]?.text?.toString()?.trim()
                    ?.toFloatOrNull()?.takeIf { it.isFinite() }
                val values = listOf("pX", "pY", "pZ", "rX", "rY", "rZ", "sX", "sY", "sZ")
                    .map { read(it) }
                if (values.any { it == null }) {
                    Toast.makeText(context, "Enter a valid number in every field.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val v = values.filterNotNull()
                if (v[6] <= 0f || v[7] <= 0f || v[8] <= 0f) {
                    Toast.makeText(context, "Scale values must be greater than zero.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val nextTransform = original.copy(
                    position = com.crafts3d.ph.scene.Vector3(v[0], v[1], v[2]),
                    rotation = com.crafts3d.ph.scene.Vector3(v[3], v[4], v[5]),
                    scale = com.crafts3d.ph.scene.Vector3(v[6], v[7], v[8])
                )
                if (!lightManager.updateLight(light.copy(transform = nextTransform))) {
                    Toast.makeText(context, "Could not apply light transform.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                glView.requestRender()
                refreshLightsPanel()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun lightsPanelParams() = LayoutParams(dp(248), dp(280)).apply {
        gravity = Gravity.TOP or Gravity.END
        setMargins(0, dp(104), dp(12), 0)
    }

    private fun buildCameraListPanel(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), dp(5), dp(6), dp(5))
        background = roundedBackground(Color.argb(238, 17, 24, 38), 10)
        addView(TextView(context).apply {
            text = "CAMERAS"
            setTextColor(Color.WHITE)
            textSize = 10f
        }, LinearLayout.LayoutParams(-1, dp(20)))
        refreshCameraListPanel()
    }

    private fun refreshCameraListPanel() {
        if (!::cameraListPanel.isInitialized) return
        while (cameraListPanel.childCount > 1) cameraListPanel.removeViewAt(1)
        val addCameraAction = {
            val added = scene.performHistoryAction {
                scene.addCamera()?.also { scene.selectObject(it.id) }
            }
            if (added != null) {
                // The new Camera is a real Scene object and becomes selected for placement.
                sceneTree.refresh()
                refreshSelectionState()
                refreshCameraListPanel()
            } else {
                Toast.makeText(context, "Could not add Camera", Toast.LENGTH_SHORT).show()
            }
        }
        val add = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Add Camera"
            isClickable = true
            isFocusable = true
            setOnClickListener { addCameraAction() }
            addView(GlossyIconView(context, GlossyIcon.CAMERA, "Add Camera").apply {
                setOnClickListener { addCameraAction() }
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(TextView(context).apply {
                text = "+"
                textSize = 16f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = roundedBackground(Color.rgb(35, 118, 190), 7)
                setOnClickListener { addCameraAction() }
            }, LinearLayout.LayoutParams(dp(24), dp(28)).apply {
                marginStart = dp(3)
            })
        }
        cameraListPanel.addView(add, LinearLayout.LayoutParams(-1, dp(38)))
        scene.allObjects()
            .filter {
                it.type == SceneObjectType.CAMERA &&
                    it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            }
            .forEach { item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val isDefaultCamera = item.id == com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            val name = TextView(context).apply {
                text = (if (item.id == scene.activeCameraId()) "● " else "○ ") + item.name
                setTextColor(if (item.id == scene.activeCameraId()) Color.rgb(110, 195, 255) else Color.WHITE)
                textSize = 11f
                setOnClickListener {
                    scene.selectObject(item.id)
                    sceneTree.refresh()
                    refreshSelectionState()
                    refreshCameraListPanel()
                }
            }
            row.addView(name, LinearLayout.LayoutParams(0, dp(40), 1f))
            // Added cameras get scalable SVG visibility and delete controls.
            // The permanent Default Camera is protected from both actions.
            if (!isDefaultCamera) {
                val eyeMarkup = if (item.visible) {
                    com.crafts3d.ph.ui.CameraListSvgIconView.EYE_VISIBLE
                } else {
                    com.crafts3d.ph.ui.CameraListSvgIconView.EYE_HIDDEN
                }
                val eye = com.crafts3d.ph.ui.CameraListSvgIconView(
                    context,
                    eyeMarkup,
                    if (item.visible) "Hide ${item.name}" else "Show ${item.name}"
                ).apply {
                    setOnClickListener {
                        if (cameraFpvCameraId == item.id && item.visible) exitCameraFpv()
                        if (scene.performHistoryAction { scene.toggleVisibility(item.id) }) {
                            sceneTree.refresh()
                            refreshSelectionState()
                            refreshCameraListPanel()
                            glView.requestRender()
                        }
                    }
                }
                row.addView(eye, LinearLayout.LayoutParams(dp(44), dp(44)))

                val delete = com.crafts3d.ph.ui.CameraListSvgIconView(
                    context,
                    com.crafts3d.ph.ui.CameraListSvgIconView.DELETE,
                    "Delete ${item.name}"
                ).apply {
                    setOnClickListener {
                        android.app.AlertDialog.Builder(context)
                            .setTitle("Delete Camera")
                            .setMessage("Delete \"${item.name}\"? This cannot be undone.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete") { _, _ ->
                                if (cameraFpvCameraId == item.id) exitCameraFpv()
                                if (scene.performHistoryAction { scene.removeObject(item.id) } != null) {
                                    animationEngine.removeTracksForMissingObjects(scene.allObjects().map { it.id }.toSet())
                                    lastActiveCameraId = scene.activeCameraId()
                                    sceneTree.refresh()
                                    refreshSelectionState()
                                    refreshCameraListPanel()
                                    glView.requestRender()
                                    Toast.makeText(context, "Camera deleted", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Camera could not be deleted", Toast.LENGTH_SHORT).show()
                                }
                            }
                            .show()
                    }
                }
                row.addView(delete, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            cameraListPanel.addView(row)
        }
    }

    private fun buildCameraSettingsPanel(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = roundedBackground(Color.argb(240, 17, 24, 38), 12)
        refreshCameraSettingsPanel()
    }

    private fun refreshCameraSettingsPanel() {
        if (!::cameraSettingsPanel.isInitialized) return
        cameraSettingsPanel.removeAllViews()
        val heading = TextView(context).apply {
            text = "CAMERA VIEW ADJUSTMENT"
            setTextColor(Color.WHITE)
            textSize = 11f
        }
        cameraSettingsPanel.addView(heading)
        val modes = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun modeButton(mode: CameraCompositionMode, label: String) {
            val button = TextView(context).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = roundedBackground(
                    if (selectedComposition == mode) Color.rgb(40, 93, 140) else Color.rgb(35, 45, 60), 7
                )
                setOnClickListener {
                    selectedComposition = mode
                    applySelectedComposition()
                    refreshCameraSettingsPanel()
                }
            }
            modes.addView(button, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        }
        modeButton(CameraCompositionMode.LANDSCAPE, "Landscape 16:9")
        modeButton(CameraCompositionMode.PORTRAIT, "Portrait 9:16")
        cameraSettingsPanel.addView(modes)
        val state = activeCameraPerspective() ?: return
        val profile = if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        addCameraAdjustmentSlider("Position X", -100, 100, (profile.positionX * 10f).toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(positionX = v / 10f), refreshPanel = false)
        }
        addCameraAdjustmentSlider("Position Y", -100, 100, (profile.positionY * 10f).toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(positionY = v / 10f), refreshPanel = false)
        }
        addCameraAdjustmentSlider("Zoom", 25, 400, (profile.zoom * 100f).toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(zoom = v / 100f), refreshPanel = false)
        }
        addCameraAdjustmentSlider("Field of View", 10, 120, profile.fieldOfView.toInt()) { v ->
            updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(fieldOfView = v.toFloat()), refreshPanel = false)
        }
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: String, onClick: () -> Unit) {
            val button = TextView(context).apply {
                text = label; gravity = Gravity.CENTER; textSize = 10f; setTextColor(Color.WHITE)
                background = roundedBackground(Color.rgb(42, 55, 72), 7)
                setOnClickListener { onClick() }
            }
            actions.addView(button, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = dp(5) })
        }
        action("Center") { updateSelectedProfile((selectedCompositionProfile() ?: profile).copy(positionX = 0f, positionY = 0f)) }
        action("Fit Subject") {
            val selected = scene.selectedObject()?.takeIf { it.type != SceneObjectType.CAMERA }
            val world = selected?.let { scene.worldTransform(it.id) }
            if (world != null) {
                val base = activeCameraPerspective() ?: return@action
                val currentProfile = selectedCompositionProfile() ?: profile
                val radius = maxOf(
                    kotlin.math.abs(world.scale.x),
                    kotlin.math.abs(world.scale.y),
                    kotlin.math.abs(world.scale.z),
                    0.5f
                )
                val halfFov = Math.toRadians(currentProfile.fieldOfView.toDouble() * 0.5)
                val fitDistance = (radius / kotlin.math.tan(halfFov) * 1.35).toFloat().coerceAtLeast(0.01f)
                val fitZoom = (base.distance / fitDistance).coerceIn(0.25f, 4f)
                updateSelectedProfile(currentProfile.copy(
                    positionX = (world.position.x - base.target.x).coerceIn(-10f, 10f),
                    positionY = (world.position.y - base.target.y).coerceIn(-10f, 10f),
                    zoom = fitZoom
                ))
            }
        }
        action("Reset") { updateSelectedProfile(CameraCompositionProfile()) }
        cameraSettingsPanel.addView(actions)
    }

    private fun addCameraAdjustmentSlider(label: String, min: Int, max: Int, initial: Int, changed: (Int) -> Unit) {
        val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(context).apply {
            text = "$label: $initial"
            setTextColor(Color.LTGRAY)
            textSize = 10f
        }
        row.addView(title)
        val slider = SeekBar(context).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, this.max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = min + progress
                    title.text = "$label: $value"
                    if (fromUser) changed(value)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        row.addView(slider)
        cameraSettingsPanel.addView(row)
    }

    private fun activeCameraPerspective() =
        (cameraFpvCameraId ?: scene.activeCameraId())?.let { scene.getObject(it)?.cameraPerspective }

    private fun selectedCompositionProfile(): CameraCompositionProfile? {
        val state = activeCameraPerspective() ?: return null
        return if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
    }

    private fun updateSelectedProfile(profile: CameraCompositionProfile, refreshPanel: Boolean = true) {
        val id = cameraFpvCameraId ?: scene.activeCameraId() ?: return
        val current = scene.getObject(id)?.cameraPerspective ?: return
        val previousProfile = if (selectedComposition != CameraCompositionMode.PORTRAIT) current.landscapeProfile else current.portraitProfile
        val next = if (selectedComposition != CameraCompositionMode.PORTRAIT)
            current.copy(landscapeProfile = profile, selectedComposition = selectedComposition, fieldOfView = (profile.fieldOfView * previousProfile.zoom / profile.zoom).coerceIn(10f, 120f))
        else current.copy(portraitProfile = profile, selectedComposition = selectedComposition, fieldOfView = (profile.fieldOfView * previousProfile.zoom / profile.zoom).coerceIn(10f, 120f))
        scene.updateCameraPerspective(id, next)
        if (cameraFpvCameraId != null) {
            val world = scene.worldTransform(id)
            if (world != null) {
                val yaw = Math.toRadians(world.rotation.y.toDouble())
                val dx = profile.positionX - previousProfile.positionX
                val dy = profile.positionY - previousProfile.positionY
                scene.updateWorldPosition(id, world.position.copy(
                    x = world.position.x + kotlin.math.cos(yaw).toFloat() * dx - kotlin.math.sin(yaw).toFloat() * dy,
                    y = world.position.y + dy,
                    z = world.position.z - kotlin.math.sin(yaw).toFloat() * dx
                ))
            }
        } else {
            val view = camera.snapshot()
            camera.restore(view.copy(
                targetX = view.targetX + profile.positionX - previousProfile.positionX,
                targetY = view.targetY + profile.positionY - previousProfile.positionY,
                distance = (view.distance * previousProfile.zoom / profile.zoom).coerceIn(0.0001f, 1_000_000f),
                fieldOfView = profile.fieldOfView
            ))
        }
        if (refreshPanel) refreshCameraSettingsPanel()
    }

    private fun applySelectedComposition() {
        val state = activeCameraPerspective() ?: return
        val previousMode = state.selectedComposition
        val previous = if (previousMode != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        val profile = if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        val targetId = cameraFpvCameraId ?: scene.activeCameraId() ?: return
        val nextState = state.copy(selectedComposition = selectedComposition, fieldOfView = (profile.fieldOfView * previous.zoom / profile.zoom).coerceIn(10f, 120f))
        scene.updateCameraPerspective(targetId, nextState)
        if (cameraFpvCameraId != null) {
            val world = scene.worldTransform(targetId)
            if (world != null) {
                val yaw = Math.toRadians(world.rotation.y.toDouble())
                val dx = profile.positionX - previous.positionX
                val dy = profile.positionY - previous.positionY
                scene.updateWorldPosition(targetId, world.position.copy(
                    x = world.position.x + kotlin.math.cos(yaw).toFloat() * dx - kotlin.math.sin(yaw).toFloat() * dy,
                    y = world.position.y + dy,
                    z = world.position.z - kotlin.math.sin(yaw).toFloat() * dx
                ))
            }
        } else {
            val view = camera.snapshot()
            camera.restore(view.copy(
                targetX = view.targetX - previous.positionX + profile.positionX,
                targetY = view.targetY - previous.positionY + profile.positionY,
                distance = (view.distance * previous.zoom / profile.zoom).coerceIn(0.0001f, 1_000_000f),
                fieldOfView = profile.fieldOfView
            ))
            renderer.setCompositionMode(selectedComposition)
            cameraInput.setCompositionMode(selectedComposition)
        }
    }

    private fun cameraListPanelParams() = LayoutParams(dp(188), LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.END
        setMargins(0, dp(104), dp(12), 0)
    }
    private fun cameraSettingsPanelParams() = LayoutParams(dp(286), dp(236)).apply {
        gravity = Gravity.TOP or Gravity.END
        setMargins(0, dp(104), dp(12), 0)
    }
    /** Copy the current viewport rig into the Active Camera's persisted scene data. */
    private fun syncActiveCameraPerspectiveToScene() {
        val id = scene.activeCameraId() ?: return
        val view = camera.snapshot()
        val current = scene.getObject(id)?.cameraPerspective ?: return
        val profile = if (current.selectedComposition != CameraCompositionMode.PORTRAIT) current.landscapeProfile else current.portraitProfile
        scene.updateCameraPerspective(
            id,
            current.copy(
                yaw = view.yaw,
                pitch = view.pitch,
                distance = (view.distance * profile.zoom).coerceIn(0.0001f, 1_000_000f),
                target = com.crafts3d.ph.scene.Vector3(
                    view.targetX - profile.positionX,
                    view.targetY - profile.positionY,
                    view.targetZ
                )
            )
        )
    }

    /** Restore the viewport rig from the Active Camera after project load or a camera switch. */
    private fun restoreActiveCameraPerspectiveFromScene() {
        val state = scene.activeCameraId()?.let { scene.getObject(it)?.cameraPerspective } ?: return
        selectedComposition = state.selectedComposition
        renderer.setCompositionMode(selectedComposition)
        cameraInput.setCompositionMode(selectedComposition)
        val profile = if (selectedComposition != CameraCompositionMode.PORTRAIT) state.landscapeProfile else state.portraitProfile
        camera.restore(
            com.crafts3d.ph.engine.CameraSnapshot(
                yaw = state.yaw,
                pitch = state.pitch,
                distance = (state.distance / profile.zoom).coerceIn(0.0001f, 1_000_000f),
                targetX = state.target.x + profile.positionX,
                targetY = state.target.y + profile.positionY,
                targetZ = state.target.z,
                fieldOfView = profile.fieldOfView
            )
        )
        if (::cameraSettingsPanel.isInitialized && cameraSettingsExpanded) refreshCameraSettingsPanel()
    }

    /** Serialize a stable scene snapshot and write it to the selected SAF URI. */
    fun saveProjectTo(uri: Uri, resolver: ContentResolver) {
        val identity = scene.projectIdentity()
        syncActiveCameraPerspectiveToScene()
        val snapshot = scene.allObjects()
        val timeline = if (::animationPanel.isInitialized) animationPanel.activeTimelineSnapshot() else null
        val animationData = AnimationProjectData(
            states = animationEngine.snapshots(),
            activeStateId = timeline?.stateId,
            activeFrame = timeline?.currentFrame
        )
        val pathMotionData = pathMotionStore.snapshot()
        val payload = runCatching {
            SceneProjectCodec.encode(identity, snapshot, scene.activeCameraId(), animationData, pathMotionData, lightManager.allLights(), lightManager.selectedLightId(), manualRigSession.snapshot())
        }
            .getOrElse {
                Toast.makeText(context, "Could not prepare project file", Toast.LENGTH_LONG).show()
                return
            }
        Thread {
            val result = runCatching {
                val output = resolver.openOutputStream(uri, "wt")
                    ?: error("Unable to open destination")
                output.bufferedWriter(Charsets.UTF_8).use { it.write(payload) }
            }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    context,
                    if (result.isSuccess) "Project saved" else "Save failed",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    /** Decode and validate completely before replacing the live scene. */
    fun loadProjectFrom(uri: Uri, resolver: ContentResolver) {
        Thread {
            val decoded = runCatching {
                val input = resolver.openInputStream(uri) ?: error("Unable to open project")
                val source = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                SceneProjectCodec.decode(source) ?: error("Invalid or unsupported Crafts3D project")
            }
            Handler(Looper.getMainLooper()).post {
                val document = decoded.getOrNull()
                val previousIdentity = scene.projectIdentity()
                val previousObjects = scene.allObjects()
                val previousActiveCameraId = scene.activeCameraId()
                val previousAnimation = animationEngine.snapshots()
                val previousPathMotion = pathMotionStore.snapshot()
                val previousLights = lightManager.allLights()
                val previousSelectedLightId = lightManager.selectedLightId()
                val previousManualRig = manualRigSession.snapshot()
                val previousPathMotionTargetIds = pathMotionTargetIds(previousObjects)
                val incomingPathMotionTargetIds = document?.let { pathMotionTargetIds(it.objects) }.orEmpty()
                val animationPayloadValid = document != null &&
                    animationEngine.canRestoreSnapshots(document.animation.states)
                val pathMotionPayloadValid = document != null &&
                    pathMotionStore.canRestore(document.pathMotion, incomingPathMotionTargetIds)
                val sceneReplaced = animationPayloadValid && pathMotionPayloadValid &&
                    scene.replaceScene(document!!.identity, document.objects, document.activeCameraId)
                val animationRestored = sceneReplaced &&
                    animationEngine.restoreSnapshots(document!!.animation.states)
                val pathMotionRestored = sceneReplaced && animationRestored &&
                    pathMotionStore.restore(document!!.pathMotion, incomingPathMotionTargetIds)
                val lightsRestored = sceneReplaced &&
                    lightManager.restoreLights(document!!.lights, document.selectedLightId)
                val restored = sceneReplaced && animationRestored && pathMotionRestored && lightsRestored && manualRigSession.setRig(document!!.manualRig)
                if (sceneReplaced && !restored) {
                    // Roll back all project data owners if any restore step unexpectedly fails.
                    scene.replaceScene(previousIdentity, previousObjects, previousActiveCameraId)
                    animationEngine.restoreSnapshots(previousAnimation)
                    pathMotionStore.restore(previousPathMotion, previousPathMotionTargetIds)
                    lightManager.restoreLights(previousLights, previousSelectedLightId)
                    manualRigSession.setRig(previousManualRig)
                }
                // Keep the GL renderer aligned with either the newly loaded project or rollback state.
                renderer.setPathMotionPaths(pathMotionStore.snapshot().paths)
                glView.requestRender()
                if (restored) {
                    scene.ensureDefaultCamera()
                    scene.activateCamera(
                        document!!.activeCameraId ?: com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
                    )
                    if (::animationPanel.isInitialized) {
                        animationPanel.restoreAnimationStates(
                            document.animation.states,
                            document.animation.activeStateId,
                            document.animation.activeFrame
                        )
                    }
                    if (::pathMotionPanel.isInitialized) {
                        pathMotionPanel.setProjectData(pathMotionStore.snapshot())
                    }
                    refreshLightsPanel()
                    // Loading project camera metadata does not switch the original MainViewport.
                    lastActiveCameraId = scene.activeCameraId()
                    projectNameInput.setText(document.identity.name)
                    refreshSelectionState()
                }
                Toast.makeText(
                    context,
                    if (restored) "Project loaded" else "Load failed — current scene was kept",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }


    private fun buildProjectMenuPanel(): LinearLayout {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = roundedBackground(Color.argb(235, 17, 24, 38), 12)
        }

        val settingsHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        settingsHeader.addView(TextView(context).apply {
            text = "Settings"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        settingsHeader.addView(projectActionButton("×", "Close Settings") {
            panel.visibility = View.GONE
        }, LinearLayout.LayoutParams(dp(32), dp(32)))
        panel.addView(settingsHeader)

        val sectionHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sectionHeader.addView(TextView(context).apply {
            text = "Save & Import"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(36), 1f))
        val saveLoadContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val collapseButton = TextView(context).apply {
            text = "⌄"
            contentDescription = "Collapse Save & Import"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(5), 0, dp(5), 0)
            minWidth = dp(28)
            minHeight = dp(28)
            background = roundedBackground(Color.argb(205, 28, 39, 58), 7)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val expanded = saveLoadContent.visibility != View.VISIBLE
                saveLoadContent.visibility = if (expanded) View.VISIBLE else View.GONE
                text = if (expanded) "⌄" else "⌃"
                contentDescription = if (expanded) "Collapse Save & Import" else "Expand Save & Import"
            }
        }
        sectionHeader.addView(collapseButton, LinearLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT, dp(28)
        ))
        panel.addView(sectionHeader)

        saveLoadContent.addView(TextView(context).apply {
            text = "Save or Create Project"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(6))
        })

        val saveRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        projectNameInput = EditText(context).apply {
            setSingleLine(true)
            setText("Untitled Project")
            hint = "Project Name"
            setHintTextColor(Color.LTGRAY)
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(8), 0, dp(8), 0)
            background = roundedBackground(Color.argb(180, 9, 13, 22), 8)
        }
        saveRow.addView(projectNameInput, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
            marginEnd = dp(6)
        })
        saveRow.addView(projectActionButton("↓", "Save project") {
            requestSaveProject(projectNameInput.text?.toString().orEmpty())
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        saveLoadContent.addView(saveRow)

        val importLabel = TextView(context).apply {
            text = "Import Project"
            contentDescription = "Import Project"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = roundedBackground(Color.argb(205, 28, 39, 58), 8)
            isClickable = true
            isFocusable = true
            setOnClickListener { requestLoadProject() }
        }
        saveLoadContent.addView(importLabel, LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        panel.addView(saveLoadContent)
        return panel
    }

    private fun projectMenuIcon(): View =
        GlossyIconView(context, GlossyIcon.SETTINGS, "Settings").apply {
            setOnClickListener {
                val opening = projectMenu.visibility != View.VISIBLE
                projectMenu.visibility = if (opening) View.VISIBLE else View.GONE
                if (opening) {
                    sceneTree.visibility = View.GONE
                    transformInspector.visibility = View.GONE
                    shapeLibrary.visibility = View.GONE
                }
            }
            layoutParams = projectMenuIconParams()
        }

    private fun projectActionButton(label: String, description: String, action: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            contentDescription = description
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = if (label == "LOAD PROJECT") 11f else 19f
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = roundedBackground(Color.argb(205, 28, 39, 58), 9)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun buildTransformToolbar(): View {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = roundedBackground(Color.argb(190, 17, 24, 38), 14)
        }
        transformMenu = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        transformMenu.addView(iconButton("↖", "Select tool") {
            renderer.setTransformMode(TransformMode.SELECT)
            cameraInput.setTransformMode(TransformMode.SELECT)
            lightInput.setTransformMode(TransformMode.SELECT)
        }, toolParams())
        transformMenu.addView(iconButton("⊕", "Global axis") {
            setAxisMode(true)
        }, toolParams())
        transformMenu.addView(iconButton("◇", "Local axis") {
            setAxisMode(false)
        }, toolParams())
        transformMenu.addView(iconButton("↔", "Move tool") {
            activateTransformMode(TransformMode.MOVE)
        }, toolParams())
        transformMenu.addView(iconButton("⟳", "Rotate tool") {
            activateTransformMode(TransformMode.ROTATE)
        }, toolParams())
        transformMenu.addView(iconButton("⤢", "Scale tool") {
            activateTransformMode(TransformMode.SCALE)
        }, toolParams())
        wrapper.addView(transformMenu)
        wrapper.addView(iconButton("✣", "Transform tools") {
            menuExpanded = !menuExpanded
            transformMenu.visibility = if (menuExpanded) View.VISIBLE else View.GONE
        }, toolParams())
        return wrapper
    }

    private fun performSceneUndo() {
        if (!scene.undo()) return
        pruneDeletedObjectEditingState()
        if (::sceneTree.isInitialized) sceneTree.refresh()
        if (::transformInspector.isInitialized) transformInspector.refresh()
        if (::cameraListPanel.isInitialized) refreshCameraListPanel()
        if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
        refreshSelectionState()
        glView.requestRender()
    }

    private fun performSceneRedo() {
        if (!scene.redo()) return
        pruneDeletedObjectEditingState()
        if (::sceneTree.isInitialized) sceneTree.refresh()
        if (::transformInspector.isInitialized) transformInspector.refresh()
        if (::cameraListPanel.isInitialized) refreshCameraListPanel()
        if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
        refreshSelectionState()
        glView.requestRender()
    }

    private fun setAxisMode(global: Boolean) {
        globalAxis = global
        renderer.setGlobalAxis(global)
        cameraInput.setGlobalAxis(global)
        lightInput.setGlobalAxis(global)
    }

    private fun activateTransformMode(mode: TransformMode) {
        if (scene.selectedObject() == null) {
            val first = scene.allObjects().firstOrNull {
                it.selectable && scene.isEffectivelyVisible(it.id) && it.type != SceneObjectType.GROUP && !it.locked
            }
            if (first != null) scene.selectObject(first.id)
        }
        renderer.setTransformMode(mode)
        cameraInput.setTransformMode(mode)
        lightInput.setTransformMode(mode)
        refreshSelectionState()
    }

    private fun buildSelectionLabel() = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 11f
        setPadding(dp(10), dp(7), dp(10), dp(7))
        background = roundedBackground(Color.argb(175, 17, 24, 38), 10)
        visibility = View.GONE
    }

    private fun buildCameraFpvSwitchIcon() = GlossyIconView(
        context, GlossyIcon.CAMERA, "Enter selected Camera FPV"
    ).apply {
        setOnClickListener {
            val selectedCamera = scene.selectedObject()?.takeIf {
                it.type == SceneObjectType.CAMERA &&
                    it.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            }
            selectedCamera?.let { enterCameraFpv(it.id) }
        }
    }

    /**
     * Clear mesh/gizmo workflow state when its owning object or an ancestor
     * has been deleted. This prevents stale component selections from leaking
     * into the next object selected in the Scene List.
     */
    private fun pruneDeletedObjectEditingState() {
        val trackedIds = listOfNotNull(
            meshSelectionState.snapshot()?.objectId,
            meshSelectionState.facePairSnapshot().objectId,
            singleFaceExtrudeState?.objectId,
            pairedOutwardExtrudeObjectId,
            pairedSecondOutwardExtrudeObjectId,
            pairedTunnelReady?.objectId,
            pairedSourceBaseline?.objectId,
            inwardPreview?.objectId,
            subdivideSelectAllObjectId
        ).distinct()
        val removedId = trackedIds.firstOrNull { scene.getObject(it) == null } ?: return

        meshSelectionState.clear()
        meshSelectionState.unlockFacePair()
        singleFaceExtrudeState = null
        pairedOutwardExtrudeObjectId = null
        pairedSecondOutwardExtrudeObjectId = null
        pairedTunnelReady = null
        pairedSourceBaseline = null
        inwardPreview = null
        inwardTravelDepth = 0f
        subdivideSelectAllObjectId = null
        cameraInput.setPairedScaleInwardEnabled(false)
        faceSelectedSection = false
        cameraInput.setComponentSelectionEnabled(false)
        // The removed ID is intentionally read above to ensure cleanup is
        // triggered only by an object that no longer exists in SceneManager.
        @Suppress("UNUSED_VARIABLE")
        val deletedObjectId = removedId
    }

    private fun syncCameraFocusToSelection() {
        val selected = scene.selectedObject() ?: return
        // Selecting a Camera in SCList is for editing its object/properties only.
        // Viewport perspective changes only through an explicit Active Camera switch.
        if (selected.type == SceneObjectType.CAMERA) return
        val center = scene.worldTransform(selected.id)?.position ?: selected.transform.position
        camera.setOrbitTarget(center.x, center.y, center.z)
    }

    private fun refreshSelectionState() {
        val selected = scene.selectedObject()
        // Keep the last Shape selection when the user next selects an Added Camera.
        if (selected != null && selected.type != SceneObjectType.CAMERA && selected.type != SceneObjectType.GROUP) {
            lastNonCameraSelectionId = selected.id
        } else if (selected == null || selected.type == SceneObjectType.GROUP) {
            // An explicit empty selection means the next Added Camera orbits World Origin.
            // Selecting an Added Camera itself still preserves the prior Shape target.
            lastNonCameraSelectionId = null
        }
        selectionLabel.visibility = View.GONE
        if (::cameraFpvSwitchIcon.isInitialized) {
            val selectedAddedCamera = selected?.type == SceneObjectType.CAMERA &&
                selected.id != com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
            cameraFpvSwitchIcon.visibility = if (selectedAddedCamera && cameraFpvCameraId == null) View.VISIBLE else View.GONE
            cameraFpvSwitchIcon.isEnabled = selectedAddedCamera && cameraFpvCameraId == null
        }
        val pair = meshSelectionState.facePairSnapshot()
        val pairStatus = if (faceSelectedSection && pair.objectId == selected?.id) {
            when (pair.stage) {
                com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_SELECTED -> " • Face selected — double tap to lock"
                com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED -> " • ${pair.message ?: "1 face LOCKED — tap opposite face for Dual Face Lock"}"
                com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED -> " • 2 faces LOCKED"
                else -> ""
            }
        } else ""
        selectionLabel.text = selected?.let { "Selected: ${it.name}$pairStatus" } ?: ""
        // Scene View and SCList share SceneManager.selectedObjectId.
        // Refresh the list after viewport taps without changing camera focus.
        if (::sceneTree.isInitialized) sceneTree.refresh()
        if (::transformInspector.isInitialized) transformInspector.refresh()
    }


    /** One floating Edit Mode icon opens the complete horizontally scrolling tool strip. */
    private fun buildEditingModeToggle() = GlossyIconView(
        context, GlossyIcon.EDIT, "Editing Mode",
        graphicSizeDp = 16f,
        minimumTouchTargetDp = 36
    ).apply {
        setOnClickListener {
            editingModeExpanded = !editingModeExpanded
            cameraInput.setComponentSelectionEnabled(editingModeExpanded && faceSelectedSection)
            renderer.setEditingMode(editingModeExpanded)
            if (!editingModeExpanded && loopCutEditState != null) closeLoopCutPanel()
            glView.requestRender()
            editingModePanel.visibility = if (editingModeExpanded) View.VISIBLE else View.GONE
            viewportHint.visibility = View.GONE
            if (editingModeExpanded) {
                projectMenu.visibility = View.GONE
                sceneTree.visibility = View.GONE
                transformInspector.visibility = View.GONE
                shapeLibrary.visibility = View.GONE
                refreshEditingModePanel()
            }
            isSelected = editingModeExpanded
        }
    }

    private fun buildEditingModePanel(): HorizontalScrollView {
        editingToolsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(2))
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            clipToPadding = false
            background = roundedBackground(Color.argb(225, 17, 24, 38), 12)
            addView(editingToolsRow, android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT))
            contentDescription = "Editing Mode System Panel"
        }
    }

    private fun refreshEditingModePanel() {
        editingToolsRow.removeAllViews()
        meshModeButtons.clear()

        fun addIcon(
            icon: GlossyIcon,
            description: String,
            selected: Boolean = false,
            enabled: Boolean = true,
            action: () -> Unit
        ) {
            val shortLabel = when {
                description.startsWith("Select All") -> "Select All"
                description.startsWith("Selected Object") -> "Object"
                description.startsWith("Face Mode") -> "Face"
                description.startsWith("Smooth") -> "Smooth"
                description.startsWith("Subdivide") -> "Subdivide"
                description.startsWith("Loop Cut") || description.startsWith("Insert centered Loop Cut") -> "Loop Cut"
                description.contains("Vertex") -> "Vertex"
                description.contains("Edge") -> "Edge"
                description.contains("Face Pair") || description.contains("paired faces") -> "Pair"
                description.contains("Face Delete") -> "Delete"
                description.contains("Extrude") -> "Extrude"
                description.contains("Confirm inward") -> "Confirm"
                description.contains("Cancel inward") -> "Cancel"
                else -> description.substringBefore(" —").substringBefore(":").take(10)
            }
            val iconView = GlossyIconView(
                context, icon, description,
                graphicSizeDp = 16f,
                minimumTouchTargetDp = 36
            ).apply {
                isSelected = selected
                isClickable = false
                isFocusable = false
            }
            val label = TextView(context).apply {
                text = shortLabel
                setTextColor(Color.rgb(220, 228, 240))
                textSize = 8f
                gravity = Gravity.CENTER
                maxLines = 1
                includeFontPadding = false
            }
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                contentDescription = description
                isClickable = enabled
                isFocusable = enabled
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.42f
                addView(iconView, LinearLayout.LayoutParams(dp(36), dp(36)))
                addView(label, LinearLayout.LayoutParams(dp(56), dp(12)))
                setOnClickListener {
                    if (enabled) action()
                    refreshEditingModePanel()
                }
            }
            editingToolsRow.addView(item, LinearLayout.LayoutParams(dp(60), dp(52)))
        }
        fun addDivider() {
            val divider = View(context).apply { setBackgroundColor(Color.argb(90, 190, 205, 225)) }
            editingToolsRow.addView(divider, LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                marginStart = dp(2); marginEnd = dp(2)
            })
        }

        addIcon(GlossyIcon.SELECT, "Selected Object", !faceSelectedSection) {
            faceSelectedSection = false
            cameraInput.setComponentSelectionEnabled(false)
            meshSelectionState.clear()
            meshSelectionState.unlockFacePair()
            singleFaceExtrudeState = null
            pairedOutwardExtrudeObjectId = null
        }
        addIcon(GlossyIcon.FACE_SELECT, "Face Mode", faceSelectedSection) {
            faceSelectedSection = true
            cameraInput.setComponentSelectionEnabled(editingModeExpanded)
            meshSelectionState.setMode(MeshSelectionMode.FACE)
        }
        addDivider()

        // Permanent toolbar: every editor tool keeps its slot regardless of
        // current mode, selection, or operation state. Context checks belong
        // inside actions; they must never remove or hide the clickable icon.
        val selectedId = scene.selectedObject()?.id

        addIcon(GlossyIcon.SELECT, "Select All — Subdivide Tools",
            selectedId != null && subdivideSelectAllObjectId == selectedId
        ) {
            val selected = scene.selectedObject()
            if (selected == null || selected.type == SceneObjectType.GROUP || selected.locked) {
                subdivideSelectAllObjectId = null
                Toast.makeText(context, "Select an editable shape first", Toast.LENGTH_SHORT).show()
            } else {
                subdivideSelectAllObjectId = selected.id
                Toast.makeText(context, "All faces selected for Subdivide", Toast.LENGTH_SHORT).show()
            }
        }
        addIcon(GlossyIcon.SUBDIVIDE, "Subdivide selected shape") {
            if (selectedId != null && !faceSelectedSection) performObjectSubdivide()
            else Toast.makeText(context, "Switch to Object Mode and select an editable shape", Toast.LENGTH_SHORT).show()
        }
        addIcon(GlossyIcon.SMOOTH, "Smooth selected shape") {
            if (!faceSelectedSection) performObjectSmooth()
            else Toast.makeText(context, "Switch to Object Mode to Smooth the selected shape", Toast.LENGTH_SHORT).show()
        }
        addIcon(GlossyIcon.LOOP_CUT, "Insert Loop Cut from a selected edge") {
            if (faceSelectedSection && meshSelectionState.mode() == MeshSelectionMode.EDGE &&
                meshSelectionState.snapshot()?.positions?.size == 6
            ) performLoopCut()
            else Toast.makeText(context, "Enter Edge Mode and select one edge first", Toast.LENGTH_SHORT).show()
        }
        addDivider()

        val modes = listOf(
            MeshSelectionMode.VERTEX to GlossyIcon.VERTEX_SELECT,
            MeshSelectionMode.EDGE to GlossyIcon.EDGE_SELECT,
            MeshSelectionMode.FACE to GlossyIcon.FACE_SELECT
        )
        modes.forEach { (mode, icon) ->
            addIcon(icon, mode.label + " selection", meshSelectionState.mode() == mode) {
                if (faceSelectedSection) meshSelectionState.setMode(mode)
                else Toast.makeText(context, "Enter Edit Mode to use component selection", Toast.LENGTH_SHORT).show()
            }
        }
        addDivider()

        // Extrude and Face Delete are fixed permanent controls. Neither is
        // conditional on a face selection, paired-face stage, or pending preview.
        addIcon(GlossyIcon.EXTRUDE, "Extrude selected face(s)") {
            if (faceSelectedSection && meshSelectionState.mode() == MeshSelectionMode.FACE &&
                meshSelectionState.snapshot() != null
            ) performFaceExtrude()
            else Toast.makeText(context, "Enter Face Mode and select a face to Extrude", Toast.LENGTH_SHORT).show()
        }
        addDivider()
        addIcon(GlossyIcon.FACE_CUT, "Face Delete — remove selected face or create a clear through-hole") {
            if (!faceSelectedSection || meshSelectionState.mode() != MeshSelectionMode.FACE ||
                meshSelectionState.snapshot() == null
            ) {
                Toast.makeText(context, "Enter Face Mode and select a face first", Toast.LENGTH_SHORT).show()
            } else if (pairedTunnelReady != null) {
                performThroughCut()
            } else if (singleFaceExtrudeState?.stage == 2) {
                performSingleFaceThroughCut()
            } else {
                performSingleFaceDelete()
            }
        }
    }

    /**
     * Rebuild the live inward preview from the immutable second-outward baseline.
     * Scale-axis drag controls depth directly; Face Delete later commits a clean
     * through-opening from the untouched baseline, not from intersecting preview walls.
     */
    private fun updateInwardPreview(depth: Float): Boolean {
        val baseline = pairedTunnelReady ?: return false
        val result = TopologyAwarePairedFaceRetraction.rebuild(
            baseline.originalPositions.toFloatArray(),
            baseline.originalTopology,
            baseline.originalFirstFace,
            baseline.originalSecondFace,
            baseline.firstOutwardDepth,
            baseline.secondOutwardDepth,
            depth
        ) ?: return false
        if (!scene.updateMeshGeometry(
                baseline.objectId,
                result.positions.toList(),
                result.topology,
                smoothSurface = baseline.originalSmoothSurface
            )
        ) return false
        meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
        meshSelectionState.select(baseline.objectId, result.firstFace)
        inwardPreview = if (depth <= 0.0001f) null else baseline.copy(
            result = result,
            travelDepth = depth
        )
        return true
    }

    /** Restore the untouched two-stage outward state if the user unlocks mid-drag. */
    private fun cancelInwardPreview() {
        if (pairedTunnelReady == null) return
        updateInwardPreview(0f)
        inwardTravelDepth = 0f
        inwardPreview = null
    }

    /** Apply one topology-preserving vertex-smoothing pass to the whole selected object. */
    private fun performObjectSmooth() {
        scene.beginHistoryTransaction()
        try {
        val item = scene.selectedObject()
        if (item == null) {
            Toast.makeText(context, "Select an object first", Toast.LENGTH_SHORT).show()
            return
        }
        if (item.type == SceneObjectType.GROUP || item.locked) {
            Toast.makeText(context, "Selected object cannot be smoothed", Toast.LENGTH_SHORT).show()
            return
        }
        val topology = item.meshTopology
        if (topology == null) {
            Toast.makeText(context, "Subdivide the shape first, then use Smooth", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSmooth.smooth(topology)
        if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
            Toast.makeText(context, "Smooth failed — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        Toast.makeText(context, "Smooth applied — one vertex-smoothing pass", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /** Subdivide the complete selected object without requiring component selection. */
    private fun performObjectSubdivide() {
        scene.beginHistoryTransaction()
        try {
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.selectedObject()
        if (item == null) {
            Toast.makeText(context, "Select an object first", Toast.LENGTH_SHORT).show()
            return
        }
        if (item.type == SceneObjectType.GROUP || item.locked) {
            Toast.makeText(context, "Selected object cannot be subdivided", Toast.LENGTH_SHORT).show()
            return
        }
        if (subdivideSelectAllObjectId != item.id) {
            Toast.makeText(context, "Tap Select All in Subdivide Tools first", Toast.LENGTH_SHORT).show()
            return
        }
        // Primitive topology is safe only before the object has been edited.
        // Edited geometry must carry its own matching explicit topology.
        val topology = item.meshTopology ?: if (item.meshPositions == null) {
            MeshTopologyFactory.create(item.primitive)
        } else {
            null
        }
        if (topology == null) {
            Toast.makeText(context, "Subdivide requires supported quad topology", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSubdivide.subdivide(topology)
        if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
            Toast.makeText(context, "Subdivide failed — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        subdivideSelectAllObjectId = null
        Toast.makeText(context, "Object subdivided — 2 × 2 per face", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /** Open a non-destructive position preview from one selected edge in Edge Mode. */
    private fun performLoopCut() {
        val selection = meshSelectionState.snapshot()
        if (meshSelectionState.mode() != MeshSelectionMode.EDGE ||
            selection == null || selection.mode != MeshSelectionMode.EDGE || selection.positions.size != 6
        ) {
            Toast.makeText(context, "Select one edge in Edge Mode first", Toast.LENGTH_SHORT).show()
            return
        }
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
        if (loopCutEditState != null) closeLoopCutPanel()
        val item = scene.getObject(selection.objectId)
        if (item == null || item.locked || item.type == SceneObjectType.GROUP) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val source = item.meshPositions?.toFloatArray() ?: run {
            val buffer = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val topology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        if (topology == null) {
            Toast.makeText(context, "Loop Cut requires supported quad topology", Toast.LENGTH_SHORT).show()
            return
        }
        val anchor = TopologyAwareLoopCut.resolveSelectedEdge(topology, selection.positions)
        if (anchor == null) {
            Toast.makeText(context, "Selected edge is not part of a supported quad face", Toast.LENGTH_SHORT).show()
            return
        }
        val face = anchor.facePositions
        val entryEdgeIndex = anchor.entryEdgeIndex
        loopCutEditState = LoopCutEditState(
            item.id, source, topology, face, selection.positions.copyOf(), entryEdgeIndex, item.smoothSurface
        )
        buildLoopCutPanel()
        updateLoopCutPreview(45)
    }

    private fun buildLoopCutPanel() {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(7))
            background = roundedBackground(Color.argb(238, 17, 24, 38), 14)
            elevation = dp(12).toFloat()
        }
        val title = TextView(context).apply {
            text = "Loop Cut"
            setTextColor(Color.rgb(238, 243, 250))
            textSize = 11f
            gravity = Gravity.CENTER
        }
        val slider = SeekBar(context).apply {
            max = 90
            progress = 45
            contentDescription = "Adjust Loop Cut position"
        }
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val cancel = TextView(context).apply {
            text = "Cancel"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(230, 235, 244))
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = roundedBackground(Color.argb(190, 64, 72, 88), 9)
            setOnClickListener { closeLoopCutPanel() }
        }
        val apply = TextView(context).apply {
            text = "Apply"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(5), dp(14), dp(5))
            background = roundedBackground(Color.rgb(37, 103, 177), 9)
            setOnClickListener { applyLoopCutPreview() }
        }
        actions.addView(cancel, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        })
        actions.addView(apply, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        panel.addView(slider, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(26)))
        panel.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                updateLoopCutPreview(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        loopCutPanel = panel
        loopCutApplyButton = apply
        addView(panel, LayoutParams(dp(224), LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(dp(8), 0, dp(8), dp(10))
        })
        panel.bringToFront()
    }

    /** Rebuild the candidate mesh without mutating the scene, then render only its new loop edges. */
    private fun updateLoopCutPreview(progress: Int) {
        val state = loopCutEditState ?: return
        val position = ((progress.coerceIn(0, 90) + 5) / 100f).coerceIn(0.05f, 0.95f)
        val result = TopologyAwareLoopCut.cut(
            state.sourcePositions, state.topology, state.selectedFace, position, state.entryEdgeIndex
        )
        state.previewResult = result
        val edgePositions = result?.let { candidate ->
            buildList {
                candidate.loopEdges.forEach { edge ->
                    val a = candidate.topology.vertices[edge.a]
                    val b = candidate.topology.vertices[edge.b]
                    add(a.x); add(a.y); add(a.z)
                    add(b.x); add(b.y); add(b.z)
                }
            }.toFloatArray()
        }
        renderer.setLoopCutPreview(state.objectId, edgePositions)
        loopCutApplyButton?.apply {
            isEnabled = result != null
            alpha = if (isEnabled) 1f else 0.45f
        }
        glView.requestRender()
    }

    /** Commit exactly the topology that produced the currently visible preview. */
    private fun applyLoopCutPreview() {
        scene.beginHistoryTransaction()
        try {
        val state = loopCutEditState ?: return
        val result = state.previewResult
        val selection = meshSelectionState.snapshot()
        val item = scene.getObject(state.objectId)
        val selectionStillMatches = scene.selectedObjectId() == state.objectId &&
            selection != null &&
            selection.objectId == state.objectId &&
            selection.mode == MeshSelectionMode.EDGE &&
            selection.positions.contentEquals(state.selectedEdge)
        if (!selectionStillMatches) {
            Toast.makeText(context, "Loop Cut cancelled because the selected edge changed", Toast.LENGTH_SHORT).show()
            closeLoopCutPanel()
            return
        }
        if (result == null || item == null || item.locked) {
            Toast.makeText(context, "Loop Cut could not be applied — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        // Reject a preview if the underlying object geometry or Smooth state changed
        // after the preview was created. Never overwrite newer edits with stale data.
        val currentPositions = item.meshPositions?.toFloatArray() ?: run {
            val buffer = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val currentTopology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        val sourceStillMatches = currentPositions.contentEquals(state.sourcePositions) &&
            currentTopology == state.topology &&
            item.smoothSurface == state.smoothSurface
        if (!sourceStillMatches) {
            Toast.makeText(context, "Loop Cut cancelled because the mesh changed during preview", Toast.LENGTH_SHORT).show()
            closeLoopCutPanel()
            return
        }
        if (!scene.updateMeshGeometry(
                state.objectId,
                result.positions.toList(),
                result.topology,
                smoothSurface = state.smoothSurface
            )
        ) {
            Toast.makeText(context, "Loop Cut could not be applied — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        closeLoopCutPanel()
        meshSelectionState.clear()
        meshSelectionState.unlockFacePair()
        refreshEditingModePanel()
        Toast.makeText(
            context,
            "Loop Cut applied — ${result.splitFaceCount} connected quad faces split",
            Toast.LENGTH_SHORT
        ).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    private fun closeLoopCutPanel() {
        loopCutPanel?.let { panel ->
            if (panel.parent === this) removeView(panel)
        }
        loopCutPanel = null
        loopCutApplyButton = null
        loopCutEditState = null
        renderer.setLoopCutPreview(null)
        glView.requestRender()
    }

    /** Extrude a selected quad only when render geometry and explicit topology agree. */
    private fun performFaceExtrude() {
        scene.beginHistoryTransaction()
        try {
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
        val selection = meshSelectionState.snapshot()
        if (meshSelectionState.mode() != MeshSelectionMode.FACE ||
            selection == null || selection.mode != MeshSelectionMode.FACE
        ) {
            Toast.makeText(context, "Select a face first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(selection.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val source = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive)
            val buffer = generated.positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val topology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        if (topology == null) {
            Toast.makeText(context, "Extrude requires supported polygon topology", Toast.LENGTH_SHORT).show()
            return
        }
        val pair = meshSelectionState.facePairSnapshot()
        val multiFaceSelection = meshSelectionState.faceSelectionSnapshot()
        if (multiFaceSelection != null && multiFaceSelection.objectId == item.id &&
            multiFaceSelection.faces.size > 1 &&
            pair.stage != com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED &&
            pair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED
        ) {
            // The Extrude Tools icon opens this explicit settings step. No geometry
            // changes until the user confirms Apply in the dialog.
            showMultiFaceExtrudeDialog(item.id, multiFaceSelection.faces.map { it.copyOf() })
            return
        }
        if (pair.stage == com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED && pair.objectId == item.id) {
            val currentState = singleFaceExtrudeState?.takeIf { state ->
                state.objectId == item.id && state.capFace.contentEquals(selection.positions)
            }
            if (currentState == null) {
                val result = TopologyAwareFaceExtrude.extrude(source, topology, selection.positions, 0.5f)
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    Toast.makeText(context, "First single-face Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                    return
                }
                singleFaceExtrudeState = SingleFaceExtrudeState(
                    objectId = item.id,
                    stage = 1,
                    capFace = result.extrudedFace.copyOf()
                )
                if (pair.stage == com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED &&
                    pair.objectId == item.id
                ) meshSelectionState.updateSingleLockedFaceGeometry(result.extrudedFace)
                meshSelectionState.select(item.id, result.extrudedFace)
                Toast.makeText(context, "1st Extrude complete — Cap Face and Side Walls move/scale together", Toast.LENGTH_SHORT).show()
                return
            }

            if (currentState.stage == 1) {
                // Snapshot the exact first-stage geometry now, after the user's
                // Gizmo alignment and scaling. The second-stage cap is detached
                // from the wall tips so subsequent transforms cannot move them.
                val result = TopologyAwareSingleFaceSecondStage.begin(
                    source, topology, selection.positions
                )
                if (result == null || !scene.updateMeshGeometry(
                        item.id, result.positions.toList(), result.topology, smoothSurface = item.smoothSurface
                    )
                ) {
                    Toast.makeText(context, "2nd Extrude could not freeze the aligned Side Walls — mesh was preserved", Toast.LENGTH_SHORT).show()
                    return
                }
                singleFaceExtrudeState = currentState.copy(
                    stage = 2,
                    capFace = result.independentCap.copyOf(),
                    frozenStageOnePositions = source.toList(),
                    frozenStageOneTopology = topology,
                    frozenCapFace = selection.positions.copyOf(),
                    smoothSurface = item.smoothSurface
                )
                if (pair.stage == com.crafts3d.ph.engine.FacePairStage.SINGLE_FACE_LOCKED &&
                    pair.objectId == item.id
                ) meshSelectionState.updateSingleLockedFaceGeometry(result.independentCap)
                meshSelectionState.select(item.id, result.independentCap)
                Toast.makeText(context, "2nd Extrude active — Side Walls frozen; only Cap Face moves inward", Toast.LENGTH_SHORT).show()
                return
            }

            Toast.makeText(context, "2nd Extrude is active — move the Cap Face inward; Side Walls stay frozen", Toast.LENGTH_SHORT).show()
            return
        }
        if (pair.stage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED &&
            pair.objectId == item.id && pair.firstFace != null && pair.secondFace != null
        ) {
            if (pairedOutwardExtrudeObjectId != item.id) pairedOutwardExtrudeObjectId = null
            if (pairedOutwardExtrudeObjectId == null) {
                // Capture the untouched source before either outward extension is created.
                pairedSourceBaseline = InwardPreviewState(
                    objectId = item.id,
                    originalPositions = source.toList(),
                    originalTopology = topology,
                    originalSmoothSurface = item.smoothSurface,
                    originalFirstFace = pair.firstFace.copyOf(),
                    originalSecondFace = pair.secondFace.copyOf()
                )
                val result = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                    source, topology, pair.firstFace, pair.secondFace, 0.5f
                )
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    pairedSourceBaseline = null
                    Toast.makeText(context, "First dual-face outward Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                    return
                }
                pairedSourceBaseline = pairedSourceBaseline?.copy(firstOutwardDepth = result.appliedDepth)
                pairedOutwardExtrudeObjectId = item.id
                meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
                meshSelectionState.select(item.id, result.firstFace)
                Toast.makeText(context, "First outward Extrude complete — adjust both locked faces with Scale", Toast.LENGTH_SHORT).show()
                return
            }

            if (pairedSecondOutwardExtrudeObjectId == null) {
                // Freeze the exact first-stage mesh as it exists NOW, after all
                // user Gizmo movement/scale adjustments and immediately before
                // the second Extrude. Never fall back to the pre-first-extrude cube.
                val firstCenter = faceCenterForCut(pair.firstFace)
                val secondCenter = faceCenterForCut(pair.secondFace)
                val dx = secondCenter[0] - firstCenter[0]
                val dy = secondCenter[1] - firstCenter[1]
                val dz = secondCenter[2] - firstCenter[2]
                val oppositeDistance = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                val frozenFirstStage = InwardPreviewState(
                    objectId = item.id,
                    originalPositions = source.toList(),
                    originalTopology = topology,
                    originalSmoothSurface = item.smoothSurface,
                    originalFirstFace = pair.firstFace.copyOf(),
                    originalSecondFace = pair.secondFace.copyOf(),
                    firstOutwardDepth = 0f,
                    oppositeFaceDistance = oppositeDistance
                )

                val result = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                    source, topology, pair.firstFace, pair.secondFace, 0.5f
                )
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    Toast.makeText(context, "Second dual-face outward Extrude failed — first extension was preserved", Toast.LENGTH_SHORT).show()
                    return
                }

                pairedSecondOutwardExtrudeObjectId = item.id
                pairedTunnelReady = frozenFirstStage.copy(secondOutwardDepth = result.appliedDepth)
                meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
                meshSelectionState.select(item.id, result.firstFace)
                inwardTravelDepth = 0f
                inwardPreview = null
                cameraInput.setPairedScaleInwardEnabled(true)
                Toast.makeText(context, "Second outward Extrude complete — first extension is frozen; only the second extension moves", Toast.LENGTH_SHORT).show()
                refreshEditingModePanel()
                return
            }

            Toast.makeText(context, "Use Scale Axis to finish the inward pass, then Face Delete", Toast.LENGTH_SHORT).show()
            return
        }

        val result = TopologyAwareFaceExtrude.extrude(source, topology, selection.positions, 0.5f)
        if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
            Toast.makeText(context, "Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.select(item.id, result.extrudedFace)
        Toast.makeText(context, "Face extruded", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    private fun faceCenterForCut(face: FloatArray): FloatArray {
        val center = FloatArray(3)
        val count = (face.size / 3).coerceAtLeast(1)
        for (index in face.indices step 3) {
            center[0] += face[index] / count
            center[1] += face[index + 1] / count
            center[2] += face[index + 2] / count
        }
        return center
    }

    /** Delete one selected quad face when no locked dual-face tunnel is active. */
    private fun performSingleFaceDelete() {
        scene.beginHistoryTransaction()
        try {
        val selection = meshSelectionState.snapshot()
        if (selection == null || selection.mode != MeshSelectionMode.FACE) {
            Toast.makeText(context, "Select one face first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(selection.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val source = item.meshPositions?.toFloatArray() ?: run {
            val generated = PrimitiveMeshFactory.create(item.primitive)
            val buffer = generated.positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }
        }
        val topology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive)
        if (topology == null) {
            Toast.makeText(context, "Face Delete requires supported polygon topology", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSingleFaceDelete.delete(source, topology, selection.positions)
        if (result == null || !scene.updateMeshGeometry(
                item.id,
                result.positions.toList(),
                result.topology,
                smoothSurface = item.smoothSurface
            )
        ) {
            Toast.makeText(context, "Face Delete failed — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        refreshEditingModePanel()
        Toast.makeText(context, "Face Delete completed — selected face opened", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /**
     * Commit the single-face tunnel from the exact frozen first-stage mesh.
     * The moving cap is only the crossing control; the tunnel is connected
     * from the frozen outer cap loop to the opposing cube face, preserving
     * every aligned first-stage Side Wall.
     */
    private fun performSingleFaceThroughCut() {
        scene.beginHistoryTransaction()
        try {
        val state = singleFaceExtrudeState?.takeIf { it.stage == 2 }
        if (state == null || state.frozenStageOnePositions == null ||
            state.frozenStageOneTopology == null || state.frozenCapFace == null
        ) {
            Toast.makeText(context, "Complete both single-face Extrude stages first", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(state.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareSingleFaceThroughCut.commit(
            state.frozenStageOnePositions.toFloatArray(),
            state.frozenStageOneTopology,
            state.frozenCapFace,
            state.capFace
        )
        if (result == null || !scene.updateMeshGeometry(
                item.id,
                result.cut.positions.toList(),
                result.cut.topology,
                smoothSurface = state.smoothSurface
            )
        ) {
            Toast.makeText(context, "Move the Cap Face completely through the opposite face first — mesh was preserved", Toast.LENGTH_LONG).show()
            return
        }
        meshSelectionState.unlockFacePair()
        meshSelectionState.clear()
        singleFaceExtrudeState = null
        refreshEditingModePanel()
        Toast.makeText(context, "Face Delete completed — through-hole committed; frozen Side Walls preserved", Toast.LENGTH_LONG).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    /**
     * Configure multi-face extrusion after the user explicitly taps Extrude Tools.
     * Positive distance moves outward; negative distance moves inward.
     */
    private fun showMultiFaceExtrudeDialog(objectId: String, selectedFaces: List<FloatArray>) {
        if (selectedFaces.size < 2) return
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 4)
        }
        val directionLabel = TextView(context).apply {
            text = "Direction: Outward"
            textSize = 14f
        }
        panel.addView(directionLabel)
        val directionGroup = android.widget.RadioGroup(context).apply {
            orientation = android.widget.RadioGroup.HORIZONTAL
        }
        val outward = android.widget.RadioButton(context).apply {
            text = "Outward"
            id = View.generateViewId()
            isChecked = true
        }
        val inward = android.widget.RadioButton(context).apply {
            text = "Inward"
            id = View.generateViewId()
        }
        directionGroup.addView(outward)
        directionGroup.addView(inward)
        panel.addView(directionGroup)
        val distanceLabel = TextView(context).apply {
            text = "Distance: 0.50"
            textSize = 14f
            setPadding(0, 12, 0, 4)
        }
        panel.addView(distanceLabel)
        val distanceSlider = SeekBar(context).apply {
            max = 199
            progress = 49
        }
        panel.addView(distanceSlider)
        distanceSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val magnitude = (progress + 1) * 0.01f
                distanceLabel.text = "Distance: " + String.format(java.util.Locale.US, "%.2f", magnitude)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        directionGroup.setOnCheckedChangeListener { _, checkedId ->
            directionLabel.text = if (checkedId == inward.id) "Direction: Inward" else "Direction: Outward"
        }
        val dialog = android.app.AlertDialog.Builder(context)
            .setTitle("Multi-Face Extrude")
            .setMessage("${selectedFaces.size} faces selected")
            .setView(panel)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val magnitude = (distanceSlider.progress + 1) * 0.01f
                val distance = if (inward.isChecked) -magnitude else magnitude
                val currentSelection = meshSelectionState.faceSelectionSnapshot()
                val currentObject = scene.getObject(objectId)
                if (meshSelectionState.mode() != MeshSelectionMode.FACE ||
                    currentObject == null || currentObject.locked ||
                    currentSelection == null || currentSelection.objectId != objectId ||
                    currentSelection.faces.size != selectedFaces.size ||
                    currentSelection.faces.indices.any { index ->
                        !currentSelection.faces[index].contentEquals(selectedFaces[index])
                    }
                ) {
                    Toast.makeText(context, "Face selection changed — select the faces again", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    return@setOnClickListener
                }
                val source = currentObject.meshPositions?.toFloatArray() ?: run {
                    val generated = PrimitiveMeshFactory.create(currentObject.primitive)
                    val buffer = generated.positions.duplicate()
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
                val topology = currentObject.meshTopology ?: MeshTopologyFactory.create(currentObject.primitive)
                if (topology == null) {
                    Toast.makeText(context, "Extrude requires supported polygon topology", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                scene.beginHistoryTransaction()
                try {
                    val result = MultiFaceTopologyAwareExtrude.extrude(source, topology, selectedFaces, distance)
                    if (result == null || !scene.updateMeshGeometry(
                            objectId, result.positions.toList(), result.topology,
                            smoothSurface = currentObject.smoothSurface
                        )
                    ) {
                        Toast.makeText(context, "Multi-face Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    meshSelectionState.select(objectId, result.extrudedFaces.first())
                    if (result.extrudedFaces.size > 1) {
                        meshSelectionState.selectFaces(objectId, result.extrudedFaces.drop(1))
                    }
                    val direction = if (distance < 0f) "inward" else "outward"
                    Toast.makeText(context, "${result.extrudedFaces.size} faces extruded $direction", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                } finally {
                    scene.endHistoryTransaction()
                }
            }
        }
        dialog.show()
    }

    /** Remove both locked caps and connect their boundary loops with real tunnel walls. */
    private fun performThroughCut() {
        scene.beginHistoryTransaction()
        try {
        val pair = meshSelectionState.facePairSnapshot()
        val baseline = pairedTunnelReady
        if (pair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED ||
            baseline == null || baseline.objectId != pair.objectId ||
            pairedSecondOutwardExtrudeObjectId != pair.objectId
        ) {
            Toast.makeText(context, "Complete the second outward Extrude before Face Delete", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(pair.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }

        // Commit from the frozen first-stage mesh. This preserves the user's
        // first-extension alignment while removing both caps for the through-opening.
        val result = TopologyAwareThroughCut.cutThrough(
            baseline.originalPositions.toFloatArray(),
            baseline.originalTopology,
            baseline.originalFirstFace,
            baseline.originalSecondFace
        )
        if (result == null || !scene.updateMeshGeometry(
                item.id,
                result.positions.toList(),
                result.topology,
                smoothSurface = baseline.originalSmoothSurface
            )
        ) {
            Toast.makeText(context, "Face Delete failed — original mesh was preserved", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.unlockFacePair()
        meshSelectionState.clear()
        pairedOutwardExtrudeObjectId = null
        pairedSecondOutwardExtrudeObjectId = null
        cameraInput.setPairedScaleInwardEnabled(false)
        // A committed Face Delete completes the pending operation. Clear every
        // preview/baseline flag so Select All + Subdivide works immediately.
        inwardPreview = null
        pairedSourceBaseline = null
        pairedTunnelReady = null
        inwardTravelDepth = 0f
        subdivideSelectAllObjectId = null
        refreshEditingModePanel()
        Toast.makeText(context, "Face Delete completed — clean through-tunnel created", Toast.LENGTH_SHORT).show()
    
        } finally {
            scene.endHistoryTransaction()
        }
    }

    private fun refreshMeshSelectionToolbar() {
        meshModeButtons.forEach { (mode, button) ->
            button.isSelected = mode == meshSelectionState.mode()
            button.invalidate()
        }
    }


    /** Floating, functional Manual IK controls for the live 3D viewport. */
    private fun buildManualRigControls(): HorizontalScrollView {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(5), dp(6), dp(5))
            background = roundedBackground(Color.argb(225, 13, 20, 33), 12)
            elevation = dp(8).toFloat()
        }

        fun addAction(label: String, action: () -> Unit) {
            val button = TextView(context).apply {
                text = label
                textSize = 10f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(10), dp(9), dp(10))
                background = roundedBackground(Color.rgb(37, 53, 75), 8)
                setOnClickListener { action() }
            }
            panel.addView(button, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(38)).apply {
                marginEnd = dp(5)
            })
        }

        fun activateRig(rig: ManualRig) {
            if (!manualRigSession.setRig(rig)) {
                Toast.makeText(context, "Could not update Manual Rig", Toast.LENGTH_SHORT).show()
                return
            }
            manualRigViewportEnabled = true
            renderer.setManualRigOverlay(manualRigSession.snapshot(), manualRigSession.selectedId())
            if (::manualRigControls.isInitialized) manualRigControls.visibility = View.VISIBLE
            glView.requestRender()
        }

        addAction("ROOT") {
            val selected = scene.selectedObject()
            val supportedShape = selected?.takeIf {
                it.type == SceneObjectType.SHAPE ||
                    it.type == SceneObjectType.OBJECT ||
                    it.type == SceneObjectType.CHARACTER
            }
            if (supportedShape == null) {
                Toast.makeText(context, "Select a Shape, Object, or Character first", Toast.LENGTH_SHORT).show()
            } else {
                val position = scene.worldTransform(supportedShape.id)?.position
                val rig = position?.let { ManualRig.create(it) }
                if (rig == null) {
                    Toast.makeText(context, "Could not create ROOT for this Shape", Toast.LENGTH_SHORT).show()
                } else {
                    activateRig(rig)
                    Toast.makeText(context, "ROOT BONES created for " + supportedShape.name, Toast.LENGTH_SHORT).show()
                }
            }
        }
        addAction("ROOT LINK") {
            val rig = manualRigSession.snapshot()
            val target = scene.selectedObject()?.takeIf {
                it.type == SceneObjectType.SHAPE ||
                    it.type == SceneObjectType.OBJECT ||
                    it.type == SceneObjectType.CHARACTER
            } ?: lastNonCameraSelectionId?.let { id -> scene.allObjects().firstOrNull { it.id == id } }?.takeIf {
                it.type == SceneObjectType.SHAPE ||
                    it.type == SceneObjectType.OBJECT ||
                    it.type == SceneObjectType.CHARACTER
            }
            if (rig?.rootJoint == null || target == null) {
                Toast.makeText(context, "Select a Shape and create ROOT BONES first", Toast.LENGTH_SHORT).show()
            } else if (manualRigSession.setSceneObjectParent(target.id)) {
                Toast.makeText(context, "ROOT BONES linked to " + target.name, Toast.LENGTH_SHORT).show()
                glView.requestRender()
            } else {
                Toast.makeText(context, "Could not link ROOT BONES to this Shape", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("DETACH") {
            if (manualRigSession.setSceneObjectParent(null)) {
                Toast.makeText(context, "ROOT BONES detached — child Bones preserved", Toast.LENGTH_SHORT).show()
                glView.requestRender()
            } else {
                Toast.makeText(context, "No ROOT BONES to detach", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("ADD BONES") {
            val rig = manualRigSession.snapshot()
            if (rig == null) {
                Toast.makeText(context, "Create ROOT first", Toast.LENGTH_SHORT).show()
            } else {
                val selectedJoint = rig.joints.firstOrNull { it.id == manualRigSession.selectedId() }
                val parent = selectedJoint ?: rig.endJoints.singleOrNull()
                val next = parent?.position?.let {
                    com.crafts3d.ph.scene.Vector3(it.x, it.y + 1f, it.z)
                }
                val updated = if (parent != null && next != null) {
                    rig.appendJointTo(parent.id, next, "Bone " + rig.joints.size)
                } else null
                if (updated == null) {
                    Toast.makeText(context, "Select a Bone or create ROOT first", Toast.LENGTH_SHORT).show()
                } else {
                    activateRig(updated)
                    updated.joints.lastOrNull()?.let { manualRigSession.select(it.id) }
                    Toast.makeText(context, "Child Bone added to " + parent.name, Toast.LENGTH_SHORT).show()
                }
            }
        }
        addAction("DETACH", GlossyIcon.MOVE) {
            if (manualRigSession.setSceneObjectParent(null)) {
                Toast.makeText(context, "ROOT BONES detached — child Bones preserved", Toast.LENGTH_SHORT).show()
                glView.requestRender()
            } else {
                Toast.makeText(context, "No ROOT BONES to detach", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("HANDLE", GlossyIcon.TRANSFORM) {
            val rig = manualRigSession.snapshot()
            val selectedJointId = manualRigSession.selectedId()
            val joint = rig?.joints?.firstOrNull { it.id == selectedJointId }
            if (rig == null || joint == null || joint.role == com.crafts3d.ph.rigging.RigJointRole.ROOT) {
                Toast.makeText(context, "Select a non-root bone first", Toast.LENGTH_SHORT).show()
            } else {
                val parent = rig.joints.firstOrNull { it.id == joint.parentJointId }
                val dx = joint.position.x - (parent?.position?.x ?: joint.position.x - 1f)
                val dy = joint.position.y - (parent?.position?.y ?: joint.position.y)
                val dz = joint.position.z - (parent?.position?.z ?: joint.position.z)
                val length = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.0001f)
                val offset = 0.45f
                val handlePosition = com.crafts3d.ph.scene.Vector3(
                    joint.position.x + dx / length * offset,
                    joint.position.y + dy / length * offset,
                    joint.position.z + dz / length * offset
                )
                val handleName = joint.name.replace(" ", "") + "HandleBone"
                val updated = rig.createBoneHandleForJoint(joint.id, handlePosition, handleName)
                if (updated == null) {
                    Toast.makeText(context, "Could not create Bone Handle", Toast.LENGTH_SHORT).show()
                } else {
                    activateRig(updated)
                    updated.boneHandles.lastOrNull()?.let { manualRigSession.select(it.id) }
                    Toast.makeText(context, "Bone Handle created — drag the sphere to move the bound bone", Toast.LENGTH_SHORT).show()
                }
            }
        }
        addAction("IK HANDLE", GlossyIcon.MOVE) {
            val rig = manualRigSession.snapshot()
            val tip = rig?.endJoints?.singleOrNull()
            val handlePosition = tip?.position?.let {
                com.crafts3d.ph.scene.Vector3(it.x + 0.65f, it.y, it.z)
            }
            val updated = if (rig != null && handlePosition != null) rig.createIkHandle(handlePosition) else null
            if (updated == null) {
                Toast.makeText(context, "Add a CHILD before creating an IK HANDLE", Toast.LENGTH_SHORT).show()
            } else {
                activateRig(updated)
                updated.ikHandles.lastOrNull()?.let { manualRigSession.select(it.id) }
                Toast.makeText(context, "IK HANDLE created — drag the green control", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("LOCK", GlossyIcon.LOCK) {
            if (manualRigSession.toggleRootLock()) {
                val locked = manualRigSession.snapshot()?.rootJoint?.locked == true
                Toast.makeText(context, if (locked) "ROOT BONES locked" else "ROOT BONES unlocked", Toast.LENGTH_SHORT).show()
                glView.requestRender()
            } else {
                Toast.makeText(context, "Create ROOT BONES first", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("DELETE BONES", GlossyIcon.DELETE) {
            val selectedId = manualRigSession.selectedId()
            val selectedJoint = manualRigSession.snapshot()?.joints?.firstOrNull { it.id == selectedId }
            if (selectedJoint == null || selectedJoint.role == com.crafts3d.ph.rigging.RigJointRole.ROOT) {
                Toast.makeText(context, "Select a child Bone to delete", Toast.LENGTH_SHORT).show()
            } else if (manualRigSession.deleteJoint(selectedJoint.id)) {
                Toast.makeText(context, "Selected Bone deleted — child Bones preserved", Toast.LENGTH_SHORT).show()
                glView.requestRender()
            } else {
                Toast.makeText(context, "Could not delete selected Bone", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("MIRROR BONES", GlossyIcon.LOCAL_AXIS) {
            val selectedId = manualRigSession.selectedId()
            val selectedJoint = manualRigSession.snapshot()?.joints?.firstOrNull { it.id == selectedId }
            if (selectedJoint == null || selectedJoint.role == com.crafts3d.ph.rigging.RigJointRole.ROOT) {
                Toast.makeText(context, "Select a child Bone to mirror", Toast.LENGTH_SHORT).show()
            } else {
                val centerX = manualRigSession.snapshot()?.sceneObjectParentId
                    ?.let { scene.worldTransform(it)?.position?.x } ?: 0f
                if (manualRigSession.mirrorJointSubtree(selectedJoint.id, centerX)) {
                    Toast.makeText(context, "Selected Bone branch mirrored across local X", Toast.LENGTH_SHORT).show()
                    glView.requestRender()
                } else {
                    Toast.makeText(context, "Could not mirror selected Bone branch", Toast.LENGTH_SHORT).show()
                }
            }
        }
        addAction("BIND", GlossyIcon.SHAPE_LIBRARY) {
            val rig = manualRigSession.snapshot()
            val item = scene.selectedObject() ?: rig?.sceneObjectParentId?.let { parentId ->
                scene.allObjects().firstOrNull { it.id == parentId }
            }
            if (manualRigSkinBinding != null) {
                Toast.makeText(context, "UNBIND the current mesh before binding another", Toast.LENGTH_SHORT).show()
            } else if (rig == null || item == null) {
                Toast.makeText(context, "Select a mesh and create a rig first", Toast.LENGTH_SHORT).show()
            } else if (item.type == SceneObjectType.CAMERA || item.type == SceneObjectType.GROUP) {
                Toast.makeText(context, "Select a mesh object, not a Camera or Group", Toast.LENGTH_SHORT).show()
            } else if (item.meshTopology != null) {
                Toast.makeText(context, "Bind currently supports triangle meshes; convert topology mesh first", Toast.LENGTH_LONG).show()
            } else {
                val positions = item.meshPositions ?: run {
                    val buffer = PrimitiveMeshFactory.create(item.primitive).positions.duplicate().apply { position(0) }
                    buildList { while (buffer.hasRemaining()) add(buffer.get()) }
                }
                val localJoints = manualRigJointPositionsInObjectSpace(item.id, rig)
                val binding = localJoints?.let {
                    com.crafts3d.ph.rigging.ManualRigSkinBinding.create(item.id, positions, rig, it)
                }
                if (binding == null) {
                    Toast.makeText(context, "Could not bind this mesh to the rig", Toast.LENGTH_SHORT).show()
                } else {
                    manualRigSkinBinding = binding
                    if (scene.updateMeshPositions(item.id, binding.originalMesh())) {
                        Toast.makeText(context, "Mesh bound to Manual Rig", Toast.LENGTH_SHORT).show()
                        glView.requestRender()
                    } else {
                        manualRigSkinBinding = null
                        Toast.makeText(context, "Mesh binding failed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        addAction("UNBIND", GlossyIcon.CLOSE) {
            val binding = manualRigSkinBinding
            if (binding == null) {
                Toast.makeText(context, "No mesh is bound", Toast.LENGTH_SHORT).show()
            } else if (scene.updateMeshPositions(binding.objectId, binding.originalMesh())) {
                manualRigSkinBinding = null
                glView.requestRender()
                Toast.makeText(context, "Original mesh restored", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not restore the original mesh", Toast.LENGTH_SHORT).show()
            }
        }
        addAction("SOLVE", GlossyIcon.MOVE) {
            val rig = manualRigSession.snapshot()
            val handle = rig?.ikHandles?.lastOrNull()
            val solved = if (rig != null && handle != null) {
                ManualRigSolver.solve(rig, handle.id)
            } else null
            if (solved == null) {
                Toast.makeText(context, "Create ROOT, CHILD and HANDLE first", Toast.LENGTH_SHORT).show()
            } else {
                activateRig(solved.rig)
                applyManualRigSkinning(solved.rig)
                val message = if (solved.reachedTarget) "IK solved" else "IK solved — target is out of reach"
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
        addAction("CLEAR", GlossyIcon.DELETE) {
            manualRigSkinBinding?.let { binding ->
                scene.updateMeshPositions(binding.objectId, binding.originalMesh())
            }
            manualRigSkinBinding = null
            manualRigSession.setRig(null)
            renderer.setManualRigOverlay(null, null)
            glView.requestRender()
            Toast.makeText(context, "Manual Rig cleared", Toast.LENGTH_SHORT).show()
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(12), 0, dp(12), 0)
            addView(panel, android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
    }

    /** Converts the rig's world-space joints into the bound object's local space. */
    private fun manualRigJointPositionsInObjectSpace(
        objectId: String,
        rig: ManualRig
    ): Map<String, com.crafts3d.ph.scene.Vector3>? {
        val world = scene.worldMatrix(objectId) ?: return null
        val inverse = FloatArray(16)
        if (!Matrix.invertM(inverse, 0, world, 0)) return null
        return rig.joints.associate { joint ->
            val out = FloatArray(4)
            Matrix.multiplyMV(
                out, 0, inverse, 0,
                floatArrayOf(joint.position.x, joint.position.y, joint.position.z, 1f), 0
            )
            if (!out.all { it.isFinite() } || kotlin.math.abs(out[3]) < 1e-6f) return null
            joint.id to com.crafts3d.ph.scene.Vector3(out[0] / out[3], out[1] / out[3], out[2] / out[3])
        }
    }

    /** Applies deformation from the immutable rest mesh after each successful IK solve. */
    private fun applyManualRigSkinning(rig: ManualRig) {
        val binding = manualRigSkinBinding ?: return
        val currentJoints = manualRigJointPositionsInObjectSpace(binding.objectId, rig) ?: return
        val deformed = binding.deform(currentJoints) ?: return
        if (!scene.updateMeshPositions(binding.objectId, deformed)) {
            Toast.makeText(context, "IK solved, but mesh deformation could not be applied", Toast.LENGTH_SHORT).show()
        }
        glView.requestRender()
    }

    private fun manualRigControlsParams() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP
        setMargins(0, dp(62), 0, 0)
    }

    private fun buildHint(): View {
        return TextView(context).apply {
            text = "Swipe: 1 finger moves / tilts  •  2 fingers: vertical pan + pinch zoom"
            setTextColor(Color.rgb(188, 199, 216))
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = roundedBackground(Color.argb(165, 17, 24, 38), 12)
        }
    }

    private fun iconButton(symbol: String, description: String, action: () -> Unit): View {
        val icon = when (description) {
            "Scene Tree" -> GlossyIcon.SCENE_TREE
            "Shape Library" -> GlossyIcon.SHAPE_LIBRARY
            "Transform Inspector" -> GlossyIcon.TRANSFORM
            "Reset camera" -> GlossyIcon.CAMERA_RESET
            "Select tool" -> GlossyIcon.SELECT
            "Global axis" -> GlossyIcon.GLOBAL_AXIS
            "Local axis" -> GlossyIcon.LOCAL_AXIS
            "Move tool" -> GlossyIcon.MOVE
            "Rotate tool" -> GlossyIcon.ROTATE
            "Scale tool" -> GlossyIcon.SCALE
            "Animation Panel" -> GlossyIcon.ANIMATION_PANEL
            "Undo" -> GlossyIcon.UNDO
            "Redo" -> GlossyIcon.REDO
            else -> GlossyIcon.TRANSFORM
        }
        return GlossyIconView(context, icon, description).apply {
            setOnClickListener { action() }
        }
    }

    // Compact Gizmo Control touch targets; the other editor toolbars retain their own sizing.
    private fun toolParams() = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
        bottomMargin = dp(2)
    }

    private fun recordAnimationTransform(objectId: String, transform: com.crafts3d.ph.scene.Transform3D) {
        if (!animationRecorder.isRecording) return
        val target = if (::animationPanel.isInitialized) animationPanel.activeRecordingTarget() else null
        if (target == null) {
            animationRecorder.setRecording(false)
            return
        }
        val (stateId, frame) = target
        val range = animationEngine.frameRange(stateId) ?: AnimationFrameRange(frame, frame)
        animationEngine.ensureState(stateId, range)
        if (animationRecorder.record(stateId, frame, objectId, transform)) {
            glView.requestRender()
        }
    }

    private fun roundedBackground(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), Color.argb(55, 210, 225, 245))
    }

    private fun topRightParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.TOP or Gravity.END
        setMargins(0, dp(12), dp(12), 0)
    }

    private fun responsivePanelParams(
        preferredLeftDp: Int,
        preferredWidthDp: Int,
        topDp: Int,
        height: Int = LayoutParams.WRAP_CONTENT
    ): LayoutParams {
        val screenWidthDp =
            (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
        val availableWidthDp = (screenWidthDp - 24).coerceAtLeast(1)
        val panelWidthDp = preferredWidthDp.coerceAtMost(availableWidthDp)
        val maxLeftDp = (screenWidthDp - panelWidthDp - 12).coerceAtLeast(12)
        val leftDp = preferredLeftDp.coerceIn(12, maxLeftDp)
        return LayoutParams(dp(panelWidthDp), height).apply {
            gravity = Gravity.TOP or Gravity.START
            setMargins(dp(leftDp), dp(topDp), 0, 0)
        }
    }

    private fun projectMenuParams() = responsivePanelParams(12, 300, 64)

    private fun projectMenuIconParams() = LayoutParams(dp(44), dp(44)).apply {
        gravity = Gravity.TOP or Gravity.START
        setMargins(dp(12), dp(12), 0, 0)
    }

    private fun sceneTreeParams() = responsivePanelParams(60, 224, 64)

    private fun sceneTreeIconParams() = LayoutParams(dp(44), dp(44)).apply {
        gravity = Gravity.TOP or Gravity.START
        setMargins(dp(60), dp(12), 0, 0)
    }

    private fun shapeLibraryParams() = responsivePanelParams(156, 190, 64)

    private fun shapeLibraryIconParams() = LayoutParams(dp(44), dp(44)).apply {
        gravity = Gravity.TOP or Gravity.START
        setMargins(dp(156), dp(12), 0, 0)
    }

    private fun floatingHistoryIconParams(leftDp: Int) = LayoutParams(dp(44), dp(44)).apply {
        gravity = Gravity.TOP or Gravity.START
        setMargins(dp(leftDp), dp(12), 0, 0)
    }

    private fun transformInspectorParams() =
        responsivePanelParams(108, 224, 64, dp(168))

    private fun transformInspectorIconParams() = LayoutParams(dp(44), dp(44)).apply {
        gravity = Gravity.TOP or Gravity.START
        setMargins(dp(108), dp(12), 0, 0)
    }

    private fun bottomLeftParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.BOTTOM or Gravity.START
        setMargins(dp(10), 0, 0, dp(10))
    }

    private fun bottomCenterParams() = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        setMargins(dp(8), 0, dp(8), dp(62))
    }

        private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}


/** Lightweight Android overlay for the live Vertex Mode selection marquee. */
private class VertexBoxSelectionOverlay(context: Context) : View(context) {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(64, 143, 175, 196)
        style = Paint.Style.FILL
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(143, 175, 196)
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * resources.displayMetrics.density
    }
    @Volatile private var selectionRect: VertexSelectionRect? = null

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setSelectionRect(rect: VertexSelectionRect?) {
        selectionRect = rect
        visibility = if (rect == null) GONE else VISIBLE
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rect = selectionRect ?: return
        val bounds = RectF(rect.left, rect.top, rect.right, rect.bottom)
        canvas.drawRect(bounds, fillPaint)
        canvas.drawRect(bounds, outlinePaint)
    }
}
