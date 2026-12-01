package com.musyn.export

import com.musyn.model.Clef
import com.musyn.model.Durations
import com.musyn.model.Fraction
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.Meter
import com.musyn.model.Pitch

/** Notación ABC (texto editable; se abre en EasyABC, abcjs, MuseScore con complemento...). */
object Abc {

    private fun lengthText(f: Fraction): String {
        // L:1/16 -> unidades de semicorchea
        val u = f * Fraction.of(16, 1)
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

    fun write(idea0: Idea): String {
        var nid = 1_000_000L
        val idea = Durations.fitToMeasures(idea0) { nid++ }
        val sb = StringBuilder()
        sb.append("X:1\n")
        sb.append("T:").append(idea.title).append('\n')
        sb.append("M:").append(idea.timeNum).append('/').append(idea.timeDen).append('\n')
        sb.append("L:1/16\n")
        sb.append("Q:1/4=").append(idea.playback.tempo).append('\n')
        sb.append("K:").append(KeySig.abcName(idea.keyFifths))
        if (idea.clef == Clef.BASS) sb.append(" clef=bass")
        sb.append('\n')

        val measures = MusicXml.measures(idea)
        val keys = Meter.beamKeys(idea)
        val events = idea.events
        var gi = 0
        val line = StringBuilder()
        val words = StringBuilder()
        for ((mi, list) in measures.withIndex()) {
            val accState = HashMap<Int, Int>()
            if (list.isEmpty()) line.append("z").append(lengthText(idea.measureLength))
            var k = 0
            while (k < list.size) {
                val e = list[k]
                val i = gi
                // grupo irregular
                val tr = e.tuplet
                if (tr != null && events.getOrNull(i - 1)?.tuplet?.id != tr.id) {
                    var n = 0
                    while (events.getOrNull(i + n)?.tuplet?.id == tr.id) n++
                    line.append("(").append(tr.actual).append(':').append(tr.normal).append(':').append(n)
                }
                e.chord?.let { line.append('"').append(it.text.replace("\"", "")).append('"') }
                val p = e.pitch
                if (p == null) {
                    line.append('z')
                } else {
                    val current = accState[p.diatonicIndex] ?: KeySig.alterFor(p.step, idea.keyFifths)
                    val prev = events.getOrNull(i - 1)
                    val tiedFromPrev = prev != null && prev.tieToNext && prev.pitch == p
                    val acc = if (p.alter != current && !tiedFromPrev) p.alter else null
                    accState[p.diatonicIndex] = p.alter
                    line.append(pitchText(p, acc))
                }
                line.append(lengthText(e.rawDuration()))
                if (e.tieToNext && p != null) line.append('-')
                // espacio = cortar barra
                val nextKey = keys.getOrNull(i + 1)
                if (keys[i] == null || nextKey != keys[i]) line.append(' ')
                // letra
                if (p != null) {
                    val prev = events.getOrNull(i - 1)
                    val tiedFromPrev = prev != null && prev.tieToNext && prev.pitch?.midi == p.midi
                    if (!tiedFromPrev) {
                        val l = e.lyric
                        if (l.isNullOrEmpty()) words.append("* ")
                        else if (l.endsWith("-")) words.append(l.removeSuffix("-").replace(" ", "~")).append("- ")
                        else words.append(l.replace(" ", "~")).append(' ')
                    }
                }
                gi++
                k++
            }
            val last = mi == measures.size - 1
            line.append(if (last) "|]" else "| ")
            if ((mi + 1) % 4 == 0 || last) {
                sb.append(line.toString().trim()).append('\n')
                if (words.isNotBlank()) sb.append("w: ").append(words.toString().trim()).append('\n')
                line.clear()
                words.clear()
            }
        }
        return sb.toString()
    }
}

/** Texto simple: acordes y letra por compás. */
object PlainText {
    fun write(idea0: Idea, solfege: Boolean): String {
        var nid = 1_000_000L
        val idea = Durations.fitToMeasures(idea0) { nid++ }
        val sb = StringBuilder()
        sb.append(idea.title).append('\n')
        sb.append(idea.clef.label).append(" · ").append(KeySig.name(idea.keyFifths, solfege))
            .append(" · ").append(idea.timeNum).append('/').append(idea.timeDen)
            .append(" · ♩ = ").append(idea.playback.tempo).append("\n\n")
        val measures = MusicXml.measures(idea)
        var lyricOpen = false
        for ((mi, list) in measures.withIndex()) {
            val chords = list.mapNotNull { it.chord?.text }
            val lyric = StringBuilder()
            for (e in list) {
                val l = e.lyric ?: continue
                if (lyric.isNotEmpty() && !lyricOpen) lyric.append(' ')
                if (lyric.isEmpty() && !lyricOpen && mi > 0) { /* nueva palabra */ }
                lyric.append(l.removeSuffix("-"))
                lyricOpen = l.endsWith("-")
            }
            sb.append(String.format("%3d | ", mi + 1))
            sb.append(if (chords.isEmpty()) "%" else chords.joinToString(" "))
            if (lyric.isNotEmpty()) sb.append("  —  ").append(lyric).append(if (lyricOpen) "-" else "")
            sb.append('\n')
        }
        if (idea.lyricsRaw.isNotBlank()) {
            sb.append("\nLetra:\n").append(idea.lyricsRaw.replace(Regex("(?<=\\p{L})-(?=\\p{L})"), "")).append('\n')
        }
        return sb.toString()
    }
}
