package com.crafts3d.ph.editor

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.app.AlertDialog
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.crafts3d.ph.animation.AnimationClip
import com.crafts3d.ph.animation.AnimationClipLibrary
import com.crafts3d.ph.animation.AnimationChannel
import com.crafts3d.ph.animation.AnimationKeyframe
import com.crafts3d.ph.animation.AnimationInterpolation
import com.crafts3d.ph.animation.withKeyframe
import com.crafts3d.ph.animation.withoutKeyframe
import com.crafts3d.ph.animation.AnimationKeyframeClipboard
import com.crafts3d.ph.animation.copyKeyframesAtFrame
import com.crafts3d.ph.animation.pasteKeyframesAtFrame
import com.crafts3d.ph.animation.moveKeyframesAtFrame
import com.crafts3d.ph.animation.AnimationController
import com.crafts3d.ph.animation.AnimationUndoHistory
import com.crafts3d.ph.animation.AnimationStateLibrary
import com.crafts3d.ph.animation.AnimationStateUndoHistory
import com.crafts3d.ph.animation.AnimationState
import com.crafts3d.ph.animation.AnimationStatePlaybackController
import com.crafts3d.ph.animation.AnimationStateSceneBridge
import com.crafts3d.ph.animation.AnimationStateMode
import com.crafts3d.ph.animation.AnimationSceneBridge
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.engine.CameraOrbitMath
import com.crafts3d.ph.engine.FaceExtrudeGeometry
import com.crafts3d.ph.engine.PrimitiveMeshFactory
import com.crafts3d.ph.engine.MeshTopologyFactory
import com.crafts3d.ph.engine.TopologyAwareFaceExtrude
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
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.engine.TransformMode
import com.crafts3d.ph.input.CameraInputController
import com.crafts3d.ph.scene.Vector3
import com.crafts3d.ph.scene.Transform3D
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.SceneProjectCodec
import com.crafts3d.ph.scene.CameraCompositionMode
import com.crafts3d.ph.scene.CameraCompositionProfile
import com.crafts3d.ph.modeling.library.ShapeLibrary
import com.crafts3d.ph.modeling.library.ShapeLibraryManager
import com.crafts3d.ph.scene.tree.SceneTree
import com.crafts3d.ph.ui.GlossyIcon
import com.crafts3d.ph.ui.GlossyIconView

