package com.musyn.export

import com.musyn.model.Articulation
import com.musyn.model.Bars
import com.musyn.model.Clef
import com.musyn.model.Durations
import com.musyn.model.Fraction
import com.musyn.model.Hairpin
import com.musyn.model.Idea
import com.musyn.model.Jump
import com.musyn.model.KeySig
import com.musyn.model.Meter
import com.musyn.model.Pitch

/** Notación ABC (texto editable; se abre en EasyABC, abcjs, MuseScore con complemento...). */
object Abc {

    private fun lengthText(f: Fraction): String {
        val u = f * Fraction.of(16, 1)   // L:1/16
        return when {
            u.d == 1L && u.n == 1L -> ""
            u.d == 1L -> u.n.toString()
            u.n == 1L -> "/" + u.d
            else -> "${u.n}/${u.d}"
        }
    }

    private fun pitchText(p: Pitch, accidental: Int?): String {
        val acc = when (accidental) {
            null -> ""
            0 -> "="
            1 -> "^"; 2 -> "^^"; -1 -> "_"; -2 -> "__"
            else -> ""
        }
        val letter = p.step.letter
        val body = when {
            p.octave >= 5 -> letter.lowercase() + "'".repeat(p.octave - 5)
            else -> letter + ",".repeat(4 - p.octave)
        }
        return acc + body
    }

    private fun voice(idea: Idea, staff: Int, withLyrics: Boolean): String {
        val sb = StringBuilder()
        val bars = MusicXml.barList(idea)
        val measures = MusicXml.measuresOf(idea, staff, bars)
        val keys = Meter.beamKeys(idea, staff)
        val events = idea.staff(staff)
        val line = StringBuilder()
        val words = StringBuilder()
        var prevSig = bars.first().sig
        for ((mi, list) in measures.withIndex()) {
            val bar = bars[mi]
            if (mi > 0 && (bar.sig.num != prevSig.num || bar.sig.den != prevSig.den)) line.append("[M:${bar.sig.num}/${bar.sig.den}] ")
            prevSig = bar.sig
            val accState = HashMap<Int, Int>()
            if (list.isEmpty()) line.append("z").append(lengthText(bar.length))
            for (i in list) {
                val e = events[i]
                val m = e.marks
                if (staff == 0 && m != null) {
                    if (m.repeatStart) line.append("|: ")
                    m.volta?.let { line.append("[$it ") }
                    m.tempo?.let { line.append("[Q:1/4=$it] ") }
                    m.rehearsal?.let { line.append("\"^[$it]\"") }
                    m.section?.let { line.append("\"^${it.replace("\"", "")}\"") }
                    m.text?.let { line.append("\"^${it.replace("\"", "")}\"") }
                    m.tempoMark?.let { line.append("\"^${it.label}\"") }
                    if (m.segno) line.append("!segno!")
                    if (m.coda) line.append("!coda!")
                }
                val tr = e.tuplet
                if (tr != null && events.getOrNull(i - 1)?.tuplet?.id != tr.id) {
                    var n = 0
                    while (events.getOrNull(i + n)?.tuplet?.id == tr.id) n++
                    line.append("(").append(tr.actual).append(':').append(tr.normal).append(':').append(n)
                }
                e.dynamic?.let { line.append("!").append(it.label).append("!") }
                e.hairpin?.let { line.append(if (it == Hairpin.CRESC) "!crescendo(!" else "!diminuendo(!") }
                for (a in e.articulations) line.append(
                    when (a) {
                        Articulation.STACCATO -> "."
                        Articulation.ACCENT -> "!accent!"
                        Articulation.TENUTO -> "!tenuto!"
                        Articulation.MARCATO -> "!marcato!"
                        Articulation.FERMATA -> "!fermata!"
                    }
                )
                val prevE = events.getOrNull(i - 1)
                if (e.slurToNext && prevE?.slurToNext != true) line.append("(")
                e.chord?.let { line.append('"').append(it.text.replace("\"", "")).append('"') }
                val pitches = e.pitches
                if (pitches.isEmpty()) line.append('z')
                else {
                    val parts = pitches.map { p ->
                        val current = accState[p.diatonicIndex] ?: KeySig.alterFor(p.step, idea.keyFifths)
                        val tiedFromPrev = prevE != null && prevE.tieToNext && prevE.pitches.any { it == p }
                        val acc = if (p.alter != current && !tiedFromPrev) p.alter else null
                        accState[p.diatonicIndex] = p.alter
                        pitchText(p, acc)
                    }
                    if (parts.size > 1) line.append('[').append(parts.joinToString("")).append(']') else line.append(parts[0])
                }
                line.append(lengthText(e.rawDuration()))
                if (e.tieToNext && pitches.isNotEmpty()) line.append('-')
                if (!e.slurToNext && prevE?.slurToNext == true) line.append(")")
                // fin del regulador
                val next = events.getOrNull(i + 1)
                if (e.hairpin == null && next != null && (next.dynamic != null || next.hairpin != null)) {
                    val open = (i downTo 0).firstOrNull { events[it].hairpin != null || events[it].dynamic != null }
                    if (open != null && events[open].hairpin != null) {
                        line.append(if (events[open].hairpin == Hairpin.CRESC) "!crescendo)!" else "!diminuendo)!")
                    }
                }
                if (staff == 0 && m != null) {
                    if (m.toCoda) line.append("\"^To Coda\"")
                    if (m.fine) line.append("!fine!")
                    m.jump?.let { j ->
                        line.append(when (j) {
                            Jump.DC -> "!D.C.!"; Jump.DS -> "!D.S.!"
                            else -> "\"^${j.label}\""
                        })
                    }
                }
                val nextKey = keys.getOrNull(i + 1)
                if (keys[i] == null || nextKey != keys[i]) line.append(' ')
                if (withLyrics && pitches.isNotEmpty()) {
                    val tiedFromPrev = prevE != null && prevE.tieToNext && prevE.pitches.any { it.midi == e.pitches.first().midi }
                    if (!tiedFromPrev) {
                        val l = e.lyric
                        if (l.isNullOrEmpty()) words.append("* ")
                        else if (l.endsWith("-")) words.append(l.removeSuffix("-").replace(" ", "~")).append("-")
                        else words.append(l.replace(" ", "~")).append(' ')
                    }
                }
                if (staff == 0 && m?.repeatEnd == true) line.append(":|")
            }
            val last = mi == measures.size - 1
            val endsRepeat = staff == 0 && list.isNotEmpty() && events[list.last()].marks?.repeatEnd == true
            line.append(if (last) (if (endsRepeat) "]" else "|]") else (if (endsRepeat) " " else "| "))
            if ((mi + 1) % 4 == 0 || last) {
                sb.append(line.toString().trim()).append('\n')
                if (words.isNotBlank()) sb.append("w: ").append(words.toString().trim()).append('\n')
                line.clear()
                words.clear()
            }
        }
        return sb.toString()
    }

    fun write(idea0: Idea): String {
        var nid = 1_000_000L
        val idea = Durations.fitToMeasures(idea0) { nid++ }
        val sb = StringBuilder()
        val sig = Bars.of(idea).list.first().sig
        sb.append("X:1\n")
        sb.append("T:").append(idea.title).append('\n')
        if (idea.notes.isNotBlank()) idea.notes.lines().forEach { sb.append("N:").append(it).append('\n') }
        sb.append("M:").append(sig.num).append('/').append(sig.den).append('\n')
        sb.append("L:1/16\n")
        sb.append("Q:1/4=").append(idea.playback.tempo).append('\n')
        if (idea.grandStaff) {
            sb.append("%%score {1 2}\n")
            sb.append("V:1 clef=treble\nV:2 clef=bass\n")
        }
        sb.append("K:").append(KeySig.abcName(idea.keyFifths, idea.mode))
        if (!idea.grandStaff && idea.clef == Clef.BASS) sb.append(" clef=bass")
        sb.append('\n')
        if (idea.grandStaff) {
            sb.append("V:1\n").append(voice(idea, 0, true))
            sb.append("V:2\n").append(voice(idea, 1, false))
        } else sb.append(voice(idea, 0, true))
        return sb.toString()
    }
}

