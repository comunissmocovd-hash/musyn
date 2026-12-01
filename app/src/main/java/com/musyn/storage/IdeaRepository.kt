package com.musyn.storage

import android.content.Context
import com.musyn.model.Idea
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Un archivo JSON por idea en el almacenamiento interno de la app. */
class IdeaRepository(context: Context) {

    private val dir = File(context.filesDir, "ideas").apply { mkdirs() }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun fileFor(id: String) = File(dir, "$id.json")

    fun list(): List<Idea> =
        dir.listFiles { f -> f.name.endsWith(".json") }
            ?.mapNotNull { f -> runCatching { json.decodeFromString(Idea.serializer(), f.readText()) }.getOrNull() }
            ?.sortedByDescending { it.updatedAt }
            ?: emptyList()

    fun load(id: String): Idea? = runCatching {
        json.decodeFromString(Idea.serializer(), fileFor(id).readText())
    }.getOrNull()

    /** Escritura atómica: archivo temporal y renombrado. */
    @Synchronized
    fun save(idea: Idea) {
        val tmp = File(dir, "${idea.id}.json.tmp")
        tmp.writeText(json.encodeToString(Idea.serializer(), idea))
        if (!tmp.renameTo(fileFor(idea.id))) {
            fileFor(idea.id).writeText(tmp.readText())
            tmp.delete()
        }
    }

    fun delete(id: String) {
        fileFor(id).delete()
    }

    fun create(): Idea {
        val now = System.currentTimeMillis()
        val title = "Idea " + SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(now))
        val idea = Idea(id = UUID.randomUUID().toString(), title = title, createdAt = now, updatedAt = now)
        save(idea)
        return idea
    }

    fun duplicate(idea: Idea): Idea {
        val now = System.currentTimeMillis()
        val copy = idea.copy(id = UUID.randomUUID().toString(), title = idea.title + " (copia)", createdAt = now, updatedAt = now)
        save(copy)
        return copy
    }
}

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    var solfege: Boolean
        get() = prefs.getBoolean("solfege", true)
        set(v) { prefs.edit().putBoolean("solfege", v).apply() }

    /** Sonido de alta calidad (SoundFont propio) o sintetizador del sistema. */
    var highQualitySound: Boolean
        get() = prefs.getBoolean("hq_sound", true)
        set(v) { prefs.edit().putBoolean("hq_sound", v).apply() }
}
