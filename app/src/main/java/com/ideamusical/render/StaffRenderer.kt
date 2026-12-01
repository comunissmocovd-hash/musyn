package com.ideamusical.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.ideamusical.model.ChordParser
import com.ideamusical.model.Clef
import com.ideamusical.model.Fraction
import com.ideamusical.model.Idea
import com.ideamusical.model.KeySig
import com.ideamusical.model.NoteValue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Pinceles del pentagrama. sp = espacio entre líneas en píxeles. */
class StaffPaints(bravura: Typeface, val sp: Float) {
    val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bravura; textSize = 4f * sp; color = Color.BLACK }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.13f * sp; color = Color.BLACK; style = Paint.Style.STROKE }
    val chord = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.6f * sp; typeface = Typeface.DEFAULT_BOLD }
    val lyric = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.45f * sp; color = Color.BLACK }
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.4f * sp; typeface = Typeface.DEFAULT_BOLD }
    val headW: Float = glyph.measureText(Smufl.HEAD_BLACK)
    fun width(glyphStr: String) = glyph.measureText(glyphStr)
}

class EventBox(
    val index: Int,
    val staffPos: Int?,          // posición en el pentagrama (0 = 1ª línea), null si es silencio
    val accidental: Int?,        // alteración a dibujar (0 = becuadro), null si no hace falta
    val lead: Float,             // distancia desde el inicio de la columna hasta la cabeza
    val baseWidth: Float,
) {
    var system = 0
    var colStart = 0f
    var colWidth = 0f
    val headX: Float get() = colStart + lead
}

class Barline(val x: Float, val overflow: Boolean)

class SystemBox(
    val index: Int,
    val top: Float,
    val bottom: Float,
    val staffTop: Float,
    val sp: Float,
    val chordBaseline: Float,
    val lyricBaseline: Float,
    val x0: Float,
    val x1: Float,
    val headerEnd: Float,
    val showTime: Boolean,
    val eventStart: Int,
    val eventEnd: Int,
    val barlines: List<Barline>,
) {
    val staffBottom: Float get() = staffTop + 4 * sp
    fun y(pos: Int): Float = staffBottom - pos * sp / 2f
}

