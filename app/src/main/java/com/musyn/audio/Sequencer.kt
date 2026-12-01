package com.musyn.audio

import com.musyn.model.AccompPattern
import com.musyn.model.Articulation
import com.musyn.model.Bars
import com.musyn.model.BassStyle
import com.musyn.model.ChordParser
import com.musyn.model.ChordVoicer
import com.musyn.model.Dynamic
import com.musyn.model.Fraction
import com.musyn.model.Hairpin
import com.musyn.model.Idea
import com.musyn.model.Instrument
import com.musyn.model.Jump
import com.musyn.model.Meter
import com.musyn.model.NoteEvent
import com.musyn.model.ParsedChord
import com.musyn.model.Swing
import com.musyn.model.TempoMark
import com.musyn.model.Voicing
import com.musyn.model.VoicingStyle

/**
 * Interpreta una idea: repeticiones y saltos, tempo (cambios, rit., accel., calderones), swing,
 * dinámicas y articulaciones, acompañamiento, bajo y batería. El resultado son notas en
 * milisegundos que pueden sonar con el SoundFont propio o exportarse a MIDI.
 */
object Sequencer {
    const val CH_MELODY = 0
    const val CH_CHORD = 1
    const val CH_BASS = 2
    const val CH_LOWER = 3
    const val CH_DRUMS = 9
    private const val LEAD_IN_MS = 150L

    class Plan(
        val notes: List<PerfNote>,
        val channels: Map<Int, ChannelSetup>,
        private val onsets: List<Pair<Long, Int>>,
        val totalMs: Long,
    ) {
        fun indexAt(ms: Long): Int? = onsets.lastOrNull { it.first <= ms }?.second

        /** Archivo MIDI (1 tic = 1 ms). */
        val midi: ByteArray by lazy {
            val w = MidiWriter(480)
            w.tempo(0, 125)
            for ((ch, s) in channels) {
                if (ch != CH_DRUMS) w.program(0, ch, s.program)
                w.controller(0, ch, 7, (s.volume * 127).toInt())
                w.controller(0, ch, 10, ((s.pan + 1f) * 63.5f).toInt())
            }
            for (n in notes) w.note(n.channel, n.key, n.velocity, n.onMs, n.offMs)
            w.toBytes(totalMs)
        }
    }

    // ---------- orden de interpretación (repeticiones, casillas, D.C., D.S., Coda, Fine) ----------

    /** Índices de eventos del pentagrama superior en el orden en que se tocan. */
    fun playOrder(events: List<NoteEvent>): List<Int> {
        val n = events.size
        val out = mutableListOf<Int>()
        var i = 0
        var repStart = 0
        var pass = 1
        val used = HashSet<Int>()
        var jumped = false
        var fineMode = false
        var codaMode = false
        val maxVolta = events.mapNotNull { it.marks?.volta }.maxOrNull() ?: 1
        var guard = 0
        while (i < n && guard++ < 20000) {
            val m = events[i].m
            if (m.repeatStart && repStart != i && !jumped) { repStart = i; pass = 1 }
            val volta = m.volta
            if (volta != null && volta != pass) {
                // saltar esta casilla: hasta la casilla que toca o hasta después de su barra de repetición
                var k = i + 1
                var target = -1
                while (k < n) {
                    val mk = events[k].m
                    if (mk.volta == pass) { target = k; break }
                    if (mk.volta == null && events[k - 1].m.repeatEnd) { target = k; break }
                    k++
                }
                if (target < 0) break
                i = target
                continue
            }
            out.add(i)
            if (jumped && fineMode && m.fine) break
            if (jumped && codaMode && m.toCoda) {
                val coda = events.indexOfFirst { it.marks?.coda == true }
                i = if (coda > i) coda else i + 1
                continue
            }
            if (m.repeatEnd && !jumped && i !in used) {
                used.add(i)
                pass++
                i = repStart
                continue
            }
            if (m.repeatEnd && i in used) pass = 1
            val j = m.jump
            if (j != null && !jumped) {
                jumped = true
                fineMode = j == Jump.DC_FINE || j == Jump.DS_FINE
                codaMode = j == Jump.DC_CODA || j == Jump.DS_CODA
                pass = maxVolta
                i = if (j == Jump.DC || j == Jump.DC_FINE || j == Jump.DC_CODA) 0
                else events.indexOfFirst { it.marks?.segno == true }.coerceAtLeast(0)
                continue
            }
            i++
        }
        return out
    }

