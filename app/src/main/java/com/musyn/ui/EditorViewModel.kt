package com.musyn.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.musyn.audio.MidiPlayer
import com.musyn.audio.Sequencer
import com.musyn.model.ChordInstance
import com.musyn.model.Durations
import com.musyn.model.Fraction
import com.musyn.model.TupletRef
import com.musyn.model.ChordParser
import com.musyn.model.Clef
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.Lyrics
import com.musyn.model.NoteEvent
import com.musyn.model.NoteValue
import com.musyn.model.Pitch
import com.musyn.model.Step
import com.musyn.storage.IdeaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class EditorUi(
    val idea: Idea? = null,
    val cursor: Int = 0,
    /** Nota seleccionada. */
    val selected: Int? = null,
    /** true si se seleccionó tocándola (la duración elegida se le aplica). */
    val explicitSelection: Boolean = false,
    val value: NoteValue = NoteValue.QUARTER,
    val dots: Int = 0,
    val pendingAlter: Int? = null,
    val playing: Int? = null,
    val isPlaying: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val message: String? = null,
    val tuplet: TupletMode? = null,
)

/** Grupo irregular en curso: las siguientes notas entran en él hasta completarlo. */
data class TupletMode(val id: Long, val actual: Int, val normal: Int, val total: Fraction, val filled: Fraction = Fraction.ZERO) {
    val label: String get() = TupletRef(id, actual, normal).label()
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = IdeaRepository(app)
    private val player = MidiPlayer(app, "play")
    private val preview = MidiPlayer(app, "preview")
    private val saveMutex = Mutex()
    private val undoStack = ArrayDeque<Idea>()
    private val redoStack = ArrayDeque<Idea>()
    private var loadedId: String? = null
    private var playJob: Job? = null
    private var idCounter = System.nanoTime()

    var ui by mutableStateOf(EditorUi())
        private set

    private val idea: Idea? get() = ui.idea

