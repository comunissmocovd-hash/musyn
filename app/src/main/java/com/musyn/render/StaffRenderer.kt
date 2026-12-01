package com.musyn.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.musyn.model.Articulation
import com.musyn.model.Bar
import com.musyn.model.Bars
import com.musyn.model.ChordParser
import com.musyn.model.Clef
import com.musyn.model.DiagramType
import com.musyn.model.Diagrams
import com.musyn.model.Fraction
import com.musyn.model.Harmony
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.Meter
import com.musyn.model.NoteValue
import com.musyn.model.ParsedChord
import com.musyn.model.Ranges
import com.musyn.model.TimeSig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Pinceles del pentagrama. sp = espacio entre líneas en píxeles. */
class StaffPaints(val bravura: Typeface, val sp: Float) {
    val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bravura; textSize = 4f * sp; color = Color.BLACK }
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.13f * sp; color = Color.BLACK; style = Paint.Style.STROKE }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
    val chord = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.6f * sp; typeface = Typeface.DEFAULT_BOLD }
    val lyric = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.45f * sp; color = Color.BLACK }
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.4f * sp; typeface = Typeface.DEFAULT_BOLD }
    val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.1f * sp; color = 0xFF777777.toInt() }
    val analysis = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.15f * sp; color = 0xFF6D4C41.toInt(); typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL) }
    val italic = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.3f * sp; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC); color = Color.BLACK }
    val note = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.2f * sp; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC); color = 0xFF455A64.toInt() }
    val section = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 1.35f * sp; typeface = Typeface.DEFAULT_BOLD; color = Color.WHITE }
    val tuplet = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 1.35f * sp; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC); color = Color.BLACK
    }
    val headW: Float = glyph.measureText(Smufl.HEAD_BLACK)
    fun width(glyphStr: String) = glyph.measureText(glyphStr)
}

/** Una cabeza de nota dentro de un evento. */
class Head(val pos: Int, val midi: Int, val accidental: Int?) {
    var xShift = 0f
    var accX = 0f
}

class EventBox(
    val staff: Int,
    val index: Int,
    val heads: List<Head>,       // de grave a agudo; vacío si es silencio
) {
    var column = 0
    var system = 0
    var colStart = 0f
    var colWidth = 0f
    var lead = 0f
    var stemUp = true
    var beamGroup = -1
    val staffPos: Int? get() = if (heads.isEmpty()) null else heads.first().pos
    val topPos: Int get() = heads.maxOfOrNull { it.pos } ?: 4
    val bottomPos: Int get() = heads.minOfOrNull { it.pos } ?: 4
    val headX: Float get() = colStart + lead
}

class Column(val t: Fraction, val bar: Int) {
    val boxes = mutableListOf<EventBox>()
    var width = 0f
    var lead = 0f
    var x = 0f
    var timeSigBefore: TimeSig? = null
}

class Barline(val x: Float, val overflow: Boolean)

class BeamGroup(val staff: Int, val indices: List<Int>, val up: Boolean)

class TupletGroup(val staff: Int, val indices: List<Int>, val label: String)

class SystemBox(
    val index: Int,
    val top: Float,
    val bottom: Float,
    val staffTops: FloatArray,
    val sp: Float,
    val markBaseline: Float,
    val chordBaseline: Float,
    val diagramTop: Float,
    val analysisBaseline: Float,
    val voltaY: Float,
    val dynBaselines: FloatArray,
    val lyricBaseline: Float,
    val x0: Float,
    val x1: Float,
    val headerEnd: Float,
    val showTime: Boolean,
    val eventStart: IntArray,
    val eventEnd: IntArray,
    val barlines: List<Barline>,
    val firstMeasure: Int,
    val bars: List<Int>,
) {
    val staffTop: Float get() = staffTops[0]
    val staffBottom: Float get() = staffTops[0] + 4 * sp
    fun staffBottom(s: Int) = staffTops[s] + 4 * sp
    fun y(pos: Int, staff: Int = 0): Float = staffTops[staff] + 4 * sp - pos * sp / 2f
    val lastStaffBottom: Float get() = staffTops.last() + 4 * sp
}

