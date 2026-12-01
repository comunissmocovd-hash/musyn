package com.musyn.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.musyn.export.ExportManager
import com.musyn.model.DemoIdea
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.storage.IdeaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdeaListScreen(solfege: Boolean, onToggleNaming: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val repo = remember { IdeaRepository(context) }
    val scope = rememberCoroutineScope()
    var ideas by remember { mutableStateOf<List<Idea>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var renaming by remember { mutableStateOf<Idea?>(null) }
    var deleting by remember { mutableStateOf<Idea?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(refresh) {
        ideas = withContext(Dispatchers.IO) { repo.list() }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val imported = withContext(Dispatchers.IO) {
                ExportManager.importJson(context, uri)?.also { repo.save(it) }
            }
            Toast.makeText(context, if (imported != null) "Idea importada" else "El archivo no es una idea de Musyn", Toast.LENGTH_SHORT).show()
            refresh++
        }
    }
    val createDemo: () -> Unit = {
        scope.launch {
            val demo = DemoIdea.create()
            withContext(Dispatchers.IO) { repo.save(demo) }
            onOpen(demo.id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ideas musicales") },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "Menú") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(if (solfege) "Nombres: Do-Re-Mi → cambiar a C-D-E" else "Nombres: C-D-E → cambiar a Do-Re-Mi") },
                                onClick = { menuOpen = false; onToggleNaming() },
                            )
                            DropdownMenuItem(
                                text = { Text("Importar idea (.json)") },
                                onClick = { menuOpen = false; importLauncher.launch(arrayOf("*/*")) },
                            )
                            DropdownMenuItem(text = { Text("Crear idea de ejemplo") }, onClick = { menuOpen = false; createDemo() })
                            DropdownMenuItem(text = { Text("Crear ejemplo de piano") }, onClick = {
                                menuOpen = false
                                scope.launch {
                                    val demo = DemoIdea.createPiano()
                                    withContext(Dispatchers.IO) { repo.save(demo) }
                                    onOpen(demo.id)
                                }
                            })
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    scope.launch {
                        val idea = withContext(Dispatchers.IO) { repo.create() }
                        onOpen(idea.id)
                    }
                },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("Nueva idea") },
            )
        },
    ) { padding ->
        val list = ideas
        if (list != null && list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Todavía no hay ideas.\nPulsa «Nueva idea» y apunta tu melodía.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    TextButton(onClick = createDemo, modifier = Modifier.padding(top = 12.dp)) { Text("Ver una idea de ejemplo") }
                }
            }
        } else if (list != null) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.id }) { idea ->
                    IdeaCard(
                        idea = idea,
                        solfege = solfege,
                        onOpen = { onOpen(idea.id) },
                        onRename = { renaming = idea },
                        onDuplicate = {
                            scope.launch {
                                withContext(Dispatchers.IO) { repo.duplicate(idea) }
                                refresh++
                            }
                        },
                        onDelete = { deleting = idea },
                    )
                }
            }
        }
    }

    renaming?.let { idea ->
        TextInputDialog(
            title = "Renombrar idea",
            initial = idea.title,
            onDismiss = { renaming = null },
            onConfirm = { t ->
                renaming = null
                scope.launch {
                    withContext(Dispatchers.IO) { repo.save(idea.copy(title = t.ifBlank { idea.title }, updatedAt = System.currentTimeMillis())) }
                    refresh++
                }
            },
        )
    }

    deleting?.let { idea ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("¿Borrar «${idea.title}»?") },
            text = { Text("No se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        withContext(Dispatchers.IO) { repo.delete(idea.id) }
                        refresh++
                    }
                }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun IdeaCard(
    idea: Idea,
    solfege: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val date = remember(idea.updatedAt) {
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(idea.updatedAt))
    }
    val notes = idea.events.count { !it.isRest }
    val chords = idea.events.count { it.chord != null }
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(idea.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${if (idea.grandStaff) "Piano (2 pentagramas)" else idea.clef.label} · ${KeySig.name(idea.keyFifths, solfege, idea.mode)} · ${idea.timeNum}/${idea.timeDen}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("$notes notas · $chords acordes · $date", style = MaterialTheme.typography.bodySmall)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Opciones") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Renombrar") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text("Duplicar") }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("Borrar") }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