class StaffLayout(
    val idea: Idea,
    val paints: StaffPaints,
    val width: Float,
    val height: Float,
    val systems: List<SystemBox>,
    val boxes: List<EventBox>,
) {
    private val sp = paints.sp

    fun cursorX(k: Int): Pair<SystemBox, Float> {
        if (boxes.isEmpty()) return systems[0] to systems[0].headerEnd + 0.6f * sp
        if (k < boxes.size) {
            val b = boxes[k]
            return systems[b.system] to b.colStart + 0.1f * sp
        }
        val last = boxes.last()
        return systems[last.system] to min(last.colStart + last.colWidth, systems[last.system].x1 - 0.3f * sp)
    }

    fun systemNear(y: Float): SystemBox? =
        systems.filter { y >= it.staffTop - 5 * sp && y <= it.staffBottom + 5 * sp }
            .minByOrNull { abs((it.staffTop + 2 * sp) - y) }

    fun staffPosAt(system: SystemBox, y: Float): Int =
        Math.round((system.staffBottom - y) / (sp / 2f)).coerceIn(-8, 16)

    /** Nota/silencio bajo el dedo (misma columna y cerca de la cabeza). */
    fun hitEvent(x: Float, y: Float): Int? {
        val sys = systemNear(y) ?: return null
        for (i in sys.eventStart until sys.eventEnd) {
            val b = boxes[i]
            if (x < b.colStart || x > b.colStart + b.colWidth) continue
            val ny = if (b.staffPos != null) sys.y(b.staffPos) else sys.y(4)
            if (abs(ny - y) <= 1.6f * sp) return i
        }
        return null
    }

    /** Índice de inserción para un toque en la posición x de un sistema. */
    fun insertionIndex(sys: SystemBox, x: Float): Int {
        for (i in sys.eventStart until sys.eventEnd) {
            val b = boxes[i]
            if (b.headX + paints.headW / 2 > x) return i
        }
        return sys.eventEnd
    }

    companion object {
        private val sharpPos = intArrayOf(8, 5, 9, 6, 3, 7, 4)
        private val flatPos = intArrayOf(4, 7, 3, 6, 2, 5, 1)

        fun keyPositions(fifths: Int, clef: Clef): List<Int> {
            val shift = if (clef == Clef.BASS) -2 else 0
            return if (fifths >= 0) sharpPos.take(fifths).map { it + shift }
            else flatPos.take(-fifths).map { it + shift }
        }

        fun lyricText(l: String?) = l?.removeSuffix("-") ?: ""

        fun build(idea: Idea, width: Float, paints: StaffPaints): StaffLayout {
            val sp = paints.sp
            val events = idea.events
            val measureLen = idea.measureLength
            val bottomRef = idea.clef.bottomLineDiatonic

            // 1) Columnas y compases
            class MeasureInfo { val events = mutableListOf<Int>(); var overflow = false }
            val measures = mutableListOf<MeasureInfo>()
            var cur = MeasureInfo()
            var t = Fraction.ZERO
            var measureEnd = measureLen
            val accState = HashMap<Int, Int>()
            val boxes = ArrayList<EventBox>(events.size)

            for ((i, e) in events.withIndex()) {
                if (t >= measureEnd) {
                    measures.add(cur)
                    cur = MeasureInfo()
                    measureEnd = measureLen * ((t / measureLen).floor() + 1)
                    accState.clear()
                }
                val dur = e.duration()
                if (t + dur > measureEnd) cur.overflow = true

                var accidental: Int? = null
                var staffPos: Int? = null
                val p = e.pitch
                if (p != null) {
                    staffPos = p.diatonicIndex - bottomRef
                    val current = accState[p.diatonicIndex] ?: KeySig.alterFor(p.step, idea.keyFifths)
                    if (p.alter != current) accidental = p.alter
                    accState[p.diatonicIndex] = p.alter
                }
                val accW = if (accidental != null) paints.width(Smufl.accidental(accidental)) + 0.3f * sp else 0f
                val dotW = if (e.dots > 0) 0.4f * sp + e.dots * 0.55f * sp else 0f
                val q = dur.toDouble() * 4.0
                val rhythmic = sp * (1.8f + 1.5f * sqrt(q).toFloat()) + accW + dotW
                val lyricW = paints.lyric.measureText(lyricText(e.lyric)) + 0.8f * sp
                val chordW = if (e.chord != null) paints.chord.measureText(e.chord.text) + 0.6f * sp else 0f
                val lead = accW + 0.25f * sp
                val lyricNeed = if (lyricW > 0.8f * sp) lyricW + max(0f, lead - lyricW / 2f) else 0f
                boxes.add(EventBox(i, staffPos, accidental, lead, max(rhythmic, max(lyricNeed, chordW))))
                cur.events.add(i)
                t += dur
            }
            if (cur.events.isNotEmpty() || measures.isEmpty()) measures.add(cur)

            fun measureWidth(m: MeasureInfo): Float =
                if (m.events.isEmpty()) 8f * sp else m.events.sumOf { boxes[it].baseWidth.toDouble() }.toFloat() + 1.0f * sp + 0.5f * sp

            // 2) Cabecera (clave, armadura, compás)
            val left = 0.5f * sp
            val right = width - 0.5f * sp
            val clefW = 3.6f * sp
            val keyCount = abs(idea.keyFifths)
            val keyW = if (keyCount > 0) keyCount * 1.1f * sp + 0.5f * sp else 0f
            val numW = idea.timeNum.toString().sumOf { paints.width(Smufl.timeDigit(it - '0')).toDouble() }.toFloat()
            val denW = idea.timeDen.toString().sumOf { paints.width(Smufl.timeDigit(it - '0')).toDouble() }.toFloat()
            val timeW = max(numW, denW) + 1.0f * sp
            fun headerW(first: Boolean) = clefW + keyW + if (first) timeW else 0f

            // 3) Reparto de compases en sistemas (líneas)
            val systemsMeasures = mutableListOf<MutableList<Int>>()
            var used = 0f
            for ((mi, m) in measures.withIndex()) {
                val w = measureWidth(m)
                if (systemsMeasures.isEmpty()) {
                    systemsMeasures.add(mutableListOf())
                    used = 0f
                } else {
                    val avail = right - left - headerW(systemsMeasures.size == 1)
                    if (used > 0f && used + w > avail) {
                        systemsMeasures.add(mutableListOf())
                        used = 0f
                    }
                }
                systemsMeasures.last().add(mi)
                used += w
            }

            // 4) Posiciones horizontal y vertical
            val systems = mutableListOf<SystemBox>()
            var y = 0.4f * sp
            for ((si, mIdx) in systemsMeasures.withIndex()) {
                val first = si == 0
                val last = si == systemsMeasures.size - 1
                val headerEnd = left + headerW(first)
                val avail = right - headerEnd
                val sum = mIdx.sumOf { measureWidth(measures[it]).toDouble() }.toFloat()
                val nCols = mIdx.sumOf { measures[it].events.size }
                val shrink = if (sum > avail) avail / sum else 1f
                val extra = if (!last && sum < avail && nCols > 0) (avail - sum) / nCols else 0f

                var x = headerEnd
                val bars = mutableListOf<Barline>()
                var eventStart = Int.MAX_VALUE
                var eventEnd = 0
                for (mi in mIdx) {
                    val m = measures[mi]
                    if (m.events.isEmpty()) {
                        x += if (last) 8f * sp * shrink else avail
                    } else {
                        x += 1.0f * sp * shrink
                        for (ei in m.events) {
                            val b = boxes[ei]
                            b.system = si
                            b.colStart = x
                            b.colWidth = b.baseWidth * shrink + extra
                            x += b.colWidth
                            eventStart = min(eventStart, ei)
                            eventEnd = max(eventEnd, ei + 1)
                        }
                        x += 0.5f * sp * shrink
                    }
                    bars.add(Barline(min(x, right), m.overflow))
                }
                if (eventStart == Int.MAX_VALUE) { eventStart = 0; eventEnd = 0 }

                // extensión vertical
                var topPos = 8
                var botPos = 0
                var hasChords = false
                var hasLyrics = false
                for (i in eventStart until eventEnd) {
                    val b = boxes[i]
                    val e = events[i]
                    b.staffPos?.let { p ->
                        val stemUp = p < 4
                        val stem = if (e.value == NoteValue.WHOLE) 1 else 7 + max(0, e.value.flags - 1)
                        topPos = max(topPos, if (stemUp) p + stem else p + 1)
                        botPos = min(botPos, if (stemUp) p - 1 else p - stem)
                    }
                    if (e.chord != null) hasChords = true
                    if (!e.lyric.isNullOrEmpty()) hasLyrics = true
                }
                val above = max(0, topPos - 8) * sp / 2f
                val below = max(0, -botPos) * sp / 2f
                val chordH = if (hasChords) 2.4f * sp else 1.2f * sp
                val lyricH = if (hasLyrics) 2.6f * sp else 1.0f * sp
                val staffTop = y + chordH + above + 0.8f * sp
                val chordBaseline = staffTop - above - 0.9f * sp
                val staffBottom = staffTop + 4 * sp
                val lyricBaseline = staffBottom + below + 2.2f * sp
                val bottom = staffBottom + below + lyricH + 0.6f * sp
                systems.add(
                    SystemBox(si, y, bottom, staffTop, sp, chordBaseline, lyricBaseline, left, right, headerEnd, first, eventStart, eventEnd, bars)
                )
                y = bottom + 0.8f * sp
            }
            return StaffLayout(idea, paints, width, y + sp, systems, boxes)
        }
    }
}