class StaffLayout(
    val idea: Idea,
    val paints: StaffPaints,
    val width: Float,
    val height: Float,
    val systems: List<SystemBox>,
    val boxes: List<List<EventBox>>,
    val columns: List<Column>,
    val beams: List<BeamGroup>,
    val tuplets: List<TupletGroup>,
    val overflowMeasures: List<Int>,
    val bars: Bars,
    val active: List<List<ParsedChord?>>,
    val analysis: Map<Int, Harmony.Analysis?>,
) {
    private val sp = paints.sp

    fun box(staff: Int, i: Int): EventBox? = boxes.getOrNull(staff)?.getOrNull(i)

    fun cursorX(staff: Int, k: Int): Pair<SystemBox, Float> {
        val list = boxes.getOrNull(staff) ?: emptyList()
        if (list.isEmpty()) return systems[0] to systems[0].headerEnd + 0.6f * sp
        if (k < list.size) {
            val b = list[k]
            return systems[b.system] to b.colStart + 0.1f * sp
        }
        val last = list.last()
        return systems[last.system] to min(last.colStart + last.colWidth, systems[last.system].x1 - 0.3f * sp)
    }

    fun systemNear(y: Float): SystemBox? =
        systems.filter { y >= it.staffTop - 5 * sp && y <= it.lastStaffBottom + 5 * sp }
            .minByOrNull { s -> s.staffTops.minOf { abs((it + 2 * sp) - y) } }

    /** Pentagrama más cercano a y dentro de un sistema. */
    fun staffNear(sys: SystemBox, y: Float): Int =
        sys.staffTops.indices.minByOrNull { abs(sys.staffTops[it] + 2 * sp - y) } ?: 0

    fun staffPosAt(system: SystemBox, staff: Int, y: Float): Int =
        Math.round((system.staffBottom(staff) - y) / (sp / 2f)).coerceIn(-8, 16)

    /** Evento bajo el dedo: (pentagrama, índice). */
    fun hitEvent(x: Float, y: Float): Pair<Int, Int>? {
        val sys = systemNear(y) ?: return null
        val s = staffNear(sys, y)
        val list = boxes.getOrNull(s) ?: return null
        for (i in sys.eventStart[s] until sys.eventEnd[s]) {
            val b = list[i]
            if (x < b.colStart || x > b.colStart + b.colWidth) continue
            val top = if (b.heads.isEmpty()) sys.y(6, s) else sys.y(b.topPos, s)
            val bottom = if (b.heads.isEmpty()) sys.y(2, s) else sys.y(b.bottomPos, s)
            if (y >= top - 1.4f * sp && y <= bottom + 1.4f * sp) return s to i
        }
        return null
    }

    /** ¿El toque cae en la columna del evento (aunque no sobre la cabeza)? */
    fun columnHit(x: Float, staff: Int, index: Int): Boolean {
        val b = box(staff, index) ?: return false
        return x >= b.colStart && x <= b.colStart + b.colWidth
    }

    fun insertionIndex(sys: SystemBox, staff: Int, x: Float): Int {
        val list = boxes.getOrNull(staff) ?: return 0
        for (i in sys.eventStart[staff] until sys.eventEnd[staff]) {
            val b = list[i]
            if (b.headX + paints.headW / 2 > x) return i
        }
        if (sys.eventEnd[staff] > sys.eventStart[staff]) return sys.eventEnd[staff]
        val before = list.indexOfLast { it.system < sys.index }
        return before + 1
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

        fun clefOf(idea: Idea, staff: Int) = if (staff == 0) idea.clef else Clef.BASS

        fun digitsWidth(s: String, g: Paint) = s.sumOf { g.measureText(Smufl.timeDigit(it - '0')).toDouble() }.toFloat()

        /** ¿Hay una casilla abierta (empezada antes) al comenzar este evento? */
        private fun openVolta(idea: Idea, index: Int): Boolean {
            val ev = idea.events
            for (k in index - 1 downTo 0) {
                val m = ev.getOrNull(k)?.marks ?: continue
                if (m.repeatEnd) return false
                if (m.volta != null) return true
            }
            return false
        }

        fun build(idea: Idea, width: Float, paints: StaffPaints): StaffLayout {
            val sp = paints.sp
            val nStaves = idea.staffCount
            val bars = Bars.of(idea)
            val diag = idea.view.diagrams

            // 1) Cajas de eventos con cabezas y alteraciones
            val boxes = (0 until nStaves).map { s ->
                val list = idea.staff(s)
                val on = Idea.onsetsOf(list)
                val bottomRef = clefOf(idea, s).bottomLineDiatonic
                val accState = HashMap<Int, Int>()
                var curBar = -1
                list.mapIndexed { i, e ->
                    val bar = bars.at(on[i]).index
                    if (bar != curBar) { accState.clear(); curBar = bar }
                    val prev = list.getOrNull(i - 1)
                    val heads = e.pitches.map { p ->
                        val current = accState[p.diatonicIndex] ?: KeySig.alterFor(p.step, idea.keyFifths)
                        val tiedFromPrev = prev != null && prev.tieToNext && prev.pitches.any { it == p }
                        val acc = if (p.alter != current && !tiedFromPrev) p.alter else null
                        accState[p.diatonicIndex] = p.alter
                        Head(p.diatonicIndex - bottomRef, p.midi, acc)
                    }
                    EventBox(s, i, heads)
                }
            }

            // 2) Columnas (instantes comunes a los dos pentagramas)
            val colMap = sortedMapOf<Fraction, Column>()
            for (s in 0 until nStaves) {
                val on = Idea.onsetsOf(idea.staff(s))
                for ((i, b) in boxes[s].withIndex()) {
                    val col = colMap.getOrPut(on[i]) { Column(on[i], bars.at(on[i]).index) }
                    col.boxes.add(b)
                }
            }
            val columns = colMap.values.toMutableList()
            columns.forEachIndexed { ci, c -> c.boxes.forEach { it.column = ci } }
            run {
                val on0 = idea.onsets()
                idea.events.forEachIndexed { i, e ->
                    e.marks?.timeSig?.let { ts -> if (on0[i] > Fraction.ZERO) colMap[on0[i]]?.timeSigBefore = ts }
                }
            }
            val total = idea.totalLength()

            // dirección de plica provisional
            for (s in 0 until nStaves) for (b in boxes[s]) {
                if (b.heads.isNotEmpty()) {
                    val far = if ((b.topPos - 4) > (4 - b.bottomPos)) b.topPos else b.bottomPos
                    b.stemUp = far < 4
                }
            }

            // 3) Barras de corchea
            val beams = mutableListOf<BeamGroup>()
            for (s in 0 until nStaves) {
                val keys = Meter.beamKeys(idea, s)
                val list = boxes[s]
                var i = 0
                while (i < list.size) {
                    val k = keys[i]
                    if (k == null) { i++; continue }
                    var j = i
                    while (j + 1 < list.size && keys[j + 1] == k) j++
                    if (j > i) {
                        val idx = (i..j).toList()
                        val top = idx.maxOf { list[it].topPos }
                        val bot = idx.minOf { list[it].bottomPos }
                        val up = (top - 4) <= (4 - bot)
                        idx.forEach { list[it].beamGroup = beams.size; list[it].stemUp = up }
                        beams.add(BeamGroup(s, idx, up))
                    }
                    i = j + 1
                }
            }
            // cabezas a distancia de segunda
            for (s in 0 until nStaves) for (b in boxes[s]) {
                if (b.heads.size < 2) continue
                val ordered = if (b.stemUp) b.heads else b.heads.reversed()
                var prevShifted = false
                for (k in 1 until ordered.size) {
                    if (abs(ordered[k].pos - ordered[k - 1].pos) == 1 && !prevShifted) {
                        ordered[k].xShift = if (b.stemUp) paints.headW * 0.92f else -paints.headW * 0.92f
                        prevShifted = true
                    } else prevShifted = false
                }
            }
            // alteraciones apiladas
            val accW = paints.width(Smufl.SHARP) + 0.15f * sp
            for (s in 0 until nStaves) for (b in boxes[s]) {
                val withAcc = b.heads.filter { it.accidental != null }.sortedByDescending { it.pos }
                val levels = mutableListOf<Int>()
                val leftShift = if (b.heads.any { it.xShift < 0 }) paints.headW else 0f
                for (h in withAcc) {
                    var lv = levels.indexOfFirst { it - h.pos >= 6 }
                    if (lv < 0) { levels.add(h.pos); lv = levels.size - 1 } else levels[lv] = h.pos
                    h.accX = -(lv + 1) * accW - 0.1f * sp - leftShift
                }
            }

            // grupos irregulares
            val tuplets = mutableListOf<TupletGroup>()
            for (s in 0 until nStaves) {
                val list = idea.staff(s)
                var i = 0
                while (i < list.size) {
                    val tr = list[i].tuplet
                    if (tr == null) { i++; continue }
                    var j = i
                    while (j + 1 < list.size && list[j + 1].tuplet?.id == tr.id) j++
                    tuplets.add(TupletGroup(s, (i..j).toList(), tr.label()))
                    i = j + 1
                }
            }

            // 4) Anchura de las columnas
            fun timeSigW(ts: TimeSig) =
                max(digitsWidth(ts.num.toString(), paints.glyph), digitsWidth(ts.den.toString(), paints.glyph)) + 0.8f * sp
            for ((ci, c) in columns.withIndex()) {
                val nextCol = columns.getOrNull(ci + 1)
                val nextT = if (nextCol != null && nextCol.bar == c.bar) nextCol.t else bars.at(c.t).end
                val gap = Fraction.max(Fraction.of(1, 64), nextT - c.t)
                val minDur = c.boxes.minOf { idea.staff(it.staff)[it.index].duration() }
                val q = Fraction.min(gap, minDur).toDouble() * 4.0
                val base = sp * (1.7f + 1.5f * sqrt(q).toFloat())
                var lead = 0f
                var w = base
                for (b in c.boxes) {
                    val e = idea.staff(b.staff)[b.index]
                    val accLeft = -(b.heads.minOfOrNull { it.accX } ?: 0f)
                    lead = max(lead, accLeft + 0.25f * sp)
                    val shiftRight = if (b.heads.any { it.xShift > 0 }) paints.headW else 0f
                    val dotW = if (e.dots > 0) 0.4f * sp + e.dots * 0.55f * sp else 0f
                    val flagW = if (e.value.flags > 0 && b.beamGroup < 0 && b.stemUp) 0.6f * sp else 0f
                    w = max(w, base + shiftRight + dotW + flagW)
                    if (b.staff == 0) {
                        val lw = paints.lyric.measureText(lyricText(e.lyric))
                        if (lw > 0) w = max(w, lw + 0.8f * sp)
                        e.chord?.let { ch ->
                            w = max(w, paints.chord.measureText(ch.text) + 0.7f * sp)
                            if (diag != DiagramType.NONE) w = max(w, 5.2f * sp)
                        }
                    } else e.chord?.let { ch -> w = max(w, paints.chord.measureText(ch.text) + 0.7f * sp) }
                    e.marks?.text?.let { w = max(w, min(paints.note.measureText(it) * 0.6f, 14f * sp)) }
                    if (e.dynamic != null) w = max(w, 2.6f * sp)
                }
                c.timeSigBefore?.let { lead += timeSigW(it) }
                if (c.boxes.any { idea.staff(it.staff)[it.index].marks?.repeatStart == true }) lead += 1.2f * sp
                c.lead = lead
                c.width = w + lead
            }

            // 5) Compases y sistemas
            class BarInfo(val bar: Bar) { val cols = mutableListOf<Int>(); var overflow = false }
            val lastBarIndex = if (total > Fraction.ZERO) bars.at(total - Fraction.of(1, 1024)).index else 0
            val barInfos = (0..max(lastBarIndex, 0)).map { k -> BarInfo(bars.list.getOrNull(k) ?: bars.at(bars.list.last().end)) }
            columns.forEachIndexed { ci, c -> barInfos.getOrNull(c.bar)?.cols?.add(ci) }
            for (s in 0 until nStaves) {
                val list = idea.staff(s)
                val on = Idea.onsetsOf(list)
                list.forEachIndexed { i, e ->
                    val bar = bars.at(on[i])
                    if (on[i] + e.duration() > bar.end) barInfos.getOrNull(bar.index)?.overflow = true
                }
            }
            fun barWidth(b: BarInfo) = if (b.cols.isEmpty()) 8f * sp else b.cols.sumOf { columns[it].width.toDouble() }.toFloat() + 1.5f * sp

            val left = if (nStaves > 1) 1.6f * sp else 0.5f * sp
            val right = width - 0.5f * sp
            val clefW = 3.6f * sp + if (nStaves > 1) 0.4f * sp else 0f
            val keyCount = abs(idea.keyFifths)
            val keyW = if (keyCount > 0) keyCount * 1.1f * sp + 0.5f * sp else 0f
            val firstSig = bars.list.firstOrNull()?.sig ?: idea.timeSig
            val timeW = timeSigW(firstSig) + 0.2f * sp
            fun headerW(first: Boolean) = clefW + keyW + if (first) timeW else 0f

            val sysBars = mutableListOf<MutableList<Int>>()
            var used = 0f
            for ((bi, b) in barInfos.withIndex()) {
                val w = barWidth(b)
                if (sysBars.isEmpty()) { sysBars.add(mutableListOf()); used = 0f } else {
                    val avail = right - left - headerW(sysBars.size == 1)
                    if (used > 0f && used + w > avail) { sysBars.add(mutableListOf()); used = 0f }
                }
                sysBars.last().add(bi)
                used += w
            }

            val systems = mutableListOf<SystemBox>()
            var y = 0.4f * sp
            for ((si, bIdx) in sysBars.withIndex()) {
                val first = si == 0
                val last = si == sysBars.size - 1
                val headerEnd = left + headerW(first)
                val avail = right - headerEnd
                val sum = bIdx.sumOf { barWidth(barInfos[it]).toDouble() }.toFloat()
                val nCols = bIdx.sumOf { barInfos[it].cols.size }
                val shrink = if (sum > avail) avail / sum else 1f
                val justify = !last || sum > avail * 0.65f
                val extra = if (justify && sum < avail && nCols > 0) (avail - sum) / nCols else 0f
                var x = headerEnd
                val bls = mutableListOf<Barline>()
                val evStart = IntArray(nStaves) { Int.MAX_VALUE }
                val evEnd = IntArray(nStaves) { 0 }
                for (bi in bIdx) {
                    val b = barInfos[bi]
                    if (b.cols.isEmpty()) {
                        x += 8f * sp * shrink
                    } else {
                        x += 1.0f * sp * shrink
                        for (ci in b.cols) {
                            val c = columns[ci]
                            c.x = x
                            val cw = c.width * shrink + extra
                            for (bx in c.boxes) {
                                bx.system = si
                                bx.colStart = x
                                bx.colWidth = cw
                                bx.lead = c.lead * shrink
                                evStart[bx.staff] = min(evStart[bx.staff], bx.index)
                                evEnd[bx.staff] = max(evEnd[bx.staff], bx.index + 1)
                            }
                            x += cw
                        }
                        x += 0.5f * sp * shrink
                    }
                    if (last && bi == bIdx.last()) x += 0.6f * sp
                    bls.add(Barline(min(x, right), b.overflow))
                }
                for (s in 0 until nStaves) if (evStart[s] == Int.MAX_VALUE) {
                    // sin eventos en este pentagrama: rango vacío situado tras los anteriores
                    val before = boxes[s].indexOfLast { it.system < si } + 1
                    evStart[s] = before; evEnd[s] = before
                }

                // extensión vertical por pentagrama
                val tops = IntArray(nStaves) { 8 }
                val bots = IntArray(nStaves) { 0 }
                var hasChords = false
                var hasLyrics = false
                var hasMarks = false
                var hasVolta = false
                val hasDyn = BooleanArray(nStaves)
                var hasTuplets = false
                for (s in 0 until nStaves) {
                    for (i in evStart[s] until evEnd[s]) {
                        val bx = boxes[s][i]
                        val e = idea.staff(s)[i]
                        if (bx.heads.isNotEmpty()) {
                            val stem = if (e.value == NoteValue.WHOLE) 1 else 7 + max(0, e.value.flags - 1) * 2
                            tops[s] = max(tops[s], if (bx.stemUp) bx.topPos + stem else bx.topPos + 2)
                            bots[s] = min(bots[s], if (bx.stemUp) bx.bottomPos - 2 else bx.bottomPos - stem)
                        }
                        if (e.articulations.isNotEmpty()) {
                            tops[s] = max(tops[s], bx.topPos + 4)
                            bots[s] = min(bots[s], bx.bottomPos - 4)
                        }
                        if (Articulation.FERMATA in e.articulations) tops[s] = max(tops[s], 12)
                        if (e.chord != null && s == 0) hasChords = true
                        if (e.chord != null && s == 1) tops[1] = max(tops[1], 13)
                        if (s == 0 && !e.lyric.isNullOrEmpty()) hasLyrics = true
                        if (e.dynamic != null || e.hairpin != null) hasDyn[s] = true
                        if (e.tuplet != null && s == 0) hasTuplets = true
                        if (e.slurToNext) { tops[s] = max(tops[s], bx.topPos + 4); bots[s] = min(bots[s], bx.bottomPos - 4) }
                        val m = e.marks
                        if (m != null && s == 0) {
                            if (m.section != null || m.rehearsal != null || m.text != null || m.tempo != null || m.tempoMark != null ||
                                m.segno || m.coda || m.toCoda || m.fine || m.jump != null) hasMarks = true
                            if (m.volta != null) hasVolta = true
                        }
                    }
                }
                if (hasTuplets) tops[0] += 4
                if (!hasVolta && openVolta(idea, evStart[0])) hasVolta = true
                fun aboveExt(s: Int) = max(0, tops[s] - 8) * sp / 2f
                fun belowExt(s: Int) = max(0, -bots[s]) * sp / 2f

                val markH = if (hasMarks) 2.4f * sp else 0f
                val diagramH = if (hasChords && diag != DiagramType.NONE) (if (diag == DiagramType.PIANO) 3.0f * sp else 5.6f * sp) else 0f
                val chordH = if (hasChords) 2.2f * sp else 0.8f * sp
                val analysisH = if (hasChords && idea.view.showAnalysis) 1.5f * sp else 0f
                val voltaH = if (hasVolta) 1.8f * sp else 0f
                var cy = y + markH
                val markBaseline = y + markH - 0.6f * sp
                val diagramTop = cy
                cy += diagramH
                val chordBaseline = cy + 1.6f * sp
                cy += chordH
                val analysisBaseline = cy + 1.0f * sp
                cy += analysisH
                val voltaY = cy + 0.6f * sp
                cy += voltaH
                val staffTops = FloatArray(nStaves)
                val dynBase = FloatArray(nStaves)
                staffTops[0] = cy + aboveExt(0) + 0.4f * sp
                var after = staffTops[0] + 4 * sp + belowExt(0)
                dynBase[0] = after + 1.8f * sp
                if (hasDyn[0]) after += 2.2f * sp
                val lyricBaseline = after + 1.8f * sp
                if (hasLyrics) after += 2.6f * sp
                for (s in 1 until nStaves) {
                    staffTops[s] = after + 1.2f * sp + aboveExt(s)
                    after = staffTops[s] + 4 * sp + belowExt(s)
                    dynBase[s] = after + 1.8f * sp
                    if (hasDyn[s]) after += 2.2f * sp
                }
                val bottom = after + 1.0f * sp
                systems.add(
                    SystemBox(
                        si, y, bottom, staffTops, sp, markBaseline, chordBaseline, diagramTop, analysisBaseline, voltaY,
                        dynBase, lyricBaseline, left, right, headerEnd, first, evStart, evEnd, bls,
                        barInfos[bIdx.first()].bar.number, bIdx,
                    )
                )
                y = bottom + 0.6f * sp
            }
            val overflow = barInfos.filter { it.overflow }.map { it.bar.number }
            val active = (0 until nStaves).map { Harmony.activeChords(idea, it) }
            val analysis = HashMap<Int, Harmony.Analysis?>()
            if (idea.view.showAnalysis) {
                idea.events.forEachIndexed { i, e ->
                    e.chord?.let { c -> ChordParser.parse(c.text)?.let { analysis[i] = Harmony.analyze(it, idea.keyFifths, idea.mode) } }
                }
            }
            return StaffLayout(idea, paints, width, y + sp, systems, boxes, columns, beams, tuplets, overflow, bars, active, analysis)
        }
    }
}

