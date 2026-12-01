package com.musyn

import com.musyn.audio.ChannelSetup
import com.musyn.audio.PerfNote
import com.musyn.audio.Sequencer
import com.musyn.audio.SoundBank
import com.musyn.audio.Synth
import com.musyn.export.Abc
import com.musyn.export.MusicXml
import com.musyn.export.PlainText
import com.musyn.model.AccompPattern
import com.musyn.model.Bars
import com.musyn.model.BassStyle
import com.musyn.model.ChordParser
import com.musyn.model.DemoIdea
import com.musyn.model.DiagramType
import com.musyn.model.Diagrams
import com.musyn.model.DrumStyle
import com.musyn.model.Durations
import com.musyn.model.Dynamic
import com.musyn.model.EventMarks
import com.musyn.model.Fraction
import com.musyn.model.Harmony
import com.musyn.model.Idea
import com.musyn.model.Jump
import com.musyn.model.KeySig
import com.musyn.model.Mode
import com.musyn.model.Motif
import com.musyn.model.NoteEvent
import com.musyn.model.NoteValue
import com.musyn.model.Pitch
import com.musyn.model.Ranges
import com.musyn.model.Step
import com.musyn.model.Swing
import com.musyn.model.TimeSig
import com.musyn.model.TransposingInstrument
import com.musyn.model.Transposer
import com.musyn.model.VoicingStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import javax.xml.parsers.DocumentBuilderFactory

private val out = File("build/test-out").apply { mkdirs() }

private fun base(events: List<NoteEvent> = emptyList()) =
    Idea(id = "t", title = "t", createdAt = 0, updatedAt = 0, events = events)

private var nid = 1L
private fun q(step: Step, oct: Int = 4, v: NoteValue = NoteValue.QUARTER, marks: EventMarks? = null) =
    NoteEvent(nid++, Pitch(step, 0, oct), v, marks = marks)

class BarsTest {
    @Test fun pickup() {
        val i = base(List(9) { q(Step.C) }).copy(pickup = 1)
        val bars = Bars.of(i)
        assertEquals(0, bars.list[0].number)
        assertEquals(Fraction.of(1, 4), bars.list[0].length)
        assertEquals(1, bars.list[1].number)
        assertEquals(Fraction.of(1, 4), bars.list[1].start)
        assertTrue(bars.list[0].isPickup)
        assertFalse(Durations.hasOverflow(i))
    }

    @Test fun timeChange() {
        val ev = List(4) { q(Step.C) } + q(Step.D, marks = EventMarks(timeSig = TimeSig(3, 4))) + List(5) { q(Step.E) }
        val i = base(ev)
        val bars = Bars.of(i)
        assertEquals(Fraction.of(1, 1), bars.list[1].start)
        assertEquals(Fraction.of(3, 4), bars.list[1].length)
        assertEquals(3, bars.list[1].sig.num)
        assertEquals(Fraction.of(7, 4), bars.list[2].start)
    }
}

class PlayOrderTest {
    @Test fun repeatsAndVoltas() {
        val order = Sequencer.playOrder(DemoIdea.createPiano().events)
        // anacrusa, compases 1-2, casilla 1, vuelta, compases 1-2, casilla 2
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 1, 2, 3, 4, 5, 6, 7, 10, 11, 12), order)
    }

    @Test fun daCapoAlFine() {
        val ev = listOf(q(Step.C), q(Step.D, marks = EventMarks(fine = true)), q(Step.E), q(Step.F, marks = EventMarks(jump = Jump.DC_FINE)))
        assertEquals(listOf(0, 1, 2, 3, 0, 1), Sequencer.playOrder(ev))
    }

    @Test fun dalSegnoAlCoda() {
        val ev = listOf(
            q(Step.C), q(Step.D, marks = EventMarks(segno = true)), q(Step.E, marks = EventMarks(toCoda = true)),
            q(Step.F, marks = EventMarks(jump = Jump.DS_CODA)), q(Step.G, marks = EventMarks(coda = true)), q(Step.A),
        )
        assertEquals(listOf(0, 1, 2, 3, 1, 2, 4, 5), Sequencer.playOrder(ev))
    }

    @Test fun simpleRepeat() {
        val ev = listOf(q(Step.C), q(Step.D, marks = EventMarks(repeatEnd = true)), q(Step.E))
        assertEquals(listOf(0, 1, 0, 1, 2), Sequencer.playOrder(ev))
    }
}

