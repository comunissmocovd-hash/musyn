package com.musyn.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.musyn.model.AccompPattern
import com.musyn.model.ChordInstance
import com.musyn.model.ChordParser
import com.musyn.model.Clef
import com.musyn.model.Idea
import com.musyn.model.Instrument
import com.musyn.model.KeySig
import com.musyn.model.Meter
import com.musyn.model.Voicing

@Composable
fun TextInputDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }) { Text("Aceptar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChordDialog(
    initial: ChordInstance?,
    keyFifths: Int,
    solfege: Boolean,
    mode: com.musyn.model.Mode = com.musyn.model.Mode.MAJOR,
    nextChord: String? = null,
    onPreview: (String, Voicing) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (ChordInstance?) -> Unit,
) {
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var voicing by remember { mutableStateOf(initial?.voicing ?: Voicing.REDUCED) }
    val parsed = remember(text) { ChordParser.parse(text) }
    val suffixes = listOf("m", "7", "maj7", "m7", "sus4", "sus2", "dim", "m7b5", "aug", "6", "9", "add9", "b9", "#11", "13", "/")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Acorde") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Cifrado (ej. Am7, G7/B)") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                    modifier = Modifier.fillMaxWidth(),
                )
                val status = when {
                    text.isBlank() -> "Escribe un acorde o elige uno."
                    parsed == null -> "✗ No reconocido"
                    parsed.noChord -> "✓ Sin acorde (silencio del acompañamiento)"
                    else -> "✓ " + parsed.toneNames(solfege).joinToString(" · ") +
                        (parsed.bassStep?.let { "  (bajo en " + it.display(solfege) + ")" } ?: "")
                }
                Text(
                    status,
                    color = if (text.isNotBlank() && parsed == null) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                Text("De la tonalidad", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KeySig.diatonicChords(keyFifths, mode).forEach { c ->
                        AssistChip(onClick = { text = c; onPreview(c, voicing) }, label = { Text(c) })
                    }
                }
                Text("Añadir", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    suffixes.forEach { s -> AssistChip(onClick = { text += s }, label = { Text(s) }) }
                    AssistChip(onClick = { text = "N.C." }, label = { Text("N.C.") })
                }
                Text("Notas del acorde al sonar", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Voicing.entries.forEach { v ->
                        FilterChip(selected = voicing == v, onClick = { voicing = v }, label = {
                            Text(if (v == Voicing.FULL) "Completo (todas)" else "Reducido (4 notas)")
                        })
                    }
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onPreview(text, voicing) }, enabled = parsed != null && !parsed.noChord) { Text("▶ Escuchar") }
                    if (initial != null) OutlinedButton(onClick = { onConfirm(null) }) { Text("Quitar") }
                }
                if (parsed != null && !parsed.noChord) {
                    val an = remember(text, keyFifths, mode) { com.musyn.model.Harmony.analyze(parsed, keyFifths, mode) }
                    an?.let {
                        Text("Análisis: $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    val guitar = remember(text) { com.musyn.model.Diagrams.fingering(text, com.musyn.model.DiagramType.GUITAR) }
                    val uke = remember(text) { com.musyn.model.Diagrams.fingering(text, com.musyn.model.DiagramType.UKULELE) }
                    fun fmt(f: com.musyn.model.Diagrams.Fingering?) = f?.frets?.joinToString(" ") { if (it < 0) "x" else it.toString() } ?: "—"
                    Text("Guitarra (6ª→1ª): ${fmt(guitar)}   ·   Ukelele: ${fmt(uke)}", style = MaterialTheme.typography.bodySmall)
                    val next = nextChord?.let { ChordParser.parse(it) }
                    val sugg = remember(text, nextChord, keyFifths, mode) { com.musyn.model.Harmony.reharmonize(parsed, next, keyFifths, mode) }
                    if (sugg.isNotEmpty()) {
                        Text("Rearmonizar", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            sugg.forEach { sg ->
                                AssistChip(onClick = { text = sg.text; onPreview(sg.text, voicing) }, label = { Text("${sg.text} · ${sg.label}") })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(if (text.isBlank()) null else ChordInstance(text.trim(), voicing)) },
            ) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun LyricDialog(
    noteLabel: String,
    initial: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onPrevious: (String) -> Unit,
    onNext: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Letra · $noteLabel") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Sílaba") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Termina con guion (ca-) si la palabra sigue en la nota siguiente.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onPrevious(text) }, enabled = hasPrevious) { Text("◀ Anterior") }
                    OutlinedButton(onClick = { onNext(text) }, enabled = hasNext) { Text("Siguiente ▶") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Listo") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun DistributeLyricsDialog(initial: String, hasSelection: Boolean, onDismiss: () -> Unit, onConfirm: (String, Boolean) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var fromSelection by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pegar letra y repartir") },
        text = {
            Column {
                Text(
                    "Separa las sílabas con guiones: «ca-mi-no al mar». Cada sílaba va a una nota.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).padding(top = 8.dp),
                )
                if (hasSelection) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Switch(checked = fromSelection, onCheckedChange = { fromSelection = it })
                        Spacer(Modifier.width(8.dp))
                        Text("Empezar en la nota seleccionada")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text, fromSelection) }) { Text("Repartir") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdeaSettingsDialog(idea: Idea, solfege: Boolean, onDismiss: () -> Unit, onConfirm: (Idea) -> Unit) {
    var d by remember { mutableStateOf(idea) }
    val pb = d.playback

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajustes de la idea") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = d.title, onValueChange = { d = d.copy(title = it) },
                    label = { Text("Título") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )

                Section("Clave")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Clef.entries.forEach { c ->
                        FilterChip(selected = d.clef == c, enabled = !d.grandStaff, onClick = { d = d.copy(clef = c) }, label = { Text(c.label) })
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Doble pentagrama (piano)", modifier = Modifier.weight(1f))
                    Switch(checked = d.grandStaff, onCheckedChange = { d = d.copy(grandStaff = it, clef = if (it) Clef.TREBLE else d.clef) })
                }

                Section("Tonalidad")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.musyn.model.Mode.entries.forEach { m ->
                        FilterChip(selected = d.mode == m, onClick = { d = d.copy(mode = m) }, label = { Text(m.label) })
                    }
                }
                Stepper(
                    label = KeySig.name(d.keyFifths, solfege, d.mode),
                    onMinus = { if (d.keyFifths > -7) d = d.copy(keyFifths = d.keyFifths - 1) },
                    onPlus = { if (d.keyFifths < 7) d = d.copy(keyFifths = d.keyFifths + 1) },
                )

                Section("Compás")
                Stepper(
                    label = "${d.timeNum} / ${d.timeDen}",
                    onMinus = { if (d.timeNum > 1) d = d.copy(timeNum = d.timeNum - 1) },
                    onPlus = { if (d.timeNum < 16) d = d.copy(timeNum = d.timeNum + 1) },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(2, 4, 8, 16).forEach { den ->
                        FilterChip(selected = d.timeDen == den, onClick = { d = d.copy(timeDen = den) }, label = { Text("/$den") })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(2 to 4, 3 to 4, 4 to 4, 2 to 2, 3 to 8, 6 to 8, 9 to 8, 12 to 8, 5 to 8, 7 to 8, 5 to 4).forEach { (n, de) ->
                        AssistChip(onClick = { d = d.copy(timeNum = n, timeDen = de, grouping = "") }, label = { Text("$n/$de") })
                    }
                }
                val auto = Meter.defaultGrouping(d.timeNum, d.timeDen)
                val kind = when {
                    d.isCompound -> "compuesto (subdivisión ternaria)"
                    d.timeDen >= 8 && d.timeNum % 2 == 1 && d.timeNum > 3 -> "de amalgama"
                    else -> "simple (subdivisión binaria)"
                }
                Text("Compás $kind · pulsos: " + Meter.grouping(d).joinToString("+"), style = MaterialTheme.typography.bodySmall)
                if (d.timeDen >= 8) {
                    val valid = d.grouping.isBlank() || Meter.parseGrouping(d.grouping, d.timeNum) != null
                    OutlinedTextField(
                        value = d.grouping,
                        onValueChange = { d = d.copy(grouping = it) },
                        singleLine = true,
                        isError = !valid,
                        label = { Text("Agrupación (vacío = ${auto.joinToString("+")})") },
                        supportingText = { if (!valid) Text("Debe sumar ${d.timeNum}, p. ej. 2+2+3") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Section("Anacrusa")
                Stepper(
                    label = if (d.pickup == 0) "Sin anacrusa" else "${d.pickup} × 1/${d.timeDen}",
                    onMinus = { if (d.pickup > 0) d = d.copy(pickup = d.pickup - 1) },
                    onPlus = { if (d.pickup < d.timeNum - 1) d = d.copy(pickup = d.pickup + 1) },
                )

                Section("Notas de la idea")
                OutlinedTextField(
                    value = d.notes, onValueChange = { d = d.copy(notes = it) },
                    label = { Text("Ideas, estructura, recordatorios…") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
                )

                Section("Reproducción")
                Text("Tempo: ♩ = ${pb.tempo}")
                Slider(
                    value = pb.tempo.toFloat(), valueRange = 30f..240f,
                    onValueChange = { d = d.copy(playback = pb.copy(tempo = it.toInt())) },
                )
                Text("Acompañamiento", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AccompPattern.entries.forEach { p ->
                        FilterChip(selected = pb.pattern == p, onClick = { d = d.copy(playback = pb.copy(pattern = p)) }, label = { Text(p.label) })
                    }
                }
                Text("Swing", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.musyn.model.Swing.entries.forEach { sw ->
                        FilterChip(selected = pb.swing == sw, onClick = { d = d.copy(playback = pb.copy(swing = sw)) }, label = { Text(sw.label) })
                    }
                }
                Text("Batería", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.musyn.model.DrumStyle.entries.forEach { ds ->
                        FilterChip(selected = pb.drums == ds, onClick = { d = d.copy(playback = pb.copy(drums = ds)) }, label = { Text(ds.label) })
                    }
                }
                if (pb.drums != com.musyn.model.DrumStyle.NONE) VolumeSlider(pb.drumVolume) { d = d.copy(playback = pb.copy(drumVolume = it)) }
                Text("Línea de bajo", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.musyn.model.BassStyle.entries.forEach { bs ->
                        FilterChip(selected = pb.bassStyle == bs, onClick = { d = d.copy(playback = pb.copy(bassStyle = bs)) }, label = { Text(bs.label) })
                    }
                }
                Text("Disposición de los acordes", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.musyn.model.VoicingStyle.entries.forEach { vs ->
                        FilterChip(selected = pb.voicingStyle == vs, onClick = { d = d.copy(playback = pb.copy(voicingStyle = vs)) }, label = { Text(vs.label) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Humanizar (pequeñas variaciones)", modifier = Modifier.weight(1f))
                    Switch(checked = pb.humanize, onCheckedChange = { d = d.copy(playback = pb.copy(humanize = it)) })
                }
                InstrumentPicker("Melodía", pb.melodyInstrument) { d = d.copy(playback = pb.copy(melodyInstrument = it)) }
                VolumeSlider(pb.melodyVolume) { d = d.copy(playback = pb.copy(melodyVolume = it)) }
                if (d.grandStaff) InstrumentPicker("Pentagrama inferior", pb.lowerInstrument) { d = d.copy(playback = pb.copy(lowerInstrument = it)) }
                InstrumentPicker("Acordes", pb.chordInstrument) { d = d.copy(playback = pb.copy(chordInstrument = it)) }
                VolumeSlider(pb.chordVolume) { d = d.copy(playback = pb.copy(chordVolume = it)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bajo", modifier = Modifier.weight(1f))
                    Switch(checked = pb.bassEnabled, onCheckedChange = { d = d.copy(playback = pb.copy(bassEnabled = it)) })
                }
                if (pb.bassEnabled) {
                    InstrumentPicker("Bajo", pb.bassInstrument) { d = d.copy(playback = pb.copy(bassInstrument = it)) }
                    VolumeSlider(pb.bassVolume) { d = d.copy(playback = pb.copy(bassVolume = it)) }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(if (Meter.parseGrouping(d.grouping, d.timeNum) == null) d.copy(grouping = "") else d)
            }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Stepper(label: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onMinus) { Text("−") }
        Text(label, modifier = Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyLarge)
        OutlinedButton(onClick = onPlus) { Text("+") }
    }
}

@Composable
private fun VolumeSlider(value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Vol. $value%", style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(72.dp))
        Slider(value = value.toFloat(), valueRange = 0f..100f, onValueChange = { onChange(it.toInt()) })
    }
}

@Composable
private fun InstrumentPicker(label: String, value: Instrument, onChange: (Instrument) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }) { Text(value.label + " ▾") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                Instrument.entries.forEach { inst ->
                    DropdownMenuItem(text = { Text(inst.label) }, onClick = { open = false; onChange(inst) })
                }
            }
        }
    }
}