/** Estado visual que no forma parte de la partitura. */
data class DrawState(
    val selected: Int? = null,
    val selectedStaff: Int = 0,
    val playing: Int? = null,
    val cursor: Int? = null,
    val cursorStaff: Int = 0,
    val ghostSystem: Int? = null,
    val ghostStaff: Int = 0,
    val ghostPos: Int = 0,
    val ghostX: Float = 0f,
    val ghostLabel: String = "",
    val tupletPending: Boolean = false,
    val rangeFrom: Int? = null,
    val rangeTo: Int? = null,
)

object StaffDrawer {
    private const val SELECTED = 0xFF1E63E9.toInt()
    private const val PLAYING = 0xFFF57C00.toInt()
    private const val CHORD = 0xFF283593.toInt()
    private const val ERROR = 0xFFD32F2F.toInt()
    private const val CURSOR = 0xFF1E63E9.toInt()
    private const val TENSION = 0xFF1565C0.toInt()
    private const val OUTSIDE = 0xFFD84315.toInt()
    private const val RANGE = 0xFF8E24AA.toInt()
    private const val SECTION = 0xFF00897B.toInt()
    private const val RANGE_BG = 0x221E63E9

    private fun colorFor(staff: Int, i: Int, state: DrawState) = when {
        staff == 0 && i == state.playing -> PLAYING
        staff == state.selectedStaff && i == state.selected -> SELECTED
        else -> Color.BLACK
    }