class HarmonyTest {
    private fun an(text: String, fifths: Int = 0, mode: Mode = Mode.MAJOR) =
        Harmony.analyze(ChordParser.parse(text)!!, fifths, mode)!!

    @Test fun romanNumerals() {
        assertEquals("I", an("C").numeral)
        assertEquals("ii7", an("Dm7").numeral)
        assertEquals("V7", an("G7").numeral)
        assertEquals("viiø7", an("Bm7b5").numeral)
        assertEquals("V7/V", an("D7").numeral)
        assertEquals("V7/ii", an("A7").numeral)
        assertEquals("♭VII", an("Bb").numeral)
        assertTrue(an("Bb").note!!.contains("préstamo"))
        assertEquals("i", an("Am", 0, Mode.MINOR).numeral)
        assertEquals("V7", an("E7", 0, Mode.MINOR).numeral)
        assertEquals("T", an("Am").function)
        assertEquals("D", an("G7").function)
        assertEquals("S", an("F").function)
    }

    @Test fun chordTones() {
        val c = ChordParser.parse("C")!!
        assertEquals(Harmony.ToneKind.CHORD, Harmony.classify(4, c))
        assertEquals(Harmony.ToneKind.TENSION, Harmony.classify(2, c))
        assertEquals(Harmony.ToneKind.OUTSIDE, Harmony.classify(5, c))
        assertEquals(Harmony.ToneKind.OUTSIDE, Harmony.classify(1, c))
        assertEquals(Harmony.ToneKind.TENSION, Harmony.classify(1, ChordParser.parse("G7")!!.let { ChordParser.parse("C7")!! }))
    }

    @Test fun reharm() {
        val s = Harmony.reharmonize(ChordParser.parse("G7")!!, ChordParser.parse("C"), 0, Mode.MAJOR)
        val texts = s.map { it.text }
        assertTrue(texts.toString(), "Db7" in texts)
        assertTrue(texts.toString(), "Dm7" in texts)
        assertTrue(s.all { ChordParser.parse(it.text) != null })
        val c = Harmony.reharmonize(ChordParser.parse("C")!!, null, 0, Mode.MAJOR).map { it.text }
        assertTrue(c.toString(), "Am7" in c && "Ab" in c && "Bb" in c && "Fm" in c)
    }

    @Test fun secondVoice() {
        val ev = listOf(
            NoteEvent(1, Pitch(Step.E, 0, 5), chord = com.musyn.model.ChordInstance("C")),
            NoteEvent(2, Pitch(Step.D, 0, 5)),
            NoteEvent(3, Pitch(Step.C, 0, 5)),
        )
        val r = Harmony.secondVoice(base(ev), 0, 0, 2, Harmony.SecondVoice.THIRD_BELOW)
        assertEquals(Pitch(Step.C, 0, 5), r.events[0].extra.single())
        // D sobre C: la tercera B choca → se busca nota del acorde (G o A...) por debajo
        assertEquals(1, r.events[1].extra.size)
        assertEquals(Pitch(Step.A, 0, 4), r.events[2].extra.single())
    }

    @Test fun modeChange() {
        val ev = listOf(
            NoteEvent(1, Pitch(Step.E, 0, 4), chord = com.musyn.model.ChordInstance("C")),
            NoteEvent(2, Pitch(Step.A, 0, 4), chord = com.musyn.model.ChordInstance("F")),
            NoteEvent(3, Pitch(Step.B, 0, 4), chord = com.musyn.model.ChordInstance("G7")),
        )
        val m = Harmony.changeMode(base(ev), Mode.MINOR)
        assertEquals(-3, m.keyFifths)
        assertEquals(Mode.MINOR, m.mode)
        assertEquals(Pitch(Step.E, -1, 4), m.events[0].pitch)
        assertEquals(Pitch(Step.A, -1, 4), m.events[1].pitch)
        assertEquals("Cm", m.events[0].chord!!.text)
        assertEquals("Fm", m.events[1].chord!!.text)
        assertEquals("Gm7", m.events[2].chord!!.text)
        val dorian = Harmony.changeMode(base(ev), Mode.DORIAN)
        assertEquals(-2, dorian.keyFifths)
        assertEquals("C dórico (2♭)", KeySig.name(dorian.keyFifths, false, Mode.DORIAN))
    }