    /** Tramos de tiempo de partitura en orden de interpretación. */
    private fun segments(idea: Idea, startIndex: Int, endTime: Fraction?): List<Pair<Fraction, Fraction>> {
        val events = idea.events
        val on = idea.onsets()
        val total = idea.totalLength()
        if (events.isEmpty()) return if (total > Fraction.ZERO) listOf(Fraction.ZERO to total) else emptyList()
        if (startIndex > 0 || endTime != null) {
            val a = on[startIndex.coerceIn(0, events.size - 1)]
            val b = endTime ?: total
            return if (b > a) listOf(a to b) else emptyList()
        }
        val order = playOrder(events)
        val segs = mutableListOf<Pair<Fraction, Fraction>>()
        var k = 0
        while (k < order.size) {
            var j = k
            while (j + 1 < order.size && order[j + 1] == order[j] + 1) j++
            segs.add(on[order[k]] to on[order[j] + 1])
            k = j + 1
        }
        // el pentagrama inferior puede ser más largo que el superior
        if (segs.isNotEmpty() && total > segs.last().second && order.last() == events.size - 1) {
            segs[segs.size - 1] = segs.last().first to total
        }
        return segs
    }

    // ---------- tempo ----------

    private class TempoMap(idea: Idea) {
        private val times = mutableListOf<Double>()     // inicio de tramo (redondas)
        private val bpms = mutableListOf<Double>()
        private val cum = mutableListOf<Double>()       // ms acumulados al inicio del tramo
        private val holds = mutableListOf<Pair<Double, Double>>()   // (momento, ms extra)

        init {
            val ev = idea.events
            val on = idea.onsets()
            val base = idea.playback.tempo.toDouble().coerceIn(20.0, 400.0)
            times.add(0.0); bpms.add(base)
            rebuild()
            var current = base
            var lastSet = base
            var i = 0
            while (i < ev.size) {
                val m = ev[i].m
                val t = on[i].toDouble()
                m.tempo?.let { current = it.toDouble().coerceIn(20.0, 400.0); lastSet = current; add(t, current) }
                when (m.tempoMark) {
                    TempoMark.A_TEMPO -> { current = lastSet; add(t, current) }
                    TempoMark.RIT, TempoMark.ACCEL -> {
                        var k = i + 1
                        while (k < ev.size && ev[k].marks?.tempo == null && ev[k].marks?.tempoMark == null) k++
                        val end = on[k.coerceAtMost(ev.size)].toDouble()
                        val target = current * (if (m.tempoMark == TempoMark.RIT) 0.72 else 1.3)
                        val steps = 16
                        for (s in 0 until steps) {
                            val f = s / steps.toDouble()
                            add(t + (end - t) * f, current + (target - current) * (f + 0.5 / steps))
                        }
                        current = target
                        add(end, current)
                    }
                    null -> {}
                }
                i++
            }
            // calderones: el evento dura el doble
            for (s in 0 until idea.staffCount) {
                val list = idea.staff(s)
                val o = Idea.onsetsOf(list)
                list.forEachIndexed { k, e ->
                    if (Articulation.FERMATA in e.articulations) {
                        val endT = o[k + 1].toDouble()
                        val extra = msBetween(o[k].toDouble(), endT)
                        if (holds.none { Math.abs(it.first - endT) < 1e-9 }) holds.add(endT to extra)
                    }
                }
            }
            holds.sortBy { it.first }
        }

        private fun add(t: Double, bpm: Double) {
            if (times.isNotEmpty() && Math.abs(times.last() - t) < 1e-12) {
                bpms[bpms.size - 1] = bpm
            } else if (t > times.last()) {
                times.add(t); bpms.add(bpm)
            }
            rebuild()
        }

