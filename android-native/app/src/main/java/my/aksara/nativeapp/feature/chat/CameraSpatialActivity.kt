package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.DepthPoint
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sqrt

internal object CameraSpatialMath {
    fun distance(a: FloatArray,b: FloatArray): Float {
        require(a.size >= 3 && b.size >= 3)
        val dx = a[0]-b[0]; val dy = a[1]-b[1]; val dz = a[2]-b[2]
        return sqrt(dx*dx+dy*dy+dz*dz)
    }
}

/** Optional ARCore screen. CameraX is closed before entry; no cloud anchors or recording. */
class CameraSpatialActivity : Activity(), GLSurfaceView.Renderer {
    private lateinit var surface: GLSurfaceView
    private lateinit var label: TextView
    private var session: Session? = null
    private var resumed = false
    private var installRequested = false
    private var depthSupported = false
    private var first: Anchor? = null
    private var second: Anchor? = null
    private var texture = 0
    private var program = 0
    private var width = 1
    private var height = 1
    private var lastText = ""
    private val tap = AtomicReference<Pair<Float,Float>?>(null)
    private val vertices = floats(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f))
    private val uv = floats(FloatArray(8))
    private fun floats(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values); position(0) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        surface = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(this@CameraSpatialActivity)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_UP) { tap.set(event.x to event.y); true } else true
            }
        }
        label = TextView(this).apply {
            text = "Spatial"
            setTextColor(Color.WHITE); textSize = 18f
            gravity = Gravity.CENTER
            setPadding(12,12,12,12)
            setBackgroundColor(0x99000000.toInt())
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(Button(this@CameraSpatialActivity).apply { text = "Tutup"; setOnClickListener { finish() } })
            addView(Button(this@CameraSpatialActivity).apply {
                text = "Reset"
                setOnClickListener { if (resumed) surface.queueEvent { clearAnchors() } }
            })
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surface,FrameLayout.LayoutParams(-1,-1))
            addView(label,FrameLayout.LayoutParams(-1,-2,Gravity.CENTER))
            addView(controls,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        })
    }
    private fun status(text: String) {
        if (text != lastText) { lastText = text; runOnUiThread { label.text = text } }
    }
    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            status("Camera permission is needed"); return
        }
        try {
            if (session == null) {
                val apk = ArCoreApk.getInstance()
                if (apk.checkAvailability(this).isUnsupported) { status("ARCore is not supported"); return }
                when (apk.requestInstall(this,!installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> { installRequested = true; return }
                    ArCoreApk.InstallStatus.INSTALLED -> Unit
                }
                val created = Session(this)
                try {
                    depthSupported = created.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                    created.configure(Config(created).apply {
                        depthMode = if (depthSupported) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
                        planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                    })
                    session = created
                } catch (failure: Exception) { created.close(); throw failure }
            }
            session?.resume()
            resumed = true
            surface.onResume()
        } catch (failure: Exception) {
            status("Spatial is unavailable")
            CameraVisionDiagnostics.recordHandled(this,"ARCore session",failure)
        } catch (failure: LinkageError) {
            status("ARCore is unavailable")
            CameraVisionDiagnostics.recordHandled(this,"ARCore library",failure)
        }
    }
    override fun onPause() {
        if (resumed) {
            surface.onPause()
            session?.pause()
            resumed = false
        }
        super.onPause()
    }
    override fun onDestroy() {
        clearAnchors()
        session?.close(); session = null
        super.onDestroy()
    }
    private fun clearAnchors() {
        first?.detach(); second?.detach()
        first = null; second = null; tap.set(null)
    }
    override fun onSurfaceCreated(gl: GL10?,config: EGLConfig?) {
        GLES20.glClearColor(0f,0f,0f,1f)
        val ids = IntArray(1)
        GLES20.glGenTextures(1,ids,0); texture = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE)
        program = GLES20.glCreateProgram()
        val vertex = shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 aPos; attribute vec2 aUv; varying vec2 vUv; void main(){gl_Position=vec4(aPos,0.,1.);vUv=aUv;}")
        val fragment = shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 vUv; uniform samplerExternalOES uTexture; void main(){gl_FragColor=texture2D(uTexture,vUv);}")
        GLES20.glAttachShader(program,vertex); GLES20.glAttachShader(program,fragment); GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vertex); GLES20.glDeleteShader(fragment)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,linked,0)
        if (linked[0] != GLES20.GL_TRUE) { GLES20.glDeleteProgram(program); program = 0; status("Spatial renderer failed") }
    }
    private fun shader(type: Int, source: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id,source); GLES20.glCompileShader(id)
        return id
    }
    override fun onSurfaceChanged(gl: GL10?,w: Int,h: Int) {
        width = w.coerceAtLeast(1); height = h.coerceAtLeast(1); GLES20.glViewport(0,0,w,h)
    }
    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val active = session ?: return
        if (program == 0 || texture == 0) return
        try {
            active.setCameraTextureName(texture)
            active.setDisplayGeometry(display?.rotation ?: 0,width,height)
            val frame = active.update()
            if (frame.timestamp != 0L) {
                vertices.position(0); uv.position(0)
                frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,vertices,Coordinates2d.TEXTURE_NORMALIZED,uv)
                vertices.position(0); uv.position(0)
                GLES20.glUseProgram(program)
                val p = GLES20.glGetAttribLocation(program,"aPos"); val t = GLES20.glGetAttribLocation(program,"aUv")
                GLES20.glVertexAttribPointer(p,2,GLES20.GL_FLOAT,false,0,vertices)
                GLES20.glVertexAttribPointer(t,2,GLES20.GL_FLOAT,false,0,uv)
                GLES20.glEnableVertexAttribArray(p); GLES20.glEnableVertexAttribArray(t)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
                GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"uTexture"),0)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
                GLES20.glDisableVertexAttribArray(p); GLES20.glDisableVertexAttribArray(t)
            }
            if (frame.camera.trackingState != TrackingState.TRACKING) { status("Tracking"); return }
            tap.getAndSet(null)?.let { (x,y) ->
                val hit = frame.hitTest(x,y).firstOrNull { result ->
                    val track = result.trackable
                    when (track) {
                        is Plane -> track.isPoseInPolygon(result.hitPose)
                        is DepthPoint -> depthSupported
                        is Point -> track.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL
                        else -> false
                    }
                }
                if (hit != null) {
                    if (first == null || second != null) { clearAnchors(); first = hit.createAnchor() }
                    else second = hit.createAnchor()
                }
            }
            val a = first; val b = second
            if (a != null && b != null && a.trackingState == TrackingState.TRACKING && b.trackingState == TrackingState.TRACKING) {
                status("≈ %.2f m".format(CameraSpatialMath.distance(a.pose.translation,b.pose.translation)))
            } else if (a != null) status("Titik kedua")
            else status(if (depthSupported) "Depth • Titik pertama" else "Plane • Titik pertama")
        } catch (failure: Exception) { status("Spatial tracking terputus") }
    }
}
