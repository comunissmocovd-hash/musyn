package com.musyn

import com.musyn.model.ChordParser
import com.musyn.model.ChordVoicer
import com.musyn.model.DemoIdea
import com.musyn.model.Durations
import com.musyn.model.Fraction
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.Lyrics
import com.musyn.model.Meter
import com.musyn.model.NoteEvent
import com.musyn.model.NoteValue
import com.musyn.model.Pitch
import com.musyn.model.Step
import com.musyn.model.TransposeDirection
import com.musyn.model.Transposer
import com.musyn.model.TupletRef
import com.musyn.model.Voicing
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChordParserTest {

    private fun iv(s: String) = ChordParser.parse(s)?.intervals

    @Test fun triads() {
        assertEquals(listOf(0, 4, 7), iv("C"))
        assertEquals(listOf(0, 3, 7), iv("Am"))
        assertEquals(listOf(0, 3, 7), iv("Amin"))
        assertEquals(listOf(0, 3, 7), iv("A-"))
        assertEquals(listOf(0, 3, 6), iv("Bdim"))
        assertEquals(listOf(0, 3, 6), iv("B°"))
        assertEquals(listOf(0, 4, 8), iv("Caug"))
        assertEquals(listOf(0, 4, 8), iv("C+"))
        assertEquals(listOf(0, 7), iv("E5"))
        assertEquals(listOf(0, 2, 7), iv("Dsus2"))
        assertEquals(listOf(0, 5, 7), iv("Dsus4"))
        assertEquals(listOf(0, 5, 7), iv("Dsus"))
        assertEquals(listOf(0, 4, 7), iv("Cmaj"))
    }

    @Test fun sixthsAndSevenths() {
        assertEquals(listOf(0, 4, 7, 9), iv("C6"))
        assertEquals(listOf(0, 3, 7, 9), iv("Cm6"))
        assertEquals(listOf(0, 4, 7, 9, 14), iv("C6/9"))
        assertEquals(listOf(0, 4, 7, 9, 14), iv("C69"))
        assertEquals(listOf(0, 4, 7, 10), iv("G7"))
        assertEquals(listOf(0, 4, 7, 11), iv("Cmaj7"))
        assertEquals(listOf(0, 4, 7, 11), iv("CM7"))
        assertEquals(listOf(0, 4, 7, 11), iv("CΔ"))
        assertEquals(listOf(0, 4, 7, 11), iv("CΔ7"))
        assertEquals(listOf(0, 3, 7, 10), iv("Am7"))
        assertEquals(listOf(0, 3, 7, 10), iv("A-7"))
        assertEquals(listOf(0, 3, 7, 11), iv("CmMaj7"))
        assertEquals(listOf(0, 3, 7, 11), iv("Cm(maj7)"))
        assertEquals(listOf(0, 3, 6, 10), iv("Bm7b5"))
        assertEquals(listOf(0, 3, 6, 10), iv("Bø"))
        assertEquals(listOf(0, 3, 6, 10), iv("Bø7"))
        assertEquals(listOf(0, 3, 6, 9), iv("Bdim7"))
        assertEquals(listOf(0, 3, 6, 9), iv("B°7"))
        assertEquals(listOf(0, 5, 7, 10), iv("G7sus4"))
        assertEquals(listOf(0, 4, 8, 10), iv("C7#5"))
        assertEquals(listOf(0, 4, 8, 10), iv("C+7"))
        assertEquals(listOf(0, 4, 8, 10), iv("Caug7"))
    }

    @Test fun extensions() {
        assertEquals(listOf(0, 4, 7, 10, 14), iv("G9"))
        assertEquals(listOf(0, 4, 7, 11, 14), iv("Cmaj9"))
        assertEquals(listOf(0, 3, 7, 10, 14), iv("Dm9"))
        assertEquals(listOf(0, 4, 7, 10, 14, 17), iv("G11"))
        assertEquals(listOf(0, 3, 7, 10, 14, 17), iv("Dm11"))
        assertEquals(listOf(0, 4, 7, 10, 14, 21), iv("G13"))
        assertEquals(listOf(0, 4, 7, 11, 14, 21), iv("Cmaj13"))
        assertEquals(listOf(0, 3, 7, 10, 14, 17, 21), iv("Dm13"))
        assertEquals(listOf(0, 4, 7, 10, 13), iv("G7b9"))
        assertEquals(listOf(0, 4, 7, 10, 15), iv("G7#9"))
        assertEquals(listOf(0, 4, 7, 10, 13, 18), iv("G7(b9,#11)"))
        assertEquals(listOf(0, 4, 7, 10, 14, 18), iv("G9#11"))
        assertEquals(listOf(0, 4, 7, 10, 14, 18, 21), iv("G13#11"))
        assertEquals(listOf(0, 4, 7, 10, 20), iv("G7b13"))
        assertEquals(listOf(0, 4, 6, 10), iv("G7b5"))
        assertEquals(listOf(0, 4, 10, 13, 15, 20), iv("G7alt"))
        assertEquals(listOf(0, 4, 7, 14), iv("Cadd9"))
        assertEquals(listOf(0, 2, 4, 7), iv("Cadd2"))
        assertEquals(listOf(0, 3, 7, 14), iv("Cmadd9"))
        assertEquals(listOf(0, 4, 7, 17), iv("Cadd11"))
        assertEquals(listOf(0, 7, 10), iv("C7(no3)"))
        assertEquals(listOf(0, 4, 10), iv("C7no5"))
        assertEquals(listOf(0, 5, 7, 10, 14), iv("G9sus4"))
    }

    @Test fun rootsAndBass() {
        val c = ChordParser.parse("Bb7/Ab")!!
        assertEquals(Step.B, c.rootStep)
        assertEquals(-1, c.rootAlter)
        assertEquals(Step.A, c.bassStep)
        assertEquals(-1, c.bassAlter)
        assertEquals(10, c.rootPc)
        assertEquals(8, c.bassPc)
        val d = ChordParser.parse("F#m7/E")!!
        assertEquals(6, d.rootPc)
        assertEquals(4, d.bassPc)
        assertEquals(listOf(0, 3, 7, 10), d.intervals)
        assertEquals(listOf(0, 3, 7), iv("Ebm"))
        assertEquals(listOf(0, 4, 7), iv("C♯"))
        assertTrue(ChordParser.parse("N.C.")!!.noChord)
        assertTrue(ChordParser.parse("NC")!!.noChord)
    }

    @Test fun invalid() {
        assertNull(iv(""))
        assertNull(iv("H7"))
        assertNull(iv("Cxyz"))
        assertNull(iv("c"))
        assertNull(iv("C7/Z"))
        assertNull(iv("C8"))
    }

    @Test fun voicing() {
        val c = ChordParser.parse("C13")!!
        val full = ChordVoicer.voice(c, Voicing.FULL, null)
        val reduced = ChordVoicer.voice(c, Voicing.REDUCED, null)
        assertEquals(6, full.size)
        assertEquals(4, reduced.size)
        assertTrue(full.all { it in 48..80 })
        // la reducida conserva 3ª (E) y 7ª (Bb)
        assertTrue(reduced.any { it % 12 == 4 })
        assertTrue(reduced.any { it % 12 == 10 })
        assertEquals(36, ChordVoicer.bass(ChordParser.parse("C/E")!!) - 4)
    }
}

