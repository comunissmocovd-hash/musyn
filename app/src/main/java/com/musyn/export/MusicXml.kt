package com.musyn.export

import com.musyn.model.ChordParser
import com.musyn.model.Clef
import com.musyn.model.Durations
import com.musyn.model.Fraction
import com.musyn.model.Idea
import com.musyn.model.NoteEvent
import com.musyn.model.NoteValue
import com.musyn.model.ParsedChord

/** Exportación a MusicXML 4.0 (partwise), legible por MuseScore, Finale, Sibelius, Dorico... */
object MusicXml {

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun lcm(a: Long, b: Long): Long {
        tailrec fun gcd(x: Long, y: Long): Long = if (y == 0L) x else gcd(y, x % y)
        return a / gcd(a, b) * b
    }

    private fun typeName(v: NoteValue) = when (v) {
        NoteValue.WHOLE -> "whole"; NoteValue.HALF -> "half"; NoteValue.QUARTER -> "quarter"
        NoteValue.EIGHTH -> "eighth"; NoteValue.SIXTEENTH -> "16th"; NoteValue.THIRTYSECOND -> "32nd"
    }

    /** Parte los eventos en compases (después de ajustar las notas que cruzan la barra). */
    fun measures(idea: Idea): List<List<NoteEvent>> {
        val m = idea.measureLength
        val out = mutableListOf<MutableList<NoteEvent>>()
        var cur = mutableListOf<NoteEvent>()
        var t = Fraction.ZERO
        var end = m
        for (e in idea.events) {
            if (t >= end) {
                out.add(cur); cur = mutableListOf()
                end = m * ((t / m).floor() + 1)
            }
            cur.add(e)
            t += e.duration()
        }
        if (cur.isNotEmpty() || out.isEmpty()) out.add(cur)
        return out
    }

