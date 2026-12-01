package com.ideamusical.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ideamusical.audio.MidiPlayer
import com.ideamusical.audio.Sequencer
import com.ideamusical.model.ChordInstance
import com.ideamusical.model.ChordParser
import com.ideamusical.model.Clef
import com.ideamusical.model.Idea
import com.ideamusical.model.KeySig
import com.ideamusical.model.Lyrics
import com.ideamusical.model.NoteEvent
import com.ideamusical.model.NoteValue
import com.ideamusical.model.Pitch
import com.ideamusical.model.Step
import com.ideamusical.storage.IdeaRepository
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
)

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
        val e = NoteEvent(newId(), p, ui.value, ui.dots)
        val list = i.events.toMutableList().apply { add(at, e) }
        ui = ui.copy(pendingAlter = null)
        commit(i.copy(events = list), cursor = at + 1, selected = at, explicit = false)
        previewPitch(p)
    }

    fun insertRest() {
        val i = idea ?: return
        val at = ui.cursor.coerceIn(0, i.events.size)
        val list = i.events.toMutableList().apply { add(at, NoteEvent(newId(), null, ui.value, ui.dots)) }
        commit(i.copy(events = list), cursor = at + 1, selected = at, explicit = false)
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

    fun previewChord(text: String, voicing: com.ideamusical.model.Voicing) {
        val i = idea ?: return
        val parsed = ChordParser.parse(text) ?: return
        Sequencer.previewChord(parsed, voicing, i)?.let { preview.play(it) }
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
