package com.musyn.model

/** Pulsos, agrupaciones y barras según el compás. */
object Meter {

    /** Agrupación por defecto, en unidades de 1/timeDen. */
    fun defaultGrouping(num: Int, den: Int): List<Int> = when {
        den <= 4 -> List(num) { 1 }
        num % 3 == 0 && num > 3 -> List(num / 3) { 3 }          // 6/8, 9/8, 12/8
        num <= 3 -> listOf(num)                                    // 2/8, 3/8
        num % 2 == 0 -> List(num / 2) { 2 }                         // 4/8, 8/8...
        else -> List((num - 3) / 2) { 2 } + 3                       // 5/8 = 2+3, 7/8 = 2+2+3
    }

    /** "2+2+3" -> [2,2,3] si suma el numerador; si no, null. */
    fun parseGrouping(text: String, num: Int): List<Int>? {
        if (text.isBlank()) return null
        val parts = text.split('+', ' ', ',').filter { it.isNotBlank() }.map { it.trim().toIntOrNull() ?: return null }
        if (parts.any { it <= 0 } || parts.sum() != num) return null
        return parts
    }

    fun grouping(idea: Idea): List<Int> =
        parseGrouping(idea.grouping, idea.timeNum) ?: defaultGrouping(idea.timeNum, idea.timeDen)

    /** Duración de cada pulso del compás. */
    fun beatLengths(idea: Idea): List<Fraction> = grouping(idea).map { Fraction.of(it, idea.timeDen) }

    /** Inicio de cada pulso dentro del compás. */
    fun beatStarts(idea: Idea): List<Fraction> {
        var t = Fraction.ZERO
        return beatLengths(idea).map { l -> val s = t; t += l; s }
    }

    /** Índice del pulso que contiene la posición (relativa al compás). */
    fun beatIndexAt(idea: Idea, posInMeasure: Fraction): Int {
        val starts = beatStarts(idea)
        var idx = 0
        for ((i, s) in starts.withIndex()) if (posInMeasure >= s) idx = i
        return idx
    }

    class GridPoint(val t: Fraction, val beatIndex: Int, val sub: Int)

    /**
     * Rejilla de pulsos (y subdivisiones) en [a, b). Siempre incluye a; si a no cae en la
     * rejilla, aparece con beatIndex = -1.
     */
    fun grid(idea: Idea, a: Fraction, b: Fraction, subdivisions: (Fraction) -> Int): List<GridPoint> {
        val m = idea.measureLength
        val starts = beatStarts(idea)
        val lengths = beatLengths(idea)
        val out = mutableListOf<GridPoint>()
        var k = (a / m).floor()
        while (m * k < b) {
            for (i in starts.indices) {
                val n = subdivisions(lengths[i]).coerceAtLeast(1)
                for (j in 0 until n) {
                    val t = m * k + starts[i] + lengths[i] * Fraction.of(j.toLong(), n.toLong())
                    if (t >= a && t < b) out.add(GridPoint(t, i, j))
                }
            }
            k++
        }
        if (out.isEmpty() || out.first().t != a) out.add(0, GridPoint(a, -1, -1))
        return out
    }

    /** Subdivisión natural de un pulso: 3 si es ternario, 2 si es binario. */
    fun naturalSubdivision(idea: Idea, beat: Fraction): Int {
        val units = (beat * Fraction.of(idea.timeDen, 1)).floor().toInt()
        return when {
            units <= 1 -> 2
            units % 3 == 0 -> units
            else -> units
        }
    }

    /**
     * Clave de barra para cada evento: los eventos consecutivos con la misma clave se unen
     * con barra. null = no se une (negra o mayor, o silencio).
     */
    fun beamKeys(idea: Idea): List<String?> {
        val onsets = idea.onsets()
        val m = idea.measureLength
        return idea.events.mapIndexed { i, e ->
            when {
                e.isRest || e.value.flags == 0 -> null
                e.tuplet != null -> "T${e.tuplet.id}"
                else -> {
                    val measure = (onsets[i] / m).floor()
                    val pos = onsets[i] - m * measure
                    "B$measure:${beatIndexAt(idea, pos)}"
                }
            }
        }
    }
}

/** Duraciones: descomponer en figuras y ajustar notas a los compases. */
object Durations {

    private val candidates: List<Pair<NoteValue, Int>> =
        NoteValue.entries.flatMap { v -> (0..2).map { d -> v to d } }
            .filter { (v, d) -> !(v == NoteValue.THIRTYSECOND && d > 0) }
            .sortedByDescending { (v, d) -> NoteEvent.rawDuration(v, d) }

    /** Descompone una duración en figuras (de mayor a menor). null si no es posible. */
    fun decompose(total: Fraction): List<Pair<NoteValue, Int>>? {
        val out = mutableListOf<Pair<NoteValue, Int>>()
        var rest = total
        while (rest > Fraction.ZERO) {
            val pick = candidates.firstOrNull { (v, d) -> NoteEvent.rawDuration(v, d) <= rest } ?: return null
            out.add(pick)
            rest -= NoteEvent.rawDuration(pick.first, pick.second)
            if (out.size > 12) return null
        }
        return out
    }

    /** ¿Hay alguna nota que cruce la barra de compás? */
    fun hasOverflow(idea: Idea): Boolean {
        val m = idea.measureLength
        var t = Fraction.ZERO
        for (e in idea.events) {
            val end = t + e.duration()
            val boundary = m * ((t / m).floor() + 1)
            if (end > boundary) return true
            t = end
        }
        return false
    }

    /**
     * Parte las notas que cruzan la barra en notas ligadas (y los silencios en silencios).
     * Los grupos irregulares no se tocan.
     */
    fun fitToMeasures(idea: Idea, newId: () -> Long): Idea {
        val m = idea.measureLength
        val out = mutableListOf<NoteEvent>()
        var t = Fraction.ZERO
        for (e in idea.events) {
            val dur = e.duration()
            val end = t + dur
            val boundary = m * ((t / m).floor() + 1)
            if (end <= boundary || e.tuplet != null) {
                out.add(e); t = end; continue
            }
            // trozos: hasta la barra, compases completos, resto
            val pieces = mutableListOf<Fraction>()
            var cur = t
            var b = boundary
            while (cur < end) {
                val segEnd = Fraction.min(b, end)
                pieces.add(segEnd - cur)
                cur = segEnd
                b += m
            }
            val figures = pieces.map { decompose(it) }
            if (figures.any { it == null }) { out.add(e); t = end; continue }
            val flat = figures.flatMap { it!! }
            flat.forEachIndexed { k, (v, d) ->
                val last = k == flat.size - 1
                out.add(
                    e.copy(
                        id = if (k == 0) e.id else newId(),
                        value = v,
                        dots = d,
                        chord = if (k == 0) e.chord else null,
                        lyric = if (k == 0) e.lyric else null,
                        tieToNext = if (e.isRest) false else if (last) e.tieToNext else true,
                    )
                )
            }
            t = end
        }
        return idea.copy(events = out)
    }
}
