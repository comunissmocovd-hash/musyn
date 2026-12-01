package com.musyn.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.musyn.model.ChordParser
import com.musyn.model.Clef
import com.musyn.model.Fraction
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.Meter
import com.musyn.model.NoteValue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Pinceles del pentagrama. sp = espacio entre líneas en píxeles. */
class StaffPaints(bravura: Typeface, val sp: Float) {
    val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bravura; textSize = 4f * sp; color = Color.BLACK }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.13f * sp; color = Color.BLACK; style = Paint.Style.STROKE }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    val chord = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.6f * sp; typeface = Typeface.DEFAULT_BOLD }
    val lyric = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.45f * sp; color = Color.BLACK }
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.4f * sp; typeface = Typeface.DEFAULT_BOLD }
    val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.1f * sp; color = 0xFF777777.toInt() }
    val tuplet = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 1.35f * sp; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC); color = Color.BLACK
    }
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
    var stemUp = true
    var beamGroup = -1
    val headX: Float get() = colStart + lead
}

class Barline(val x: Float, val overflow: Boolean)

class BeamGroup(val indices: List<Int>, val up: Boolean)

class TupletGroup(val indices: List<Int>, val label: String)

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
    val firstMeasure: Int,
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
    val beams: List<BeamGroup>,
    val tuplets: List<TupletGroup>,
    val overflowMeasures: List<Int>,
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

    /** Desplazamiento vertical para que el índice dado quede visible. */
    fun yOf(index: Int): Float {
        if (boxes.isEmpty()) return 0f
        val b = boxes.getOrNull(index) ?: boxes.last()
        return systems[b.system].top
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
            class MeasureInfo(val number: Int) { val events = mutableListOf<Int>(); var overflow = false }
            val measures = mutableListOf<MeasureInfo>()
            var cur = MeasureInfo(0)
            var t = Fraction.ZERO
            var measureEnd = measureLen
            val accState = HashMap<Int, Int>()
            val boxes = ArrayList<EventBox>(events.size)

            for ((i, e) in events.withIndex()) {
                if (t >= measureEnd) {
                    measures.add(cur)
                    val idx = (t / measureLen).floor()
                    cur = MeasureInfo(idx.toInt())
                    measureEnd = measureLen * (idx + 1)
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
                    val prev = events.getOrNull(i - 1)
                    val tiedFromPrev = prev != null && prev.tieToNext && prev.pitch == p
                    if (p.alter != current && !tiedFromPrev) accidental = p.alter
                    accState[p.diatonicIndex] = p.alter
                }
                val accW = if (accidental != null) paints.width(Smufl.accidental(accidental)) + 0.3f * sp else 0f
                val dotW = if (e.dots > 0) 0.4f * sp + e.dots * 0.55f * sp else 0f
                val q = dur.toDouble() * 4.0
                val rhythmic = sp * (1.7f + 1.5f * sqrt(q).toFloat()) + accW + dotW + if (e.value.flags > 0) 0.4f * sp else 0f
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

            // 4) Barras de corchea (antes de la extensión vertical, porque cambian las plicas)
            val keys = Meter.beamKeys(idea)
            val beams = mutableListOf<BeamGroup>()
            run {
                val measureOf = IntArray(events.size)
                measures.forEachIndexed { mi, m -> m.events.forEach { measureOf[it] = mi } }
                val sysOfMeasure = IntArray(measures.size)
                systemsMeasures.forEachIndexed { si, ms -> ms.forEach { sysOfMeasure[it] = si } }
                var i = 0
                while (i < events.size) {
                    val k = keys[i]
                    if (k == null) { i++; continue }
                    var j = i
                    while (j + 1 < events.size && keys[j + 1] == k &&
                        sysOfMeasure[measureOf[j + 1]] == sysOfMeasure[measureOf[i]]
                    ) j++
                    if (j > i) {
                        val idx = (i..j).toList()
                        val poss = idx.mapNotNull { boxes[it].staffPos }
                        val up = (poss.max() - 4) <= (4 - poss.min())
                        val g = BeamGroup(idx, up)
                        idx.forEach { boxes[it].beamGroup = beams.size; boxes[it].stemUp = up }
                        beams.add(g)
                    }
                    i = j + 1
                }
            }
            for (b in boxes) if (b.beamGroup < 0) b.stemUp = (b.staffPos ?: 0) < 4

            // grupos irregulares
            val tuplets = mutableListOf<TupletGroup>()
            run {
                var i = 0
                while (i < events.size) {
                    val tr = events[i].tuplet
                    if (tr == null) { i++; continue }
                    var j = i
                    while (j + 1 < events.size && events[j + 1].tuplet?.id == tr.id) j++
                    tuplets.add(TupletGroup((i..j).toList(), tr.label()))
                    i = j + 1
                }
            }

            // 5) Posiciones horizontal y vertical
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
                val justify = !last || sum > avail * 0.65f
                val extra = if (justify && sum < avail && nCols > 0) (avail - sum) / nCols else 0f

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
                        if (last && mi == mIdx.last()) x += 0.6f * sp
                    }
                    bars.add(Barline(min(x, right), m.overflow))
                }
                if (eventStart == Int.MAX_VALUE) { eventStart = 0; eventEnd = 0 }

                // extensión vertical
                var topPos = 8
                var botPos = 0
                var hasChords = false
                var hasLyrics = false
                var hasTuplets = false
                for (i in eventStart until eventEnd) {
                    val b = boxes[i]
                    val e = events[i]
                    b.staffPos?.let { p ->
                        val stem = if (e.value == NoteValue.WHOLE) 1 else 7 + max(0, e.value.flags - 1) * 2
                        topPos = max(topPos, if (b.stemUp) p + stem else p + 1)
                        botPos = min(botPos, if (b.stemUp) p - 1 else p - stem)
                    }
                    if (e.chord != null) hasChords = true
                    if (!e.lyric.isNullOrEmpty()) hasLyrics = true
                    if (e.tuplet != null) hasTuplets = true
                }
                if (hasTuplets) topPos += 4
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
                    SystemBox(
                        si, y, bottom, staffTop, sp, chordBaseline, lyricBaseline, left, right, headerEnd, first,
                        eventStart, eventEnd, bars, measures[mIdx.first()].number,
                    )
                )
                y = bottom + 0.8f * sp
            }
            val overflow = measures.filter { it.overflow }.map { it.number + 1 }
            return StaffLayout(idea, paints, width, y + sp, systems, boxes, beams, tuplets, overflow)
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
    val tupletPending: Boolean = false,
)

