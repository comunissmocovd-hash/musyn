package com.musyn.audio

import com.musyn.model.AccompPattern
import com.musyn.model.Bar
import com.musyn.model.DrumStyle
import com.musyn.model.Fraction
import com.musyn.model.Meter

/** Golpe de un patrón: posición y duración en fracción del compás completo. */
class Hit(val pos: Double, val len: Double, val role: Role, val velocity: Int)

enum class Role { CHORD, ROOT, FIFTH, OCTAVE }

/** Patrones de acompañamiento de estilo (definidos para un compás de 4/4 y escalados a cualquier compás). */
object Styles {

    private fun h(pos: Double, len: Double, role: Role, vel: Int) = Hit(pos, len, role, vel)
    private const val E = 1.0 / 8
    private const val S = 1.0 / 16

    /** Patrón por compás para los estilos que no dependen del ciclo flamenco. null = no es de plantilla. */
    fun template(p: AccompPattern, barIndex: Int): List<Hit>? = when (p) {
        AccompPattern.EIGHTHS -> (0 until 8).map { k -> h(k * E, E * 0.85, Role.CHORD, if (k % 4 == 0) 84 else if (k % 2 == 0) 72 else 60) } +
            listOf(h(0.0, 0.24, Role.ROOT, 92), h(0.25, 0.24, Role.ROOT, 80), h(0.5, 0.24, Role.ROOT, 88), h(0.75, 0.24, Role.OCTAVE, 78))
        AccompPattern.BOSSA -> listOf(
            h(0.0, 2 * S, Role.CHORD, 74), h(3 * S, 2 * S, Role.CHORD, 66), h(6 * S, 2 * S, Role.CHORD, 70),
            h(10 * S, 2 * S, Role.CHORD, 66), h(13 * S, 2 * S, Role.CHORD, 70),
            h(0.0, 3 * E, Role.ROOT, 90), h(3 * E, E, Role.FIFTH, 72), h(0.5, 3 * E, Role.FIFTH, 86), h(7 * E, E, Role.ROOT, 72),
        )
        AccompPattern.SON -> listOf(
            h(E, E * 0.8, Role.CHORD, 70), h(3 * E, E * 0.8, Role.CHORD, 76), h(4 * E, E * 0.8, Role.CHORD, 62),
            h(5 * E, E * 0.8, Role.CHORD, 72), h(7 * E, E * 0.8, Role.CHORD, 70),
            h(3 * E, 3 * E, Role.FIFTH, 88), h(6 * E, 2 * E, Role.ROOT, 92),
        )
        AccompPattern.TANGO -> listOf(
            h(0.0, E, Role.CHORD, 96), h(0.25, E, Role.CHORD, 70), h(0.5, E, Role.CHORD, 90), h(0.75, E, Role.CHORD, 70),
            h(0.0, E, Role.ROOT, 100), h(0.5, E, Role.FIFTH, 92), h(0.75, S, Role.OCTAVE, 70),
        )
        AccompPattern.RUMBA -> listOf(
            h(0.0, E, Role.CHORD, 96), h(0.25, E * 0.8, Role.CHORD, 70), h(3 * E, E * 0.8, Role.CHORD, 78),
            h(0.5, E, Role.CHORD, 94), h(0.75, E * 0.8, Role.CHORD, 70), h(7 * E, E * 0.8, Role.CHORD, 78),
            h(0.0, 3 * E, Role.ROOT, 92), h(0.5, 3 * E, Role.FIFTH, 86),
        )
        else -> null
    }

    /** Acentos del compás flamenco de 12 tiempos (índices 0-11). */
    private val SOLEA_ACCENTS = setOf(2, 5, 7, 9, 11)      // 3, 6, 8, 10, 12
    private val BULERIA_ACCENTS = setOf(11, 2, 5, 7, 9)    // empieza en el 12

    /** Posición (0-11) del primer pulso de un compás dentro del ciclo de 12. */
    fun cyclePulse(bar: Bar): Int {
        val units = bar.sig.num
        return Math.floorMod(bar.index * units, 12)
    }

    /** Golpes del patrón flamenco para un compás: (pulso dentro del compás, acento). */
    fun flamenco(p: AccompPattern, bar: Bar): List<Pair<Int, Boolean>> {
        val accents = if (p == AccompPattern.SOLEA) SOLEA_ACCENTS else BULERIA_ACCENTS
        val first = cyclePulse(bar)
        return (0 until bar.sig.num).map { k -> k to ((first + k) % 12 in accents) }
    }

    // ---------- batería (canal 10 General MIDI) ----------

    const val KICK = 36; const val SNARE = 38; const val RIM = 37; const val CLAP = 39
    const val HH = 42; const val HH_PEDAL = 44; const val HH_OPEN = 46; const val RIDE = 51; const val CRASH = 49
    const val CLAVES = 75; const val MARACAS = 70; const val CONGA_HI = 63; const val CONGA_LO = 64; const val SHAKER = 82

    class DrumHit(val t: Fraction, val key: Int, val velocity: Int)

