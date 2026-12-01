package com.musyn.audio

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Banco de sonidos en formato compacto .msf (generado por tools/sf2_extract.py a partir de
 * GeneralUser GS). Cada región ya tiene resueltos los generadores del SoundFont.
 */
class SoundBank private constructor(
    val presets: List<Preset>,
    val samples: ShortArray,
) {
    class Region(
        val keyLo: Int, val keyHi: Int, val velLo: Int, val velHi: Int,
        val start: Int, val end: Int, val loopStart: Int, val loopEnd: Int, val loopMode: Int,
        val rate: Int, val root: Int, val tune: Int, val scale: Int,
        val attenDb: Float, val pan: Float,
        val delay: Float, val attack: Float, val hold: Float, val decay: Float, val sustainDb: Float, val release: Float,
        val filterFc: Float, val filterQDb: Float, val exclusive: Int,
    )

    class Preset(val bank: Int, val program: Int, val name: String, val regions: List<Region>)

    fun preset(bank: Int, program: Int): Preset =
        presets.firstOrNull { it.bank == bank && it.program == program }
            ?: if (bank == 128) presets.first { it.bank == 128 } else presets.first { it.bank == 0 && it.program == 0 }

    companion object {
        fun load(input: InputStream): SoundBank = parse(input.readBytes())

        fun parse(bytes: ByteArray): SoundBank {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = String(bytes, 0, 4)
            require(magic == "MSF1") { "formato desconocido" }
            b.position(4)
            val nPresets = b.int
            val nRegions = b.int
            val nSamples = b.int
            class P(val bank: Int, val prog: Int, val start: Int, val count: Int, val name: String)
            val ps = (0 until nPresets).map {
                val bank = b.short.toInt() and 0xFFFF
                val prog = b.short.toInt() and 0xFFFF
                val s = b.int
                val n = b.int
                val nameBytes = ByteArray(32).also { arr -> b.get(arr) }
                P(bank, prog, s, n, String(nameBytes).trimEnd('\u0000'))
            }
            val regions = (0 until nRegions).map {
                val klo = b.get().toInt() and 0xFF
                val khi = b.get().toInt() and 0xFF
                val vlo = b.get().toInt() and 0xFF
                val vhi = b.get().toInt() and 0xFF
                val start = b.int; val end = b.int; val ls = b.int; val le = b.int
                val mode = b.get().toInt() and 0xFF
                val rate = b.int
                val root = b.short.toInt(); val tune = b.short.toInt(); val scale = b.short.toInt()
                val atten = b.float; val pan = b.float
                val delay = b.float; val attack = b.float; val hold = b.float; val decay = b.float
                val sustain = b.float; val release = b.float
                val fc = b.float; val q = b.float
                b.float; b.float
                val excl = b.int
                Region(klo, khi, vlo, vhi, start, end, ls, le, mode, rate, root, tune, scale, atten, pan,
                    delay, attack, hold, decay, sustain, release, fc, q, excl)
            }
            val samples = ShortArray(nSamples)
            b.asShortBuffer().get(samples)
            val presets = ps.map { p -> Preset(p.bank, p.prog, p.name, regions.subList(p.start, p.start + p.count)) }
            return SoundBank(presets, samples)
        }
    }
}

/** Nota ya interpretada, en milisegundos. */
data class PerfNote(val channel: Int, val key: Int, val velocity: Int, val onMs: Long, val offMs: Long)

/** Configuración de canal: programa (instrumento), banco (128 = batería), volumen 0..1, panorama -1..1. */
data class ChannelSetup(val program: Int, val bank: Int = 0, val volume: Float = 1f, val pan: Float = 0f)

/**
 * Sintetizador por muestras: interpolación lineal, bucles, envolvente de volumen del SoundFont,
 * filtro paso bajo y una reverberación sencilla. Produce PCM 16 bits estéreo por bloques.
 */
class Synth(private val bank: SoundBank, private val sampleRate: Int = 44100) {

