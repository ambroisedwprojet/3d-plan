package com.ambroise.plan3d.gl

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.util.Log
import android.view.Surface
import com.ambroise.plan3d.model3d.ModelStore
import java.io.File

/**
 * Rendu hors écran avec son propre contexte OpenGL : vidéo MP4 (H.264) image par image, ou photo
 * haute définition. À appeler sur un fil de travail (jamais le fil principal).
 */
class OffscreenRenderer(private val ctx: Context) {

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null

    private fun setup(recordable: Boolean): Boolean {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return false
        val v = IntArray(2)
        if (!EGL14.eglInitialize(display, v, 0, v, 1)) return false
        fun choose(stencil: Int): EGLConfig? {
            val attrs = arrayListOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_STENCIL_SIZE, stencil,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, if (recordable) EGL14.EGL_WINDOW_BIT else EGL14.EGL_PBUFFER_BIT
            )
            if (recordable) { attrs.add(EGL_RECORDABLE_ANDROID); attrs.add(1) }
            attrs.add(EGL14.EGL_NONE)
            val cfg = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            return if (EGL14.eglChooseConfig(display, attrs.toIntArray(), 0, cfg, 0, 1, n, 0) && n[0] > 0) cfg[0] else null
        }
        config = choose(8) ?: choose(0) ?: return false
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        return context != EGL14.EGL_NO_CONTEXT
    }

    private fun release(surface: EGLSurface?) {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (surface != null) EGL14.eglDestroySurface(display, surface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
    }

    private fun newRenderer(cam: Camera3D, w: Int, h: Int): SceneRenderer {
        val r = SceneRenderer(cam, { key -> TextureLib.load(ctx, key) }, { key -> ModelStore.load(key) })
        r.onSurfaceCreated(null, null)
        r.onSurfaceChanged(null, w, h)
        return r
    }

    /** Photo de w × h pixels ; [prepare] règle la scène, la lumière et la caméra. */
    fun photo(w: Int, h: Int, prepare: (SceneRenderer, Camera3D) -> Unit): Bitmap? {
        var surface: EGLSurface? = null
        try {
            if (!setup(false)) return null
            surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0)
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) return null
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return null
            val cam = Camera3D()
            val r = newRenderer(cam, w, h)
            prepare(r, cam)
            r.onDrawFrame(null)
            return r.readPixels()
        } catch (t: Throwable) {
            Log.w("Plan3D", "photo HD", t)
            return null
        } finally {
            release(surface)
        }
    }

    /**
     * Vidéo de [frames] images à [fps] images/s dans [out] ; [prepare] règle l'image n ;
     * [progress] reçoit l'avancement (0 à 1) et renvoie faux pour annuler.
     */
    fun video(out: File, w: Int, h: Int, fps: Int, frames: Int, prepare: (Int, SceneRenderer, Camera3D) -> Unit, progress: (Float) -> Boolean): Boolean {
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var input: Surface? = null
        var surface: EGLSurface? = null
        var started = false
        var ok = false
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            format.setInteger(MediaFormat.KEY_BIT_RATE, (w * h * fps / 6).coerceIn(4_000_000, 16_000_000))
            format.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            input = enc.createInputSurface()
            enc.start()
            val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            if (!setup(true)) return false
            surface = EGL14.eglCreateWindowSurface(display, config, input, intArrayOf(EGL14.EGL_NONE), 0)
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) return false
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return false
            val cam = Camera3D()
            val r = newRenderer(cam, w, h)
            val info = MediaCodec.BufferInfo()
            var track = -1

            fun drain(end: Boolean) {
                if (end) enc.signalEndOfInputStream()
                var idle = 0
                while (true) {
                    val idx = enc.dequeueOutputBuffer(info, 10_000)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!end || ++idle > 300) return
                        }
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = mux.addTrack(enc.outputFormat)
                            mux.start()
                            started = true
                        }
                        idx >= 0 -> {
                            val buf = enc.getOutputBuffer(idx)
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (buf != null && info.size > 0 && started) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                mux.writeSampleData(track, buf, info)
                            }
                            enc.releaseOutputBuffer(idx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }

            for (i in 0 until frames) {
                prepare(i, r, cam)
                r.onDrawFrame(null)
                EGLExt.eglPresentationTimeANDROID(display, surface, i * 1_000_000_000L / fps)
                EGL14.eglSwapBuffers(display, surface)
                drain(false)
                if (!progress((i + 1f) / frames)) return false
            }
            drain(true)
            ok = started
            return ok
        } catch (t: Throwable) {
            Log.w("Plan3D", "vidéo", t)
            return false
        } finally {
            try { encoder?.stop() } catch (_: Throwable) {}
            try { encoder?.release() } catch (_: Throwable) {}
            try { if (started) muxer?.stop() } catch (_: Throwable) {}
            try { muxer?.release() } catch (_: Throwable) {}
            release(surface)
            input?.release()
            if (!ok) out.delete()
        }
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}