    @Test fun keyNames() {
        assertEquals("La menor", KeySig.name(0, true, Mode.MINOR))
        assertEquals("Mi menor (1♯)", KeySig.name(1, true, Mode.MINOR))
        assertEquals(listOf("Am", "Bdim", "C", "Dm", "Em", "E7", "F", "G"), KeySig.diatonicChords(0, Mode.MINOR))
        assertEquals("Am", KeySig.abcName(0, Mode.MINOR))
    }
}

class ToolsTest {
    @Test fun motifs() {
        val ev = listOf(q(Step.C), q(Step.E), q(Step.G))
        val i = base(ev)
        var id = 100L
        val inv = Motif.apply(i, 0, 0, 2, Motif.Op.INVERSION) { id++ }!!
        assertEquals(listOf(Step.C, Step.A, Step.F), inv.events.map { it.pitch!!.step })
        assertEquals(3, inv.events[2].pitch!!.octave)
        val ret = Motif.apply(i, 0, 0, 2, Motif.Op.RETROGRADE) { id++ }!!
        assertEquals(listOf(Step.G, Step.E, Step.C), ret.events.map { it.pitch!!.step })
        val aug = Motif.apply(i, 0, 0, 2, Motif.Op.AUGMENT) { id++ }!!
        assertTrue(aug.events.all { it.value == NoteValue.HALF })
        val seq = Motif.apply(i, 0, 0, 2, Motif.Op.SEQUENCE_UP) { id++ }!!
        assertEquals(6, seq.events.size)
        assertEquals(listOf(Step.D, Step.F, Step.A), seq.events.drop(3).map { it.pitch!!.step })
        val whole = base(listOf(NoteEvent(1, Pitch(Step.C, 0, 4), NoteValue.WHOLE)))
        assertEquals(null, Motif.apply(whole, 0, 0, 0, Motif.Op.AUGMENT) { id++ })
    }

    @Test fun diagrams() {
        assertEquals(listOf(-1, 3, 2, 0, 1, 0), Diagrams.fingering("C", DiagramType.GUITAR)!!.frets)
        assertEquals(listOf(3, 2, 0, 0, 0, 3), Diagrams.fingering("G", DiagramType.GUITAR)!!.frets)
        assertEquals(listOf(0, 2, 2, 1, 0, 0), Diagrams.fingering("E", DiagramType.GUITAR)!!.frets)
        assertEquals(listOf(0, 0, 0, 3), Diagrams.fingering("C", DiagramType.UKULELE)!!.frets)
        for (c in listOf("Am", "Dm7", "G7", "Cmaj7", "F", "Bb", "F#m7b5", "E7#9", "Ab", "Bm", "C#dim7", "D/F#")) {
            assertNotNull(c, Diagrams.fingering(c, DiagramType.GUITAR))
            assertNotNull(c, Diagrams.fingering(c, DiagramType.UKULELE))
        }
    }

    @Test fun ranges() {
        val i = base(listOf(q(Step.C, 2), q(Step.C, 5))).copy(
            playback = com.musyn.model.PlaybackSettings(melodyInstrument = com.musyn.model.Instrument.FLUTE)
        )
        assertEquals(1, Ranges.outOfRange(i))
    }

    @Test fun transposingInstruments() {
        val i = DemoIdea.create()   // Sol mayor
        val bb = Transposer.toWritten(i, TransposingInstrument.BB)
        assertEquals(3, bb.keyFifths)    // La mayor
        assertEquals("A", bb.events[0].chord!!.text)
        val eb = Transposer.toWritten(i, TransposingInstrument.EB)
        assertEquals(4, eb.keyFifths)    // Mi mayor
        val back = Transposer.toConcert(i, TransposingInstrument.BB, bb.events[0].pitch!!)
        assertEquals(i.events[0].pitch, back)
        val f = Transposer.toWritten(base().copy(keyFifths = 7), TransposingInstrument.BB)
        assertTrue(f.keyFifths in -7..7)
    }
}