    fun write(idea0: Idea): String {
        var nid = 1_000_000L
        val idea = Durations.fitToMeasures(idea0) { nid++ }
        val quarter = Fraction.of(4, 1)
        var divisions = 1L
        for (e in idea.events) divisions = lcm(divisions, (e.duration() * quarter).d)
        divisions = lcm(divisions, (idea.measureLength * quarter).d)

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="no"?>""").append('\n')
        sb.append("""<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN" "http://www.musicxml.org/dtds/partwise.dtd">""").append('\n')
        sb.append("""<score-partwise version="4.0">""").append('\n')
        sb.append("  <work><work-title>").append(escape(idea.title)).append("</work-title></work>\n")
        sb.append("  <identification><encoding><software>Musyn</software></encoding></identification>\n")
        sb.append("  <part-list>\n    <score-part id=\"P1\">\n      <part-name>Melodía</part-name>\n")
        sb.append("      <score-instrument id=\"P1-I1\"><instrument-name>").append(escape(idea.playback.melodyInstrument.label)).append("</instrument-name></score-instrument>\n")
        sb.append("      <midi-instrument id=\"P1-I1\"><midi-channel>1</midi-channel><midi-program>")
            .append(idea.playback.melodyInstrument.program + 1).append("</midi-program></midi-instrument>\n")
        sb.append("    </score-part>\n  </part-list>\n  <part id=\"P1\">\n")

        val measures = measures(idea)
        var prevLyricContinues = false
        val events = idea.events
        var globalIndex = 0
        for ((mi, list) in measures.withIndex()) {
            sb.append("    <measure number=\"").append(mi + 1).append("\">\n")
            if (mi == 0) {
                sb.append("      <attributes>\n")
                sb.append("        <divisions>").append(divisions).append("</divisions>\n")
                sb.append("        <key><fifths>").append(idea.keyFifths).append("</fifths><mode>major</mode></key>\n")
                sb.append("        <time><beats>").append(idea.timeNum).append("</beats><beat-type>").append(idea.timeDen).append("</beat-type></time>\n")
                if (idea.clef == Clef.TREBLE) sb.append("        <clef><sign>G</sign><line>2</line></clef>\n")
                else sb.append("        <clef><sign>F</sign><line>4</line></clef>\n")
                sb.append("      </attributes>\n")
                sb.append("      <direction placement=\"above\"><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>")
                    .append(idea.playback.tempo).append("</per-minute></metronome></direction-type><sound tempo=\"")
                    .append(idea.playback.tempo).append("\"/></direction>\n")
            }
            if (list.isEmpty()) {
                val dur = (idea.measureLength * quarter * Fraction.of(divisions, 1)).floor()
                sb.append("      <note><rest measure=\"yes\"/><duration>").append(dur).append("</duration><voice>1</voice></note>\n")
            }
            for (e in list) {
                val gi = globalIndex++
                e.chord?.let { c -> ChordParser.parse(c.text)?.let { harmony(sb, c.text, it) } }
                sb.append("      <note>\n")
                val p = e.pitch
                if (p == null) sb.append("        <rest/>\n")
                else {
                    sb.append("        <pitch><step>").append(p.step.letter).append("</step>")
                    if (p.alter != 0) sb.append("<alter>").append(p.alter).append("</alter>")
                    sb.append("<octave>").append(p.octave).append("</octave></pitch>\n")
                }
                val dur = (e.duration() * quarter * Fraction.of(divisions, 1)).floor()
                sb.append("        <duration>").append(dur).append("</duration>\n")
                val prev = events.getOrNull(gi - 1)
                val tieStop = prev != null && prev.tieToNext && prev.pitch != null && prev.pitch.midi == p?.midi
                val tieStart = e.tieToNext && p != null && events.getOrNull(gi + 1)?.pitch?.midi == p.midi
                if (tieStop) sb.append("        <tie type=\"stop\"/>\n")
                if (tieStart) sb.append("        <tie type=\"start\"/>\n")
                sb.append("        <voice>1</voice>\n")
                sb.append("        <type>").append(typeName(e.value)).append("</type>\n")
                repeat(e.dots) { sb.append("        <dot/>\n") }
                val tr = e.tuplet
                if (tr != null) {
                    sb.append("        <time-modification><actual-notes>").append(tr.actual)
                        .append("</actual-notes><normal-notes>").append(tr.normal).append("</normal-notes></time-modification>\n")
                }
                val notations = StringBuilder()
                if (tieStop) notations.append("<tied type=\"stop\"/>")
                if (tieStart) notations.append("<tied type=\"start\"/>")
                if (tr != null) {
                    val firstOf = events.getOrNull(gi - 1)?.tuplet?.id != tr.id
                    val lastOf = events.getOrNull(gi + 1)?.tuplet?.id != tr.id
                    if (firstOf) notations.append("<tuplet type=\"start\" bracket=\"yes\"/>")
                    if (lastOf) notations.append("<tuplet type=\"stop\"/>")
                }
                if (notations.isNotEmpty()) sb.append("        <notations>").append(notations).append("</notations>\n")
                val lyric = e.lyric
                if (!lyric.isNullOrEmpty() && p != null) {
                    val continues = lyric.endsWith("-")
                    val syllabic = when {
                        prevLyricContinues && continues -> "middle"
                        prevLyricContinues -> "end"
                        continues -> "begin"
                        else -> "single"
                    }
                    sb.append("        <lyric number=\"1\"><syllabic>").append(syllabic).append("</syllabic><text>")
                        .append(escape(lyric.removeSuffix("-"))).append("</text></lyric>\n")
                    prevLyricContinues = continues
                }
                sb.append("      </note>\n")
            }
            if (mi == measures.size - 1) {
                sb.append("      <barline location=\"right\"><bar-style>light-heavy</bar-style></barline>\n")
            }
            sb.append("    </measure>\n")
        }
        sb.append("  </part>\n</score-partwise>\n")
        return sb.toString()
    }

    // ---------- acordes ----------

    private class Kind(val name: String, val intervals: Set<Int>)

