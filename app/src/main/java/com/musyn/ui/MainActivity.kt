package com.musyn.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import com.musyn.model.DemoIdea
import com.musyn.storage.AppPrefs
import com.musyn.storage.IdeaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.musyn.audio.SoundBankHolder.preload(this)
        // Prueba automática: dibujar la idea de ejemplo como PNG en la carpeta de la app
        if (intent?.getBooleanExtra("musyn.renderpng", false) == true) {
            runCatching {
                val dir = getExternalFilesDir(null)
                val demo = com.musyn.model.DemoIdea.create()
                java.io.File(dir, "demo.png").writeBytes(com.musyn.export.ExportManager.bytes(this, demo, com.musyn.export.ExportFormat.PNG, true))
                java.io.File(dir, "demo.musicxml").writeBytes(com.musyn.export.ExportManager.bytes(this, demo, com.musyn.export.ExportFormat.MUSICXML, true))
                android.util.Log.i("Musyn", "PNG de prueba escrito")
            }.onFailure { android.util.Log.e("Musyn", "PNG de prueba falló", it) }
        }
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF3949AB),
                    primaryContainer = Color(0xFFDDE1FF),
                    secondaryContainer = Color(0xFFE3E6F5),
                    surfaceVariant = Color(0xFFEEF0F6),
                )
            ) {
                AppRoot(
                    demo = intent?.getBooleanExtra("musyn.demo", false) == true,
                    piano = intent?.getBooleanExtra("musyn.piano", false) == true,
                    dialog = intent?.getStringExtra("musyn.dialog"),
                    autoplay = intent?.getBooleanExtra("musyn.autoplay", false) == true,
                )
            }
        }
    }
}

@Composable
fun AppRoot(demo: Boolean = false, dialog: String? = null, autoplay: Boolean = false, piano: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    var solfege by remember { mutableStateOf(prefs.solfege) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var session by rememberSaveable { mutableIntStateOf(0) }
    val toggleNaming = {
        solfege = !solfege
        prefs.solfege = solfege
    }

    // Abrir directamente una idea de ejemplo (pruebas automáticas)
    var demoHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(demo) {
        if (demo && !demoHandled) {
            demoHandled = true
            val d = if (piano) DemoIdea.createPiano() else DemoIdea.create()
            withContext(Dispatchers.IO) { IdeaRepository(context).save(d) }
            session++
            openId = d.id
        }
    }

    val id = openId
    if (id == null) {
        IdeaListScreen(solfege = solfege, onToggleNaming = toggleNaming, onOpen = {
            session++
            openId = it
        })
    } else {
        BackHandler { openId = null }
        EditorScreen(
            ideaId = id,
            session = session,
            solfege = solfege,
            onToggleNaming = toggleNaming,
            onBack = { openId = null },
            initialDialog = if (demo) dialog else null,
            autoplay = demo && autoplay,
        )
    }
}