class PlaybackFeaturesTest {
    @Test fun dynamicsAndAccents() {
        val ev = listOf(
            NoteEvent(1, Pitch(Step.C, 0, 4), dynamic = Dynamic.PP),
            NoteEvent(2, Pitch(Step.D, 0, 4)),
            NoteEvent(3, Pitch(Step.E, 0, 4), dynamic = Dynamic.FF),
            NoteEvent(4, Pitch(Step.F, 0, 4), articulations = listOf(com.musyn.model.Articulation.STACCATO)),
        )
        val i = base(ev).copy(playback = com.musyn.model.PlaybackSettings(humanize = false))
        val plan = Sequencer.build(i)!!
        val mel = plan.notes.filter { it.channel == 0 }.sortedBy { it.onMs }
        assertEquals(42, mel[0].velocity)
        assertEquals(42, mel[1].velocity)
        assertEquals(112, mel[2].velocity)
        assertTrue((mel[3].offMs - mel[3].onMs) < (mel[2].offMs - mel[2].onMs) * 0.7)
    }

    @Test fun repeatsLengthenPlayback() {
        val piano = DemoIdea.createPiano()
        val plan = Sequencer.build(piano)!!
        val mel = plan.notes.filter { it.channel == 0 }
        // 13 eventos arriba (12 con notas, 3 con dos notas) tocados con repetición
        assertTrue(mel.size > 20)
        assertTrue(plan.notes.any { it.channel == Sequencer.CH_LOWER })
        File(out, "piano.mid").writeBytes(plan.midi)
    }

    @Test fun swingDelaysOffbeats() {
        val ev = List(8) { NoteEvent(it.toLong(), Pitch(Step.C, 0, 4), NoteValue.EIGHTH) }
        val straight = base(ev).copy(playback = com.musyn.model.PlaybackSettings(tempo = 60, humanize = false))
        val swung = straight.copy(playback = straight.playback.copy(swing = Swing.MEDIUM))
        val a = Sequencer.build(straight)!!.notes.sortedBy { it.onMs }
        val b = Sequencer.build(swung)!!.notes.sortedBy { it.onMs }
        assertTrue(Math.abs(a[1].onMs - a[0].onMs - 500L) <= 3)
        assertTrue(b[1].onMs - b[0].onMs in 650..690)
    }

    @Test fun stylesDrumsBass() {
        val demo = DemoIdea.create()
        for (p in AccompPattern.entries) for (d in DrumStyle.entries) {
            val i = demo.copy(playback = demo.playback.copy(pattern = p, drums = d, bassStyle = BassStyle.WALKING, voicingStyle = VoicingStyle.OPEN))
            val plan = Sequencer.build(i)!!
            assertTrue(plan.notes.all { it.offMs > it.onMs && it.key in 0..127 })
            if (d != DrumStyle.NONE) assertTrue("$p $d", plan.notes.any { it.channel == Sequencer.CH_DRUMS })
        }
        for ((n, de) in listOf(3 to 4, 6 to 8, 12 to 8, 7 to 8)) {
            for (p in listOf(AccompPattern.BULERIA, AccompPattern.SOLEA, AccompPattern.BOSSA)) {
                Sequencer.build(demo.copy(timeNum = n, timeDen = de, playback = demo.playback.copy(pattern = p, drums = DrumStyle.SOLEA)))!!
            }
        }
    }

    @Test fun fermataAndRit() {
        val ev = listOf(
            q(Step.C, marks = EventMarks(tempoMark = com.musyn.model.TempoMark.RIT)), q(Step.D), q(Step.E),
            NoteEvent(99, Pitch(Step.F, 0, 4), articulations = listOf(com.musyn.model.Articulation.FERMATA)),
        )
        val plain = base(ev.map { it.copy(articulations = emptyList(), marks = null) }).copy(playback = com.musyn.model.PlaybackSettings(tempo = 120, humanize = false))
        val rich = base(ev).copy(playback = com.musyn.model.PlaybackSettings(tempo = 120, humanize = false))
        assertTrue(Sequencer.build(rich)!!.totalMs > Sequencer.build(plain)!!.totalMs + 500)
    }
}

class SynthTest {
    private fun bank(): SoundBank = File("src/main/assets/musyn.msf").inputStream().use { SoundBank.load(it) }

    private fun writeWav(f: File, pcm: ShortArray, n: Int, rate: Int = 44100) {
        RandomAccessFile(f, "rw").use { r ->
            r.setLength(0)
            fun le32(v: Int) = r.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
            fun le16(v: Int) = r.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
            r.writeBytes("RIFF"); le32(36 + n * 2); r.writeBytes("WAVEfmt "); le32(16); le16(1); le16(2)
            le32(rate); le32(rate * 4); le16(4); le16(16); r.writeBytes("data"); le32(n * 2)
            val b = ByteArray(n * 2)
            for (i in 0 until n) { b[2 * i] = pcm[i].toInt().toByte(); b[2 * i + 1] = (pcm[i].toInt() shr 8).toByte() }
            r.write(b)
        }
    }

