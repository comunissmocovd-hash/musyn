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

enum class Dynamic(val label: String, val velocity: Int, val glyph: String) {
    PPP("ppp", 30, "\uE52A"), PP("pp", 42, "\uE52B"), P("p", 56, "\uE520"), MP("mp", 70, "\uE52C"),
    MF("mf", 84, "\uE52D"), F("f", 98, "\uE522"), FF("ff", 112, "\uE52F"), FFF("fff", 124, "\uE530"),
    SFZ("sfz", 115, "\uE539"), FP("fp", 98, "\uE534"),
}

enum class Hairpin(val label: String) { CRESC("Crescendo <"), DIM("Diminuendo >") }

enum class Articulation(val label: String, val above: String, val below: String) {
    STACCATO("Staccato", "\uE4A2", "\uE4A3"),
    ACCENT("Acento", "\uE4A0", "\uE4A1"),
    TENUTO("Tenuto", "\uE4A4", "\uE4A5"),
    MARCATO("Marcato", "\uE4AC", "\uE4AD"),
    FERMATA("Calderón", "\uE4C0", "\uE4C1"),
}

enum class Jump(val label: String) {
    DC("D.C."), DC_FINE("D.C. al Fine"), DC_CODA("D.C. al Coda"),
    DS("D.S."), DS_FINE("D.S. al Fine"), DS_CODA("D.S. al Coda"),
}

enum class TempoMark(val label: String) { RIT("rit."), ACCEL("accel."), A_TEMPO("a tempo") }

@Serializable
data class TimeSig(val num: Int, val den: Int, val grouping: String = "") {
    val length: Fraction get() = Fraction.of(num, den)
    val isCompound: Boolean get() = den >= 8 && num % 3 == 0 && num > 3
    override fun toString() = "$num/$den"
}