class MeterTest {
    private fun idea(num: Int, den: Int, grouping: String = "") =
        Idea(id = "x", title = "t", createdAt = 0, updatedAt = 0, timeNum = num, timeDen = den, grouping = grouping)

    @Test fun groupings() {
        assertEquals(listOf(1, 1, 1, 1), Meter.grouping(idea(4, 4)))
        assertEquals(listOf(3, 3), Meter.grouping(idea(6, 8)))
        assertEquals(listOf(3, 3, 3, 3), Meter.grouping(idea(12, 8)))
        assertEquals(listOf(2, 2, 3), Meter.grouping(idea(7, 8)))
        assertEquals(listOf(2, 3), Meter.grouping(idea(5, 8)))
        assertEquals(listOf(3, 2, 2), Meter.grouping(idea(7, 8, "3+2+2")))
        assertEquals(listOf(2, 2, 3), Meter.grouping(idea(7, 8, "3+3")))   // inválida -> automática
        assertTrue(idea(6, 8).isCompound)
        assertFalse(idea(3, 8).isCompound)
        assertFalse(idea(3, 4).isCompound)
    }

    @Test fun grid() {
        val i = idea(6, 8)
        val pts = Meter.grid(i, Fraction.ZERO, Fraction.of(3, 4)) { 1 }
        assertEquals(listOf(Fraction.ZERO, Fraction.of(3, 8)), pts.map { it.t })
        val sub = Meter.grid(i, Fraction.ZERO, Fraction.of(3, 4)) { b -> Meter.naturalSubdivision(i, b) }
        assertEquals(6, sub.size)
        val off = Meter.grid(idea(4, 4), Fraction.of(1, 8), Fraction.of(1, 2)) { 1 }
        assertEquals(-1, off.first().beatIndex)
        assertEquals(Fraction.of(1, 4), off[1].t)
    }

    @Test fun tupletDurations() {
        val t = TupletRef(1, 3, 2)
        val e = NoteEvent(1, Pitch(Step.C, 0, 4), NoteValue.EIGHTH, tuplet = t)
        assertEquals(Fraction.of(1, 12), e.duration())
        val q5 = NoteEvent(1, Pitch(Step.C, 0, 4), NoteValue.SIXTEENTH, tuplet = TupletRef(2, 5, 4))
        assertEquals(Fraction.of(1, 20), q5.duration())
        val sum = (1..5).fold(Fraction.ZERO) { acc, _ -> acc + q5.duration() }
        assertEquals(Fraction.of(1, 4), sum)
        assertEquals("3", t.label())
        assertEquals("5", TupletRef(2, 5, 4).label())
        assertEquals("2", TupletRef(3, 2, 3).label())
        assertEquals("5:3", TupletRef(4, 5, 3).label())
    }

