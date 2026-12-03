package com.crafts3d.ph.editor

import android.content.ContentResolver
import android.content.Context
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
import com.crafts3d.ph.engine.TopologyAwareTwoSidedExtrude
import com.crafts3d.ph.engine.TopologyAwareTwoSidedOutwardExtrude
import com.crafts3d.ph.engine.TopologyAwareThroughCut
import com.crafts3d.ph.engine.PairedInwardDepth
import com.crafts3d.ph.engine.TopologyAwareSubdivide
import com.crafts3d.ph.engine.TopologyAwareLoopCut
import com.crafts3d.ph.engine.TopologyAwareSmooth
import com.crafts3d.ph.engine.MeshComponentSelectionState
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
    private val cameraInput = CameraInputController(camera, scene, meshSelectionState) { inwardDeltaPixels ->
        post {
            // Preserve sub-percent movement across touch events instead of rounding
            // every small finger delta independently and losing the remainder.
            val accumulatedPercent = inwardDeltaPixels * 0.5f + inwardScalePercentRemainder
            val wholePercent = accumulatedPercent.toInt()
            inwardScalePercentRemainder = accumulatedPercent - wholePercent
            if (wholePercent != 0) {
                if (inwardPreview == null) beginInwardPreview()
                if (inwardPreview == null) return@post
                inwardScalePercent = (inwardScalePercent + wholePercent).coerceIn(1, 200)
                updateInwardPreview(inwardScalePercent)
                if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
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
    /** Travel percentage: 50% reaches center; 100% reaches the opposite original end. */
    private var inwardScalePercent = 50
    private var inwardScalePercentRemainder = 0f
    /** True after the paired caps have completed their first outward Extrude. */
    private var pairedOutwardExtrudeObjectId: String? = null
    private var pairedSecondOutwardExtrudeObjectId: String? = null
    /** Immutable outward-stage baseline retained until the final tunnel is committed. */
    private var pairedTunnelReady: InwardPreviewState? = null
    private data class InwardPreviewState(
        val objectId: String,
        val originalPositions: List<Float>,
        val originalTopology: com.crafts3d.ph.scene.MeshTopology,
        val originalSmoothSurface: Boolean,
        val originalFirstFace: FloatArray,
        val originalSecondFace: FloatArray,
        val result: TopologyAwareTwoSidedExtrude.Result? = null,
        val travelPercent: Int = 0
    )
    private var inwardPreview: InwardPreviewState? = null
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
            if (event.actionMasked == MotionEvent.ACTION_UP) refreshSelectionState()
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
            addView(editingModeToggle, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(6) })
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
                    pairedOutwardExtrudeObjectId = null
                    pairedSecondOutwardExtrudeObjectId = null
                    cameraInput.setPairedScaleInwardEnabled(false)
                    pairedTunnelReady = null
                    inwardScalePercent = 50
                    inwardScalePercentRemainder = 0f
                }
                if (::selectionLabel.isInitialized) refreshSelectionState()
                if (::editingModePanel.isInitialized && ::editingToolsRow.isInitialized) refreshEditingModePanel()
            }
        }
        addView(selectionLabel, bottomLeftParams())
        viewportHint = buildHint()
        addView(viewportHint, bottomCenterParams())
        editingModePanel = buildEditingModePanel().apply { visibility = View.GONE }
        addView(editingModePanel, editingModePanelParams())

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
        // Deselecting must not reset the camera to the grid origin.
        // Only a real selection change updates the persistent orbit target.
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
        if (::sceneTree.isInitialized) sceneTree.refresh()
        if (::transformInspector.isInitialized) transformInspector.refresh()
    }


    /** One floating Edit Mode icon opens the complete horizontally scrolling tool strip. */
    private fun buildEditingModeToggle() = GlossyIconView(context, GlossyIcon.EDIT, "Editing Mode").apply {
        setOnClickListener {
            editingModeExpanded = !editingModeExpanded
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
            setPadding(dp(5), dp(3), dp(5), dp(3))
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

        fun addIcon(icon: GlossyIcon, description: String, selected: Boolean = false, action: () -> Unit) {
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
            val iconView = GlossyIconView(context, icon, description).apply {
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
                isClickable = true
                isFocusable = true
                addView(iconView, LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(label, LinearLayout.LayoutParams(dp(64), dp(12)))
                setOnClickListener { action(); refreshEditingModePanel() }
            }
            editingToolsRow.addView(item, LinearLayout.LayoutParams(dp(68), dp(60)))
        }
        fun addDivider() {
            val divider = View(context).apply { setBackgroundColor(Color.argb(90, 190, 205, 225)) }
            editingToolsRow.addView(divider, LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                marginStart = dp(2); marginEnd = dp(2)
            })
        }

        addIcon(GlossyIcon.SELECT, "Selected Object", !faceSelectedSection) {
            faceSelectedSection = false
            meshSelectionState.clear()
            meshSelectionState.unlockFacePair()
            pairedOutwardExtrudeObjectId = null
        }
        addIcon(GlossyIcon.FACE_SELECT, "Face Mode", faceSelectedSection) {
            faceSelectedSection = true
            meshSelectionState.setMode(MeshSelectionMode.FACE)
        }
        addDivider()

        if (!faceSelectedSection) {
            val selectedId = scene.selectedObject()?.id
            addIcon(
                GlossyIcon.SELECT,
                "Select All — Subdivide Tools",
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
                if (selectedId != null) performObjectSubdivide()
                else Toast.makeText(context, "Select an editable shape first", Toast.LENGTH_SHORT).show()
            }
            addIcon(GlossyIcon.SMOOTH, "Smooth selected shape") {
                performObjectSmooth()
            }
            addIcon(GlossyIcon.LOOP_CUT, "Loop Cut is available in Face Mode") {
                Toast.makeText(context, "Enter Face Mode and select a quad face first", Toast.LENGTH_SHORT).show()
            }
        } else {
            val modes = listOf(
                MeshSelectionMode.VERTEX to GlossyIcon.VERTEX_SELECT,
                MeshSelectionMode.EDGE to GlossyIcon.EDGE_SELECT,
                MeshSelectionMode.FACE to GlossyIcon.FACE_SELECT
            )
            modes.forEach { (mode, icon) ->
                addIcon(icon, mode.label + " selection", meshSelectionState.mode() == mode) {
                    meshSelectionState.setMode(mode)
                }
            }
            addDivider()
            if (meshSelectionState.mode() == MeshSelectionMode.FACE && meshSelectionState.snapshot() != null) {
                addIcon(GlossyIcon.LOOP_CUT, "Insert centered Loop Cut through connected quad faces") {
                    performLoopCut()
                }
                addDivider()
            }
            val pairStage = meshSelectionState.facePairSnapshot().stage
            addIcon(
                GlossyIcon.SELECT,
                when (pairStage) {
                    com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_SELECTED -> "Face Pair: tap the same face again to arm"
                    com.crafts3d.ph.engine.FacePairStage.FIRST_FACE_ARMED -> "Face Pair: tap the opposite face to lock"
                    com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED -> "Unlock paired faces"
                    else -> "Face Pair: select a first face"
                },
                pairStage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED
            ) {
                if (inwardPreview != null) cancelInwardPreview()
                meshSelectionState.unlockFacePair()
                pairedOutwardExtrudeObjectId = null
                pairedSecondOutwardExtrudeObjectId = null
                cameraInput.setPairedScaleInwardEnabled(false)
                pairedTunnelReady = null
                inwardScalePercent = 50
                inwardScalePercentRemainder = 0f
                Toast.makeText(context, "Face pair unlocked / reset", Toast.LENGTH_SHORT).show()
            }
            if (pairStage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED) {
                // Paired Scale Gizmo owns inward travel; Face Delete appears only
                // after both caps reach the opposite ends and the preview is confirmed.
                addDivider()
                if (inwardPreview != null) {
                    addIcon(GlossyIcon.SELECT, "Confirm inward pull at opposite ends") {
                        confirmInwardPreview()
                    }
                    addIcon(GlossyIcon.CLOSE, "Cancel inward pull") {
                        cancelInwardPreview()
                    }
                }
                // Keep Face Delete visible for every locked pair; readiness is checked on tap.
                addIcon(GlossyIcon.DELETE, "Face Delete — create the clean through-tunnel") {
                    performThroughCut()
                }
                addDivider()
            }
            if (inwardPreview == null && pairedTunnelReady == null &&
                pairedSecondOutwardExtrudeObjectId != pairObjectIdForPanel()
            ) {
                addIcon(GlossyIcon.EXTRUDE, "Dual Face Outward Extrude") {
                    performFaceExtrude()
                }
            }
        }
    }

    private fun pairObjectIdForPanel(): String? = meshSelectionState.facePairSnapshot().objectId

    /** Capture one immutable baseline so every slider frame is rebuilt from the same mesh. */
    private fun beginInwardPreview() {
        if (inwardPreview != null || pairedTunnelReady != null) return
        val pair = meshSelectionState.facePairSnapshot()
        if (pairedSecondOutwardExtrudeObjectId != pair.objectId) return
        if (pair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED ||
            pair.firstFace == null || pair.secondFace == null
        ) return
        val item = scene.getObject(pair.objectId) ?: return
        if (item.locked || item.type == SceneObjectType.GROUP) return
        val topology = item.meshTopology ?: MeshTopologyFactory.create(item.primitive) ?: return
        val source = item.meshPositions?.toList() ?: run {
            val buffer = PrimitiveMeshFactory.create(item.primitive).positions.duplicate()
            FloatArray(buffer.remaining()).also { buffer.get(it) }.toList()
        }
        if (source.size < 18 || source.size % 9 != 0) return
        inwardPreview = InwardPreviewState(
            objectId = item.id,
            originalPositions = source,
            originalTopology = topology,
            originalSmoothSurface = item.smoothSurface,
            originalFirstFace = pair.firstFace.copyOf(),
            originalSecondFace = pair.secondFace.copyOf()
        )
    }

    /** Recompute each preview from the captured baseline, never from the previous preview frame. */
    private fun updateInwardPreview(percent: Int) {
        if (inwardPreview == null) beginInwardPreview()
        val baseline = inwardPreview ?: return
        val depth = PairedInwardDepth.calculate(
            baseline.originalFirstFace,
            baseline.originalSecondFace,
            percent
        ) ?: return
        val result = TopologyAwareTwoSidedExtrude.extrude(
            baseline.originalPositions.toFloatArray(),
            baseline.originalTopology,
            baseline.originalFirstFace,
            baseline.originalSecondFace,
            depth
        ) ?: return
        if (!scene.updateMeshGeometry(
                baseline.objectId,
                result.positions.toList(),
                result.topology,
                smoothSurface = baseline.originalSmoothSurface
            )
        ) return
        inwardPreview = baseline.copy(result = result, travelPercent = percent.coerceIn(1, 200))
    }

    /** Keep the last live preview as the object's committed editable geometry. */
    private fun confirmInwardPreview() {
        val preview = inwardPreview ?: return
        val result = preview.result
        if (result == null) {
            cancelInwardPreview()
            Toast.makeText(context, "No valid inward preview to confirm", Toast.LENGTH_SHORT).show()
            return
        }
        if (preview.travelPercent < 100) {
            Toast.makeText(context, "Continue pulling both faces past the center until they reach the opposite ends", Toast.LENGTH_SHORT).show()
            return
        }
        // Keep the untouched outward-stage mesh. Face Delete rebuilds the final
        // tunnel from this baseline, not from intersecting temporary inward walls.
        pairedTunnelReady = preview
        cameraInput.setPairedScaleInwardEnabled(false)
        inwardScalePercentRemainder = 0f
        meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
        meshSelectionState.select(preview.objectId, result.firstFace)
        inwardPreview = null
        Toast.makeText(context, "Inward Scale confirmed", Toast.LENGTH_SHORT).show()
        refreshEditingModePanel()
    }

    /** Restore the exact pre-preview geometry and original locked face pair. */
    private fun cancelInwardPreview() {
        val preview = inwardPreview ?: return
        val restored = scene.updateMeshGeometry(
            preview.objectId,
            preview.originalPositions,
            preview.originalTopology,
            smoothSurface = preview.originalSmoothSurface
        )
        if (restored) {
            inwardScalePercent = 50
            inwardScalePercentRemainder = 0f
            pairedTunnelReady = null
            meshSelectionState.updateLockedFaceGeometry(
                preview.originalFirstFace,
                preview.originalSecondFace
            )
            meshSelectionState.select(preview.objectId, preview.originalFirstFace)
            inwardPreview = null
        }
        // Keep the preview state and Cancel control available if restoration fails.
        // Clearing it here would leave preview geometry applied with no recovery path.
        Toast.makeText(
            context,
            if (restored) "Inward preview cancelled — original mesh restored" else "Restore failed — preview retained; try Cancel again",
            Toast.LENGTH_SHORT
        ).show()
        refreshEditingModePanel()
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
        val result = TopologyAwareSmooth.smooth(topology, passes = 2)
        if (result == null || !scene.updateMeshGeometry(
                item.id,
                result.positions.toList(),
                result.topology,
                smoothSurface = true
            )
        ) {
            Toast.makeText(context, "Smooth failed — mesh was not changed", Toast.LENGTH_SHORT).show()
            return
        }
        meshSelectionState.clear()
        Toast.makeText(context, "Smooth applied — ${result.passesApplied} controlled passes", Toast.LENGTH_SHORT).show()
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
        if (pair.stage == com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED &&
            pair.objectId == item.id && pair.firstFace != null && pair.secondFace != null
        ) {
            if (pairedOutwardExtrudeObjectId != item.id) pairedOutwardExtrudeObjectId = null
            if (pairedOutwardExtrudeObjectId == null) {
                val result = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                    source, topology, pair.firstFace, pair.secondFace, 0.5f
                )
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    Toast.makeText(context, "First dual-face outward Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                    return
                }
                pairedOutwardExtrudeObjectId = item.id
                meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
                meshSelectionState.select(item.id, result.firstFace)
                Toast.makeText(context, "First outward Extrude complete — adjust both locked faces with Scale", Toast.LENGTH_SHORT).show()
                return
            }

            if (pairedSecondOutwardExtrudeObjectId == null) {
                val result = TopologyAwareTwoSidedOutwardExtrude.extrudeOutward(
                    source, topology, pair.firstFace, pair.secondFace, 0.5f
                )
                if (result == null || !scene.updateMeshGeometry(item.id, result.positions.toList(), result.topology)) {
                    Toast.makeText(context, "Second dual-face outward Extrude failed — mesh was not changed", Toast.LENGTH_SHORT).show()
                    return
                }
                pairedSecondOutwardExtrudeObjectId = item.id
                meshSelectionState.updateLockedFaceGeometry(result.firstFace, result.secondFace)
                meshSelectionState.select(item.id, result.firstFace)
                cameraInput.setPairedScaleInwardEnabled(true)
                inwardScalePercent = 50
                inwardScalePercentRemainder = 0f
                Toast.makeText(context, "Second outward Extrude complete — use Scale Axis to pull both faces inward", Toast.LENGTH_SHORT).show()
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

    /** Remove both locked caps and connect their boundary loops with real tunnel walls. */
    private fun performThroughCut() {
        if (inwardPreview != null) {
            Toast.makeText(context, "Confirm or cancel the inward preview first", Toast.LENGTH_SHORT).show()
            return
        }
        val pair = meshSelectionState.facePairSnapshot()
        val baseline = pairedTunnelReady
        if (pair.stage != com.crafts3d.ph.engine.FacePairStage.PAIR_LOCKED ||
            baseline == null || baseline.objectId != pair.objectId ||
            baseline.travelPercent < 100
        ) {
            Toast.makeText(context, "Pull both locked faces past the center to the opposite ends, then confirm", Toast.LENGTH_SHORT).show()
            return
        }
        val item = scene.getObject(pair.objectId)
        if (item == null || item.locked) {
            Toast.makeText(context, "Selected object cannot be edited", Toast.LENGTH_SHORT).show()
            return
        }

        // Rebuild from the saved outward-stage geometry. This removes both caps
        // and every temporary inward cap/wall in one atomic topology operation.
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
        pairedTunnelReady = null
        inwardScalePercent = 50
        inwardScalePercentRemainder = 0f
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

    private fun editingModePanelParams(): LayoutParams {
        val screenWidthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
        val panelWidthDp = minOf(300, (screenWidthDp - 24).coerceAtLeast(180))
        return LayoutParams(dp(panelWidthDp), dp(68)).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setMargins(dp(12), dp(64), dp(12), 0)
        }
    }

    private fun editingModeToggleParams() = LayoutParams(dp(44), dp(44)).apply {
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        setMargins(dp(8), 0, dp(8), dp(8))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