object StaffDrawer {
    private const val SELECTED = 0xFF1E63E9.toInt()
    private const val PLAYING = 0xFFF57C00.toInt()
    private const val CHORD = 0xFF283593.toInt()
    private const val ERROR = 0xFFD32F2F.toInt()
    private const val CURSOR = 0xFF1E63E9.toInt()

    private fun colorFor(i: Int, state: DrawState) = when (i) {
        state.playing -> PLAYING
        state.selected -> SELECTED
        else -> Color.BLACK
    }

    fun draw(canvas: Canvas, layout: StaffLayout, state: DrawState) {
        val paints = layout.paints
        val sp = paints.sp
        val idea = layout.idea
        val g = paints.glyph
        val line = paints.line
        val stemEnds = HashMap<Int, Float>()

        for (sys in layout.systems) {
            // líneas
            line.color = Color.BLACK
            line.strokeWidth = 0.13f * sp
            val isLastSystem = sys.index == layout.systems.size - 1
            val staffEnd = if (isLastSystem) (sys.barlines.lastOrNull()?.x ?: sys.x1) else sys.x1
            for (l in 0..4) {
                val ly = sys.staffTop + l * sp
                canvas.drawLine(sys.x0, ly, staffEnd, ly, line)
            }
            // número de compás
            if (sys.index > 0) {
                canvas.drawText((sys.firstMeasure + 1).toString(), sys.x0, sys.staffTop - 0.8f * sp, paints.small)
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
                val nw = digitsWidth(idea.timeNum.toString(), g)
                val dw = digitsWidth(idea.timeDen.toString(), g)
                val w = max(nw, dw)
                drawDigits(canvas, idea.timeNum.toString(), tx + (w - nw) / 2, sys.y(6), g)
                drawDigits(canvas, idea.timeDen.toString(), tx + (w - dw) / 2, sys.y(2), g)
            }
            // barras de compás
            for ((bi, b) in sys.barlines.withIndex()) {
                val isFinal = sys.index == layout.systems.size - 1 && bi == sys.barlines.size - 1
                line.color = if (b.overflow) ERROR else Color.BLACK
                if (isFinal) {
                    // doble barra final (fina + gruesa)
                    line.strokeWidth = 0.16f * sp
                    canvas.drawLine(b.x - 0.75f * sp, sys.staffTop, b.x - 0.75f * sp, sys.staffBottom, line)
                    line.strokeWidth = 0.5f * sp
                    canvas.drawLine(b.x - 0.25f * sp, sys.staffTop, b.x - 0.25f * sp, sys.staffBottom, line)
                } else {
                    line.strokeWidth = if (b.overflow) 0.3f * sp else 0.16f * sp
                    canvas.drawLine(b.x, sys.staffTop, b.x, sys.staffBottom, line)
                }
            }
            // eventos
            for (i in sys.eventStart until sys.eventEnd) {
                drawEvent(canvas, layout, sys, i, state, stemEnds)
            }
        }

        // barras de corchea
        for (bg in layout.beams) drawBeam(canvas, layout, bg, state, stemEnds)
        // ligaduras
        drawTies(canvas, layout, state)
        // grupos irregulares
        for (tg in layout.tuplets) drawTuplet(canvas, layout, tg, stemEnds)

        // cursor
        state.cursor?.let { k ->
            val (sys, x) = layout.cursorX(k)
            line.color = if (state.tupletPending) PLAYING else CURSOR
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

    private fun digitsWidth(s: String, g: Paint) = s.sumOf { g.measureText(Smufl.timeDigit(it - '0')).toDouble() }.toFloat()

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

    private fun drawEvent(canvas: Canvas, layout: StaffLayout, sys: SystemBox, i: Int, state: DrawState, stemEnds: HashMap<Int, Float>) {
        val paints = layout.paints
        val sp = paints.sp
        val g = paints.glyph
        val line = paints.line
        val e = layout.idea.events[i]
        val b = layout.boxes[i]
        val color = colorFor(i, state)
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
            stemEnds[i] = sys.y(8)
        } else {
            val y = sys.y(pos)
            line.strokeWidth = 0.16f * sp
            drawLedgers(canvas, sys, pos, hx, headW, line, sp)
            b.accidental?.let { canvas.drawText(Smufl.accidental(it), hx - b.lead + 0.05f * sp, y, g) }
            canvas.drawText(headGlyph, hx, y, g)

            if (e.value == NoteValue.WHOLE) {
                stemEnds[i] = y - 0.6f * sp
            } else if (b.beamGroup < 0) {
                val up = b.stemUp
                val len = 3.5f * sp + max(0, e.value.flags - 1) * 0.6f * sp
                val stemW = 0.12f * sp
                line.strokeWidth = stemW
                if (up) {
                    val sx = hx + headW - stemW / 2
                    val end = min(y - len, sys.y(4))
                    canvas.drawLine(sx, y - 0.17f * sp, sx, end, line)
                    Smufl.flag(e.value.flags, true)?.let { canvas.drawText(it, sx - stemW / 2, end, g) }
                    stemEnds[i] = end
                } else {
                    val sx = hx + stemW / 2
                    val end = max(y + len, sys.y(4))
                    canvas.drawLine(sx, y + 0.17f * sp, sx, end, line)
                    Smufl.flag(e.value.flags, false)?.let { canvas.drawText(it, sx - stemW / 2, end, g) }
                    stemEnds[i] = y - 0.8f * sp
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

    private fun drawBeam(canvas: Canvas, layout: StaffLayout, bg: BeamGroup, state: DrawState, stemEnds: HashMap<Int, Float>) {
        val paints = layout.paints
        val sp = paints.sp
        val events = layout.idea.events
        val first = layout.boxes[bg.indices.first()]
        val sys = layout.systems[first.system]
        val up = bg.up
        val stemW = 0.12f * sp
        val headW = paints.headW

        val xs = bg.indices.map { i -> val b = layout.boxes[i]; if (up) b.headX + headW - stemW / 2 else b.headX + stemW / 2 }
        val ys = bg.indices.map { i -> sys.y(layout.boxes[i].staffPos ?: 4) }
        val maxFlags = bg.indices.maxOf { events[it].value.flags }
        val dir = if (up) -1f else 1f
        val baseLen = 3.5f * sp + (maxFlags - 1) * 0.5f * sp
        val minLen = 2.8f * sp + (maxFlags - 1) * 0.75f * sp

        val x0 = xs.first()
        val x1 = xs.last()
        val dx = max(1f, x1 - x0)
        val e0 = ys.first() + dir * baseLen
        val e1 = ys.last() + dir * baseLen
        val maxRise = min(1.0f * sp, dx * 0.2f)
        val slope = ((e1 - e0).coerceIn(-maxRise, maxRise)) / dx
        var offset = e0
        // garantizar plica mínima en todas las notas
        for (k in xs.indices) {
            val lineY = offset + slope * (xs[k] - x0)
            val need = ys[k] + dir * minLen
            if (up && lineY > need) offset -= (lineY - need)
            if (!up && lineY < need) offset += (need - lineY)
        }
        // plicas que lleguen al menos a la línea central
        val mid = sys.y(4)
        for (k in xs.indices) {
            val lineY = offset + slope * (xs[k] - x0)
            if (up && lineY > mid) offset -= (lineY - mid)
            if (!up && lineY < mid) offset += (mid - lineY)
        }
        fun lineAt(x: Float) = offset + slope * (x - x0)

        val line = paints.line
        val fill = paints.fill
        val groupColor = bg.indices.map { colorFor(it, state) }.firstOrNull { it != Color.BLACK } ?: Color.BLACK
        line.strokeWidth = stemW
        for (k in xs.indices) {
            line.color = colorFor(bg.indices[k], state)
            val yStart = ys[k] + (if (up) -0.17f else 0.17f) * sp
            val yEnd = lineAt(xs[k])
            canvas.drawLine(xs[k], yStart, xs[k], yEnd, line)
            stemEnds[bg.indices[k]] = if (up) yEnd else ys[k] - 0.8f * sp
        }

        fill.color = groupColor
        val thick = 0.5f * sp
        val gapL = 0.75f * sp
        fun beamSeg(xa: Float, xb: Float, level: Int) {
            val shift = -dir * level * gapL
            val ya = lineAt(xa) + shift
            val yb = lineAt(xb) + shift
            val th = -dir * thick
            val path = Path()
            path.moveTo(xa - stemW / 2, ya)
            path.lineTo(xb + stemW / 2, yb)
            path.lineTo(xb + stemW / 2, yb + th)
            path.lineTo(xa - stemW / 2, ya + th)
            path.close()
            canvas.drawPath(path, fill)
        }
        beamSeg(x0, x1, 0)
        for (level in 1 until maxFlags) {
            val n = bg.indices.size
            var k = 0
            while (k < n) {
                if (events[bg.indices[k]].value.flags <= level) { k++; continue }
                var j = k
                while (j + 1 < n && events[bg.indices[j + 1]].value.flags > level) j++
                if (j > k) {
                    beamSeg(xs[k], xs[j], level)
                } else {
                    val stub = 1.1f * sp
                    if (k == n - 1 || (k > 0 && k == n - 1)) beamSeg(xs[k] - stub, xs[k], level)
                    else if (k == 0) beamSeg(xs[k], xs[k] + stub, level)
                    else beamSeg(xs[k] - stub, xs[k], level)
                }
                k = j + 1
            }
        }
    }

    private fun drawTies(canvas: Canvas, layout: StaffLayout, state: DrawState) {
        val paints = layout.paints
        val sp = paints.sp
        val events = layout.idea.events
        val fill = paints.fill
        for ((i, e) in events.withIndex()) {
            if (!e.tieToNext || e.pitch == null) continue
            val next = events.getOrNull(i + 1)
            val b = layout.boxes[i]
            val sys = layout.systems[b.system]
            val pos = b.staffPos ?: continue
            val below = b.stemUp
            val dir = if (below) 1f else -1f
            val headW = paints.width(Smufl.head(e.value))
            val y = sys.y(pos) + dir * 0.55f * sp
            fill.color = colorFor(i, state)
            val xStart = b.headX + headW * 0.85f
            if (next == null || next.pitch?.midi != e.pitch.midi) {
                // ligadura "suelta": arco corto
                tieArc(canvas, xStart, xStart + 1.8f * sp, y, dir, sp, fill)
                continue
            }
            val nb = layout.boxes[i + 1]
            if (nb.system == b.system) {
                tieArc(canvas, xStart, nb.headX + headW * 0.15f, y, dir, sp, fill)
            } else {
                tieArc(canvas, xStart, sys.x1 - 0.2f * sp, y, dir, sp, fill)
                val ns = layout.systems[nb.system]
                val ny = ns.y(nb.staffPos ?: pos) + dir * 0.55f * sp
                tieArc(canvas, ns.headerEnd, nb.headX + headW * 0.15f, ny, dir, sp, fill)
            }
        }
    }

    private fun tieArc(canvas: Canvas, xa: Float, xb: Float, y: Float, dir: Float, sp: Float, fill: Paint) {
        if (xb <= xa) return
        val mid = (xa + xb) / 2
        val h = min(1.3f * sp, 0.12f * (xb - xa) + 0.45f * sp)
        val path = Path()
        path.moveTo(xa, y)
        path.quadTo(mid, y + dir * h * 2f, xb, y)
        path.quadTo(mid, y + dir * (h * 2f - 0.35f * sp), xa, y)
        path.close()
        canvas.drawPath(path, fill)
    }

    private fun drawTuplet(canvas: Canvas, layout: StaffLayout, tg: TupletGroup, stemEnds: HashMap<Int, Float>) {
        val paints = layout.paints
        val sp = paints.sp
        // dibujar por tramos de sistema
        val bySystem = tg.indices.groupBy { layout.boxes[it].system }
        var firstSeg = true
        for ((si, idx) in bySystem) {
            val sys = layout.systems[si]
            val xa = layout.boxes[idx.first()].headX - 0.2f * sp
            val xb = layout.boxes[idx.last()].headX + paints.headW + 0.2f * sp
            val top = idx.minOf { stemEnds[it] ?: sys.staffTop }
            val y = min(top, sys.staffTop) - 1.1f * sp
            val allBeamed = idx.all { layout.boxes[it].beamGroup >= 0 } &&
                idx.map { layout.boxes[it].beamGroup }.distinct().size == 1 && idx.size == tg.indices.size &&
                layout.boxes[idx.first()].stemUp
            val text = if (firstSeg) tg.label else ""
            val tp = paints.tuplet
            val tw = tp.measureText(text)
            val cx = (xa + xb) / 2
            if (text.isNotEmpty()) canvas.drawText(text, cx - tw / 2, y + 0.45f * sp, tp)
            if (!allBeamed) {
                val line = paints.line
                line.color = Color.BLACK
                line.strokeWidth = 0.1f * sp
                val gap = if (text.isNotEmpty()) tw / 2 + 0.3f * sp else 0f
                canvas.drawLine(xa, y, cx - gap, y, line)
                canvas.drawLine(cx + gap, y, xb, y, line)
                canvas.drawLine(xa, y, xa, y + 0.6f * sp, line)
                canvas.drawLine(xb, y, xb, y + 0.6f * sp, line)
            }
            firstSeg = false
        }
    }
}