    private fun key(staff: Int, i: Int): Long = (staff.toLong() shl 32) or i.toLong()

    fun draw(canvas: Canvas, layout: StaffLayout, state: DrawState) {
        val paints = layout.paints
        val sp = paints.sp
        val idea = layout.idea
        val g = paints.glyph
        val line = paints.line
        val stemEnds = HashMap<Long, Float>()
        val nStaves = idea.staffCount

        // fondo del rango seleccionado
        val rf = state.rangeFrom
        val rt = state.rangeTo
        if (rf != null && rt != null) {
            val st = state.selectedStaff
            val fill = paints.fill
            fill.color = RANGE_BG
            for (i in min(rf, rt)..max(rf, rt)) {
                val b = layout.box(st, i) ?: continue
                val sys = layout.systems[b.system]
                canvas.drawRect(b.colStart, sys.staffTops[st] - 1.5f * sp, b.colStart + b.colWidth, sys.staffBottom(st) + 1.5f * sp, fill)
            }
        }

        for (sys in layout.systems) {
            val isLastSystem = sys.index == layout.systems.size - 1
            val staffEnd = if (isLastSystem) (sys.barlines.lastOrNull()?.x ?: sys.x1) else sys.x1
            line.color = Color.BLACK
            line.strokeWidth = 0.13f * sp
            for (s in 0 until nStaves) for (l in 0..4) {
                val ly = sys.staffTops[s] + l * sp
                canvas.drawLine(sys.x0, ly, staffEnd, ly, line)
            }
            if (nStaves > 1) {
                line.strokeWidth = 0.16f * sp
                canvas.drawLine(sys.x0, sys.staffTops[0], sys.x0, sys.lastStaffBottom, line)
                val h = sys.lastStaffBottom - sys.staffTops[0]
                val bp = Paint(g).apply { textSize = h; color = Color.BLACK }
                canvas.drawText(Smufl.BRACE, sys.x0 - bp.measureText(Smufl.BRACE) - 0.1f * sp, sys.lastStaffBottom, bp)
            }
            if (sys.index > 0 && sys.firstMeasure > 0) {
                canvas.drawText(sys.firstMeasure.toString(), sys.x0, sys.staffTop - 0.8f * sp, paints.small)
            }
            val clefX = sys.x0 + 0.5f * sp
            g.color = Color.BLACK
            for (s in 0 until nStaves) {
                val clef = StaffLayout.clefOf(idea, s)
                if (clef == Clef.TREBLE) canvas.drawText(Smufl.G_CLEF, clefX, sys.y(2, s), g)
                else canvas.drawText(Smufl.F_CLEF, clefX, sys.y(6, s), g)
                var kx = clefX + 3.1f * sp
                val accGlyph = if (idea.keyFifths > 0) Smufl.SHARP else Smufl.FLAT
                for (p in StaffLayout.keyPositions(idea.keyFifths, clef)) {
                    canvas.drawText(accGlyph, kx, sys.y(p, s), g)
                    kx += 1.1f * sp
                }
                if (sys.showTime) {
                    val sig = layout.bars.list.firstOrNull()?.sig ?: idea.timeSig
                    drawTimeSig(canvas, sig, kx + if (idea.keyFifths != 0) 0.5f * sp else 0f, sys, s, g)
                }
            }
            // barras de compás
            for ((bi, b) in sys.barlines.withIndex()) {
                val isFinal = isLastSystem && bi == sys.barlines.size - 1
                line.color = if (b.overflow) ERROR else Color.BLACK
                val top = sys.staffTop
                val bottom = sys.lastStaffBottom
                if (isFinal) {
                    line.strokeWidth = 0.16f * sp
                    canvas.drawLine(b.x - 0.75f * sp, top, b.x - 0.75f * sp, bottom, line)
                    line.strokeWidth = 0.5f * sp
                    canvas.drawLine(b.x - 0.25f * sp, top, b.x - 0.25f * sp, bottom, line)
                } else {
                    line.strokeWidth = if (b.overflow) 0.3f * sp else 0.16f * sp
                    canvas.drawLine(b.x, top, b.x, bottom, line)
                }
            }
            // eventos
            for (s in 0 until nStaves) {
                for (i in sys.eventStart[s] until sys.eventEnd[s]) drawEvent(canvas, layout, sys, s, i, state, stemEnds)
            }
            // cambios de compás dentro del sistema
            val drawnCols = HashSet<Int>()
            for (s in 0 until nStaves) for (i in sys.eventStart[s] until sys.eventEnd[s]) {
                val b = layout.boxes[s][i]
                val col = layout.columns[b.column]
                val ts = col.timeSigBefore ?: continue
                if (!drawnCols.add(b.column)) continue
                g.color = Color.BLACK
                for (st in 0 until nStaves) drawTimeSig(canvas, ts, b.colStart + 0.2f * sp, sys, st, g)
            }
            drawMarks(canvas, layout, sys)
        }

        for (bg in layout.beams) drawBeam(canvas, layout, bg, state, stemEnds)
        drawTies(canvas, layout, state)
        drawSlurs(canvas, layout)
        for (tg in layout.tuplets) drawTuplet(canvas, layout, tg, stemEnds)
        drawHairpins(canvas, layout)
        drawVoltas(canvas, layout)
        drawRepeats(canvas, layout)

        // cursor
        state.cursor?.let { k ->
            val s = state.cursorStaff.coerceIn(0, nStaves - 1)
            val (sys, x) = layout.cursorX(s, k)
            line.color = if (state.tupletPending) PLAYING else CURSOR
            line.alpha = 170
            line.strokeWidth = 0.22f * sp
            canvas.drawLine(x, sys.staffTops[s] - 1.2f * sp, x, sys.staffBottom(s) + 1.2f * sp, line)
            line.alpha = 255
        }

        // nota fantasma
        state.ghostSystem?.let { si ->
            val sys = layout.systems.getOrNull(si) ?: return@let
            val s = state.ghostStaff.coerceIn(0, nStaves - 1)
            val x = state.ghostX - paints.headW / 2
            val y = sys.y(state.ghostPos, s)
            line.color = SELECTED
            line.strokeWidth = 0.16f * sp
            drawLedgers(canvas, sys, s, state.ghostPos, state.ghostPos, x, paints.headW, line, sp)
            g.color = SELECTED
            g.alpha = 150
            canvas.drawText(Smufl.HEAD_BLACK, x, y, g)
            g.alpha = 255
            val lbl = paints.label
            lbl.color = SELECTED
            val tw = lbl.measureText(state.ghostLabel)
            canvas.drawText(state.ghostLabel, (state.ghostX - tw / 2).coerceIn(0f, max(0f, layout.width - tw)), min(y, sys.staffTops[s]) - 1.8f * sp, lbl)
        }
    }

