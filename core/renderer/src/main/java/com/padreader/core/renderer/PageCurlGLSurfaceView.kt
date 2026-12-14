package com.padreader.core.renderer

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class PageCurlGLSurfaceView(context: Context) : GLSurfaceView(context) {
    private val curlRenderer = PageCurlGlRenderer()

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(curlRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun updatePages(frontBitmap: Bitmap, backBitmap: Bitmap) {
        queueEvent { curlRenderer.setBitmaps(frontBitmap, backBitmap); requestRender() }
    }

    fun setCurlState(originX: Float, originY: Float, normalX: Float, normalY: Float, radius: Float) {
        curlRenderer.updateCurl(originX, originY, normalX, normalY, radius)
        requestRender()
    }
}

private class PageCurlGlRenderer : GLSurfaceView.Renderer {
    private var program = 0
    private var frontTex = 0
    private var backTex = 0
    private var pendingFront: Bitmap? = null
    private var pendingBack: Bitmap? = null
    private val mvpMatrix = FloatArray(16)
    private var widthPx = 1f
    private var heightPx = 1f

    @Volatile private var curlOriginX = 0f
    @Volatile private var curlOriginY = 0f
    @Volatile private var curlNormalX = -1f
    @Volatile private var curlNormalY = 0f
    @Volatile private var curlRadius = 90f

    private val gridCols = 40
    private val gridRows = 40
    private lateinit var vertexBuffer: FloatBuffer
    private lateinit var indexBuffer: java.nio.ShortBuffer
    private var indexCount = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        buildGridMesh()
        frontTex = createTexture()
        backTex = createTexture()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
        widthPx = width.toFloat().coerceAtLeast(1f)
        heightPx = height.toFloat().coerceAtLeast(1f)
        val proj = FloatArray(16); val view = FloatArray(16)
        Matrix.orthoM(proj, 0, 0f, widthPx, heightPx, 0f, -1000f, 1000f)
        Matrix.setLookAtM(view, 0, 0f, 0f, 600f, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(mvpMatrix, 0, proj, 0, view, 0)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        pendingFront?.let { uploadTexture(frontTex, it); pendingFront = null }
        pendingBack?.let { uploadTexture(backTex, it); pendingBack = null }

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uMvpMatrix"), 1, false, mvpMatrix, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uPageSize"), widthPx, heightPx)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uCurlOrigin"), curlOriginX, curlOriginY)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uCurlNormal"), curlNormalX, curlNormalY)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uRadius"), curlRadius)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, backTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uTexture"), 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uEnableCurl"), 0f)
        drawMesh()

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, frontTex)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uEnableCurl"), 1f)
        drawMesh()
    }

    fun setBitmaps(front: Bitmap, back: Bitmap) { pendingFront = front; pendingBack = back }
    fun updateCurl(ox: Float, oy: Float, nx: Float, ny: Float, r: Float) {
        curlOriginX = ox; curlOriginY = oy; curlNormalX = nx; curlNormalY = ny; curlRadius = r.coerceAtLeast(20f)
    }

    private fun drawMesh() {
        vertexBuffer.position(0); GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, vertexBuffer)
        vertexBuffer.position(2); GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, vertexBuffer)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, indexBuffer)
    }

    private fun buildGridMesh() {
        val verts = FloatArray((gridCols + 1) * (gridRows + 1) * 4)
        var vIdx = 0
        for (r in 0..gridRows) {
            val v = r.toFloat() / gridRows
            for (c in 0..gridCols) {
                val u = c.toFloat() / gridCols
                verts[vIdx++] = u; verts[vIdx++] = v; verts[vIdx++] = u; verts[vIdx++] = v
            }
        }
        val indices = ShortArray(gridCols * gridRows * 6)
        var iIdx = 0
        for (r in 0 until gridRows) {
            for (c in 0 until gridCols) {
                val tl = (r * (gridCols + 1) + c).toShort()
                val tr = (tl + 1).toShort()
                val bl = ((r + 1) * (gridCols + 1) + c).toShort()
                val br = (bl + 1).toShort()
                indices[iIdx++] = tl; indices[iIdx++] = bl; indices[iIdx++] = tr
                indices[iIdx++] = tr; indices[iIdx++] = bl; indices[iIdx++] = br
            }
        }
        indexCount = indices.size
        vertexBuffer = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(verts); position(0) }
        indexBuffer = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(indices); position(0) }
    }

    private fun createTexture(): Int {
        val ids = IntArray(1); GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        return ids[0]
    }

    private fun uploadTexture(texId: Int, bmp: Bitmap) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = GLES30.glCreateShader(GLES30.GL_VERTEX_SHADER).also { GLES30.glShaderSource(it, vs); GLES30.glCompileShader(it) }
        val f = GLES30.glCreateShader(GLES30.GL_FRAGMENT_SHADER).also { GLES30.glShaderSource(it, fs); GLES30.glCompileShader(it) }
        return GLES30.glCreateProgram().also { GLES30.glAttachShader(it, v); GLES30.glAttachShader(it, f); GLES30.glLinkProgram(it) }
    }

    companion object {
        private const val VERTEX_SHADER = """
            #version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aTexCoord;
            uniform mat4 uMvpMatrix;
            uniform vec2 uPageSize;
            uniform vec2 uCurlOrigin;
            uniform vec2 uCurlNormal;
            uniform float uRadius;
            uniform float uEnableCurl;
            out vec2 vTexCoord;
            out float vShadow;
            const float PI = 3.14159265;
            void main() {
                vec2 pos = aPos * uPageSize;
                vec3 finalPos = vec3(pos, 0.0);
                vShadow = 1.0;
                if (uEnableCurl > 0.5) {
                    float d = dot(pos - uCurlOrigin, uCurlNormal);
                    if (d > 0.0) {
                        float theta = d / uRadius;
                        if (theta < PI) {
                            finalPos.xy = pos - uCurlNormal * (d - uRadius * sin(theta));
                            finalPos.z = uRadius * (1.0 - cos(theta));
                            vShadow = 0.84 + 0.16 * cos(theta);
                        } else {
                            float backDist = d - PI * uRadius;
                            finalPos.xy = pos - uCurlNormal * (d + backDist);
                            finalPos.z = 2.0 * uRadius;
                            vShadow = 0.72;
                        }
                    }
                }
                vTexCoord = aTexCoord;
                gl_Position = uMvpMatrix * vec4(finalPos, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            #version 300 es
            precision mediump float;
            uniform sampler2D uTexture;
            in vec2 vTexCoord;
            in float vShadow;
            out vec4 fragColor;
            void main() {
                vec4 c = texture(uTexture, vTexCoord);
                fragColor = vec4(c.rgb * vShadow, c.a);
            }
        """
    }
}
