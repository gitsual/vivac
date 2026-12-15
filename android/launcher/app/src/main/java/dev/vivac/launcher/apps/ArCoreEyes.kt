package dev.vivac.launcher.apps

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import dev.vivac.launcher.airpods.Pose
import dev.vivac.launcher.airpods.Spot
import kotlin.math.hypot

/** How often the phone's position is read: plenty for a walk, and light on the battery. */
private const val EVERY_MS = 100L

/**
 * The phone's position in the room from Google's AR runtime (the camera and the motion sensors together).
 * Nothing is drawn: the camera picture goes to a texture no one looks at, in a graphics context of its own, on
 * a thread of its own, for as long as an AirPod is being placed.
 */
class ArCoreEyes(private val context: Context) : Eyes {
    @Volatile private var open = false
    private var thread: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    override fun open(on: (Pose) -> Unit): String? {
        close()
        val session = try {
            Session(context)
        } catch (missing: Throwable) {
            return "Este teléfono no tiene los servicios de realidad aumentada de Google, que hacen falta para situar."
        }
        open = true
        thread = Thread({ follow(session, on) }, "vivac-airpods-eyes").also { it.start() }
        return null
    }

    override fun close() {
        open = false
        thread?.join(2_000)
        thread = null
    }

    private fun follow(session: Session, on: (Pose) -> Unit) {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var gl: EGLContext = EGL14.EGL_NO_CONTEXT
        try {
            EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1)
            val configs = arrayOfNulls<EGLConfig>(1)
            val wanted = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, IntArray(1), 0)
            gl = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            EGL14.eglMakeCurrent(display, surface, surface, gl)
            val texture = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture[0])
            session.configure(Config(session).apply {
                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                focusMode = Config.FocusMode.AUTO
                lightEstimationMode = Config.LightEstimationMode.DISABLED
                planeFindingMode = Config.PlaneFindingMode.DISABLED
            })
            session.setCameraTextureName(texture[0])
            session.resume()
            while (open) {
                val camera = session.update().camera
                if (camera.trackingState == TrackingState.TRACKING) {
                    val pose = camera.displayOrientedPose
                    // Where the phone points along the floor: out of its back when held upright, out of its
                    // top edge when held flat; the two together cover every way of holding it.
                    val back = pose.zAxis
                    val top = pose.yAxis
                    val fx = (top[0] - back[0]).toDouble()
                    val fz = (top[2] - back[2]).toDouble()
                    val length = hypot(fx, fz).coerceAtLeast(1e-6)
                    val now = Pose(Spot(pose.tx().toDouble(), pose.ty().toDouble(), pose.tz().toDouble()), fx / length, fz / length)
                    main.post { if (open) on(now) }
                }
                Thread.sleep(EVERY_MS)
            }
        } catch (gone: Throwable) {
            // The camera was taken away or the runtime gave up: placing simply stops getting poses.
        } finally {
            runCatching { session.pause() }
            runCatching { session.close() }
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (gl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, gl)
        }
    }
}