/** Marcas que van con un evento (al principio de él, salvo las que se indican). */
@Serializable
data class EventMarks(
    val section: String? = null,         // sección (Estrofa, Estribillo...)
    val rehearsal: String? = null,       // letra de ensayo (A, B, C...)
    val text: String? = null,            // nota de texto libre
    val repeatStart: Boolean = false,    // |: antes del evento
    val repeatEnd: Boolean = false,      // :| después del evento
    val volta: Int? = null,              // casilla 1ª, 2ª... empieza en el evento
    val segno: Boolean = false,
    val coda: Boolean = false,           // destino de la coda
    val toCoda: Boolean = false,         // "a la Coda" después del evento
    val fine: Boolean = false,           // Fine después del evento
    val jump: Jump? = null,              // D.C./D.S. después del evento
    val timeSig: TimeSig? = null,        // cambio de compás (empieza un compás nuevo)
    val tempo: Int? = null,              // cambio de tempo (negras por minuto)
    val tempoMark: TempoMark? = null,
) {
    fun isEmpty() = this == EventMarks()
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
    /** Notas que suenan a la vez que la principal (intervalos, acordes escritos). */
    val extra: List<Pitch> = emptyList(),
    val dynamic: Dynamic? = null,
    val hairpin: Hairpin? = null,
    val articulations: List<Articulation> = emptyList(),
    /** Ligadura de expresión hacia la nota siguiente. */
    val slurToNext: Boolean = false,
    val marks: EventMarks? = null,
) {
    val isRest: Boolean get() = pitch == null

    /** Todas las alturas del evento, de grave a agudo. */
    val pitches: List<Pitch> get() = (listOfNotNull(pitch) + extra).sortedBy { it.diatonicIndex * 100 + it.alter }

    val m: EventMarks get() = marks ?: EMPTY_MARKS

    fun withMarks(f: (EventMarks) -> EventMarks): NoteEvent {
        val n = f(m)
        return copy(marks = if (n.isEmpty()) null else n)
    }

    /** Duración escrita (sin grupo irregular): base * (2 - 1/2^puntillos). */
    fun rawDuration(): Fraction = rawDuration(value, dots)

    /** Duración real en redondas. */
    fun duration(): Fraction = tuplet?.let { rawDuration() * it.ratio } ?: rawDuration()

    companion object {
        val EMPTY_MARKS = EventMarks()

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
    VOICE(52, "Voz"), ORGAN(19, "Órgano"), CONTRABASS(32, "Contrabajo"), BASS_GUITAR(33, "Bajo eléctrico"),
}

enum class AccompPattern(val label: String) {
    SUSTAINED("Mantenido"), BEATS("Por pulso"), ARPEGGIO("Arpegio"), EIGHTHS("Corcheas (pop/rock)"),
    WALTZ("Vals"), POLKA("Polka"), BOSSA("Bossa nova"), SON("Son / salsa"), TANGO("Tango"),
    RUMBA("Rumba flamenca"), BULERIA("Bulería"), SOLEA("Soleá"),
}

enum class DrumStyle(val label: String) {
    NONE("Sin batería"), POP("Pop"), ROCK("Rock"), BALLAD("Balada"), SWING("Swing"), BOSSA("Bossa nova"),
    SON("Son (clave 3-2)"), TANGO("Tango"), RUMBA("Rumba flamenca"), BULERIA("Bulería (palmas)"),
    SOLEA("Soleá (palmas)"), WALTZ("Vals"), POLKA("Polka"),
}

enum class BassStyle(val label: String) { ROOT("Fundamental"), ALTERNATE("Fundamental y quinta"), WALKING("Walking bass") }

enum class VoicingStyle(val label: String) { CLOSE("Cerrada"), OPEN("Abierta (drop 2)") }

enum class Swing(val label: String, val ratio: Double) {
    NONE("Recto", 0.5), LIGHT("Swing suave", 0.6), MEDIUM("Swing", 2.0 / 3.0), HARD("Shuffle", 0.75),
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
    val drums: DrumStyle = DrumStyle.NONE,
    val drumVolume: Int = 70,
    val bassStyle: BassStyle = BassStyle.ROOT,
    val voicingStyle: VoicingStyle = VoicingStyle.CLOSE,
    val swing: Swing = Swing.NONE,
    val humanize: Boolean = true,
    val lowerInstrument: Instrument = Instrument.PIANO,
)

enum class DiagramType(val label: String) { NONE("Ninguno"), GUITAR("Guitarra"), UKULELE("Ukelele"), PIANO("Piano") }

/** Instrumento para el que se muestra la partitura transportada (escrita). */
enum class TransposingInstrument(val label: String, val steps: Int, val semis: Int) {
    CONCERT("En Do (sonido real)", 0, 0),
    BB("Si♭ (trompeta, clarinete, saxo soprano)", 1, 2),
    BB_TENOR("Si♭ saxo tenor (+8ª)", 8, 14),
    EB("Mi♭ (saxo alto)", 5, 9),
    EB_BARI("Mi♭ saxo barítono (+8ª)", 12, 21),
    F("Fa (trompa, corno inglés)", 4, 7),
    A("La (clarinete en La)", 2, 3),
    OCTAVE("Guitarra / tenor (+8ª)", 7, 12),
}

enum class VoiceRange(val label: String, val low: Int, val high: Int) {
    AUTO("Según el instrumento", 0, 127), NONE("No comprobar", 0, 127),
    SOPRANO("Soprano", 60, 81), MEZZO("Mezzosoprano", 57, 77), ALTO("Contralto", 53, 74),
    TENOR("Tenor", 48, 69), BARITONE("Barítono", 45, 65), BASS("Bajo", 40, 62),
}

@Serializable
data class ViewSettings(
    val diagrams: DiagramType = DiagramType.NONE,
    val colorChordTones: Boolean = false,
    val showAnalysis: Boolean = false,
    val transposing: TransposingInstrument = TransposingInstrument.CONCERT,
    val range: VoiceRange = VoiceRange.AUTO,
)

@Serializable
data class Idea(
    val schemaVersion: Int = 2,
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val clef: Clef = Clef.TREBLE,
    val keyFifths: Int = 0,
    val mode: Mode = Mode.MAJOR,
    val timeNum: Int = 4,
    val timeDen: Int = 4,
    val events: List<NoteEvent> = emptyList(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val lyricsRaw: String = "",
    /** Agrupación de pulsos para compases de amalgama, p. ej. "2+2+3". Vacío = automática. */
    val grouping: String = "",
    /** Anacrusa en unidades de 1/timeDen (0 = sin anacrusa). */
    val pickup: Int = 0,
    /** Doble pentagrama (piano): el inferior en clave de fa con sus propias notas. */
    val grandStaff: Boolean = false,
    val lower: List<NoteEvent> = emptyList(),
    /** Notas de texto de la idea. */
    val notes: String = "",
    val view: ViewSettings = ViewSettings(),
) {
    val measureLength: Fraction get() = Fraction.of(timeNum, timeDen)

    val timeSig: TimeSig get() = TimeSig(timeNum, timeDen, grouping)

    /** Compás compuesto (6/8, 9/8, 12/8...): el pulso es la negra con puntillo. */
    val isCompound: Boolean get() = timeDen >= 8 && timeNum % 3 == 0 && timeNum > 3

    val pickupLength: Fraction get() = if (pickup <= 0 || pickup >= timeNum) Fraction.ZERO else Fraction.of(pickup, timeDen)

    fun staff(i: Int): List<NoteEvent> = if (i == 0) events else lower

    fun withStaff(i: Int, list: List<NoteEvent>): Idea = if (i == 0) copy(events = list) else copy(lower = list)

    val staffCount: Int get() = if (grandStaff) 2 else 1

    /** Inicio (en redondas) de cada evento, más el total al final. */
    fun onsets(): List<Fraction> = onsetsOf(events)

    /** Duración total (el pentagrama más largo). */
    fun totalLength(): Fraction {
        val a = onsetsOf(events).last()
        val b = if (grandStaff) onsetsOf(lower).last() else Fraction.ZERO
        return Fraction.max(a, b)
    }

    companion object {
        fun onsetsOf(events: List<NoteEvent>): List<Fraction> {
            val out = ArrayList<Fraction>(events.size + 1)
            var t = Fraction.ZERO
            for (e in events) { out.add(t); t += e.duration() }
            out.add(t)
            return out
        }
    }
}

/** Modos: desplazamiento (en grados) desde la tónica mayor de la armadura e intervalos de la escala. */
@Serializable
enum class Mode(val label: String, val degreeFromMajor: Int, val intervals: List<Int>) {
    MAJOR("mayor", 0, listOf(0, 2, 4, 5, 7, 9, 11)),
    MINOR("menor", 5, listOf(0, 2, 3, 5, 7, 8, 10)),
    DORIAN("dórico", 1, listOf(0, 2, 3, 5, 7, 9, 10)),
    PHRYGIAN("frigio", 2, listOf(0, 1, 3, 5, 7, 8, 10)),
    LYDIAN("lidio", 3, listOf(0, 2, 4, 6, 7, 9, 11)),
    MIXOLYDIAN("mixolidio", 4, listOf(0, 2, 4, 5, 7, 9, 10)),
    LOCRIAN("locrio", 6, listOf(0, 1, 3, 5, 6, 8, 10)),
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

    /** Tónica de la armadura en el modo dado (p. ej. 0 quintas + menor = La). */
    fun tonic(fifths: Int, mode: Mode): Pair<Step, Int> {
        val (major, _) = tonic(fifths)
        val st = Step.fromDiatonic(major.diatonic + mode.degreeFromMajor)
        return st to alterFor(st, fifths)
    }

    fun tonicName(fifths: Int, solfege: Boolean, mode: Mode = Mode.MAJOR): String {
        val (st, alt) = tonic(fifths, mode)
        return st.display(solfege) + Names.accidental(alt)
    }

    /** Clase de altura (0-11) de la tónica. */
    fun tonicPc(fifths: Int, mode: Mode = Mode.MAJOR): Int {
        val (st, alt) = tonic(fifths, mode)
        return Math.floorMod(st.semis + alt, 12)
    }

    fun abcName(fifths: Int, mode: Mode = Mode.MAJOR): String {
        val (st, alt) = tonic(fifths, mode)
        val acc = when (alt) { 1 -> "#"; -1 -> "b"; else -> "" }
        val suffix = when (mode) {
            Mode.MAJOR -> ""; Mode.MINOR -> "m"; Mode.DORIAN -> "Dor"; Mode.PHRYGIAN -> "Phr"
            Mode.LYDIAN -> "Lyd"; Mode.MIXOLYDIAN -> "Mix"; Mode.LOCRIAN -> "Loc"
        }
        return st.letter + acc + suffix
    }

    fun name(fifths: Int, solfege: Boolean, mode: Mode = Mode.MAJOR): String {
        val count = when { fifths > 0 -> " ($fifths♯)"; fifths < 0 -> " (${-fifths}♭)"; else -> "" }
        return tonicName(fifths, solfege, mode) + " " + mode.label + count
    }

    /** Armadura (quintas) para una tónica dada en un modo; null si no existe con ≤7 alteraciones. */
    fun fifthsFor(step: Step, alter: Int, mode: Mode): Int? =
        (-7..7).firstOrNull { f -> tonic(f, mode) == (step to alter) }

    /** Grado (0-6) de una nota respecto a la tónica del modo. */
    fun degreeOf(step: Step, fifths: Int, mode: Mode): Int = Math.floorMod(step.diatonic - tonic(fifths, mode).first.diatonic, 7)

    /** Sufijo del acorde (tríada o cuatríada) a partir de sus intervalos. */
    fun qualitySuffix(third: Int, fifth: Int, seventh: Int?): String = when {
        seventh == null -> when {
            third == 4 && fifth == 7 -> ""
            third == 3 && fifth == 7 -> "m"
            third == 3 && fifth == 6 -> "dim"
            third == 4 && fifth == 8 -> "aug"
            else -> ""
        }
        third == 4 && fifth == 7 && seventh == 11 -> "maj7"
        third == 4 && fifth == 7 && seventh == 10 -> "7"
        third == 3 && fifth == 7 && seventh == 10 -> "m7"
        third == 3 && fifth == 7 && seventh == 11 -> "mMaj7"
        third == 3 && fifth == 6 && seventh == 10 -> "m7b5"
        third == 3 && fifth == 6 && seventh == 9 -> "dim7"
        third == 4 && fifth == 8 && seventh == 10 -> "aug7"
        third == 4 && fifth == 8 && seventh == 11 -> "maj7#5"
        else -> "7"
    }

    /** Intervalos (3ª, 5ª, 7ª) del acorde diatónico sobre un grado de la escala. */
    fun diatonicIntervals(mode: Mode, degree: Int): Triple<Int, Int, Int> {
        val iv = mode.intervals
        fun at(k: Int): Int { val d = degree + k; return iv[d % 7] + 12 * (d / 7) - iv[degree] }
        return Triple(at(2), at(4), at(6))
    }

    /** Nombre (cifrado) de la nota de la escala en un grado. */
    fun degreeRoot(fifths: Int, mode: Mode, degree: Int): Pair<Step, Int> {
        val (t, _) = tonic(fifths, mode)
        val st = Step.fromDiatonic(t.diatonic + degree)
        return st to alterFor(st, fifths)
    }

    fun rootText(step: Step, alter: Int): String = step.letter + when {
        alter > 0 -> "#".repeat(alter)
        alter < 0 -> "b".repeat(-alter)
        else -> ""
    }

    /** Acordes diatónicos sugeridos (cifrado americano) para la tonalidad y el modo. */
    fun diatonicChords(fifths: Int, mode: Mode = Mode.MAJOR): List<String> {
        val out = mutableListOf<String>()
        for (i in 0 until 7) {
            val (st, alt) = degreeRoot(fifths, mode, i)
            val (third, fifth, _) = diatonicIntervals(mode, i)
            out.add(rootText(st, alt) + qualitySuffix(third, fifth, null))
        }
        // dominante con séptima (en menor, la dominante armónica)
        val (vs, va) = degreeRoot(fifths, mode, 4)
        val dom = if (mode == Mode.MINOR || mode == Mode.DORIAN || mode == Mode.PHRYGIAN) {
            // la 3ª de la dominante es la sensible: el acorde siempre es mayor
            rootText(vs, va) + "7"
        } else rootText(vs, va) + "7"
        if (dom !in out) out.add(5, dom)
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
