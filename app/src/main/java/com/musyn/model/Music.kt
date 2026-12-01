package com.musyn.model

import kotlinx.serialization.Serializable

enum class Step(val diatonic: Int, val semis: Int, val letter: String, val solfege: String) {
    C(0, 0, "C", "Do"), D(1, 2, "D", "Re"), E(2, 4, "E", "Mi"), F(3, 5, "F", "Fa"),
    G(4, 7, "G", "Sol"), A(5, 9, "A", "La"), B(6, 11, "B", "Si");

    fun display(solfege: Boolean) = if (solfege) this.solfege else letter

    companion object {
        fun fromDiatonic(i: Int): Step = entries[Math.floorMod(i, 7)]
        fun fromLetter(c: Char): Step? = entries.firstOrNull { it.letter[0] == c.uppercaseChar() && c.isUpperCase() }
    }
}

/** Altura escrita: nombre + alteración + octava (C4 = Do central). */
@Serializable
data class Pitch(val step: Step, val alter: Int = 0, val octave: Int) {
    val midi: Int get() = (octave + 1) * 12 + step.semis + alter
    val diatonicIndex: Int get() = octave * 7 + step.diatonic

    fun withDiatonic(index: Int, newAlter: Int) =
        Pitch(Step.fromDiatonic(index), newAlter, Math.floorDiv(index, 7))

    companion object {
        fun fromDiatonic(index: Int, alter: Int) =
            Pitch(Step.fromDiatonic(index), alter, Math.floorDiv(index, 7))
    }
}

enum class NoteValue(val denom: Int, val label: String) {
    WHOLE(1, "Redonda"), HALF(2, "Blanca"), QUARTER(4, "Negra"),
    EIGHTH(8, "Corchea"), SIXTEENTH(16, "Semicorchea"), THIRTYSECOND(32, "Fusa");

    val flags: Int get() = when (this) { EIGHTH -> 1; SIXTEENTH -> 2; THIRTYSECOND -> 3; else -> 0 }
}

enum class Voicing(val label: String) { REDUCED("Reducido"), FULL("Completo") }

@Serializable
data class ChordInstance(val text: String, val voicing: Voicing = Voicing.REDUCED)

/** Pertenencia a un grupo irregular: "actual" notas en el tiempo de "normal". */
@Serializable
data class TupletRef(val id: Long, val actual: Int, val normal: Int) {
    val ratio: Fraction get() = Fraction.of(normal, actual)

    /** Número que se muestra: "3" si la proporción es la habitual, si no "5:3". */
    fun label(): String {
        val usual = when (actual) {
            2 -> 3; 3 -> 2; 4 -> 3; 5, 6, 7 -> 4; 9 -> 8; else -> -1
        }
        return if (normal == usual || (actual == 6 && normal == 4) || (actual == 4 && normal == 6)) "$actual" else "$actual:$normal"
    }
}

@Serializable
data class NoteEvent(
    val id: Long,
    val pitch: Pitch? = null,          // null = silencio
    val value: NoteValue = NoteValue.QUARTER,
    val dots: Int = 0,
    val chord: ChordInstance? = null,
    val lyric: String? = null,
    val tieToNext: Boolean = false,
    val tuplet: TupletRef? = null,
) {
    val isRest: Boolean get() = pitch == null

    /** Duración escrita (sin grupo irregular): base * (2 - 1/2^puntillos). */
    fun rawDuration(): Fraction = rawDuration(value, dots)

    /** Duración real en redondas. */
    fun duration(): Fraction = tuplet?.let { rawDuration() * it.ratio } ?: rawDuration()

    companion object {
        fun rawDuration(value: NoteValue, dots: Int): Fraction {
            val p = 1L shl dots
            return Fraction.of((2 * p - 1), value.denom.toLong() * p)
        }
    }
}

enum class Clef(val label: String, val bottomLineDiatonic: Int) {
    TREBLE("Clave de sol", 4 * 7 + 2),   // E4 en la 1ª línea
    BASS("Clave de fa", 2 * 7 + 4),      // G2 en la 1ª línea
}

enum class Instrument(val program: Int, val label: String) {
    PIANO(0, "Piano"), FLUTE(73, "Flauta"), PAD(89, "Pad"), VIOLIN(40, "Violín"),
    GUITAR(24, "Guitarra"), CELLO(42, "Chelo"), TRUMPET(56, "Trompeta"),
    VOICE(52, "Voz"), ORGAN(19, "Órgano"),
}

enum class AccompPattern(val label: String) {
    SUSTAINED("Mantenido"), BEATS("Por pulso"), ARPEGGIO("Arpegio"), WALTZ("Vals"), POLKA("Polka"),
}