        private fun rebuild() {
            cum.clear()
            var acc = 0.0
            for (k in times.indices) {
                cum.add(acc)
                if (k + 1 < times.size) acc += (times[k + 1] - times[k]) * 4 * 60000.0 / bpms[k]
            }
        }

        private fun rawMs(t: Double): Double {
            var k = times.size - 1
            while (k > 0 && times[k] > t) k--
            return cum[k] + (t - times[k]) * 4 * 60000.0 / bpms[k]
        }

        fun msBetween(a: Double, b: Double) = rawMs(b) - rawMs(a)

        /** ms desde el principio hasta t (incluye los calderones anteriores o en t). */
        fun ms(t: Double): Double {
            var extra = 0.0
            for ((h, x) in holds) if (h <= t + 1e-9) extra += x
            return rawMs(t) + extra
        }
    }

    /** Swing: desplaza las corcheas a contratiempo dentro de cada negra. */
    private fun swingWarp(t: Fraction, bars: Bars, swing: Swing): Double {
        val td = t.toDouble()
        if (swing == Swing.NONE) return td
        val bar = bars.at(t)
        if (bar.sig.den > 4 || bar.sig.isCompound) return td
        val pos = Meter.posInBar(bar, t).toDouble()
        val beat = 0.25
        val q = pos % beat
        val beatStart = pos - q
        val r = swing.ratio
        val warped = if (q < beat / 2) q * (r / 0.5) else r * beat + (q - beat / 2) * ((1 - r) / 0.5)
        return td - pos + beatStart + warped
    }

    // ---------- dinámicas ----------

    /** Velocidad base (por dinámica y reguladores) de cada evento de un pentagrama. */
    private fun dynamicsOf(list: List<NoteEvent>): IntArray {
        val vel = IntArray(list.size)
        var level = Dynamic.MF.velocity
        var i = 0
        while (i < list.size) {
            val e = list[i]
            e.dynamic?.let { d ->
                level = when (d) {
                    Dynamic.SFZ, Dynamic.FP -> level
                    else -> d.velocity
                }
            }
            vel[i] = when (e.dynamic) { Dynamic.SFZ -> Dynamic.SFZ.velocity; Dynamic.FP -> Dynamic.F.velocity; else -> level }
            if (e.dynamic == Dynamic.FP) level = Dynamic.P.velocity
            val hp = e.hairpin
            if (hp != null) {
                var k = i + 1
                while (k < list.size && list[k].dynamic == null && list[k].hairpin == null) k++
                val target = list.getOrNull(k)?.dynamic?.velocity ?: (level + if (hp == Hairpin.CRESC) 28 else -28)
                val span = (k - i).coerceAtLeast(1)
                for (j in i until k.coerceAtMost(list.size)) {
                    vel[j] = (level + (target - level) * (j - i) / span).coerceIn(20, 127)
                }
                level = target.coerceIn(20, 127)
                i = k
                continue
            }
            i++
        }
        return vel
    }

    private fun humanizeOf(id: Long, salt: Int): Double {
        var x = id * 6364136223846793005L + salt * 1442695040888963407L
        x = x xor (x ushr 33)
        return ((x and 0xFFFF).toDouble() / 0xFFFF) * 2 - 1
    }

    // ---------- construcción ----------

    private class ScoreNote(val ch: Int, val key: Int, val vel: Int, val a: Fraction, val b: Fraction, val shortenMs: Double = 25.0, val jitter: Double = 0.0)

    private class ChordSpan(val start: Fraction, val end: Fraction, val chord: ParsedChord, val voicing: Voicing)

