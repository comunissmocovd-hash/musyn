package com.ideamusical.ui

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
import com.ideamusical.model.Idea
import com.ideamusical.model.Names
import com.ideamusical.model.NoteValue
import com.ideamusical.model.Step
import com.ideamusical.render.Smufl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    ideaId: String,
    session: Int,
    solfege: Boolean,
    onToggleNaming: () -> Unit,
    onBack: () -> Unit,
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
                            DropdownMenuItem(text = { Text("Renombrar") }, onClick = { menu = false; showRename = true })
                            DropdownMenuItem(text = { Text("Pegar letra y repartir") }, onClick = { menu = false; showDistribute = true })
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
                        val t = vm.targetIndex()
                        lyricIndex = t?.let { start -> nextNote(idea, start, 0) }
                    },
                )
            }
        },
    ) { padding ->
        if (idea == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            StaffView(
                idea = idea,
                ui = ui,
                solfege = solfege,
                onSelect = vm::select,
                onInsert = vm::insertAt,
                modifier = Modifier.padding(padding),
            )
        }
    }

    if (idea == null) return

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
        val e = idea.events.getOrNull(idx)
        if (e == null) { chordIndex = null; return@let }
        ChordDialog(
            initial = e.chord,
            keyFifths = idea.keyFifths,
            solfege = solfege,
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
) {
    val typeface = rememberBravura()
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StatusLine(ui, idea, solfege)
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
            }
            KeyRow {
                Key(onClick = { vm.moveSelection(-1) }) { Text("◀", fontSize = 16.sp) }
                Key(onClick = { vm.moveSelection(1) }) { Text("▶", fontSize = 16.sp) }
                Key(onClick = onChord, weight = 1.6f) { Text("Acorde", fontSize = 13.sp) }
                Key(onClick = onLyric, weight = 1.6f) { Text("Letra", fontSize = 13.sp) }
                Key(onClick = vm::deleteSelectedOrPrevious) { Text("⌫", fontSize = 18.sp, color = Color(0xFFC62828)) }
            }
        }
    }
}

@Composable
private fun StatusLine(ui: EditorUi, idea: Idea, solfege: Boolean) {
    val sel = ui.selected?.let { idea.events.getOrNull(it) }
    val text = buildString {
        if (sel != null) {
            append(sel.pitch?.let { Names.pitch(it, solfege) } ?: "Silencio")
            append(" · ").append(sel.value.label.lowercase())
            if (sel.dots > 0) append(if (sel.dots == 1) " con puntillo" else " doble puntillo")
            sel.chord?.let { append(" · ").append(it.text) }
            sel.lyric?.let { append(" · «").append(it).append("»") }
        } else {
            append("Toca el pentagrama o un botón de nota · ")
            append(ui.value.label.lowercase())
        }
        ui.pendingAlter?.let { append(" · siguiente: ").append(if (it == 0) "♮" else Names.accidental(it)) }
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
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
