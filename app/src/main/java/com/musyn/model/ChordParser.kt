package com.musyn.model

/** Resultado de analizar un cifrado americano. Intervalos en semitonos desde la fundamental. */
data class ParsedChord(
    val rootStep: Step,
    val rootAlter: Int,
    val intervals: List<Int>,
    val bassStep: Step? = null,
    val bassAlter: Int = 0,
    val noChord: Boolean = false,
) {
    val rootPc: Int get() = Math.floorMod(rootStep.semis + rootAlter, 12)
    val bassPc: Int get() = if (bassStep != null) Math.floorMod(bassStep.semis + bassAlter, 12) else rootPc
    val prefersFlats: Boolean get() = rootAlter < 0 || (rootAlter == 0 && rootStep == Step.F)

    fun toneNames(solfege: Boolean): List<String> =
        intervals.map { Names.pitchClass(rootPc + it, prefersFlats, solfege) }
}

/**
 * Analizador de cifrado americano. Acepta, entre otros:
 * C, Cm, Cmin, C-, Cdim, C°, Caug, C+, C5, Csus2, Csus4, Csus, C6, Cm6, C6/9, C69,
 * C7, Cmaj7, CM7, CΔ, CΔ7, Cm7, C-7, CmMaj7, Cm(maj7), Cm7b5, Cø, Cø7, Cdim7, C°7,
 * C7sus4, C9, Cmaj9, Cm9, C11, Cm11, C13, Cmaj13, Cm13, C7b9, C7#9, C7#11, C7b13,
 * C7(b9,#11), C7alt, Cadd9, Cadd2, Cadd11, Cmadd9, C(no3), C7no5, C/E, Am7/G, N.C.
 */
object ChordParser {

    fun parse(input: String): ParsedChord? {
        val s0 = input.trim()
            .replace('♯', '#').replace('♭', 'b').replace("𝄪", "##").replace(" ", "")
        if (s0.isEmpty()) return null
        val up = s0.uppercase()
        if (up == "N.C." || up == "NC" || up == "N.C") {
            return ParsedChord(Step.C, 0, emptyList(), noChord = true)
        }

        val rootStep = Step.fromLetter(s0[0]) ?: return null
        var i = 1
        var rootAlter = 0
        while (i < s0.length && (s0[i] == '#' || s0[i] == 'b') && Math.abs(rootAlter) < 2) {
            rootAlter += if (s0[i] == '#') 1 else -1
            i++
        }
        var body = s0.substring(i)

        // Bajo indicado con barra (C/E). "6/9" no es bajo porque tras la barra no hay letra.
        var bassStep: Step? = null
        var bassAlter = 0
        val slash = body.lastIndexOf('/')
        if (slash >= 0 && slash + 1 < body.length && Step.fromLetter(body[slash + 1]) != null) {
            val b = body.substring(slash + 1)
            bassStep = Step.fromLetter(b[0])
            for (c in b.substring(1)) {
                when (c) {
                    '#' -> bassAlter++
                    'b' -> bassAlter--
                    else -> return null
                }
            }
            body = body.substring(0, slash)
        }

        val q = Quality()
        if (!parseQuality(body, q)) return null
        return ParsedChord(rootStep, rootAlter, q.build(), bassStep, bassAlter)
    }

    private class Quality {
        var minor = false
        var majFlag = false
        var deltaSymbol = false
        var dim = false
        var halfDim = false
        var aug = false
        var sus: Int? = null
        var power = false
        var six = false
        var highest = 0           // 7, 9, 11 o 13
        var alt = false
        val alterations = mutableListOf<Pair<Int, Int>>()   // (grado, +1/-1)
        val adds = mutableListOf<Int>()                      // semitonos
        val omits = mutableSetOf<Int>()                      // grados 3 o 5

