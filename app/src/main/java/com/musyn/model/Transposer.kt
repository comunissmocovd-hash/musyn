package com.musyn.model

enum class TransposeDirection(val label: String) { NEAREST("Más cercano"), UP("Arriba"), DOWN("Abajo") }

/** Transposición por intervalo (pasos diatónicos + semitonos), conservando la ortografía. */
object Transposer {

    /** Intervalo (pasos, semitonos) para ir de una tonalidad a otra. */
    fun interval(fromFifths: Int, toFifths: Int, dir: TransposeDirection, octaves: Int): Pair<Int, Int> {
        val (fromStep, _) = KeySig.tonic(fromFifths)
        val (toStep, _) = KeySig.tonic(toFifths)
        val s0 = Math.floorMod(KeySig.tonicPc(toFifths) - KeySig.tonicPc(fromFifths), 12)
        val d0 = Math.floorMod(toStep.diatonic - fromStep.diatonic, 7)
        val up = d0 to s0
        val down = if (d0 == 0 && s0 == 0) 0 to 0 else (d0 - 7) to (s0 - 12)
        val base = when (dir) {
            TransposeDirection.UP -> up
            TransposeDirection.DOWN -> down
            TransposeDirection.NEAREST -> if (s0 <= 6) up else down
        }
        return (base.first + 7 * octaves) to (base.second + 12 * octaves)
    }

    fun transposePitch(p: Pitch, steps: Int, semis: Int): Pitch {
        val targetMidi = p.midi + semis
        val di = p.diatonicIndex + steps
        fun spell(index: Int): Pitch {
            val st = Step.fromDiatonic(index)
            val oct = Math.floorDiv(index, 7)
            val natural = (oct + 1) * 12 + st.semis
            return Pitch(st, targetMidi - natural, oct)
        }
        val main = spell(di)
        if (Math.abs(main.alter) <= 1) return main
        return listOf(spell(di - 1), main, spell(di + 1)).minByOrNull { Math.abs(it.alter) }!!
    }

    private fun accText(alter: Int) = when {
        alter > 0 -> "#".repeat(alter)
        alter < 0 -> "b".repeat(-alter)
        else -> ""
    }

    private fun parseAcc(s: String): Int = s.sumOf { c ->
        when (c) { '#', '♯' -> 1; 'b', '♭' -> -1; else -> 0 }.toInt()
    }

    /** Transpone el nombre de una nota (letra + alteraciones) sin octava. */
    fun transposeName(letter: Char, accidentals: String, steps: Int, semis: Int): String {
        val st = Step.fromLetter(letter) ?: return "$letter$accidentals"
        val pc = st.semis + parseAcc(accidentals) + semis
        fun spell(idx: Int): Pair<Step, Int> {
            val ns = Step.fromDiatonic(idx)
            val a = Math.floorMod(pc - ns.semis + 6, 12) - 6
            return ns to a
        }
        val base = st.diatonic + steps
        val cands = listOf(spell(base), spell(base - 1), spell(base + 1))
        val pick = if (Math.abs(cands[0].second) <= 1) cands[0] else cands.minByOrNull { Math.abs(it.second) }!!
        return pick.first.letter + accText(pick.second)
    }

    private val rootRegex = Regex("^([A-G])([#b♯♭]*)(.*)$")
    private val bassRegex = Regex("^(.*)/([A-G])([#b♯♭]*)$")

    fun transposeChordText(text: String, steps: Int, semis: Int): String {
        val t = text.trim()
        val m = rootRegex.matchEntire(t) ?: return text
        val root = transposeName(m.groupValues[1][0], m.groupValues[2], steps, semis)
        var rest = m.groupValues[3]
        val b = bassRegex.matchEntire(rest)
        if (b != null) {
            rest = b.groupValues[1] + "/" + transposeName(b.groupValues[2][0], b.groupValues[3], steps, semis)
        }
        return root + rest
    }

    fun transpose(idea: Idea, toFifths: Int, dir: TransposeDirection, octaves: Int): Idea {
        val (steps, semis) = interval(idea.keyFifths, toFifths, dir, octaves)
        return transposeBy(idea, steps, semis, toFifths)
    }

    fun transposeBy(idea: Idea, steps: Int, semis: Int, newFifths: Int): Idea {
        fun map(list: List<NoteEvent>) = list.map { e ->
            val p = e.pitch?.let { transposePitch(it, steps, semis) }
            val c = e.chord?.let { it.copy(text = transposeChordText(it.text, steps, semis)) }
            e.copy(pitch = p, chord = c, extra = e.extra.map { transposePitch(it, steps, semis) })
        }
        return idea.copy(events = map(idea.events), lower = map(idea.lower), keyFifths = newFifths)
    }

    /** Intervalo efectivo (pasos, semitonos) y armadura escrita para un instrumento transpositor. */
    fun writtenInterval(idea: Idea, inst: TransposingInstrument): Triple<Int, Int, Int> {
        var steps = inst.steps
        val semis = inst.semis
        val shift = Math.floorMod(semis * 7 + 6, 12) - 6
        var f = idea.keyFifths + shift
        if (f > 7) { f -= 12; steps += 1 }
        if (f < -7) { f += 12; steps -= 1 }
        return Triple(steps, semis, f)
    }

    /** Partitura escrita para el instrumento (lo que lee el músico). */
    fun toWritten(idea: Idea, inst: TransposingInstrument): Idea {
        if (inst == TransposingInstrument.CONCERT) return idea
        val (steps, semis, f) = writtenInterval(idea, inst)
        return transposeBy(idea, steps, semis, f)
    }

    /** Altura real a partir de la escrita. */
    fun toConcert(idea: Idea, inst: TransposingInstrument, written: Pitch): Pitch {
        if (inst == TransposingInstrument.CONCERT) return written
        val (steps, semis, _) = writtenInterval(idea, inst)
        return transposePitch(written, -steps, -semis)
    }
}