    fun load(id: String) {
        if (loadedId == id) return
        loadedId = id
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { repo.load(id) }
            ui = ui.copy(idea = loaded, cursor = loaded?.events?.size ?: 0)
        }
    }

    // ---------- núcleo de edición ----------

    private fun commit(
        newIdea: Idea,
        cursor: Int = ui.cursor,
        selected: Int? = ui.selected,
        explicit: Boolean = ui.explicitSelection,
    ) {
        val old = idea ?: return
        undoStack.addLast(old)
        if (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        val stamped = newIdea.copy(updatedAt = System.currentTimeMillis())
        ui = ui.copy(
            idea = stamped,
            cursor = cursor.coerceIn(0, stamped.events.size),
            selected = selected?.takeIf { it in stamped.events.indices },
            explicitSelection = explicit,
            canUndo = true,
            canRedo = false,
        )
        save(stamped)
    }

    private fun save(i: Idea) {
        viewModelScope.launch(Dispatchers.IO) { saveMutex.withLock { repo.save(i) } }
    }

    fun undo() {
        val cur = idea ?: return
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(cur)
        ui = ui.copy(idea = prev, selected = null, cursor = ui.cursor.coerceAtMost(prev.events.size),
            canUndo = undoStack.isNotEmpty(), canRedo = true)
        save(prev)
    }

    fun redo() {
        val cur = idea ?: return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(cur)
        ui = ui.copy(idea = next, selected = null, cursor = ui.cursor.coerceAtMost(next.events.size),
            canUndo = true, canRedo = redoStack.isNotEmpty())
        save(next)
    }

    private fun newId(): Long = ++idCounter

    // ---------- entrada de notas ----------

    private fun referencePitch(before: Int): Pitch {
        val i = idea ?: return Pitch(Step.B, 0, 4)
        for (k in (before - 1) downTo 0) i.events.getOrNull(k)?.pitch?.let { return it }
        return if (i.clef == Clef.TREBLE) Pitch(Step.B, 0, 4) else Pitch(Step.D, 0, 3)
    }

    /** Botón de nota: elige la octava más cercana a la nota anterior. */
    fun insertStep(step: Step) {
        val i = idea ?: return
        val ref = referencePitch(ui.cursor).diatonicIndex
        var best = 0
        var bestDist = Int.MAX_VALUE
        for (oct in 0..8) {
            val d = oct * 7 + step.diatonic
            val dist = Math.abs(d - ref)
            if (dist < bestDist) { bestDist = dist; best = d }
        }
        val alter = ui.pendingAlter ?: KeySig.alterFor(step, i.keyFifths)
        insertPitch(Pitch.fromDiatonic(best, alter))
    }

    /** Toque en el pentagrama: posición diatónica absoluta. */
    fun insertAt(index: Int, diatonic: Int) {
        val i = idea ?: return
        val step = Step.fromDiatonic(diatonic)
        val alter = ui.pendingAlter ?: KeySig.alterFor(step, i.keyFifths)
        ui = ui.copy(cursor = index.coerceIn(0, i.events.size))
        insertPitch(Pitch.fromDiatonic(diatonic, alter))
    }

    private fun insertPitch(p: Pitch) {
        val i = idea ?: return
        val at = ui.cursor.coerceIn(0, i.events.size)
        val e = withTuplet(NoteEvent(newId(), p, ui.value, ui.dots))
        val list = i.events.toMutableList().apply { add(at, e) }
        ui = ui.copy(pendingAlter = null)
        commit(i.copy(events = list), cursor = at + 1, selected = at, explicit = false)
        previewPitch(p)
    }

    fun insertRest() {
        val i = idea ?: return
        val at = ui.cursor.coerceIn(0, i.events.size)
        val e = withTuplet(NoteEvent(newId(), null, ui.value, ui.dots))
        val list = i.events.toMutableList().apply { add(at, e) }
        commit(i.copy(events = list), cursor = at + 1, selected = at, explicit = false)
    }

    /** Si hay un grupo irregular en curso, mete el evento en él y avanza el contador. */
    private fun withTuplet(e: NoteEvent): NoteEvent {
        val t = ui.tuplet ?: return e
        val filled = t.filled + e.rawDuration()
        ui = ui.copy(tuplet = if (filled >= t.total) null else t.copy(filled = filled))
        return e.copy(tuplet = TupletRef(t.id, t.actual, t.normal))
    }

    /** Empieza un grupo irregular: "actual" figuras de la duración elegida en el tiempo de "normal". */
    fun startTuplet(actual: Int, normal: Int) {
        if (actual < 2 || normal < 1) return
        val unit = com.musyn.model.NoteEvent.rawDuration(ui.value, 0)
        ui = ui.copy(tuplet = TupletMode(newId(), actual, normal, unit * actual.toLong()), dots = 0)
    }

    fun cancelTuplet() {
        ui = ui.copy(tuplet = null)
    }

    /** Ligadura con la nota siguiente (sobre la seleccionada o la anterior al cursor). */
    fun toggleTie() {
        val i = idea ?: return
        val idx = targetIndex() ?: return
        val e = i.events[idx]
        if (e.isRest) return
        val list = i.events.toMutableList()
        list[idx] = e.copy(tieToNext = !e.tieToNext)
        commit(i.copy(events = list))
    }

    /** Mueve la nota seleccionada una posición a la izquierda o a la derecha. */
    fun moveEvent(delta: Int) {
        val i = idea ?: return
        val idx = ui.selected ?: return
        val to = idx + delta
        if (to !in i.events.indices) return
        val list = i.events.toMutableList()
        val tmp = list[idx]; list[idx] = list[to]; list[to] = tmp
        commit(i.copy(events = list), cursor = to + 1, selected = to, explicit = true)
    }

    fun fitToMeasures() {
        val i = idea ?: return
        commit(Durations.fitToMeasures(i) { newId() }, selected = null, explicit = false)
    }

    fun applyIdea(newIdea: Idea) {
        commit(newIdea)
    }

    // ---------- selección y cursor ----------

    fun select(index: Int) {
        val i = idea ?: return
        if (index !in i.events.indices) return
        val e = i.events[index]
        ui = ui.copy(selected = index, explicitSelection = true, cursor = index + 1, value = e.value, dots = e.dots)
        e.pitch?.let { previewPitch(it) }
    }

    fun moveSelection(delta: Int) {
        val i = idea ?: return
        val n = i.events.size
        if (n == 0) return
        val base = ui.selected ?: (ui.cursor - if (delta < 0) 0 else 1)
        val target = base + delta
        if (target >= n) {
            ui = ui.copy(selected = null, explicitSelection = false, cursor = n)
            return
        }
        select(target.coerceIn(0, n - 1))
    }

    fun clearSelection() {
        ui = ui.copy(selected = null, explicitSelection = false)
    }

    fun deleteSelectedOrPrevious() {
        val i = idea ?: return
        val idx = ui.selected ?: (ui.cursor - 1)
        if (idx !in i.events.indices) return
        val list = i.events.toMutableList().apply { removeAt(idx) }
        val newSel = if (idx - 1 >= 0) idx - 1 else null
        commit(i.copy(events = list), cursor = idx, selected = newSel, explicit = false)
    }

    // ---------- modificar ----------

    fun setValue(v: NoteValue) {
        ui = ui.copy(value = v)
        if (ui.explicitSelection) modifySelected { it.copy(value = v) }
    }

    fun toggleDot() {
        val d = (ui.dots + 1) % 3
        ui = ui.copy(dots = d)
        if (ui.explicitSelection) modifySelected { it.copy(dots = d) }
    }

    /** ♯ ♭ ♮: sobre la nota seleccionada; si no hay, se aplica a la siguiente que se escriba. */
    fun setAccidental(alter: Int) {
        val sel = ui.selected
        val p0 = sel?.let { idea?.events?.getOrNull(it) }?.pitch
        if (p0 != null) {
            val p = p0.copy(alter = alter)
            modifySelected { it.copy(pitch = p) }
            previewPitch(p)
        } else {
            ui = ui.copy(pendingAlter = if (ui.pendingAlter == alter) null else alter)
        }
    }

    fun moveDiatonic(steps: Int) {
        val i = idea ?: return
        val e = ui.selected?.let { i.events.getOrNull(it) } ?: return
        val p = e.pitch ?: return
        val idx = p.diatonicIndex + steps
        val np = Pitch.fromDiatonic(idx, KeySig.alterFor(Step.fromDiatonic(idx), i.keyFifths))
        if (np.midi !in 21..108) return
        modifySelected { it.copy(pitch = np) }
        previewPitch(np)
    }

    fun moveOctave(dir: Int) {
        val e = ui.selected?.let { idea?.events?.getOrNull(it) } ?: return
        val p = e.pitch ?: return
        val np = p.copy(octave = p.octave + dir)
        if (np.midi !in 21..108) return
        modifySelected { it.copy(pitch = np) }
        previewPitch(np)
    }

    private fun modifySelected(f: (NoteEvent) -> NoteEvent) {
        val i = idea ?: return
        val sel = ui.selected ?: return
        if (sel !in i.events.indices) return
        val list = i.events.toMutableList()
        list[sel] = f(list[sel])
        commit(i.copy(events = list))
    }

    fun setChord(index: Int, chord: ChordInstance?) {
        val i = idea ?: return
        if (index !in i.events.indices) return
        val list = i.events.toMutableList()
        val clean = chord?.let { c -> if (c.text.isBlank()) null else c.copy(text = c.text.trim()) }
        list[index] = list[index].copy(chord = clean)
        commit(i.copy(events = list))
    }

    fun setLyric(index: Int, text: String) {
        val i = idea ?: return
        if (index !in i.events.indices) return
        val list = i.events.toMutableList()
        list[index] = list[index].copy(lyric = text.trim().ifEmpty { null })
        commit(i.copy(events = list))
    }

    fun distributeLyrics(text: String, fromIndex: Int) {
        val i = idea ?: return
        commit(i.copy(events = Lyrics.distribute(i.events, text, fromIndex), lyricsRaw = text))
    }

    fun updateIdea(f: (Idea) -> Idea) {
        val i = idea ?: return
        val n = f(i)
        if (n != i) commit(n)
    }

    /** Índice de la nota sobre la que actuar (seleccionada o la anterior al cursor). */
    fun targetIndex(): Int? {
        val i = idea ?: return null
        val idx = ui.selected ?: (ui.cursor - 1)
        return idx.takeIf { it in i.events.indices }
    }

    // ---------- sonido ----------

    private fun previewPitch(p: Pitch) {
        val i = idea ?: return
        if (ui.isPlaying) return
        preview.play(Sequencer.previewNote(p.midi, i.playback.melodyInstrument, i.playback.melodyVolume))
    }

    fun previewChord(text: String, voicing: com.musyn.model.Voicing) {
        val i = idea ?: return
        val parsed = ChordParser.parse(text) ?: return
        Sequencer.previewChord(parsed, voicing, i)?.let { preview.play(it) }
    }

    fun playIdea(other: Idea) {
        stop()
        val plan = Sequencer.build(other, 0) ?: return
        player.play(plan.midi)
    }

    fun play(fromCursor: Boolean) {
        val i = idea ?: return
        if (i.events.isEmpty()) return
        stop()
        val start = if (fromCursor) (ui.selected ?: ui.cursor).coerceIn(0, i.events.size - 1) else 0
        val plan = Sequencer.build(i, start) ?: return
        val ok = player.play(plan.midi) { ui = ui.copy(isPlaying = false, playing = null) }
        if (!ok) {
            ui = ui.copy(message = "No se pudo reproducir el sonido en este dispositivo")
            return
        }
        ui = ui.copy(isPlaying = true)
        playJob = viewModelScope.launch {
            while (player.isPlaying) {
                val idx = plan.indexAt(player.positionMs())
                if (idx != ui.playing) ui = ui.copy(playing = idx)
                delay(25)
            }
            ui = ui.copy(isPlaying = false, playing = null)
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        player.stop()
        ui = ui.copy(isPlaying = false, playing = null)
    }

    fun consumeMessage() {
        ui = ui.copy(message = null)
    }

    override fun onCleared() {
        player.stop()
        preview.stop()
        idea?.let { repo.save(it) }
    }
}
