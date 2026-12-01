package com.musyn.model

/** Análisis armónico, rearmonización, segunda voz y cambio de modo. */
object Harmony {

    private val ROMAN = listOf("I", "II", "III", "IV", "V", "VI", "VII")

    class Analysis(val numeral: String, val function: String?, val note: String?) {
        override fun toString() = numeral + (function?.let { " ($it)" } ?: "") + (note?.let { " · $it" } ?: "")
    }

    private fun core(c: ParsedChord): Triple<Int?, Int?, Int?> {
        val s = c.intervals.toSet()
        val third = when { 4 in s -> 4; 3 in s -> 3; else -> null }
        val fifth = when { 7 in s -> 7; 6 in s -> 6; 8 in s -> 8; else -> null }
        val seventh = when {
            11 in s -> 11
            10 in s -> 10
            9 in s && third == 3 && fifth == 6 -> 9
            else -> null
        }
        return Triple(third, fifth, seventh)
    }

    private fun functionOf(mode: Mode, degree: Int): String = when (degree) {
        0, 2, 5 -> "T"
        1, 3 -> "S"
        else -> "D"
    }.let { if (mode == Mode.MAJOR || mode == Mode.MINOR) it else it }

    private fun numeral(degree: Int, accidental: Int, third: Int?, fifth: Int?, seventh: Int?): String {
        val base = ROMAN[degree]
        val minorish = third == 3
        var n = if (minorish) base.lowercase() else base
        val acc = when { accidental < 0 -> "♭".repeat(-accidental); accidental > 0 -> "♯".repeat(accidental); else -> "" }
        n = acc + n
        n += when {
            third == 3 && fifth == 6 && seventh == 9 -> "°7"
            third == 3 && fifth == 6 && seventh == 10 -> "ø7"
            third == 3 && fifth == 6 -> "°"
            third == 4 && fifth == 8 -> "+" + (if (seventh != null) "7" else "")
            seventh == 11 -> "maj7"
            seventh == 10 -> "7"
            else -> ""
        }
        return n
    }

    fun analyze(c: ParsedChord, fifths: Int, mode: Mode): Analysis? {
        if (c.noChord) return null
        val (tStep, tAlter) = KeySig.tonic(fifths, mode)
        val tonicPc = Math.floorMod(tStep.semis + tAlter, 12)
        val r = Math.floorMod(c.rootPc - tonicPc, 12)
        val degree = Math.floorMod(c.rootStep.diatonic - tStep.diatonic, 7)
        val acc = Math.floorMod(r - mode.intervals[degree] + 6, 12) - 6
        val (third, fifth, seventh) = core(c)
        val num = numeral(degree, acc, third, fifth, seventh)
        val bassText = if (c.bassStep != null && c.bassPc != c.rootPc) {
            val bi = Math.floorMod(c.bassPc - c.rootPc, 12)
            when (bi) { 3, 4 -> "⁶"; 7 -> "⁶₄"; 10, 11 -> "⁴₂"; else -> "" }
        } else ""

        val (dt, df, ds) = KeySig.diatonicIntervals(mode, degree)
        val diatonic = acc == 0 && (third == null || third == dt) && (fifth == null || fifth == df) &&
            (seventh == null || seventh == ds)
        if (diatonic) return Analysis(num + bassText, functionOf(mode, degree), null)

        // dominante de la dominante en menor armónica (V mayor en menor) también es "diatónica"
        if (acc == 0 && degree == 4 && third == 4 && (mode == Mode.MINOR || mode == Mode.DORIAN)) {
            return Analysis(num + bassText, "D", "dominante armónica")
        }
        // dominante secundaria
        val dominantLike = third == 4 && (fifth == 7 || fifth == null) && (seventh == null || seventh == 10)
        if (dominantLike) {
            val target = Math.floorMod(r + 5, 12)
            val td = mode.intervals.indexOf(target)
            if (td > 0) {
                val (t3, t5, _) = KeySig.diatonicIntervals(mode, td)
                if (!(t3 == 3 && t5 == 6)) {
                    val targetNum = numeral(td, 0, t3, t5, null).trimEnd('°')
                    return Analysis((if (seventh != null) "V7" else "V") + "/" + targetNum, "D", "dominante secundaria")
                }
            }
            // sustituto tritonal de la dominante
            if (Math.floorMod(r - 1, 12) == 0 && seventh == 10) return Analysis("subV7", "D", "sustituto tritonal")
        }
        // préstamo del modo paralelo
        val parallel = if (mode == Mode.MAJOR) Mode.MINOR else Mode.MAJOR
        val pd = parallel.intervals.indexOf(r)
        if (pd >= 0) {
            val (p3, p5, p7) = KeySig.diatonicIntervals(parallel, pd)
            if ((third == null || third == p3) && (fifth == null || fifth == p5) && (seventh == null || seventh == p7)) {
                return Analysis(num + bassText, functionOf(parallel, pd), "préstamo modal (${parallel.label})")
            }
        }
        // disminuido de paso
        if (third == 3 && fifth == 6 && seventh == 9) return Analysis(num, "D", "disminuido de paso")
        return Analysis(num + bassText, null, "cromático")
    }

