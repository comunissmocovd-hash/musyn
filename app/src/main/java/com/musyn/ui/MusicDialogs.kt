package com.musyn.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.musyn.model.Articulation
import com.musyn.model.Dynamic
import com.musyn.model.EventMarks
import com.musyn.model.Hairpin
import com.musyn.model.Harmony
import com.musyn.model.Idea
import com.musyn.model.Jump
import com.musyn.model.KeySig
import com.musyn.model.Meter
import com.musyn.model.Mode
import com.musyn.model.Motif
import com.musyn.model.NoteEvent
import com.musyn.model.TempoMark
import com.musyn.model.TimeSig

private val SECTION_NAMES = listOf("Intro", "Estrofa", "Pre-estribillo", "Estribillo", "Puente", "Solo", "Interludio", "Outro")

@Composable
private fun Title(t: String) {
    Text(t, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

/** Marcas de la nota seleccionada: expresión, estructura y texto. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarksDialog(
    event: NoteEvent,
    marks: EventMarks,
    nextRehearsal: String,
    hasRange: Boolean,
    onDismiss: () -> Unit,
    onDynamic: (Dynamic?) -> Unit,
    onHairpin: (Hairpin?) -> Unit,
    onArticulation: (Articulation) -> Unit,
    onSlur: () -> Unit,
    onMarks: ((EventMarks) -> EventMarks) -> Unit,
) {
    var sectionText by remember { mutableStateOf(marks.section ?: "") }
    var noteText by remember { mutableStateOf(marks.text ?: "") }
    var tempoText by remember { mutableStateOf(marks.tempo?.toString() ?: "") }
    var tsNum by remember { mutableStateOf(marks.timeSig?.num?.toString() ?: "") }
    var tsDen by remember { mutableStateOf(marks.timeSig?.den?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Marcas") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hasRange) Text("Las articulaciones y la ligadura se aplican al fragmento seleccionado.", style = MaterialTheme.typography.bodySmall)
                Title("Dinámica")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dynamic.entries.forEach { d ->
                        FilterChip(selected = event.dynamic == d, onClick = { onDynamic(d) }, label = { Text(d.label) })
                    }
                    Hairpin.entries.forEach { h ->
                        FilterChip(selected = event.hairpin == h, onClick = { onHairpin(h) }, label = { Text(h.label) })
                    }
                }
                Title("Articulación")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Articulation.entries.forEach { a ->
                        FilterChip(selected = a in event.articulations, onClick = { onArticulation(a) }, label = { Text(a.label) })
                    }
                    FilterChip(selected = event.slurToNext, onClick = onSlur, label = { Text("Ligadura de expresión") })
                }

                HorizontalDivider(Modifier.padding(top = 8.dp))
                Title("Sección")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SECTION_NAMES.forEach { n ->
                        FilterChip(selected = marks.section == n, onClick = {
                            val v = if (marks.section == n) null else n
                            sectionText = v ?: ""
                            onMarks { it.copy(section = v) }
                        }, label = { Text(n) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = sectionText, onValueChange = { sectionText = it }, singleLine = true,
                        label = { Text("Otro nombre") }, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onMarks { it.copy(section = sectionText.trim().ifEmpty { null }) } }) { Text("Poner") }
                }
                Title("Letra de ensayo")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = marks.rehearsal != null, onClick = {
                        onMarks { it.copy(rehearsal = if (it.rehearsal != null) null else nextRehearsal) }
                    }, label = { Text(marks.rehearsal?.let { "Quitar $it" } ?: "Añadir $nextRehearsal") })
                }
                Title("Nota de texto")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = noteText, onValueChange = { noteText = it },
                        label = { Text("Comentario en la partitura") }, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onMarks { it.copy(text = noteText.trim().ifEmpty { null }) } }) { Text("Poner") }
                }

                HorizontalDivider(Modifier.padding(top = 8.dp))
                Title("Repeticiones")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = marks.repeatStart, onClick = { onMarks { it.copy(repeatStart = !it.repeatStart) } }, label = { Text("|: Inicio (antes)") })
                    FilterChip(selected = marks.repeatEnd, onClick = { onMarks { it.copy(repeatEnd = !it.repeatEnd) } }, label = { Text(":| Fin (después)") })
                    (1..3).forEach { n ->
                        FilterChip(selected = marks.volta == n, onClick = { onMarks { it.copy(volta = if (it.volta == n) null else n) } }, label = { Text("Casilla $n.") })
                    }
                }
                Title("Saltos")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = marks.segno, onClick = { onMarks { it.copy(segno = !it.segno) } }, label = { Text("Segno") })
                    FilterChip(selected = marks.coda, onClick = { onMarks { it.copy(coda = !it.coda) } }, label = { Text("Coda (aquí)") })
                    FilterChip(selected = marks.toCoda, onClick = { onMarks { it.copy(toCoda = !it.toCoda) } }, label = { Text("a la Coda (después)") })
                    FilterChip(selected = marks.fine, onClick = { onMarks { it.copy(fine = !it.fine) } }, label = { Text("Fine (después)") })
                    Jump.entries.forEach { j ->
                        FilterChip(selected = marks.jump == j, onClick = { onMarks { it.copy(jump = if (it.jump == j) null else j) } }, label = { Text(j.label) })
                    }
                }

                HorizontalDivider(Modifier.padding(top = 8.dp))
                Title("Cambio de compás (desde aquí)")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = tsNum, onValueChange = { tsNum = it.filter(Char::isDigit).take(2) }, singleLine = true,
                        label = { Text("Núm.") }, modifier = Modifier.weight(1f))
                    Text("/")
                    OutlinedTextField(value = tsDen, onValueChange = { tsDen = it.filter(Char::isDigit).take(2) }, singleLine = true,
                        label = { Text("Den.") }, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val n = tsNum.toIntOrNull()
                        val d = tsDen.toIntOrNull()
                        onMarks { m ->
                            if (n != null && d != null && n in 1..32 && d in listOf(1, 2, 4, 8, 16, 32)) m.copy(timeSig = TimeSig(n, d)) else m.copy(timeSig = null)
                        }
                    }) { Text(if (marks.timeSig != null) "Cambiar" else "Poner") }
                }
                Title("Tempo (desde aquí)")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = tempoText, onValueChange = { tempoText = it.filter(Char::isDigit).take(3) }, singleLine = true,
                        label = { Text("♩ =") }, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onMarks { m -> m.copy(tempo = tempoText.toIntOrNull()?.coerceIn(20, 400)) } }) { Text("Poner") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TempoMark.entries.forEach { t ->
                        FilterChip(selected = marks.tempoMark == t, onClick = { onMarks { it.copy(tempoMark = if (it.tempoMark == t) null else t) } }, label = { Text(t.label) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
    )
}

/** Herramientas de composición sobre la selección (o toda la idea). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolsDialog(
    idea: Idea,
    solfege: Boolean,
    hasRange: Boolean,
    onDismiss: () -> Unit,
    onMotif: (Motif.Op) -> Unit,
    onSecondVoice: (Harmony.SecondVoice) -> Unit,
    onMode: (Mode) -> Unit,
    onClearExtras: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Herramientas") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (hasRange) "Se aplican al fragmento seleccionado." else
                        "Selecciona un fragmento: toca la primera nota y mantén pulsada la última.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Title("Transformar el motivo")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Motif.Op.entries.forEach { op -> AssistChip(onClick = { onMotif(op) }, label = { Text(op.label) }) }
                }
                Title("Segunda voz automática")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Harmony.SecondVoice.entries.forEach { k -> AssistChip(onClick = { onSecondVoice(k) }, label = { Text(k.label) }) }
                    AssistChip(onClick = onClearExtras, label = { Text("Quitar notas añadidas (selección)") })
                }
                Text(
                    "Ajusta la segunda voz a los acordes cuando una nota choca.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Title("Cambiar de modo (misma tónica)")
                Text("Ahora: " + KeySig.name(idea.keyFifths, solfege, idea.mode), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mode.entries.forEach { m ->
                        FilterChip(selected = idea.mode == m, onClick = { if (m != idea.mode) onMode(m) }, label = { Text(m.label) })
                    }
                }
                Text("Cambia notas, armadura y acordes diatónicos.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/** Lista de secciones y letras de ensayo para saltar o escucharlas. */
@Composable
fun SectionsDialog(
    idea: Idea,
    onDismiss: () -> Unit,
    onGo: (Int) -> Unit,
    onPlay: (Int) -> Unit,
) {
    val bars = remember(idea) { com.musyn.model.Bars.of(idea) }
    val on = remember(idea) { idea.onsets() }
    val items = idea.events.indices.filter { idea.events[it].marks?.let { m -> m.section != null || m.rehearsal != null } == true }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Secciones") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (items.isEmpty()) Text("Todavía no hay secciones. Selecciona una nota y usa «Marcas» para añadir una sección o una letra de ensayo.")
                items.forEach { i ->
                    val m = idea.events[i].m
                    val name = listOfNotNull(m.rehearsal?.let { "[$it]" }, m.section).joinToString(" ")
                    Row(
                        Modifier.fillMaxWidth().clickable { onGo(i) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.bodyLarge)
                            Text("Compás ${bars.at(on[i]).number}", style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(onClick = { onPlay(i) }) { Text("▶") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/** Opciones de cómo se ve la partitura. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ViewDialog(idea: Idea, onDismiss: () -> Unit, onConfirm: (Idea) -> Unit) {
    var v by remember { mutableStateOf(idea.view) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ver") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Title("Diagramas de acordes")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.musyn.model.DiagramType.entries.forEach { d ->
                        FilterChip(selected = v.diagrams == d, onClick = { v = v.copy(diagrams = d) }, label = { Text(d.label) })
                    }
                }
                Title("Análisis")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = v.colorChordTones, onClick = { v = v.copy(colorChordTones = !v.colorChordTones) }, label = { Text("Colorear notas según el acorde") })
                    FilterChip(selected = v.showAnalysis, onClick = { v = v.copy(showAnalysis = !v.showAnalysis) }, label = { Text("Grados y funciones") })
                }
                if (v.colorChordTones) Text("Negro: nota del acorde · azul: tensión · naranja: ajena al acorde", style = MaterialTheme.typography.bodySmall)
                Title("Partitura para instrumento transpositor")
                com.musyn.model.TransposingInstrument.entries.forEach { t ->
                    Row(Modifier.fillMaxWidth().clickable { v = v.copy(transposing = t) }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(selected = v.transposing == t, onClick = { v = v.copy(transposing = t) })
                        Text(t.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Title("Comprobar tesitura")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.musyn.model.VoiceRange.entries.forEach { r ->
                        FilterChip(selected = v.range == r, onClick = { v = v.copy(range = r) }, label = {
                            Text(if (r.low > 0 && r.label != "No comprobar" && r != com.musyn.model.VoiceRange.AUTO) "${r.label}" else r.label)
                        })
                    }
                }
                Text("Las notas fuera de la tesitura se ven en morado.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(idea.copy(view = v)) }) { Text("Aceptar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Sugerencias para el compás de amalgama (texto de ayuda). */
fun groupingHint(sig: TimeSig): String = Meter.grouping(sig).joinToString("+")
