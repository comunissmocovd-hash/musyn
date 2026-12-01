package com.musyn.render

import com.musyn.model.NoteValue

/** Puntos de código SMuFL (fuente Bravura). */
object Smufl {
    const val G_CLEF = ""
    const val F_CLEF = ""
    const val HEAD_WHOLE = ""
    const val HEAD_HALF = ""
    const val HEAD_BLACK = ""
    const val FLAT = ""
    const val NATURAL = ""
    const val SHARP = ""
    const val DOUBLE_SHARP = ""
    const val DOUBLE_FLAT = ""
    const val DOT = ""
    const val BRACE = "\uE000"
    const val SEGNO = "\uE047"
    const val CODA = "\uE048"
    const val MET_QUARTER = "\uECA5"

    fun timeDigit(d: Int) = (0xE080 + d).toChar().toString()

    fun head(v: NoteValue) = when (v) {
        NoteValue.WHOLE -> HEAD_WHOLE
        NoteValue.HALF -> HEAD_HALF
        else -> HEAD_BLACK
    }

    fun rest(v: NoteValue) = when (v) {
        NoteValue.WHOLE -> ""
        NoteValue.HALF -> ""
        NoteValue.QUARTER -> ""
        NoteValue.EIGHTH -> ""
        NoteValue.SIXTEENTH -> ""
        NoteValue.THIRTYSECOND -> ""
    }

    /** Nota completa con plica hacia arriba (para los botones). */
    fun noteIcon(v: NoteValue) = when (v) {
        NoteValue.WHOLE -> ""
        NoteValue.HALF -> ""
        NoteValue.QUARTER -> ""
        NoteValue.EIGHTH -> ""
        NoteValue.SIXTEENTH -> ""
        NoteValue.THIRTYSECOND -> ""
    }

    fun flag(flags: Int, up: Boolean): String? = when (flags) {
        1 -> if (up) "" else ""
        2 -> if (up) "" else ""
        3 -> if (up) "" else ""
        else -> null
    }

    fun accidental(alter: Int) = when (alter) {
        1 -> SHARP
        -1 -> FLAT
        2 -> DOUBLE_SHARP
        -2 -> DOUBLE_FLAT
        else -> NATURAL
    }
}
