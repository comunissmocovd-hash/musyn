package com.ideamusical.audio

import java.io.ByteArrayOutputStream

/** Escritor mínimo de archivos MIDI estándar (formato 0, una pista). */
class MidiWriter(private val ppq: Int) {

    private class Ev(val tick: Long, val order: Int, val bytes: ByteArray)

    private val events = mutableListOf<Ev>()

    fun tempo(tick: Long, bpmQuarter: Int) {
        val us = 60_000_000 / bpmQuarter.coerceIn(10, 400)
        events.add(Ev(tick, 0, byteArrayOf(0xFF.toByte(), 0x51, 0x03, (us shr 16).toByte(), (us shr 8).toByte(), us.toByte())))
    }

    fun program(tick: Long, ch: Int, program: Int) {
        events.add(Ev(tick, 0, byteArrayOf((0xC0 or ch).toByte(), program.toByte())))
    }

    fun controller(tick: Long, ch: Int, cc: Int, value: Int) {
        events.add(Ev(tick, 0, byteArrayOf((0xB0 or ch).toByte(), cc.toByte(), value.coerceIn(0, 127).toByte())))
    }

    fun note(ch: Int, key: Int, velocity: Int, on: Long, off: Long) {
        if (key !in 0..127) return
        val end = maxOf(off, on + 1)
        events.add(Ev(on, 2, byteArrayOf((0x90 or ch).toByte(), key.toByte(), velocity.coerceIn(1, 127).toByte())))
        events.add(Ev(end, 1, byteArrayOf((0x80 or ch).toByte(), key.toByte(), 0)))
    }

    fun toBytes(endTick: Long): ByteArray {
        val track = ByteArrayOutputStream()
        var last = 0L
        for (e in events.sortedWith(compareBy<Ev>({ it.tick }, { it.order }))) {
            writeVlq(track, e.tick - last)
            track.write(e.bytes)
            last = e.tick
        }
        writeVlq(track, maxOf(0L, endTick - last))
        track.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))
        val trackBytes = track.toByteArray()

        val out = ByteArrayOutputStream()
        out.write("MThd".toByteArray())
        out.write(int32(6))
        out.write(byteArrayOf(0, 0, 0, 1, (ppq shr 8).toByte(), ppq.toByte()))
        out.write("MTrk".toByteArray())
        out.write(int32(trackBytes.size))
        out.write(trackBytes)
        return out.toByteArray()
    }

    private fun int32(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    private fun writeVlq(out: ByteArrayOutputStream, value: Long) {
        var v = value
        val buf = ArrayList<Int>()
        buf.add((v and 0x7F).toInt())
        v = v shr 7
        while (v > 0) {
            buf.add(((v and 0x7F) or 0x80).toInt())
            v = v shr 7
        }
        for (i in buf.indices.reversed()) out.write(buf[i])
    }
}