    private fun drawTimeSig(canvas: Canvas, sig: TimeSig, x: Float, sys: SystemBox, staff: Int, g: Paint) {
        val nw = StaffLayout.digitsWidth(sig.num.toString(), g)
        val dw = StaffLayout.digitsWidth(sig.den.toString(), g)
        val w = max(nw, dw)
        drawDigits(canvas, sig.num.toString(), x + (w - nw) / 2, sys.y(6, staff), g)
        drawDigits(canvas, sig.den.toString(), x + (w - dw) / 2, sys.y(2, staff), g)
    }

    private fun drawDigits(canvas: Canvas, s: String, x: Float, y: Float, g: Paint) {
        var cx = x
        for (c in s) {
            val d = Smufl.timeDigit(c - '0')
            canvas.drawText(d, cx, y, g)
            cx += g.measureText(d)
        }
    }

    private fun drawLedgers(canvas: Canvas, sys: SystemBox, staff: Int, low: Int, high: Int, headX: Float, headW: Float, line: Paint, sp: Float) {
        val ext = 0.4f * sp
        if (low <= -2) {
            var q = -2
            while (q >= low) { canvas.drawLine(headX - ext, sys.y(q, staff), headX + headW + ext, sys.y(q, staff), line); q -= 2 }
        }
        if (high >= 10) {
            var q = 10
            while (q <= high) { canvas.drawLine(headX - ext, sys.y(q, staff), headX + headW + ext, sys.y(q, staff), line); q += 2 }
        }
    }

    private fun drawEvent(canvas: Canvas, layout: StaffLayout, sys: SystemBox, s: Int, i: Int, state: DrawState, stemEnds: HashMap<Long, Float>) {
        val paints = layout.paints
        val sp = paints.sp
        val g = paints.glyph
        val line = paints.line
        val idea = layout.idea
        val e = idea.staff(s)[i]
        val b = layout.boxes[s][i]
        val color = colorFor(s, i, state)
        g.color = color
        line.color = color
        val headGlyph = Smufl.head(e.value)
        val headW = paints.width(headGlyph)
        val hx = b.headX
        val range = Ranges.forStaff(idea, s)
        val chordNow = if (idea.view.colorChordTones) layout.active.getOrNull(s)?.getOrNull(i) else null

        if (b.heads.isEmpty()) {
            val rest = Smufl.rest(e.value)
            val ry = if (e.value == NoteValue.WHOLE) sys.y(6, s) else sys.y(4, s)
            canvas.drawText(rest, hx, ry, g)
            var dx = hx + paints.width(rest) + 0.35f * sp
            repeat(e.dots) { canvas.drawText(Smufl.DOT, dx, sys.y(5, s), g); dx += 0.55f * sp }
            stemEnds[key(s, i)] = sys.y(8, s)
            if (Articulation.FERMATA in e.articulations) {
                val a = Articulation.FERMATA
                canvas.drawText(a.above, hx, sys.staffTops[s] - 0.8f * sp, g)
            }
        } else {
            line.strokeWidth = 0.16f * sp
            drawLedgers(canvas, sys, s, b.bottomPos, b.topPos, hx, headW, line, sp)
            for (h in b.heads) {
                val y = sys.y(h.pos, s)
                var hc = color
                if (color == Color.BLACK) {
                    if (range != null && h.midi !in range) hc = RANGE
                    else if (chordNow != null) {
                        hc = when (Harmony.classify(Math.floorMod(h.midi, 12), chordNow)) {
                            Harmony.ToneKind.CHORD -> Color.BLACK
                            Harmony.ToneKind.TENSION -> TENSION
                            Harmony.ToneKind.OUTSIDE -> OUTSIDE
                        }
                    }
                }
                g.color = hc
                h.accidental?.let { canvas.drawText(Smufl.accidental(it), hx + h.accX, y, g) }
                canvas.drawText(headGlyph, hx + h.xShift, y, g)
            }
            g.color = color
            val topY = sys.y(b.topPos, s)
            val botY = sys.y(b.bottomPos, s)
            if (e.value == NoteValue.WHOLE) {
                stemEnds[key(s, i)] = topY - 0.6f * sp
            } else if (b.beamGroup < 0) {
                val len = 3.5f * sp + max(0, e.value.flags - 1) * 0.6f * sp
                val stemW = 0.12f * sp
                line.strokeWidth = stemW
                if (b.stemUp) {
                    val sx = hx + headW - stemW / 2
                    val end = min(topY - len, sys.y(4, s))
                    canvas.drawLine(sx, botY - 0.17f * sp, sx, end, line)
                    Smufl.flag(e.value.flags, true)?.let { canvas.drawText(it, sx - stemW / 2, end, g) }
                    stemEnds[key(s, i)] = end
                } else {
                    val sx = hx + stemW / 2
                    val end = max(botY + len, sys.y(4, s))
                    canvas.drawLine(sx, topY + 0.17f * sp, sx, end, line)
                    Smufl.flag(e.value.flags, false)?.let { canvas.drawText(it, sx - stemW / 2, end, g) }
                    stemEnds[key(s, i)] = topY - 0.8f * sp
                }
            }
            val maxShift = max(0f, b.heads.maxOf { it.xShift })
            for (h in b.heads) {
                val y = sys.y(h.pos, s)
                val dotY = if (Math.floorMod(h.pos, 2) == 0) y - sp / 2 else y
                var dx = hx + headW + 0.35f * sp + maxShift
                repeat(e.dots) { canvas.drawText(Smufl.DOT, dx, dotY, g); dx += 0.55f * sp }
            }
            // articulaciones
            var artBelow = botY + 1.2f * sp
            var artAbove = topY - 1.0f * sp
            for (a in e.articulations) {
                if (a == Articulation.FERMATA) {
                    val fy = min(stemEnds[key(s, i)] ?: topY, sys.staffTops[s]) - 0.8f * sp
                    canvas.drawText(a.above, hx + headW / 2 - paints.width(a.above) / 2, fy, g)
                    continue
                }
                if (b.stemUp) {
                    val w = paints.width(a.below)
                    canvas.drawText(a.below, hx + headW / 2 - w / 2, artBelow, g); artBelow += 0.9f * sp
                } else {
                    val w = paints.width(a.above)
                    canvas.drawText(a.above, hx + headW / 2 - w / 2, artAbove, g); artAbove -= 0.9f * sp
                }
            }
        }

        // acorde encima (y diagrama y análisis)
        e.chord?.let { c ->
            val cp = paints.chord
            val parsed = ChordParser.parse(c.text)
            cp.color = if (parsed == null) ERROR else if (color == Color.BLACK) CHORD else color
            val cy = if (s == 0) sys.chordBaseline else sys.staffTops[s] - 2.8f * sp
            canvas.drawText(c.text, hx - 0.1f * sp, cy, cp)
            if (s == 0 && parsed != null && !parsed.noChord) {
                if (idea.view.diagrams != DiagramType.NONE) drawDiagram(canvas, paints, idea.view.diagrams, c.text, hx, sys.diagramTop)
                if (idea.view.showAnalysis) layout.analysis[i]?.let { an ->
                    canvas.drawText(an.numeral + (an.function?.let { " $it" } ?: ""), hx - 0.1f * sp, sys.analysisBaseline, paints.analysis)
                }
            }
        }
        // letra
        if (s == 0) {
            val text = StaffLayout.lyricText(e.lyric)
            if (text.isNotEmpty()) {
                val lp = paints.lyric
                lp.color = color
                val tw = lp.measureText(text)
                val cx = hx + headW / 2
                canvas.drawText(text, cx - tw / 2, sys.lyricBaseline, lp)
                if (e.lyric!!.endsWith("-")) {
                    val next = layout.box(0, i + 1)
                    val hyX = if (next != null && next.system == sys.index) (cx + tw / 2 + next.headX + headW / 2) / 2
                    else cx + tw / 2 + 0.6f * sp
                    canvas.drawText("-", hyX - lp.measureText("-") / 2, sys.lyricBaseline, lp)
                }
            }
        }
        // dinámica
        e.dynamic?.let { d ->
            g.color = Color.BLACK
            canvas.drawText(d.glyph, hx - 0.2f * sp, sys.dynBaselines[s], g)
            g.color = color
        }
    }

