package com.dinsplayer.app.features.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.ViewConfiguration
import android.view.WindowManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Renders standard 2D video on a curved cinema screen inside a dark virtual theater room
 * with live ambient screen glow and floor reflection (single-eye or side-by-side stereo).
 */
internal class CinemaGLSurfaceView(context: Context) : GLSurfaceView(context) {

    private val renderer = CinemaRenderer()
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotationSensor: Sensor? =
        // Game rotation vector fuses gyro + accelerometer only. The magnetometer-based
        // rotation vector jumps near speakers, metal and TV stands, which looked like drift.
        sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    // Written on the main thread, read on the GL thread every frame.
    @Volatile
    private var currentMode: VrMode = VrMode.TOUCH
    @Volatile
    private var detached = false
    private var sensorRegistered = false
    private var isResumed = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var downTimeMs = 0L
    private var totalDragDist = 0f

    @Volatile
    private var touchYawDeg = 0f

    @Volatile
    private var touchPitchDeg = 0f

    @Volatile
    private var onSingleTapListener: (() -> Unit)? = null

    @Volatile
    private var onSurfaceCreatedCb: ((Surface) -> Unit)? = null

    @Volatile
    private var onSurfaceDestroyedCb: ((Surface) -> Unit)? = null

    private val sensorLock = Any()
    private val rawSensorMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val remappedSensorMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val baselineMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val currentSensorPose = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private var hasSensorBaseline = false
    private var pendingBaselineReset = true

    private val smoothedQuat = FloatArray(4)
    private var hasSmoothedQuat = false
    private var lastDisplayRotation = -1

    /**
     * Adaptive nlerp on the sensor thread: tiny movements are damped hard to remove gyro
     * jitter, fast head turns pass almost unfiltered so the view does not lag.
     */
    private fun smoothRotation(x: Float, y: Float, z: Float, w: Float) {
        val len = kotlin.math.sqrt(x * x + y * y + z * z + w * w)
        if (len < 1e-6f) return
        val nx = x / len
        val ny = y / len
        val nz = z / len
        val nw = w / len
        if (!hasSmoothedQuat) {
            smoothedQuat[0] = nx
            smoothedQuat[1] = ny
            smoothedQuat[2] = nz
            smoothedQuat[3] = nw
            hasSmoothedQuat = true
            return
        }
        var dot = smoothedQuat[0] * nx + smoothedQuat[1] * ny + smoothedQuat[2] * nz + smoothedQuat[3] * nw
        val sign = if (dot < 0f) -1f else 1f
        dot = abs(dot).coerceAtMost(1f)
        val angle = 2f * kotlin.math.acos(dot)
        val alpha = if (angle < 0.004f) 0.08f else (0.25f + angle * 3f).coerceAtMost(1f)
        var rx = smoothedQuat[0] + (nx * sign - smoothedQuat[0]) * alpha
        var ry = smoothedQuat[1] + (ny * sign - smoothedQuat[1]) * alpha
        var rz = smoothedQuat[2] + (nz * sign - smoothedQuat[2]) * alpha
        var rw = smoothedQuat[3] + (nw * sign - smoothedQuat[3]) * alpha
        val rl = kotlin.math.sqrt(rx * rx + ry * ry + rz * rz + rw * rw)
        if (rl < 1e-6f) return
        rx /= rl; ry /= rl; rz /= rl; rw /= rl
        smoothedQuat[0] = rx
        smoothedQuat[1] = ry
        smoothedQuat[2] = rz
        smoothedQuat[3] = rw
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR &&
                event.sensor.type != Sensor.TYPE_GAME_ROTATION_VECTOR
            ) return

            if (event.values.size < 3) return

            // Some devices report 5 values; getRotationMatrixFromVector only wants 3 or 4.
            val v = event.values
            val qx = v[0]
            val qy = v[1]
            val qz = v[2]
            val qw = if (v.size >= 4) v[3] else {
                kotlin.math.sqrt((1f - qx * qx - qy * qy - qz * qz).coerceAtLeast(0f))
            }
            smoothRotation(qx, qy, qz, qw)
            SensorManager.getRotationMatrixFromVector(rawSensorMatrix, smoothedQuat)

