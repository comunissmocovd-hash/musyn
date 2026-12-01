package com.musyn

import com.musyn.audio.Sequencer
import com.musyn.export.Abc
import com.musyn.export.MusicXml
import com.musyn.export.PlainText
import com.musyn.model.AccompPattern
import com.musyn.model.DemoIdea
import com.musyn.model.Idea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

private val outDir = File("build/test-out").apply { mkdirs() }

/** Lector MIDI mínimo para verificar lo que generamos. */
object MiniMidi {
    data class Note(val ch: Int, val key: Int, val on: Long, val off: Long)

    fun notes(bytes: ByteArray): List<Note> {
        fun u(i: Int) = bytes[i].toInt() and 0xFF
        check(String(bytes, 0, 4) == "MThd")
        var p = 14
        check(String(bytes, p, 4) == "MTrk")
        val len = (u(p + 4) shl 24) or (u(p + 5) shl 16) or (u(p + 6) shl 8) or u(p + 7)
        p += 8
        val end = p + len
        var tick = 0L
        val open = HashMap<Pair<Int, Int>, Long>()
        val out = mutableListOf<Note>()
        var running = 0
        while (p < end) {
            var delta = 0L
            while (true) { val b = u(p++); delta = (delta shl 7) or (b and 0x7F).toLong(); if (b and 0x80 == 0) break }
            tick += delta
            var status = u(p)
            if (status and 0x80 != 0) p++ else status = running
            running = status
            when {
                status == 0xFF -> { val type = u(p++); val l = u(p++); p += l; if (type == 0x2F) break }
                status and 0xF0 == 0x90 -> {
                    val k = u(p++); val v = u(p++); val ch = status and 0x0F
                    if (v > 0) open[ch to k] = tick else open.remove(ch to k)?.let { out.add(Note(ch, k, it, tick)) }
                }
                status and 0xF0 == 0x80 -> {
                    val k = u(p++); p++; val ch = status and 0x0F
                    open.remove(ch to k)?.let { out.add(Note(ch, k, it, tick)) }
                }
                status and 0xF0 == 0xC0 || status and 0xF0 == 0xD0 -> p += 1
                else -> p += 2
            }
        }
        check(open.isEmpty()) { "notas sin cerrar: $open" }
        return out
    }
}

class SequencerTest {

    @Test fun allPatterns() {
        val demo = DemoIdea.create()
        for (pat in AccompPattern.entries) {
            val idea = demo.copy(playback = demo.playback.copy(pattern = pat))
            val plan = Sequencer.build(idea)!!
            File(outDir, "demo_${pat.name.lowercase()}.mid").writeBytes(plan.midi)
            val notes = MiniMidi.notes(plan.midi)
            val melody = notes.filter { it.ch == 0 }
            // 18 notas en la melodía, una ligadura funde dos -> 17
            assertEquals("melodía $pat", 17, melody.size)
            assertTrue("acordes $pat", notes.any { it.ch == 1 })
            assertTrue("sin solapes negativos $pat", notes.all { it.off > it.on })
        }
    }

    @Test fun compoundAndAmalgam() {
        val demo = DemoIdea.create()
        for ((n, d) in listOf(6 to 8, 7 to 8, 3 to 4, 5 to 4)) {
            for (pat in AccompPattern.entries) {
                val idea = demo.copy(timeNum = n, timeDen = d, playback = demo.playback.copy(pattern = pat))
                val plan = Sequencer.build(idea)!!
                MiniMidi.notes(plan.midi)
            }
        }
    }

    @Test fun startFromMiddle() {
        val demo = DemoIdea.create()
        val plan = Sequencer.build(demo, 10)!!
        val notes = MiniMidi.notes(plan.midi)
        assertTrue(notes.isNotEmpty())
        assertEquals(10, plan.indexAt(0) ?: 10)
    }

    @Test fun tempoTiming() {
        val demo = DemoIdea.create().let { it.copy(playback = it.playback.copy(tempo = 120)) }
        val plan = Sequencer.build(demo)!!
        // 4 compases de 4/4 a 120 = 8 s, más entrada y cola
        assertTrue(plan.totalMs in 8000..9500)
    }
}

class ExportTest {

    private fun parseXml(xml: String) {
        val f = DocumentBuilderFactory.newInstance()
        f.isValidating = false
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        f.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
    }

    @Test fun musicXml() {
        val demo = DemoIdea.create()
        val xml = MusicXml.write(demo)
        File(outDir, "demo.musicxml").writeText(xml)
        parseXml(xml)
        assertEquals(4, Regex("<measure ").findAll(xml).count())
        assertTrue(xml.contains("<actual-notes>3</actual-notes>"))
        assertTrue(xml.contains("<tie type=\"start\"/>"))
        assertTrue(xml.contains("<kind text=\"m7\">minor-seventh</kind>"))
        assertTrue(xml.contains("<bass-step>F</bass-step>"))
        assertTrue(xml.contains("<syllabic>begin</syllabic>"))
    }

    @Test fun musicXmlOverflowAndOddMeters() {
        val demo = DemoIdea.create()
        for ((n, d) in listOf(3 to 4, 6 to 8, 7 to 8, 2 to 2)) {
            val xml = MusicXml.write(demo.copy(timeNum = n, timeDen = d))
            parseXml(xml)
            File(outDir, "demo_${n}_$d.musicxml").writeText(xml)
        }
        val empty = Idea(id = "e", title = "Vacía", createdAt = 0, updatedAt = 0)
        parseXml(MusicXml.write(empty))
    }

    @Test fun abcAndText() {
        val demo = DemoIdea.create()
        val abc = Abc.write(demo)
        File(outDir, "demo.abc").writeText(abc)
        assertTrue(abc.contains("K:G"))
        assertTrue(abc.contains("(3:2:3"))
        assertTrue(abc.contains("\"Em7\""))
        assertTrue(abc.contains("w:"))
        val txt = PlainText.write(demo, true)
        File(outDir, "demo.txt").writeText(txt)
        assertTrue(txt.contains("Em7"))
    }
}