    private fun drawDiagram(canvas: Canvas, paints: StaffPaints, type: DiagramType, text: String, x: Float, top: Float) {
        val sp = paints.sp
        val line = Paint(paints.line).apply { color = 0xFF37474F.toInt(); strokeWidth = 0.09f * sp }
        val fill = Paint(paints.fill).apply { color = 0xFF37474F.toInt() }
        if (type == DiagramType.PIANO) {
            val (keys, bass) = Diagrams.pianoKeys(text) ?: return
            val kw = 0.6f * sp
            val kh = 2.4f * sp
            val whites = intArrayOf(0, 2, 4, 5, 7, 9, 11)
            for ((k, pc) in whites.withIndex()) {
                val r = RectF(x + k * kw, top + 0.2f * sp, x + (k + 1) * kw, top + 0.2f * sp + kh)
                if (pc in keys) {
                    fill.color = if (pc == bass) 0xFFD84315.toInt() else 0xFF64B5F6.toInt()
                    canvas.drawRect(r, fill)
                }
                canvas.drawRect(r, line)
            }
            val blacks = listOf(1 to 0.7f, 3 to 1.7f, 6 to 3.7f, 8 to 4.7f, 10 to 5.7f)
            for ((pc, pos) in blacks) {
                val r = RectF(x + pos * kw, top + 0.2f * sp, x + (pos + 0.6f) * kw, top + 0.2f * sp + kh * 0.6f)
                fill.color = if (pc in keys) (if (pc == bass) 0xFFD84315.toInt() else 0xFF1E88E5.toInt()) else 0xFF263238.toInt()
                canvas.drawRect(r, fill)
            }
            return
        }
        val f = Diagrams.fingering(text, type) ?: return
        val n = f.frets.size
        val gap = 0.75f * sp
        val fh = 0.9f * sp
        val y0 = top + 1.0f * sp
        val w = gap * (n - 1)
        for (k in 0 until n) canvas.drawLine(x + k * gap, y0, x + k * gap, y0 + 4 * fh, line)
        for (r in 0..4) canvas.drawLine(x, y0 + r * fh, x + w, y0 + r * fh, line)
        if (f.baseFret <= 1) {
            line.strokeWidth = 0.3f * sp
            canvas.drawLine(x, y0, x + w, y0, line)
        } else {
            val p = Paint(paints.small).apply { textSize = 0.9f * sp }
            canvas.drawText("${f.baseFret}", x + w + 0.25f * sp, y0 + 0.8f * fh, p)
        }
        val mark = Paint(paints.small).apply { textSize = 0.85f * sp; color = 0xFF37474F.toInt() }
        for ((k, fret) in f.frets.withIndex()) {
            val sx = x + k * gap
            when {
                fret < 0 -> canvas.drawText("×", sx - mark.measureText("×") / 2, y0 - 0.2f * sp, mark)
                fret == 0 -> canvas.drawText("○", sx - mark.measureText("○") / 2, y0 - 0.2f * sp, mark)
                else -> {
                    val row = fret - (if (f.baseFret <= 1) 1 else f.baseFret)
                    canvas.drawCircle(sx, y0 + (row + 0.5f) * fh, 0.3f * sp, fill)
                }
            }
        }
    }