        fun build(): List<Int> {
            val set = sortedSetOf(0)
            var third: Int? = if (minor || dim || halfDim) 3 else 4
            var fifth: Int? = when { dim || halfDim -> 6; aug -> 8; else -> 7 }
            if (sus != null) third = sus
            if (power) { third = null; fifth = 7 }
            if (alt) { highest = maxOf(highest, 7) }
            third?.let { set.add(it) }
            fifth?.let { set.add(it) }
            if (six) set.add(9)

            val needSeventh = highest >= 7 || halfDim || (deltaSymbol && highest == 0)
            if (needSeventh) {
                set.add(
                    when {
                        halfDim -> 10
                        dim -> 9
                        majFlag -> 11
                        else -> 10
                    }
                )
            }
            if (highest >= 9) set.add(14)
            if (highest >= 11 && (highest == 11 || minor)) set.add(17)
            if (highest >= 13) set.add(21)
            if (alt) { set.remove(7); set.add(13); set.add(15); set.add(20) }

            for ((degree, dir) in alterations) {
                when (degree) {
                    5 -> { set.remove(7); set.add(if (dir < 0) 6 else 8) }
                    9 -> { set.remove(14); set.add(if (dir < 0) 13 else 15) }
                    11 -> { set.remove(17); set.add(if (dir < 0) 16 else 18) }
                    13, 6 -> { set.remove(21); set.add(if (dir < 0) 20 else 22) }
                }
            }
            set.addAll(adds)
            if (3 in omits) { set.remove(3); set.remove(4); set.remove(2); set.remove(5) }
            if (5 in omits) { set.remove(6); set.remove(7); set.remove(8) }
            return set.toList()
        }
    }

    private fun parseQuality(body: String, q: Quality): Boolean {
        var p = 0
        fun at(tok: String) = body.startsWith(tok, p)
        fun readNumber(): Int? {
            var e = p
            while (e < body.length && body[e].isDigit()) e++
            if (e == p) return null
            val v = body.substring(p, e).toIntOrNull()
            p = e
            return v
        }

        while (p < body.length) {
            val c = body[p]
            when {
                c == '(' || c == ')' || c == ',' -> p++

                at("maj") || at("Maj") || at("MAJ") -> { q.majFlag = true; p += 3 }
                (at("ma") && !at("madd")) || at("Ma") -> { q.majFlag = true; p += 2 }
                at("min") -> { q.minor = true; p += 3 }
                at("mi") && !at("mid") -> { q.minor = true; p += 2 }
                c == 'm' -> { q.minor = true; p++ }
                c == 'M' -> { q.majFlag = true; p++ }
                c == 'Δ' || c == '^' || c == '∆' -> { q.majFlag = true; q.deltaSymbol = true; p++ }

                at("dim") -> { q.dim = true; p += 3 }
                c == '°' || c == 'º' -> { q.dim = true; p++ }
                c == 'ø' || c == 'Ø' -> { q.halfDim = true; p++ }
                at("aug") -> { q.aug = true; p += 3 }
                at("alt") -> { q.alt = true; p += 3 }

                at("sus") -> {
                    p += 3
                    when (readNumber()) {
                        null, 4 -> q.sus = 5
                        2 -> q.sus = 2
                        9 -> { q.sus = 5; q.adds.add(14) }
                        else -> return false
                    }
                }

                at("add") -> {
                    p += 3
                    var dir = 0
                    if (p < body.length && (body[p] == 'b' || body[p] == '#' || body[p] == '-' || body[p] == '+')) {
                        dir = if (body[p] == 'b' || body[p] == '-') -1 else 1
                        p++
                    }
                    val n = readNumber() ?: return false
                    val semis = degreeToSemis(n) ?: return false
                    q.adds.add(semis + dir)
                }

                at("omit") || at("no") -> {
                    p += if (at("omit")) 4 else 2
                    val n = readNumber() ?: return false
                    if (n != 3 && n != 5) return false
                    q.omits.add(n)
                }

                // Alteraciones: b5 #5 b9 #9 #11 b13 (también -5, +5, +9, b6...)
                (c == 'b' || c == '#' || c == '+' || c == '-') &&
                    p + 1 < body.length && body[p + 1].isDigit() && isAlterable(body, p + 1) -> {
                    val dir = if (c == 'b' || c == '-') -1 else 1
                    p++
                    val n = readNumber() ?: return false
                    q.alterations.add(n to dir)
                }

                c == '+' -> { q.aug = true; p++ }
                c == '-' && p == 0 -> { q.minor = true; p++ }
                c == 'o' -> { q.dim = true; p++ }

                c.isDigit() -> {
                    val n = readNumber() ?: return false
                    when (n) {
                        5 -> q.power = true
                        6 -> {
                            q.six = true
                            if (at("/9")) { p += 2; q.adds.add(14) }
                        }
                        69 -> { q.six = true; q.adds.add(14) }
                        7, 9, 11, 13 -> q.highest = maxOf(q.highest, n)
                        2 -> q.adds.add(2)
                        4 -> q.sus = 5
                        else -> return false
                    }
                }

                else -> return false
            }
        }
        return true
    }