    private inner class Voice(
        val region: SoundBank.Region,
        val channel: Int,
        val key: Int,
        val offFrame: Long,
        startFrame: Long,
        velocity: Int,
        setup: ChannelSetup,
    ) {
        var pos = region.start.toDouble()
        val step: Double = 2.0.pow(((key - region.root) * region.scale + region.tune) / 1200.0) * region.rate / sampleRate
        val gainL: Float
        val gainR: Float
        var frame = 0L
        val startAt = startFrame
        var released = false
        var envDb = 0f            // atenuación actual de la envolvente (dB) tras el ataque
        var envAmp = 0f           // amplitud lineal durante el ataque
        var stage = 0             // 0 retardo, 1 ataque, 2 mantener, 3 caída, 4 sostenido, 5 liberación
        var stageFrames = 0L
        var done = false
        // filtro
        val useFilter: Boolean
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f

        init {
            val v = velocity.coerceIn(1, 127) / 127f
            val velDb = 40f * kotlin.math.log10(v)
            val amp = setup.volume * presetGain(setup) * 10f.pow((velDb - region.attenDb * 0.4f) / 20f)
            val p = (region.pan + setup.pan).coerceIn(-1f, 1f)
            val angle = (p + 1f) * (PI.toFloat() / 4f)
            gainL = amp * cos(angle)
            gainR = amp * sin(angle)
            useFilter = region.filterFc < 16000f
            if (useFilter) {
                val fc = region.filterFc.coerceIn(30f, sampleRate * 0.45f)
                val q = 0.707f * 10f.pow(region.filterQDb / 20f)
                val w = 2.0 * PI * fc / sampleRate
                val alpha = sin(w) / (2.0 * q)
                val cw = cos(w)
                val a0 = 1.0 + alpha
                b0 = ((1 - cw) / 2 / a0).toFloat()
                b1 = ((1 - cw) / a0).toFloat()
                b2 = b0
                a1 = (-2 * cw / a0).toFloat()
                a2 = ((1 - alpha) / a0).toFloat()
            }
        }

        private fun secondsToFrames(s: Float) = (s * sampleRate).toLong()

        /** Avanza la envolvente un fotograma y devuelve la amplitud. */
        fun env(absFrame: Long): Float {
            if (!released && absFrame >= offFrame) {
                released = true
                // pasar la amplitud actual a dB para liberar desde ahí
                val cur = currentAmp()
                envDb = if (cur <= 0f) 100f else -20f * kotlin.math.log10(cur)
                stage = 5
                stageFrames = 0
            }
            stageFrames++
            when (stage) {
                0 -> { if (stageFrames >= secondsToFrames(region.delay)) { stage = 1; stageFrames = 0 }; return 0f }
                1 -> {
                    val n = secondsToFrames(region.attack)
                    envAmp = if (n <= 0) 1f else min(1f, stageFrames.toFloat() / n)
                    if (stageFrames >= n) { stage = 2; stageFrames = 0; envAmp = 1f }
                    return envAmp
                }
                2 -> { if (stageFrames >= secondsToFrames(region.hold)) { stage = 3; stageFrames = 0 }; return 1f }
                3 -> {
                    val rate = if (region.decay <= 0.001f) 1000f else 100f / (region.decay * sampleRate)
                    envDb += rate
                    if (envDb >= region.sustainDb) { envDb = region.sustainDb; stage = 4 }
                    return dbToAmp(envDb)
                }
                4 -> return dbToAmp(envDb)
                else -> {
                    val rate = if (region.release <= 0.001f) 1000f else 100f / (region.release * sampleRate)
                    envDb += rate
                    if (envDb >= 90f) done = true
                    return dbToAmp(envDb)
                }
            }
        }

        private fun currentAmp(): Float = when (stage) {
            0 -> 0f
            1 -> envAmp
            2 -> 1f
            else -> dbToAmp(envDb)
        }

        /** Siguiente muestra sin envolvente. */
        fun sample(): Float {
            val r = region
            val looping = (r.loopMode == 1 || (r.loopMode == 3 && !released)) && r.loopEnd > r.loopStart + 1
            if (looping && pos >= r.loopEnd) pos -= (r.loopEnd - r.loopStart)
            val i = pos.toInt()
            if (i >= r.end - 1 || i >= samples.size - 1) { done = true; return 0f }
            val f = (pos - i).toFloat()
            val s = (samples[i] * (1f - f) + samples[i + 1] * f) / 32768f
            pos += step
            if (!useFilter) return s
            val y = b0 * s + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = s; y2 = y1; y1 = y
            return y
        }
    }

    private val samples = bank.samples

    /** Compensación de volumen entre instrumentos (medida con las pruebas). */
    private fun presetGain(setup: ChannelSetup): Float = if (setup.bank == 128) 1.0f else when (setup.program) {
        0 -> 1.3f; 19 -> 1.1f; 24 -> 1.35f; 32 -> 2.4f; 33 -> 1.1f; 40 -> 0.5f; 42 -> 0.7f
        52 -> 1.0f; 56 -> 1.5f; 73 -> 0.9f; 89 -> 1.6f
        else -> 1.0f
    }

    private fun dbToAmp(db: Float): Float = if (db >= 96f) 0f else exp(-db * (ln(10f) / 20f))

