package com.musyn.model

/** Un compás concreto de la idea: inicio, duración y métrica en vigor. */
class Bar(
    val index: Int,          // posición en la lista (0, 1, 2...)
    val number: Int,         // número visible (la anacrusa es el compás 0)
    val start: Fraction,
    val length: Fraction,
    val sig: TimeSig,
    /** Desplazamiento métrico: en una anacrusa, cuánto del compás completo "falta" al principio. */
    val offset: Fraction,
) {
    val end: Fraction get() = start + length
    val isPickup: Boolean get() = offset > Fraction.ZERO
}

/**
 * Mapa de compases: tiene en cuenta la anacrusa y los cambios de compás (marcados en los
 * eventos del pentagrama superior).
 */
class Bars(val list: List<Bar>, private val lastSig: TimeSig) {

    fun at(t: Fraction): Bar {
        if (list.isEmpty()) return Bar(0, 1, Fraction.ZERO, lastSig.length, lastSig, Fraction.ZERO)
        var lo = 0
        var hi = list.size - 1
        if (t >= list.last().end) {
            // fuera del mapa: extrapolar con la última métrica
            val last = list.last()
            val k = ((t - last.end) / lastSig.length).floor()
            val start = last.end + lastSig.length * k
            return Bar(list.size + k.toInt(), last.number + 1 + k.toInt(), start, lastSig.length, lastSig, Fraction.ZERO)
        }
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (list[mid].start <= t) lo = mid else hi = mid - 1
        }
        return list[lo]
    }

    companion object {
        fun of(idea: Idea): Bars {
            val events = idea.events
            val onsets = idea.onsets()
            val total = idea.totalLength()
            val changes = events.indices.mapNotNull { i -> events[i].marks?.timeSig?.let { onsets[i] to it } }
            var sig = idea.timeSig
            // un cambio en el primer evento sustituye a la métrica inicial
            changes.firstOrNull { it.first == Fraction.ZERO }?.let { sig = it.second }
            val out = mutableListOf<Bar>()
            var start = Fraction.ZERO
            val pickup = idea.pickupLength
            var number = if (pickup > Fraction.ZERO) 0 else 1
            var first = true
            while (start < total || out.isEmpty()) {
                val full = sig.length
                val len = if (first && pickup > Fraction.ZERO) pickup else full
                var end = start + len
                val nextChange = changes.firstOrNull { it.first > start }
                if (nextChange != null && nextChange.first < end) end = nextChange.first
                val offset = if (first && pickup > Fraction.ZERO) full - pickup else Fraction.ZERO
                out.add(Bar(out.size, number, start, end - start, sig, offset))
                number++
                first = false
                start = end
                changes.firstOrNull { it.first == start }?.let { sig = it.second }
                if (out.size > 5000) break
            }
            return Bars(out, sig)
        }
    }
}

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

    fun grouping(sig: TimeSig): List<Int> = parseGrouping(sig.grouping, sig.num) ?: defaultGrouping(sig.num, sig.den)

    fun grouping(idea: Idea): List<Int> = grouping(idea.timeSig)

    /** Duración de cada pulso del compás. */
    fun beatLengths(sig: TimeSig): List<Fraction> = grouping(sig).map { Fraction.of(it, sig.den) }

    fun beatLengths(idea: Idea): List<Fraction> = beatLengths(idea.timeSig)

    /** Inicio de cada pulso dentro del compás completo. */
    fun beatStarts(sig: TimeSig): List<Fraction> {
        var t = Fraction.ZERO
        return beatLengths(sig).map { l -> val s = t; t += l; s }
    }

    fun beatStarts(idea: Idea): List<Fraction> = beatStarts(idea.timeSig)

    /** Índice del pulso que contiene la posición (relativa al compás completo). */
    fun beatIndexAt(sig: TimeSig, posInMeasure: Fraction): Int {
        val starts = beatStarts(sig)
        var idx = 0
        for ((i, s) in starts.withIndex()) if (posInMeasure >= s) idx = i
        return idx
    }

    /** Posición métrica de t dentro de su compás (contando la parte que falta en la anacrusa). */
    fun posInBar(bar: Bar, t: Fraction): Fraction = t - bar.start + bar.offset

    class GridPoint(val t: Fraction, val beatIndex: Int, val sub: Int)

    /**
     * Rejilla de pulsos (y subdivisiones) en [a, b). Siempre incluye a; si a no cae en la
     * rejilla, aparece con beatIndex = -1.
     */
    fun grid(idea: Idea, a: Fraction, b: Fraction, subdivisions: (Fraction) -> Int): List<GridPoint> =
        grid(Bars.of(idea), a, b, subdivisions)

    fun grid(bars: Bars, a: Fraction, b: Fraction, subdivisions: (Fraction) -> Int): List<GridPoint> {
        val out = mutableListOf<GridPoint>()
        var bar = bars.at(a)
        var guard = 0
        while (bar.start < b && guard++ < 10000) {
            val starts = beatStarts(bar.sig)
            val lengths = beatLengths(bar.sig)
            for (i in starts.indices) {
                val n = subdivisions(lengths[i]).coerceAtLeast(1)
                for (j in 0 until n) {
                    val t = bar.start - bar.offset + starts[i] + lengths[i] * Fraction.of(j.toLong(), n.toLong())
                    if (t >= a && t < b && t >= bar.start && t < bar.end) out.add(GridPoint(t, i, j))
                }
            }
            bar = bars.at(bar.end)
        }
        if (out.isEmpty() || out.first().t != a) out.add(0, GridPoint(a, -1, -1))
        return out
    }

    /** Subdivisión natural de un pulso: 3 si es ternario, 2 si es binario. */
    fun naturalSubdivision(den: Int, beat: Fraction): Int {
        val units = (beat * Fraction.of(den, 1)).floor().toInt()
        return if (units <= 1) 2 else units
    }

    fun naturalSubdivision(idea: Idea, beat: Fraction): Int = naturalSubdivision(idea.timeDen, beat)

    /**
     * Clave de barra para cada evento: los eventos consecutivos con la misma clave se unen
     * con barra. null = no se une (negra o mayor, o silencio).
     */
    fun beamKeys(idea: Idea, staff: Int = 0): List<String?> {
        val events = idea.staff(staff)
        val onsets = Idea.onsetsOf(events)
        val bars = Bars.of(idea)
        return events.mapIndexed { i, e ->
            when {
                e.isRest || e.value.flags == 0 -> null
                e.tuplet != null -> "T${e.tuplet.id}"
                else -> {
                    val bar = bars.at(onsets[i])
                    "B${bar.index}:${beatIndexAt(bar.sig, posInBar(bar, onsets[i]))}"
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

    /** ¿Hay alguna nota que cruce la barra de compás (en cualquier pentagrama)? */
    fun hasOverflow(idea: Idea): Boolean {
        val bars = Bars.of(idea)
        for (s in 0 until idea.staffCount) {
            var t = Fraction.ZERO
            for (e in idea.staff(s)) {
                val end = t + e.duration()
                if (end > bars.at(t).end) return true
                t = end
            }
        }
        return false
    }

    /**
     * Parte las notas que cruzan la barra en notas ligadas (y los silencios en silencios).
     * Los grupos irregulares no se tocan.
     */
    fun fitToMeasures(idea: Idea, newId: () -> Long): Idea {
        val bars = Bars.of(idea)
        var result = idea
        for (s in 0 until idea.staffCount) {
            val out = mutableListOf<NoteEvent>()
            var t = Fraction.ZERO
            for (e in idea.staff(s)) {
                val dur = e.duration()
                val end = t + dur
                val boundary = bars.at(t).end
                if (end <= boundary || e.tuplet != null) {
                    out.add(e); t = end; continue
                }
                val pieces = mutableListOf<Fraction>()
                var cur = t
                while (cur < end) {
                    val segEnd = Fraction.min(bars.at(cur).end, end)
                    pieces.add(segEnd - cur)
                    cur = segEnd
                }
                val figures = pieces.map { decompose(it) }
                if (figures.any { it == null }) { out.add(e); t = end; continue }
                val flat = figures.flatMap { it!! }
                flat.forEachIndexed { k, (v, d) ->
                    val first = k == 0
                    val last = k == flat.size - 1
                    out.add(
                        e.copy(
                            id = if (first) e.id else newId(),
                            value = v,
                            dots = d,
                            chord = if (first) e.chord else null,
                            lyric = if (first) e.lyric else null,
                            dynamic = if (first) e.dynamic else null,
                            hairpin = if (first) e.hairpin else null,
                            marks = if (first) e.marks else null,
                            articulations = if (last) e.articulations else e.articulations.filter { it != Articulation.FERMATA && it != Articulation.STACCATO },
                            slurToNext = if (last) e.slurToNext else false,
                            tieToNext = if (e.isRest) false else if (last) e.tieToNext else true,
                        )
                    )
                }
                t = end
            }
            result = result.withStaff(s, out)
        }
        return result
    }
}
