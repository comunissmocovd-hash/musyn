package com.musyn.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.musyn.audio.AudioEngine
import com.musyn.audio.Sequencer
import com.musyn.model.Articulation
import com.musyn.model.ChordInstance
import com.musyn.model.ChordParser
import com.musyn.model.Clef
import com.musyn.model.Durations
import com.musyn.model.Dynamic
import com.musyn.model.EventMarks
import com.musyn.model.Fraction
import com.musyn.model.Hairpin
import com.musyn.model.Harmony
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.Lyrics
import com.musyn.model.Mode
import com.musyn.model.Motif
import com.musyn.model.NoteEvent
import com.musyn.model.NoteValue
import com.musyn.model.Pitch
import com.musyn.model.Step
import com.musyn.model.Transposer
import com.musyn.model.TupletRef
import com.musyn.model.Voicing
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
    /** Pentagrama activo (0 = superior, 1 = inferior en el sistema de piano). */
    val staff: Int = 0,
    val cursor: Int = 0,
    /** Nota seleccionada (en el pentagrama activo). */
    val selected: Int? = null,
    /** true si se seleccionó tocándola (la duración elegida se le aplica). */
    val explicitSelection: Boolean = false,
    /** Inicio de un rango seleccionado (de rangeAnchor a selected). */
    val rangeAnchor: Int? = null,
    val value: NoteValue = NoteValue.QUARTER,
    val dots: Int = 0,
    val pendingAlter: Int? = null,
    val playing: Int? = null,
    val isPlaying: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val message: String? = null,
    val tuplet: TupletMode? = null,
) {
    val range: IntRange? get() {
        val a = rangeAnchor ?: return null
        val b = selected ?: return null
        return minOf(a, b)..maxOf(a, b)
    }
}

/** Grupo irregular en curso: las siguientes notas entran en él hasta completarlo. */
data class TupletMode(val id: Long, val actual: Int, val normal: Int, val total: Fraction, val filled: Fraction = Fraction.ZERO) {
    val label: String get() = TupletRef(id, actual, normal).label()
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = IdeaRepository(app)
    private val player = AudioEngine(app, "play")
    private val preview = AudioEngine(app, "preview")
    private val saveMutex = Mutex()
    private val undoStack = ArrayDeque<Idea>()
    private val redoStack = ArrayDeque<Idea>()
    private var loadedId: String? = null
    private var playJob: Job? = null
    private var idCounter = System.nanoTime()

    var ui by mutableStateOf(EditorUi())
        private set

    private val idea: Idea? get() = ui.idea