    // ---- reverberación (Schroeder) ----
    private inner class Reverb {
        private val combL = intArrayOf(1116, 1188, 1277, 1356).map { FloatArray(it * sampleRate / 44100) }
        private val combR = intArrayOf(1139, 1211, 1300, 1379).map { FloatArray(it * sampleRate / 44100) }
        private val combIdxL = IntArray(4)
        private val combIdxR = IntArray(4)
        private val combStoreL = FloatArray(4)
        private val combStoreR = FloatArray(4)
        private val apL = intArrayOf(556, 441).map { FloatArray(it * sampleRate / 44100) }
        private val apR = intArrayOf(579, 464).map { FloatArray(it * sampleRate / 44100) }
        private val apIdxL = IntArray(2)
        private val apIdxR = IntArray(2)
        private val feedback = 0.80f
        private val damp = 0.35f

        fun process(input: Float, left: Boolean): Float {
            val combs = if (left) combL else combR
            val idx = if (left) combIdxL else combIdxR
            val store = if (left) combStoreL else combStoreR
            var out = 0f
            for (c in combs.indices) {
                val buf = combs[c]
                val y = buf[idx[c]]
                store[c] = y * (1 - damp) + store[c] * damp
                buf[idx[c]] = input + store[c] * feedback
                idx[c] = (idx[c] + 1) % buf.size
                out += y
            }
            val aps = if (left) apL else apR
            val aIdx = if (left) apIdxL else apIdxR
            for (a in aps.indices) {
                val buf = aps[a]
                val bo = buf[aIdx[a]]
                val y = -out + bo
                buf[aIdx[a]] = out + bo * 0.5f
                aIdx[a] = (aIdx[a] + 1) % buf.size
                out = y
            }
            return out * 0.25f
        }
    }

    /**
     * Renderiza las notas. [sink] recibe bloques de PCM intercalado (L, R) y el número de
     * muestras válidas; devuelve false para cancelar.
     */
    fun render(
        notes: List<PerfNote>,
        channels: Map<Int, ChannelSetup>,
        totalMs: Long,
        reverbAmount: Float = 0.16f,
        sink: (ShortArray, Int) -> Boolean,
    ) {
        val sorted = notes.sortedBy { it.onMs }
        val totalFrames = totalMs * sampleRate / 1000 + sampleRate / 2
        val block = 512
        val mixL = FloatArray(block)
        val mixR = FloatArray(block)
        val out = ShortArray(block * 2)
        val voices = ArrayList<Voice>()
        val reverb = Reverb()
        var next = 0
        var frame = 0L
        while (frame < totalFrames) {
            val blockEnd = frame + block
            // activar notas que empiezan en este bloque
            while (next < sorted.size && sorted[next].onMs * sampleRate / 1000 < blockEnd) {
                val n = sorted[next++]
                val setup = channels[n.channel] ?: ChannelSetup(0)
                val preset = bank.preset(setup.bank, setup.program)
                val startFrame = n.onMs * sampleRate / 1000
                val offFrame = max(startFrame + 1, n.offMs * sampleRate / 1000)
                for (r in preset.regions) {
                    if (n.key < r.keyLo || n.key > r.keyHi || n.velocity < r.velLo || n.velocity > r.velHi) continue
                    if (r.exclusive != 0) {
                        voices.filter { it.channel == n.channel && it.region.exclusive == r.exclusive }.forEach { it.done = true }
                    }
                    voices.add(Voice(r, n.channel, n.key, offFrame, startFrame, n.velocity, setup))
                }
                // límite de polifonía
                if (voices.size > 96) {
                    voices.sortBy { if (it.released) 0 else 1 }
                    repeat(voices.size - 96) { voices[it].done = true }
                }
            }
            java.util.Arrays.fill(mixL, 0f)
            java.util.Arrays.fill(mixR, 0f)
            for (v in voices) {
                if (v.done) continue
                for (k in 0 until block) {
                    val abs = frame + k
                    if (abs < v.startAt) continue
                    val e = v.env(abs)
                    val s = v.sample() * e
                    mixL[k] += s * v.gainL
                    mixR[k] += s * v.gainR
                    if (v.done) break
                }
            }
            voices.removeAll { it.done }
            for (k in 0 until block) {
                val l = mixL[k]
                val r = mixR[k]
                val wl = l + reverb.process((l + r) * 0.5f, true) * reverbAmount * 4f
                val wr = r + reverb.process((l + r) * 0.5f, false) * reverbAmount * 4f
                out[2 * k] = softClip(wl * 0.9f)
                out[2 * k + 1] = softClip(wr * 0.9f)
            }
            val valid = (min(block.toLong(), totalFrames - frame)).toInt() * 2
            if (!sink(out, valid)) return
            frame = blockEnd
        }
    }

    private fun softClip(x: Float): Short {
        val y = if (x > 0.8f) 0.8f + (1f - 0.8f) * kotlin.math.tanh((x - 0.8f) / 0.2f)
        else if (x < -0.8f) -0.8f - 0.2f * kotlin.math.tanh((-x - 0.8f) / 0.2f) else x
        return (y.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
    }

    companion object {
        /** RMS de un bloque (para pruebas). */
        fun rms(pcm: ShortArray, n: Int): Double {
            var s = 0.0
            for (i in 0 until n) { val v = pcm[i] / 32768.0; s += v * v }
            return sqrt(s / max(1, n))
        }

        fun tanPrewarp(fc: Double, sr: Double) = tan(PI * fc / sr)
    }
}
