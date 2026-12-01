package com.musyn.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.musyn.model.Durations
import com.musyn.model.Fraction
import com.musyn.model.Idea
import com.musyn.model.Names
import com.musyn.model.NoteValue
import com.musyn.model.Step
import com.musyn.render.Smufl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    ideaId: String,
    session: Int,
    solfege: Boolean,
    onToggleNaming: () -> Unit,
    onBack: () -> Unit,
    initialDialog: String? = null,
    autoplay: Boolean = false,
) {
    val vm: EditorViewModel = viewModel(key = "$ideaId#$session")
    LaunchedEffect(ideaId) { vm.load(ideaId) }
    DisposableEffect(Unit) { onDispose { vm.stop() } }

    val ui = vm.ui
    val idea = ui.idea
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }

    var menu by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var chordIndex by remember { mutableStateOf<Int?>(null) }
    var lyricIndex by remember { mutableStateOf<Int?>(null) }
    var showDistribute by remember { mutableStateOf(false) }
    var showTranspose by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showTupletCustom by remember { mutableStateOf(false) }
    var showMarks by remember { mutableStateOf(false) }
    var showTools by remember { mutableStateOf(false) }
    var showView by remember { mutableStateOf(false) }
    var showSections by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { com.musyn.storage.AppPrefs(context) }
    var hqSound by remember { mutableStateOf(prefs.highQualitySound) }

    // Apertura directa de un diálogo o reproducción (usado por las pruebas automáticas)
    var initialDone by remember { mutableStateOf(false) }
    LaunchedEffect(idea != null) {
        if (idea != null && !initialDone) {
            initialDone = true
            when (initialDialog) {
                "settings" -> showSettings = true
                "transpose" -> showTranspose = true
                "export" -> showExport = true
                "chord" -> { vm.select(0, 0); chordIndex = 0 }
                "tuplet" -> showTupletCustom = true
                "marks" -> { vm.select(0, 0); showMarks = true }
                "tools" -> showTools = true
                "view" -> showView = true
                "sections" -> showSections = true
                "selftest" -> runCatching { selfTest(vm) }
                    .onSuccess { android.util.Log.i("Musyn", "Autoprueba ok") }
                    .onFailure { android.util.Log.e("Musyn", "Autoprueba FALLÓ", it); throw it }
            }
            if (autoplay) vm.play(fromCursor = false)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                title = {
                    Text(
                        idea?.title ?: "",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                },
                actions = {
                    TextButton(onClick = vm::undo, enabled = ui.canUndo) { Text("↶", fontSize = 22.sp) }
                    TextButton(onClick = vm::redo, enabled = ui.canRedo) { Text("↷", fontSize = 22.sp) }
                    TextButton(onClick = { if (ui.isPlaying) vm.stop() else vm.play(fromCursor = false) }) {
                        Text(if (ui.isPlaying) "■" else "▶", fontSize = 22.sp)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Más") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("▶ Reproducir desde la nota seleccionada") }, onClick = { menu = false; vm.play(fromCursor = true) })
                            DropdownMenuItem(text = { Text("Ajustes de la idea (clave, compás, sonido…)") }, onClick = { menu = false; showSettings = true })
                            DropdownMenuItem(text = { Text("Herramientas (motivos, 2ª voz, modos)…") }, onClick = { menu = false; showTools = true })
                            DropdownMenuItem(text = { Text("Ver (diagramas, análisis, transporte)…") }, onClick = { menu = false; showView = true })
                            DropdownMenuItem(text = { Text("Secciones…") }, onClick = { menu = false; showSections = true })
                            DropdownMenuItem(
                                text = { Text(if (hqSound) "Sonido: alta calidad ✓" else "Sonido: sintetizador del sistema") },
                                onClick = { menu = false; hqSound = !hqSound; prefs.highQualitySound = hqSound },
                            )
                            DropdownMenuItem(text = { Text("Renombrar") }, onClick = { menu = false; showRename = true })
                            DropdownMenuItem(text = { Text("Transponer…") }, onClick = { menu = false; showTranspose = true })
                            DropdownMenuItem(text = { Text("Exportar / compartir…") }, onClick = { menu = false; showExport = true })
                            DropdownMenuItem(text = { Text("Pegar letra y repartir") }, onClick = { menu = false; showDistribute = true })
                            DropdownMenuItem(
                                text = { Text("Ajustar notas a los compases") },
                                enabled = idea != null && Durations.hasOverflow(idea),
                                onClick = { menu = false; vm.fitToMeasures() },
                            )
                            DropdownMenuItem(
                                text = { Text("Mover nota seleccionada ←") },
                                enabled = ui.selected != null,
                                onClick = { menu = false; vm.moveEvent(-1) },
                            )
                            DropdownMenuItem(
                                text = { Text("Mover nota seleccionada →") },
                                enabled = ui.selected != null,
                                onClick = { menu = false; vm.moveEvent(1) },
                            )
                            DropdownMenuItem(
                                text = { Text(if (solfege) "Usar nombres C-D-E" else "Usar nombres Do-Re-Mi") },
                                onClick = { menu = false; onToggleNaming() },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (idea != null) {
                Controls(
                    ui = ui,
                    idea = idea,
                    solfege = solfege,
                    vm = vm,
                    onChord = { vm.targetIndex()?.let { chordIndex = it } },
                    onLyric = {
                        if (ui.staff != 0) vm.showMessage("La letra va en el pentagrama superior")
                        else {
                            val t = vm.targetIndex()
                            lyricIndex = t?.let { start -> nextNote(idea, start, 0) }
                        }
                    },
                    onTupletCustom = { showTupletCustom = true },
                    onMarks = { if (vm.targetIndex() != null) showMarks = true else vm.showMessage("Selecciona una nota") },
                )
            }
        },
    ) { padding ->
        if (idea == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            val shown = remember(idea) { com.musyn.model.Transposer.toWritten(idea, idea.view.transposing) }
            StaffView(
                idea = shown,
                ui = ui,
                solfege = solfege,
                onSelect = vm::select,
                onExtend = vm::extendSelection,
                onInsert = vm::insertAt,
                onToggleChordNote = vm::toggleChordNote,
                modifier = Modifier.padding(padding),
            )
        }
    }

    if (idea == null) return

    if (showMarks) {
        val idx = vm.targetIndex()
        val ev = idx?.let { idea.staff(ui.staff).getOrNull(it) }
        if (ev == null) showMarks = false else MarksDialog(
            event = ev,
            marks = vm.marksOfTarget(),
            nextRehearsal = vm.nextRehearsal(),
            hasRange = ui.range != null,
            onDismiss = { showMarks = false },
            onDynamic = vm::setDynamic,
            onHairpin = vm::setHairpin,
            onArticulation = vm::toggleArticulation,
            onSlur = vm::toggleSlur,
            onMarks = vm::updateMarks,
        )
    }
    if (showTools) {
        ToolsDialog(
            idea = idea, solfege = solfege, hasRange = ui.range != null,
            onDismiss = { showTools = false },
            onMotif = { op -> showTools = false; vm.applyMotif(op) },
            onSecondVoice = { k -> showTools = false; vm.secondVoice(k) },
            onMode = { m -> showTools = false; vm.changeMode(m) },
            onClearExtras = { showTools = false; vm.clearExtras() },
        )
    }
    if (showView) {
        ViewDialog(idea, onDismiss = { showView = false }) { updated -> showView = false; vm.updateIdea { updated } }
    }
    if (showSections) {
        SectionsDialog(
            idea = idea,
            onDismiss = { showSections = false },
            onGo = { i -> showSections = false; vm.select(0, i) },
            onPlay = { i -> showSections = false; vm.playSection(i) },
        )
    }
    if (showSettings) {
        IdeaSettingsDialog(idea, solfege, onDismiss = { showSettings = false }) { updated ->
            showSettings = false
            vm.updateIdea { updated }
        }
    }
    if (showRename) {
        TextInputDialog("Renombrar idea", idea.title, onDismiss = { showRename = false }) { t ->
            showRename = false
            if (t.isNotBlank()) vm.updateIdea { it.copy(title = t) }
        }
    }
    chordIndex?.let { idx ->
        val staffEvents = idea.staff(ui.staff)
        val e = staffEvents.getOrNull(idx)
        if (e == null) { chordIndex = null; return@let }
        val nextChord = (idx + 1 until staffEvents.size).firstNotNullOfOrNull { staffEvents[it].chord?.text }
        ChordDialog(
            initial = e.chord,
            keyFifths = idea.keyFifths,
            solfege = solfege,
            mode = idea.mode,
            nextChord = nextChord,
            onPreview = vm::previewChord,
            onDismiss = { chordIndex = null },
            onConfirm = { c -> chordIndex = null; vm.setChord(idx, c) },
        )
    }
    lyricIndex?.let { idx ->
        val e = idea.events.getOrNull(idx)
        val p = e?.pitch
        if (e == null || p == null) { lyricIndex = null; return@let }
        val prev = nextNote(idea, idx - 1, -1)
        val next = nextNote(idea, idx + 1, 1)
        androidx.compose.runtime.key(idx) {
            LyricDialog(
                noteLabel = Names.pitch(p, solfege),
                initial = e.lyric ?: "",
                hasPrevious = prev != null,
                hasNext = next != null,
                onDismiss = { lyricIndex = null },
                onSave = { t -> vm.setLyric(idx, t); lyricIndex = null },
                onPrevious = { t -> vm.setLyric(idx, t); lyricIndex = prev },
                onNext = { t -> vm.setLyric(idx, t); lyricIndex = next },
            )
        }
    }
    if (showTranspose) {
        TransposeDialog(
            idea = idea,
            solfege = solfege,
            onPreview = vm::playIdea,
            onDismiss = { vm.stop(); showTranspose = false },
            onConfirm = { t -> vm.stop(); showTranspose = false; vm.applyIdea(t) },
        )
    }
    if (showExport) {
        ExportDialog(idea, solfege, onDismiss = { showExport = false })
    }
    if (showTupletCustom) {
        TupletDialog(onDismiss = { showTupletCustom = false }) { a, n ->
            showTupletCustom = false
            vm.startTuplet(a, n)
        }
    }
    if (showDistribute) {
        DistributeLyricsDialog(
            initial = idea.lyricsRaw,
            hasSelection = ui.selected != null,
            onDismiss = { showDistribute = false },
        ) { text, fromSel ->
            showDistribute = false
            vm.distributeLyrics(text, if (fromSel) ui.selected ?: 0 else 0)
        }
    }
}

/** Recorre las acciones de edición (para las pruebas en el emulador). */
private fun selfTest(vm: EditorViewModel) {
    val m = com.musyn.model.Motif.Op.entries
    vm.setStaff(1)
    vm.insertAt(1, 2, 2 * 7 + 4)
    vm.select(1, 1)
    vm.toggleChordNote(1, 1, 2 * 7 + 6)
    vm.toggleChordNote(1, 1, 2 * 7 + 6)
    vm.setDynamic(com.musyn.model.Dynamic.P)
    vm.updateMarks { it.copy(text = "nota abajo") }
    vm.setStaff(0)
    vm.select(0, 1)
    vm.extendSelection(0, 4)
    for (op in m) { vm.select(0, 1); vm.extendSelection(0, 3); vm.applyMotif(op) }
    vm.select(0, 1); vm.extendSelection(0, 4)
    vm.secondVoice(com.musyn.model.Harmony.SecondVoice.THIRD_BELOW)
    vm.toggleSlur()
    vm.toggleArticulation(com.musyn.model.Articulation.STACCATO)
    vm.moveDiatonic(1)
    vm.moveOctave(-1)
    vm.setValue(com.musyn.model.NoteValue.EIGHTH)
    vm.clearRange()
    vm.select(0, 2)
    vm.setHairpin(com.musyn.model.Hairpin.DIM)
    vm.updateMarks { it.copy(section = "Puente", rehearsal = vm.nextRehearsal(), timeSig = com.musyn.model.TimeSig(3, 4), tempoMark = com.musyn.model.TempoMark.ACCEL) }
    vm.toggleTie()
    vm.startTuplet(3, 2)
    vm.insertStep(com.musyn.model.Step.E)
    vm.insertStep(com.musyn.model.Step.F)
    vm.insertStep(com.musyn.model.Step.G)
    vm.changeMode(com.musyn.model.Mode.MINOR)
    vm.changeMode(com.musyn.model.Mode.DORIAN)
    vm.fitToMeasures()
    vm.updateIdea { it.copy(view = it.view.copy(transposing = com.musyn.model.TransposingInstrument.BB, colorChordTones = true,
        diagrams = com.musyn.model.DiagramType.UKULELE, range = com.musyn.model.VoiceRange.SOPRANO)) }
    vm.insertStep(com.musyn.model.Step.C)
    vm.setAccidental(1)
    vm.moveEvent(-1)
    vm.deleteSelectedOrPrevious()
    vm.undo(); vm.redo()
    vm.updateIdea { it.copy(playback = it.playback.copy(pattern = com.musyn.model.AccompPattern.BOSSA,
        drums = com.musyn.model.DrumStyle.BOSSA, swing = com.musyn.model.Swing.MEDIUM, bassStyle = com.musyn.model.BassStyle.WALKING)) }
    vm.play(fromCursor = false)
}

/** Siguiente nota (no silencio) desde start en la dirección dada (0 = start o siguiente). */
private fun nextNote(idea: Idea, start: Int, dir: Int): Int? {
    val step = if (dir < 0) -1 else 1
    var i = start
    while (i in idea.events.indices) {
        if (!idea.events[i].isRest) return i
        i += step
    }
    return null
}

@Composable
private fun Controls(
    ui: EditorUi,
    idea: Idea,
    solfege: Boolean,
    vm: EditorViewModel,
    onChord: () -> Unit,
    onLyric: () -> Unit,
    onTupletCustom: () -> Unit,
    onMarks: () -> Unit,
) {
    val typeface = rememberBravura()
    var tupletMenu by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { StatusLine(ui, idea, solfege) }
                if (idea.grandStaff) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.width(120.dp)) {
                        Key(selected = ui.staff == 0, onClick = { vm.setStaff(0) }) { Text("Arriba", fontSize = 12.sp) }
                        Key(selected = ui.staff == 1, onClick = { vm.setStaff(1) }) { Text("Abajo", fontSize = 12.sp) }
                    }
                }
            }
            HorizontalDivider()
            // Duraciones, puntillo y silencio
            KeyRow {
                NoteValue.entries.forEach { v ->
                    Key(selected = ui.value == v, onClick = { vm.setValue(v) }) {
                        GlyphIcon(Smufl.noteIcon(v), typeface, MaterialTheme.colorScheme.onSurface)
                    }
                }
                Key(selected = ui.dots > 0, onClick = vm::toggleDot) {
                    Text(if (ui.dots == 2) "••" else "•", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Key(onClick = vm::insertRest) {
                    GlyphIcon(Smufl.rest(ui.value), typeface, MaterialTheme.colorScheme.onSurface)
                }
            }
            // Notas
            KeyRow {
                Step.entries.forEach { s ->
                    Key(onClick = { vm.insertStep(s) }, filled = true) {
                        Text(s.display(solfege), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
            // Alteraciones y edición
            KeyRow {
                Key(selected = ui.pendingAlter == -1, onClick = { vm.setAccidental(-1) }) { Text("♭", fontSize = 20.sp) }
                Key(selected = ui.pendingAlter == 0, onClick = { vm.setAccidental(0) }) { Text("♮", fontSize = 20.sp) }
                Key(selected = ui.pendingAlter == 1, onClick = { vm.setAccidental(1) }) { Text("♯", fontSize = 20.sp) }
                Key(onClick = { vm.moveDiatonic(-1) }, enabled = ui.selected != null) { Text("▼", fontSize = 16.sp) }
                Key(onClick = { vm.moveDiatonic(1) }, enabled = ui.selected != null) { Text("▲", fontSize = 16.sp) }
                Key(onClick = { vm.moveOctave(-1) }, enabled = ui.selected != null) { Text("8▼", fontSize = 13.sp) }
                Key(onClick = { vm.moveOctave(1) }, enabled = ui.selected != null) { Text("8▲", fontSize = 13.sp) }
                Key(onClick = onMarks, weight = 1.4f) { Text("Marcas", fontSize = 12.sp) }
            }
            KeyRow {
                Key(onClick = { vm.moveSelection(-1) }) { Text("◀", fontSize = 16.sp) }
                Key(onClick = { vm.moveSelection(1) }) { Text("▶", fontSize = 16.sp) }
                val tieOn = ui.selected?.let { idea.staff(ui.staff).getOrNull(it)?.tieToNext } == true
                Key(onClick = vm::toggleTie, selected = tieOn) { Text("⁀", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                Key(onClick = { if (ui.tuplet != null) vm.cancelTuplet() else tupletMenu = true }, selected = ui.tuplet != null) {
                    Text(ui.tuplet?.label ?: "3⌐", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    DropdownMenu(expanded = tupletMenu, onDismissRequest = { tupletMenu = false }) {
                        val compound = idea.isCompound
                        val options = buildList {
                            add(Triple("Tresillo (3 en 2)", 3, 2))
                            if (compound) {
                                add(Triple("Dosillo (2 en 3)", 2, 3))
                                add(Triple("Cuatrillo (4 en 3)", 4, 3))
                            } else {
                                add(Triple("Cuatrillo (4 en 3)", 4, 3))
                                add(Triple("Dosillo (2 en 3)", 2, 3))
                            }
                            add(Triple("Quintillo (5 en 4)", 5, 4))
                            add(Triple("Seisillo (6 en 4)", 6, 4))
                            add(Triple("Septillo (7 en 4)", 7, 4))
                        }
                        Text(
                            "Figura: " + ui.value.label.lowercase(),
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                        options.forEach { (label, a, n) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { tupletMenu = false; vm.startTuplet(a, n) })
                        }
                        DropdownMenuItem(text = { Text("Otro…") }, onClick = { tupletMenu = false; onTupletCustom() })
                    }
                }
                Key(onClick = onChord, weight = 1.5f) { Text("Acorde", fontSize = 13.sp) }
                Key(onClick = onLyric, weight = 1.3f) { Text("Letra", fontSize = 13.sp) }
                Key(onClick = vm::deleteSelectedOrPrevious) { Text("⌫", fontSize = 18.sp, color = Color(0xFFC62828)) }
            }
        }
    }
}

@Composable
private fun StatusLine(ui: EditorUi, idea: Idea, solfege: Boolean) {
    val overflow = remember(idea) { Durations.hasOverflow(idea) }
    val sel = ui.selected?.let { idea.staff(ui.staff).getOrNull(it) }
    val text = buildString {
        if (sel != null) {
            append(if (sel.pitch == null) "Silencio" else sel.pitches.joinToString("+") { Names.pitch(it, solfege) })
            append(" · ").append(sel.value.label.lowercase())
            if (sel.dots > 0) append(if (sel.dots == 1) " con puntillo" else " doble puntillo")
            sel.chord?.let { append(" · ").append(it.text) }
            sel.lyric?.let { append(" · «").append(it).append("»") }
        } else {
            append("Toca el pentagrama o un botón de nota · ")
            append(ui.value.label.lowercase())
        }
        ui.pendingAlter?.let { append(" · siguiente: ").append(if (it == 0) "♮" else Names.accidental(it)) }
        ui.tuplet?.let { t ->
            val done = (t.filled / (t.total * Fraction.of(1L, t.actual.toLong()))).floor()
            append(" · grupo ").append(t.label).append(": ").append(done).append('/').append(t.actual)
        }
    }
    Text(
        if (overflow && sel == null && ui.tuplet == null) "Hay notas que pasan la barra (en rojo) · Menú › Ajustar notas a los compases" else text,
        style = MaterialTheme.typography.bodySmall,
        color = if (overflow && sel == null && ui.tuplet == null) Color(0xFFC62828) else Color.Unspecified,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
}

@Composable
private fun RowScope.Key(
    onClick: () -> Unit,
    selected: Boolean = false,
    enabled: Boolean = true,
    filled: Boolean = false,
    weight: Float = 1f,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = when {
            selected -> colors.primaryContainer
            filled -> colors.secondaryContainer
            else -> colors.surfaceVariant
        },
        contentColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.35f),
        modifier = Modifier.weight(weight).height(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}