    private fun drawMarks(canvas: Canvas, layout: StaffLayout, sys: SystemBox) {
        val paints = layout.paints
        val sp = paints.sp
        val idea = layout.idea
        val g = paints.glyph
        g.color = Color.BLACK
        var lastRight = -1f
        for (i in sys.eventStart[0] until sys.eventEnd[0]) {
            val m = idea.events[i].marks ?: continue
            val b = layout.boxes[0][i]
            var x = max(b.colStart, lastRight + 0.4f * sp)
            val y = sys.markBaseline
            m.rehearsal?.let { r ->
                val p = paints.label
                p.color = Color.BLACK
                val w = p.measureText(r)
                val rect = RectF(x, y - 1.3f * sp, x + w + 0.7f * sp, y + 0.4f * sp)
                val stroke = Paint(paints.line).apply { strokeWidth = 0.14f * sp; color = Color.BLACK }
                canvas.drawRect(rect, stroke)
                canvas.drawText(r, x + 0.35f * sp, y, p)
                x = rect.right + 0.5f * sp
            }
            m.section?.let { sec ->
                val p = paints.section
                val w = p.measureText(sec)
                val rect = RectF(x, y - 1.3f * sp, x + w + 0.8f * sp, y + 0.4f * sp)
                val f = Paint(paints.fill).apply { color = SECTION }
                canvas.drawRoundRect(rect, 0.4f * sp, 0.4f * sp, f)
                canvas.drawText(sec, x + 0.4f * sp, y, p)
                x = rect.right + 0.5f * sp
            }
            if (m.segno) { canvas.drawText(Smufl.SEGNO, x, y + 0.2f * sp, Paint(g).apply { textSize = 3f * sp }); x += 1.8f * sp }
            if (m.coda) { canvas.drawText(Smufl.CODA, x, y + 0.2f * sp, Paint(g).apply { textSize = 3f * sp }); x += 2.0f * sp }
            m.tempo?.let { t ->
                val gp = Paint(g).apply { textSize = 2.6f * sp }
                canvas.drawText(Smufl.MET_QUARTER, x, y, gp)
                val txt = " = $t"
                paints.label.color = Color.BLACK
                canvas.drawText(txt, x + gp.measureText(Smufl.MET_QUARTER), y, paints.label)
                x += gp.measureText(Smufl.MET_QUARTER) + paints.label.measureText(txt) + 0.5f * sp
            }
            m.tempoMark?.let { tm ->
                canvas.drawText(tm.label, x, y, paints.italic)
                x += paints.italic.measureText(tm.label) + 0.5f * sp
            }
            m.text?.let { t ->
                val shown = if (t.length > 40) t.take(38) + "…" else t
                canvas.drawText(shown, x, y, paints.note)
                x += paints.note.measureText(shown) + 0.5f * sp
            }
            val endX = b.colStart + b.colWidth
            val endTexts = buildList {
                if (m.toCoda) add("a la Coda")
                if (m.fine) add("Fine")
                m.jump?.let { add(it.label) }
            }
            if (endTexts.isNotEmpty()) {
                val t = endTexts.joinToString("  ")
                val w = paints.italic.measureText(t)
                val tx = max(x, endX - w - (if (m.toCoda) 2.2f * sp else 0f))
                canvas.drawText(t, tx, y, paints.italic)
                if (m.toCoda) canvas.drawText(Smufl.CODA, tx + w + 0.3f * sp, y + 0.2f * sp, Paint(g).apply { textSize = 2.6f * sp })
                x = tx + w + (if (m.toCoda) 2.2f * sp else 0f)
            }
            lastRight = x
        }
    }

    private fun drawBeam(canvas: Canvas, layout: StaffLayout, bg: BeamGroup, state: DrawState, stemEnds: HashMap<Long, Float>) {
        val paints = layout.paints
        val sp = paints.sp
        val s = bg.staff
        val events = layout.idea.staff(s)
        val up = bg.up
        val stemW = 0.12f * sp
        val headW = paints.headW
        val bySystem = bg.indices.groupBy { layout.boxes[s][it].system }
        for ((si, idxs) in bySystem) {
            val sys = layout.systems[si]
            if (idxs.size < 2) {
                val i = idxs.first()
                val b = layout.boxes[s][i]
                val e = events[i]
                val y = sys.y(if (up) b.topPos else b.bottomPos, s)
                val line = paints.line
                line.color = colorFor(s, i, state); line.strokeWidth = stemW
                val sx = if (up) b.headX + headW - stemW / 2 else b.headX + stemW / 2
                val end = if (up) y - 3.5f * sp else y + 3.5f * sp
                canvas.drawLine(sx, if (up) sys.y(b.bottomPos, s) else sys.y(b.topPos, s), sx, end, line)
                Smufl.flag(e.value.flags, up)?.let { paints.glyph.color = line.color; canvas.drawText(it, sx - stemW / 2, end, paints.glyph) }
                stemEnds[key(s, i)] = if (up) end else sys.y(b.topPos, s) - 0.8f * sp
                continue
            }
            val xs = idxs.map { i -> val b = layout.boxes[s][i]; if (up) b.headX + headW - stemW / 2 else b.headX + stemW / 2 }
            val ys = idxs.map { i -> val b = layout.boxes[s][i]; sys.y(if (up) b.topPos else b.bottomPos, s) }
            val far = idxs.map { i -> val b = layout.boxes[s][i]; sys.y(if (up) b.bottomPos else b.topPos, s) }
            val maxFlags = idxs.maxOf { events[it].value.flags }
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
            for (k in xs.indices) {
                val lineY = offset + slope * (xs[k] - x0)
                val need = ys[k] + dir * minLen
                if (up && lineY > need) offset -= (lineY - need)
                if (!up && lineY < need) offset += (need - lineY)
            }
            val mid = sys.y(4, s)
            for (k in xs.indices) {
                val lineY = offset + slope * (xs[k] - x0)
                if (up && lineY > mid) offset -= (lineY - mid)
                if (!up && lineY < mid) offset += (mid - lineY)
            }
            fun lineAt(x: Float) = offset + slope * (x - x0)
            val line = paints.line
            val fill = paints.fill
            val groupColor = idxs.map { colorFor(s, it, state) }.firstOrNull { it != Color.BLACK } ?: Color.BLACK
            line.strokeWidth = stemW
            for (k in xs.indices) {
                line.color = colorFor(s, idxs[k], state)
                val yStart = far[k] + (if (up) -0.17f else 0.17f) * sp
                val yEnd = lineAt(xs[k])
                canvas.drawLine(xs[k], yStart, xs[k], yEnd, line)
                stemEnds[key(s, idxs[k])] = if (up) yEnd else ys[k] - 0.8f * sp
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
                val n = idxs.size
                var k = 0
                while (k < n) {
                    if (events[idxs[k]].value.flags <= level) { k++; continue }
                    var j = k
                    while (j + 1 < n && events[idxs[j + 1]].value.flags > level) j++
                    if (j > k) beamSeg(xs[k], xs[j], level)
                    else {
                        val stub = 1.1f * sp
                        if (k == 0) beamSeg(xs[k], xs[k] + stub, level) else beamSeg(xs[k] - stub, xs[k], level)
                    }
                    k = j + 1
                }
            }
        }
    }

    private fun drawTies(canvas: Canvas, layout: StaffLayout, state: DrawState) {
        val paints = layout.paints
        val sp = paints.sp
        val fill = paints.fill
        for (s in 0 until layout.idea.staffCount) {
            val events = layout.idea.staff(s)
            for ((i, e) in events.withIndex()) {
                if (!e.tieToNext || e.pitch == null) continue
                val next = events.getOrNull(i + 1)
                val b = layout.boxes[s][i]
                val sys = layout.systems[b.system]
                val headW = paints.width(Smufl.head(e.value))
                fill.color = colorFor(s, i, state)
                for ((hi, h) in b.heads.withIndex()) {
                    val below = if (b.heads.size > 1) hi < b.heads.size / 2.0 else b.stemUp
                    val dir = if (below) 1f else -1f
                    val y = sys.y(h.pos, s) + dir * 0.55f * sp
                    val xStart = b.headX + h.xShift + headW * 0.85f
                    val matches = next != null && next.pitches.any { it.midi == h.midi }
                    if (!matches) {
                        if (hi == 0) tieArc(canvas, xStart, xStart + 1.8f * sp, y, dir, sp, fill)
                        continue
                    }
                    val nb = layout.boxes[s][i + 1]
                    val nh = nb.heads.firstOrNull { it.midi == h.midi }
                    val nx = nb.headX + (nh?.xShift ?: 0f) + headW * 0.15f
                    if (nb.system == b.system) tieArc(canvas, xStart, nx, y, dir, sp, fill)
                    else {
                        tieArc(canvas, xStart, sys.x1 - 0.2f * sp, y, dir, sp, fill)
                        val ns = layout.systems[nb.system]
                        tieArc(canvas, ns.headerEnd, nx, ns.y(nh?.pos ?: h.pos, s) + dir * 0.55f * sp, dir, sp, fill)
                    }
                }
            }
        }
    }