@Serializable
data class PlaybackSettings(
    val tempo: Int = 100,                         // negras por minuto
    val melodyInstrument: Instrument = Instrument.PIANO,
    val chordInstrument: Instrument = Instrument.PIANO,
    val bassInstrument: Instrument = Instrument.CELLO,
    val bassEnabled: Boolean = true,
    val pattern: AccompPattern = AccompPattern.SUSTAINED,
    val melodyVolume: Int = 100,
    val chordVolume: Int = 75,
    val bassVolume: Int = 80,
)

@Serializable
data class Idea(
    val schemaVersion: Int = 1,
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val clef: Clef = Clef.TREBLE,
    val keyFifths: Int = 0,
    val timeNum: Int = 4,
    val timeDen: Int = 4,
    val events: List<NoteEvent> = emptyList(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val lyricsRaw: String = "",
    /** Agrupación de pulsos para compases de amalgama, p. ej. "2+2+3". Vacío = automática. */
    val grouping: String = "",
) {
    val measureLength: Fraction get() = Fraction.of(timeNum, timeDen)

    /** Compás compuesto (6/8, 9/8, 12/8...): el pulso es la negra con puntillo. */
    val isCompound: Boolean get() = timeDen >= 8 && timeNum % 3 == 0 && timeNum > 3

    /** Inicio (en redondas) de cada evento, más el total al final. */
    fun onsets(): List<Fraction> {
        val out = ArrayList<Fraction>(events.size + 1)
        var t = Fraction.ZERO
        for (e in events) { out.add(t); t += e.duration() }
        out.add(t)
        return out
    }
}

object KeySig {
    private val sharpOrder = listOf(Step.F, Step.C, Step.G, Step.D, Step.A, Step.E, Step.B)
    private val flatOrder = sharpOrder.reversed()
    private val majorTonics = listOf("Cb", "Gb", "Db", "Ab", "Eb", "Bb", "F", "C", "G", "D", "A", "E", "B", "F#", "C#")

    fun alterFor(step: Step, fifths: Int): Int = when {
        fifths > 0 && sharpOrder.indexOf(step) < fifths -> 1
        fifths < 0 && flatOrder.indexOf(step) < -fifths -> -1
        else -> 0
    }

    /** Tónica (paso + alteración) de la tonalidad mayor con esa armadura. */
    fun tonic(fifths: Int): Pair<Step, Int> {
        val s = majorTonics[fifths + 7]
        val alter = when { s.endsWith("#") -> 1; s.length > 1 -> -1; else -> 0 }
        return Step.fromLetter(s[0])!! to alter
    }

    fun tonicName(fifths: Int, solfege: Boolean): String {
        val (st, alt) = tonic(fifths)
        val acc = when (alt) { 1 -> "♯"; -1 -> "♭"; else -> "" }
        return st.display(solfege) + acc
    }

    /** Clase de altura (0-11) de la tónica. */
    fun tonicPc(fifths: Int): Int {
        val (st, alt) = tonic(fifths)
        return Math.floorMod(st.semis + alt, 12)
    }

    fun abcName(fifths: Int): String = majorTonics[fifths + 7]

    fun name(fifths: Int, solfege: Boolean): String {
        val (st, alt) = tonic(fifths)
        val acc = when (alt) { 1 -> "♯"; -1 -> "♭"; else -> "" }
        val count = when { fifths > 0 -> " ($fifths♯)"; fifths < 0 -> " (${-fifths}♭)"; else -> "" }
        return st.display(solfege) + acc + " mayor" + count
    }

    /** Acordes diatónicos sugeridos (cifrado americano). */
    fun diatonicChords(fifths: Int): List<String> {
        val (tonicStep, _) = tonic(fifths)
        val qualities = listOf("", "m", "m", "", "", "m", "dim")
        val out = mutableListOf<String>()
        for (i in 0 until 7) {
            val st = Step.fromDiatonic(tonicStep.diatonic + i)
            val acc = when (alterFor(st, fifths)) { 1 -> "#"; -1 -> "b"; else -> "" }
            out.add(st.letter + acc + qualities[i])
            if (i == 4) out.add(st.letter + acc + "7")
        }
        return out
    }
}

object Names {
    fun accidental(alter: Int) = when (alter) { 1 -> "♯"; 2 -> "𝄪"; -1 -> "♭"; -2 -> "𝄫"; else -> "" }

    fun pitch(p: Pitch, solfege: Boolean) = p.step.display(solfege) + accidental(p.alter) + p.octave

    private val sharpNames = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val flatNames = listOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")

    fun pitchClass(pc: Int, preferFlats: Boolean, solfege: Boolean): String {
        val raw = (if (preferFlats) flatNames else sharpNames)[Math.floorMod(pc, 12)]
        val st = Step.fromLetter(raw[0])!!
        val acc = when { raw.endsWith("#") -> "♯"; raw.length > 1 -> "♭"; else -> "" }
        return st.display(solfege) + acc
    }
}
