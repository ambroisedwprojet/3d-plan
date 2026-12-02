package com.ambroise.plan3d.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Lecture du son de la pièce au casque, voix de synthèse, enregistrement au micro. */
class RoomAudio(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var tts: TextToSpeech? = null
    @Volatile private var recording = false

    fun play(l: FloatArray, r: FloatArray, sr: Int) {
        stop()
        val n = min(l.size, r.size)
        val pcm = ShortArray(n * 2)
        for (i in 0 until n) {
            pcm[i * 2] = (l[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
            pcm[i * 2 + 1] = (r[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        t.write(pcm, 0, pcm.size)
        t.play()
        track = t
    }

    fun stop() {
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
    }

    private var loop: AudioTrack? = null

    /** Joue une boucle (musique d'ambiance) à faible volume, jusqu'à [stopLoop]. */
    fun playLoop(l: FloatArray, r: FloatArray, sr: Int, volume: Float) {
        stopLoop()
        val n = min(l.size, r.size)
        val pcm = ShortArray(n * 2)
        for (i in 0 until n) {
            pcm[i * 2] = (l[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
            pcm[i * 2 + 1] = (r[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        t.write(pcm, 0, pcm.size)
        t.setLoopPoints(0, n, -1)
        t.setVolume(volume)
        t.play()
        loop = t
    }

    fun stopLoop() {
        loop?.let { runCatching { it.stop() }; it.release() }
        loop = null
    }

    private var speaker: TextToSpeech? = null
    private var speakerReady = false
    private var pendingSpeech: String? = null

    /** Lit une phrase à voix haute (la précédente est interrompue). */
    fun speak(text: String) {
        if (text.isBlank()) return
        val sp = speaker
        if (sp == null) {
            pendingSpeech = text
            var e: TextToSpeech? = null
            e = TextToSpeech(ctx.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    e?.language = Locale.FRANCE
                    e?.setSpeechRate(0.95f)
                    speakerReady = true
                    pendingSpeech?.let { e?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "visite") }
                    pendingSpeech = null
                }
            }
            speaker = e
            return
        }
        if (!speakerReady) { pendingSpeech = text; return }
        sp.speak(text, TextToSpeech.QUEUE_FLUSH, null, "visite")
    }

    fun silence() { runCatching { speaker?.stop() }; pendingSpeech = null }

    /** Phrase lue par la synthèse vocale du téléphone, rendue en échantillons (mono). */
    fun voice(text: String, done: (FloatArray?, Int) -> Unit) {
        val file = File(ctx.cacheDir, "voix_piece.wav")
        var engine: TextToSpeech? = null
        engine = TextToSpeech(ctx.applicationContext) { status ->
            val e = engine
            if (status != TextToSpeech.SUCCESS || e == null) { main.post { done(null, 0) }; return@TextToSpeech }
            e.language = Locale.FRANCE
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    val wav = runCatching { readWav(file) }.getOrNull()
                    main.post { done(wav?.first, wav?.second ?: 0); e.shutdown() }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { main.post { done(null, 0); e.shutdown() } }
            })
            val r = e.synthesizeToFile(text, Bundle(), file, "voix")
            if (r != TextToSpeech.SUCCESS) { main.post { done(null, 0) }; e.shutdown() }
        }
        tts = engine
    }

    /** Lit un fichier WAV PCM 16 bits (mono ou stéréo, ramené en mono). */
    fun readWav(f: File): Pair<FloatArray, Int> {
        RandomAccessFile(f, "r").use { raf ->
            val bytes = ByteArray(raf.length().toInt())
            raf.readFully(bytes)
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 12
            var sr = 22050; var ch = 1; var bits = 16
            var dataPos = -1; var dataLen = 0
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4, Charsets.US_ASCII)
                val len = bb.getInt(pos + 4)
                if (id == "fmt ") { ch = bb.getShort(pos + 10).toInt(); sr = bb.getInt(pos + 12); bits = bb.getShort(pos + 22).toInt() }
                if (id == "data") { dataPos = pos + 8; dataLen = min(len, bytes.size - dataPos); break }
                pos += 8 + max(0, len) + (len and 1)
            }
            if (dataPos < 0 || bits != 16) return FloatArray(0) to sr
            val frames = dataLen / (2 * ch)
            val out = FloatArray(frames)
            for (i in 0 until frames) {
                var s = 0f
                for (c in 0 until ch) s += bb.getShort(dataPos + (i * ch + c) * 2) / 32768f
                out[i] = s / ch
            }
            return out to sr
        }
    }

    /** Enregistre [seconds] secondes au micro (48 kHz, mono). */
    @SuppressLint("MissingPermission")
    fun record(seconds: Float, done: (FloatArray?, Int) -> Unit) {
        val sr = 48000
        thread(name = "mesure") {
            val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = runCatching {
                AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min, sr))
            }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                ?: runCatching { AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min, sr)) }.getOrNull()
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { main.post { done(null, sr) }; return@thread }
            val total = (seconds * sr).toInt()
            val buf = ShortArray(total)
            recording = true
            rec.startRecording()
            var got = 0
            while (got < total && recording) {
                val n = rec.read(buf, got, min(4096, total - got))
                if (n <= 0) break
                got += n
            }
            rec.stop(); rec.release()
            recording = false
            val out = FloatArray(got) { buf[it] / 32768f }
            main.post { done(out, sr) }
        }
    }

    fun cancelRecording() { recording = false }

    fun release() {
        stop()
        stopLoop()
        recording = false
        tts?.shutdown()
        tts = null
        speaker?.shutdown()
        speaker = null
    }
}