            val rotation = currentDisplayRotation()
            if (rotation != lastDisplayRotation) {
                // Axis remap changes with screen rotation, so the old baseline is meaningless.
                lastDisplayRotation = rotation
                synchronized(sensorLock) { pendingBaselineReset = true }
            }
            when (rotation) {
                Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(
                    rawSensorMatrix,
                    SensorManager.AXIS_Y,
                    SensorManager.AXIS_MINUS_X,
                    remappedSensorMatrix,
                )
                Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(
                    rawSensorMatrix,
                    SensorManager.AXIS_MINUS_X,
                    SensorManager.AXIS_MINUS_Y,
                    remappedSensorMatrix,
                )
                Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(
                    rawSensorMatrix,
                    SensorManager.AXIS_MINUS_Y,
                    SensorManager.AXIS_X,
                    remappedSensorMatrix,
                )
                else -> System.arraycopy(rawSensorMatrix, 0, remappedSensorMatrix, 0, 16)
            }

            synchronized(sensorLock) {
                if (pendingBaselineReset || !hasSensorBaseline) {
                    System.arraycopy(remappedSensorMatrix, 0, baselineMatrix, 0, 16)
                    hasSensorBaseline = true
                    pendingBaselineReset = false
                }
                System.arraycopy(remappedSensorMatrix, 0, currentSensorPose, 0, 16)
            }
            requestRender()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    init {
        setEGLContextClientVersion(2)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        // Keep the EGL context across pause so the video SurfaceTexture stays valid on resume
        // instead of going black until the player is handed a new surface.
        preserveEGLContextOnPause = true
    }

    fun applyCinemaMode(mode: VrMode) {
        val modeChanged = currentMode != mode
        currentMode = mode
        if (modeChanged && (mode == VrMode.MOTION || mode == VrMode.VR_SPLIT)) {
            recenterView()
        }
        updateSensorRegistration()
        requestRender()
    }

    fun updateVideoAspectRatio(width: Int, height: Int) {
        val targetAspect = clampCinemaAspectRatio(width, height)
        queueEvent {
            renderer.setAspectRatio(targetAspect)
            requestRender()
        }
    }

    fun recenterView() {
        touchYawDeg = 0f
        touchPitchDeg = 0f
        synchronized(sensorLock) {
            pendingBaselineReset = true
            hasSensorBaseline = false
        }
        requestRender()
    }

    fun setOnSingleTapListener(listener: (() -> Unit)?) {
        onSingleTapListener = listener
    }

    fun setVideoSurfaceCallback(
        onCreated: (Surface) -> Unit,
        onDestroyed: (Surface) -> Unit,
    ) {
        onSurfaceCreatedCb = onCreated
        onSurfaceDestroyedCb = onDestroyed
        renderer.currentVideoSurface()?.let { existing ->
            post { onCreated(existing) }
        }
    }

    override fun onResume() {
        super.onResume()
        isResumed = true
        updateSensorRegistration()
        requestRender()
    }

    override fun onPause() {
        isResumed = false
        unregisterSensor()
        super.onPause()
    }

    override fun onAttachedToWindow() {
        detached = false
        super.onAttachedToWindow()
        isResumed = true
        updateSensorRegistration()
    }

    override fun onDetachedFromWindow() {
        detached = true
        isResumed = false
        unregisterSensor()
        val activeSurface = renderer.currentVideoSurface()
        if (activeSurface != null) {
            onSurfaceDestroyedCb?.invoke(activeSurface)
        }
        renderer.releaseResources()
        super.onDetachedFromWindow()
    }

