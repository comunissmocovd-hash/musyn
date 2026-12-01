package com.ideamusical.model

object Lyrics {
    /**
     * Divide un texto en sílabas: los espacios separan palabras y los guiones sílabas.
     * "ca-mi-no al mar" -> ["ca-", "mi-", "no", "al", "mar"]. El guion final indica
     * que la palabra continúa en la nota siguiente.
     */
    fun syllables(text: String): List<String> {
        val out = mutableListOf<String>()
        for (word in text.split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val parts = word.split('-').filter { it.isNotEmpty() }
            parts.forEachIndexed { i, s -> out.add(if (i < parts.size - 1) "$s-" else s) }
        }
        return out
    }

    /** Asigna sílabas a las notas (no silencios) desde el índice indicado. */
    fun distribute(events: List<NoteEvent>, text: String, fromIndex: Int): List<NoteEvent> {
        val syl = syllables(text)
        var k = 0
        return events.mapIndexed { i, e ->
            if (i >= fromIndex && !e.isRest && k < syl.size) e.copy(lyric = syl[k++]) else e
        }
    }
}
