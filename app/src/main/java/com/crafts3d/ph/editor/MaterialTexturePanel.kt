package com.crafts3d.ph.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.SweepGradient
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.app.AlertDialog
import com.crafts3d.ph.scene.PbrMaterial
import com.crafts3d.ph.scene.MaterialTextureChannel
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.engine.MeshComponentSelectionState
import com.crafts3d.ph.engine.MeshSelectionMode

/**
 * MTS visual material workspace: each tool owns a compact bitmap swatch library,
 * category filters and color row. Material assignment, SAF image references,
 * PBR controls and UV transforms are connected to the project scene model.
 */
class MaterialTexturePanel(
    context: Context,
    private val scene: SceneManager,
    private val meshSelection: MeshComponentSelectionState,
    private val onChanged: () -> Unit,
    private val onRequestTextureImport: () -> Unit = {}
) : LinearLayout(context) {
    private val contentColumn: LinearLayout
    private val contentScroll: ScrollView
    private val collapseLabel: TextView
    private var contentExpanded = true
    private var selectedMaterialId: String? = null
    private var selectedTextureChannel: MaterialTextureChannel = MaterialTextureChannel.BASE_COLOR
    private val categoryByTool = mutableMapOf<String, String>()
    private val swatchBitmapCache = mutableMapOf<String, Bitmap>()
    private var selectedCustomColor: Int? = null
    private var textureColorsExpanded = true
    private var pbrEditOriginal: PbrMaterial? = null
    private var pbrEditMaterialId: String? = null
    private var pbrWorkingMaterial: PbrMaterial? = null

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = roundedBackground(Color.argb(238, 12, 18, 30), 14)
        elevation = dp(16).toFloat()
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(4), dp(4))
        }
        header.addView(TextView(context).apply {
            text = "MTS  •  Material & Texture"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LayoutParams(0, dp(36), 1f))
        collapseLabel = TextView(context).apply {
            text = "⌃"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            isClickable = true
            isFocusable = true
            setOnClickListener { setContentExpanded(!contentExpanded) }
        }
        header.addView(collapseLabel, LayoutParams(dp(40), dp(36)))
        addView(header)
        contentColumn = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(4))
        }
        contentScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            scrollBarStyle = View.SCROLLBARS_INSIDE_INSET
            addView(contentColumn, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        addView(contentScroll, LayoutParams(-1, dp(420)))
        ensureBuiltInMaterialAssets()
        refresh()
    }

    private fun ensureBuiltInMaterialAssets() {
        val presets = listOf(
            Triple("Oak", 0xFF98613B.toInt(), 0.72f),
            Triple("Walnut", 0xFF593522.toInt(), 0.78f),
            Triple("Pine", 0xFFC99A62.toInt(), 0.68f),
            Triple("Mahogany", 0xFF713D32.toInt(), 0.74f),
            Triple("Birch", 0xFFD7B987.toInt(), 0.70f),
            Triple("Steel", 0xFF87939D.toInt(), 0.24f),
            Triple("Gold", 0xFFD6AE45.toInt(), 0.20f),
            Triple("Copper", 0xFFB87333.toInt(), 0.28f),
            Triple("Iron", 0xFF59636C.toInt(), 0.62f),
            Triple("Aluminum", 0xFFB9C2C9.toInt(), 0.30f),
            Triple("Clear Glass", 0xFF9BCBD8.toInt(), 0.08f),
            Triple("Frosted Glass", 0xFFB9D0D7.toInt(), 0.38f),
            Triple("Blue Glass", 0xFF4C91B5.toInt(), 0.10f),
            Triple("Tinted Glass", 0xFF526C68.toInt(), 0.16f),
            Triple("Reflective Glass", 0xFF8DBAC8.toInt(), 0.08f),
            Triple("ABS Plastic", 0xFF3E6688.toInt(), 0.42f),
            Triple("Acrylic", 0xFF9BC4D5.toInt(), 0.18f),
            Triple("Nylon", 0xFFB9B9B0.toInt(), 0.62f),
            Triple("Wool", 0xFF9A8877.toInt(), 0.94f),
            Triple("Cotton", 0xFFE1D9C8.toInt(), 0.90f),
            Triple("PVC", 0xFF6E7F91.toInt(), 0.48f),
            Triple("Polycarbonate", 0xFF9BB9C8.toInt(), 0.22f),
            Triple("Rubberized Plastic", 0xFF343A40.toInt(), 0.88f),
            Triple("Canvas", 0xFFB9A98B.toInt(), 0.92f),
            Triple("Denim", 0xFF344E70.toInt(), 0.88f),
            Triple("Leather", 0xFF70432E.toInt(), 0.66f),
            Triple("Velvet", 0xFF563C62.toInt(), 0.96f),
            Triple("Granite", 0xFF65666A.toInt(), 0.82f),
            Triple("Marble", 0xFFD1D0CA.toInt(), 0.56f),
            Triple("Slate", 0xFF59636B.toInt(), 0.86f),
            Triple("Concrete", 0xFF92918B.toInt(), 0.90f),
            Triple("Brick", 0xFF9A5545.toInt(), 0.92f),
            Triple("Matte Paint", 0xFF477B9C.toInt(), 0.86f),
            Triple("Glossy Paint", 0xFFB64D54.toInt(), 0.16f),
            Triple("Metallic Paint", 0xFF8A6B42.toInt(), 0.24f),
            Triple("Satin Paint", 0xFF527B69.toInt(), 0.42f),
            Triple("Enamel", 0xFFB6C7D2.toInt(), 0.12f),
            Triple("Natural Rubber", 0xFF282B2D.toInt(), 0.94f),
            Triple("Silicone", 0xFFB5B8B8.toInt(), 0.72f),
            Triple("EPDM Rubber", 0xFF41464A.toInt(), 0.88f),
            Triple("Neoprene", 0xFF343B4A.toInt(), 0.82f),
            Triple("Porcelain", 0xFFE6E1D7.toInt(), 0.20f),
            Triple("Glazed Ceramic", 0xFF4B8291.toInt(), 0.14f),
            Triple("Terracotta", 0xFFB65F43.toInt(), 0.78f),
            Triple("Enamel", 0xFFB6C7D2.toInt(), 0.12f)
        )
        presets.forEach { (name, color, roughness) ->
            if (scene.allMaterials().none { it.name.equals(name, true) }) {
                scene.addMaterial(PbrMaterial(name = name, baseColor = color,
                    metallic = if (name in setOf("Iron", "Steel", "Aluminum", "Gold", "Copper") || name == "Metallic Paint") 0.82f else 0f,
                    roughness = roughness, opacity = if (name.contains("Glass")) 0.42f else 1f))
            }
        }
    }

    fun importTexture(uri: Uri) {
        val material = activeMaterial() ?: selectedMaterial()
        if (material == null) {
            Toast.makeText(context, "Create or select a material first", Toast.LENGTH_SHORT).show()
            return
        }
        updateMaterial(material.copy(
            textures = material.textures + (selectedTextureChannel to uri.toString())
        ))
    }

    fun refresh() {
        contentColumn.removeAllViews()
        addSection("Material Library") {
            actionRow("Create Material") { createMaterial() }
            val materials = scene.allMaterials()
            assetLibraryBox(
                "MATERIAL ASSETS",
                materials.map { it.id to (it.name + "  •  " + String.format("#%08X", it.baseColor)) },
                selectedMaterialId ?: materials.firstOrNull()?.id
            ) { id ->
                selectedMaterialId = id
                val item = scene.selectedObject()
                if (item != null) {
                    val current = scene.getObject(item.id) ?: item
                    if (current.materialSlots.isEmpty()) scene.addMaterialSlot(item.id, id)
                    else scene.assignMaterialToSlot(item.id, current.activeMaterialSlotIndex, id)
                    scene.applyActiveMaterialToObject(item.id)
                    onChanged()
                }
                refresh()
            }
            if (materials.isEmpty()) addHint("No materials yet. Create one to begin.")
            textureAssetsPanel()
            textureColorsPanel()
            val selected = selectedMaterial()
            if (selected != null) {
                actionRow("Rename Selected") { renameMaterial(selected) }
                actionRow("Duplicate Selected") {
                    val copy = scene.duplicateMaterial(selected.id)
                    if (copy != null) selectedMaterialId = copy.id
                    changed(copy != null, "Could not duplicate material")
                }
                actionRow("Delete Selected") {
                    val ok = scene.removeMaterial(selected.id)
                    if (ok) selectedMaterialId = scene.allMaterials().firstOrNull()?.id
                    changed(ok, "Material is in use by an object slot")
                }
            }
        }
        addSection("Material Slots") {
            val item = scene.selectedObject()
            if (item == null || item.type !in setOf(
                    com.crafts3d.ph.scene.SceneObjectType.SHAPE,
                    com.crafts3d.ph.scene.SceneObjectType.OBJECT,
                    com.crafts3d.ph.scene.SceneObjectType.CHARACTER
                )) {
                addHint("Select a Shape or Object in the viewport/Scene Tree.")
            } else {
                addHint("Target: " + item.name)
                assetLibraryBox(
                    "SLOT MATERIAL ASSETS",
                    scene.allMaterials().map { it.id to it.name },
                    item.materialSlots.getOrNull(item.activeMaterialSlotIndex)
                ) { materialId ->
                    val current = scene.getObject(item.id) ?: return@assetLibraryBox
                    val slot = current.activeMaterialSlotIndex
                    val ok = if (current.materialSlots.isEmpty()) {
                        scene.addMaterialSlot(item.id, materialId)
                    } else {
                        scene.assignMaterialToSlot(item.id, slot, materialId)
                    }
                    if (ok) scene.applyActiveMaterialToObject(item.id)
                    changed(ok, "Could not apply material asset to slot")
                }
                actionRow("Add Slot") { chooseMaterial { id ->
                    changed(scene.addMaterialSlot(item.id, id), "Could not add material slot")
                    scene.applyActiveMaterialToObject(item.id)
                } }
                item.materialSlots.forEachIndexed { index, id ->
                    val slotMaterial = scene.getMaterial(id)
                    assetLibraryBox(
                        "SLOT " + (index + 1) + " ASSETS",
                        scene.allMaterials().map { it.id to it.name },
                        id
                    ) { materialId ->
                        val ok = scene.assignMaterialToSlot(item.id, index, materialId)
                        if (ok) {
                            scene.setActiveMaterialSlot(item.id, index)
                            scene.applyActiveMaterialToObject(item.id)
                        }
                        changed(ok, "Could not replace slot material")
                    }
                    actionRow(
                        (if (index == item.activeMaterialSlotIndex) "Active  •  " else "") +
                            "Slot " + (index + 1) + ": " + (slotMaterial?.name ?: "Missing material")
                    ) {
                        val ok = scene.setActiveMaterialSlot(item.id, index)
                        if (ok) scene.applyActiveMaterialToObject(item.id)
                        changed(ok, "Could not activate slot")
                    }
                }
                if (item.materialSlots.isNotEmpty()) {
                    actionRow("Assign Material to Active Slot") {
                        chooseMaterial { id ->
                            val ok = scene.assignMaterialToSlot(item.id, item.activeMaterialSlotIndex, id)
                            if (ok) scene.applyActiveMaterialToObject(item.id)
                            changed(ok, "Could not assign material")
                        }
                    }
                    actionRow("Move Active Slot Up") {
                        val ok = scene.moveMaterialSlot(item.id, item.activeMaterialSlotIndex,
                            (item.activeMaterialSlotIndex - 1).coerceAtLeast(0))
                        if (ok) scene.applyActiveMaterialToObject(item.id)
                        changed(ok, "Could not reorder slot")
                    }
                    actionRow("Move Active Slot Down") {
                        val ok = scene.moveMaterialSlot(item.id, item.activeMaterialSlotIndex,
                            (item.activeMaterialSlotIndex + 1).coerceAtMost(item.materialSlots.lastIndex))
                        if (ok) scene.applyActiveMaterialToObject(item.id)
                        changed(ok, "Could not reorder slot")
                    }
                    actionRow("Remove Active Slot") {
                        val ok = scene.removeMaterialSlot(item.id, item.activeMaterialSlotIndex)
                        if (ok) scene.applyActiveMaterialToObject(item.id)
                        changed(ok, "Could not remove slot")
                    }
                }
            }
        }
        addSection("PBR Properties") {
            val active = activeMaterial()
            val material = active?.let { candidate ->
                pbrWorkingMaterial?.takeIf { pbrEditMaterialId == candidate.id } ?: candidate
            }
            if (material == null) {
                addHint("Select a material in Material Library or activate an object material slot.")
            } else {
                addHint("Selected texture: " + material.name)
                pbrMaterialPreviewRow(material)
                actionRow("Base Color  •  " + String.format("#%08X", material.baseColor)) {
                    editColor(material)
                }
                val category = assetCategory(material.name)
                addHint("Dynamic controls: $category")
                when (category) {
                    "Glass" -> {
                        pbrPropertyRow("Roughness", material.roughness, 0.04f, 1f) { previewPbr(material.copy(roughness = it)) }
                        pbrPropertyRow("Opacity", material.opacity, 0f, 1f) { previewPbr(material.copy(opacity = it)) }
                        pbrPropertyRow("Normal Strength", material.normalStrength, 0f, 4f) { previewPbr(material.copy(normalStrength = it)) }
                        pbrPropertyRow("Texture Scale", material.uvScaleU, 0.1f, 20f) { previewPbr(material.copy(uvScaleU = it, uvScaleV = it)) }
                    }
                    "Metals" -> {
                        pbrPropertyRow("Metallic", material.metallic, 0f, 1f) { previewPbr(material.copy(metallic = it)) }
                        pbrPropertyRow("Roughness", material.roughness, 0.04f, 1f) { previewPbr(material.copy(roughness = it)) }
                        pbrPropertyRow("Normal Strength", material.normalStrength, 0f, 4f) { previewPbr(material.copy(normalStrength = it)) }
                    }
                    "Plastics" -> {
                        pbrPropertyRow("Metallic", material.metallic, 0f, 1f) { previewPbr(material.copy(metallic = it)) }
                        pbrPropertyRow("Roughness", material.roughness, 0.04f, 1f) { previewPbr(material.copy(roughness = it)) }
                        pbrPropertyRow("Normal Strength", material.normalStrength, 0f, 4f) { previewPbr(material.copy(normalStrength = it)) }
                        pbrPropertyRow("Ambient Occlusion", material.ambientOcclusionStrength, 0f, 1f) { previewPbr(material.copy(ambientOcclusionStrength = it)) }
                    }
                    "Woods", "Fabric", "Stones" -> {
                        pbrPropertyRow("Roughness", material.roughness, 0.04f, 1f) { previewPbr(material.copy(roughness = it)) }
                        pbrPropertyRow("Normal Strength", material.normalStrength, 0f, 4f) { previewPbr(material.copy(normalStrength = it)) }
                        pbrPropertyRow("Texture Scale", material.uvScaleU, 0.1f, 20f) { previewPbr(material.copy(uvScaleU = it, uvScaleV = it)) }
                    }
                    "Paints" -> {
                        pbrPropertyRow("Roughness", material.roughness, 0.04f, 1f) { previewPbr(material.copy(roughness = it)) }
                        pbrPropertyRow("Metallic", material.metallic, 0f, 1f) { previewPbr(material.copy(metallic = it)) }
                        pbrPropertyRow("Emission Strength", material.emissionStrength, 0f, 10f) { previewPbr(material.copy(emissionStrength = it)) }
                    }
                }
                actionRow("Apply  ✓") { applyPbrChanges() }
                actionRow("Cancel  ✕") { cancelPbrChanges() }
                addHint("Adjustments preview live on the selected object. Apply commits; Cancel restores the saved values.")
            }
        }
        addSection("Face Assignment") {
            val selection = meshSelection.snapshot()?.takeIf { it.mode == MeshSelectionMode.FACE }
            val target = selection?.let { scene.getObject(it.objectId) }
            val faceIndex = selection?.faceIndex
            if (target == null || faceIndex == null || target.meshTopology == null) {
                addHint("Enter Face Mode, tap a polygon face, then use these controls. Legacy triangle-only meshes need topology before face assignment.")
            } else {
                addHint("Target: ${target.name}  •  Face ${faceIndex + 1} of ${target.meshTopology.faces.size}")
                addHint("Active slot: " + (target.materialSlots.getOrNull(target.activeMaterialSlotIndex)
                    ?.let { scene.getMaterial(it)?.name } ?: "No active material slot"))
                assetLibraryBox(
                    "FACE MATERIAL ASSETS",
                    scene.allMaterials().map { it.id to it.name },
                    target.faceMaterialAssignments[faceIndex]
                        ?.let { target.materialSlots.getOrNull(it) }
                ) { materialId ->
                    val current = scene.getObject(target.id) ?: return@assetLibraryBox
                    var slot = current.materialSlots.indexOf(materialId)
                    if (slot < 0) {
                        val added = scene.addMaterialSlot(target.id, materialId)
                        slot = if (added) scene.getObject(target.id)?.materialSlots?.lastIndex ?: -1 else -1
                    }
                    val ok = slot >= 0 && scene.assignMaterialToFaces(target.id, setOf(faceIndex), slot)
                    changed(ok, "Could not assign material asset to this face")
                }
                actionRow("Assign Active Slot to Selected Face") {
                    val ok = scene.assignMaterialToFaces(target.id, setOf(faceIndex), target.activeMaterialSlotIndex)
                    changed(ok, "Add a material slot before assigning a face")
                }
                actionRow("Assign Material to Selected Face") {
                    chooseMaterial { materialId ->
                        val current = scene.getObject(target.id) ?: return@chooseMaterial
                        var slot = current.materialSlots.indexOf(materialId)
                        if (slot < 0) {
                            val added = scene.addMaterialSlot(target.id, materialId)
                            slot = if (added) scene.getObject(target.id)?.materialSlots?.lastIndex ?: -1 else -1
                        }
                        val ok = slot >= 0 && scene.assignMaterialToFaces(target.id, setOf(faceIndex), slot)
                        changed(ok, "Could not assign material to this face")
                    }
                }
                actionRow("Assign Active Slot to All Faces") {
                    val count = target.meshTopology.faces.size
                    val ok = count > 0 && scene.assignMaterialToFaces(target.id, (0 until count).toSet(), target.activeMaterialSlotIndex)
                    changed(ok, "Add a material slot before assigning all faces")
                }
                actionRow("Clear Selected Face Assignment") {
                    changed(scene.clearFaceMaterialAssignments(target.id, setOf(faceIndex)), "Could not clear selected face")
                }
                actionRow("Clear All Face Assignments") {
                    changed(scene.clearFaceMaterialAssignments(target.id), "Could not clear face assignments")
                }
                val assignedSlot = target.faceMaterialAssignments[faceIndex]
                val assignedName = assignedSlot?.let { target.materialSlots.getOrNull(it) }
                    ?.let { scene.getMaterial(it)?.name } ?: "Object default"
                addHint("Current face material: " + assignedName)
            }
        }
        addSection("UV Mapping") {
            val material = activeMaterial()
            if (material == null) {
                addHint("Select a material to inspect its UV texture assets.")
            } else {
                assetLibraryBox(
                    "UV TEXTURE ASSETS",
                    scene.allMaterials().map { it.id to it.name } +
                        listOfNotNull(material.textures[selectedTextureChannel]
                            ?.takeIf { it.startsWith("content://") }
                            ?.let { it to "Imported Texture" }),
                    material.textures[selectedTextureChannel]?.takeIf { it.startsWith("content://") }
                ) { assetId ->
                    val asset = scene.getMaterial(assetId)
                    val textureRef = if (assetId.startsWith("content://")) assetId
                        else "builtin://" + (asset?.name ?: "Oak")
                    updateMaterial(material.copy(textures = material.textures +
                        (selectedTextureChannel to textureRef)))
                }
                propertyRow("UV Scale U", material.uvScaleU, 0.0001f, 100f) { updateMaterial(material.copy(uvScaleU = it)) }
                propertyRow("UV Scale V", material.uvScaleV, 0.0001f, 100f) { updateMaterial(material.copy(uvScaleV = it)) }
                propertyRow("UV Offset U", material.uvOffsetU, -1f, 1f) { updateMaterial(material.copy(uvOffsetU = it)) }
                propertyRow("UV Offset V", material.uvOffsetV, -1f, 1f) { updateMaterial(material.copy(uvOffsetV = it)) }
                propertyRow("UV Rotation", material.uvRotationDegrees, -180f, 180f) { updateMaterial(material.copy(uvRotationDegrees = it)) }
            }
        }
    }

    /**
     * A tool-local asset browser. Each MTS tool owns its own box and selection
     * callback so choosing an asset in one tool does not change another tool's
     * transient browser selection.
     */
    /** Independent compact visual asset browser for each MTS tool. */
    private fun assetLibraryBox(title: String, items: List<Pair<String, String>>, selectedId: String?, onSelect: (String) -> Unit) {
        val parent = activeBody ?: return
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(7), dp(6), dp(7), dp(6))
            background = roundedBackground(Color.argb(205, 10, 22, 38), 8)
        }
        box.addView(TextView(context).apply {
            text = "▦  " + title
            setTextColor(Color.rgb(125, 190, 255)); textSize = 10f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LayoutParams(-1, dp(20)))

        val categories = listOf("All", "Woods", "Metals", "Fabrics", "Stones", "Paints", "Glass")
        val activeCategory = categoryByTool[title] ?: "All"
        val categoryScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val pills = LinearLayout(context).apply { orientation = HORIZONTAL }
        categories.forEach { category ->
            val active = category == activeCategory
            pills.addView(TextView(context).apply {
                text = category; textSize = 9f; gravity = Gravity.CENTER
                setTextColor(if (active) Color.WHITE else Color.rgb(175, 195, 220))
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(if (active) Color.rgb(36, 112, 177) else Color.rgb(30, 45, 65))
                    setStroke(dp(1), Color.argb(100, 125, 170, 220))
                }
                setOnClickListener { categoryByTool[title] = category; refresh() }
            }, LayoutParams(-2, dp(30)).apply { marginEnd = dp(5); topMargin = dp(4) })
        }
        categoryScroll.addView(pills)
        box.addView(categoryScroll, LayoutParams(-1, dp(36)))

        val assets = items.mapNotNull { (id, label) ->
            val material = scene.getMaterial(id)
            val name = material?.name ?: label.substringBefore("  •")
            val color = material?.baseColor ?: parseHexColor(label) ?: stableAssetColor(name)
            Triple(id, name, color).takeIf { activeCategory == "All" || assetCategory(name) == activeCategory }
        }
        val grid = GridLayout(context).apply { columnCount = 4; useDefaultMargins = false }
        assets.forEachIndexed { index, asset ->
            val (id, name, color) = asset
            val tile = LinearLayout(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(2), dp(3), dp(2), dp(3))
                isClickable = true; isFocusable = true
                setOnClickListener { onSelect(id) }
            }
            tile.addView(ImageView(context).apply {
                setImageBitmap(
                    if (id.startsWith("content://")) loadImportedTextureSwatch(id) ?: createTextureSwatch(name, color)
                    else createTextureSwatch(name, color)
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = name + " texture preview"
            }, LayoutParams(dp(44), dp(44)))
            tile.addView(TextView(context).apply {
                text = name; textSize = 9f; gravity = Gravity.CENTER; maxLines = 1
                setTextColor(if (id == selectedId) Color.WHITE else Color.rgb(195, 210, 230))
            }, LayoutParams(-1, dp(17)))
            grid.addView(tile, GridLayout.LayoutParams(
                GridLayout.spec(index / 4, 1, 1f), GridLayout.spec(index % 4, 1, 1f)
            ).apply { width = 0; height = dp(65) })
        }
        box.addView(grid, LayoutParams(-1, -2))

        box.addView(TextView(context).apply {
            text = "COLORS"; textSize = 9f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.rgb(125, 190, 255))
        }, LayoutParams(-1, dp(18)))
        val colors = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        listOf("#FF5733", "#33FF57", "#3357FF", "#000000", "#FFFFFF").forEach { hex ->
            val color = Color.parseColor(hex)
            val item = LinearLayout(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER
                setOnClickListener { applyColorFromAssetBox(title, color) }
            }
            item.addView(ImageView(context).apply {
                setImageBitmap(createTextureSwatch("Gloss Paint", color))
                contentDescription = "Apply " + hex
            }, LayoutParams(dp(29), dp(29)))
            item.addView(TextView(context).apply {
                text = hex; textSize = 7f; gravity = Gravity.CENTER
                setTextColor(Color.rgb(190, 205, 225))
            }, LayoutParams(-1, dp(14)))
            colors.addView(item, LayoutParams(0, dp(45), 1f))
        }
        box.addView(colors, LayoutParams(-1, dp(46)))
        parent.addView(box, LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(8) })
    }

    private fun pbrMaterialPreviewRow(material: PbrMaterial) {
        val body = activeBody ?: return
        addHint("Metallic material previews")
        val scroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val presets = listOf(
            Triple("Chrome", 0xFFDCE3E8.toInt(), 0.92f),
            Triple("Gold", 0xFFD6AE45.toInt(), 0.86f),
            Triple("Copper", 0xFFB87333.toInt(), 0.84f),
            Triple("Steel", 0xFF87939D.toInt(), 0.82f)
        )
        presets.forEach { (name, color, metallic) ->
            val tile = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(3), dp(8), dp(3))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    previewPbr(material.copy(
                        name = material.name,
                        baseColor = color,
                        metallic = metallic,
                        roughness = when (name) {
                            "Chrome" -> 0.12f
                            "Gold" -> 0.20f
                            "Copper" -> 0.28f
                            else -> 0.24f
                        }
                    ))
                }
            }
            tile.addView(ImageView(context).apply {
                setImageBitmap(createTextureSwatch(name, color))
                contentDescription = "$name PBR preview"
            }, LayoutParams(dp(48), dp(48)))
            tile.addView(TextView(context).apply {
                text = name
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(210, 220, 235))
            }, LayoutParams(dp(64), dp(18)))
            row.addView(tile, LayoutParams(dp(72), dp(72)))
        }
        scroll.addView(row)
        body.addView(scroll, LayoutParams(-1, dp(76)))
    }

    private fun textureAssetsPanel() {
        val body = activeBody ?: return
        val categories = listOf("All", "Woods", "Metals", "Fabric", "Stones", "Paints", "Glass", "Plastics")
        val selectedCategory = categoryByTool["TEXTURE MATERIALS"] ?: "All"
        addHint("Texture Materials  •  35 core built-in materials")
        val categoryScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val categoryRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        categories.forEach { category ->
            val active = category == selectedCategory
            categoryRow.addView(TextView(context).apply {
                text = category
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(if (active) Color.WHITE else Color.rgb(180, 198, 220))
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = roundedBackground(
                    if (active) Color.rgb(36, 112, 177) else Color.rgb(30, 45, 65), 14)
                setOnClickListener {
                    categoryByTool["TEXTURE MATERIALS"] = category
                    refresh()
                }
            }, LayoutParams(-2, dp(30)).apply { marginEnd = dp(5) })
        }
        categoryScroll.addView(categoryRow)
        body.addView(categoryScroll, LayoutParams(-1, dp(36)))

        val builtInNames = listOf(
            "Oak", "Pine", "Walnut", "Mahogany", "Birch",
            "Iron", "Steel", "Aluminum", "Gold", "Copper",
            "Cotton", "Denim", "Leather", "Wool", "Canvas",
            "Concrete", "Marble", "Granite", "Slate", "Brick",
            "Matte Paint", "Glossy Paint", "Satin Paint", "Metallic Paint", "Enamel",
            "Clear Glass", "Frosted Glass", "Tinted Glass", "Blue Glass", "Reflective Glass",
            "ABS Plastic", "PVC", "Acrylic", "Polycarbonate", "Rubberized Plastic"
        )
        val materials = builtInNames.mapNotNull { name ->
            scene.allMaterials().firstOrNull { it.name.equals(name, true) }
        }.filter { selectedCategory == "All" || assetCategory(it.name) == selectedCategory }
        materials.chunked(12).forEachIndexed { rowIndex, rowMaterials ->
            val rowScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            }
            val row = LinearLayout(context).apply { orientation = HORIZONTAL }
            rowMaterials.forEach { material ->
                val tile = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(4), dp(4), dp(4))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        selectedMaterialId = material.id
                        val target = scene.selectedObject()
                        val applied = if (target == null) {
                            true
                        } else {
                            val current = scene.getObject(target.id) ?: target
                            val ok = if (current.materialSlots.isEmpty()) {
                                scene.addMaterialSlot(target.id, material.id)
                            } else {
                                scene.assignMaterialToSlot(target.id, current.activeMaterialSlotIndex, material.id)
                            }
                            if (ok) scene.applyActiveMaterialToObject(target.id)
                            ok
                        }
                        changed(applied, "Could not assign texture material")
                    }
                }
                tile.addView(ImageView(context).apply {
                    setImageBitmap(createTextureSwatch(material.name, material.baseColor))
                    contentDescription = material.name
                }, LayoutParams(dp(46), dp(46)))
                tile.addView(TextView(context).apply {
                    text = material.name
                    textSize = 8f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setTextColor(Color.rgb(205, 216, 232))
                }, LayoutParams(dp(70), dp(16)))
                row.addView(tile, LayoutParams(dp(76), dp(68)))
            }
            rowScroll.addView(row)
            body.addView(rowScroll, LayoutParams(-1, dp(70)).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            })
        }
        if (materials.isEmpty()) addHint("No built-in materials in this category.")

        val colorsHeader = TextView(context).apply {
            text = (if (textureColorsExpanded) "▾  " else "▸  ") + "Texture Colors"
            textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                textureColorsExpanded = !textureColorsExpanded
                refresh()
            }
        }
        body.addView(colorsHeader, LayoutParams(-1, dp(38)))
        if (textureColorsExpanded) {
            val colorsBody = LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(5), dp(4), dp(5), dp(6))
                background = roundedBackground(Color.argb(165, 10, 22, 38), 8)
            }
            addColorGrid(colorsBody, "DEFAULT COLORS", listOf(
                0xFFFF5733.toInt(), 0xFF33FF57.toInt(), 0xFF3357FF.toInt(),
                Color.BLACK, Color.WHITE
            ), false)
            addColorGrid(colorsBody, "CUSTOM COLOR PALETTE", loadCustomColors(), true)
            val actions = LinearLayout(context).apply { orientation = HORIZONTAL }
            actions.addView(TextView(context).apply {
                text = "＋  Add Custom Color"
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.rgb(36, 112, 177), 8)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { showCustomColorDialog() }
            }, LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(5) })
            actions.addView(TextView(context).apply {
                text = "Delete Selected"
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = roundedBackground(Color.rgb(85, 55, 60), 8)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { deleteSelectedCustomColor() }
            }, LayoutParams(0, dp(38), 1f))
            colorsBody.addView(actions, LayoutParams(-1, dp(40)))
            body.addView(colorsBody, LayoutParams(-1, -2))
        }

        // Keep the existing device-import and channel-selection workflow available.
        val active = activeMaterial()
        if (active == null) {
            addHint("Select a material before importing a texture image.")
        } else {
            actionRow("Import Image from Device") { onRequestTextureImport() }
            addHint("Texture channel: " + selectedTextureChannel.name.replace('_', ' '))
            addHint("Assigned image: " + (active.textures[selectedTextureChannel]?.substringAfterLast('/') ?: "None"))
            val channelRow = LinearLayout(context).apply { orientation = HORIZONTAL; isFocusable = true }
            MaterialTextureChannel.values().forEach { channel ->
                channelRow.addView(TextView(context).apply {
                    text = channel.name.replace('_', ' ').take(5)
                    textSize = 8f
                    gravity = Gravity.CENTER
                    setTextColor(if (channel == selectedTextureChannel) Color.WHITE else Color.LTGRAY)
                    setPadding(dp(5), dp(6), dp(5), dp(6))
                    background = roundedBackground(
                        if (channel == selectedTextureChannel) Color.rgb(36, 112, 177) else Color.rgb(30, 45, 65), 8)
                    setOnClickListener { selectedTextureChannel = channel; refresh() }
                }, LayoutParams(0, dp(30), 1f).apply { marginEnd = dp(2) })
            }
            addViewToActiveBody(channelRow)
        }
    }

    private fun addColorGrid(parent: LinearLayout, title: String, colors: List<Int>, custom: Boolean) {
        parent.addView(TextView(context).apply {
            text = title
            textSize = 9f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.rgb(125, 190, 255))
            setPadding(dp(4), dp(5), dp(4), dp(4))
        }, LayoutParams(-1, dp(20)))
        val grid = GridLayout(context).apply { columnCount = 8; rowCount = 3; useDefaultMargins = false }
        val rowCounts = IntArray(3)
        colors.take(24).forEachIndexed { index, color ->
            val rowIndex = ((index * 3) / colors.size.coerceAtLeast(1)).coerceAtMost(2)
            val columnIndex = rowCounts[rowIndex]++
            val hex = String.format("#%06X", color and 0xFFFFFF)
            val tile = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(2), dp(2), dp(2))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (custom) selectedCustomColor = color
                    applyColorFromAssetBox("TEXTURE COLORS", color)
                }
            }
            tile.addView(ImageView(context).apply {
                setImageBitmap(createTextureSwatch("Gloss Paint", color))
                contentDescription = hex
                if (custom && selectedCustomColor == color) alpha = 0.65f
            }, LayoutParams(dp(27), dp(27)))
            tile.addView(TextView(context).apply {
                text = hex
                textSize = 6f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(190, 205, 225))
            }, LayoutParams(-1, dp(12)))
            grid.addView(tile, GridLayout.LayoutParams(
                GridLayout.spec(rowIndex, 1, 1f), GridLayout.spec(columnIndex, 1, 1f)
            ).apply { width = 0; height = dp(43) })
        }
        parent.addView(grid, LayoutParams(-1, dp(129)))
    }

    private fun loadCustomColors(): List<Int> {
        val stored = context.getSharedPreferences("crafts3d_mts_palette", Context.MODE_PRIVATE)
            .getString("custom_colors", null) ?: return emptyList()
        return stored.split(",").mapNotNull { token ->
            runCatching { token.toLong(16).toInt() }.getOrNull()
        }.take(24)
    }

    private fun saveCustomColors(colors: List<Int>) {
        val encoded = colors.distinct().take(24).joinToString(",") { (it.toLong() and 0xFFFFFFFFL).toString(16) }
        context.getSharedPreferences("crafts3d_mts_palette", Context.MODE_PRIVATE)
            .edit().putString("custom_colors", encoded).apply()
    }

    private fun showCustomColorDialog() {
        var hue = 210f
        var saturation = 0.85f
        var brightness = 0.95f
        val picker = object : View(context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            private val ring = RectF()
            private val square = RectF()
            val selectedColor: Int
                get() = Color.HSVToColor(floatArrayOf(hue, saturation, brightness))

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val cx = width / 2f
                val cy = height / 2f
                val radius = minOf(width, height) * 0.43f
                ring.set(cx - radius, cy - radius, cx + radius, cy + radius)
                val wheel = Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    addCircle(cx, cy, radius, Path.Direction.CW)
                    addCircle(cx, cy, radius * 0.76f, Path.Direction.CCW)
                }
                paint.shader = SweepGradient(cx, cy, intArrayOf(
                    Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN,
                    Color.BLUE, Color.MAGENTA, Color.RED
                ), null)
                canvas.drawPath(wheel, paint)
                paint.shader = null

                val half = radius * 0.53f
                square.set(cx - half, cy - half, cx + half, cy + half)
                paint.shader = LinearGradient(square.left, square.top, square.right, square.top,
                    Color.WHITE, Color.HSVToColor(floatArrayOf(hue, 1f, 1f)), Shader.TileMode.CLAMP)
                canvas.drawRect(square, paint)
                paint.shader = LinearGradient(square.left, square.top, square.left, square.bottom,
                    0x00000000, Color.BLACK, Shader.TileMode.CLAMP)
                canvas.drawRect(square, paint)
                paint.shader = null

                val markerX = square.left + saturation * square.width()
                val markerY = square.bottom - brightness * square.height()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2).toFloat()
                paint.color = Color.WHITE
                canvas.drawCircle(markerX, markerY, dp(7).toFloat(), paint)
                paint.style = Paint.Style.FILL
                val angle = Math.toRadians(hue.toDouble())
                val hx = cx + kotlin.math.cos(angle).toFloat() * radius * 0.88f
                val hy = cy + kotlin.math.sin(angle).toFloat() * radius * 0.88f
                paint.color = Color.WHITE
                canvas.drawCircle(hx, hy, dp(6).toFloat(), paint)
                paint.color = selectedColor
                canvas.drawCircle(hx, hy, dp(3).toFloat(), paint)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                val cx = width / 2f
                val cy = height / 2f
                val dx = event.x - cx
                val dy = event.y - cy
                val radius = minOf(width, height) * 0.43f
                val half = radius * 0.53f
                when (event.action) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        if (kotlin.math.abs(dx) <= half && kotlin.math.abs(dy) <= half) {
                            saturation = ((event.x - (cx - half)) / (half * 2f)).coerceIn(0f, 1f)
                            brightness = (1f - (event.y - (cy - half)) / (half * 2f)).coerceIn(0f, 1f)
                        } else if (kotlin.math.sqrt(dx * dx + dy * dy) <= radius * 1.08f) {
                            hue = (Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat() + 360f) % 360f
                        }
                        invalidate()
                        return true
                    }
                    MotionEvent.ACTION_UP -> { performClick(); return true }
                }
                return true
            }

            override fun performClick(): Boolean {
                super.performClick()
                return true
            }
        }
        AlertDialog.Builder(context)
            .setTitle("Custom Color Picker")
            .setView(picker, dp(12), dp(8), dp(12), dp(4))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save Color") { _, _ ->
                val color = picker.selectedColor
                saveCustomColors((loadCustomColors() + color).distinct().take(24))
                selectedCustomColor = color
                applyColorFromAssetBox("TEXTURE COLORS", color)
            }
            .show()
    }

    private fun deleteSelectedCustomColor() {
        val selected = selectedCustomColor
        if (selected == null) {
            Toast.makeText(context, "Tap a custom color first", Toast.LENGTH_SHORT).show()
            return
        }
        saveCustomColors(loadCustomColors().filterNot { it == selected })
        selectedCustomColor = null
        refresh()
    }

    private fun applyColorFromAssetBox(title: String, color: Int) {
        val selected = activeMaterial() ?: selectedMaterial()
        val material = selected?.copy(baseColor = color)
            ?: PbrMaterial(name = "Color " + String.format("%06X", color and 0xFFFFFF), baseColor = color)
        val ok = if (selected == null) scene.addMaterial(material) else scene.updateMaterial(material)
        if (ok) {
            selectedMaterialId = material.id
            scene.refreshMaterialColorForMaterial(material.id)
            val target = scene.selectedObject()
            if (target != null && title.contains("FACE")) {
                val selection = meshSelection.snapshot()?.takeIf { it.mode == MeshSelectionMode.FACE }
                val face = selection?.faceIndex
                if (face != null) {
                    var slot = target.materialSlots.indexOf(material.id)
                    if (slot < 0) {
                        scene.addMaterialSlot(target.id, material.id)
                        slot = scene.getObject(target.id)?.materialSlots?.lastIndex ?: -1
                    }
                    if (slot >= 0) scene.assignMaterialToFaces(target.id, setOf(face), slot)
                }
            } else if (target != null) {
                val current = scene.getObject(target.id) ?: target
                if (current.materialSlots.isEmpty()) scene.addMaterialSlot(target.id, material.id)
                else scene.assignMaterialToSlot(target.id, current.activeMaterialSlotIndex, material.id)
                scene.applyActiveMaterialToObject(target.id)
            }
        }
        changed(ok, "Could not apply color")
    }

    private fun assetCategory(name: String): String = when {
        listOf("oak", "walnut", "pine", "mahogany", "birch").any { name.contains(it, true) } -> "Woods"
        listOf("iron", "steel", "aluminum", "gold", "copper", "chrome").any { name.contains(it, true) } -> "Metals"
        name.contains("glass", true) -> "Glass"
        listOf("plastic", "acrylic", "nylon", "pvc", "polycarbonate").any { name.contains(it, true) } -> "Plastics"
        listOf("cotton", "canvas", "denim", "leather", "velvet", "wool").any { name.contains(it, true) } -> "Fabric"
        listOf("granite", "marble", "slate", "concrete", "brick").any { name.contains(it, true) } -> "Stones"
        name.contains("paint", true) || name.contains("enamel", true) -> "Paints"
        else -> "Paints"
    }

    private fun stableAssetColor(name: String): Int = when {
        name.contains("oak", true) -> 0xFF98613B.toInt()
        name.contains("walnut", true) -> 0xFF593522.toInt()
        name.contains("steel", true) -> 0xFF87939D.toInt()
        name.contains("gold", true) -> 0xFFD6AE45.toInt()
        name.contains("canvas", true) -> 0xFFB9A98B.toInt()
        name.contains("granite", true) -> 0xFF65666A.toInt()
        name.contains("glass", true) -> 0xFF78B8CE.toInt()
        name.contains("gloss", true) -> 0xFFB64D54.toInt()
        else -> 0xFF477B9C.toInt()
    }

    private fun parseHexColor(label: String): Int? =
        Regex("#[0-9A-Fa-f]{6,8}").find(label)?.value?.let { runCatching { Color.parseColor(it) }.getOrNull() }

    private fun createTextureSwatch(name: String, baseColor: Int): Bitmap {
        val cacheKey = name + ":" + baseColor
        swatchBitmapCache[cacheKey]?.let { return it }
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val clip = Path().apply { addCircle(48f, 48f, 45f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        paint.shader = LinearGradient(8f, 8f, 88f, 88f,
            shadeColor(baseColor, 1.25f), shadeColor(baseColor, 0.55f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 96f, 96f, paint)
        paint.shader = null
        when (assetCategory(name)) {
            "Woods" -> {
                paint.color = 0x55402010; paint.strokeWidth = 2f
                for (y in 12..88 step 9) canvas.drawOval(RectF(3f, y.toFloat(), 93f, y + 4f), paint)
                paint.color = 0x44FFE0A0; paint.strokeWidth = 1f
                for (y in 18..84 step 13) canvas.drawLine(0f, y.toFloat(), 96f, y + 3f, paint)
            }
            "Metals" -> {
                paint.color = 0x66FFFFFF; paint.strokeWidth = 1f
                for (y in 8..92 step 4) canvas.drawLine(0f, y.toFloat(), 96f, y.toFloat(), paint)
            }
            "Fabrics" -> {
                paint.color = 0x55302010; paint.strokeWidth = 2f
                for (p in 8..92 step 8) {
                    canvas.drawLine(p.toFloat(), 0f, p.toFloat(), 96f, paint)
                    canvas.drawLine(0f, p.toFloat(), 96f, p.toFloat(), paint)
                }
            }
            "Stones" -> {
                val random = java.util.Random(name.hashCode().toLong())
                repeat(100) {
                    paint.color = if (random.nextBoolean()) 0x66FFFFFF else 0x66000000
                    canvas.drawCircle(random.nextInt(96).toFloat(), random.nextInt(96).toFloat(),
                        0.7f + random.nextFloat() * 1.7f, paint)
                }
            }
            "Glass" -> {
                paint.color = 0x99FFFFFF.toInt()
                canvas.drawOval(RectF(18f, 8f, 58f, 28f), paint)
                paint.color = 0x55FFFFFF
                canvas.drawArc(RectF(12f, 12f, 84f, 84f), 200f, 115f, false, paint)
            }
            else -> {
                val random = java.util.Random(name.hashCode().toLong())
                paint.color = 0x22FFFFFF
                repeat(70) { canvas.drawCircle(random.nextInt(96).toFloat(), random.nextInt(96).toFloat(), 0.8f, paint) }
                if (name.contains("gloss", true)) {
                    paint.shader = RadialGradient(34f, 24f, 48f,
                        intArrayOf(0xBFFFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                    canvas.drawCircle(48f, 48f, 45f, paint)
                    paint.shader = null
                }
            }
        }
        paint.shader = RadialGradient(30f, 20f, 74f,
            intArrayOf(0x44FFFFFF, 0x00000000), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(48f, 48f, 45f, paint)
        paint.shader = null
        canvas.restore()
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f
        paint.color = 0x99FFFFFF.toInt()
        canvas.drawCircle(48f, 48f, 45f, paint)
        swatchBitmapCache[cacheKey] = bitmap
        return bitmap
    }

    private fun loadImportedTextureSwatch(uriText: String): Bitmap? = runCatching {
        val source = context.contentResolver.openInputStream(Uri.parse(uriText))?.use {
            BitmapFactory.decodeStream(it)
        } ?: return null
        val size = 96
        val scaled = Bitmap.createScaledBitmap(source, size, size, true)
        if (scaled !== source) source.recycle()
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.BitmapShader(scaled,
                android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(48f, 48f, 45f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = 0x99FFFFFF.toInt()
        canvas.drawCircle(48f, 48f, 45f, paint)
        output
    }.getOrNull()

    private fun shadeColor(color: Int, factor: Float): Int = Color.argb(
        Color.alpha(color),
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )

    private fun selectedMaterial(): PbrMaterial? =
        selectedMaterialId?.let { scene.getMaterial(it) } ?: scene.allMaterials().firstOrNull()

    private fun textureColorsPanel() {
        addHint("Texture Colors  •  choose a swatch to apply it to the selected material")
        val body = activeBody ?: return
        val colors = listOf(0xFF1E1E1E.toInt(), 0xFF777777.toInt(), 0xFFEEEEEE.toInt(),
            0xFF8B4513.toInt(), 0xFFD2691E.toInt(), 0xFFFFD700.toInt(), 0xFFB0C4DE.toInt(),
            0xFF4682B4.toInt(), 0xFF2E8B57.toInt(), 0xFF8B0000.toInt(), 0xFF800080.toInt(), 0xFFFF69B4.toInt(),
            0xFF00BCD4.toInt(), 0xFF4CAF50.toInt(), 0xFFFF9800.toInt(), 0xFF3F51B5.toInt())
        addColorGrid(body, "DEFAULT PALETTE", colors, false)
        val custom = loadCustomColors()
        if (custom.isNotEmpty()) addColorGrid(body, "SAVED CUSTOM COLORS", custom, true)
        actionRow("Add Custom Color") { showCustomColorDialog() }
        actionRow("Delete Selected Custom Color") { deleteSelectedCustomColor() }
    }

    private fun activeMaterial(): PbrMaterial? {
        val item = scene.selectedObject()
        val id = item?.materialSlots?.getOrNull(item.activeMaterialSlotIndex)
        return id?.let { scene.getMaterial(it) } ?: selectedMaterial()
    }

    private fun createMaterial() {
        val input = EditText(context).apply {
            hint = "Material name"
            setSingleLine(true)
            setText("Material " + (scene.allMaterials().size + 1))
        }
        AlertDialog.Builder(context).setTitle("Create Material").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                val material = PbrMaterial(name = name)
                val ok = scene.addMaterial(material)
                if (ok) selectedMaterialId = material.id
                changed(ok, "Name is empty or already used")
            }.show()
    }

    private fun renameMaterial(material: PbrMaterial) {
        val input = EditText(context).apply { setSingleLine(true); setText(material.name) }
        AlertDialog.Builder(context).setTitle("Rename Material").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                changed(scene.updateMaterial(material.copy(name = input.text.toString().trim())),
                    "Could not rename material")
            }.show()
    }

    private fun chooseMaterial(onChosen: (String) -> Unit) {
        val materials = scene.allMaterials()
        if (materials.isEmpty()) {
            Toast.makeText(context, "Create a material first", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(context).setTitle("Choose Material")
            .setItems(materials.map { it.name }.toTypedArray()) { _, which ->
                selectedMaterialId = materials[which].id
                onChosen(materials[which].id)
            }.show()
    }

    private fun editColor(material: PbrMaterial) {
        val input = EditText(context).apply {
            hint = "#AARRGGBB"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setText(String.format("#%08X", material.baseColor))
        }
        AlertDialog.Builder(context).setTitle("Base Color").setMessage("Enter #AARRGGBB or #RRGGBB")
            .setView(input).setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val color = runCatching { Color.parseColor(input.text.toString().trim()) }.getOrNull()
                if (color == null) {
                    Toast.makeText(context, "Invalid color value", Toast.LENGTH_SHORT).show()
                } else updateMaterial(material.copy(baseColor = color))
            }.show()
    }

    private fun pbrPropertyRow(label: String, value: Float, min: Float, max: Float, onValue: (Float) -> Unit) {
        val body = activeBody ?: return
        val valueLabel = TextView(context).apply {
            text = label + "  •  " + String.format("%.2f", value)
            setTextColor(Color.rgb(205, 216, 232))
            textSize = 9f
            setPadding(dp(4), dp(4), dp(4), 0)
        }
        body.addView(valueLabel, LayoutParams(-1, dp(18)))
        body.addView(SeekBar(context).apply {
            this.max = 1000
            progress = (((value - min) / (max - min)) * 1000f).toInt().coerceIn(0, 1000)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val next = min + (max - min) * (progress / 1000f)
                    valueLabel.text = label + "  •  " + String.format("%.2f", next)
                    onValue(next)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }, LayoutParams(-1, dp(32)))
    }

    private fun previewPbr(material: PbrMaterial) {
        if (pbrEditMaterialId != material.id) {
            pbrEditOriginal = scene.getMaterial(material.id) ?: material
            pbrEditMaterialId = material.id
        }
        pbrWorkingMaterial = material
        if (scene.updateMaterial(material)) {
            scene.refreshMaterialColorForMaterial(material.id)
            val target = scene.selectedObject()
            if (target != null) {
                val current = scene.getObject(target.id) ?: target
                if (current.materialSlots.isEmpty()) scene.addMaterialSlot(target.id, material.id)
                else if (current.materialSlots.getOrNull(current.activeMaterialSlotIndex) == material.id) {
                    scene.applyActiveMaterialToObject(target.id)
                }
            }
            onChanged()
        }
    }

    private fun applyPbrChanges() {
        val working = pbrWorkingMaterial
        if (working != null) {
            scene.updateMaterial(working)
            scene.refreshMaterialColorForMaterial(working.id)
        }
        pbrEditOriginal = null
        pbrEditMaterialId = null
        pbrWorkingMaterial = null
        refresh()
        onChanged()
    }

    private fun cancelPbrChanges() {
        val original = pbrEditOriginal
        if (original != null) {
            scene.updateMaterial(original)
            scene.refreshMaterialColorForMaterial(original.id)
            val target = scene.selectedObject()
            if (target != null && target.materialSlots.getOrNull(target.activeMaterialSlotIndex) == original.id) {
                scene.applyActiveMaterialToObject(target.id)
            }
        }
        pbrEditOriginal = null
        pbrEditMaterialId = null
        pbrWorkingMaterial = null
        refresh()
        onChanged()
    }

    private fun propertyRow(
        label: String,
        value: Float,
        min: Float,
        max: Float,
        onApply: (Float) -> Unit
    ) {
        val body = activeBody ?: return
        body.addView(TextView(context).apply {
            text = label + "  •  " + String.format("%.2f", value)
            setTextColor(Color.rgb(205, 216, 232)); textSize = 9f
            setPadding(dp(4), dp(4), dp(4), 0)
        }, LayoutParams(-1, dp(18)))
        body.addView(SeekBar(context).apply {
            this.max = 1000
            progress = (((value - min) / (max - min)) * 1000f).toInt().coerceIn(0, 1000)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = Unit
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    onApply(min + (max - min) * ((seekBar?.progress ?: 0) / 1000f))
                }
            })
        }, LayoutParams(-1, dp(30)))
    }

    private fun updateMaterial(material: PbrMaterial) {
        val ok = scene.updateMaterial(material)
        if (ok) {
            scene.refreshMaterialColorForMaterial(material.id)
            val selected = scene.selectedObject()
            if (selected != null && selected.type in setOf(
                    com.crafts3d.ph.scene.SceneObjectType.SHAPE,
                    com.crafts3d.ph.scene.SceneObjectType.OBJECT,
                    com.crafts3d.ph.scene.SceneObjectType.CHARACTER
                )) {
                val current = scene.getObject(selected.id) ?: selected
                if (current.materialSlots.isEmpty()) scene.addMaterialSlot(selected.id, material.id)
                else if (current.materialSlots.getOrNull(current.activeMaterialSlotIndex) != material.id) {
                    scene.assignMaterialToSlot(selected.id, current.activeMaterialSlotIndex, material.id)
                }
                scene.applyActiveMaterialToObject(selected.id)
            }
        }
        changed(ok, "Invalid material values")
    }

    private fun changed(ok: Boolean, error: String) {
        if (!ok) Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
        refresh()
        onChanged()
    }

    private fun addSection(title: String, build: () -> Unit) {
        val section = LinearLayout(context).apply {
            orientation = VERTICAL
            background = roundedBackground(Color.argb(175, 27, 39, 58), 9)
        }
        val header = TextView(context).apply {
            text = "▾  " + title
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(10), dp(11), dp(8), dp(11))
            isClickable = true
            isFocusable = true
        }
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(12), 0, dp(8), dp(8))
        }
        header.setOnClickListener {
            val opening = body.visibility != View.VISIBLE
            body.visibility = if (opening) View.VISIBLE else View.GONE
            header.text = (if (opening) "▾  " else "▸  ") + title
        }
        section.addView(header)
        section.addView(body)
        contentColumn.addView(section, LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        val previous = activeBody
        activeBody = body
        build()
        activeBody = previous
    }

    private var activeBody: LinearLayout? = null

    private fun addViewToActiveBody(view: View) {
        (activeBody ?: return).addView(view, LayoutParams(-1, -2))
    }

    private fun actionRow(label: String, action: () -> Unit) {
        val body = activeBody ?: return
        body.addView(TextView(context).apply {
            text = "•  " + label
            setTextColor(Color.rgb(205, 216, 232))
            textSize = 11f
            setPadding(dp(6), dp(8), dp(4), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }, LayoutParams(-1, -2))
    }

    private fun addHint(message: String) {
        (activeBody ?: return).addView(TextView(context).apply {
            text = message
            setTextColor(Color.rgb(150, 170, 195))
            textSize = 10f
            setPadding(dp(6), dp(6), dp(4), dp(8))
        }, LayoutParams(-1, -2))
    }

    private fun setContentExpanded(expanded: Boolean) {
        contentExpanded = expanded
        contentScroll.visibility = if (expanded) View.VISIBLE else View.GONE
        collapseLabel.text = if (expanded) "⌃" else "⌄"
    }

    private fun roundedBackground(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.argb(95, 133, 157, 190))
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
