package com.crafts3d.ph.engine

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.crafts3d.ph.scene.SceneManager
import com.crafts3d.ph.scene.SceneObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

enum class TransformMode { SELECT, MOVE, ROTATE, SCALE }

class Renderer3D(
    private val camera: Camera3D,
    private val scene: SceneManager
) : GLSurfaceView.Renderer {
    @Volatile private var transformMode = TransformMode.SELECT
    @Volatile private var globalAxis = true
    private var program = 0
    private var positionLocation = 0
    private var colorLocation = 0
    private var mvpLocation = 0
    private lateinit var gridPositions: FloatBuffer
    private lateinit var gridColors: FloatBuffer
    private lateinit var cubePositions: FloatBuffer
    private lateinit var cubeColors: FloatBuffer
    private lateinit var gizmoPositions: FloatBuffer
    private lateinit var gizmoColors: FloatBuffer
    private lateinit var rotatePositions: FloatBuffer
    private lateinit var rotateColors: FloatBuffer
    private lateinit var scalePositions: FloatBuffer
    private lateinit var scaleColors: FloatBuffer
    private lateinit var selectionPositions: FloatBuffer
    private lateinit var selectionColors: FloatBuffer
    private var gridVertexCount = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val viewProjection = FloatArray(16)
    private val mvp = FloatArray(16)
    private val model = FloatArray(16)
    private var viewportWidth = 1
    private var viewportHeight = 1

    fun setTransformMode(mode: TransformMode) { transformMode = mode }
    fun setGlobalAxis(enabled: Boolean) { globalAxis = enabled }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.035f, 0.047f, 0.067f, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionLocation = GLES30.glGetAttribLocation(program, "aPosition")
        colorLocation = GLES30.glGetAttribLocation(program, "aColor")
        mvpLocation = GLES30.glGetUniformLocation(program, "uMvp")
        buildGrid()
        buildCube()
        buildGizmo()
        buildSelectionOutline()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
        Matrix.perspectiveM(projection, 0, 45f, viewportWidth.toFloat() / viewportHeight, 0.1f, 100f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val state = camera.snapshot()
        val yaw = Math.toRadians(state.yaw.toDouble())
        val pitch = Math.toRadians(state.pitch.toDouble())
        val horizontal = state.distance * cos(pitch).toFloat()
        val eyeX = state.targetX + horizontal * sin(yaw).toFloat()
        val eyeY = state.targetY + state.distance * sin(pitch).toFloat()
        val eyeZ = state.targetZ + horizontal * cos(yaw).toFloat()
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, state.targetX, state.targetY, state.targetZ, 0f, 1f, 0f)
        Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)

        GLES30.glUseProgram(program)
        Matrix.setIdentityM(model, 0)
        setMvp(model)
        drawGeometry(gridPositions, gridColors, gridVertexCount, GLES30.GL_LINES)

        val selected = scene.selectedObject()
        scene.allObjects().filter { it.visible }.forEach { item ->
            drawSceneObject(item)
        }
        if (selected != null) drawGizmo(selected)
    }

    private fun drawSceneObject(item: SceneObject) {
        val t = item.transform
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, t.position.x, t.position.y, t.position.z)
        Matrix.rotateM(model, 0, t.rotation.x, 1f, 0f, 0f)
        Matrix.rotateM(model, 0, t.rotation.y, 0f, 1f, 0f)
        Matrix.rotateM(model, 0, t.rotation.z, 0f, 0f, 1f)
        Matrix.scaleM(model, 0, t.scale.x, t.scale.y, t.scale.z)
        setMvp(model)
        drawGeometry(cubePositions, cubeColors, 36, GLES30.GL_TRIANGLES)
        if (scene.selectedObjectId() == item.id) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            drawGeometry(selectionPositions, selectionColors, 24, GLES30.GL_LINES)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }
    }

    private fun drawGizmo(item: SceneObject) {
        if (transformMode == TransformMode.SELECT) return
        val p = item.transform.position
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, p.x, p.y, p.z)
        if (!globalAxis) {
            Matrix.rotateM(model, 0, item.transform.rotation.x, 1f, 0f, 0f)
            Matrix.rotateM(model, 0, item.transform.rotation.y, 0f, 1f, 0f)
            Matrix.rotateM(model, 0, item.transform.rotation.z, 0f, 0f, 1f)
        }
        val gizmoSize = (camera.snapshot().distance * 0.24f).coerceIn(0.7f, 6f)
        Matrix.scaleM(model, 0, gizmoSize, gizmoSize, gizmoSize)
        setMvp(model)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        when (transformMode) {
            TransformMode.MOVE -> drawGeometry(gizmoPositions, gizmoColors, gizmoPositions.limit() / 3, GLES30.GL_LINES)
            TransformMode.ROTATE -> drawGeometry(rotatePositions, rotateColors, rotatePositions.limit() / 3, GLES30.GL_LINES)
            TransformMode.SCALE -> drawGeometry(scalePositions, scaleColors, scalePositions.limit() / 3, GLES30.GL_LINES)
            TransformMode.SELECT -> Unit
        }
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun setMvp(modelMatrix: FloatArray) {
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(mvpLocation, 1, false, mvp, 0)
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
        addLine(positions, colors, 0f, 0f, 0f, 0f, 5f, 0f, 0.30f, 0.52f, 1f)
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
        val p = ArrayList<Float>()
        val c = ArrayList<Float>()
        // Main XYZ shafts and arrow tips, matching the familiar 3D-editor axis convention.
        addLine(p, c, 0f, 0f, 0f, 1.8f, 0f, 0f, 1f, 0.22f, 0.22f)
        addLine(p, c, 1.8f, 0f, 0f, 1.52f, 0.14f, 0f, 1f, 0.22f, 0.22f)
        addLine(p, c, 1.8f, 0f, 0f, 1.52f, -0.14f, 0f, 1f, 0.22f, 0.22f)
        addLine(p, c, 0f, 0f, 0f, 0f, 1.8f, 0f, 0.25f, 1f, 0.42f)
        addLine(p, c, 0f, 1.8f, 0f, 0.14f, 1.52f, 0f, 0.25f, 1f, 0.42f)
        addLine(p, c, 0f, 1.8f, 0f, -0.14f, 1.52f, 0f, 0.25f, 1f, 0.42f)
        addLine(p, c, 0f, 0f, 0f, 0f, 0f, 1.8f, 0.28f, 0.55f, 1f)
        addLine(p, c, 0f, 0f, 1.8f, 0.14f, 0f, 1.52f, 0.28f, 0.55f, 1f)
        addLine(p, c, 0f, 0f, 1.8f, -0.14f, 0f, 1.52f, 0.28f, 0.55f, 1f)
        addHubCircle(p, c, 0.13f, 1f, 0.88f, 0.28f)
        gizmoPositions = floatBuffer(p.toFloatArray())
        gizmoColors = floatBuffer(c.toFloatArray())

        val rp = ArrayList<Float>()
        val rc = ArrayList<Float>()
        val segments = 48
        for (i in 0 until segments) {
            val a = (i.toDouble() * 2.0 * Math.PI / segments).toFloat()
            val b = ((i + 1).toDouble() * 2.0 * Math.PI / segments).toFloat()
            val x1 = cos(a) * 1.35f; val y1 = sin(a) * 1.35f
            val x2 = cos(b) * 1.35f; val y2 = sin(b) * 1.35f
            addLine(rp, rc, 0f, y1, x1, 0f, y2, x2, 1f, 0.28f, 0.28f)
            addLine(rp, rc, x1, 0f, y1, x2, 0f, y2, 0.28f, 1f, 0.42f)
            addLine(rp, rc, x1, y1, 0f, x2, y2, 0f, 0.30f, 0.58f, 1f)
        }
        addHubCircle(rp, rc, 0.13f, 1f, 0.88f, 0.28f)
        rotatePositions = floatBuffer(rp.toFloatArray())
        rotateColors = floatBuffer(rc.toFloatArray())

        val sp = ArrayList<Float>()
        val sc = ArrayList<Float>()
        addLine(sp, sc, 0f, 0f, 0f, 1.8f, 0f, 0f, 1f, 0.22f, 0.22f)
        addLine(sp, sc, 0f, 0f, 0f, 0f, 1.8f, 0f, 0.25f, 1f, 0.42f)
        addLine(sp, sc, 0f, 0f, 0f, 0f, 0f, 1.8f, 0.28f, 0.55f, 1f)
        addLine(sp, sc, 1.65f, -0.15f, 0f, 1.95f, 0.15f, 0f, 1f, 0.22f, 0.22f)
        addLine(sp, sc, -0.15f, 1.65f, 0f, 0.15f, 1.95f, 0f, 0.25f, 1f, 0.42f)
        addLine(sp, sc, -0.15f, 0f, 1.65f, 0.15f, 0f, 1.95f, 0.28f, 0.55f, 1f)
        addHubCircle(sp, sc, 0.13f, 1f, 0.88f, 0.28f)
        scalePositions = floatBuffer(sp.toFloatArray())
        scaleColors = floatBuffer(sc.toFloatArray())
    }

    private fun buildSelectionOutline() {
        val p = ArrayList<Float>()
        val c = ArrayList<Float>()
        val lo = -1.035f
        val hi = 1.035f
        val color = floatArrayOf(1f, 0.78f, 0.18f)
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

    private fun addHubCircle(
        positions: MutableList<Float>, colors: MutableList<Float>,
        radius: Float, red: Float, green: Float, blue: Float
    ) {
        val segments = 20
        for (i in 0 until segments) {
            val a = i * 2.0 * Math.PI / segments
            val b = (i + 1) * 2.0 * Math.PI / segments
            addLine(
                positions, colors,
                (kotlin.math.cos(a) * radius).toFloat(), (kotlin.math.sin(a) * radius).toFloat(), 0f,
                (kotlin.math.cos(b) * radius).toFloat(), (kotlin.math.sin(b) * radius).toFloat(), 0f,
                red, green, blue
            )
        }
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
        private const val VERTEX_SHADER = """#version 300 es
            in vec3 aPosition;
            in vec3 aColor;
            uniform mat4 uMvp;
            out vec3 vColor;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vColor = aColor;
            }
        """
        private const val FRAGMENT_SHADER = """#version 300 es
            precision mediump float;
            in vec3 vColor;
            out vec4 fragColor;
            void main() {
                fragColor = vec4(vColor, 1.0);
            }
        """
    }
}