    @Test fun loadsAndRenders() {
        val b = bank()
        assertTrue(b.presets.size >= 12)
        val synth = Synth(b)
        val demo = DemoIdea.create().let { it.copy(playback = it.playback.copy(drums = DrumStyle.POP)) }
        val plan = Sequencer.build(demo)!!
        val all = ArrayList<Short>()
        var peak = 0
        synth.render(plan.notes, plan.channels, plan.totalMs) { buf, n ->
            for (i in 0 until n) { all.add(buf[i]); peak = maxOf(peak, Math.abs(buf[i].toInt())) }
            true
        }
        val pcm = all.toShortArray()
        writeWav(File(out, "demo_soundfont.wav"), pcm, pcm.size)
        val rms = Synth.rms(pcm, pcm.size)
        assertTrue("rms=$rms", rms > 0.01)
        assertTrue("peak=$peak", peak < 32767)
        // piano piano: un do central suena
        val one = ArrayList<Short>()
        synth.render(listOf(PerfNote(0, 60, 100, 0, 800)), mapOf(0 to ChannelSetup(0)), 1000) { buf, n ->
            for (i in 0 until n) one.add(buf[i]); true
        }
        writeWav(File(out, "c4_piano.wav"), one.toShortArray(), one.size)
        for (inst in com.musyn.model.Instrument.entries) {
            val s = ArrayList<Short>()
            val key = if (inst == com.musyn.model.Instrument.CONTRABASS || inst == com.musyn.model.Instrument.BASS_GUITAR) 40 else 60
            Synth(b).render(listOf(PerfNote(0, key, 100, 0, 700)), mapOf(0 to ChannelSetup(inst.program)), 900) { buf, n ->
                for (i in 0 until n) s.add(buf[i]); true
            }
            val arr = s.toShortArray()
            assertTrue(inst.label, Synth.rms(arr, arr.size) > 0.003)
            writeWav(File(out, "inst_${inst.name.lowercase()}.wav"), arr, arr.size)
        }
    }
}

class ExportFeaturesTest {
    private fun parseXml(xml: String) {
        val f = DocumentBuilderFactory.newInstance()
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        f.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
    }

    @Test fun pianoExports() {
        val p = DemoIdea.createPiano()
        val xml = MusicXml.write(p)
        File(out, "piano.musicxml").writeText(xml)
        parseXml(xml)
        assertTrue(xml.contains("<staves>2</staves>"))
        assertTrue(xml.contains("<backup>"))
        assertTrue(xml.contains("<chord/>"))
        assertTrue(xml.contains("<repeat direction=\"forward\"/>"))
        assertTrue(xml.contains("<repeat direction=\"backward\"/>"))
        assertTrue(xml.contains("<ending number=\"1\" type=\"start\">"))
        assertTrue(xml.contains("<ending number=\"2\" type=\"start\">"))
        assertTrue(xml.contains("implicit=\"yes\""))
        assertTrue(xml.contains("<fermata"))
        assertTrue(xml.contains("<rehearsal>A</rehearsal>"))
        assertTrue(xml.contains("<slur type=\"start\""))
        assertTrue(xml.contains("<dynamics><mp/></dynamics>"))
        val abc = Abc.write(p)
        File(out, "piano.abc").writeText(abc)
        assertTrue(abc.contains("V:2"))
        assertTrue(abc.contains("|:"))
        assertTrue(abc.contains("[1"))
        File(out, "piano.txt").writeText(PlainText.write(p, true))
        val demo = MusicXml.write(DemoIdea.create())
        parseXml(demo)
        assertTrue(demo.contains("<wedge type=\"crescendo\"/>"))
        assertTrue(demo.contains("<wedge type=\"stop\"/>"))
        assertTrue(demo.contains("<staccato/>"))
    }

    @Test fun meterChangeExport() {
        val ev = List(4) { q(Step.C) } + q(Step.D, marks = EventMarks(timeSig = TimeSig(3, 4))) + List(2) { q(Step.E) }
        val xml = MusicXml.write(base(ev))
        parseXml(xml)
        assertEquals(2, Regex("<time>").findAll(xml).count())
        assertTrue(Abc.write(base(ev)).contains("[M:3/4]"))
    }
}
