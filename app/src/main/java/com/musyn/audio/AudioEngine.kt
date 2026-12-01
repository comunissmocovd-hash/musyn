package com.musyn.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.musyn.storage.AppPrefs
import kotlin.concurrent.thread

/** Banco de sonidos compartido (se carga una vez, en segundo plano). */
object SoundBankHolder {
    @Volatile private var bank: SoundBank? = null
    @Volatile private var failed = false
    private val lock = Any()

    fun preload(context: Context) {
        val app = context.applicationContext
        thread(name = "musyn-bank", isDaemon = true) { get(app) }
    }

    fun get(context: Context): SoundBank? {
        bank?.let { return it }
        if (failed) return null
        synchronized(lock) {
            bank?.let { return it }
            return try {
                val t0 = System.currentTimeMillis()
                val b = context.assets.open("musyn.msf").use { SoundBank.load(it) }
                Log.i("Musyn", "Banco de sonidos cargado en ${System.currentTimeMillis() - t0} ms")
                bank = b
                b
            } catch (e: Throwable) {
                Log.e("Musyn", "No se pudo cargar el banco de sonidos", e)
                failed = true
                null
            }
        }
    }
}

/** Reproduce un plan con el sintetizador propio (SoundFont) en un AudioTrack. */
class SoundFontPlayer(private val context: Context) {
    private val sampleRate = 44100
    @Volatile private var track: AudioTrack? = null
    @Volatile private var cancel = false
    @Volatile private var running = false
    private var worker: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    val isPlaying: Boolean get() = running

    fun positionMs(): Long = track?.let { runCatching { it.playbackHeadPosition.toLong() * 1000 / sampleRate }.getOrNull() } ?: 0L

    fun play(plan: Sequencer.Plan, onComplete: () -> Unit): Boolean {
        stop()
        val bank = SoundBankHolder.get(context) ?: return false
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
                )
                .setBufferSizeInBytes(maxOf(minBuf * 2, 16384))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.e("Musyn", "AudioTrack falló", e)
            return false
        }
        track = t
        cancel = false
        running = true
        val synth = Synth(bank, sampleRate)
        worker = thread(name = "musyn-synth") {
            var written = 0L
            try {
                t.play()
                synth.render(plan.notes, plan.channels, plan.totalMs) { buf, n ->
                    if (cancel) return@render false
                    var off = 0
                    while (off < n && !cancel) {
                        val w = t.write(buf, off, n - off)
                        if (w < 0) return@render false
                        off += w
                    }
                    written += n / 2
                    !cancel
                }
                // esperar a que termine de sonar lo escrito
                while (!cancel && t.playbackHeadPosition < written - 64) Thread.sleep(20)
                Log.i("Musyn", "SoundFont ok (${plan.notes.size} notas, ${plan.totalMs} ms)")
            } catch (e: Throwable) {
                Log.e("Musyn", "Síntesis falló", e)
            } finally {
                runCatching { t.pause(); t.flush(); t.stop() }
                runCatching { t.release() }
                if (track === t) track = null
                val wasCancelled = cancel
                running = false
                if (!wasCancelled) main.post(onComplete)
            }
        }
        return true
    }

    fun stop() {
        cancel = true
        worker?.let { runCatching { it.join(400) } }
        worker = null
    }
}

/** Motor de sonido: SoundFont propio (por defecto) o el sintetizador MIDI del sistema. */
class AudioEngine(private val context: Context, name: String) {
    private val prefs = AppPrefs(context)
    private val sf = SoundFontPlayer(context)
    private val midi = MidiPlayer(context, name)
    private var usingSf = false

    val isPlaying: Boolean get() = if (usingSf) sf.isPlaying else midi.isPlaying

    fun play(plan: Sequencer.Plan, onComplete: () -> Unit = {}): Boolean {
        stop()
        if (prefs.highQualitySound) {
            usingSf = true
            if (sf.play(plan, onComplete)) return true
        }
        usingSf = false
        return midi.play(plan.midi, onComplete)
    }

    fun positionMs(): Long = if (usingSf) sf.positionMs() else midi.positionMs()

    fun stop() {
        sf.stop()
        midi.stop()
    }
}