    // ---------- notas de la melodía frente al acorde ----------

    enum class ToneKind { CHORD, TENSION, OUTSIDE }

    fun classify(pitchPc: Int, c: ParsedChord): ToneKind {
        if (c.noChord) return ToneKind.CHORD
        val rel = Math.floorMod(pitchPc - c.rootPc, 12)
        val chordPcs = c.intervals.map { Math.floorMod(it, 12) }.toSet()
        if (rel in chordPcs) return ToneKind.CHORD
        val (third, _, seventh) = core(c)
        val tensions = mutableSetOf(2, 9)
        if (third == 3) tensions.add(5)
        if (third == 4 && seventh != null) tensions.add(6)
        if (third == 4 && seventh == 10) { tensions.add(1); tensions.add(3); tensions.add(8) }
        if (third == null) { tensions.add(5); tensions.add(2) }
        return if (rel in tensions) ToneKind.TENSION else ToneKind.OUTSIDE
    }

    /** Acorde vigente para cada evento de un pentagrama (teniendo en cuenta los dos pentagramas). */
    fun activeChords(idea: Idea, staff: Int): List<ParsedChord?> {
        val marks = mutableListOf<Pair<Fraction, ParsedChord?>>()
        for (s in 0 until idea.staffCount) {
            val ev = idea.staff(s)
            val on = Idea.onsetsOf(ev)
            ev.forEachIndexed { i, e -> e.chord?.let { c -> marks.add(on[i] to ChordParser.parse(c.text)) } }
        }
        marks.sortBy { it.first }
        val ev = idea.staff(staff)
        val on = Idea.onsetsOf(ev)
        return ev.indices.map { i ->
            marks.lastOrNull { it.first <= on[i] }?.second
        }
    }

    // ---------- rearmonización ----------

    class Suggestion(val text: String, val label: String)

    private fun root(c: ParsedChord) = c.rootStep.letter to (if (c.rootAlter > 0) "#".repeat(c.rootAlter) else "b".repeat(-c.rootAlter))

    private fun moved(c: ParsedChord, steps: Int, semis: Int): String {
        val (l, a) = root(c)
        return Transposer.transposeName(l[0], a, steps, semis)
    }

