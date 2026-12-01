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
        val now = System.currentTimeMillis()
        return Idea(
            id = UUID.randomUUID().toString(),
            title = "Ejemplo: Buscando la luz",
            createdAt = now,
            updatedAt = now,
            keyFifths = 1,
            events = events,
            playback = PlaybackSettings(tempo = 92, pattern = AccompPattern.ARPEGGIO),
            lyricsRaw = "Bus-can-do la luz del a-ma-ne-cer can-ta el mar y yo voy",
        )
    }
}
