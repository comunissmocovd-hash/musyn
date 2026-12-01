package com.musyn.model

/** Diagramas de acordes para guitarra, ukelele y piano. */
object Diagrams {

    /** Posición en el mástil: traste por cuerda (-1 = no se toca, 0 = al aire), de grave a aguda. */
    class Fingering(val frets: List<Int>, val baseFret: Int) {
        val maxFret: Int get() = frets.maxOrNull() ?: 0
    }

    val GUITAR_TUNING = listOf(40, 45, 50, 55, 59, 64)
    val UKULELE_TUNING = listOf(67, 60, 64, 69)

    private val cache = HashMap<String, Fingering?>()

    fun fingering(chordText: String, type: DiagramType): Fingering? {
        if (type != DiagramType.GUITAR && type != DiagramType.UKULELE) return null
        val key = "$type|$chordText"
        return cache.getOrPut(key) {
            val c = ChordParser.parse(chordText)
            if (c == null || c.noChord) null
            else search(c, if (type == DiagramType.GUITAR) GUITAR_TUNING else UKULELE_TUNING, type == DiagramType.UKULELE)
        }
    }

    private fun search(c: ParsedChord, tuning: List<Int>, reentrant: Boolean): Fingering? {
        val all = c.intervals.map { Math.floorMod(c.rootPc + it, 12) }.distinct()
        val fifthPc = Math.floorMod(c.rootPc + 7, 12)
        // notas imprescindibles: fundamental, 3ª (o sus), 7ª y alteraciones; la 5ª justa es opcional
        val essential = c.intervals.filter { it != 7 && !(it == 14 && c.intervals.size > 4) && !(it == 17 && c.intervals.size > 5) }
            .map { Math.floorMod(c.rootPc + it, 12) }.distinct().take(if (reentrant) 4 else 5)
        val bassPc = c.bassPc
        val strings = tuning.size
        var best: Fingering? = null
        var bestScore = Int.MIN_VALUE
        val options = IntArray(strings)
        for (base in 0..9) {
            val choices = listOf(-1, 0) + (maxOf(1, base)..base + 3)
            fun rec(s: Int) {
                if (s == strings) {
                    val frets = options.toList()
                    val sounding = frets.withIndex().filter { it.value >= 0 }
                    if (sounding.size < (if (reentrant) 4 else 4)) return
                    val pcs = sounding.map { Math.floorMod(tuning[it.index] + it.value, 12) }
                    if (pcs.any { it !in all }) return
                    if (!essential.all { it in pcs }) return
                    // el bajo (cuerda más grave que suena) debe ser la fundamental o el bajo indicado
                    if (!reentrant) {
                        val low = sounding.minByOrNull { tuning[it.index] + it.value }!!
                        if (Math.floorMod(tuning[low.index] + low.value, 12) != bassPc) return
                        // no cuerdas muertas entre las que suenan
                        val first = frets.indexOfFirst { it >= 0 }
                        if (frets.subList(first, strings).any { it < 0 }) return
                    }
                    val fretted = frets.filter { it > 0 }
                    val minF = fretted.minOrNull() ?: 0
                    val barre = fretted.count { it == minF } >= 2
                    val fingers = if (barre) fretted.count { it != minF } + 1 else fretted.size
                    if (fingers > 4) return
                    if (fretted.isNotEmpty() && fretted.max() - minF > 3) return
                    var score = sounding.size * 4 - (fretted.maxOrNull() ?: 0) * 2 - fingers
                    if (fifthPc in pcs) score += 1
                    if (frets.count { it == 0 } > 0 && minF <= 3) score += 2
                    if (score > bestScore) {
                        bestScore = score
                        best = Fingering(frets, if (minF > 3) minF else 1)
                    }
                    return
                }
                for (f in choices) {
                    if (reentrant && f < 0) continue
                    if (f >= 0 && Math.floorMod(tuning[s] + f, 12) !in all) continue
                    options[s] = f
                    rec(s + 1)
                }
            }
            rec(0)
            if (best != null && base >= 3) break
        }
        return best
    }

    /** Teclas (clases de altura) que se pulsan en el piano, y el bajo. */
    fun pianoKeys(chordText: String): Pair<Set<Int>, Int>? {
        val c = ChordParser.parse(chordText) ?: return null
        if (c.noChord) return null
        return c.intervals.map { Math.floorMod(c.rootPc + it, 12) }.toSet() to c.bassPc
    }
}
