package com.musyn.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.musyn.R
import com.musyn.audio.Sequencer
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.render.DrawState
import com.musyn.render.StaffDrawer
import com.musyn.render.StaffLayout
import com.musyn.render.StaffPaints
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

enum class ExportFormat(val label: String, val description: String, val extension: String, val mime: String) {
    PNG("Imagen (PNG)", "El pentagrama con acordes y letra", "png", "image/png"),
    MUSICXML("MusicXML", "Para MuseScore, Finale, Sibelius, Dorico…", "musicxml", "application/vnd.recordare.musicxml+xml"),
    ABC("ABC", "Notación en texto, editable", "abc", "text/plain"),
    TEXT("Texto", "Acordes y letra por compás", "txt", "text/plain"),
    MIDI("MIDI", "Melodía + acompañamiento", "mid", "audio/midi"),
    JSON("Copia Musyn (JSON)", "Para volver a importarla en Musyn", "json", "application/json"),
}

object ExportManager {

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun fileName(idea: Idea, f: ExportFormat): String {
        val base = idea.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "idea" }.take(60)
        return "$base.${f.extension}"
    }

    fun bytes(context: Context, idea: Idea, f: ExportFormat, solfege: Boolean): ByteArray = when (f) {
        ExportFormat.PNG -> renderPng(context, idea, solfege)
        ExportFormat.MUSICXML -> MusicXml.write(idea).toByteArray()
        ExportFormat.ABC -> Abc.write(idea).toByteArray()
        ExportFormat.TEXT -> PlainText.write(idea, solfege).toByteArray()
        ExportFormat.MIDI -> Sequencer.build(idea, 0)?.midi ?: ByteArray(0)
        ExportFormat.JSON -> json.encodeToString(Idea.serializer(), idea).toByteArray()
    }

    fun renderBitmap(context: Context, idea: Idea, solfege: Boolean, width: Int = 1800): Bitmap {
        val bravura = ResourcesCompat.getFont(context, R.font.bravura) ?: Typeface.DEFAULT
        val sp = width / 62f
        val paints = StaffPaints(bravura, sp)
        val margin = 2.5f * sp
        val shown = com.musyn.model.Transposer.toWritten(idea, idea.view.transposing)
        val layout = StaffLayout.build(shown, width - 2 * margin, paints)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 2.6f * sp; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.4f * sp; color = 0xFF555555.toInt() }
        val header = 6.5f * sp
        val height = (header + layout.height + 2 * margin).toInt()
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val tw = titlePaint.measureText(idea.title)
        c.drawText(idea.title, (width - tw) / 2f, margin + 2.6f * sp, titlePaint)
        val sub = "${KeySig.name(idea.keyFifths, solfege, idea.mode)} · ♩ = ${idea.playback.tempo}" +
            (if (idea.view.transposing != com.musyn.model.TransposingInstrument.CONCERT) " · Partitura en ${idea.view.transposing.label}" else "")
        c.drawText(sub, margin, margin + 5f * sp, subPaint)
        c.save()
        c.translate(margin, margin + header)
        StaffDrawer.draw(c, layout, DrawState())
        c.restore()
        val footer = "Musyn"
        val fw = subPaint.measureText(footer)
        c.drawText(footer, width - margin - fw, height - 0.8f * sp, subPaint)
        return bmp
    }

    private fun renderPng(context: Context, idea: Idea, solfege: Boolean): ByteArray {
        val bmp = renderBitmap(context, idea, solfege)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /** Escribe el archivo en la caché y devuelve una URI compartible. */
    fun cacheFile(context: Context, idea: Idea, f: ExportFormat, solfege: Boolean): Uri {
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, fileName(idea, f))
        file.writeBytes(bytes(context, idea, f, solfege))
        return FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    }

    fun share(context: Context, idea: Idea, f: ExportFormat, uri: Uri, text: String?) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = f.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, idea.title)
            if (text != null) putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Compartir «${idea.title}»"))
    }

    fun saveTo(context: Context, uri: Uri, idea: Idea, f: ExportFormat, solfege: Boolean) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes(context, idea, f, solfege)) }
    }

    /** Importa una idea exportada en JSON. Devuelve la idea con un id nuevo. */
    fun importJson(context: Context, uri: Uri): Idea? = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return null
        val idea = json.decodeFromString(Idea.serializer(), text)
        val now = System.currentTimeMillis()
        idea.copy(id = UUID.randomUUID().toString(), updatedAt = now)
    }.getOrNull()
}