    fun build(idea: Idea, startIndex: Int = 0, endTime: Fraction? = null): Plan? {
        val events = idea.events
        if (events.isEmpty() && (!idea.grandStaff || idea.lower.isEmpty())) return null
        val pb = idea.playback
        val bars = Bars.of(idea)
        val tempo = TempoMap(idea)
        val segs = segments(idea, startIndex, endTime)
        if (segs.isEmpty()) return null

        // inicio en ms de cada tramo
        val segStartMs = DoubleArray(segs.size)
        run {
            var acc = LEAD_IN_MS.toDouble()
            for ((k, s) in segs.withIndex()) {
                segStartMs[k] = acc
                acc += tempo.ms(swingWarp(s.second, bars, pb.swing)) - tempo.ms(swingWarp(s.first, bars, pb.swing))
            }
        }
        fun perf(k: Int, t: Fraction): Double =
            segStartMs[k] + tempo.ms(swingWarp(t, bars, pb.swing)) - tempo.ms(swingWarp(segs[k].first, bars, pb.swing))

        val out = mutableListOf<PerfNote>()
        val highlight = mutableListOf<Pair<Long, Int>>()

        fun emit(k: Int, n: ScoreNote) {
            val s = segs[k]
            if (n.b <= s.first || n.a >= s.second) return
            val a = Fraction.max(n.a, s.first)
            val b = Fraction.min(n.b, s.second)
            val on = perf(k, a) + n.jitter
            val off = maxOf(on + 20, perf(k, b) - n.shortenMs)
            out.add(PerfNote(n.ch, n.key, n.vel.coerceIn(1, 127), on.toLong(), off.toLong()))
        }

        // ---- melodía y pentagrama inferior ----
        for (staff in 0 until idea.staffCount) {
            val list = idea.staff(staff)
            val on = Idea.onsetsOf(list)
            val dyn = dynamicsOf(list)
            val ch = if (staff == 0) CH_MELODY else CH_LOWER
            for ((k, s) in segs.withIndex()) {
                var i = list.indices.firstOrNull { on[it] >= s.first } ?: continue
                while (i < list.size && on[i] < s.second) {
                    val e = list[i]
                    if (staff == 0) highlight.add(perf(k, on[i]).toLong() to i)
                    if (!e.isRest) {
                        var vel = dyn[i]
                        if (Articulation.ACCENT in e.articulations) vel += 18
                        if (Articulation.MARCATO in e.articulations) vel += 28
                        val jitter = if (pb.humanize) humanizeOf(e.id, 1) * 7 else 0.0
                        if (pb.humanize) vel += (humanizeOf(e.id, 2) * 5).toInt()
                        for (p in e.pitches) {
                            // ligaduras de prolongación (dentro del tramo)
                            var j = i
                            while (list[j].tieToNext && j + 1 < list.size && on[j + 1] < s.second &&
                                list[j + 1].pitches.any { it.midi == p.midi }
                            ) j++
                            // si la nota viene ligada de la anterior, ya sonó
                            val prev = list.getOrNull(i - 1)
                            if (i > 0 && on[i] > s.first && prev != null && prev.tieToNext && prev.pitches.any { it.midi == p.midi }) continue
                            val endE = list[j]
                            var end = on[j + 1]
                            var shorten = 25.0
                            if (Articulation.STACCATO in endE.articulations) {
                                end = on[j] + endE.duration() * Fraction.of(1, 2)
                                shorten = 0.0
                            }
                            if (Articulation.TENUTO in endE.articulations || endE.slurToNext) shorten = 0.0
                            emit(k, ScoreNote(ch, p.midi, vel, on[i], end, shorten, jitter))
                        }
                    }
                    i++
                }
            }
        }

        // ---- acordes ----
        val spans = chordSpans(idea)
        val bassCh: Int? = when {
            pb.bassEnabled -> CH_BASS
            pb.pattern in setOf(AccompPattern.WALTZ, AccompPattern.POLKA, AccompPattern.TANGO) -> CH_CHORD
            else -> null
        }
        var prevVoicing: List<Int>? = null
        val accomp = mutableListOf<ScoreNote>()
        for ((si, span) in spans.withIndex()) {
            var voiced = ChordVoicer.voiceNear(span.chord, span.voicing, prevVoicing)
            if (pb.voicingStyle == VoicingStyle.OPEN) voiced = ChordVoicer.drop2(voiced)
            if (voiced.isEmpty()) continue
            prevVoicing = voiced
            val bass = ChordVoicer.bass(span.chord)
            val nextRoot = spans.getOrNull(si + 1)?.let { ChordVoicer.bass(it.chord) }
            renderPattern(idea, bars, span, voiced, bass, nextRoot, bassCh, accomp)
        }
        // ---- batería ----
        if (pb.drums != com.musyn.model.DrumStyle.NONE) {
            val total = idea.totalLength()
            var bar = bars.at(Fraction.ZERO)
            var guard = 0
            while (bar.start < total && guard++ < 5000) {
                for (h in Styles.drums(pb.drums, bar, pb.swing.ratio)) {
                    accomp.add(ScoreNote(CH_DRUMS, h.key, h.velocity, h.t, h.t + Fraction.of(1, 16), 0.0,
                        if (pb.humanize) humanizeOf(h.t.n * 31 + h.key, 3) * 5 else 0.0))
                }
                bar = bars.at(bar.end)
            }
        }
        for (n in accomp) for (k in segs.indices) emit(k, n)

        val channels = mapOf(
            CH_MELODY to ChannelSetup(pb.melodyInstrument.program, 0, pb.melodyVolume / 100f, 0f),
            CH_CHORD to ChannelSetup(pb.chordInstrument.program, 0, pb.chordVolume / 100f * 0.8f, -0.25f),
            CH_BASS to ChannelSetup(pb.bassInstrument.program, 0, pb.bassVolume / 100f, 0.1f),
            CH_LOWER to ChannelSetup(pb.lowerInstrument.program, 0, pb.melodyVolume / 100f * 0.9f, -0.1f),
            CH_DRUMS to ChannelSetup(0, 128, pb.drumVolume / 100f, 0f),
        )
        val end = (out.maxOfOrNull { it.offMs } ?: 0L) + 700
        val segEnd = (segStartMs.last() + tempo.ms(swingWarp(segs.last().second, bars, pb.swing)) -
            tempo.ms(swingWarp(segs.last().first, bars, pb.swing))).toLong()
        return Plan(out.sortedBy { it.onMs }, channels, highlight.sortedBy { it.first }, maxOf(end, segEnd + 400))
    }