    fun reharmonize(current: ParsedChord, next: ParsedChord?, fifths: Int, mode: Mode): List<Suggestion> {
        val out = mutableListOf<Suggestion>()
        if (current.noChord) return out
        val (third, fifth, seventh) = core(current)
        val rootTxt = moved(current, 0, 0)
        if (third == 4 && seventh == 10) {
            out.add(Suggestion(moved(current, 4, 6) + "7", "Sustitución tritonal"))
            out.add(Suggestion(moved(current, 4, 7) + "m7", "Preparar con ii–V (ii)"))
        }
        if (third == 4 && seventh != 10) {
            out.add(Suggestion(moved(current, 5, 9) + "m7", "Relativo menor"))
            out.add(Suggestion(moved(current, 2, 4) + "m7", "Mediante"))
            out.add(Suggestion(rootTxt + "m", "Préstamo menor"))
        }
        if (third == 3) {
            out.add(Suggestion(moved(current, 2, 3) + "maj7", "Relativo mayor"))
            out.add(Suggestion(rootTxt + "7", "Dominante secundaria"))
            out.add(Suggestion(moved(current, -2, -4) + "maj7", "Submediante"))
        }
        if (next != null && !next.noChord) {
            val (nl, na) = root(next)
            val v = Transposer.transposeName(nl[0], na, 4, 7)
            out.add(Suggestion(v + "7", "Dominante del siguiente (V7/…)"))
            val ii = Transposer.transposeName(nl[0], na, 1, 2)
            out.add(Suggestion(ii + "m7", "ii del siguiente"))
            val dim = Transposer.transposeName(nl[0], na, -1, -1)
            out.add(Suggestion(dim + "dim7", "Disminuido de paso"))
        }
        // préstamos habituales
        val (tStep, tAlt) = KeySig.tonic(fifths, mode)
        val tonicTxt = KeySig.rootText(tStep, tAlt)
        if (mode == Mode.MAJOR) {
            out.add(Suggestion(Transposer.transposeName(tonicTxt[0], tonicTxt.drop(1), 5, 8), "♭VI (préstamo)"))
            out.add(Suggestion(Transposer.transposeName(tonicTxt[0], tonicTxt.drop(1), 6, 10), "♭VII (préstamo)"))
            out.add(Suggestion(Transposer.transposeName(tonicTxt[0], tonicTxt.drop(1), 3, 5) + "m", "iv (préstamo)"))
        }
        // colores del mismo acorde
        val colors = when {
            third == 4 && seventh == null -> listOf("maj7" to "Con séptima mayor", "6" to "Sexta", "add9" to "Novena añadida", "sus4" to "Suspendido")
            third == 4 && seventh == 10 -> listOf("9" to "Novena", "13" to "Trecena", "7sus4" to "Suspendido", "7b9" to "Novena menor")
            third == 4 && seventh == 11 -> listOf("maj9" to "Novena", "6/9" to "Seis-nueve")
            third == 3 && seventh == null -> listOf("m7" to "Con séptima", "m6" to "Sexta", "madd9" to "Novena añadida")
            third == 3 && seventh == 10 -> listOf("m9" to "Novena", "m11" to "Oncena")
            else -> emptyList()
        }
        colors.forEach { (suf, lab) -> out.add(Suggestion(rootTxt + suf, "Color: $lab")) }
        return out.distinctBy { it.text }.filter { ChordParser.parse(it.text) != null }
    }

    // ---------- segunda voz ----------

    enum class SecondVoice(val label: String, val steps: Int) {
        THIRD_BELOW("Terceras por debajo", -2), THIRD_ABOVE("Terceras por encima", 2),
        SIXTH_BELOW("Sextas por debajo", -5), OCTAVE_BELOW("Octava por debajo", -7),
    }

    fun secondVoice(idea: Idea, staff: Int, from: Int, to: Int, kind: SecondVoice): Idea {
        val ev = idea.staff(staff)
        val chords = activeChords(idea, staff)
        val out = ev.mapIndexed { i, e ->
            val p = e.pitch
            if (i < from || i > to || p == null) return@mapIndexed e
            val chord = chords[i]
            fun candidate(steps: Int): Pitch {
                val d = p.diatonicIndex + steps
                val st = Step.fromDiatonic(d)
                return Pitch.fromDiatonic(d, KeySig.alterFor(st, idea.keyFifths))
            }
            var c = candidate(kind.steps)
            if (chord != null && kind != SecondVoice.OCTAVE_BELOW && classify(Math.floorMod(c.midi, 12), chord) == ToneKind.OUTSIDE) {
                // buscar la nota del acorde más cercana en la misma dirección
                val dir = if (kind.steps < 0) -1 else 1
                val alts = listOf(kind.steps + dir, kind.steps - dir, kind.steps + 2 * dir, kind.steps - 2 * dir)
                    .filter { it != 0 && Math.signum(it.toDouble()).toInt() == dir }
                alts.map { candidate(it) }.firstOrNull { classify(Math.floorMod(it.midi, 12), chord) == ToneKind.CHORD }?.let { c = it }
            }
            if (kind == SecondVoice.OCTAVE_BELOW) c = p.copy(octave = p.octave - 1)
            if (e.extra.any { it.midi == c.midi } || c.midi == p.midi) e else e.copy(extra = e.extra + c)
        }
        return idea.withStaff(staff, out)
    }