    private fun isAlterable(body: String, digitStart: Int): Boolean {
        var e = digitStart
        while (e < body.length && body[e].isDigit()) e++
        return body.substring(digitStart, e).toIntOrNull() in setOf(5, 6, 9, 11, 13)
    }

    private fun degreeToSemis(n: Int): Int? = when (n) {
        2, 9 -> if (n == 2) 2 else 14
        4 -> 5
        11 -> 17
        6 -> 9
        13 -> 21
        else -> null
    }
}

/** Disposición (voicing) de un acorde en notas MIDI concretas. */
object ChordVoicer {

    /** Orden de prioridad para la versión reducida: guía (3ª, 7ª), tensiones, luego 5ª y raíz. */
    private fun priority(interval: Int): Int = when (interval) {
        3, 4, 2, 5 -> 0
        9, 10, 11 -> 1
        13, 15, 16, 18, 20, 22 -> 2
        14, 17, 21 -> 3
        6, 8 -> 2
        0 -> 4
        7 -> 5
        else -> 6
    }

    fun voice(chord: ParsedChord, voicing: Voicing, previousCenter: Double?): List<Int> {
        if (chord.noChord || chord.intervals.isEmpty()) return emptyList()
        var intervals = chord.intervals
        if (voicing == Voicing.REDUCED && intervals.size > 4) {
            intervals = intervals.sortedBy { priority(it) }.take(4)
        }
        val pcs = intervals.map { Math.floorMod(chord.rootPc + it, 12) }.distinct()
        val target = previousCenter ?: 62.0
        var best: List<Int> = emptyList()
        var bestScore = Double.MAX_VALUE
        for (low in 50..62) {
            val notes = pcs.map { pc -> low + Math.floorMod(pc - low, 12) }.sorted()
            val center = notes.average()
            val score = Math.abs(center - target)
            if (score < bestScore) { bestScore = score; best = notes }
        }
        return best
    }

    /** Disposición que se mueve lo mínimo respecto a la anterior (conducción de voces). */
    fun voiceNear(chord: ParsedChord, voicing: Voicing, previous: List<Int>?): List<Int> {
        if (previous.isNullOrEmpty()) return voice(chord, voicing, null)
        if (chord.noChord || chord.intervals.isEmpty()) return emptyList()
        var intervals = chord.intervals
        if (voicing == Voicing.REDUCED && intervals.size > 4) intervals = intervals.sortedBy { priority(it) }.take(4)
        val pcs = intervals.map { Math.floorMod(chord.rootPc + it, 12) }.distinct()
        var best: List<Int> = emptyList()
        var bestScore = Double.MAX_VALUE
        val prevCenter = previous.average()
        for (low in 48..64) {
            val notes = pcs.map { pc -> low + Math.floorMod(pc - low, 12) }.sorted()
            val move = notes.sumOf { n -> previous.minOf { Math.abs(it - n) }.toDouble() }
            val score = move + Math.abs(notes.average() - prevCenter) * 0.5 + Math.abs(notes.average() - 62) * 0.15
            if (score < bestScore) { bestScore = score; best = notes }
        }
        return best
    }

    /** Disposición abierta "drop 2": la segunda voz más aguda baja una octava. */
    fun drop2(notes: List<Int>): List<Int> {
        if (notes.size < 3) return notes
        val s = notes.sorted().toMutableList()
        val second = s.removeAt(s.size - 2)
        s.add(second - 12)
        return s.sorted()
    }

    /** Bajo en la octava 2 (C2–B2). */
    fun bass(chord: ParsedChord): Int = 36 + chord.bassPc

    fun fifthBelowOrAbove(bass: Int): Int = if (bass + 7 <= 50) bass + 7 else bass - 5
}