    private fun chordSpans(idea: Idea): List<ChordSpan> {
        val marks = mutableListOf<Triple<Fraction, ParsedChord, Voicing>>()
        for (s in 0 until idea.staffCount) {
            val ev = idea.staff(s)
            val on = Idea.onsetsOf(ev)
            ev.forEachIndexed { i, e ->
                val c = e.chord ?: return@forEachIndexed
                val parsed = ChordParser.parse(c.text) ?: return@forEachIndexed
                marks.add(Triple(on[i], parsed, c.voicing))
            }
        }
        marks.sortBy { it.first }
        val dedup = marks.distinctBy { it.first }
        val total = idea.totalLength()
        return dedup.mapIndexedNotNull { k, (t, parsed, voicing) ->
            val end = if (k + 1 < dedup.size) dedup[k + 1].first else total
            if (parsed.noChord || end <= t) null else ChordSpan(t, end, parsed, voicing)
        }
    }

    private fun renderPattern(
        idea: Idea,
        bars: Bars,
        span: ChordSpan,
        chord: List<Int>,
        bass: Int,
        nextRoot: Int?,
        bassCh: Int?,
        out: MutableList<ScoreNote>,
    ) {
        val a = span.start
        val b = span.end
        val pattern = idea.playback.pattern
        val fifth = ChordVoicer.fifthBelowOrAbove(bass)
        fun chordAt(t0: Fraction, t1: Fraction, vel: Int, shortenMs: Double = 30.0) =
            chord.forEach { out.add(ScoreNote(CH_CHORD, it, vel, t0, t1, shortenMs)) }
        fun bassAt(key: Int, t0: Fraction, t1: Fraction, vel: Int) {
            if (bassCh != null) out.add(ScoreNote(bassCh, key, vel, t0, t1, 30.0))
        }
        fun nextOf(pts: List<Meter.GridPoint>, i: Int) = if (i + 1 < pts.size) pts[i + 1].t else b

        // plantillas de estilo
        Styles.template(pattern, 0)?.let {
            var bar = bars.at(a)
            var guard = 0
            while (bar.start < b && guard++ < 5000) {
                val full = bar.sig.length
                val base = bar.start - bar.offset
                for (h in Styles.template(pattern, bar.index)!!) {
                    val t = base + full * Fraction.of(Math.round(h.pos * 96), 96L)
                    if (t < a || t >= b || t < bar.start || t >= bar.end) continue
                    val e = Fraction.min(b, t + full * Fraction.of(Math.round(h.len * 96).coerceAtLeast(1L), 96L))
                    when (h.role) {
                        com.musyn.audio.Role.CHORD -> chordAt(t, e, h.velocity, 15.0)
                        com.musyn.audio.Role.ROOT -> bassAt(bass, t, e, h.velocity)
                        com.musyn.audio.Role.FIFTH -> bassAt(fifth, t, e, h.velocity)
                        com.musyn.audio.Role.OCTAVE -> bassAt(bass + 12, t, e, h.velocity)
                    }
                }
                bar = bars.at(bar.end)
            }
            // si el acorde empieza fuera de la rejilla, tocarlo al entrar
            if (out.none { it.a == a && it.ch == CH_CHORD }) chordAt(a, Fraction.min(b, a + Fraction.of(1, 8)), 70)
            return
        }

        when (pattern) {
            AccompPattern.SUSTAINED -> {
                chordAt(a, b, 72)
                bassLine(idea, bars, a, b, bass, fifth, nextRoot, bassCh, out)
            }
            AccompPattern.BEATS -> {
                val pts = Meter.grid(bars, a, b) { 1 }
                pts.forEachIndexed { i, p -> chordAt(p.t, nextOf(pts, i), if (p.beatIndex == 0) 80 else 66) }
                bassLine(idea, bars, a, b, bass, fifth, nextRoot, bassCh, out)
            }
            AccompPattern.ARPEGGIO -> {
                val pts = Meter.grid(bars, a, b) { beat -> Meter.naturalSubdivision(idea.timeDen, beat) }
                val tones = chord.sorted()
                pts.forEachIndexed { i, p ->
                    val next = nextOf(pts, i)
                    val ring = Fraction.min(b, next + (next - p.t))
                    out.add(ScoreNote(CH_CHORD, tones[i % tones.size], if (i % tones.size == 0) 76 else 64, p.t, ring, 20.0))
                }
                bassLine(idea, bars, a, b, bass, fifth, nextRoot, bassCh, out)
            }
            AccompPattern.WALTZ -> {
                val pts = Meter.grid(bars, a, b) { 1 }
                pts.forEachIndexed { i, p ->
                    val next = nextOf(pts, i)
                    when {
                        p.beatIndex == 0 -> if (bassCh != null) bassAt(bass, p.t, next, 88) else chordAt(p.t, next, 70)
                        p.beatIndex < 0 -> { chordAt(p.t, next, 66); bassAt(bass, p.t, next, 82) }
                        else -> chordAt(p.t, next, 62, 120.0)
                    }
                }
            }
            AccompPattern.POLKA -> {
                val pts = Meter.grid(bars, a, b) { 2 }
                var count = 0
                pts.forEachIndexed { i, p ->
                    val next = nextOf(pts, i)
                    if (p.sub == 0 || p.beatIndex < 0) {
                        val key = if (count++ % 2 == 0) bass else fifth
                        if (bassCh != null) bassAt(key, p.t, next, 90) else chordAt(p.t, next, 70)
                        if (p.beatIndex < 0) chordAt(p.t, next, 60, 100.0)
                    } else chordAt(p.t, next, 64, 100.0)
                }
            }
            AccompPattern.BULERIA, AccompPattern.SOLEA -> {
                var bar = bars.at(a)
                var guard = 0
                while (bar.start < b && guard++ < 5000) {
                    val unit = Fraction.of(1, bar.sig.den)
                    for ((k, accent) in Styles.flamenco(pattern, bar)) {
                        val t = bar.start - bar.offset + unit * k.toLong()
                        if (t < a || t >= b || t < bar.start || t >= bar.end) continue
                        val e = Fraction.min(b, t + unit)
                        chordAt(t, e, if (accent) 96 else 58, 40.0)
                        if (accent) bassAt(bass, t, e, 84)
                    }
                    bar = bars.at(bar.end)
                }
                if (out.none { it.a == a && it.ch == CH_CHORD }) chordAt(a, Fraction.min(b, a + Fraction.of(1, 8)), 70)
            }
            else -> chordAt(a, b, 72)
        }
    }