    override fun performClick(): Boolean {
        super.performClick()
        onSingleTapListener?.invoke()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                downTimeMs = System.currentTimeMillis()
                totalDragDist = 0f
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastX
                val dy = event.y - lastY
                lastX = event.x
                lastY = event.y
                totalDragDist += hypot(dx, dy)
                if (totalDragDist > touchSlop) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                val sensitivity = 0.16f
                val (clampedYaw, clampedPitch) = clampCinemaCameraAngles(
                    yawDeg = touchYawDeg - dx * sensitivity,
                    pitchDeg = touchPitchDeg - dy * sensitivity,
                )
                if (clampedYaw != touchYawDeg || clampedPitch != touchPitchDeg) {
                    touchYawDeg = clampedYaw
                    touchPitchDeg = clampedPitch
                    requestRender()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                val elapsed = System.currentTimeMillis() - downTimeMs
                if (totalDragDist < touchSlop && elapsed < 320L) {
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateSensorRegistration() {
        val wantsSensor = isResumed &&
            isAttachedToWindow &&
            (currentMode == VrMode.MOTION || currentMode == VrMode.VR_SPLIT)
        if (wantsSensor && !sensorRegistered && rotationSensor != null) {
            synchronized(sensorLock) {
                pendingBaselineReset = true
                hasSensorBaseline = false
            }
            hasSmoothedQuat = false
            lastDisplayRotation = -1
            sensorRegistered = sensorManager?.registerListener(
                sensorListener,
                rotationSensor,
                SensorManager.SENSOR_DELAY_GAME,
            ) == true
        } else if (!wantsSensor && sensorRegistered) {
            unregisterSensor()
        }
    }

    private fun unregisterSensor() {
        if (sensorRegistered) {
            sensorManager?.unregisterListener(sensorListener)
            sensorRegistered = false
        }
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation?.let { return it }
        }
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        return wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }

    private inner class CinemaRenderer : Renderer {
        private var aspectRatio = 16f / 9f
        private var viewportWidth = 1
        private var viewportHeight = 1

        private var oesTexId = 0
        @Volatile
        private var surfaceTexture: SurfaceTexture? = null
        @Volatile
        private var videoSurface: Surface? = null
        private val frameAvailable = AtomicBoolean(false)

        @Volatile
        private var released = false

        private val stMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
        private val projMatrix = FloatArray(16)
        private val viewMatrix = FloatArray(16)
        private val eyeViewMatrix = FloatArray(16)
        private val eyeTranslateMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)
        private val touchMatrix = FloatArray(16)
        private val sensorTransposed = FloatArray(16)
        private val sensorRelView = FloatArray(16)

        private var roomProgram = 0
        private var floorProgram = 0
        private var solidProgram = 0
        private var screenProgram = 0
        private var haloProgram = 0

        // Attribute/uniform lookups are string hashes in the driver; doing them per draw call
        // ran 5 meshes x 2 eyes x 60 fps on the GL thread for no reason.
        private var roomLocs: GlLocs? = null
        private var floorLocs: GlLocs? = null
        private var solidLocs: GlLocs? = null
        private var screenLocs: GlLocs? = null
        private var haloLocs: GlLocs? = null

        private lateinit var roomMesh: GlMesh
        private lateinit var floorMesh: GlMesh
        private lateinit var bezelMesh: GlMesh
        private lateinit var screenMesh: GlMesh
        private lateinit var haloMesh: GlMesh

        fun currentVideoSurface(): Surface? = videoSurface

        fun setAspectRatio(newAspect: Float) {
            if (abs(aspectRatio - newAspect) <= 0.01f) return
            aspectRatio = newAspect
            if (screenProgram != 0) {
                rebuildScreenMeshes()
            }
        }

        // Held while the GL thread touches the SurfaceTexture and while the main thread
        // releases it, so updateTexImage never runs against a released texture.
        private val surfaceLock = Any()

        fun releaseResources() {
            synchronized(surfaceLock) {
                released = true
                val st = surfaceTexture
                val s = videoSurface
                surfaceTexture = null
                videoSurface = null
                st?.setOnFrameAvailableListener(null)
                s?.release()
                st?.release()
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.018f, 0.024f, 0.038f, 1.0f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)

            roomProgram = linkProgram(ROOM_VERTEX_SHADER, ROOM_FRAGMENT_SHADER)
            floorProgram = linkProgram(FLOOR_VERTEX_SHADER, FLOOR_FRAGMENT_SHADER)
            solidProgram = linkProgram(SOLID_VERTEX_SHADER, SOLID_FRAGMENT_SHADER)
            screenProgram = linkProgram(OES_VERTEX_SHADER, SCREEN_OES_FRAGMENT_SHADER)
            haloProgram = linkProgram(OES_VERTEX_SHADER, HALO_OES_FRAGMENT_SHADER)
            roomLocs = if (roomProgram != 0) GlLocs(roomProgram) else null
            floorLocs = if (floorProgram != 0) GlLocs(floorProgram) else null
            solidLocs = if (solidProgram != 0) GlLocs(solidProgram) else null
            screenLocs = if (screenProgram != 0) GlLocs(screenProgram) else null
            haloLocs = if (haloProgram != 0) GlLocs(haloProgram) else null

            roomMesh = buildTheaterDomeMesh()
            floorMesh = buildTheaterFloorMesh()
            rebuildScreenMeshes()

            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            oesTexId = textures[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_LINEAR,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE,
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE,
            )

            val st = SurfaceTexture(oesTexId)
            st.setOnFrameAvailableListener {
                frameAvailable.set(true)
                requestRender()
            }
            val surface = Surface(st)
            var staleSurface: Surface? = null
            synchronized(surfaceLock) {
                if (detached) {
                    st.setOnFrameAvailableListener(null)
                    runCatching { surface.release() }
                    runCatching { st.release() }
                    return
                }
                // A recreated EGL context lands here again. The previous surface belongs to the
                // dead context; tell the player to drop it before it is released.
                staleSurface = videoSurface
                val staleTexture = surfaceTexture
                staleTexture?.setOnFrameAvailableListener(null)
                released = false
                surfaceTexture = st
                videoSurface = surface
                frameAvailable.set(false)
                runCatching { staleTexture?.release() }
            }
            val stale = staleSurface
            post {
                if (stale != null) {
                    onSurfaceDestroyedCb?.invoke(stale)
                    stale.release()
                }
                if (detached) {
                    synchronized(surfaceLock) {
                        if (videoSurface === surface) {
                            videoSurface = null
                            surfaceTexture = null
                            released = true
                        }
                    }
                    runCatching { st.setOnFrameAvailableListener(null) }
                    runCatching { surface.release() }
                    runCatching { st.release() }
                    return@post
                }
                onSurfaceCreatedCb?.invoke(surface)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewportWidth = width.coerceAtLeast(1)
            viewportHeight = height.coerceAtLeast(1)
            requestRender()
        }

        override fun onDrawFrame(gl: GL10?) {
            if (frameAvailable.compareAndSet(true, false)) {
                synchronized(surfaceLock) {
                    val st = surfaceTexture
                    if (!released && st != null) {
                        runCatching {
                            st.updateTexImage()
                            st.getTransformMatrix(stMatrix)
                        }
                    }
                }
            }

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            buildCameraViewMatrix()

            if (currentMode == VrMode.VR_SPLIT) {
                val halfW = (viewportWidth / 2).coerceAtLeast(1)
                val rightW = (viewportWidth - halfW).coerceAtLeast(1)
                val eyeAspect = halfW.toFloat() / viewportHeight.toFloat()
                Matrix.perspectiveM(projMatrix, 0, 66f, eyeAspect, 0.1f, 40f)

                GLES20.glViewport(0, 0, halfW, viewportHeight)
                renderEye(eyeOffsetX = 0.032f)

                GLES20.glViewport(halfW, 0, rightW, viewportHeight)
                renderEye(eyeOffsetX = -0.032f)
            } else {
                val aspect = viewportWidth.toFloat() / viewportHeight.toFloat()
                val fovY = if (aspect < 1f) 76f else 58f
                Matrix.perspectiveM(projMatrix, 0, fovY, aspect, 0.1f, 40f)

                GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
                renderEye(eyeOffsetX = 0f)
            }
        }

        private fun buildCameraViewMatrix() {
            Matrix.setIdentityM(touchMatrix, 0)
            Matrix.rotateM(touchMatrix, 0, touchPitchDeg, 1f, 0f, 0f)
            Matrix.rotateM(touchMatrix, 0, touchYawDeg, 0f, 1f, 0f)

            val sensorMode = currentMode == VrMode.MOTION || currentMode == VrMode.VR_SPLIT
            // hasSensorBaseline is reset under sensorLock by recenterView, so read it there too.
            var useSensor = false
            if (sensorMode) {
                synchronized(sensorLock) {
                    if (hasSensorBaseline) {
                        Matrix.transposeM(sensorTransposed, 0, currentSensorPose, 0)
                        Matrix.multiplyMM(sensorRelView, 0, sensorTransposed, 0, baselineMatrix, 0)
                        useSensor = true
                    }
                }
            }
            if (useSensor) {
                Matrix.multiplyMM(viewMatrix, 0, touchMatrix, 0, sensorRelView, 0)
            } else {
                System.arraycopy(touchMatrix, 0, viewMatrix, 0, 16)
            }
        }

        private fun renderEye(eyeOffsetX: Float) {
            if (eyeOffsetX != 0f) {
                Matrix.setIdentityM(eyeTranslateMatrix, 0)
                Matrix.translateM(eyeTranslateMatrix, 0, eyeOffsetX, 0f, 0f)
                Matrix.multiplyMM(eyeViewMatrix, 0, eyeTranslateMatrix, 0, viewMatrix, 0)
            } else {
                System.arraycopy(viewMatrix, 0, eyeViewMatrix, 0, 16)
            }
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, eyeViewMatrix, 0)

            // Draw opaque foreground screen + bezel first with depth writes so hardware
            // early-Z rejects every occluded pixel of the 5-tap OES halo and theater room.
            GLES20.glDepthMask(true)
            drawOesMesh(screenProgram, screenMesh)
            drawSolidMesh(bezelMesh, 0.045f, 0.060f, 0.095f, 1.0f)

            // Background room, floor, and translucent halo skip depth writes while testing Z.
            GLES20.glDepthMask(false)
            drawRoomDome()
            drawFloor()

            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawOesMesh(haloProgram, haloMesh)
            GLES20.glDisable(GLES20.GL_BLEND)

            // Must re-enable depth write before next frame's glClear(GL_DEPTH_BUFFER_BIT).
            GLES20.glDepthMask(true)
        }

        private fun drawRoomDome() {
            if (roomProgram == 0) return
            GLES20.glUseProgram(roomProgram)
            val l = roomLocs ?: return
            val aPos = l.aPos
            val uMvp = l.uMvp
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)

            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, roomMesh.vertexBuffer)
            GLES20.glDrawElements(
                GLES20.GL_TRIANGLES,
                roomMesh.indexCount,
                GLES20.GL_UNSIGNED_SHORT,
                roomMesh.indexBuffer,
            )
            GLES20.glDisableVertexAttribArray(aPos)
        }