/** Estado visual que no forma parte de la partitura. */
data class DrawState(
    val selected: Int? = null,
    val playing: Int? = null,
    val cursor: Int? = null,
    val ghostSystem: Int? = null,
    val ghostPos: Int = 0,
    val ghostX: Float = 0f,
    val ghostLabel: String = "",
)

object StaffDrawer {
    private const val SELECTED = 0xFF1E63E9.toInt()
    private const val PLAYING = 0xFFF57C00.toInt()
    private const val CHORD = 0xFF283593.toInt()
    private const val ERROR = 0xFFD32F2F.toInt()
    private const val CURSOR = 0xFF1E63E9.toInt()

    fun draw(canvas: Canvas, layout: StaffLayout, state: DrawState) {
        val paints = layout.paints
        val sp = paints.sp
        val idea = layout.idea
        val g = paints.glyph
        val line = paints.line

        for (sys in layout.systems) {
            // líneas
            line.color = Color.BLACK
            line.strokeWidth = 0.13f * sp
            for (l in 0..4) {
                val ly = sys.staffTop + l * sp
                canvas.drawLine(sys.x0, ly, sys.x1, ly, line)
            }
            // clave
            g.color = Color.BLACK
            if (idea.clef == Clef.TREBLE) canvas.drawText(Smufl.G_CLEF, sys.x0 + 0.5f * sp, sys.y(2), g)
            else canvas.drawText(Smufl.F_CLEF, sys.x0 + 0.5f * sp, sys.y(6), g)
            // armadura
            var kx = sys.x0 + 3.6f * sp
            val accGlyph = if (idea.keyFifths > 0) Smufl.SHARP else Smufl.FLAT
            for (p in StaffLayout.keyPositions(idea.keyFifths, idea.clef)) {
                canvas.drawText(accGlyph, kx, sys.y(p), g)
                kx += 1.1f * sp
            }
            // compás
            if (sys.showTime) {
                val tx = kx + if (idea.keyFifths != 0) 0.5f * sp else 0f
                drawDigits(canvas, idea.timeNum.toString(), tx, sys.y(6), g)
                drawDigits(canvas, idea.timeDen.toString(), tx, sys.y(2), g)
            }
            // barras de compás
            for ((bi, b) in sys.barlines.withIndex()) {
                val isFinal = sys.index == layout.systems.size - 1 && bi == sys.barlines.size - 1
                line.color = if (b.overflow) ERROR else Color.BLACK
                line.strokeWidth = if (b.overflow) 0.3f * sp else 0.16f * sp
                canvas.drawLine(b.x, sys.staffTop, b.x, sys.staffBottom, line)
                if (isFinal && !b.overflow && b.x > sys.x1 - 0.6f * sp) {
                    line.strokeWidth = 0.5f * sp
                    canvas.drawLine(b.x - 0.25f * sp, sys.staffTop, b.x - 0.25f * sp, sys.staffBottom, line)
                }
            }
            // eventos
            for (i in sys.eventStart until sys.eventEnd) {
                drawEvent(canvas, layout, sys, i, state)
            }
        }

        // cursor
        state.cursor?.let { k ->
            val (sys, x) = layout.cursorX(k)
            line.color = CURSOR
            line.alpha = 170
            line.strokeWidth = 0.22f * sp
            canvas.drawLine(x, sys.staffTop - 1.2f * sp, x, sys.staffBottom + 1.2f * sp, line)
            line.alpha = 255
        }

        // nota fantasma mientras se arrastra el dedo
        state.ghostSystem?.let { si ->
            val sys = layout.systems.getOrNull(si) ?: return@let
            val x = state.ghostX - paints.headW / 2
            val y = sys.y(state.ghostPos)
            line.color = SELECTED
            line.strokeWidth = 0.16f * sp
            drawLedgers(canvas, sys, state.ghostPos, x, paints.headW, line, sp)
            g.color = SELECTED
            g.alpha = 150
            canvas.drawText(Smufl.HEAD_BLACK, x, y, g)
            g.alpha = 255
            val lbl = paints.label
            lbl.color = SELECTED
            val tw = lbl.measureText(state.ghostLabel)
            canvas.drawText(state.ghostLabel, (state.ghostX - tw / 2).coerceIn(0f, layout.width - tw), min(y, sys.staffTop) - 1.8f * sp, lbl)
        }
    }

