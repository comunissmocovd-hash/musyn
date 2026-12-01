package com.musyn.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.musyn.R
import com.musyn.model.Idea
import com.musyn.model.KeySig
import com.musyn.model.Names
import com.musyn.model.Pitch
import com.musyn.model.Step
import com.musyn.render.DrawState
import com.musyn.render.StaffDrawer
import com.musyn.render.StaffLayout
import com.musyn.render.StaffPaints

@Composable
fun rememberBravura(): Typeface {
    val context = LocalContext.current
    return remember { ResourcesCompat.getFont(context, R.font.bravura) ?: Typeface.DEFAULT }
}

private data class Ghost(val system: Int, val staff: Int, val pos: Int, val x: Float)

/**
 * Pentagrama con desplazamiento vertical.
 * - Toque sobre una nota: la selecciona. Mantener pulsada otra nota: selecciona el fragmento.
 * - Toque en la columna de la nota seleccionada: añade o quita una nota del acorde.
 * - Toque en un hueco: inserta una nota. Mantener y deslizar: vista previa de la altura.
 */
@Composable
fun StaffView(
    idea: Idea,          // idea tal como se muestra (puede estar transportada para el instrumento)
    ui: EditorUi,
    solfege: Boolean,
    onSelect: (Int, Int) -> Unit,
    onExtend: (Int, Int) -> Unit,
    onInsert: (staff: Int, index: Int, diatonic: Int) -> Unit,
    onToggleChordNote: (staff: Int, index: Int, diatonic: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val typeface = rememberBravura()
    val density = LocalDensity.current
    val select by rememberUpdatedState(onSelect)
    val extend by rememberUpdatedState(onExtend)
    val insert by rememberUpdatedState(onInsert)
    val toggle by rememberUpdatedState(onToggleChordNote)
    val uiNow by rememberUpdatedState(ui)
    var ghost by remember { mutableStateOf<Ghost?>(null) }

    BoxWithConstraints(modifier.fillMaxSize().background(Color.White)) {
        val widthPx = constraints.maxWidth.toFloat()
        val sp = with(density) { 9.dp.toPx() }
        val paints = remember(sp, typeface) { StaffPaints(typeface, sp) }
        val layout = remember(idea, widthPx, paints) { StaffLayout.build(idea, widthPx, paints) }
        val heightDp: Dp = with(density) { layout.height.toDp() }
        val scroll = rememberScrollState()
        val viewportH = constraints.maxHeight.toFloat()

        var firstScroll by remember { mutableStateOf(true) }
        LaunchedEffect(ui.playing, ui.cursor, ui.staff, layout) {
            // al abrir la idea se muestra el principio
            if (firstScroll) { firstScroll = false; return@LaunchedEffect }
            val target = ui.playing ?: if (ui.isPlaying) null else (ui.cursor - 1).coerceAtLeast(0)
            val staff = if (ui.playing != null) 0 else ui.staff
            val b = target?.let { layout.box(staff, it) ?: layout.boxes.getOrNull(staff)?.lastOrNull() }
            if (b != null && viewportH > 0f) {
                val sys = layout.systems[b.system]
                if (sys.top < scroll.value || sys.bottom > scroll.value + viewportH) {
                    scroll.animateScrollTo((sys.top - 8f).toInt().coerceAtLeast(0))
                }
            }
        }

        fun ghostLabel(g: Ghost): String {
            val clef = StaffLayout.clefOf(idea, g.staff)
            val d = clef.bottomLineDiatonic + g.pos
            val step = Step.fromDiatonic(d)
            val alter = ui.pendingAlter ?: KeySig.alterFor(step, idea.keyFifths)
            return Names.pitch(Pitch.fromDiatonic(d, alter), solfege)
        }

        Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(heightDp)
                    .pointerInput(layout) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val start = down.position
                            val longMs = viewConfiguration.longPressTimeoutMillis
                            val hit = layout.hitEvent(start.x, start.y)
                            val sys = layout.systemNear(start.y)
                            val cur = uiNow
                            if (hit != null) {
                                val (hs, hi) = hit
                                var cancelled = false
                                val up = withTimeoutOrNull(longMs) {
                                    val u = waitForUpOrCancellation()
                                    if (u == null) cancelled = true
                                    u
                                }
                                if (cancelled) return@awaitEachGesture
                                if (up == null) {
                                    // pulsación larga: ampliar selección
                                    extend(hs, hi)
                                    waitForUpOrCancellation()
                                    return@awaitEachGesture
                                }
                                if (sys != null && cur.explicitSelection && cur.selected == hi && cur.staff == hs) {
                                    val pos = layout.staffPosAt(sys, hs, start.y)
                                    val b = layout.box(hs, hi)
                                    val onMain = b?.staffPos == pos
                                    if (!onMain && b != null && b.heads.isNotEmpty()) {
                                        toggle(hs, hi, StaffLayout.clefOf(idea, hs).bottomLineDiatonic + pos)
                                        return@awaitEachGesture
                                    }
                                }
                                select(hs, hi)
                                return@awaitEachGesture
                            }
                            if (sys == null) return@awaitEachGesture
                            val staff = layout.staffNear(sys, start.y)
                            val sel = cur.selected
                            if (sel != null && cur.explicitSelection && cur.staff == staff && layout.columnHit(start.x, staff, sel)) {
                                if (waitForUpOrCancellation() != null) {
                                    val pos = layout.staffPosAt(sys, staff, start.y)
                                    toggle(staff, sel, StaffLayout.clefOf(idea, staff).bottomLineDiatonic + pos)
                                }
                                return@awaitEachGesture
                            }
                            var cancelled = false
                            val quickUp = withTimeoutOrNull(longMs) {
                                val u = waitForUpOrCancellation()
                                if (u == null) cancelled = true
                                u
                            }
                            if (quickUp != null) {
                                val pos = layout.staffPosAt(sys, staff, start.y)
                                insert(staff, layout.insertionIndex(sys, staff, start.x), StaffLayout.clefOf(idea, staff).bottomLineDiatonic + pos)
                                return@awaitEachGesture
                            }
                            if (cancelled) return@awaitEachGesture
                            var g = Ghost(sys.index, staff, layout.staffPosAt(sys, staff, start.y), start.x)
                            ghost = g
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    ghost = null
                                    insert(staff, layout.insertionIndex(sys, staff, g.x), StaffLayout.clefOf(idea, staff).bottomLineDiatonic + g.pos)
                                    break
                                }
                                g = Ghost(sys.index, staff, layout.staffPosAt(sys, staff, ch.position.y), ch.position.x)
                                ghost = g
                                ch.consume()
                            }
                            ghost = null
                        }
                    }
            ) {
                drawIntoCanvas { c ->
                    val gh = ghost
                    val r = ui.range
                    StaffDrawer.draw(
                        c.nativeCanvas, layout,
                        DrawState(
                            selected = ui.selected,
                            selectedStaff = ui.staff,
                            playing = ui.playing,
                            cursor = if (ui.isPlaying) null else ui.cursor,
                            cursorStaff = ui.staff,
                            ghostSystem = gh?.system,
                            ghostStaff = gh?.staff ?: 0,
                            ghostPos = gh?.pos ?: 0,
                            ghostX = gh?.x ?: 0f,
                            ghostLabel = gh?.let { ghostLabel(it) } ?: "",
                            tupletPending = ui.tuplet != null,
                            rangeFrom = r?.first,
                            rangeTo = r?.last,
                        ),
                    )
                }
            }
        }
    }
}

/** Dibuja un glifo de Bravura (para los botones de duración). */
@Composable
fun GlyphIcon(glyph: String, typeface: Typeface, color: Color, modifier: Modifier = Modifier.size(width = 26.dp, height = 34.dp)) {
    val paint = remember(typeface) { Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface } }
    Canvas(modifier) {
        val sp = size.height / 5.2f
        paint.textSize = 4f * sp
        paint.color = color.toArgb()
        val w = paint.measureText(glyph)
        drawIntoCanvas { it.nativeCanvas.drawText(glyph, (size.width - w) / 2f, size.height * 0.8f, paint) }
    }
}