    private fun tieArc(canvas: Canvas, xa: Float, xb: Float, y: Float, dir: Float, sp: Float, fill: Paint, maxH: Float = 1.3f) {
        if (xb <= xa) return
        val mid = (xa + xb) / 2
        val h = min(maxH * sp, 0.12f * (xb - xa) + 0.45f * sp)
        val path = Path()
        path.moveTo(xa, y)
        path.quadTo(mid, y + dir * h * 2f, xb, y)
        path.quadTo(mid, y + dir * (h * 2f - 0.35f * sp), xa, y)
        path.close()
        canvas.drawPath(path, fill)
    }

    private fun drawSlurs(canvas: Canvas, layout: StaffLayout) {
        val paints = layout.paints
        val sp = paints.sp
        val fill = paints.fill
        fill.color = Color.BLACK
        for (s in 0 until layout.idea.staffCount) {
            val events = layout.idea.staff(s)
            var i = 0
            while (i < events.size) {
                if (!events[i].slurToNext) { i++; continue }
                var j = i
                while (j < events.size - 1 && events[j].slurToNext) j++
                val bySys = (i..j).groupBy { layout.boxes[s][it].system }
                for ((si, idx) in bySys) {
                    val sys = layout.systems[si]
                    val a = layout.boxes[s][idx.first()]
                    val b = layout.boxes[s][idx.last()]
                    val above = !layout.boxes[s][i].stemUp
                    val dir = if (above) -1f else 1f
                    val extreme = idx.map { k ->
                        val bx = layout.boxes[s][k]
                        sys.y(if (above) bx.topPos else bx.bottomPos, s) + dir * 1.0f * sp
                    }.let { ys -> if (above) ys.min() else ys.max() }
                    val xa = a.headX + paints.headW / 2
                    val xb = if (idx.size > 1) b.headX + paints.headW / 2 else sys.x1 - 0.3f * sp
                    tieArc(canvas, xa, max(xb, xa + 1.5f * sp), extreme, dir, sp, fill, 1.8f)
                }
                i = j + 1
            }
        }
    }

    private fun drawTuplet(canvas: Canvas, layout: StaffLayout, tg: TupletGroup, stemEnds: HashMap<Long, Float>) {
        val paints = layout.paints
        val sp = paints.sp
        val s = tg.staff
        val bySystem = tg.indices.groupBy { layout.boxes[s][it].system }
        var firstSeg = true
        for ((si, idx) in bySystem) {
            val sys = layout.systems[si]
            val xa = layout.boxes[s][idx.first()].headX - 0.2f * sp
            val xb = layout.boxes[s][idx.last()].headX + paints.headW + 0.2f * sp
            val top = idx.minOf { stemEnds[key(s, it)] ?: sys.staffTops[s] }
            val y = min(top, sys.staffTops[s]) - 1.1f * sp
            val allBeamed = idx.all { layout.boxes[s][it].beamGroup >= 0 } &&
                idx.map { layout.boxes[s][it].beamGroup }.distinct().size == 1 && idx.size == tg.indices.size &&
                layout.boxes[s][idx.first()].stemUp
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

    private fun drawHairpins(canvas: Canvas, layout: StaffLayout) {
        val paints = layout.paints
        val sp = paints.sp
        val line = paints.line
        line.color = Color.BLACK
        line.strokeWidth = 0.12f * sp
        for (s in 0 until layout.idea.staffCount) {
            val events = layout.idea.staff(s)
            for ((i, e) in events.withIndex()) {
                val hp = e.hairpin ?: continue
                var k = i + 1
                while (k < events.size && events[k].dynamic == null && events[k].hairpin == null) k++
                val a = layout.boxes[s][i]
                val endBox = layout.boxes[s].getOrNull(k)
                val startX = a.headX + (if (e.dynamic != null) 2.2f * sp else 0f)
                val sysA = layout.systems[a.system]
                val endX = when {
                    endBox != null && endBox.system == a.system -> endBox.headX - 0.6f * sp
                    endBox == null -> layout.boxes[s].last().let { lb -> if (lb.system == a.system) lb.colStart + lb.colWidth else sysA.x1 - 0.5f * sp }
                    else -> sysA.x1 - 0.5f * sp
                }
                if (endX <= startX + sp) continue
                val y = sysA.dynBaselines[s] - 0.5f * sp
                val open = 0.6f * sp
                if (hp == com.musyn.model.Hairpin.CRESC) {
                    canvas.drawLine(startX, y, endX, y - open, line)
                    canvas.drawLine(startX, y, endX, y + open, line)
                } else {
                    canvas.drawLine(startX, y - open, endX, y, line)
                    canvas.drawLine(startX, y + open, endX, y, line)
                }
            }
        }
    }

    private fun drawVoltas(canvas: Canvas, layout: StaffLayout) {
        val paints = layout.paints
        val sp = paints.sp
        val events = layout.idea.events
        val line = paints.line
        line.color = Color.BLACK
        line.strokeWidth = 0.12f * sp
        for ((i, e) in events.withIndex()) {
            val n = e.marks?.volta ?: continue
            var k = i
            while (k + 1 < events.size && events[k].marks?.repeatEnd != true && events[k + 1].marks?.volta == null) k++
            val closed = events[k].marks?.repeatEnd == true
            val bySys = (i..k).groupBy { layout.boxes[0][it].system }
            var firstSeg = true
            for ((si, idx) in bySys) {
                val sys = layout.systems[si]
                val xa = layout.boxes[0][idx.first()].colStart
                val lastBox = layout.boxes[0][idx.last()]
                val xb = lastBox.colStart + lastBox.colWidth - 0.3f * sp
                val y = sys.voltaY
                canvas.drawLine(xa, y, xb, y, line)
                if (firstSeg) {
                    canvas.drawLine(xa, y, xa, y + 1.3f * sp, line)
                    paints.label.color = Color.BLACK
                    canvas.drawText("$n.", xa + 0.3f * sp, y + 1.2f * sp, paints.label)
                }
                if (closed && idx.last() == k) canvas.drawLine(xb, y, xb, y + 1.3f * sp, line)
                firstSeg = false
            }
        }
    }

    private fun drawRepeats(canvas: Canvas, layout: StaffLayout) {
        val paints = layout.paints
        val sp = paints.sp
        val events = layout.idea.events
        val line = paints.line
        val fill = paints.fill
        line.color = Color.BLACK
        fill.color = Color.BLACK
        for ((i, e) in events.withIndex()) {
            val m = e.marks ?: continue
            if (!m.repeatStart && !m.repeatEnd) continue
            val b = layout.boxes[0][i]
            val sys = layout.systems[b.system]
            val top = sys.staffTop
            val bottom = sys.lastStaffBottom
            fun dots(x: Float) {
                for (s in 0 until layout.idea.staffCount) {
                    canvas.drawCircle(x, sys.y(5, s), 0.25f * sp, fill)
                    canvas.drawCircle(x, sys.y(3, s), 0.25f * sp, fill)
                }
            }
            if (m.repeatStart) {
                val x = b.colStart + 0.1f * sp
                line.strokeWidth = 0.5f * sp
                canvas.drawLine(x, top, x, bottom, line)
                line.strokeWidth = 0.16f * sp
                canvas.drawLine(x + 0.55f * sp, top, x + 0.55f * sp, bottom, line)
                dots(x + 1.0f * sp)
            }
            if (m.repeatEnd) {
                val endCol = b.colStart + b.colWidth
                val bar = sys.barlines.minByOrNull { abs(it.x - endCol) }
                val x = if (bar != null && abs(bar.x - endCol) < 1.6f * sp) bar.x else endCol
                line.strokeWidth = 0.5f * sp
                canvas.drawLine(x - 0.25f * sp, top, x - 0.25f * sp, bottom, line)
                line.strokeWidth = 0.16f * sp
                canvas.drawLine(x - 0.8f * sp, top, x - 0.8f * sp, bottom, line)
                dots(x - 1.25f * sp)
            }
        }
    }
}
