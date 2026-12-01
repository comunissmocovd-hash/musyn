package com.musyn.audio

import com.musyn.model.AccompPattern
import com.musyn.model.ChordParser
import com.musyn.model.ChordVoicer
import com.musyn.model.Fraction
import com.musyn.model.Idea
import com.musyn.model.Instrument
import com.musyn.model.Meter
import com.musyn.model.ParsedChord
import com.musyn.model.Voicing

/**
 * Convierte una idea en un archivo MIDI con tres canales:
 * 0 = melodía, 1 = acordes, 2 = bajo.
 */
object Sequencer {
    const val PPQ = 960
    private const val WHOLE = PPQ * 4L
    private const val LEAD_IN_MS = 200L

    private const val CH_MELODY = 0
    private const val CH_CHORD = 1
    private const val CH_BASS = 2

    class Plan(val midi: ByteArray, private val onsets: List<Pair<Long, Int>>, val totalMs: Long) {
        fun indexAt(ms: Long): Int? = onsets.lastOrNull { it.first <= ms }?.second
    }

    private fun ticks(f: Fraction): Long = f.n * WHOLE / f.d

    private class ChordSpan(val start: Fraction, val end: Fraction, val chord: ParsedChord, val voicing: Voicing)

    fun build(idea: Idea, startIndex: Int = 0): Plan? {
        val events = idea.events
        if (events.isEmpty()) return null
        val start = startIndex.coerceIn(0, events.size - 1)
        val onsets = idea.onsets()
        val total = onsets.last()
        val s = onsets[start]
        val pb = idea.playback
        val msPerTick = 60_000.0 / (pb.tempo * PPQ)
        val lead = (LEAD_IN_MS / msPerTick).toLong()
        fun place(t: Fraction): Long = lead + ticks(t - s)

        val w = MidiWriter(PPQ)
        w.tempo(0, pb.tempo)
        setupChannel(w, CH_MELODY, pb.melodyInstrument, pb.melodyVolume)
        setupChannel(w, CH_CHORD, pb.chordInstrument, pb.chordVolume)
        setupChannel(w, CH_BASS, pb.bassInstrument, pb.bassVolume)

        // Melodía (las notas ligadas se funden en una sola)
        val gap = PPQ / 32L
        var i = start
        while (i < events.size) {
            val e = events[i]
            val p = e.pitch
            if (p == null) { i++; continue }
            var j = i
            while (events[j].tieToNext && j + 1 < events.size && events[j + 1].pitch?.midi == p.midi) j++
            val end = onsets[j] + events[j].duration()
            w.note(CH_MELODY, p.midi, 96, place(onsets[i]), place(end) - gap)
            i = j + 1
        }

        // Acordes: cada acorde suena desde su nota hasta el siguiente acorde (o el final).
        val spans = chordSpans(idea, onsets, total)
        val addNote = { ch: Int, key: Int, vel: Int, t0: Fraction, t1: Fraction, shorten: Long ->
            if (t1 > s) {
                val a = Fraction.max(t0, s)
                w.note(ch, key, vel, place(a), place(t1) - shorten)
            }
        }
        val bassCh: Int? = when {
            pb.bassEnabled -> CH_BASS
            pb.pattern == AccompPattern.WALTZ || pb.pattern == AccompPattern.POLKA -> CH_CHORD
            else -> null
        }
        var center: Double? = null
        for (span in spans) {
            if (span.end <= s) {
                // Mantener continuidad de la disposición aunque no suene.
                val v = ChordVoicer.voice(span.chord, span.voicing, center)
                if (v.isNotEmpty()) center = v.average()
                continue
            }
            val voiced = ChordVoicer.voice(span.chord, span.voicing, center)
            if (voiced.isEmpty()) continue
            center = voiced.average()
            val bass = ChordVoicer.bass(span.chord)
            renderPattern(idea, span, voiced, bass, bassCh, addNote)
        }

        val endTick = place(total) + PPQ
        val onsetMs = (start until events.size).map { i -> (place(onsets[i]) * msPerTick).toLong() to i }
        return Plan(w.toBytes(endTick), onsetMs, (endTick * msPerTick).toLong())
    }

    private fun setupChannel(w: MidiWriter, ch: Int, inst: Instrument, volume: Int) {
        w.program(0, ch, inst.program)
        w.controller(0, ch, 7, volume * 127 / 100)
        w.controller(0, ch, 10, when (ch) { CH_MELODY -> 64; CH_CHORD -> 52; else -> 72 })
    }

    private fun chordSpans(idea: Idea, onsets: List<Fraction>, total: Fraction): List<ChordSpan> {
        val marks = idea.events.mapIndexedNotNull { i, e ->
            val c = e.chord ?: return@mapIndexedNotNull null
            val parsed = ChordParser.parse(c.text) ?: return@mapIndexedNotNull null
            Triple(onsets[i], parsed, c.voicing)
        }
        return marks.mapIndexedNotNull { k, (t, parsed, voicing) ->
            val end = if (k + 1 < marks.size) marks[k + 1].first else total
            if (parsed.noChord || end <= t) null else ChordSpan(t, end, parsed, voicing)
        }
    }