    // ---------- cambio de modo ----------

    fun changeMode(idea: Idea, newMode: Mode): Idea {
        val (tStep, tAlter) = KeySig.tonic(idea.keyFifths, idea.mode)
        val newFifths = KeySig.fifthsFor(tStep, tAlter, newMode)
            ?: (-7..7).filter { KeySig.tonicPc(it, newMode) == Math.floorMod(tStep.semis + tAlter, 12) }.minByOrNull { Math.abs(it) }
            ?: return idea.copy(mode = newMode)
        val (nStep, _) = KeySig.tonic(newFifths, newMode)
        val stepShift = Math.floorMod(nStep.diatonic - tStep.diatonic + 3, 7) - 3   // ±1 si se respelló la tónica
        fun mapPitch(p: Pitch): Pitch {
            val q = if (stepShift == 0) p else Transposer.transposePitch(p, stepShift, 0)
            val deg = KeySig.degreeOf(q.step, newFifths, newMode)
            val diff = newMode.intervals[deg] - idea.mode.intervals[deg]
            return q.copy(alter = q.alter + diff)
        }
        fun mapChord(text: String): String {
            val c = ChordParser.parse(text) ?: return text
            if (c.noChord) return text
            val oldDeg = Math.floorMod(c.rootStep.diatonic - tStep.diatonic, 7)
            val r = Math.floorMod(c.rootPc - Math.floorMod(tStep.semis + tAlter, 12), 12)
            val (third, fifth, seventh) = core(c)
            val (dt, df, ds) = KeySig.diatonicIntervals(idea.mode, oldDeg)
            val wasDiatonic = r == idea.mode.intervals[oldDeg] && third == dt && (fifth == null || fifth == df) &&
                (seventh == null || seventh == ds)
            val newRoot = mapPitch(Pitch(c.rootStep, c.rootAlter, 4))
            val rest = Regex("^[A-G][#b♯♭]*").replace(text.trim(), "")
            if (!wasDiatonic) return KeySig.rootText(newRoot.step, newRoot.alter) + rest
            val (nt, nf, ns) = KeySig.diatonicIntervals(newMode, KeySig.degreeOf(newRoot.step, newFifths, newMode))
            val suffix = KeySig.qualitySuffix(nt, nf, if (seventh != null) ns else null)
            val bass = c.bassStep?.let { b ->
                val nb = mapPitch(Pitch(b, c.bassAlter, 4))
                "/" + KeySig.rootText(nb.step, nb.alter)
            } ?: ""
            return KeySig.rootText(newRoot.step, newRoot.alter) + suffix + bass
        }
        fun mapEvents(list: List<NoteEvent>) = list.map { e ->
            e.copy(
                pitch = e.pitch?.let { mapPitch(it) },
                extra = e.extra.map { mapPitch(it) },
                chord = e.chord?.let { it.copy(text = mapChord(it.text)) },
            )
        }
        return idea.copy(mode = newMode, keyFifths = newFifths, events = mapEvents(idea.events), lower = mapEvents(idea.lower))
    }
}

/** Transformaciones de un fragmento (motivo). */
object Motif {

    enum class Op(val label: String) {
        INVERSION("Inversión (espejo)"), RETROGRADE("Retrogradación (al revés)"),
        AUGMENT("Aumentación (doble duración)"), DIMINISH("Disminución (mitad)"),
        SEQUENCE_UP("Secuencia un grado arriba"), SEQUENCE_DOWN("Secuencia un grado abajo"),
        REPEAT("Repetir el fragmento"), STEP_UP("Subir un grado"), STEP_DOWN("Bajar un grado"),
    }

