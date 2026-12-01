package com.musyn.export

import com.musyn.model.Articulation
import com.musyn.model.Bar
import com.musyn.model.Bars
import com.musyn.model.ChordParser
import com.musyn.model.Clef
import com.musyn.model.Durations
import com.musyn.model.Fraction
import com.musyn.model.Hairpin
import com.musyn.model.Idea
import com.musyn.model.Jump
import com.musyn.model.Mode
import com.musyn.model.NoteEvent
import com.musyn.model.NoteValue
import com.musyn.model.ParsedChord
import com.musyn.model.Pitch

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

    private fun modeName(m: Mode) = when (m) {
        Mode.MAJOR -> "major"; Mode.MINOR -> "minor"; Mode.DORIAN -> "dorian"; Mode.PHRYGIAN -> "phrygian"
        Mode.LYDIAN -> "lydian"; Mode.MIXOLYDIAN -> "mixolydian"; Mode.LOCRIAN -> "locrian"
    }

    /** Compases de la idea (según el mapa de compases) hasta cubrir su duración. */
    fun barList(idea: Idea): List<Bar> {
        val bars = Bars.of(idea)
        val total = idea.totalLength()
        val out = mutableListOf<Bar>()
        var b = bars.at(Fraction.ZERO)
        while (out.isEmpty() || b.start < total) {
            out.add(b)
            b = bars.at(b.end)
            if (out.size > 5000) break
        }
        return out
    }

    /** Índices de los eventos de un pentagrama repartidos por compases. */
    fun measuresOf(idea: Idea, staff: Int, bars: List<Bar>): List<List<Int>> {
        val list = idea.staff(staff)
        val on = Idea.onsetsOf(list)
        val out = bars.map { mutableListOf<Int>() }
        for (i in list.indices) {
            val k = bars.indexOfLast { it.start <= on[i] }.coerceAtLeast(0)
            out[k].add(i)
        }
        return out
    }

    /** Eventos del pentagrama superior por compás. */
    fun measures(idea: Idea): List<List<NoteEvent>> {
        val bars = barList(idea)
        return measuresOf(idea, 0, bars).map { idx -> idx.map { idea.events[it] } }
    }

    fun write(idea0: Idea): String {
        var nid = 1_000_000L
        val idea = Durations.fitToMeasures(idea0) { nid++ }
        val quarter = Fraction.of(4, 1)
        var divisions = 1L
        for (s in 0 until idea.staffCount) for (e in idea.staff(s)) divisions = lcm(divisions, (e.duration() * quarter).d)
        val bars = barList(idea)
        for (b in bars) divisions = lcm(divisions, (b.length * quarter).d)
        fun dur(f: Fraction) = (f * quarter * Fraction.of(divisions, 1)).floor()
        val staves = idea.staffCount
        val perStaff = (0 until staves).map { measuresOf(idea, it, bars) }

        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="no"?>""").append('\n')
        sb.append("""<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN" "http://www.musicxml.org/dtds/partwise.dtd">""").append('\n')
        sb.append("""<score-partwise version="4.0">""").append('\n')
        sb.append("  <work><work-title>").append(escape(idea.title)).append("</work-title></work>\n")
        sb.append("  <identification><encoding><software>Musyn</software></encoding>")
        if (idea.notes.isNotBlank()) sb.append("<miscellaneous><miscellaneous-field name=\"notas\">").append(escape(idea.notes)).append("</miscellaneous-field></miscellaneous>")
        sb.append("</identification>\n")
        sb.append("  <part-list>\n    <score-part id=\"P1\">\n      <part-name>").append(if (staves > 1) "Piano" else "Melodía").append("</part-name>\n")
        sb.append("      <score-instrument id=\"P1-I1\"><instrument-name>").append(escape(idea.playback.melodyInstrument.label)).append("</instrument-name></score-instrument>\n")
        sb.append("      <midi-instrument id=\"P1-I1\"><midi-channel>1</midi-channel><midi-program>")
            .append(idea.playback.melodyInstrument.program + 1).append("</midi-program></midi-instrument>\n")
        sb.append("    </score-part>\n  </part-list>\n  <part id=\"P1\">\n")

        val up = idea.events
        var lyricOpen = false
        val hairpinOpen = BooleanArray(staves)
        for ((mi, bar) in bars.withIndex()) {
            sb.append("    <measure number=\"").append(bar.number).append("\"")
            if (bar.isPickup) sb.append(" implicit=\"yes\"")
            sb.append(">\n")
            val upIdx = perStaff[0][mi]
            val startRepeat = upIdx.any { up[it].marks?.repeatStart == true }
            val voltaStart = upIdx.firstNotNullOfOrNull { up[it].marks?.volta }
            if (startRepeat || voltaStart != null) {
                sb.append("      <barline location=\"left\">")
                if (startRepeat) sb.append("<bar-style>heavy-light</bar-style>")
                voltaStart?.let { sb.append("<ending number=\"$it\" type=\"start\">$it.</ending>") }
                if (startRepeat) sb.append("<repeat direction=\"forward\"/>")
                sb.append("</barline>\n")
            }
            val sigChanged = mi == 0 || bars[mi - 1].sig.num != bar.sig.num || bars[mi - 1].sig.den != bar.sig.den
            if (sigChanged) {
                sb.append("      <attributes>\n")
                if (mi == 0) {
                    sb.append("        <divisions>").append(divisions).append("</divisions>\n")
                    sb.append("        <key><fifths>").append(idea.keyFifths).append("</fifths><mode>").append(modeName(idea.mode)).append("</mode></key>\n")
                }
                sb.append("        <time><beats>").append(bar.sig.num).append("</beats><beat-type>").append(bar.sig.den).append("</beat-type></time>\n")
                if (mi == 0) {
                    if (staves > 1) {
                        sb.append("        <staves>2</staves>\n")
                        sb.append("        <clef number=\"1\"><sign>G</sign><line>2</line></clef>\n")
                        sb.append("        <clef number=\"2\"><sign>F</sign><line>4</line></clef>\n")
                    } else if (idea.clef == Clef.TREBLE) sb.append("        <clef><sign>G</sign><line>2</line></clef>\n")
                    else sb.append("        <clef><sign>F</sign><line>4</line></clef>\n")
                }
                sb.append("      </attributes>\n")
            }
            if (mi == 0) {
                sb.append("      <direction placement=\"above\"><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>")
                    .append(idea.playback.tempo).append("</per-minute></metronome></direction-type><sound tempo=\"")
                    .append(idea.playback.tempo).append("\"/></direction>\n")
            }

            for (s in 0 until staves) {
                val list = idea.staff(s)
                val idxs = perStaff[s][mi]
                if (s > 0) {
                    val prevIdx = perStaff[s - 1][mi]
                    val back = if (prevIdx.isEmpty()) bar.length
                    else prevIdx.fold(Fraction.ZERO) { acc, k -> acc + idea.staff(s - 1)[k].duration() }
                    sb.append("      <backup><duration>").append(dur(back)).append("</duration></backup>\n")
                }
                if (idxs.isEmpty()) {
                    sb.append("      <note><rest measure=\"yes\"/><duration>").append(dur(bar.length)).append("</duration><voice>${s + 1}</voice>")
                    if (staves > 1) sb.append("<staff>${s + 1}</staff>")
                    sb.append("</note>\n")
                    continue
                }
                for (gi in idxs) {
                    val e = list[gi]
                    if (s == 0) directions(sb, e)
                    if (hairpinOpen[s] && (e.dynamic != null || e.hairpin != null)) {
                        sb.append("      <direction><direction-type><wedge type=\"stop\"/></direction-type>")
                        if (staves > 1) sb.append("<staff>${s + 1}</staff>")
                        sb.append("</direction>\n")
                        hairpinOpen[s] = false
                    }
                    e.dynamic?.let { d ->
                        sb.append("      <direction placement=\"below\"><direction-type><dynamics><").append(d.label).append("/></dynamics></direction-type>")
                        if (staves > 1) sb.append("<staff>${s + 1}</staff>")
                        sb.append("</direction>\n")
                    }
                    e.hairpin?.let { h ->
                        sb.append("      <direction placement=\"below\"><direction-type><wedge type=\"")
                            .append(if (h == Hairpin.CRESC) "crescendo" else "diminuendo").append("\"/></direction-type>")
                        if (staves > 1) sb.append("<staff>${s + 1}</staff>")
                        sb.append("</direction>\n")
                        hairpinOpen[s] = true
                    }
                    e.chord?.let { c -> ChordParser.parse(c.text)?.let { harmony(sb, c.text, it) } }
                    val pitches = e.pitches
                    val prev = list.getOrNull(gi - 1)
                    val next = list.getOrNull(gi + 1)
                    if (pitches.isEmpty()) {
                        note(sb, e, null, false, dur(e.duration()), s, staves, false, false, gi, list, null) {}
                    } else {
                        pitches.forEachIndexed { k, p ->
                            val tieStop = prev != null && prev.tieToNext && prev.pitches.any { it.midi == p.midi }
                            val tieStart = e.tieToNext && next != null && next.pitches.any { it.midi == p.midi }
                            note(sb, e, p, k > 0, dur(e.duration()), s, staves, tieStart, tieStop, gi, list,
                                if (k == 0) lyricOpen else null) { lyricOpen = it }
                        }
                    }
                }
            }
            val last = mi == bars.size - 1
            if (last) for (st in 0 until staves) if (hairpinOpen[st]) {
                sb.append("      <direction><direction-type><wedge type=\"stop\"/></direction-type></direction>\n")
                hairpinOpen[st] = false
            }
            val endRepeat = upIdx.any { up[it].marks?.repeatEnd == true }
            val voltaEnd = voltaEndingHere(idea, upIdx)
            if (endRepeat || voltaEnd != null || last) {
                sb.append("      <barline location=\"right\">")
                sb.append("<bar-style>").append(if (endRepeat || last) "light-heavy" else "regular").append("</bar-style>")
                voltaEnd?.let { (n, type) -> sb.append("<ending number=\"$n\" type=\"$type\"/>") }
                if (endRepeat) sb.append("<repeat direction=\"backward\"/>")
                sb.append("</barline>\n")
            }
            sb.append("    </measure>\n")
        }
        sb.append("  </part>\n</score-partwise>\n")
        return sb.toString()
    }

    /** ¿Termina una casilla en este compás? (número, "stop" o "discontinue") */
    private fun voltaEndingHere(idea: Idea, idxs: List<Int>): Pair<Int, String>? {
        val ev = idea.events
        if (idxs.isEmpty()) return null
        val lastIdx = idxs.last()
        var n: Int? = null
        for (k in lastIdx downTo 0) {
            val m = ev[k].marks ?: continue
            if (m.repeatEnd && k < lastIdx) break
            if (m.volta != null) { n = m.volta; break }
        }
        if (n == null) return null
        val repeatHere = idxs.any { ev[it].marks?.repeatEnd == true }
        val endsHere = repeatHere || (lastIdx + 1 < ev.size && ev[lastIdx + 1].marks?.volta != null) || lastIdx == ev.size - 1
        if (!endsHere) return null
        return n to (if (repeatHere) "stop" else "discontinue")
    }

    private fun directions(sb: StringBuilder, e: NoteEvent) {
        val m = e.marks ?: return
        fun words(t: String, extra: String = "", bold: Boolean = false) {
            sb.append("      <direction placement=\"above\"><direction-type><words")
            if (bold) sb.append(" font-weight=\"bold\"")
            sb.append(">").append(escape(t)).append("</words></direction-type>").append(extra).append("</direction>\n")
        }
        m.rehearsal?.let { sb.append("      <direction placement=\"above\"><direction-type><rehearsal>").append(escape(it)).append("</rehearsal></direction-type></direction>\n") }
        m.section?.let { words(it, bold = true) }
        m.text?.let { words(it) }
        if (m.segno) sb.append("      <direction placement=\"above\"><direction-type><segno/></direction-type><sound segno=\"segno\"/></direction>\n")
        if (m.coda) sb.append("      <direction placement=\"above\"><direction-type><coda/></direction-type><sound coda=\"coda\"/></direction>\n")
        m.tempo?.let { t ->
            sb.append("      <direction placement=\"above\"><direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>")
                .append(t).append("</per-minute></metronome></direction-type><sound tempo=\"").append(t).append("\"/></direction>\n")
        }
        m.tempoMark?.let { words(it.label) }
        if (m.toCoda) words("To Coda", "<sound tocoda=\"coda\"/>")
        if (m.fine) words("Fine", "<sound fine=\"yes\"/>")
        m.jump?.let { j ->
            val sound = when (j) {
                Jump.DC, Jump.DC_FINE, Jump.DC_CODA -> "<sound dacapo=\"yes\"/>"
                else -> "<sound dalsegno=\"segno\"/>"
            }
            words(j.label, sound)
        }
    }

    private fun note(
        sb: StringBuilder, e: NoteEvent, p: Pitch?, chordNote: Boolean, duration: Long, staff: Int, staves: Int,
        tieStart: Boolean, tieStop: Boolean, gi: Int, list: List<NoteEvent>, lyricOpen: Boolean?, setLyricOpen: (Boolean) -> Unit,
    ) {
        sb.append("      <note>\n")
        if (chordNote) sb.append("        <chord/>\n")
        if (p == null) sb.append("        <rest/>\n")
        else {
            sb.append("        <pitch><step>").append(p.step.letter).append("</step>")
            if (p.alter != 0) sb.append("<alter>").append(p.alter).append("</alter>")
            sb.append("<octave>").append(p.octave).append("</octave></pitch>\n")
        }
        sb.append("        <duration>").append(duration).append("</duration>\n")
        if (tieStop) sb.append("        <tie type=\"stop\"/>\n")
        if (tieStart) sb.append("        <tie type=\"start\"/>\n")
        sb.append("        <voice>").append(staff + 1).append("</voice>\n")
        sb.append("        <type>").append(typeName(e.value)).append("</type>\n")
        repeat(e.dots) { sb.append("        <dot/>\n") }
        val tr = e.tuplet
        if (tr != null) {
            sb.append("        <time-modification><actual-notes>").append(tr.actual)
                .append("</actual-notes><normal-notes>").append(tr.normal).append("</normal-notes></time-modification>\n")
        }
        if (staves > 1) sb.append("        <staff>").append(staff + 1).append("</staff>\n")
        val notations = StringBuilder()
        if (tieStop) notations.append("<tied type=\"stop\"/>")
        if (tieStart) notations.append("<tied type=\"start\"/>")
        if (!chordNote) {
            if (tr != null) {
                val firstOf = list.getOrNull(gi - 1)?.tuplet?.id != tr.id
                val lastOf = list.getOrNull(gi + 1)?.tuplet?.id != tr.id
                if (firstOf) notations.append("<tuplet type=\"start\" bracket=\"yes\"/>")
                if (lastOf) notations.append("<tuplet type=\"stop\"/>")
            }
            val prev = list.getOrNull(gi - 1)
            if (e.slurToNext && prev?.slurToNext != true) notations.append("<slur type=\"start\" number=\"1\"/>")
            if (!e.slurToNext && prev?.slurToNext == true) notations.append("<slur type=\"stop\" number=\"1\"/>")
            val arts = e.articulations.filter { it != Articulation.FERMATA }
            if (arts.isNotEmpty()) {
                notations.append("<articulations>")
                for (a in arts) notations.append(
                    when (a) {
                        Articulation.STACCATO -> "<staccato/>"
                        Articulation.ACCENT -> "<accent/>"
                        Articulation.TENUTO -> "<tenuto/>"
                        Articulation.MARCATO -> "<strong-accent type=\"up\"/>"
                        Articulation.FERMATA -> ""
                    }
                )
                notations.append("</articulations>")
            }
            if (Articulation.FERMATA in e.articulations) notations.append("<fermata type=\"upright\"/>")
        }
        if (notations.isNotEmpty()) sb.append("        <notations>").append(notations).append("</notations>\n")
        val lyric = e.lyric
        if (lyricOpen != null && staff == 0 && !lyric.isNullOrEmpty() && p != null) {
            val continues = lyric.endsWith("-")
            val syllabic = when {
                lyricOpen && continues -> "middle"
                lyricOpen -> "end"
                continues -> "begin"
                else -> "single"
            }
            sb.append("        <lyric number=\"1\"><syllabic>").append(syllabic).append("</syllabic><text>")
                .append(escape(lyric.removeSuffix("-"))).append("</text></lyric>\n")
            setLyricOpen(continues)
        }
        sb.append("      </note>\n")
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
        val suffix = text.trim().drop(1).dropWhile { it == '#' || it == 'b' || it == '♯' || it == '♭' }.substringBefore('/')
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