    /** Línea de bajo según el estilo elegido. */
    private fun bassLine(
        idea: Idea, bars: Bars, a: Fraction, b: Fraction, root: Int, fifth: Int, nextRoot: Int?, bassCh: Int?,
        out: MutableList<ScoreNote>,
    ) {
        val ch = bassCh ?: return
        when (idea.playback.bassStyle) {
            BassStyle.ROOT -> {
                val pts = Meter.grid(bars, a, b) { 1 }.filter { it.beatIndex <= 0 }
                pts.forEachIndexed { i, p ->
                    val next = if (i + 1 < pts.size) pts[i + 1].t else b
                    out.add(ScoreNote(ch, root, 84, p.t, next, 30.0))
                }
            }
            BassStyle.ALTERNATE -> {
                val pts = Meter.grid(bars, a, b) { 1 }
                val strong = pts.filter { it.beatIndex <= 0 || (bars.at(it.t).sig.num >= 4 && it.beatIndex == Meter.grouping(bars.at(it.t).sig).size / 2) }
                strong.forEachIndexed { i, p ->
                    val next = if (i + 1 < strong.size) strong[i + 1].t else b
                    out.add(ScoreNote(ch, if (i % 2 == 0) root else fifth, if (i % 2 == 0) 88 else 76, p.t, next, 30.0))
                }
            }
            BassStyle.WALKING -> {
                val pts = Meter.grid(bars, a, b) { 1 }
                val third = root + 4
                val line = listOf(root, root + 2, third, fifth.let { if (it < root) it + 12 else it }, root + 9, root + 7)
                pts.forEachIndexed { i, p ->
                    val next = if (i + 1 < pts.size) pts[i + 1].t else b
                    val last = i == pts.size - 1
                    val key = when {
                        i == 0 -> root
                        last && nextRoot != null -> if (nextRoot > root) nextRoot - 1 else nextRoot + 1
                        else -> line[i % line.size]
                    }
                    out.add(ScoreNote(ch, key, if (i == 0) 90 else 76, p.t, next, 40.0))
                }
            }
        }
    }

