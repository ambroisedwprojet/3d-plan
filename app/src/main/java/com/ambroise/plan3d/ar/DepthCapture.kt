package com.ambroise.plan3d.ar

import android.media.Image
import com.ambroise.plan3d.model3d.ShapeAccumulator
import com.google.ar.core.Frame
import java.lang.reflect.Method
import java.nio.ByteOrder

/**
 * Capture de la forme d'un meuble avec la profondeur ARCore : chaque image de profondeur
 * est projetée dans le monde et versée dans un [ShapeAccumulator].
 */
class DepthCapture(val acc: ShapeAccumulator) {
    private val m16: Method? = try { Frame::class.java.getMethod("acquireDepthImage16Bits") } catch (e: Exception) { null }
    private var counter = 0
    private val pose = FloatArray(16)
    @Volatile var depthFrames = 0
        private set

    private fun acquire(frame: Frame): Pair<Image, Boolean>? = try {
        if (m16 != null) (m16.invoke(frame) as Image) to true else frame.acquireDepthImage() to false
    } catch (e: Exception) {
        null
    }

    /** À appeler à chaque image (fil du rendu) ; une image sur trois est utilisée. */
    fun addFrame(frame: Frame) {
        if (counter++ % 3 != 0) return
        val (img, full) = acquire(frame) ?: return
        var cimg: Image? = null
        try {
            val cam = frame.camera
            val intr = cam.imageIntrinsics
            val f = intr.focalLength
            val pp = intr.principalPoint
            val dims = intr.imageDimensions
            val dw = img.width
            val dh = img.height
            if (dims[0] <= 0 || dims[1] <= 0) return
            val sx = dw.toFloat() / dims[0]
            val sy = dh.toFloat() / dims[1]
            val fx = f[0] * sx
            val fy = f[1] * sy
            val cx = pp[0] * sx
            val cy = pp[1] * sy
            cam.pose.toMatrix(pose, 0)
            val camX = pose[12]
            val camY = pose[13]
            val camZ = pose[14]
            val plane = img.planes[0]
            val buf = plane.buffer.order(ByteOrder.LITTLE_ENDIAN)
            val rs = plane.rowStride
            val ps = plane.pixelStride
            cimg = try { frame.acquireCameraImage() } catch (e: Exception) { null }
            val yP = cimg?.planes?.get(0)
            val uP = cimg?.planes?.get(1)
            val vP = cimg?.planes?.get(2)
            val iw = cimg?.width ?: 0
            val ih = cimg?.height ?: 0
            val step = if (dw > 200) 3 else 2
            var v = 0
            while (v < dh) {
                var u = 0
                while (u < dw) {
                    val raw = buf.getShort(v * rs + u * ps).toInt() and 0xFFFF
                    val mm = if (full) raw else raw and 0x1FFF
                    if (mm in 150..4500) {
                        val z = mm / 1000f
                        val xc = (u + 0.5f - cx) * z / fx
                        val yc = -(v + 0.5f - cy) * z / fy
                        val zc = -z
                        val wx = pose[0] * xc + pose[4] * yc + pose[8] * zc + camX
                        val wy = pose[1] * xc + pose[5] * yc + pose[9] * zc + camY
                        val wz = pose[2] * xc + pose[6] * yc + pose[10] * zc + camZ
                        var color = 0
                        if (yP != null && uP != null && vP != null && iw > 0) {
                            val x = ((u + 0.5f) / sx).toInt().coerceIn(0, iw - 1)
                            val y = ((v + 0.5f) / sy).toInt().coerceIn(0, ih - 1)
                            val yy = yP.buffer.get(y * yP.rowStride + x * yP.pixelStride).toInt() and 0xFF
                            val cu = (uP.buffer.get((y / 2) * uP.rowStride + (x / 2) * uP.pixelStride).toInt() and 0xFF) - 128
                            val cv = (vP.buffer.get((y / 2) * vP.rowStride + (x / 2) * vP.pixelStride).toInt() and 0xFF) - 128
                            val r = (yy + 1.402f * cv).toInt().coerceIn(0, 255)
                            val g = (yy - 0.344f * cu - 0.714f * cv).toInt().coerceIn(0, 255)
                            val b = (yy + 1.772f * cu).toInt().coerceIn(0, 255)
                            color = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                        }
                        acc.add(wx, wy, wz, camX, camY, camZ, color)
                    }
                    u += step
                }
                v += step
            }
            acc.frames++
            depthFrames++
        } catch (e: Exception) {
            // image suivante
        } finally {
            img.close()
            cimg?.close()
        }
    }
}