/** Texto simple: acordes, secciones y letra por compás. */
object PlainText {
    fun write(idea0: Idea, solfege: Boolean): String {
        var nid = 1_000_000L
        val idea = Durations.fitToMeasures(idea0) { nid++ }
        val sb = StringBuilder()
        sb.append(idea.title).append('\n')
        sb.append(idea.clef.label).append(" · ").append(KeySig.name(idea.keyFifths, solfege, idea.mode))
            .append(" · ").append(idea.timeNum).append('/').append(idea.timeDen)
            .append(" · ♩ = ").append(idea.playback.tempo).append("\n")
        if (idea.notes.isNotBlank()) sb.append("\nNotas: ").append(idea.notes).append('\n')
        sb.append('\n')
        val bars = MusicXml.barList(idea)
        val measures = MusicXml.measuresOf(idea, 0, bars)
        var lyricOpen = false
        for ((mi, idx) in measures.withIndex()) {
            val list = idx.map { idea.events[it] }
            list.forEach { e ->
                val m = e.marks ?: return@forEach
                val head = listOfNotNull(m.rehearsal?.let { "[$it]" }, m.section).joinToString(" ")
                if (head.isNotEmpty()) sb.append("\n").append(head).append('\n')
            }
            val chords = list.mapNotNull { it.chord?.text }
            val lyric = StringBuilder()
            for (e in list) {
                val l = e.lyric ?: continue
                if (lyric.isNotEmpty() && !lyricOpen) lyric.append(' ')
                lyric.append(l.removeSuffix("-"))
                lyricOpen = l.endsWith("-")
            }
            val marks = list.mapNotNull { it.marks }.flatMap { m ->
                listOfNotNull(
                    if (m.repeatStart) "|:" else null, m.volta?.let { "$it." }, if (m.repeatEnd) ":|" else null,
                    m.jump?.label, if (m.fine) "Fine" else null, if (m.toCoda) "a la Coda" else null,
                    if (m.segno) "Segno" else null, if (m.coda) "Coda" else null, m.text,
                )
            }
            sb.append(String.format("%3d | ", bars[mi].number))
            sb.append(if (chords.isEmpty()) "%" else chords.joinToString(" "))
            if (lyric.isNotEmpty()) sb.append("  —  ").append(lyric).append(if (lyricOpen) "-" else "")
            if (marks.isNotEmpty()) sb.append("   (").append(marks.joinToString(", ")).append(")")
            sb.append('\n')
        }
        if (idea.lyricsRaw.isNotBlank()) {
            sb.append("\nLetra:\n").append(idea.lyricsRaw.replace(Regex("(?<=\\p{L})-(?=\\p{L})"), "")).append('\n')
        }
        return sb.toString()
    }
}