    private fun events(): List<NoteEvent> = idea?.staff(ui.staff) ?: emptyList()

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
        keepRange: Boolean = false,
    ) {
        val old = idea ?: return
        undoStack.addLast(old)
        if (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        val stamped = newIdea.copy(updatedAt = System.currentTimeMillis())
        val n = stamped.staff(ui.staff).size
        ui = ui.copy(
            idea = stamped,
            cursor = cursor.coerceIn(0, n),
            selected = selected?.takeIf { it in 0 until n },
            explicitSelection = explicit,
            rangeAnchor = if (keepRange) ui.rangeAnchor?.takeIf { it in 0 until n } else null,
            canUndo = true,
            canRedo = false,
        )
        save(stamped)
    }

    private fun commitEvents(list: List<NoteEvent>, cursor: Int = ui.cursor, selected: Int? = ui.selected, explicit: Boolean = ui.explicitSelection) {
        val i = idea ?: return
        commit(i.withStaff(ui.staff, list), cursor, selected, explicit)
    }

    private fun save(i: Idea) {
        viewModelScope.launch(Dispatchers.IO) { saveMutex.withLock { repo.save(i) } }
    }

    fun undo() {
        val cur = idea ?: return
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(cur)
        ui = ui.copy(idea = prev, selected = null, rangeAnchor = null, cursor = ui.cursor.coerceAtMost(prev.staff(ui.staff).size),
            canUndo = undoStack.isNotEmpty(), canRedo = true)
        save(prev)
    }

    fun redo() {
        val cur = idea ?: return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(cur)
        ui = ui.copy(idea = next, selected = null, rangeAnchor = null, cursor = ui.cursor.coerceAtMost(next.staff(ui.staff).size),
            canUndo = true, canRedo = redoStack.isNotEmpty())
        save(next)
    }

    private fun newId(): Long = ++idCounter

    fun showMessage(text: String) { ui = ui.copy(message = text) }

    fun consumeMessage() { ui = ui.copy(message = null) }

    // ---------- vista transportada ----------

    private fun written(p: Pitch): Pitch {
        val i = idea ?: return p
        val inst = i.view.transposing
        val (steps, semis, _) = Transposer.writtenInterval(i, inst)
        return if (steps == 0 && semis == 0) p else Transposer.transposePitch(p, steps, semis)
    }

    private fun concert(p: Pitch): Pitch {
        val i = idea ?: return p
        return Transposer.toConcert(i, i.view.transposing, p)
    }

    private fun writtenFifths(): Int {
        val i = idea ?: return 0
        return Transposer.writtenInterval(i, i.view.transposing).third
    }

    // ---------- pentagramas ----------

    fun setStaff(s: Int) {
        val i = idea ?: return
        val st = if (i.grandStaff) s.coerceIn(0, 1) else 0
        ui = ui.copy(staff = st, selected = null, rangeAnchor = null, explicitSelection = false, cursor = i.staff(st).size)
    }

    // ---------- entrada de notas ----------

    private fun referencePitch(before: Int): Pitch {
        val i = idea ?: return Pitch(Step.B, 0, 4)
        val ev = events()
        for (k in (before - 1) downTo 0) ev.getOrNull(k)?.pitch?.let { return written(it) }
        val clef = if (ui.staff == 1) Clef.BASS else i.clef
        return if (clef == Clef.TREBLE) Pitch(Step.B, 0, 4) else Pitch(Step.D, 0, 3)
    }

    /** Botón de nota: elige la octava más cercana a la nota anterior (en notación escrita). */
    fun insertStep(step: Step) {
        val ref = referencePitch(ui.cursor).diatonicIndex
        var best = 0
        var bestDist = Int.MAX_VALUE
        for (oct in 0..8) {
            val d = oct * 7 + step.diatonic
            val dist = Math.abs(d - ref)
            if (dist < bestDist) { bestDist = dist; best = d }
        }
        val alter = ui.pendingAlter ?: KeySig.alterFor(step, writtenFifths())
        insertPitch(concert(Pitch.fromDiatonic(best, alter)))
    }

    /** Toque en el pentagrama: posición diatónica escrita. */
    fun insertAt(staff: Int, index: Int, diatonic: Int) {
        val i = idea ?: return
        if (staff != ui.staff) {
            ui = ui.copy(staff = staff, selected = null, rangeAnchor = null)
        }
        val step = Step.fromDiatonic(diatonic)
        val alter = ui.pendingAlter ?: KeySig.alterFor(step, writtenFifths())
        ui = ui.copy(cursor = index.coerceIn(0, i.staff(staff).size))
        insertPitch(concert(Pitch.fromDiatonic(diatonic, alter)))
    }

    /** Toque en la columna de la nota seleccionada: añade o quita esa nota del acorde escrito. */
    fun toggleChordNote(staff: Int, index: Int, diatonic: Int) {
        val i = idea ?: return
        val ev = i.staff(staff)
        val e = ev.getOrNull(index) ?: return
        val main = e.pitch ?: return
        val step = Step.fromDiatonic(diatonic)
        val p = concert(Pitch.fromDiatonic(diatonic, ui.pendingAlter ?: KeySig.alterFor(step, writtenFifths())))
        val existing = e.extra.firstOrNull { it.diatonicIndex == p.diatonicIndex }
        val updated = when {
            existing != null -> e.copy(extra = e.extra - existing)
            main.diatonicIndex == p.diatonicIndex -> return
            else -> e.copy(extra = e.extra + p)
        }
        val list = ev.toMutableList().apply { this[index] = updated }
        ui = ui.copy(staff = staff, pendingAlter = null)
        commit(i.withStaff(staff, list), cursor = index + 1, selected = index, explicit = true)
        if (existing == null) previewPitches(updated.pitches)
    }

    fun clearExtras() {
        modifySelected { it.copy(extra = emptyList()) }
    }

    private fun insertPitch(p: Pitch) {
        val ev = events()
        val at = ui.cursor.coerceIn(0, ev.size)
        val e = withTuplet(NoteEvent(newId(), p, ui.value, ui.dots))
        val list = ev.toMutableList().apply { add(at, e) }
        ui = ui.copy(pendingAlter = null)
        commitEvents(list, cursor = at + 1, selected = at, explicit = false)
        previewPitches(listOf(p))
    }

    fun insertRest() {
        val ev = events()
        val at = ui.cursor.coerceIn(0, ev.size)
        val e = withTuplet(NoteEvent(newId(), null, ui.value, ui.dots))
        val list = ev.toMutableList().apply { add(at, e) }
        commitEvents(list, cursor = at + 1, selected = at, explicit = false)
    }

    private fun withTuplet(e: NoteEvent): NoteEvent {
        val t = ui.tuplet ?: return e
        val filled = t.filled + e.rawDuration()
        ui = ui.copy(tuplet = if (filled >= t.total) null else t.copy(filled = filled))
        return e.copy(tuplet = TupletRef(t.id, t.actual, t.normal))
    }

    fun startTuplet(actual: Int, normal: Int) {
        if (actual < 2 || normal < 1) return
        val unit = NoteEvent.rawDuration(ui.value, 0)
        ui = ui.copy(tuplet = TupletMode(newId(), actual, normal, unit * actual.toLong()), dots = 0)
    }

    fun cancelTuplet() { ui = ui.copy(tuplet = null) }

    // ---------- selección ----------

    fun select(staff: Int, index: Int) {
        val i = idea ?: return
        val ev = i.staff(staff)
        if (index !in ev.indices) return
        val e = ev[index]
        ui = ui.copy(staff = staff, selected = index, explicitSelection = true, cursor = index + 1, value = e.value, dots = e.dots,
            rangeAnchor = null)
        if (e.pitches.isNotEmpty()) previewPitches(e.pitches)
    }

    /** Mantener pulsada otra nota: selecciona el rango desde la nota seleccionada. */
    fun extendSelection(staff: Int, index: Int) {
        val sel = ui.selected
        if (sel == null || staff != ui.staff) { select(staff, index); return }
        ui = ui.copy(rangeAnchor = sel, selected = index, explicitSelection = true, cursor = index + 1)
    }

    fun clearRange() { ui = ui.copy(rangeAnchor = null) }

    fun moveSelection(delta: Int) {
        val n = events().size
        if (n == 0) return
        val base = ui.selected ?: (ui.cursor - if (delta < 0) 0 else 1)
        val target = base + delta
        if (target >= n) {
            ui = ui.copy(selected = null, explicitSelection = false, cursor = n, rangeAnchor = null)
            return
        }
        select(ui.staff, target.coerceIn(0, n - 1))
    }

    fun deleteSelectedOrPrevious() {
        val ev = events()
        val r = ui.range
        if (r != null) {
            val list = ev.filterIndexed { k, _ -> k !in r }
            commitEvents(list, cursor = r.first, selected = null, explicit = false)
            return
        }
        val idx = ui.selected ?: (ui.cursor - 1)
        if (idx !in ev.indices) return
        val list = ev.toMutableList().apply { removeAt(idx) }
        val newSel = if (idx - 1 >= 0) idx - 1 else null
        commitEvents(list, cursor = idx, selected = newSel, explicit = false)
    }

    // ---------- modificar ----------

    fun setValue(v: NoteValue) {
        ui = ui.copy(value = v)
        if (ui.explicitSelection) modifyTargets { it.copy(value = v) }
    }

    fun toggleDot() {
        val d = (ui.dots + 1) % 3
        ui = ui.copy(dots = d)
        if (ui.explicitSelection) modifyTargets { it.copy(dots = d) }
    }

    /** ♯ ♭ ♮ sobre la nota seleccionada (en notación escrita); si no hay, para la siguiente. */
    fun setAccidental(alter: Int) {
        val e = ui.selected?.let { events().getOrNull(it) }
        val p0 = e?.pitch
        if (p0 != null) {
            val w = written(p0)
            val p = concert(w.copy(alter = alter))
            modifySelected { it.copy(pitch = p) }
            previewPitches(listOf(p))
        } else {
            ui = ui.copy(pendingAlter = if (ui.pendingAlter == alter) null else alter)
        }
    }

    fun moveDiatonic(steps: Int) {
        val i = idea ?: return
        val targets = targetSet()
        if (targets.isEmpty()) return
        val wf = writtenFifths()
        fun shift(p: Pitch): Pitch {
            val w = written(p)
            val idx = w.diatonicIndex + steps
            return concert(Pitch.fromDiatonic(idx, KeySig.alterFor(Step.fromDiatonic(idx), wf)))
        }
        val ev = events().toMutableList()
        for (k in targets) {
            val e = ev[k]
            val p = e.pitch ?: continue
            val np = shift(p)
            if (np.midi !in 21..108) return
            ev[k] = e.copy(pitch = np, extra = e.extra.map { shift(it) })
        }
        commit(i.withStaff(ui.staff, ev), keepRange = true)
        ev.getOrNull(ui.selected ?: -1)?.let { previewPitches(it.pitches) }
    }

    fun moveOctave(dir: Int) {
        val i = idea ?: return
        val targets = targetSet()
        val ev = events().toMutableList()
        for (k in targets) {
            val e = ev[k]
            val p = e.pitch ?: continue
            val np = p.copy(octave = p.octave + dir)
            if (np.midi !in 21..108) return
            ev[k] = e.copy(pitch = np, extra = e.extra.map { it.copy(octave = it.octave + dir) })
        }
        commit(i.withStaff(ui.staff, ev), keepRange = true)
        ev.getOrNull(ui.selected ?: -1)?.let { previewPitches(it.pitches) }
    }

    /** Índices sobre los que actuar: el rango, o la nota seleccionada. */
    private fun targetSet(): List<Int> {
        val n = events().size
        ui.range?.let { r -> return r.filter { it in 0 until n } }
        return listOfNotNull(ui.selected?.takeIf { it in 0 until n })
    }

    private fun modifySelected(f: (NoteEvent) -> NoteEvent) {
        val sel = ui.selected ?: return
        val ev = events()
        if (sel !in ev.indices) return
        val list = ev.toMutableList()
        list[sel] = f(list[sel])
        commitEvents(list)
    }

    private fun modifyTargets(f: (NoteEvent) -> NoteEvent) {
        val i = idea ?: return
        val t = targetSet()
        if (t.isEmpty()) return
        val list = events().toMutableList()
        for (k in t) list[k] = f(list[k])
        commit(i.withStaff(ui.staff, list), keepRange = true)
    }

    fun toggleTie() {
        val idx = targetIndex() ?: return
        val ev = events()
        val e = ev[idx]
        if (e.isRest) return
        val list = ev.toMutableList()
        list[idx] = e.copy(tieToNext = !e.tieToNext)
        commitEvents(list)
    }

    fun toggleSlur() {
        val r = ui.range
        val ev = events().toMutableList()
        if (r != null && r.first < r.last) {
            val on = !ev[r.first].slurToNext
            for (k in r.first until r.last) ev[k] = ev[k].copy(slurToNext = on)
            ev[r.last] = ev[r.last].copy(slurToNext = false)
            commitEvents(ev)
            return
        }
        val idx = targetIndex() ?: return
        ev[idx] = ev[idx].copy(slurToNext = !ev[idx].slurToNext)
        commitEvents(ev)
    }

    fun setDynamic(d: Dynamic?) {
        val idx = targetIndex() ?: return
        val ev = events().toMutableList()
        ev[idx] = ev[idx].copy(dynamic = if (ev[idx].dynamic == d) null else d)
        commitEvents(ev)
    }

    fun setHairpin(h: Hairpin?) {
        val idx = targetIndex() ?: return
        val ev = events().toMutableList()
        ev[idx] = ev[idx].copy(hairpin = if (ev[idx].hairpin == h) null else h)
        commitEvents(ev)
    }

    fun toggleArticulation(a: Articulation) {
        modifyTargets { e -> e.copy(articulations = if (a in e.articulations) e.articulations - a else e.articulations + a) }
    }

    /** Marcas del pentagrama superior (estructura): se aplican al evento correspondiente en tiempo. */
    fun updateMarks(f: (EventMarks) -> EventMarks) {
        val i = idea ?: return
        val idx = targetIndex() ?: return
        val target = if (ui.staff == 0) idx else upperIndexAt(i, Idea.onsetsOf(i.lower)[idx]) ?: return
        val ev = i.events.toMutableList()
        ev[target] = ev[target].withMarks(f)
        commit(i.copy(events = ev), keepRange = true)
    }

    private fun upperIndexAt(i: Idea, t: Fraction): Int? {
        val on = i.onsets()
        return i.events.indices.lastOrNull { on[it] <= t }
    }

    fun marksOfTarget(): EventMarks {
        val i = idea ?: return EventMarks()
        val idx = targetIndex() ?: return EventMarks()
        val target = if (ui.staff == 0) idx else upperIndexAt(i, Idea.onsetsOf(i.lower)[idx]) ?: return EventMarks()
        return i.events[target].m
    }

    /** Siguiente letra de ensayo libre (A, B, C...). */
    fun nextRehearsal(): String {
        val used = idea?.events?.mapNotNull { it.marks?.rehearsal }?.toSet() ?: emptySet()
        return ('A'..'Z').map { it.toString() }.firstOrNull { it !in used } ?: "Z"
    }

    fun moveEvent(delta: Int) {
        val idx = ui.selected ?: return
        val to = idx + delta
        val ev = events()
        if (to !in ev.indices) return
        val list = ev.toMutableList()
        val tmp = list[idx]; list[idx] = list[to]; list[to] = tmp
        commitEvents(list, cursor = to + 1, selected = to, explicit = true)
    }

    fun fitToMeasures() {
        val i = idea ?: return
        commit(Durations.fitToMeasures(i) { newId() }, selected = null, explicit = false)
    }

    fun applyIdea(newIdea: Idea) { commit(newIdea) }

    fun setChord(index: Int, chord: ChordInstance?) {
        val ev = events()
        if (index !in ev.indices) return
        val list = ev.toMutableList()
        val clean = chord?.let { c -> if (c.text.isBlank()) null else c.copy(text = c.text.trim()) }
        list[index] = list[index].copy(chord = clean)
        commitEvents(list)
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
        if (n == i) return
        val staff = if (n.grandStaff) ui.staff else 0
        ui = ui.copy(staff = staff)
        commit(n)
    }

    /** Índice de la nota sobre la que actuar (seleccionada o la anterior al cursor). */
    fun targetIndex(): Int? {
        val idx = ui.selected ?: (ui.cursor - 1)
        return idx.takeIf { it in events().indices }
    }

    // ---------- herramientas ----------

    fun applyMotif(op: Motif.Op) {
        val i = idea ?: return
        val r = ui.range ?: (targetIndex()?.let { it..it }) ?: run { showMessage("Selecciona una nota o un fragmento"); return }
        val res = Motif.apply(i, ui.staff, r.first, r.last, op) { newId() }
        if (res == null) { showMessage("No se puede aplicar a este fragmento"); return }
        commit(res, keepRange = op != Motif.Op.REPEAT && op != Motif.Op.SEQUENCE_UP && op != Motif.Op.SEQUENCE_DOWN)
    }

    fun secondVoice(kind: Harmony.SecondVoice) {
        val i = idea ?: return
        val r = ui.range ?: 0..(events().size - 1)
        if (r.isEmpty()) return
        commit(Harmony.secondVoice(i, ui.staff, r.first, r.last, kind), keepRange = true)
    }

    fun changeMode(mode: Mode) {
        val i = idea ?: return
        commit(Harmony.changeMode(i, mode))
    }

    // ---------- sonido ----------

    private fun previewPitches(ps: List<Pitch>) {
        val i = idea ?: return
        if (ui.isPlaying || ps.isEmpty()) return
        val inst = if (ui.staff == 1) i.playback.lowerInstrument else i.playback.melodyInstrument
        preview.play(Sequencer.previewNotes(ps.map { it.midi }, inst, i.playback.melodyVolume))
    }

    fun previewChord(text: String, voicing: Voicing) {
        val i = idea ?: return
        val parsed = ChordParser.parse(text) ?: return
        Sequencer.previewChord(parsed, voicing, i)?.let { preview.play(it) }
    }

    fun playIdea(other: Idea) {
        stop()
        val plan = Sequencer.build(other, 0) ?: return
        player.play(plan)
    }

    fun play(fromCursor: Boolean) {
        val i = idea ?: return
        val start = if (fromCursor && ui.staff == 0) (ui.selected ?: ui.cursor).coerceIn(0, maxOf(0, i.events.size - 1)) else 0
        startPlan(Sequencer.build(i, start))
    }

    /** Reproduce desde el evento [from] hasta el inicio de la siguiente sección. */
    fun playSection(from: Int) {
        val i = idea ?: return
        val on = i.onsets()
        val next = (from + 1 until i.events.size).firstOrNull { i.events[it].marks?.section != null || i.events[it].marks?.rehearsal != null }
        startPlan(Sequencer.build(i, from, next?.let { on[it] } ?: on.last()))
    }

    private fun startPlan(plan: Sequencer.Plan?) {
        stop()
        if (plan == null) return
        val ok = player.play(plan) { ui = ui.copy(isPlaying = false, playing = null) }
        if (!ok) {
            ui = ui.copy(message = "No se pudo reproducir el sonido en este dispositivo")
            return
        }
        ui = ui.copy(isPlaying = true)
        playJob = viewModelScope.launch {
            delay(60)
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

    override fun onCleared() {
        player.stop()
        preview.stop()
        idea?.let { repo.save(it) }
    }
}