    /** Golpes de batería en un compás. */
    fun drums(style: DrumStyle, bar: Bar, swingRatio: Double): List<DrumHit> {
        if (style == DrumStyle.NONE) return emptyList()
        val out = mutableListOf<DrumHit>()
        val base = bar.start - bar.offset
        val starts = Meter.beatStarts(bar.sig)
        val lens = Meter.beatLengths(bar.sig)
        val nBeats = starts.size
        val full = bar.sig.length
        fun at(pos: Fraction, key: Int, vel: Int) {
            val t = base + pos
            if (t >= bar.start && t < bar.end) out.add(DrumHit(t, key, vel))
        }
        fun atFrac(f: Double, key: Int, vel: Int) {
            val num = Math.round(f * 96).toLong()
            at(full * Fraction.of(num, 96), key, vel)
        }
        fun half(i: Int) = starts[i] + lens[i] * Fraction.of(1, 2)
        fun subs(i: Int, n: Int) = (0 until n).map { j -> starts[i] + lens[i] * Fraction.of(j.toLong(), n.toLong()) }
        when (style) {
            DrumStyle.POP, DrumStyle.ROCK -> {
                val rock = style == DrumStyle.ROCK
                for (i in 0 until nBeats) {
                    val n = Meter.naturalSubdivision(bar.sig.den, lens[i])
                    subs(i, n).forEachIndexed { j, p -> at(p, HH, if (j == 0) 74 else 56) }
                    if (i == 0 || (nBeats >= 4 && i == 2)) at(starts[i], KICK, 104)
                    if (rock && nBeats >= 4 && i == 1) at(half(i), KICK, 88)
                    if (i % 2 == 1) at(starts[i], SNARE, if (rock) 110 else 96)
                }
                if (rock && bar.index == 0) at(starts[0], CRASH, 96)
            }
            DrumStyle.BALLAD -> for (i in 0 until nBeats) {
                at(starts[i], HH, 52)
                if (i == 0) at(starts[i], KICK, 86)
                if (i % 2 == 1) at(starts[i], RIM, 72)
            }
            DrumStyle.SWING -> for (i in 0 until nBeats) {
                at(starts[i], RIDE, if (i % 2 == 1) 84 else 70)
                if (i % 2 == 1) {
                    at(starts[i] + lens[i] * Fraction.of(2, 3), RIDE, 60)
                    at(starts[i], HH_PEDAL, 70)
                }
                at(starts[i], KICK, 40)
            }
            DrumStyle.BOSSA -> {
                listOf(0.0, 3.0 / 16, 6.0 / 16, 10.0 / 16, 13.0 / 16).forEach { atFrac(it, RIM, 78) }
                for (k in 0 until 8) atFrac(k / 8.0, SHAKER, if (k % 2 == 0) 56 else 44)
                atFrac(0.0, KICK, 84); atFrac(3.0 / 8, KICK, 64); atFrac(0.5, KICK, 80); atFrac(7.0 / 8, KICK, 64)
            }
            DrumStyle.SON -> {
                val threeSide = bar.index % 2 == 0
                val clave = if (threeSide) listOf(0.0, 3.0 / 8, 0.75) else listOf(0.25, 0.5)
                clave.forEach { atFrac(it, CLAVES, 96) }
                for (k in 0 until 8) atFrac(k / 8.0, MARACAS, if (k % 2 == 0) 60 else 48)
                atFrac(0.75, CONGA_HI, 86); atFrac(7.0 / 8, CONGA_HI, 80); atFrac(0.5 + 1.0 / 16, CONGA_LO, 60)
            }
            DrumStyle.TANGO -> for (i in 0 until nBeats) {
                at(starts[i], if (i % 2 == 0) KICK else RIM, if (i == 0) 96 else 72)
            }
            DrumStyle.RUMBA -> {
                atFrac(0.0, KICK, 96); atFrac(3.0 / 8, KICK, 80); atFrac(0.5, KICK, 92)
                atFrac(0.25, SNARE, 84); atFrac(0.75, SNARE, 90)
                listOf(1.0 / 8, 3.0 / 8, 5.0 / 8, 7.0 / 8).forEach { atFrac(it, CLAP, 70) }
            }
            DrumStyle.BULERIA, DrumStyle.SOLEA -> {
                val pat = if (style == DrumStyle.SOLEA) AccompPattern.SOLEA else AccompPattern.BULERIA
                flamenco(pat, bar).forEach { (k, accent) ->
                    val p = Fraction.of(k, bar.sig.den)
                    at(p, CLAP, if (accent) 110 else 58)
                    if (accent) at(p, KICK, 70)
                }
            }
            DrumStyle.WALTZ -> for (i in 0 until nBeats) {
                if (i == 0) at(starts[i], KICK, 90) else at(starts[i], HH, 66)
            }
            DrumStyle.POLKA -> for (i in 0 until nBeats) {
                at(starts[i], KICK, 92)
                at(half(i), SNARE, 76)
            }
            DrumStyle.NONE -> {}
        }
        return out
    }
}
