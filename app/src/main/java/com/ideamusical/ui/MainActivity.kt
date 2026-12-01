package com.ideamusical.ui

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
import com.ideamusical.storage.AppPrefs

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF3949AB),
                    primaryContainer = Color(0xFFDDE1FF),
                    secondaryContainer = Color(0xFFE3E6F5),
                    surfaceVariant = Color(0xFFEEF0F6),
                )
            ) {
                AppRoot()
            }
        }
    }
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    var solfege by remember { mutableStateOf(prefs.solfege) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var session by rememberSaveable { mutableIntStateOf(0) }
    val toggleNaming = {
        solfege = !solfege
        prefs.solfege = solfege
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
        )
    }
}