    @Test fun decomposeAndFit() {
        assertEquals(listOf(NoteValue.HALF to 1), Durations.decompose(Fraction.of(3, 4)))
        assertEquals(listOf(NoteValue.WHOLE to 0, NoteValue.QUARTER to 0), Durations.decompose(Fraction.of(5, 4)))
        val base = idea(4, 4)
        var id = 100L
        val events = listOf(
            NoteEvent(1, Pitch(Step.C, 0, 4), NoteValue.HALF, dots = 1, lyric = "la"),
            NoteEvent(2, Pitch(Step.D, 0, 4), NoteValue.HALF),          // cruza la barra
            NoteEvent(3, Pitch(Step.E, 0, 4), NoteValue.QUARTER),
        )
        val i = base.copy(events = events)
        assertTrue(Durations.hasOverflow(i))
        val fit = Durations.fitToMeasures(i) { id++ }
        assertFalse(Durations.hasOverflow(fit))
        assertEquals(4, fit.events.size)
        assertTrue(fit.events[1].tieToNext)
        assertEquals(NoteValue.QUARTER, fit.events[1].value)
        assertEquals(NoteValue.QUARTER, fit.events[2].value)
        assertFalse(fit.events[2].tieToNext)
        assertEquals("la", fit.events[0].lyric)
    }

    @Test fun demoIsWellFormed() {
        val d = DemoIdea.create()
        assertFalse(Durations.hasOverflow(d))
        assertEquals(Fraction.of(4, 1), d.onsets().last())
        val keys = Meter.beamKeys(d)
        // corcheas del compás 1 (índices 1 y 2) comparten barra
        assertNotNull(keys[1])
        assertEquals(keys[1], keys[2])
        // tresillo
        assertEquals(keys[6], keys[8])
        // semicorcheas
        assertEquals(keys[11], keys[14])
    }

    @Test fun lyrics() {
        assertEquals(listOf("ca-", "mi-", "no", "al", "mar"), Lyrics.syllables("ca-mi-no al  mar"))
    }

    @Test fun json() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val d = DemoIdea.create()
        val text = json.encodeToString(Idea.serializer(), d)
        assertEquals(d, json.decodeFromString(Idea.serializer(), text))
        // archivos antiguos sin campos nuevos
        val old = """{"id":"a","title":"t","createdAt":1,"updatedAt":2,"events":[{"id":1,"pitch":{"step":"C","octave":4}}]}"""
        val parsed = json.decodeFromString(Idea.serializer(), old)
        assertEquals(1, parsed.events.size)
        assertEquals(NoteValue.QUARTER, parsed.events[0].value)
    }
}

class TransposerTest {
    @Test fun keys() {
        assertEquals(1 to 2, Transposer.interval(0, 2, TransposeDirection.UP, 0))           // C -> D
        assertEquals(-6 to -10, Transposer.interval(0, 2, TransposeDirection.DOWN, 0))
        assertEquals(-1 to -2, Transposer.interval(0, -2, TransposeDirection.NEAREST, 0))  // C -> Bb (abajo)
        assertEquals(4 to 7, Transposer.interval(0, 1, TransposeDirection.UP, 0))           // C -> G
        assertEquals(-3 to -5, Transposer.interval(0, 1, TransposeDirection.NEAREST, 0))
        assertEquals(7 to 12, Transposer.interval(0, 0, TransposeDirection.NEAREST, 1))
    }

    @Test fun pitches() {
        val fs = Transposer.transposePitch(Pitch(Step.F, 1, 4), 1, 2)
        assertEquals(Pitch(Step.G, 1, 4), fs)
        val bb = Transposer.transposePitch(Pitch(Step.C, 0, 5), -1, -2)
        assertEquals(Pitch(Step.B, -1, 4), bb)
        val b = Transposer.transposePitch(Pitch(Step.B, 0, 3), 1, 2)
        assertEquals(Pitch(Step.C, 1, 4), b)
    }

    @Test fun chords() {
        assertEquals("Bbm7", Transposer.transposeChordText("Cm7", -1, -2))
        assertEquals("A7/C#", Transposer.transposeChordText("G7/B", 1, 2))
        assertEquals("Ebmaj7(#11)", Transposer.transposeChordText("Dbmaj7(#11)", 1, 2))
        assertEquals("F#ø7", Transposer.transposeChordText("Eø7", 1, 2))
        assertEquals("N.C.", Transposer.transposeChordText("N.C.", 1, 2))
    }

    @Test fun wholeIdea() {
        val d = DemoIdea.create()  // Sol mayor
        val t = Transposer.transpose(d, -2, TransposeDirection.NEAREST, 0)  // a Si bemol
        assertEquals(-2, t.keyFifths)
        assertEquals("Bb", t.events[0].chord!!.text)
        assertEquals("D7/F#".let { "F7/A" }, t.events.first { it.chord?.text?.contains("/") == true }.chord!!.text)
        val before = d.events.mapNotNull { it.pitch?.midi }
        val after = t.events.mapNotNull { it.pitch?.midi }
        assertTrue(before.zip(after).all { (a, b) -> b - a == 3 })
        assertEquals(KeySig.tonicPc(-2), 10)
    }
}
