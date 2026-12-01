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

private data class Ghost(val system: Int, val pos: Int, val x: Float)

/**
 * Pentagrama con desplazamiento vertical.
 * - Toque sobre una nota: la selecciona.
 * - Toque en un hueco: inserta una nota en esa altura y posición.
 * - Mantener pulsado y deslizar: vista previa de la altura; al soltar se inserta.
 */
@Composable
fun StaffView(
    idea: Idea,
    ui: EditorUi,
    solfege: Boolean,
    onSelect: (Int) -> Unit,
    onInsert: (index: Int, diatonic: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val typeface = rememberBravura()
    val density = LocalDensity.current
    val select by rememberUpdatedState(onSelect)
    val insert by rememberUpdatedState(onInsert)
    var ghost by remember { mutableStateOf<Ghost?>(null) }

    BoxWithConstraints(modifier.fillMaxSize().background(Color.White)) {
        val widthPx = constraints.maxWidth.toFloat()
        val sp = with(density) { 9.dp.toPx() }
        val paints = remember(sp, typeface) { StaffPaints(typeface, sp) }
        val layout = remember(idea, widthPx, paints) { StaffLayout.build(idea, widthPx, paints) }
        val heightDp: Dp = with(density) { layout.height.toDp() }
        val scroll = rememberScrollState()
        val viewportH = constraints.maxHeight.toFloat()

        // Mantener visible la nota que suena o el cursor
        LaunchedEffect(ui.playing, ui.cursor, layout) {
            val target = ui.playing ?: if (ui.isPlaying) null else (ui.cursor - 1).coerceAtLeast(0)
            if (target != null && layout.boxes.isNotEmpty() && viewportH > 0f) {
                val b = layout.boxes.getOrNull(target) ?: layout.boxes.last()
                val sys = layout.systems[b.system]
                val top = sys.top
                val bottom = sys.bottom
                if (top < scroll.value || bottom > scroll.value + viewportH) {
                    scroll.animateScrollTo((top - 8f).toInt().coerceAtLeast(0))
                }
            }
        }

        fun ghostLabel(g: Ghost): String {
            val d = idea.clef.bottomLineDiatonic + g.pos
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
                            val hit = layout.hitEvent(start.x, start.y)
                            if (hit != null) {
                                if (waitForUpOrCancellation() != null) select(hit)
                                return@awaitEachGesture
                            }
                            val sys = layout.systemNear(start.y) ?: return@awaitEachGesture
                            var cancelled = false
                            val quickUp = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                val up = waitForUpOrCancellation()
                                if (up == null) cancelled = true
                                up
                            }
                            if (quickUp != null) {
                                // toque breve: insertar directamente
                                val pos = layout.staffPosAt(sys, start.y)
                                insert(layout.insertionIndex(sys, start.x), idea.clef.bottomLineDiatonic + pos)
                                return@awaitEachGesture
                            }
                            // el gesto se convirtió en desplazamiento: no insertar
                            if (cancelled) return@awaitEachGesture
                            var g = Ghost(sys.index, layout.staffPosAt(sys, start.y), start.x)
                            ghost = g
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) {
                                    ghost = null
                                    insert(layout.insertionIndex(sys, g.x), idea.clef.bottomLineDiatonic + g.pos)
                                    break
                                }
                                g = Ghost(sys.index, layout.staffPosAt(sys, ch.position.y), ch.position.x)
                                ghost = g
                                ch.consume()
                            }
                            ghost = null
                        }
                    }
            ) {
                drawIntoCanvas { c ->
                    val gh = ghost
                    StaffDrawer.draw(
                        c.nativeCanvas, layout,
                        DrawState(
                            selected = ui.selected,
                            playing = ui.playing,
                            cursor = if (ui.isPlaying) null else ui.cursor,
                            ghostSystem = gh?.system,
                            ghostPos = gh?.pos ?: 0,
                            ghostX = gh?.x ?: 0f,
                            ghostLabel = gh?.let { ghostLabel(it) } ?: "",
                            tupletPending = ui.tuplet != null,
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