    private fun kindOf(c: ParsedChord): Kind {
        val s = c.intervals.toSet()
        val third = when { 4 in s -> 4; 3 in s -> 3; else -> null }
        val fifth = when { 7 in s -> 7; 6 in s -> 6; 8 in s -> 8; else -> null }
        val seventh = when { 11 in s -> 11; 10 in s -> 10; else -> null }
        val dim7 = third == 3 && fifth == 6 && 9 in s && seventh == null
        val six = 9 in s && seventh == null && !dim7
        val has9 = 14 in s
        val has11 = 17 in s
        val has13 = 21 in s
        fun k(n: String, vararg iv: Int) = Kind(n, iv.toSet())
        return when {
            s == setOf(0, 7) -> k("power", 0, 7)
            dim7 -> k("diminished-seventh", 0, 3, 6, 9)
            third == 3 && fifth == 6 && seventh == 10 -> k("half-diminished", 0, 3, 6, 10)
            third == 4 && fifth == 8 && seventh == 10 -> k("augmented-seventh", 0, 4, 8, 10)
            third == 3 && seventh == 11 -> k("major-minor", 0, 3, 7, 11)
            third == 4 && seventh == 11 -> when {
                has13 -> k("major-13th", 0, 4, 7, 11, 14, 17, 21)
                has11 -> k("major-11th", 0, 4, 7, 11, 14, 17)
                has9 -> k("major-ninth", 0, 4, 7, 11, 14)
                else -> k("major-seventh", 0, 4, 7, 11)
            }
            third == 3 && seventh == 10 -> when {
                has13 -> k("minor-13th", 0, 3, 7, 10, 14, 17, 21)
                has11 -> k("minor-11th", 0, 3, 7, 10, 14, 17)
                has9 -> k("minor-ninth", 0, 3, 7, 10, 14)
                else -> k("minor-seventh", 0, 3, 7, 10)
            }
            third == 4 && seventh == 10 -> when {
                has13 -> k("dominant-13th", 0, 4, 7, 10, 14, 17, 21)
                has11 -> k("dominant-11th", 0, 4, 7, 10, 14, 17)
                has9 -> k("dominant-ninth", 0, 4, 7, 10, 14)
                else -> k("dominant", 0, 4, 7, 10)
            }
            third == null && seventh == 10 -> k("dominant", 0, 4, 7, 10)
            third == 4 && six -> k("major-sixth", 0, 4, 7, 9)
            third == 3 && six -> k("minor-sixth", 0, 3, 7, 9)
            third == 3 && fifth == 6 -> k("diminished", 0, 3, 6)
            third == 4 && fifth == 8 -> k("augmented", 0, 4, 8)
            third == 3 -> k("minor", 0, 3, 7)
            third == 4 -> k("major", 0, 4, 7)
            5 in s -> k("suspended-fourth", 0, 5, 7)
            2 in s -> k("suspended-second", 0, 2, 7)
            else -> k("major", 0, 4, 7)
        }
    }

    /** Semitonos -> (grado, alteración). */
    private fun degreeOf(semis: Int): Pair<Int, Int> = when (semis) {
        1, 13 -> 9 to -1; 2 -> 2 to 0; 14 -> 9 to 0; 15 -> 9 to 1
        3 -> 3 to -1; 4 -> 3 to 0; 5 -> 4 to 0
        6 -> 5 to -1; 7 -> 5 to 0; 8 -> 5 to 1; 9 -> 6 to 0; 10 -> 7 to -1; 11 -> 7 to 0
        16 -> 11 to -1; 17 -> 11 to 0; 18 -> 11 to 1
        20 -> 13 to -1; 21 -> 13 to 0; 22 -> 13 to 1
        else -> 9 to 0
    }

    private fun harmony(sb: StringBuilder, text: String, c: ParsedChord) {
        sb.append("      <harmony print-frame=\"no\">")
        if (c.noChord) {
            sb.append("<root><root-step>C</root-step></root><kind text=\"N.C.\">none</kind></harmony>\n")
            return
        }
        sb.append("<root><root-step>").append(c.rootStep.letter).append("</root-step>")
        if (c.rootAlter != 0) sb.append("<root-alter>").append(c.rootAlter).append("</root-alter>")
        sb.append("</root>")
        val kind = kindOf(c)
        val suffix = text.trim().drop(1).dropWhile { it == '#' || it == 'b' || it == '♯' || it == '♭' }
            .substringBefore('/').let { if (it.isEmpty() && c.bassStep == null) "" else it }
        sb.append("<kind text=\"").append(escape(suffix)).append("\">").append(kind.name).append("</kind>")
        c.bassStep?.let { b ->
            sb.append("<bass><bass-step>").append(b.letter).append("</bass-step>")
            if (c.bassAlter != 0) sb.append("<bass-alter>").append(c.bassAlter).append("</bass-alter>")
            sb.append("</bass>")
        }
        val actual = c.intervals.toSet()
        val extra = (actual - kind.intervals).toMutableList()
        val missing = (kind.intervals - actual).toMutableList()
        for (x in extra.sorted()) {
            val (deg, alt) = degreeOf(x)
            val m = missing.firstOrNull { degreeOf(it).first == deg }
            if (m != null) {
                missing.remove(m)
                degree(sb, deg, alt, "alter")
            } else degree(sb, deg, alt, "add")
        }
        for (m in missing.sorted()) {
            val (deg, alt) = degreeOf(m)
            degree(sb, deg, alt, "subtract")
        }
        sb.append("</harmony>\n")
    }

    private fun degree(sb: StringBuilder, value: Int, alter: Int, type: String) {
        sb.append("<degree><degree-value>").append(value).append("</degree-value><degree-alter>")
            .append(alter).append("</degree-alter><degree-type>").append(type).append("</degree-type></degree>")
    }
}