    /** Aplica la operación a los eventos [from..to] del pentagrama. null si no es posible. */
    fun apply(idea: Idea, staff: Int, from: Int, to: Int, op: Op, newId: () -> Long): Idea? {
        val ev = idea.staff(staff)
        if (from < 0 || to >= ev.size || from > to) return null
        val seg = ev.subList(from, to + 1)
        val f = idea.keyFifths
        fun diatonicShift(p: Pitch, steps: Int): Pitch {
            val d = p.diatonicIndex + steps
            val st = Step.fromDiatonic(d)
            // conserva alteraciones cromáticas respecto a la armadura
            val chroma = p.alter - KeySig.alterFor(p.step, f)
            return Pitch.fromDiatonic(d, KeySig.alterFor(st, f) + chroma)
        }
        fun shiftAll(list: List<NoteEvent>, steps: Int) = list.map { e ->
            e.copy(pitch = e.pitch?.let { diatonicShift(it, steps) }, extra = e.extra.map { diatonicShift(it, steps) })
        }
        fun fresh(list: List<NoteEvent>) = list.mapIndexed { k, e ->
            e.copy(id = newId(), lyric = null, marks = null, tieToNext = if (k == list.size - 1) false else e.tieToNext,
                tuplet = e.tuplet?.let { t -> t.copy(id = t.id + 7919) })
        }
        val newSeg: List<NoteEvent> = when (op) {
            Op.INVERSION -> {
                val axis = seg.firstNotNullOfOrNull { it.pitch }?.diatonicIndex ?: return null
                seg.map { e ->
                    fun inv(p: Pitch): Pitch {
                        val d = 2 * axis - p.diatonicIndex
                        return Pitch.fromDiatonic(d, KeySig.alterFor(Step.fromDiatonic(d), f))
                    }
                    e.copy(pitch = e.pitch?.let { inv(it) }, extra = e.extra.map { inv(it) })
                }
            }
            Op.RETROGRADE -> {
                val rev = seg.reversed()
                // la letra y los acordes se quedan en su sitio
                rev.mapIndexed { k, e ->
                    e.copy(lyric = seg[k].lyric, chord = seg[k].chord, marks = seg[k].marks,
                        tieToNext = false, slurToNext = if (k == rev.size - 1) false else e.slurToNext)
                }
            }
            Op.AUGMENT, Op.DIMINISH -> {
                val delta = if (op == Op.AUGMENT) -1 else 1
                seg.map { e ->
                    val idx = e.value.ordinal + delta
                    if (idx !in NoteValue.entries.indices) return null
                    e.copy(value = NoteValue.entries[idx])
                }
            }
            Op.STEP_UP -> shiftAll(seg, 1)
            Op.STEP_DOWN -> shiftAll(seg, -1)
            Op.SEQUENCE_UP, Op.SEQUENCE_DOWN, Op.REPEAT -> {
                val steps = when (op) { Op.SEQUENCE_UP -> 1; Op.SEQUENCE_DOWN -> -1; else -> 0 }
                val copy = fresh(shiftAll(seg, steps))
                val list = ev.toMutableList()
                list.addAll(to + 1, copy)
                return idea.withStaff(staff, list)
            }
        }
        val list = ev.toMutableList()
        for (k in seg.indices) list[from + k] = newSeg[k]
        return idea.withStaff(staff, list)
    }
}

/** Ámbito de voces e instrumentos. */
object Ranges {
    fun of(inst: Instrument): IntRange = when (inst) {
        Instrument.PIANO -> 21..108
        Instrument.FLUTE -> 60..96
        Instrument.PAD -> 24..108
        Instrument.VIOLIN -> 55..103
        Instrument.GUITAR -> 40..88
        Instrument.CELLO -> 36..76
        Instrument.TRUMPET -> 54..86
        Instrument.VOICE -> 48..81
        Instrument.ORGAN -> 36..96
        Instrument.CONTRABASS -> 28..67
        Instrument.BASS_GUITAR -> 28..67
    }

    fun forStaff(idea: Idea, staff: Int): IntRange? {
        val r = idea.view.range
        if (r == VoiceRange.NONE) return null
        if (staff == 1) return of(idea.playback.lowerInstrument)
        return if (r == VoiceRange.AUTO) of(idea.playback.melodyInstrument) else r.low..r.high
    }

    /** Número de notas fuera de rango en la idea. */
    fun outOfRange(idea: Idea): Int {
        var n = 0
        for (s in 0 until idea.staffCount) {
            val r = forStaff(idea, s) ?: continue
            for (e in idea.staff(s)) for (p in e.pitches) if (p.midi !in r) n++
        }
        return n
    }
}