    private fun drawDigits(canvas: Canvas, s: String, x: Float, y: Float, g: Paint) {
        var cx = x
        for (c in s) {
            val d = Smufl.timeDigit(c - '0')
            canvas.drawText(d, cx, y, g)
            cx += g.measureText(d)
        }
    }

    private fun drawLedgers(canvas: Canvas, sys: SystemBox, pos: Int, headX: Float, headW: Float, line: Paint, sp: Float) {
        val ext = 0.4f * sp
        if (pos <= -2) {
            var q = -2
            while (q >= pos) { canvas.drawLine(headX - ext, sys.y(q), headX + headW + ext, sys.y(q), line); q -= 2 }
        }
        if (pos >= 10) {
            var q = 10
            while (q <= pos) { canvas.drawLine(headX - ext, sys.y(q), headX + headW + ext, sys.y(q), line); q += 2 }
        }
    }

    private fun drawEvent(canvas: Canvas, layout: StaffLayout, sys: SystemBox, i: Int, state: DrawState) {
        val paints = layout.paints
        val sp = paints.sp
        val g = paints.glyph
        val line = paints.line
        val e = layout.idea.events[i]
        val b = layout.boxes[i]
        val color = when (i) {
            state.playing -> PLAYING
            state.selected -> SELECTED
            else -> Color.BLACK
        }
        g.color = color
        line.color = color

        val pos = b.staffPos
        val headGlyph = Smufl.head(e.value)
        val headW = paints.width(headGlyph)
        val hx = b.headX

        if (pos == null) {
            val rest = Smufl.rest(e.value)
            val ry = if (e.value == NoteValue.WHOLE) sys.y(6) else sys.y(4)
            canvas.drawText(rest, hx, ry, g)
            var dx = hx + paints.width(rest) + 0.35f * sp
            repeat(e.dots) { canvas.drawText(Smufl.DOT, dx, sys.y(5), g); dx += 0.55f * sp }
        } else {
            val y = sys.y(pos)
            line.strokeWidth = 0.16f * sp
            drawLedgers(canvas, sys, pos, hx, headW, line, sp)
            b.accidental?.let { canvas.drawText(Smufl.accidental(it), hx - b.lead + 0.05f * sp, y, g) }
            canvas.drawText(headGlyph, hx, y, g)

            if (e.value != NoteValue.WHOLE) {
                val up = pos < 4
                val len = 3.5f * sp + max(0, e.value.flags - 1) * 0.6f * sp
                val stemW = 0.12f * sp
                line.strokeWidth = stemW
                if (up) {
                    val sx = hx + headW - stemW / 2
                    val end = min(y - len, sys.y(4))
                    canvas.drawLine(sx, y - 0.17f * sp, sx, end, line)
                    Smufl.flag(e.value.flags, true)?.let { canvas.drawText(it, sx - stemW / 2, end, g) }
                } else {
                    val sx = hx + stemW / 2
                    val end = max(y + len, sys.y(4))
                    canvas.drawLine(sx, y + 0.17f * sp, sx, end, line)
                    Smufl.flag(e.value.flags, false)?.let { canvas.drawText(it, sx - stemW / 2, end, g) }
                }
            }
            val dotY = if (pos % 2 == 0) y - sp / 2 else y
            var dx = hx + headW + 0.35f * sp
            repeat(e.dots) { canvas.drawText(Smufl.DOT, dx, dotY, g); dx += 0.55f * sp }
        }

        // acorde encima
        e.chord?.let { c ->
            val cp = paints.chord
            cp.color = if (ChordParser.parse(c.text) == null) ERROR else if (color == Color.BLACK) CHORD else color
            canvas.drawText(c.text, hx - 0.1f * sp, sys.chordBaseline, cp)
        }
        // letra debajo
        val text = StaffLayout.lyricText(e.lyric)
        if (text.isNotEmpty()) {
            val lp = paints.lyric
            lp.color = color
            val tw = lp.measureText(text)
            val cx = hx + headW / 2
            canvas.drawText(text, cx - tw / 2, sys.lyricBaseline, lp)
            if (e.lyric!!.endsWith("-")) {
                val next = layout.boxes.getOrNull(i + 1)
                val hyX = if (next != null && next.system == sys.index) {
                    (cx + tw / 2 + next.headX + headW / 2) / 2
                } else cx + tw / 2 + 0.6f * sp
                canvas.drawText("-", hyX - lp.measureText("-") / 2, sys.lyricBaseline, lp)
            }
        }
    }
}
