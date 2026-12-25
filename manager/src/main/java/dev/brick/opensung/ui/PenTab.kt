package dev.brick.opensung.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Cursor
import dev.brick.opensung.core.CursorShape
import dev.brick.opensung.core.CursorSize
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.Prefs

/**
 * The pen: what the cursor looks like, and what the side button does.
 *
 * The cursor is applied through the system pointer overlay, so a change needs the UI
 * restarted (PointerIcon caches the system icons in system_server).
 */
@Composable
fun PenTab(
    prefs: Prefs,
    state: ManagerState,
    onCursor: (CursorShape, CursorSize) -> Unit,
    onReboot: () -> Unit,
    onEditGesture: (Gesture) -> Unit,
    modifier: Modifier = Modifier,
) {
    val choice = Cursor.choiceOf(prefs.cursorShape, prefs.cursorSize)
    Column(modifier.verticalScroll(rememberScrollState())) {
        SectionCard(title = "Cursor") {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                CursorPreview(prefs.cursorShape, prefs.cursorSize)
            }
            Row(Modifier.padding(horizontal = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    ChipRow(
                        options = CursorShape.entries.map { it.title },
                        selectedIndex = CursorShape.entries.indexOf(prefs.cursorShape),
                        onSelect = { onCursor(CursorShape.entries[it], prefs.cursorSize) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.padding(horizontal = 12.dp)) {
                ChipRow(
                    options = CursorSize.entries.map { it.title },
                    selectedIndex = CursorSize.entries.indexOf(prefs.cursorSize),
                    onSelect = { onCursor(prefs.cursorShape, CursorSize.entries[it]) },
                )
            }
            when {
                state.cursorThemes == 0 -> Note(
                    "No cursor themes in this build (${state.appVersion}). Flash the module " +
                        "from CI again."
                )

                state.cursorPending -> NavRow(
                    title = "Reboot to apply",
                    detail = "${prefs.cursorShape.title}, ${prefs.cursorSize.dp} dp",
                    icon = painterResource(R.drawable.ic_restart),
                    onClick = onReboot,
                )

                state.cursorChoice != choice -> Note("Applying…")

                else -> Note("${prefs.cursorShape.title}, ${prefs.cursorSize.dp} dp")
            }
        }

        SectionCard(title = "Pen button") {
            NavRow(
                title = "Button",
                detail = state.penButton(),
                icon = painterResource(R.drawable.ic_touch),
                onClick = {},
            )
            Spacer(Modifier.height(4.dp))
            Gesture.entries.forEach { gesture ->
                NavRow(
                    title = gesture.title,
                    detail = actionTitle(prefs.action(gesture)),
                    onClick = { onEditGesture(gesture) },
                )
            }
        }
    }
}

@Composable
private fun CursorPreview(shape: CursorShape, size: CursorSize) {
    // drawn at three times the real size so the shape and the gap are visible
    val glyph = (size.dp * 3).dp
    Canvas(Modifier.size(glyph + 28.dp)) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = glyph.toPx() / 2
        val stroke = r * 0.16f
        val halo = Color.Black.copy(alpha = 0.55f)
        fun ring(radius: Float) {
            drawCircle(halo, radius + stroke, c, style = Stroke(stroke * 2.2f))
            drawCircle(Color.White, radius, c, style = Stroke(stroke))
        }
        when (shape) {
            CursorShape.DOT -> {
                drawCircle(halo, r * 0.62f + stroke, c)
                drawCircle(Color.White, r * 0.62f, c)
            }

            CursorShape.RING -> ring(r * 0.62f)
            CursorShape.CROSSHAIR -> {
                val gap = r * 0.26f
                val tip = r * 0.9f
                listOf(
                    Offset(-tip, 0f) to Offset(-gap, 0f),
                    Offset(tip, 0f) to Offset(gap, 0f),
                    Offset(0f, -tip) to Offset(0f, -gap),
                    Offset(0f, tip) to Offset(0f, gap),
                ).forEach { (a, b) ->
                    val from = Offset(c.x + a.x, c.y + a.y)
                    val to = Offset(c.x + b.x, c.y + b.y)
                    drawLine(halo, from, to, strokeWidth = stroke * 2.6f)
                    drawLine(Color.White, from, to, strokeWidth = stroke)
                }
            }

            CursorShape.CROSS -> {
                val arm = r * 0.9f
                drawLine(halo, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), stroke * 2.6f)
                drawLine(halo, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), stroke * 2.6f)
                drawLine(Color.White, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), stroke)
                drawLine(Color.White, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), stroke)
            }

            CursorShape.SQUARE -> {
                val half = r * 0.7f
                drawRect(
                    halo,
                    topLeft = Offset(c.x - half, c.y - half),
                    size = androidx.compose.ui.geometry.Size(half * 2, half * 2),
                    style = Stroke(stroke * 2.2f),
                )
                drawRect(
                    Color.White,
                    topLeft = Offset(c.x - half, c.y - half),
                    size = androidx.compose.ui.geometry.Size(half * 2, half * 2),
                    style = Stroke(stroke),
                )
            }
        }
    }
}

fun actionTitle(action: dev.brick.opensung.core.Slot): String = when (action.type) {
    "app" -> action.label.ifBlank { action.value }
    "screenshot" -> "Screenshot"
    "key" -> dev.brick.opensung.core.PenButton.keyTitle(action.value)
    else -> "Nothing"
}