        private fun drawFloor() {
            if (floorProgram == 0) return
            GLES20.glUseProgram(floorProgram)
            val l = floorLocs ?: return
            val aPos = l.aPos
            val uMvp = l.uMvp
            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)

            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, floorMesh.vertexBuffer)
            GLES20.glDrawElements(
                GLES20.GL_TRIANGLES,
                floorMesh.indexCount,
                GLES20.GL_UNSIGNED_SHORT,
                floorMesh.indexBuffer,
            )
            GLES20.glDisableVertexAttribArray(aPos)
        }

        private fun drawSolidMesh(mesh: GlMesh, r: Float, g: Float, b: Float, a: Float) {
            if (solidProgram == 0) return
            GLES20.glUseProgram(solidProgram)
            val l = solidLocs ?: return
            val aPos = l.aPos
            val uMvp = l.uMvp
            val uColor = l.uColor

            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
            GLES20.glUniform4f(uColor, r, g, b, a)

            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, mesh.vertexBuffer)
            GLES20.glDrawElements(
                GLES20.GL_TRIANGLES,
                mesh.indexCount,
                GLES20.GL_UNSIGNED_SHORT,
                mesh.indexBuffer,
            )
            GLES20.glDisableVertexAttribArray(aPos)
        }

        private fun drawOesMesh(program: Int, mesh: GlMesh) {
            if (program == 0 || oesTexId == 0) return
            GLES20.glUseProgram(program)
            val l = (if (program == haloProgram) haloLocs else screenLocs) ?: return
            val aPos = l.aPos
            val aTex = l.aTex
            val uMvp = l.uMvp
            val uTexMat = l.uTexMat
            val uTex = l.uTex

            GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(uTexMat, 1, false, stMatrix, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glUniform1i(uTex, 0)

            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, mesh.vertexBuffer)
            GLES20.glEnableVertexAttribArray(aTex)
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, mesh.uvBuffer)

            GLES20.glDrawElements(
                GLES20.GL_TRIANGLES,
                mesh.indexCount,
                GLES20.GL_UNSIGNED_SHORT,
                mesh.indexBuffer,
            )

            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aTex)
        }

        private fun rebuildScreenMeshes() {
            haloMesh = buildCurvedScreenMesh(
                aspectRatio = aspectRatio,
                radius = 4.34f,
                padWidthFactor = 1.24f,
                padHeightFactor = 1.32f,
            ).toGlMesh()
            bezelMesh = buildCurvedScreenMesh(
                aspectRatio = aspectRatio,
                radius = 4.24f,
                padWidthFactor = 1.022f,
                padHeightFactor = 1.036f,
            ).toGlMesh()
            screenMesh = buildCurvedScreenMesh(
                aspectRatio = aspectRatio,
                radius = 4.20f,
            ).toGlMesh()
        }
    }

    private class GlLocs(program: Int) {
        val aPos = GLES20.glGetAttribLocation(program, "aPosition")
        val aTex = GLES20.glGetAttribLocation(program, "aTexCoord")
        val uMvp = GLES20.glGetUniformLocation(program, "uMvpMatrix")
        val uTexMat = GLES20.glGetUniformLocation(program, "uTexMatrix")
        val uTex = GLES20.glGetUniformLocation(program, "sTexture")
        val uColor = GLES20.glGetUniformLocation(program, "uColor")
    }

    private class GlMesh(
        val vertexBuffer: FloatBuffer,
        val uvBuffer: FloatBuffer?,
        val indexBuffer: ShortBuffer,
        val indexCount: Int,
    )

    private fun CurvedScreenMesh.toGlMesh(): GlMesh = GlMesh(
        vertexBuffer = vertices.toFloatBuffer(),
        uvBuffer = uvs.toFloatBuffer(),
        indexBuffer = indices.toShortBuffer(),
        indexCount = indices.size,
    )

    private fun buildTheaterDomeMesh(
        radius: Float = 13f,
        slices: Int = 36,
        stacks: Int = 18,
    ): GlMesh {
        val verts = FloatArray((slices + 1) * (stacks + 1) * 3)
        var vIdx = 0
        for (iy in 0..stacks) {
            val phi = (iy.toDouble() / stacks - 0.5) * PI
            val cosPhi = cos(phi).toFloat()
            val sinPhi = sin(phi).toFloat()
            for (ix in 0..slices) {
                val theta = (ix.toDouble() / slices) * 2.0 * PI
                verts[vIdx++] = radius * cosPhi * sin(theta).toFloat()
                verts[vIdx++] = radius * sinPhi
                verts[vIdx++] = -radius * cosPhi * cos(theta).toFloat()
            }
        }
        val indices = ShortArray(slices * stacks * 6)
        var iIdx = 0
        val stride = slices + 1
        for (iy in 0 until stacks) {
            for (ix in 0 until slices) {
                val a = (iy * stride + ix).toShort()
                val b = (a + 1).toShort()
                val c = (a + stride).toShort()
                val d = (c + 1).toShort()
                indices[iIdx++] = a
                indices[iIdx++] = c
                indices[iIdx++] = b
                indices[iIdx++] = b
                indices[iIdx++] = c
                indices[iIdx++] = d
            }
        }
        return GlMesh(verts.toFloatBuffer(), null, indices.toShortBuffer(), indices.size)
    }

    private fun buildTheaterFloorMesh(): GlMesh {
        val y = -1.65f
        val verts = floatArrayOf(
            -7.5f, y, -6.5f,
            7.5f, y, -6.5f,
            -7.5f, y, 4.0f,
            7.5f, y, 4.0f,
        )
        val indices = shortArrayOf(0, 2, 1, 1, 2, 3)
        return GlMesh(verts.toFloatBuffer(), null, indices.toShortBuffer(), indices.size)
    }

    private fun FloatArray.toFloatBuffer(): FloatBuffer =
        ByteBuffer.allocateDirect(size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(this@toFloatBuffer)
                position(0)
            }

    private fun ShortArray.toShortBuffer(): ShortBuffer =
        ByteBuffer.allocateDirect(size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(this@toShortBuffer)
                position(0)
            }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            Log.w(TAG, "Shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun linkProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vs == 0 || fs == 0) {
            if (vs != 0) GLES20.glDeleteShader(vs)
            if (fs != 0) GLES20.glDeleteShader(fs)
            return 0
        }
        val program = GLES20.glCreateProgram()
        if (program == 0) {
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            return 0
        }
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val linked = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            Log.w(TAG, "Program link failed: ${GLES20.glGetProgramInfoLog(program)}")
            GLES20.glDeleteProgram(program)
            return 0
        }
        return program
    }

    companion object {
        private const val TAG = "CinemaGLSurfaceView"

        private const val ROOM_VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            attribute vec4 aPosition;
            varying vec3 vWorldPos;
            void main() {
                vWorldPos = aPosition.xyz;
                gl_Position = uMvpMatrix * aPosition;
            }
        """

        private const val ROOM_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec3 vWorldPos;
            void main() {
                vec3 dir = normalize(vWorldPos);
                float elev = clamp(dir.y * 0.5 + 0.5, 0.0, 1.0);
                float angle = atan(dir.x, -dir.z);
                float ribs = 0.5 + 0.5 * cos(angle * 22.0);
                vec3 lowWall = vec3(0.022, 0.030, 0.052);
                vec3 horizonWall = vec3(0.038, 0.052, 0.084);
                vec3 ceilingCol = vec3(0.015, 0.020, 0.035);
                vec3 col = mix(lowWall, horizonWall, smoothstep(0.20, 0.52, elev));
                col = mix(col, ceilingCol, smoothstep(0.55, 0.92, elev));
                col += vec3(0.008, 0.012, 0.020) * ribs * (1.0 - abs(dir.y));
                gl_FragColor = vec4(col, 1.0);
            }
        """

        private const val FLOOR_VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            attribute vec4 aPosition;
            varying vec3 vFloorPos;
            void main() {
                vFloorPos = aPosition.xyz;
                gl_Position = uMvpMatrix * aPosition;
            }
        """

        private const val FLOOR_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec3 vFloorPos;
            void main() {
                float dx = vFloorPos.x * 0.36;
                float dz = (vFloorPos.z + 3.6) * 0.42;
                float glow = exp(-(dx * dx + dz * dz));
                float aisleLeft = smoothstep(0.08, 0.0, abs(vFloorPos.x + 3.1));
                float aisleRight = smoothstep(0.08, 0.0, abs(vFloorPos.x - 3.1));
                float distFade = smoothstep(4.2, -5.5, vFloorPos.z);
                vec3 baseFloor = vec3(0.020, 0.026, 0.042);
                vec3 screenBounce = vec3(0.042, 0.068, 0.115) * glow;
                vec3 aisleGlow = vec3(0.030, 0.075, 0.145) * (aisleLeft + aisleRight) * (0.35 + 0.65 * distFade);
                gl_FragColor = vec4(baseFloor + screenBounce + aisleGlow, 1.0);
            }
        """

        private const val SOLID_VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            attribute vec4 aPosition;
            void main() {
                gl_Position = uMvpMatrix * aPosition;
            }
        """

        private const val SOLID_FRAGMENT_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """

        private const val OES_VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uTexMatrix;
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            varying vec2 vRawUv;
            varying vec2 vTexCoord;
            void main() {
                vRawUv = aTexCoord;
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
                gl_Position = uMvpMatrix * aPosition;
            }
        """

        private const val SCREEN_OES_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTexture;
            varying vec2 vTexCoord;
            void main() {
                gl_FragColor = texture2D(sTexture, vTexCoord);
            }
        """

        private const val HALO_OES_FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTexture;
            varying vec2 vRawUv;
            varying vec2 vTexCoord;
            void main() {
                vec2 uvCenter = clamp(vTexCoord, vec2(0.02), vec2(0.98));
                vec3 sampleCol = (
                    texture2D(sTexture, uvCenter).rgb +
                    texture2D(sTexture, clamp(uvCenter + vec2(0.06, 0.0), 0.02, 0.98)).rgb +
                    texture2D(sTexture, clamp(uvCenter - vec2(0.06, 0.0), 0.02, 0.98)).rgb +
                    texture2D(sTexture, clamp(uvCenter + vec2(0.0, 0.06), 0.02, 0.98)).rgb +
                    texture2D(sTexture, clamp(uvCenter - vec2(0.0, 0.06), 0.02, 0.98)).rgb
                ) * 0.20;
                float edgeX = smoothstep(0.0, 0.24, vRawUv.x) * smoothstep(1.0, 0.76, vRawUv.x);
                float edgeY = smoothstep(0.0, 0.28, vRawUv.y) * smoothstep(1.0, 0.72, vRawUv.y);
                float falloff = edgeX * edgeY;
                gl_FragColor = vec4(sampleCol * 0.85, falloff * 0.22);
            }
        """
    }
}
