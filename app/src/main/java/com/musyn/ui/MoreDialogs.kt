package com.musyn.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.musyn.export.ExportFormat
import com.musyn.export.ExportManager
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.TransposeDirection
import com.musyn.model.Transposer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Grupo irregular personalizado: N figuras en el tiempo de M. */
@Composable
fun TupletDialog(onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    var actual by remember { mutableIntStateOf(5) }
    var normal by remember { mutableIntStateOf(4) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Grupo irregular") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Escribe N figuras en el tiempo de M figuras de la duración elegida.", style = MaterialTheme.typography.bodySmall)
                NumberRow("N (figuras del grupo)", actual, 2..15) { actual = it }
                NumberRow("M (en el tiempo de)", normal, 1..16) { normal = it }
                Text("Resultado: $actual:$normal", style = MaterialTheme.typography.titleMedium)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(actual, normal) }) { Text("Empezar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun NumberRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { if (value > range.first) onChange(value - 1) }) { Text("−") }
        Text(" $value ", style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { if (value < range.last) onChange(value + 1) }) { Text("+") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransposeDialog(
    idea: Idea,
    solfege: Boolean,
    onPreview: (Idea) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Idea) -> Unit,
) {
    var target by remember { mutableIntStateOf(idea.keyFifths) }
    var dir by remember { mutableStateOf(TransposeDirection.NEAREST) }
    var octaves by remember { mutableIntStateOf(0) }
    val (steps, semis) = Transposer.interval(idea.keyFifths, target, dir, octaves)
    val result = remember(target, dir, octaves, idea) { Transposer.transpose(idea, target, dir, octaves) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Transponer") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Tonalidad actual: ${KeySig.name(idea.keyFifths, solfege, idea.mode)}", style = MaterialTheme.typography.bodyMedium)
                Text("Nueva tonalidad", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // ordenadas por la escala cromática
                    val order = (-7..7).sortedWith(compareBy({ KeySig.tonicPc(it, idea.mode) }, { it }))
                    order.forEach { f ->
                        FilterChip(selected = target == f, onClick = { target = f }, label = { Text(KeySig.tonicName(f, solfege, idea.mode)) })
                    }
                }
                Text("Dirección", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransposeDirection.entries.forEach { d ->
                        FilterChip(selected = dir == d, onClick = { dir = d }, label = { Text(d.label) })
                    }
                }
                Text("Octava adicional", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(-1 to "−8ª", 0 to "No", 1 to "+8ª").forEach { (o, l) ->
                        FilterChip(selected = octaves == o, onClick = { octaves = o }, label = { Text(l) })
                    }
                }
                val desc = when {
                    semis == 0 && steps == 0 -> "Sin cambios"
                    semis > 0 -> "Sube $semis semitono" + (if (semis != 1) "s" else "")
                    else -> "Baja ${-semis} semitono" + (if (semis != -1) "s" else "")
                }
                Text(desc + " · notas y acordes", style = MaterialTheme.typography.bodySmall)
                val chordsPreview = result.events.mapNotNull { it.chord?.text }.distinct().take(8)
                if (chordsPreview.isNotEmpty()) {
                    Text("Acordes: " + chordsPreview.joinToString("  "), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(onClick = { onPreview(result) }) { Text("▶ Escuchar") }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(result) }) { Text("Transponer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun ExportDialog(idea: Idea, solfege: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(ExportFormat.PNG) }
    var busy by remember { mutableStateOf(false) }

    val launchers = ExportFormat.entries.associateWith { f ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(f.mime)) { uri ->
            if (uri != null) scope.launch {
                busy = true
                val ok = withContext(Dispatchers.IO) {
                    runCatching { ExportManager.saveTo(context, uri, idea, f, solfege) }.isSuccess
                }
                busy = false
                Toast.makeText(context, if (ok) "Guardado" else "No se pudo guardar", Toast.LENGTH_SHORT).show()
                if (ok) onDismiss()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exportar") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ExportFormat.entries.forEach { f ->
                    Row(
                        Modifier.fillMaxWidth().clickable { format = f }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = format == f, onClick = { format = f })
                        Column {
                            Text(f.label, style = MaterialTheme.typography.bodyLarge)
                            Text(f.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (busy) Text("Preparando…", modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = !busy, onClick = {
                    launchers[format]?.launch(ExportManager.fileName(idea, format))
                }) { Text("Guardar…") }
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true
                        val f = format
                        val ok = runCatching {
                            val (uri, text) = withContext(Dispatchers.IO) {
                                val u = ExportManager.cacheFile(context, idea, f, solfege)
                                val t = if (f == ExportFormat.TEXT || f == ExportFormat.ABC) {
                                    String(ExportManager.bytes(context, idea, f, solfege))
                                } else null
                                u to t
                            }
                            ExportManager.share(context, idea, f, uri, text)
                        }.isSuccess
                        busy = false
                        if (!ok) Toast.makeText(context, "No se pudo exportar", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Compartir") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}
