package com.crafts3d.ph.editor

import android.content.ContentResolver
import android.content.Context
import android.app.AlertDialog
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.RadioGroup
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.crafts3d.ph.engine.Camera3D
import com.crafts3d.ph.engine.FaceExtrudeGeometry
import com.crafts3d.ph.engine.PrimitiveMeshFactory
import com.crafts3d.ph.engine.MeshTopologyFactory
import com.crafts3d.ph.engine.TopologyAwareFaceExtrude
import com.crafts3d.ph.engine.TopologyAwareFaceDrivenThroughCut
import com.crafts3d.ph.engine.TopologyAwareTwoSidedExtrude
import com.crafts3d.ph.engine.TopologyAwareTwoSidedOutwardExtrude
import com.crafts3d.ph.engine.TopologyAwareThroughCut
import com.crafts3d.ph.engine.TopologyAwarePairedFaceRetraction
import com.crafts3d.ph.engine.TopologyAwareSingleFaceDelete
import com.crafts3d.ph.engine.TopologyAwareSubdivide
import com.crafts3d.ph.engine.TopologyAwareLoopCut
import com.crafts3d.ph.engine.TopologyAwareSmooth
import com.crafts3d.ph.engine.MeshComponentSelectionState
import com.crafts3d.ph.engine.MeshBevelOperation
import com.crafts3d.ph.engine.MeshEdgeSelectionMapper
import com.crafts3d.ph.engine.MeshSelectionMode
import com.crafts3d.ph.engine.Renderer3D
import com.crafts3d.ph.engine.TransformMode
import com.crafts3d.ph.input.CameraInputController
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import com.crafts3d.ph.scene.SceneObjectType
import com.crafts3d.ph.scene.SceneProjectCodec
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
    private val renderer = Renderer3D(camera, scene, meshSelectionState)
    private val glView = GLSurfaceView(context)
    private val cameraInput = CameraInputController(camera, scene, meshSelectionState,
        onFaceDrivenExtrudeDrag = { inwardDeltaPixels ->
            post { updateFaceDrivenExtrudePreview(inwardDeltaPixels) }
        }
    ) { inwardDeltaPixels ->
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
    private data class FaceDrivenExtrudePreview(
        val objectId: String,
        val sourcePositions: List<Float>,
        val sourceTopology: com.crafts3d.ph.scene.MeshTopology,
        val sourceFace: FloatArray,
        val extrudedTopology: com.crafts3d.ph.scene.MeshTopology,
        val originalCap: FloatArray,
        val direction: FloatArray,
        val smoothSurface: Boolean,
        val depth: Float = 0f,
        val previewTopology: com.crafts3d.ph.scene.MeshTopology = extrudedTopology,
        val previewCap: FloatArray = originalCap.copyOf()
    )
    private var faceDrivenExtrudePreview: FaceDrivenExtrudePreview? = null
    /** Object whose complete face set is armed for the Subdivide Tools action. */
    private var subdivideSelectAllObjectId: String? = null
    private lateinit var editingModePanel: HorizontalScrollView
    private lateinit var editingToolsRow: LinearLayout
    private lateinit var editingModeToggle: GlossyIconView
    private lateinit var viewportHint: View
    private val meshModeButtons = mutableMapOf<MeshSelectionMode, GlossyIconView>()

    init {
        setBackgroundColor(Color.rgb(9, 13, 22))
        scene.addObject(SceneObject(name = "Cube", type = SceneObjectType.SHAPE, materialColor = 0xFFD9DEE7.toInt()))
        glView.apply {
            setEGLContextClientVersion(3)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
        glView.setOnTouchListener { view, event ->
            cameraInput.setViewportSize(view.width, view.height)
            val handled = cameraInput.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                refreshSelectionState()
                if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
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
            // Edit Mode is a separate clickable toggle, immediately left of Gizmo Control Axis.
            addView(editingModeToggle, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginEnd = dp(4)
            })
            addView(buildTransformToolbar())
        }
        addView(topToolbar, topRightParams())
        projectMenu = buildProjectMenuPanel().apply { visibility = View.GONE }
        addView(projectMenu, projectMenuParams())
        shapeLibrary.visibility = View.GONE
        addView(shapeLibrary, shapeLibraryParams())
        transformInspector = TransformInspector(context, scene) {
            // Keep the camera fixed and avoid rebuilding Scene Tree rows for every typed digit.
            transformInspector.refresh()
        }.apply { visibility = View.GONE }
        addView(transformInspector, transformInspectorParams())
        sceneTree = SceneTree(context, scene) {
            // Keep SCList selection synchronized with the viewport and focus only on explicit list selection.
            syncCameraFocusToSelection()
            refreshSelectionState()
        }.apply { visibility = View.GONE }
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
        selectionLabel = buildSelectionLabel()
        meshSelectionState.setFacePairChangeListener {
            post {
                // Any reset/new first-face selection starts a fresh paired Extrude cycle.
                if (meshSelectionState.facePairSnapshot().stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED) {
                    // Restore the clean second-outward mesh before discarding its baseline.
                    if (inwardPreview != null) cancelInwardPreview()
                    pairedOutwardExtrudeObjectId = null
                    pairedSecondOutwardExtrudeObjectId = null
                    cameraInput.setPairedScaleInwardEnabled(false)
                    pairedSourceBaseline = null
                    pairedTunnelReady = null
                    inwardTravelDepth = 0f
                }
                if (::selectionLabel.isInitialized) refreshSelectionState()
                if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
            }
        }
        addView(selectionLabel, bottomLeftParams())
        viewportHint = buildHint()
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

        refreshSelectionState()
    }

    fun onResume() = glView.onResume()
    fun onPause() = glView.onPause()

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

    /** Serialize a stable scene snapshot and write it to the selected SAF URI. */
    fun saveProjectTo(uri: Uri, resolver: ContentResolver) {
        val identity = scene.projectIdentity()
        val snapshot = scene.allObjects()
        val payload = runCatching { SceneProjectCodec.encode(identity, snapshot) }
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
                    scene.replaceScene(document.identity, document.objects)
                if (restored) {
                    projectNameInput.setText(document!!.identity.name)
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
            setPadding(dp(5), dp(5), dp(5), dp(5))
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

    private fun syncCameraFocusToSelection() {
        val selected = scene.selectedObject() ?: return
        val center = scene.worldTransform(selected.id)?.position ?: selected.transform.position
        camera.setOrbitTarget(center.x, center.y, center.z)
    }

    private fun refreshSelectionState() {
        val selected = scene.selectedObject()
        selectionLabel.visibility = if (selected == null) View.GONE else View.VISIBLE
        val pair = meshSelectionState.facePairSnapshot()
        val pairStatus = if (faceSelectedSection && pair.objectId == selected?.id) {
            when (pair.stage) {
                com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_SELECTED -> " • Face 1 selected — tap again to arm"
                com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_ARMED -> " • ${pair.message ?: "Armed — tap opposite face"}"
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
            val collapsingEditorTools = editingModeExpanded
            // Do not hide the only visible cancel control while a cap drag is pending.
            if (collapsingEditorTools && faceDrivenExtrudePreview != null) {
                cancelFaceDrivenExtrudePreview()
            }
            editingModeExpanded = !editingModeExpanded
            cameraInput.setComponentSelectionEnabled(editingModeExpanded && faceSelectedSection)
            renderer.setEditingMode(editingModeExpanded)
            glView.requestRender()
            editingModePanel.visibility = if (editingModeExpanded) View.VISIBLE else View.GONE
            viewportHint.visibility = if (editingModeExpanded) View.GONE else View.VISIBLE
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
            // Leaving Face Mode must never strand a pending face-extrude drag.
            // Restore the source mesh and release the one-finger drag capture first.
            if (faceDrivenExtrudePreview != null) cancelFaceDrivenExtrudePreview()
            faceSelectedSection = false
            cameraInput.setComponentSelectionEnabled(false)
            meshSelectionState.clear()
            meshSelectionState.unlockFacePair()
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
            // Keep cancellation available even if the selected cap loses selection.
            if (faceDrivenExtrudePreview != null) {
                cancelFaceDrivenExtrudePreview()
            } else if (faceSelectedSection && meshSelectionState.mode() == MeshSelectionMode.FACE &&
                meshSelectionState.snapshot() != null
            ) performFaceExtrude()
            else Toast.makeText(context, "Enter Face Mode and select a face to Extrude", Toast.LENGTH_SHORT).show()
        }
        addIcon(GlossyIcon.BEVEL, "Bevel edges") { showBevelPanel() }
        addDivider()
        addIcon(GlossyIcon.FACE_CUT, "Face Delete — remove selected face or create a clear through-hole") {
            if (!faceSelectedSection || meshSelectionState.mode() != MeshSelectionMode.FACE ||
                meshSelectionState.snapshot() == null
            ) {
                Toast.makeText(context, "Enter Face Mode and select a face first", Toast.LENGTH_SHORT).show()
            } else if (faceDrivenExtrudePreview != null) {
                performFaceDrivenThroughCut()
            } else if (pairedTunnelReady != null) {
                performThroughCut()
            } else {
                performSingleFaceDelete()
            }
        }
    }


    /** Live detached Bevel preview; the scene mesh changes only after Apply. */
    private fun showBevelPanel() {
        val item = scene.selectedObject()
        if (item == null || item.locked || item.type == SceneObjectType.GROUP || inwardPreview != null) {
            Toast.makeText(context, "Select an editable shape and finish pending previews first", Toast.LENGTH_SHORT).show()
            return
        }
        val source = item.meshTopology ?: if (item.meshPositions == null) MeshTopologyFactory.create(item.primitive) else null
        if (source == null || !source.isValid()) {
            Toast.makeText(context, "Bevel requires supported mesh topology", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = if (meshSelectionState.mode() == MeshSelectionMode.EDGE)
            MeshEdgeSelectionMapper.resolve(source, meshSelectionState.snapshot()) else null
        // Do not advertise Selected Edges unless the current selection can
        // produce a complete, closed preview. Partial endpoint transitions are
        // intentionally rejected by the geometry kernel until their patches
        // are implemented; this tiny probe prevents a dead-end Apply action.
        val selectedSupported = selected?.takeIf { it.isNotEmpty() }?.let {
            MeshBevelOperation.previewSelected(source, it, 0.0001f, 1) != null
        } == true
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        body.addView(TextView(context).apply {
            text = "Mode"; setTextColor(Color.WHITE); textSize = 13f
        })
        val modes = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
        val selectedRadio = android.widget.RadioButton(context).apply {
            text = "Selected Edges"; id = View.generateViewId()
            isEnabled = selectedSupported
        }
        val allRadio = android.widget.RadioButton(context).apply {
            text = "All Edges"; id = View.generateViewId()
        }
        modes.addView(selectedRadio); modes.addView(allRadio)
        modes.check(if (selectedRadio.isEnabled) selectedRadio.id else allRadio.id)
        body.addView(modes)
        if (selected != null && selected.isNotEmpty() && !selectedSupported) {
            body.addView(TextView(context).apply {
                text = "Selected-edge bevel is unavailable for this selection yet. Use All Edges; partial edge transitions are still being implemented."
                setTextColor(Color.rgb(255, 190, 110))
                textSize = 11f
                setPadding(0, dp(2), 0, dp(8))
            })
        }
        fun addValueRow(labelText: String): EditText {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(context).apply {
                text = labelText; setTextColor(Color.LTGRAY); textSize = 12f
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
            val edit = EditText(context).apply {
                setSingleLine(true); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText("0"); setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = roundedBackground(Color.argb(180, 9, 13, 22), 8)
            }
            row.addView(edit, LinearLayout.LayoutParams(dp(76), dp(38)))
            body.addView(row)
            return edit
        }
        val radiusEdit = addValueRow("Radius")
        val radiusBar = SeekBar(context).apply { max = 100; progress = 0 }
        body.addView(radiusBar)
        val segmentsEdit = addValueRow("Segments")
        val segmentsBar = SeekBar(context).apply { max = 12; progress = 0 }
        body.addView(segmentsBar)
        var radius = 0f
        var segments = 0
        var allEdges = !selectedRadio.isEnabled
        var syncing = false
        var preview: MeshBevelOperation.Preview? = null
        fun updatePreview() {
            preview = if (radius > 0f && segments in 1..12) {
                if (allEdges) MeshBevelOperation.previewAll(source, radius, segments)
                else selected?.let { MeshBevelOperation.previewSelected(source, it, radius, segments) }
            } else null
            val current = preview
            if (current == null) renderer.clearBevelPreview(item.id)
            else renderer.setBevelPreview(item.id, current.replacement)
            glView.requestRender()
        }
        radiusBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                radius = value / 100f
                syncing = true
                radiusEdit.setText(if (value == 0) "0" else String.format(java.util.Locale.US, "%.2f", radius))
                radiusEdit.setSelection(radiusEdit.text.length)
                syncing = false
                updatePreview()
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        segmentsBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                segments = value
                syncing = true
                segmentsEdit.setText(value.toString())
                segmentsEdit.setSelection(segmentsEdit.text.length)
                syncing = false
                updatePreview()
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        radiusEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (syncing) return
                radius = s?.toString()?.toFloatOrNull()?.takeIf { it.isFinite() && it >= 0f } ?: 0f
                syncing = true
                radiusBar.progress = (radius * 100f).toInt().coerceIn(0, 100)
                syncing = false
                updatePreview()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        segmentsEdit.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (syncing) return
                segments = s?.toString()?.toIntOrNull()?.coerceIn(0, 12) ?: 0
                syncing = true
                segmentsBar.progress = segments
                syncing = false
                updatePreview()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        modes.setOnCheckedChangeListener { _, checked ->
            allEdges = checked == allRadio.id
            updatePreview()
        }
        val dialog = AlertDialog.Builder(context).setTitle("Bevel Tool").setView(body)
            .setNegativeButton("Cancel", null).setPositiveButton("Apply", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                // Normalize out-of-range typed values at Apply so the numeric
                // fields and sliders show the same values used for the mesh.
                val typedSegments = segmentsEdit.text.toString().toIntOrNull()
                val normalizedRadius = (kotlin.math.round(radius.coerceIn(0f, 1f) * 100f) / 100f)
                val normalizedSegments = segments.coerceIn(0, 12)
                val valuesWereClamped = normalizedRadius != radius || typedSegments != normalizedSegments
                radius = normalizedRadius
                segments = normalizedSegments
                syncing = true
                radiusEdit.setText(if (radius == 0f) "0" else String.format(java.util.Locale.US, "%.2f", radius))
                radiusEdit.setSelection(radiusEdit.text.length)
                radiusBar.progress = (radius * 100f).toInt().coerceIn(0, 100)
                segmentsEdit.setText(segments.toString())
                segmentsEdit.setSelection(segmentsEdit.text.length)
                segmentsBar.progress = segments
                syncing = false
                if (valuesWereClamped) updatePreview()

                val candidate = preview
                if (radius <= 0f || segments !in 1..12 || candidate == null) {
                    Toast.makeText(context, "Radius must be above 0; Segments must be 1–12", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val live = scene.getObject(item.id)
                val liveTopology = live?.meshTopology ?: if (live?.meshPositions == null)
                    MeshTopologyFactory.create(item.primitive) else null
                val replacement = liveTopology?.let { MeshBevelOperation.apply(it, candidate) }
                val positions = replacement?.let { mesh ->
                    buildList {
                        mesh.faces.forEach { face ->
                            for (index in 1 until face.vertices.size - 1) {
                                listOf(face.vertices[0], face.vertices[index], face.vertices[index + 1])
                                    .forEach { vertexIndex ->
                                        val vertex = mesh.vertices[vertexIndex]
                                        add(vertex.x)
                                        add(vertex.y)
                                        add(vertex.z)
                                    }
                            }
                        }
                    }
                }
                if (live == null || replacement == null || positions == null ||
                    !scene.updateMeshGeometry(item.id, positions, replacement, live.smoothSurface)
                ) {
                    Toast.makeText(context, "Bevel failed — original mesh was kept", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                renderer.clearBevelPreview(item.id)
                meshSelectionState.clear()
                glView.requestRender()
                dialog.dismiss()
                Toast.makeText(context, "Bevel applied", Toast.LENGTH_SHORT).show()
            }
        }
        dialog.setOnDismissListener { renderer.clearBevelPreview(item.id); glView.requestRender() }
        dialog.show()
        updatePreview()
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
        if (faceDrivenExtrudePreview != null) {
            cancelFaceDrivenExtrudePreview()
            return
        }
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
        val sourceCenter = faceCenterForCut(selection.positions)
        val capCenter = faceCenterForCut(result.extrudedFace)
        val direction = floatArrayOf(
            capCenter[0] - sourceCenter[0], capCenter[1] - sourceCenter[1], capCenter[2] - sourceCenter[2]
        )
        val magnitude = kotlin.math.sqrt(direction.sumOf { (it * it).toDouble() }).toFloat()
        if (!magnitude.isFinite() || magnitude <= 0.0001f) {
            scene.updateMeshGeometry(item.id, source.toList(), topology, smoothSurface = item.smoothSurface)
            Toast.makeText(context, "Extrude direction is ambiguous — mesh restored", Toast.LENGTH_SHORT).show()
            return
        }
        for (i in direction.indices) direction[i] /= magnitude
        faceDrivenExtrudePreview = FaceDrivenExtrudePreview(
            objectId = item.id,
            sourcePositions = source.toList(),
            sourceTopology = topology,
            sourceFace = selection.positions.copyOf(),
            extrudedTopology = result.topology,
            originalCap = result.extrudedFace.copyOf(),
            direction = direction,
            smoothSurface = item.smoothSurface
        )
        cameraInput.setFaceDrivenExtrudeDragEnabled(true)
        meshSelectionState.select(item.id, result.extrudedFace)
        Toast.makeText(context, "Face extruded — drag upward to push the cap inward; Face Delete commits the hole", Toast.LENGTH_LONG).show()
    }

    /** Rebuild each drag frame from the immutable extrusion topology to avoid accumulated drift. */
    private fun updateFaceDrivenExtrudePreview(deltaPixels: Float): Boolean {
        val pending = faceDrivenExtrudePreview ?: return false
        val item = scene.getObject(pending.objectId) ?: return false
        val viewportHeight = glView.height.coerceAtLeast(1).toFloat()
        val cameraDistance = camera.snapshot().distance.coerceAtLeast(0.1f)
        val requestedDepth = (pending.depth + deltaPixels * cameraDistance * 2f / viewportHeight).coerceAtLeast(0f)
        if (!requestedDepth.isFinite()) return false
        val movedCap = pending.originalCap.copyOf()
        for (i in 0..3) for (axis in 0..2) {
            val index = i * 3 + axis
            movedCap[index] -= pending.direction[axis] * requestedDepth
        }
        val moved = TopologyAwareFaceExtrude.moveExtrudedCap(
            pending.extrudedTopology, pending.originalCap, movedCap
        ) ?: return false
        if (!scene.updateMeshGeometry(
                pending.objectId, moved.positions.toList(), moved.topology,
                smoothSurface = pending.smoothSurface
            )) return false
        faceDrivenExtrudePreview = pending.copy(
            depth = requestedDepth, previewTopology = moved.topology, previewCap = moved.extrudedFace
        )
        return true
    }

    private fun cancelFaceDrivenExtrudePreview() {
        val pending = faceDrivenExtrudePreview ?: return
        scene.updateMeshGeometry(
            pending.objectId, pending.sourcePositions, pending.sourceTopology,
            smoothSurface = pending.smoothSurface
        )
        faceDrivenExtrudePreview = null
        cameraInput.setFaceDrivenExtrudeDragEnabled(false)
        meshSelectionState.select(pending.objectId, pending.sourceFace)
        refreshEditingModePanel()
        Toast.makeText(context, "Face extrusion cancelled — original mesh restored", Toast.LENGTH_SHORT).show()
    }

    private fun performFaceDrivenThroughCut() {
        val pending = faceDrivenExtrudePreview ?: return
        val item = scene.getObject(pending.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }
        val result = TopologyAwareFaceDrivenThroughCut.commit(
            pending.previewTopology, pending.previewCap
        )
        if (result == null) {
            Toast.makeText(context, "Cap has not passed a supported opposite face, or the cut is ambiguous — continue dragging; mesh unchanged", Toast.LENGTH_LONG).show()
            return
        }
        if (!scene.updateMeshGeometry(
                pending.objectId, result.positions.toList(), result.topology,
                smoothSurface = pending.smoothSurface
            )) {
            Toast.makeText(context, "Through-hole commit failed — preview preserved", Toast.LENGTH_SHORT).show()
            return
        }
        faceDrivenExtrudePreview = null
        cameraInput.setFaceDrivenExtrudeDragEnabled(false)
        meshSelectionState.clear()
        refreshEditingModePanel()
        Toast.makeText(context, "Face Delete completed — exact-profile through-hole created", Toast.LENGTH_SHORT).show()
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
            text = "Orbit: 1 finger  •  Pan / Zoom: 2 fingers  •  Tap Shape Library to add a 3D shape"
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

    private fun toolParams() = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
        bottomMargin = dp(4)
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