class FullscreenEditor(
    context: Context,
    private val onSaveRequested: (String) -> Unit = {},
    private val onLoadRequested: () -> Unit = {}
) : FrameLayout(context) {
    private val camera = Camera3D()
    private val scene = SceneManager()
    private val meshSelectionState = MeshComponentSelectionState()
    // Scene animation is evaluated on the existing GLSurfaceView render thread.
    private val initialAnimationClip = AnimationClip(name = "Untitled", startFrame = 1, endFrame = 24)
    @Volatile private var animationClipLibrary = AnimationClipLibrary(listOf(initialAnimationClip), initialAnimationClip.id)
    @Volatile private var animationStateLibrary = AnimationStateLibrary()
    private val animationStateUndoHistory = AnimationStateUndoHistory()
    private val animationStatePlayback = AnimationStatePlaybackController()
    @Volatile private var stateEditingMode = false
    private val animationController = AnimationController(initialClip = initialAnimationClip)
    private val animationUndoHistory = AnimationUndoHistory(initialAnimationClip)
    @Volatile private var autoKeyEnabled = false
    @Volatile private var keyframeClipboard: AnimationKeyframeClipboard? = null
    @Volatile private var animationStateClipboard: AnimationKeyframeClipboard? = null
    private val animationBridge = AnimationSceneBridge(
        controller = animationController,
        readTransform = { id -> scene.getObject(id)?.transform },
        writeTransform = { id, transform -> scene.updateTransform(id, transform) }
    )
    private val animationStateBridge = AnimationStateSceneBridge(
        readTransform = { id -> scene.getObject(id)?.transform },
        writeTransform = { id, transform -> scene.updateTransform(id, transform) }
    )
    private val renderer = Renderer3D(
        camera = camera,
        scene = scene,
        meshSelection = meshSelectionState,
        animationBridge = animationBridge,
        stateBridge = animationStateBridge,
        statePlayback = animationStatePlayback,
        stateLibraryProvider = { animationStateLibrary },
        animationFramesPerSecond = { animationController.clip?.framesPerSecond ?: 24 },
        onAnimationFrameChanged = { frame ->
            post {
                if (::animationPanel.isInitialized) animationPanel.setPlayheadFrame(frame)
            }
        }
    )
    private val glView = GLSurfaceView(context)
    private val cameraInput = CameraInputController(camera, scene, meshSelectionState) { inwardDeltaPixels ->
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
    }
    private val shapeLibraryManager = ShapeLibraryManager(scene)
    private lateinit var shapeLibrary: ShapeLibrary
    private lateinit var transformMenu: LinearLayout
    private lateinit var projectMenu: LinearLayout
    private lateinit var projectNameInput: EditText
    private lateinit var selectionLabel: TextView
    private lateinit var sceneTree: SceneTree
    private lateinit var transformInspector: TransformInspector
    private lateinit var cameraListPanel: LinearLayout
    private lateinit var cameraSettingsPanel: LinearLayout
    private lateinit var cameraSettingsScroll: ScrollView
    private lateinit var animationPanel: AnimationPanel
    private lateinit var animationButton: GlossyIconView
    private var cameraListExpanded = false
    private var cameraSettingsExpanded = false
    private var animationPanelExpanded = false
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
        setBackgroundColor(Color.rgb(9, 13, 22))
        // A fresh editor opens with an empty user scene. The internal Default Camera
        // remains available for MainViewport rendering but is hidden from the SCList.
        scene.ensureDefaultCamera()
        cameraInput.onObjectTransformCommitted = ::recordAutoKeyChanges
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
                val normalHandled = cameraInput.onTouchEvent(event)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    // Keep Scene List, viewport selection and the visible Gizmo on the
                    // same authoritative SceneManager selection after every completed touch.
                    if (::sceneTree.isInitialized) sceneTree.refresh()
                    refreshSelectionState()
                    if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
                }
                normalHandled
            }
            handled
        }
        addView(glView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        shapeLibrary = ShapeLibrary(context) { item ->
            val added = shapeLibraryManager.addShape(item)
            if (added != null) {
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
            addView(buildTransformToolbar())
        }
        addView(topToolbar, topRightParams())
        cameraListPanel = buildCameraListPanel().apply { visibility = View.GONE }
        addView(cameraListPanel, cameraListPanelParams())
        cameraSettingsPanel = buildCameraSettingsPanel()
        cameraSettingsScroll = ScrollView(context).apply {
            addView(cameraSettingsPanel)
            visibility = View.GONE
            isFillViewport = true
        }
        addView(cameraSettingsScroll, cameraSettingsPanelParams())
        projectMenu = buildProjectMenuPanel().apply { visibility = View.GONE }
        addView(projectMenu, projectMenuParams())
        shapeLibrary.visibility = View.GONE
        addView(shapeLibrary, shapeLibraryParams())
        transformInspector = TransformInspector(context, scene) { objectId, before, after ->
            recordAutoKeyChanges(objectId, before, after)
            // Keep the camera fixed and avoid rebuilding Scene Tree rows for every typed digit.
            transformInspector.refresh()
        }.apply { visibility = View.GONE }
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
                pruneDeletedObjectEditingState()
                val currentActiveId = scene.activeCameraId()
                if (currentActiveId != lastActiveCameraId) {
                    // Active-camera metadata must never replace the untouched MainViewport rig.
                    lastActiveCameraId = currentActiveId
                }
                refreshCameraListPanel()
            }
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
                    val success = draggedId != null && scene.setParent(draggedId, null)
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
        animationPanel = AnimationPanel(context).apply {
            visibility = View.GONE
            onPlay = {
                glView.queueEvent {
                    val state = animationStateLibrary.activeState
                    if (state != null) {
                        animationBridge.stop()
                        if (animationStatePlayback.activeStateId != state.id) animationStatePlayback.select(state)
                        animationStatePlayback.play()
                        animationStateBridge.apply(animationStateLibrary, state.id, animationStatePlayback.currentFramePosition)
                    } else {
                        animationStateBridge.restore()
                        animationStatePlayback.select(null)
                        animationBridge.play()
                    }
                }
            }
            onPause = {
                glView.queueEvent {
                    if (animationStatePlayback.activeStateId != null) animationStatePlayback.pause()
                    else animationBridge.pause()
                }
            }
            onStop = {
                glView.queueEvent {
                    if (animationStatePlayback.activeStateId != null) {
                        val frame = animationStatePlayback.stop()
                        animationStateBridge.apply(animationStateLibrary, animationStatePlayback.activeStateId!!, frame.toDouble())
                    } else {
                        animationBridge.stop()
                    }
                }
            }
            onSeek = { frame ->
                glView.queueEvent {
                    val stateId = animationStatePlayback.activeStateId
                    if (stateId != null) {
                        animationStatePlayback.seek(frame)
                        animationStateBridge.apply(animationStateLibrary, stateId, animationStatePlayback.currentFramePosition)
                    } else {
                        animationBridge.seek(frame)
                    }
                }
                glView.requestRender()
            }
            onLoopChanged = { enabled ->
                glView.queueEvent {
                    animationController.isLooping = enabled
                    animationStatePlayback.isLooping = enabled
                }
            }
            onAutoKeyChanged = { enabled -> autoKeyEnabled = enabled }
            onUndo = {
                glView.queueEvent {
                    if (stateEditingMode) {
                        animationStateUndoHistory.undo()?.let { restored ->
                            animationStateLibrary = restored
                            val state = restored.activeState
                            if (state != null) {
                                animationStatePlayback.select(state)
                                animationStateBridge.apply(restored, state.id, state.startFrame.toDouble())
                            } else {
                                animationStatePlayback.select(null)
                                animationStateBridge.restore()
                            }
                            post {
                                animationPanel.setAnimationStates(restored.states, restored.activeStateId)
                                animationPanel.setActiveAnimationState(restored.activeStateId)
                                animationPanel.setFrameRange(state?.startFrame ?: 1, state?.endFrame ?: 24)
                                animationPanel.setPlayheadFrame(state?.startFrame ?: 1)
                                animationPanel.setUndoRedoEnabled(animationStateUndoHistory.canUndo, animationStateUndoHistory.canRedo)
                                glView.requestRender()
                            }
                        }
                    } else {
                        val restored = animationUndoHistory.undo()
                        if (restored != null) {
                            val frame = animationController.currentFrame
                            animationBridge.replaceClipPreservingScene(restored, frame)
                            syncActiveAnimationClip(restored)
                            post {
                                animationPanel.setFrameRange(restored.startFrame, restored.endFrame)
                                animationPanel.setKeyframeFrames(restored.tracks.flatMap { it.keyframes }.map { it.frame }.toSet())
                                animationPanel.setPlayheadFrame(frame)
                                animationPanel.setUndoRedoEnabled(animationUndoHistory.canUndo, animationUndoHistory.canRedo)
                                glView.requestRender()
                            }
                        }
                    }
                }
            }
            onRedo = {
                glView.queueEvent {
                    if (stateEditingMode) {
                        animationStateUndoHistory.redo()?.let { restored ->
                            animationStateLibrary = restored
                            val state = restored.activeState
                            if (state != null) {
                                animationStatePlayback.select(state)
                                animationStateBridge.apply(restored, state.id, state.startFrame.toDouble())
                            } else {
                                animationStatePlayback.select(null)
                                animationStateBridge.restore()
                            }
                            post {
                                animationPanel.setAnimationStates(restored.states, restored.activeStateId)
                                animationPanel.setActiveAnimationState(restored.activeStateId)
                                animationPanel.setFrameRange(state?.startFrame ?: 1, state?.endFrame ?: 24)
                                animationPanel.setPlayheadFrame(state?.startFrame ?: 1)
                                animationPanel.setUndoRedoEnabled(animationStateUndoHistory.canUndo, animationStateUndoHistory.canRedo)
                                glView.requestRender()
                            }
                        }
                    } else {
                        val restored = animationUndoHistory.redo()
                        if (restored != null) {
                            val frame = animationController.currentFrame
                            animationBridge.replaceClipPreservingScene(restored, frame)
                            syncActiveAnimationClip(restored)
                            post {
                                animationPanel.setFrameRange(restored.startFrame, restored.endFrame)
                                animationPanel.setKeyframeFrames(restored.tracks.flatMap { it.keyframes }.map { it.frame }.toSet())
                                animationPanel.setPlayheadFrame(frame)
                                animationPanel.setUndoRedoEnabled(animationUndoHistory.canUndo, animationUndoHistory.canRedo)
                                glView.requestRender()
                            }
                        }
                    }
                }
            }
            onClipSelected = { clipId ->
                if (clipId != animationClipLibrary.activeClipId) {
                    glView.queueEvent {
                        animationStateBridge.restore()
                        animationStatePlayback.select(null)
                        animationStateLibrary = animationStateLibrary.clearSelection()
                        stateEditingMode = false
                        animationPanel.setActiveAnimationState(null)
                        animationController.clip?.let { syncActiveAnimationClip(it) }
                        val selected = animationClipLibrary.select(clipId)
                        animationClipLibrary = selected
                        animationUndoHistory.reset(selected.activeClip)
                        animationBridge.setClip(selected.activeClip)
                        post { refreshAnimationClipPanel(selected.activeClip!!) }
                    }
                }
            }
            onCreateClip = { showCreateAnimationClipDialog() }
            onRenameClip = { showRenameAnimationClipDialog() }
            onDeleteClip = { showDeleteAnimationClipDialog() }
            onAddState = {
                val clip = animationClipLibrary.activeClip
                if (clip != null) {
                    val existing = animationStateLibrary.states
                    val pose = scene.allObjects()
                        .filter { it.type != SceneObjectType.CAMERA && it.type != SceneObjectType.GROUP }
                        .associate { it.id to it.transform }
                    val state = AnimationState(
                        name = "State ${existing.size + 1}",
                        mode = AnimationStateMode.CONTINUE_POSE,
                        startFrame = clip.startFrame,
                        endFrame = clip.endFrame,
                        initialPose = pose
                    )
                    recordAnimationStateEdit(animationStateLibrary.add(state))
                    stateEditingMode = true
                    glView.queueEvent {
                        animationBridge.stop()
                        animationStatePlayback.select(animationStateLibrary.activeState)
                        animationStateBridge.apply(animationStateLibrary, state.id, state.startFrame.toDouble())
                    }
                    animationPanel.setAnimationStates(
                        animationStateLibrary.states,
                        animationStateLibrary.activeStateId
                    )
                    Toast.makeText(context, "${state.name} added", Toast.LENGTH_SHORT).show()
                }
            }
            onSelectState = { stateId ->
                glView.queueEvent {
                    animationBridge.stop()
                    stateEditingMode = true
                    animationStateLibrary = animationStateLibrary.select(stateId)
                    val state = animationStateLibrary.activeState
                    animationStatePlayback.select(state)
                    if (state != null) {
                        animationStateBridge.apply(animationStateLibrary, state.id, state.startFrame.toDouble())
                    }
                    post {
                        animationPanel.setActiveAnimationState(animationStateLibrary.activeStateId)
                        animationPanel.setFrameRange(state?.startFrame ?: 1, state?.endFrame ?: 24)
                        animationPanel.setPlayheadFrame(state?.startFrame ?: 1)
                        glView.requestRender()
                    }
                }
            }
            onToggleStateMode = { stateId ->
                val current = animationStateLibrary.states.firstOrNull { it.id == stateId }
                if (current != null) {
                    val updatedMode = if (current.mode == AnimationStateMode.CONTINUE_POSE) {
                        AnimationStateMode.INDEPENDENT
                    } else {
                        AnimationStateMode.CONTINUE_POSE
                    }
                    recordAnimationStateEdit(animationStateLibrary.update(stateId) {
                        it.copy(mode = updatedMode)
                    })
                    animationStateLibrary.states.firstOrNull { it.id == stateId }?.let {
                        animationPanel.refreshAnimationStateMode(it)
                        Toast.makeText(
                            context,
                            "${it.name}: ${if (it.mode == AnimationStateMode.CONTINUE_POSE) "Continue Pose" else "Independent"}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            onCopyKeyframes = { frame ->
                glView.queueEvent {
                    val state = animationStateLibrary.activeState
                    if (state != null) {
                        val copied = state.copyKeyframesAtFrame(frame)
                        animationStateClipboard = copied.takeUnless { it.isEmpty }
                        keyframeClipboard = null
                        post {
                            Toast.makeText(context,
                                if (copied.isEmpty) "No State keyframes at frame $frame" else "Copied ${copied.entries.size} State keyframe(s)",
                                Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val clip = animationController.clip
                        if (clip == null) {
                            post { Toast.makeText(context, "No active animation clip", Toast.LENGTH_SHORT).show() }
                        } else {
                            val copied = clip.copyKeyframesAtFrame(frame)
                            keyframeClipboard = copied.takeUnless { it.isEmpty }
                            animationStateClipboard = null
                            post {
                                Toast.makeText(context,
                                    if (copied.isEmpty) "No keyframes at frame $frame" else "Copied ${copied.entries.size} keyframe(s)",
                                    Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            onPasteKeyframes = { frame ->
                glView.queueEvent {
                    val state = animationStateLibrary.activeState
                    if (state != null) {
                        val copied = animationStateClipboard
                        if (copied == null) {
                            post { Toast.makeText(context, "Copy keyframes from this State first", Toast.LENGTH_SHORT).show() }
                        } else {
                            try {
                                val updated = state.pasteKeyframesAtFrame(copied, frame)
                                recordAnimationStateEdit(animationStateLibrary.update(state.id) { updated })
                                post {
                                    animationPanel.setAnimationStates(animationStateLibrary.states, animationStateLibrary.activeStateId)
                                    animationPanel.setPlayheadFrame(frame)
                                    glView.requestRender()
                                    Toast.makeText(context, "Pasted ${copied.entries.size} State keyframe(s) at frame $frame", Toast.LENGTH_SHORT).show()
                                }
                            } catch (error: IllegalArgumentException) {
                                post { Toast.makeText(context, error.message ?: "Paste failed", Toast.LENGTH_SHORT).show() }
                            }
                        }
                    } else {
                        val clip = animationController.clip
                        val copied = keyframeClipboard
                        if (clip == null || copied == null) {
                            post { Toast.makeText(context, "Copy keyframes first", Toast.LENGTH_SHORT).show() }
                        } else {
                            try {
                                val updated = clip.pasteKeyframesAtFrame(copied, frame)
                                animationBridge.replaceClipPreservingScene(updated, frame)
                                recordAnimationEdit(updated)
                                post {
                                    animationPanel.setFrameRange(updated.startFrame, updated.endFrame)
                                    animationPanel.setKeyframeFrames(updated.tracks.flatMap { it.keyframes }.map { it.frame }.toSet())
                                    animationPanel.setPlayheadFrame(frame)
                                    glView.requestRender()
                                    Toast.makeText(context, "Pasted ${copied.entries.size} keyframe(s) at frame $frame", Toast.LENGTH_SHORT).show()
                                }
                            } catch (error: IllegalArgumentException) {
                                post { Toast.makeText(context, error.message ?: "Paste failed", Toast.LENGTH_SHORT).show() }
                            }
                        }
                    }
                }
            }
            onMoveKeyframes = { sourceFrame ->
                val targetInput = EditText(context).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    hint = "Target frame"
                }
                AlertDialog.Builder(context)
                    .setTitle("Move Keyframes from Frame $sourceFrame")
                    .setView(targetInput)
                    .setNegativeButton("CANCEL", null)
                    .setPositiveButton("MOVE") { _, _ ->
                        val targetFrame = targetInput.text.toString().toIntOrNull()
                        if (targetFrame == null) {
                            Toast.makeText(context, "Enter a valid target frame", Toast.LENGTH_SHORT).show()
                        } else {
                            glView.queueEvent {
                                val state = animationStateLibrary.activeState
                                if (state != null) {
                                    try {
                                        val updated = state.moveKeyframesAtFrame(sourceFrame, targetFrame)
                                        if (updated == state) {
                                            post { Toast.makeText(context, "No State keyframes to move at frame $sourceFrame", Toast.LENGTH_SHORT).show() }
                                        } else {
                                            recordAnimationStateEdit(animationStateLibrary.update(state.id) { updated })
                                            post {
                                                animationPanel.setAnimationStates(animationStateLibrary.states, animationStateLibrary.activeStateId)
                                                animationPanel.setPlayheadFrame(targetFrame)
                                                glView.requestRender()
                                                Toast.makeText(context, "State keyframes moved to frame $targetFrame", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } catch (error: IllegalArgumentException) {
                                        post { Toast.makeText(context, error.message ?: "Move failed", Toast.LENGTH_SHORT).show() }
                                    }
                                } else {
                                    val clip = animationController.clip
                                    if (clip == null) {
                                        post { Toast.makeText(context, "No active animation clip", Toast.LENGTH_SHORT).show() }
                                    } else {
                                        try {
                                            val updated = clip.moveKeyframesAtFrame(sourceFrame, targetFrame)
                                            if (updated == clip) {
                                                post { Toast.makeText(context, "No keyframes to move at frame $sourceFrame", Toast.LENGTH_SHORT).show() }
                                            } else {
                                                animationBridge.replaceClipPreservingScene(updated, targetFrame)
                                                recordAnimationEdit(updated)
                                                post {
                                                    animationPanel.setFrameRange(updated.startFrame, updated.endFrame)
                                                    animationPanel.setKeyframeFrames(updated.tracks.flatMap { it.keyframes }.map { it.frame }.toSet())
                                                    animationPanel.setPlayheadFrame(targetFrame)
                                                    glView.requestRender()
                                                    Toast.makeText(context, "Keyframes moved to frame $targetFrame", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        } catch (error: IllegalArgumentException) {
                                            post { Toast.makeText(context, error.message ?: "Move failed", Toast.LENGTH_SHORT).show() }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    .show()
            }
            onEditKeyframe = { frame, channel ->
                val selectedId = scene.selectedObject()?.takeIf {
                    it.type != SceneObjectType.CAMERA &&
                        it.type != SceneObjectType.GROUP &&
                        !it.locked
                }?.id
                if (selectedId == null) {
                    Toast.makeText(context, "Select an unlocked 3D object first", Toast.LENGTH_SHORT).show()
                } else {
                    val targetStateId = animationStateLibrary.activeStateId
                    glView.queueEvent {
                        val state = targetStateId?.let { id -> animationStateLibrary.states.firstOrNull { it.id == id } }
                        val clip = if (targetStateId == null) animationController.clip else null
                        val key = state?.tracks?.firstOrNull {
                            it.objectId == selectedId && it.channel == channel
                        }?.keyframes?.firstOrNull { it.frame == frame }
                            ?: clip?.tracks?.firstOrNull {
                                it.objectId == selectedId && it.channel == channel
                            }?.keyframes?.firstOrNull { it.frame == frame }
                        post {
                            if ((state == null && clip == null) || key == null) {
                                Toast.makeText(context, "No keyframe for this object/channel at frame " + frame, Toast.LENGTH_SHORT).show()
                            } else {
                                val fields = listOf(
                                    EditText(context).apply { setText(key.value.x.toString()); hint = "X" },
                                    EditText(context).apply { setText(key.value.y.toString()); hint = "Y" },
                                    EditText(context).apply { setText(key.value.z.toString()); hint = "Z" }
                                )
                                val interpolationOptions = AnimationInterpolation.values()
                                val interpolationSpinner = Spinner(context).apply {
                                    adapter = ArrayAdapter(
                                        context,
                                        android.R.layout.simple_spinner_dropdown_item,
                                        interpolationOptions.map { it.name }
                                    )
                                    setSelection(interpolationOptions.indexOf(key.interpolation).coerceAtLeast(0))
                                }
                                val editor = LinearLayout(context).apply {
                                    orientation = LinearLayout.VERTICAL
                                    setPadding(dp(20), dp(8), dp(20), dp(4))
                                    fields.forEach { field ->
                                        field.inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                                            android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or
                                            android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                                        addView(field, LinearLayout.LayoutParams(
                                            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
                                        ))
                                    }
                                    addView(TextView(context).apply {
                                        text = "Interpolation to next keyframe"
                                        textSize = 12f
                                    }, LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT, dp(28)
                                    ))
                                    addView(interpolationSpinner, LinearLayout.LayoutParams(
                                        LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
                                    ))
                                }
                                val editDialog = AlertDialog.Builder(context)
                                    .setTitle("Edit " + channel.name + " · Frame " + frame)
                                    .setView(editor)
                                    .setNegativeButton("CANCEL", null)
                                    .setPositiveButton("SAVE", null)
                                    .create()
                                editDialog.setOnShowListener {
                                    editDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                        val values = fields.map { it.text.toString().trim().toFloatOrNull() }
                                        if (values.any { it == null || !it.isFinite() }) {
                                            Toast.makeText(context, "Enter three valid finite numbers", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val x = values[0]!!
                                            val y = values[1]!!
                                            val z = values[2]!!
                                            editDialog.dismiss()
                                            glView.queueEvent {
                                                val editedKey = AnimationKeyframe(
                                                    frame,
                                                    Vector3(x, y, z),
                                                    interpolationOptions.getOrNull(interpolationSpinner.selectedItemPosition) ?: key.interpolation
                                                )
                                                if (targetStateId != null) {
                                                    val currentState = animationStateLibrary.states.firstOrNull { it.id == targetStateId }
                                                    if (currentState != null) {
                                                        val updatedState = currentState.withKeyframe(selectedId, channel, editedKey)
                                                        recordAnimationStateEdit(animationStateLibrary.update(targetStateId) { updatedState })
                                                        post {
                                                            animationPanel.setAnimationStates(animationStateLibrary.states, animationStateLibrary.activeStateId)
                                                            animationPanel.setPlayheadFrame(frame)
                                                            glView.requestRender()
                                                            Toast.makeText(context, "State keyframe updated", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                } else {
                                                    val current = animationController.clip
                                                    if (current != null) {
                                                        val updated = current.withKeyframe(selectedId, channel, editedKey)
                                                        animationBridge.replaceClipPreservingScene(updated, frame)
                                                        recordAnimationEdit(updated)
                                                        post {
                                                            animationPanel.setFrameRange(updated.startFrame, updated.endFrame)
                                                            animationPanel.setKeyframeFrames(updated.tracks.flatMap { it.keyframes }.map { it.frame }.toSet())
                                                            Toast.makeText(context, "Keyframe updated", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                editDialog.show()
                            }
                        }
                    }
                }
            }
            onDeleteKeyframe = { frame, channel ->
                val selectedId = scene.selectedObject()?.takeIf {
                    it.type != SceneObjectType.CAMERA &&
                        it.type != SceneObjectType.GROUP &&
                        !it.locked
                }?.id
                if (selectedId == null) {
                    Toast.makeText(context, "Select an unlocked 3D object first", Toast.LENGTH_SHORT).show()
                } else {
                    val targetStateId = animationStateLibrary.activeStateId
                    glView.queueEvent {
                        val currentState = targetStateId?.let { id -> animationStateLibrary.states.firstOrNull { it.id == id } }
                        val current = if (targetStateId == null) animationController.clip else null
                        val track = currentState?.tracks?.firstOrNull {
                            it.objectId == selectedId && it.channel == channel
                        } ?: current?.tracks?.firstOrNull {
                            it.objectId == selectedId && it.channel == channel
                        }
                        if ((currentState == null && current == null) || track?.keyframes?.none { it.frame == frame } != false) {
                            post {
                                Toast.makeText(context, "No keyframe to delete at frame " + frame, Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            if (targetStateId != null && currentState != null) {
                                val updatedState = currentState.withoutKeyframe(selectedId, channel, frame)
                                recordAnimationStateEdit(animationStateLibrary.update(targetStateId) { updatedState })
                                post {
                                    animationPanel.setAnimationStates(animationStateLibrary.states, animationStateLibrary.activeStateId)
                                    animationPanel.setPlayheadFrame(frame)
                                    glView.requestRender()
                                    Toast.makeText(context, "State keyframe deleted", Toast.LENGTH_SHORT).show()
                                }
                            } else if (current != null) {
                                val updated = current.withoutKeyframe(selectedId, channel, frame)
                                animationBridge.replaceClipPreservingScene(updated, frame)
                                recordAnimationEdit(updated)
                                post {
                                    animationPanel.setFrameRange(updated.startFrame, updated.endFrame)
                                    animationPanel.setKeyframeFrames(updated.tracks.flatMap { track -> track.keyframes }.map { it.frame }.toSet())
                                    animationPanel.setPlayheadFrame(frame)
                                    glView.requestRender()
                                    Toast.makeText(context, "Keyframe deleted", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            }
            onAddKeyframe = { frame, channel, interpolation ->
                val selectedId = scene.selectedObject()?.takeIf {
                    it.type != SceneObjectType.CAMERA &&
                        it.type != SceneObjectType.GROUP &&
                        !it.locked
                }?.id
                if (selectedId == null) {
                    Toast.makeText(context, "Select an unlocked 3D object first", Toast.LENGTH_SHORT).show()
                } else {
                    val targetStateId = animationStateLibrary.activeStateId
                    glView.queueEvent {
                        val selected = scene.getObject(selectedId)
                        val transform = selected?.takeIf {
                            it.type != SceneObjectType.CAMERA &&
                                it.type != SceneObjectType.GROUP &&
                                !it.locked
                        }?.transform
                        if (transform == null) {
                            post { Toast.makeText(context, "Selected object is no longer editable", Toast.LENGTH_SHORT).show() }
                        } else {
                            val value = when (channel) {
                                AnimationChannel.POSITION -> transform.position
                                AnimationChannel.ROTATION -> transform.rotation
                                AnimationChannel.SCALE -> transform.scale
                            }
                            val newKeyframe = AnimationKeyframe(frame, value, interpolation)
                            if (targetStateId != null) {
                                val currentState = animationStateLibrary.states.firstOrNull { it.id == targetStateId }
                                if (currentState == null) {
                                    post { Toast.makeText(context, "Active Animation State no longer exists", Toast.LENGTH_SHORT).show() }
                                } else {
                                    try {
                                        val updatedState = currentState.withKeyframe(selectedId, channel, newKeyframe)
                                        recordAnimationStateEdit(animationStateLibrary.update(targetStateId) { updatedState })
                                        post {
                                            animationPanel.setAnimationStates(animationStateLibrary.states, animationStateLibrary.activeStateId)
                                            animationPanel.setPlayheadFrame(frame)
                                            glView.requestRender()
                                            Toast.makeText(context, channel.name + " State keyframe added at frame " + frame, Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (error: IllegalArgumentException) {
                                        post { Toast.makeText(context, error.message ?: "State keyframe could not be added", Toast.LENGTH_SHORT).show() }
                                    }
                                }
                            } else {
                                val activeClip = animationController.clip
                                    ?: AnimationClip(name = "Untitled", startFrame = 1, endFrame = 24)
                                val updatedClip = activeClip.withKeyframe(selectedId, channel, newKeyframe)
                                animationBridge.replaceClipPreservingScene(updatedClip, frame)
                                recordAnimationEdit(updatedClip)
                                post {
                                    animationPanel.setFrameRange(updatedClip.startFrame, updatedClip.endFrame)
                                    animationPanel.setKeyframeFrames(updatedClip.tracks.flatMap { track -> track.keyframes }.map { it.frame }.toSet())
                                    animationPanel.setPlayheadFrame(frame)
                                    Toast.makeText(context, channel.name + " keyframe added at frame " + frame, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            }
        }
        addView(animationPanel, animationPanelParams())
        refreshAnimationClipPanel(animationClipLibrary.activeClip!!)
        animationPanel.setUndoRedoEnabled(animationUndoHistory.canUndo, animationUndoHistory.canRedo)
        refreshSelectionState()
    }

    fun onResume() {
        renderer.resetAnimationClock()
        glView.onResume()
    }

    fun onPause() {
        renderer.resetAnimationClock()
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
                    animationPanel.visibility = View.GONE
                    animationPanelExpanded = false
                    if (::animationButton.isInitialized) animationButton.isSelected = false
                    refreshCameraListPanel()
                }
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        animationButton = GlossyIconView(context, GlossyIcon.ANIMATION, "Animation Panel").apply {
            setOnClickListener {
                animationPanelExpanded = !animationPanelExpanded
                animationPanel.visibility = if (animationPanelExpanded) View.VISIBLE else View.GONE
                isSelected = animationPanelExpanded
                if (animationPanelExpanded) {
                    cameraListPanel.visibility = View.GONE
                    cameraListExpanded = false
                    cameraSettingsScroll.visibility = View.GONE
                    cameraSettingsExpanded = false
                    projectMenu.visibility = View.GONE
                    shapeLibrary.visibility = View.GONE
                    sceneTree.visibility = View.GONE
                    transformInspector.visibility = View.GONE
                    animationPanel.bringToFront()
                }
            }
        }
        addView(animationButton, LinearLayout.LayoutParams(dp(44), dp(44)))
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
            val added = scene.addCamera()
            if (added != null) {
                // The new Camera is a real Scene object and becomes selected for placement.
                scene.selectObject(added.id)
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
                        if (scene.toggleVisibility(item.id)) {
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
                                if (scene.removeObject(item.id) != null) {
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
    private fun animationPanelParams(): LayoutParams {
        val screenWidthDp =
            (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
        val panelWidthDp = minOf(620, (screenWidthDp - 24).coerceAtLeast(220))
        return LayoutParams(dp(panelWidthDp), dp(86)).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            setMargins(dp(12), 0, dp(12), dp(12))
        }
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

    private fun refreshAnimationClipPanel(clip: AnimationClip) {
        if (!::animationPanel.isInitialized) return
        val library = animationClipLibrary
        animationPanel.setClipOptions(library.clips.map { it.id to it.name }, library.activeClipId)
        animationPanel.setAnimationStates(animationStateLibrary.states, animationStateLibrary.activeStateId)
        animationPanel.setFrameRange(clip.startFrame, clip.endFrame)
        animationPanel.setKeyframeFrames(clip.tracks.flatMap { track -> track.keyframes }.map { it.frame }.toSet())
        animationPanel.setPlayheadFrame(clip.startFrame)
    }

    /**
     * Records only transform channels that actually changed. Gesture edits and inspector edits
     * share this path so Auto Key behaves consistently across both input methods.
     */
    private fun recordAutoKeyChanges(objectId: String, before: Transform3D, after: Transform3D) {
        if (!autoKeyEnabled || before == after) return
        val target = scene.getObject(objectId) ?: return
        if (target.type == SceneObjectType.CAMERA || target.type == SceneObjectType.GROUP || target.locked) return
        val changed = mutableListOf<Pair<AnimationChannel, Vector3>>()
        if (before.position != after.position) changed += AnimationChannel.POSITION to after.position
        if (before.rotation != after.rotation) changed += AnimationChannel.ROTATION to after.rotation
        if (before.scale != after.scale) changed += AnimationChannel.SCALE to after.scale
        if (changed.isEmpty()) return

        glView.queueEvent {
            if (!autoKeyEnabled || animationController.isPlaying || animationStatePlayback.isPlaying) return@queueEvent
            val interpolation = if (::animationPanel.isInitialized) animationPanel.currentInterpolation() else AnimationInterpolation.LINEAR
            val activeStateId = animationStateLibrary.activeStateId
            val activeState = activeStateId?.let { id -> animationStateLibrary.states.firstOrNull { it.id == id } }
            if (activeState != null) {
                val frame = animationStatePlayback.currentFrame.coerceIn(activeState.startFrame, activeState.endFrame)
                var updatedState: AnimationState = activeState
                for ((channel, value) in changed) {
                    updatedState = updatedState.withKeyframe(
                        objectId,
                        channel,
                        AnimationKeyframe(frame, value, interpolation)
                    )
                }
                val stateToSave = updatedState
                val stateIdToSave = activeState.id
                val updatedLibrary = animationStateLibrary.update(stateIdToSave) { stateToSave }
                recordAnimationStateEdit(updatedLibrary)
                animationStateBridge.apply(updatedLibrary, stateIdToSave, frame.toDouble())
                post {
                    animationPanel.setAnimationStates(animationStateLibrary.states, animationStateLibrary.activeStateId)
                    animationPanel.setPlayheadFrame(frame)
                    glView.requestRender()
                    Toast.makeText(context, "STATE AUTO KEY · " + changed.joinToString { it.first.name } + " · F" + frame, Toast.LENGTH_SHORT).show()
                }
                return@queueEvent
            }

            var updated = animationController.clip ?: return@queueEvent
            val frame = animationController.currentFrame
            changed.forEach { (channel, value) ->
                updated = updated.withKeyframe(objectId, channel, AnimationKeyframe(frame, value, interpolation))
            }
            animationBridge.replaceClipPreservingScene(updated, frame)
            recordAnimationEdit(updated)
            post {
                animationPanel.setFrameRange(updated.startFrame, updated.endFrame)
                animationPanel.setKeyframeFrames(updated.tracks.flatMap { track -> track.keyframes }.map { it.frame }.toSet())
                animationPanel.setPlayheadFrame(frame)
                glView.requestRender()
                Toast.makeText(context, "AUTO KEY · " + changed.joinToString { it.first.name } + " · F" + frame, Toast.LENGTH_SHORT).show()
            }
        }
    }
    private fun showCreateAnimationClipDialog() {
        val nameInput = EditText(context).apply {
            hint = "Clip name"
            setText("Animation " + (animationClipLibrary.clips.size + 1))
            setSingleLine(true)
        }
        AlertDialog.Builder(context)
            .setTitle("Create Animation Clip")
            .setView(nameInput)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("CREATE") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(context, "Clip name cannot be empty", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                glView.queueEvent {
                    animationController.clip?.let { syncActiveAnimationClip(it) }
                    val previous = animationClipLibrary.activeClip
                    val clip = AnimationClip(
                        name = name,
                        framesPerSecond = previous?.framesPerSecond ?: 24,
                        startFrame = previous?.startFrame ?: 1,
                        endFrame = previous?.endFrame ?: 24
                    )
                    animationClipLibrary = animationClipLibrary.add(clip, select = true)
                    animationUndoHistory.reset(clip)
                    animationBridge.setClip(clip)
                    post {
                        refreshAnimationClipPanel(clip)
                        Toast.makeText(context, "Clip created", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun showRenameAnimationClipDialog() {
        val active = animationClipLibrary.activeClip ?: return
        // Bind the dialog to the clip shown when it opened. The user may switch
        // clips before confirming, and that must not redirect the rename.
        val targetClipId = active.id
        val nameInput = EditText(context).apply {
            hint = "Clip name"
            setText(active.name)
            setSingleLine(true)
        }
        AlertDialog.Builder(context)
            .setTitle("Rename Animation Clip")
            .setView(nameInput)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(context, "Clip name cannot be empty", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                glView.queueEvent {
                    animationController.clip?.let { syncActiveAnimationClip(it) }
                    if (animationClipLibrary.clips.any { it.id == targetClipId }) {
                        animationClipLibrary = animationClipLibrary.rename(targetClipId, name)
                        val renamed = animationClipLibrary.clips.first { it.id == targetClipId }
                        if (animationController.clip?.id == targetClipId) {
                            animationUndoHistory.record(renamed)
                            animationBridge.replaceClipPreservingPlayback(renamed)
                            post { animationPanel.setUndoRedoEnabled(animationUndoHistory.canUndo, animationUndoHistory.canRedo) }
                        }
                        post {
                            animationLibraryRefreshAfterClipAction(renamed)
                            Toast.makeText(context, "Clip renamed", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun showDeleteAnimationClipDialog() {
        val active = animationClipLibrary.activeClip ?: return
        // Keep the confirmation bound to the clip whose name is displayed.
        val targetClipId = active.id
        AlertDialog.Builder(context)
            .setTitle("Delete Animation Clip")
            .setMessage("Delete \"" + active.name + "\"? This removes its keyframes from this project.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("DELETE") { _, _ ->
                glView.queueEvent {
                    animationController.clip?.let { syncActiveAnimationClip(it) }
                    if (animationClipLibrary.clips.any { it.id == targetClipId }) {
                        val deletingActiveClip = animationClipLibrary.activeClipId == targetClipId
                        var updated = animationClipLibrary.delete(targetClipId)
                        if (updated.clips.isEmpty()) {
                            val replacement = AnimationClip(name = "Untitled", startFrame = 1, endFrame = 24)
                            updated = updated.add(replacement, select = true)
                        }
                        animationClipLibrary = updated
                        val next = updated.activeClip!!
                        if (deletingActiveClip) animationUndoHistory.reset(next)
                        // Deleting an inactive clip must not restart or replace playback.
                        if (deletingActiveClip) animationBridge.setClip(next)
                        post {
                            refreshAnimationClipPanel(next)
                            Toast.makeText(context, "Clip deleted", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun animationLibraryRefreshAfterClipAction(fallback: AnimationClip) {
        refreshAnimationClipPanel(animationClipLibrary.activeClip ?: fallback)
    }

    /** Record one committed State edit and refresh State history controls. */
    private fun recordAnimationStateEdit(library: AnimationStateLibrary) {
        animationStateUndoHistory.record(library)
        animationStateLibrary = library
        post {
            animationPanel.setUndoRedoEnabled(animationStateUndoHistory.canUndo, animationStateUndoHistory.canRedo)
        }
    }

    /** Record one committed user edit, then synchronize persistence and toolbar state. */
    private fun recordAnimationEdit(clip: AnimationClip) {
        animationUndoHistory.record(clip)
        syncActiveAnimationClip(clip)
        post {
            animationPanel.setUndoRedoEnabled(animationUndoHistory.canUndo, animationUndoHistory.canRedo)
        }
    }

    /** Keep persisted clips synchronized with keyframe edits on the GL thread. */
    private fun syncActiveAnimationClip(clip: AnimationClip) {
        val current = animationClipLibrary
        animationClipLibrary = if (current.clips.any { it.id == clip.id }) current.update(clip.id) { clip }
        else current.add(clip, select = true)
    }

    /** Serialize a stable scene snapshot and write it to the selected SAF URI. */
    fun saveProjectTo(uri: Uri, resolver: ContentResolver) {
        val identity = scene.projectIdentity()
        syncActiveCameraPerspectiveToScene()
        val snapshot = scene.allObjects()
        val animationLibrary = animationClipLibrary
        val payload = runCatching {
            SceneProjectCodec.encode(
                identity, snapshot, scene.activeCameraId(),
                animationClips = animationLibrary.clips,
                activeAnimationClipId = animationLibrary.activeClipId,
                animationStates = animationStateLibrary.states
            )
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
                val restored = document != null &&
                    scene.replaceScene(document.identity, document.objects, document.activeCameraId)
                if (restored) {
                    scene.ensureDefaultCamera()
                    scene.activateCamera(
                        document!!.activeCameraId ?: com.crafts3d.ph.scene.CameraPerspectiveState.DEFAULT_CAMERA_ID
                    )
                    // Replace animation data without restoring transforms from the previous scene.
                    val loadedClips = document.animationClips.ifEmpty {
                        listOf(AnimationClip(name = "Untitled", startFrame = 1, endFrame = 24))
                    }
                    val loadedActiveId = document.activeAnimationClipId?.takeIf { id -> loadedClips.any { it.id == id } } ?: loadedClips.first().id
                    animationClipLibrary = AnimationClipLibrary(loadedClips, loadedActiveId)
                    animationStateLibrary = AnimationStateLibrary(document.animationStates)
                    animationStateUndoHistory.reset(animationStateLibrary)
                    animationStatePlayback.select(animationStateLibrary.activeState)
                    stateEditingMode = animationStateLibrary.activeStateId != null
                    animationStateBridge.restore()
                    animationUndoHistory.reset(animationClipLibrary.activeClip)
                    val loadedClip = animationClipLibrary.activeClip!!
                    animationBridge.replaceClipPreservingScene(loadedClip, loadedClip.startFrame)
                    if (::animationPanel.isInitialized) refreshAnimationClipPanel(loadedClip)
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
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(context).apply {
            text = "Save & Load Project"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        header.addView(projectActionButton("⌄", "Collapse project menu") {
            panel.visibility = View.GONE
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        panel.addView(header)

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
        saveRow.addView(projectNameInput, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            marginEnd = dp(6)
        })
        saveRow.addView(projectActionButton("↓", "Save project") {
            requestSaveProject(projectNameInput.text?.toString().orEmpty())
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        panel.addView(saveRow)

        panel.addView(projectActionButton("LOAD PROJECT", "Load project") {
            requestLoadProject()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(44)).apply {
            topMargin = dp(6)
        })
        return panel
    }

    private fun projectMenuIcon(): View =
        GlossyIconView(context, GlossyIcon.MENU, "Project Menu").apply {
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

    private fun setAxisMode(global: Boolean) {
        globalAxis = global
        renderer.setGlobalAxis(global)
        cameraInput.setGlobalAxis(global)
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
        addIcon(GlossyIcon.LOOP_CUT, "Insert centered Loop Cut through connected quad faces") {
            if (faceSelectedSection && meshSelectionState.mode() == MeshSelectionMode.FACE &&
                meshSelectionState.snapshot() != null
            ) performLoopCut()
            else Toast.makeText(context, "Enter Face Mode and select a quad face first", Toast.LENGTH_SHORT).show()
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
                else Toast.makeText(context, "Enter Face Mode to use component selection", Toast.LENGTH_SHORT).show()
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
    }

    /** Subdivide the complete selected object without requiring component selection. */
    private fun performObjectSubdivide() {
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
    }

    /** Insert a centered loop cut through the connected quad strip of the selected face. */
    private fun performLoopCut() {
        val selection = meshSelectionState.snapshot()
        if (meshSelectionState.mode() != MeshSelectionMode.FACE ||
            selection == null || selection.mode != MeshSelectionMode.FACE || selection.positions.size != 12
        ) {
            Toast.makeText(context, "Select one quad face in Face Mode first", Toast.LENGTH_SHORT).show()
            return
        }
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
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
        val result = TopologyAwareLoopCut.cut(source, topology, selection.positions)
        if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
            Toast.makeText(context, "Loop Cut rejected — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        meshSelectionState.unlockFacePair()
        Toast.makeText(
            context,
            "Loop Cut inserted through ${result.splitFaceCount} connected quad faces",
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Extrude a selected quad only when render geometry and explicit topology agree. */
    private fun performFaceExtrude() {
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
    }

    /**
     * Commit the single-face tunnel from the exact frozen first-stage mesh.
     * The moving cap is only the crossing control; the tunnel is connected
     * from the frozen outer cap loop to the opposing cube face, preserving
     * every aligned first-stage Side Wall.
     */
    private fun performSingleFaceThroughCut() {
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
    }

    /** Remove both locked caps and connect their boundary loops with real tunnel walls. */
    private fun performThroughCut() {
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
    }

    private fun refreshMeshSelectionToolbar() {
        meshModeButtons.forEach { (mode, button) ->
            button.isSelected = mode == meshSelectionState.mode()
            button.invalidate()
        }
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

    private fun projectMenuParams() = responsivePanelParams(12, 252, 64)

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