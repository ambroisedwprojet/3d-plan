package com.ambroise.plan3d.inspi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import com.ambroise.plan3d.model.AiStyle
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Modèle entraîné sur environ 4 000 photos d'intérieur (Pinterest, 5 styles × 4 types de pièce),
 * exécuté sur la tablette, sans connexion : MobileNetV2 + deux têtes (style, pièce), 3 Mo.
 * Renvoie 9 probabilités (5 styles puis 4 pièces, dans l'ordre d'AiStyle) ou null.
 */
object StyleNet {
    private const val SIZE = 224
    private var interp: Interpreter? = null
    private var failed = false

    private fun load(ctx: Context): Interpreter? {
        if (failed) return null
        interp?.let { return it }
        return try {
            val bytes = ctx.assets.open("interior_style.tflite").use { it.readBytes() }
            val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            buf.put(bytes)
            buf.rewind()
            Interpreter(buf).also { interp = it }
        } catch (t: Throwable) {
            Log.w("Plan3D", "modèle de style", t)
            failed = true
            null
        }
    }

    private fun run(it: Interpreter, bmp: Bitmap): FloatArray? {
        val px = IntArray(SIZE * SIZE)
        bmp.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        val input = ByteBuffer.allocateDirect(4 * SIZE * SIZE * 3).order(ByteOrder.nativeOrder())
        for (c in px) {
            input.putFloat(((c shr 16) and 0xFF).toFloat())
            input.putFloat(((c shr 8) and 0xFF).toFloat())
            input.putFloat((c and 0xFF).toFloat())
        }
        input.rewind()
        val n = it.getOutputTensorCount()
        val arrays = ArrayList<Array<FloatArray>>()
        val outs = HashMap<Int, Any>()
        for (i in 0 until n) {
            val shape = it.getOutputTensor(i).shape()
            val a = Array(1) { FloatArray(shape.last()) }
            arrays.add(a)
            outs[i] = a
        }
        it.runForMultipleInputsOutputs(arrayOf(input), outs)
        val style = arrays.firstOrNull { a -> a[0].size == AiStyle.styles.size }?.get(0) ?: return null
        val room = arrays.firstOrNull { a -> a[0].size == AiStyle.rooms.size }?.get(0) ?: return null
        return FloatArray(9) { k -> if (k < 5) style[k] else room[k - 5] }
    }

    /** Style et type de pièce d'une image (moyenne de l'image et de son reflet). */
    @Synchronized
    fun classify(ctx: Context, src: Bitmap): FloatArray? {
        val it = load(ctx) ?: return null
        return try {
            val a = Bitmap.createScaledBitmap(src, SIZE, SIZE, true)
            val m = Matrix().apply { preScale(-1f, 1f) }
            val b = Bitmap.createBitmap(a, 0, 0, SIZE, SIZE, m, true)
            val r1 = run(it, a) ?: return null
            val r2 = run(it, b) ?: return r1
            FloatArray(9) { k -> (r1[k] + r2[k]) / 2f }
        } catch (t: Throwable) {
            Log.w("Plan3D", "classement du style", t)
            null
        }
    }
}
