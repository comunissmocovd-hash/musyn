package com.musyn.model

import java.util.UUID

/** Idea de ejemplo: muestra acordes, letra, tresillo, ligadura y semicorcheas. */
object DemoIdea {
    fun create(): Idea {
        var id = 1L
        fun n(step: Step, oct: Int, v: NoteValue, dots: Int = 0, alter: Int = 0, chord: String? = null,
              lyric: String? = null, tie: Boolean = false, tuplet: TupletRef? = null) =
            NoteEvent(id++, Pitch(step, alter, oct), v, dots, chord?.let { ChordInstance(it) }, lyric, tie, tuplet)
        fun r(v: NoteValue) = NoteEvent(id++, null, v)

        val q = NoteValue.QUARTER
        val e = NoteValue.EIGHTH
        val s = NoteValue.SIXTEENTH
        val h = NoteValue.HALF
        val t1 = TupletRef(1000, 3, 2)
        val events = listOf(
            // compás 1
            n(Step.D, 5, q, chord = "G", lyric = "Bus-"),
            n(Step.B, 4, e, lyric = "can-"),
            n(Step.C, 5, e, lyric = "do"),
            n(Step.D, 5, q, dots = 1, lyric = "la"),
            n(Step.G, 4, e, lyric = "luz"),
            // compás 2
            n(Step.E, 5, q, chord = "Em7", lyric = "del"),
            n(Step.D, 5, e, tuplet = t1, lyric = "a-"),
            n(Step.C, 5, e, tuplet = t1, lyric = "ma-"),
            n(Step.B, 4, e, tuplet = t1, lyric = "ne-"),
            n(Step.A, 4, h, lyric = "cer", tie = true),
            // compás 3
            n(Step.A, 4, q, chord = "Cmaj7"),
            n(Step.G, 4, s, lyric = "can-"),
            n(Step.A, 4, s, lyric = "ta"),
            n(Step.B, 4, s, lyric = "el"),
            n(Step.C, 5, s, lyric = "mar"),
            n(Step.D, 5, e, chord = "D7/F#", lyric = "y"),
            n(Step.F, 5, e, alter = 1, lyric = "yo"),
            r(q),
            // compás 4
            n(Step.G, 5, h, dots = 1, chord = "G", lyric = "voy"),
            r(q),
        )
        // marcas de ejemplo (no cambian la duración)
        val marked = events.toMutableList()
        marked[0] = marked[0].copy(dynamic = Dynamic.MP, marks = EventMarks(section = "Estrofa", rehearsal = "A"))
        marked[6] = marked[6].copy(slurToNext = true)
        marked[7] = marked[7].copy(slurToNext = true)
        marked[10] = marked[10].copy(hairpin = Hairpin.CRESC)
        marked[15] = marked[15].copy(articulations = listOf(Articulation.STACCATO))
        marked[16] = marked[16].copy(articulations = listOf(Articulation.ACCENT))
        marked[18] = marked[18].copy(dynamic = Dynamic.F, marks = EventMarks(text = "con fuerza"))
        val now = System.currentTimeMillis()
        return Idea(
            id = UUID.randomUUID().toString(),
            title = "Ejemplo: Buscando la luz",
            createdAt = now,
            updatedAt = now,
            keyFifths = 1,
            events = marked,
            playback = PlaybackSettings(tempo = 92, pattern = AccompPattern.ARPEGGIO),
            lyricsRaw = "Bus-can-do la luz del a-ma-ne-cer can-ta el mar y yo voy",
        )
    }

    /** Ejemplo de piano: anacrusa, doble pentagrama, acordes escritos, repetición con casillas. */
    fun createPiano(): Idea {
        var id = 5000L
        fun n(step: Step, oct: Int, v: NoteValue, dots: Int = 0, alter: Int = 0, chord: String? = null,
              extra: List<Pitch> = emptyList(), marks: EventMarks? = null, dyn: Dynamic? = null,
              arts: List<Articulation> = emptyList(), slur: Boolean = false, hp: Hairpin? = null) =
            NoteEvent(id++, Pitch(step, alter, oct), v, dots, chord?.let { ChordInstance(it) }, null, false, null,
                extra, dyn, hp, arts, slur, marks)
        fun r(v: NoteValue, dots: Int = 0) = NoteEvent(id++, null, v, dots)
        val q = NoteValue.QUARTER
        val h = NoteValue.HALF
        val w = NoteValue.WHOLE
        val upper = listOf(
            n(Step.G, 4, q, dyn = Dynamic.MP, marks = EventMarks(section = "Intro", tempo = 100)),
            n(Step.C, 5, q, chord = "C", marks = EventMarks(repeatStart = true, rehearsal = "A"), slur = true),
            n(Step.E, 5, q, slur = true),
            n(Step.D, 5, q, slur = true),
            n(Step.C, 5, q),
            n(Step.B, 4, h, chord = "G7", extra = listOf(Pitch(Step.D, 0, 5))),
            n(Step.G, 4, q, arts = listOf(Articulation.STACCATO)),
            n(Step.A, 4, q, chord = "Am", arts = listOf(Articulation.ACCENT), hp = Hairpin.CRESC),
            n(Step.C, 5, h, dots = 1, chord = "C", extra = listOf(Pitch(Step.E, 0, 5)), marks = EventMarks(volta = 1)),
            r(q).copy(marks = EventMarks(repeatEnd = true)),
            n(Step.C, 5, h, chord = "F", extra = listOf(Pitch(Step.A, 0, 4)), dyn = Dynamic.F, marks = EventMarks(volta = 2, tempoMark = TempoMark.RIT)),
            n(Step.E, 5, q, chord = "G7"),
            n(Step.G, 5, q, chord = "C", arts = listOf(Articulation.FERMATA)),
        )
        val lower = listOf(
            r(q),
            n(Step.C, 3, h, extra = listOf(Pitch(Step.G, 0, 3))), n(Step.G, 2, h),
            n(Step.G, 2, w, extra = listOf(Pitch(Step.F, 0, 3))),
            n(Step.C, 3, h, dots = 1, extra = listOf(Pitch(Step.G, 0, 3))), r(q),
            n(Step.F, 2, h, extra = listOf(Pitch(Step.C, 0, 3))), n(Step.G, 2, h),
        )
        val now = System.currentTimeMillis()
        return Idea(
            id = UUID.randomUUID().toString(),
            title = "Ejemplo: Piano con repetición",
            createdAt = now,
            updatedAt = now,
            keyFifths = 0,
            pickup = 1,
            grandStaff = true,
            events = upper,
            lower = lower,
            playback = PlaybackSettings(tempo = 100, pattern = AccompPattern.SUSTAINED, bassEnabled = false, chordVolume = 40),
            notes = "Ejemplo de anacrusa, doble pentagrama y casillas de repetición.",
            view = ViewSettings(diagrams = DiagramType.GUITAR, showAnalysis = true),
        )
    }
}