    // ---- previsualización ----

    fun previewNote(midi: Int, instrument: Instrument, volume: Int): Plan =
        Plan(
            listOf(PerfNote(CH_MELODY, midi, 100, 40, 700)),
            mapOf(CH_MELODY to ChannelSetup(instrument.program, 0, volume / 100f)),
            emptyList(), 1200,
        )

    fun previewNotes(midis: List<Int>, instrument: Instrument, volume: Int): Plan =
        Plan(
            midis.map { PerfNote(CH_MELODY, it, 96, 40, 750) },
            mapOf(CH_MELODY to ChannelSetup(instrument.program, 0, volume / 100f)),
            emptyList(), 1300,
        )

    fun previewChord(chord: ParsedChord, voicing: Voicing, idea: Idea): Plan? {
        val notes = ChordVoicer.voice(chord, voicing, null)
        if (notes.isEmpty()) return null
        val pb = idea.playback
        val list = notes.map { PerfNote(CH_CHORD, it, 80, 40, 1400) }.toMutableList()
        if (pb.bassEnabled) list.add(PerfNote(CH_BASS, ChordVoicer.bass(chord), 85, 40, 1400))
        return Plan(
            list,
            mapOf(
                CH_CHORD to ChannelSetup(pb.chordInstrument.program, 0, maxOf(60, pb.chordVolume) / 100f),
                CH_BASS to ChannelSetup(pb.bassInstrument.program, 0, maxOf(60, pb.bassVolume) / 100f),
            ),
            emptyList(), 2000,
        )
    }
}