    private fun renderPattern(
        idea: Idea,
        span: ChordSpan,
        chord: List<Int>,
        bass: Int,
        bassCh: Int?,
        add: (Int, Int, Int, Fraction, Fraction, Long) -> Unit,
    ) {
        val a = span.start
        val b = span.end
        val measure = idea.measureLength
        val gap = PPQ / 24L
        fun chordAt(t0: Fraction, t1: Fraction, vel: Int, shorten: Long = gap) =
            chord.forEach { add(CH_CHORD, it, vel, t0, t1, shorten) }
        fun nextOf(pts: List<Meter.GridPoint>, i: Int) = if (i + 1 < pts.size) pts[i + 1].t else b

        when (idea.playback.pattern) {
            AccompPattern.SUSTAINED -> {
                chordAt(a, b, 72, gap)
                bassCh?.let { ch -> sustainedBass(a, b, measure, bass, ch, add) }
            }

            AccompPattern.BEATS -> {
                val pts = Meter.grid(idea, a, b) { 1 }
                pts.forEachIndexed { i, p ->
                    chordAt(p.t, nextOf(pts, i), if (p.beatIndex == 0) 80 else 66)
                }
                bassCh?.let { ch -> sustainedBass(a, b, measure, bass, ch, add) }
            }

            AccompPattern.ARPEGGIO -> {
                val pts = Meter.grid(idea, a, b) { beat -> Meter.naturalSubdivision(idea, beat) }
                val tones = chord.sorted()
                pts.forEachIndexed { i, p ->
                    val next = nextOf(pts, i)
                    val ring = Fraction.min(b, next + (next - p.t))
                    add(CH_CHORD, tones[i % tones.size], if (i % tones.size == 0) 76 else 64, p.t, ring, gap)
                }
                bassCh?.let { ch -> sustainedBass(a, b, measure, bass, ch, add) }
            }

            AccompPattern.WALTZ -> {
                // pulso 1: bajo; resto de pulsos: acorde
                val pts = Meter.grid(idea, a, b) { 1 }
                pts.forEachIndexed { i, p ->
                    val next = nextOf(pts, i)
                    when {
                        p.beatIndex == 0 -> {
                            if (bassCh != null) add(bassCh, bass, 88, p.t, next, gap) else chordAt(p.t, next, 70)
                        }
                        p.beatIndex < 0 -> {
                            chordAt(p.t, next, 66)
                            bassCh?.let { add(it, bass, 82, p.t, next, gap) }
                        }
                        else -> chordAt(p.t, next, 62, PPQ / 6L)
                    }
                }
            }

            AccompPattern.POLKA -> {
                // pulso: bajo alternando fundamental y quinta; contratiempo: acorde corto
                val pts = Meter.grid(idea, a, b) { 2 }
                val fifth = ChordVoicer.fifthBelowOrAbove(bass)
                var bassCount = 0
                pts.forEachIndexed { i, p ->
                    val next = nextOf(pts, i)
                    if (p.sub == 0 || p.beatIndex < 0) {
                        val key = if (bassCount % 2 == 0) bass else fifth
                        bassCount++
                        if (bassCh != null) add(bassCh, key, 90, p.t, next, gap) else chordAt(p.t, next, 70)
                        if (p.beatIndex < 0) chordAt(p.t, next, 60, PPQ / 8L)
                    } else {
                        chordAt(p.t, next, 64, PPQ / 8L)
                    }
                }
            }
        }
    }

    /** Puntos de una rejilla regular (absoluta desde el inicio) dentro de [a, b). Incluye a. */
    private fun grid(a: Fraction, b: Fraction, step: Fraction): List<Fraction> {
        val out = mutableListOf(a)
        var k = (a / step).floor() + 1
        while (true) {
            val t = step * k
            if (t >= b) break
            if (t > a) out.add(t)
            k++
        }
        return out
    }

    /** Bajo mantenido, re-atacado en cada tiempo fuerte del compás. */
    private fun sustainedBass(
        a: Fraction, b: Fraction, measure: Fraction, bass: Int, ch: Int,
        add: (Int, Int, Int, Fraction, Fraction, Long) -> Unit,
    ) {
        val pts = grid(a, b, measure)
        pts.forEachIndexed { i, t ->
            val next = if (i + 1 < pts.size) pts[i + 1] else b
            add(ch, bass, 84, t, next, PPQ / 24L)
        }
    }

    // ---- Previsualización de una nota o un acorde ----

    fun previewNote(midi: Int, instrument: Instrument, volume: Int): ByteArray {
        val w = MidiWriter(PPQ)
        w.tempo(0, 120)
        setupChannel(w, CH_MELODY, instrument, volume)
        val lead = PPQ / 8L
        w.note(CH_MELODY, midi, 100, lead, lead + PPQ)
        return w.toBytes(lead + PPQ + PPQ / 2)
    }

    fun previewChord(chord: ParsedChord, voicing: Voicing, idea: Idea): ByteArray? {
        val notes = ChordVoicer.voice(chord, voicing, null)
        if (notes.isEmpty()) return null
        val pb = idea.playback
        val w = MidiWriter(PPQ)
        w.tempo(0, 120)
        setupChannel(w, CH_CHORD, pb.chordInstrument, pb.chordVolume.coerceAtLeast(60))
        setupChannel(w, CH_BASS, pb.bassInstrument, pb.bassVolume.coerceAtLeast(60))
        val lead = PPQ / 8L
        val end = lead + PPQ * 2
        notes.forEach { w.note(CH_CHORD, it, 80, lead, end) }
        if (pb.bassEnabled) w.note(CH_BASS, ChordVoicer.bass(chord), 85, lead, end)
        return w.toBytes(end + PPQ / 2)
    }
}
