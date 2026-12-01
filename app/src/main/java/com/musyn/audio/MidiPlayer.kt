package com.musyn.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import java.io.File
import java.io.FileInputStream

/**
 * Reproduce MIDI con el sintetizador integrado de Android (Sonivox) a través de MediaPlayer.
 * Cada reproducción escribe un archivo temporal en la caché.
 */
class MidiPlayer(private val context: Context, private val name: String) {

    private var player: MediaPlayer? = null
    private var counter = 0

    val isPlaying: Boolean get() = runCatching { player?.isPlaying == true }.getOrDefault(false)

    fun play(bytes: ByteArray, onComplete: () -> Unit = {}): Boolean {
        stop()
        return try {
            counter = (counter + 1) % 4
            val file = File(context.cacheDir, "${name}_$counter.mid")
            file.writeBytes(bytes)
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            FileInputStream(file).use { mp.setDataSource(it.fd) }
            mp.setOnCompletionListener {
                stop()
                onComplete()
            }
            mp.prepare()
            mp.start()
            player = mp
            Log.i("Musyn", "MIDI $name ok (${bytes.size} bytes, ${mp.duration} ms)")
            true
        } catch (e: Exception) {
            Log.e("Musyn", "MIDI $name falló", e)
            stop()
            false
        }
    }

    fun positionMs(): Long = runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)

    fun stop() {
        val p = player ?: return
        player = null
        runCatching { if (p.isPlaying) p.stop() }
        runCatching { p.release() }
    }
}
