package dev.brick.opensung.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.EdgeShape
import dev.brick.opensung.core.EdgeTheme
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Opensung Edge: Samsung-style optional Edge panel handle, shapes, themes and shortcuts. */
@Composable
fun EdgeTab(
    state: ManagerState,
    onToggleEnabled: (Boolean) -> Unit,
    onSide: (String) -> Unit,
    onY: (Float) -> Unit,
    onHandleSize: (Float) -> Unit,
    onHaptic: (Boolean) -> Unit,
    onShape: (EdgeShape) -> Unit,
    onEdgeTheme: (EdgeTheme) -> Unit,
    onOpenPanel: () -> Unit,
    onEdgeSlotClick: (Int) -> Unit,
    onClearEdgeSlot: (Int) -> Unit,
    onResetSlots: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = state.prefs
    val filled = prefs.edgeSlots.count { it.type.isNotEmpty() }

    PageScroller(modifier) {
        // --- live preview ----------------------------------------------------
        SectionCard(title = "Live preview") {
            EdgePreview(
                prefs = prefs,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .height(240.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Button(
                    onClick = onOpenPanel,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Swipe, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open Edge panel now")
                }
            }
            Note(
                if (prefs.edgeEnabled) {
                    "The handle sits on the ${prefs.edgeSide} edge. Tap it (or the button above) to slide the real panel over any app; drag it up or down to move it."
                } else {
                    "Edge panel is off. Turn it on below to show the handle on the side of the screen."
                }
            )
        }

        // --- panel options ---------------------------------------------------
        SectionCard(title = "Edge panel") {
            ToggleRow(
                title = "Show Edge handle",
                checked = prefs.edgeEnabled,
                onChange = onToggleEnabled,
                icon = painterResource(R.drawable.ic_apps),
                detail = "Optional Samsung-style pull-out bar on the side of the screen. Works with finger and S Pen.",
            )
            if (prefs.edgeEnabled) {
                Spacer(Modifier.height(4.dp))
                SectionTitle("Side")
                val sides = listOf("right" to "Right", "left" to "Left")
                SegmentedOptions(
                    options = sides.map { it.second },
                    selectedIndex = if (prefs.edgeSide == "left") 1 else 0,
                    onSelect = { onSide(sides[it].first) },
                )
                Spacer(Modifier.height(8.dp))
                EdgeSlider(
                    label = "Vertical position",
                    value = prefs.edgeYFraction,
                    range = 0.05f..0.95f,
                    valueText = "${(prefs.edgeYFraction * 100).roundToInt()}%",
                    onChange = onY,
                )
                EdgeSlider(
                    label = "Handle height",
                    value = prefs.edgeHandleDp,
                    range = 44f..84f,
                    valueText = "${prefs.edgeHandleDp.roundToInt()} dp",
                    onChange = onHandleSize,
                )
                ToggleRow(
                    title = "Haptic tick",
                    checked = prefs.edgeHaptic,
                    onChange = onHaptic,
                    icon = painterResource(R.drawable.ic_touch),
                    detail = "A light vibration when you grab the handle or open the panel.",
                )
            }
        }

        // --- shapes ----------------------------------------------------------
        SectionCard(title = "Edge shape • ${EdgeShape.entries.size}") {
            val shapes = EdgeShape.entries
            SelectableTileGrid(
                items = shapes.map { shape ->
                    Triple(shape.title, shape.detail, shape == prefs.edgeShape)
                },
                onSelect = { onShape(shapes[it]) },
            )
            Spacer(Modifier.height(4.dp))
            Note("The chosen shape lays out both the Tools shortcuts and the Apps grid inside the real Edge panel.")
        }

        // --- themes ----------------------------------------------------------
        SectionCard(title = "Edge themes • ${EdgeTheme.entries.size}") {
            val themes = EdgeTheme.entries
            Column(Modifier.padding(horizontal = 14.dp)) {
                themes.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        row.forEachIndexed { colIndex, theme ->
                            val index = rowIndex * 2 + colIndex
                            ThemeTile(
                                title = theme.title,
                                detail = if (theme.dark) "Dark gradient" else "Light gradient",
                                selected = theme == prefs.edgeTheme,
                                onClick = { onEdgeTheme(themes[index]) },
                                modifier = Modifier.weight(1f),
                                leading = { EdgeThemeSwatch(theme, size = 42) },
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Note("Dedicated Edge themes change the handle, panel gradient, shortcut tiles and accent colour — independent from the pen menu palette.")
        }

        // --- shortcuts -------------------------------------------------------
        SectionCard(title = "Edge shortcuts • $filled/${Prefs.EDGE_SLOT_COUNT}") {
            prefs.edgeSlots.forEachIndexed { index, slot ->
                EdgeSlotRow(
                    index = index,
                    slot = slot,
                    onClick = { onEdgeSlotClick(index) },
                    onClear = { onClearEdgeSlot(index) },
                )
            }
            Spacer(Modifier.height(4.dp))
            NavRow(
                title = "Reset Edge shortcuts",
                detail = "Back to the default S Pen tools: Quick note, Smart select, Screen write, Opensung note and more.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Reset",
                onClick = onResetSlots,
            )
            Note(
                "Tap a shortcut to assign an app, a pen tool, Air Command, Magnifier, Opensung Notes, open Notes, or a system key. " +
                    "The Edge panel also has an “Apps” page with every installed app."
            )
        }

        // --- tips ------------------------------------------------------------
        SectionCard(title = "Using the Edge panel") {
            InfoRow("Handle side", if (prefs.edgeSide == "left") "Left edge" else "Right edge")
            InfoRow("Panel shape", prefs.edgeShape.title)
            InfoRow("Panel theme", prefs.edgeTheme.title)
            InfoRow("Settings shortcut", "The gear inside the panel opens this Edge tab in Opensung Manager")
            Note("Captures hide the handle and panel; rotating the tablet keeps it clamped inside safe bounds.")
        }
    }
}

@Composable
internal fun EdgeThemeSwatch(theme: EdgeTheme, size: Int = 42) {
    val plate = Color(theme.plate.toInt())
    val end = Color(theme.plateEnd.toInt())
    val accent = Color(theme.accent.toInt())
    val glyph = Color(theme.glyph.toInt())
    Surface(
        shape = RoundedCornerShape(size.dp * 0.32f),
        color = plate,
        modifier = Modifier.size(size.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(plate, end, accent.copy(alpha = 0.55f))))
        ) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .width((size * 0.10f).dp)
                    .height((size * 0.56f).dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding((size * 0.16f).dp)
                    .size((size * 0.16f).dp)
                    .clip(CircleShape)
                    .background(glyph.copy(alpha = 0.85f))
            )
        }
    }
}

@Composable
internal fun EdgePreview(prefs: Prefs, modifier: Modifier = Modifier) {
    val theme = prefs.edgeTheme
    val plate = Color(theme.plate.toInt())
    val plateEnd = Color(theme.plateEnd.toInt())
    val glyph = Color(theme.glyph.toInt())
    val accent = Color(theme.accent.toInt())
    val onAccent = if (accent.luminance() > 0.5f) Color.Black else Color.White
    val right = prefs.edgeSide != "left"
    var open by remember(prefs.edgeSide, prefs.edgeEnabled) { mutableStateOf(true) }

    LaunchedEffect(prefs.edgeSide, prefs.edgeEnabled) {
        if (!prefs.edgeEnabled) return@LaunchedEffect
        while (true) {
            delay(1600)
            open = !open
            delay(1800)
        }
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp))) {
            // Fake home wallpaper.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF283B74),
                                Color(0xFF5B3E96),
                                Color(0xFFB45A8A),
                            )
                        )
                    )
            )
            // Faint app dots behind the panel.
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.align(Alignment.Center).padding(bottom = 40.dp),
            ) {
                repeat(3) { i ->
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (i == 1) 0.22f else 0.12f))
                    )
                }
            }

            if (prefs.edgeEnabled) {
                // Handle preview at the selected edge and vertical fraction.
                val handleH = prefs.edgeHandleDp.dp
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                        .fillMaxHeight()
                        .padding(vertical = 6.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(10.dp)
                            .padding(vertical = ((1f - prefs.edgeYFraction) * 44f).dp),
                    ) {
                        Box(
                            Modifier
                                .width(7.dp)
                                .height(handleH)
                                .clip(CircleShape)
                                .background(plate.copy(alpha = 0.90f))
                        )
                        Box(
                            Modifier
                                .width(2.5.dp)
                                .height(handleH * 0.68f)
                                .clip(CircleShape)
                                .background(accent)
                        )
                    }
                }

                // Sample panel sliding in from the edge.
                AnimatedVisibility(
                    visible = open,
                    enter = slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 360f)) { if (right) it else -it } + fadeIn(tween(160)),
                    exit = slideOutHorizontally(tween(220)) { if (right) it else -it } + fadeOut(tween(140)),
                    modifier = Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart),
                ) {
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(
                            topStart = if (right) 22.dp else 0.dp,
                            bottomStart = if (right) 22.dp else 0.dp,
                            topEnd = if (right) 0.dp else 22.dp,
                            bottomEnd = if (right) 0.dp else 22.dp,
                        ),
                        shadowElevation = 10.dp,
                        modifier = Modifier.width(164.dp).fillMaxHeight(),
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Brush.linearGradient(listOf(plate, plateEnd)))
                                .padding(12.dp)
                        ) {
                            Column(Modifier.fillMaxSize()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.Swipe,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Edge",
                                            color = glyph,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "${prefs.edgeShape.title} • ${theme.title}",
                                            color = glyph.copy(alpha = 0.62f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(accent)
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Tools", color = onAccent, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(glyph.copy(alpha = 0.14f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Apps", color = glyph, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Box(Modifier.fillMaxSize()) {
                                    EdgeShapeArt(
                                        shape = prefs.edgeShape,
                                        accent = accent,
                                        glyph = glyph,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Abstract mini diagram of each Edge panel shape for the live preview. */
@Composable
private fun EdgeShapeArt(shape: EdgeShape, accent: Color, glyph: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val gap = 5.dp.toPx()
        fun tile(x: Float, y: Float, tw: Float, th: Float, strong: Boolean = false, circle: Boolean = false) {
            val color = if (strong) accent.copy(alpha = 0.85f) else glyph.copy(alpha = 0.16f)
            if (circle) {
                drawCircle(color, radius = minOf(tw, th) / 2f, center = Offset(x + tw / 2f, y + th / 2f))
                drawCircle(accent.copy(alpha = 0.75f), radius = minOf(tw, th) * 0.20f, center = Offset(x + tw / 2f, y + th / 2f))
            } else {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, y),
                    size = Size(tw, th),
                    cornerRadius = CornerRadius(minOf(tw, th) * 0.34f),
                )
                drawCircle(
                    accent.copy(alpha = 0.78f),
                    radius = minOf(tw, th) * 0.18f,
                    center = Offset(x + tw / 2f, y + th * 0.42f),
                )
            }
        }
        when (shape) {
            EdgeShape.GRID -> {
                val cols = 4
                val rows = 3
                val tw = (w - gap * (cols - 1)) / cols
                val th = (h - gap * (rows - 1)) / rows
                repeat(cols * rows) { i ->
                    tile((i % cols) * (tw + gap), (i / cols) * (th + gap), tw, th, strong = i == 0)
                }
            }
            EdgeShape.COMPACT -> {
                val cols = 5
                val rows = 4
                val tw = (w - gap * (cols - 1)) / cols
                val th = (h - gap * (rows - 1)) / rows
                repeat(cols * rows) { i ->
                    tile((i % cols) * (tw + gap), (i / cols) * (th + gap), tw, th, strong = i == 0)
                }
            }
            EdgeShape.LIST -> repeat(5) { i ->
                val th = (h - gap * 4) / 5
                drawRoundRect(
                    color = glyph.copy(alpha = 0.12f),
                    topLeft = Offset(0f, i * (th + gap)),
                    size = Size(w, th),
                    cornerRadius = CornerRadius(th * 0.34f),
                )
                drawCircle(accent.copy(alpha = if (i == 0) 0.9f else 0.65f), th * 0.24f, Offset(th * 0.6f, i * (th + gap) + th / 2f))
                drawRoundRect(
                    color = glyph.copy(alpha = 0.36f),
                    topLeft = Offset(th * 1.15f, i * (th + gap) + th * 0.4f),
                    size = Size(w * 0.45f, th * 0.22f),
                    cornerRadius = CornerRadius(th * 0.12f),
                )
            }
            EdgeShape.CARDS -> {
                val cols = 2
                val rows = 3
                val tw = (w - gap) / cols
                val th = (h - gap * (rows - 1)) / rows
                repeat(cols * rows) { i ->
                    tile((i % cols) * (tw + gap), (i / cols) * (th + gap), tw, th, strong = i == 0)
                }
            }
            EdgeShape.PILLS -> repeat(5) { i ->
                val th = (h - gap * 4) / 5
                drawRoundRect(
                    color = if (i == 0) accent.copy(alpha = 0.42f) else glyph.copy(alpha = 0.12f),
                    topLeft = Offset(0f, i * (th + gap)),
                    size = Size(w, th),
                    cornerRadius = CornerRadius(th / 2f),
                )
                drawCircle(accent, th * 0.24f, Offset(th * 0.62f, i * (th + gap) + th / 2f))
            }
            EdgeShape.DOCK -> {
                val cols = 3
                val rows = 2
                val tw = (w - gap * (cols - 1)) / cols
                val th = (h - gap) / rows
                repeat(cols * rows) { i ->
                    val x = (i % cols) * (tw + gap)
                    val y = (i / cols) * (th + gap)
                    tile(x, y, tw, th, strong = i == 0)
                    if (i == 0) {
                        drawRoundRect(
                            color = accent,
                            topLeft = Offset(x + tw * 0.3f, y + th * 0.66f),
                            size = Size(tw * 0.4f, th * 0.08f),
                            cornerRadius = CornerRadius(th * 0.04f),
                        )
                    }
                }
            }
            EdgeShape.COVER -> {
                val bigH = h * 0.34f
                drawRoundRect(
                    color = accent.copy(alpha = 0.36f),
                    topLeft = Offset(0f, 0f),
                    size = Size(w, bigH),
                    cornerRadius = CornerRadius(bigH * 0.30f),
                )
                drawCircle(accent, bigH * 0.24f, Offset(bigH * 0.55f, bigH / 2f))
                drawRoundRect(
                    color = glyph.copy(alpha = 0.4f),
                    topLeft = Offset(bigH * 0.95f, bigH * 0.38f),
                    size = Size(w * 0.36f, bigH * 0.14f),
                    cornerRadius = CornerRadius(bigH * 0.07f),
                )
                val cols = 3
                val rows = 2
                val top = bigH + gap * 1.5f
                val tw = (w - gap * (cols - 1)) / cols
                val th = (h - top - gap) / rows
                repeat(cols * rows) { i ->
                    tile((i % cols) * (tw + gap), top + (i / cols) * (th + gap), tw, th)
                }
            }
            EdgeShape.HONEYCOMB -> {
                val rows = listOf(3, 2, 3)
                val th = (h - gap * 2) / 3
                rows.forEachIndexed { r, count ->
                    val tw = (w - gap * (count - 1)) / count
                    val offsetX = (w - (tw * count + gap * (count - 1))) / 2f
                    repeat(count) { c ->
                        tile(offsetX + c * (tw + gap), r * (th + gap), tw, th, strong = r == 0 && c == 0)
                    }
                }
            }
            EdgeShape.STRIP -> {
                val rows = 3
                val th = (h - gap * (rows - 1)) / rows
                repeat(rows) { r ->
                    val tw = (w - gap) / 2
                    repeat(2) { c ->
                        val x = c * (tw + gap)
                        val y = r * (th + gap)
                        drawRoundRect(
                            color = glyph.copy(alpha = 0.12f),
                            topLeft = Offset(x, y),
                            size = Size(tw, th),
                            cornerRadius = CornerRadius(th * 0.34f),
                        )
                        drawCircle(accent.copy(alpha = 0.75f), th * 0.22f, Offset(x + th * 0.42f, y + th / 2f))
                    }
                }
            }
            EdgeShape.COLUMN -> repeat(4) { i ->
                val th = (h - gap * 3) / 4
                drawRoundRect(
                    color = glyph.copy(alpha = 0.12f),
                    topLeft = Offset(0f, i * (th + gap)),
                    size = Size(w, th),
                    cornerRadius = CornerRadius(th * 0.36f),
                )
                drawCircle(accent.copy(alpha = if (i == 0) 0.9f else 0.65f), th * 0.26f, Offset(th * 0.62f, i * (th + gap) + th / 2f))
            }
            EdgeShape.CIRCLE -> {
                val radius = minOf(w, h) * 0.37f
                val cx = w / 2f
                val cy = h / 2f
                drawCircle(glyph.copy(alpha = 0.06f), radius + 12.dp.toPx(), Offset(cx, cy))
                repeat(8) { i ->
                    val angle = -Math.PI / 2 + i * (2 * Math.PI / 8)
                    val x = cx + radius * kotlin.math.cos(angle).toFloat()
                    val y = cy + radius * kotlin.math.sin(angle).toFloat()
                    drawCircle(
                        if (i == 0) accent.copy(alpha = 0.35f) else glyph.copy(alpha = 0.14f),
                        radius = 16.dp.toPx(),
                        center = Offset(x, y),
                    )
                    drawCircle(accent.copy(alpha = 0.8f), radius = 5.dp.toPx(), center = Offset(x, y))
                }
            }
            EdgeShape.MOSAIC -> {
                val rows = listOf(true, false, true, false)
                var y = 0f
                rows.forEach { single ->
                    val th = if (single) (h - gap * 3) * 0.30f else (h - gap * 3) * 0.20f
                    if (single) {
                        drawRoundRect(
                            color = accent.copy(alpha = 0.28f),
                            topLeft = Offset(0f, y),
                            size = Size(w, th),
                            cornerRadius = CornerRadius(th * 0.34f),
                        )
                        drawCircle(accent, th * 0.22f, Offset(th * 0.5f, y + th / 2f))
                    } else {
                        val tw = (w - gap) / 2
                        repeat(2) { c -> tile(c * (tw + gap), y, tw, th) }
                    }
                    y += th + gap
                }
            }
        }
    }
}

@Composable
private fun EdgeSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun EdgeSlotRow(index: Int, slot: Slot, onClick: () -> Unit, onClear: () -> Unit) {
    val empty = slot.type.isEmpty()
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (empty) MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        ) {
            IconBadge(
                icon = painterResource(if (empty) R.drawable.ic_apps else actionIcon(slot)),
                container = if (empty) MaterialTheme.colorScheme.surfaceContainerLowest
                else MaterialTheme.colorScheme.tertiaryContainer,
                tint = if (empty) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onTertiaryContainer,
                size = 38,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (empty) "Add shortcut" else actionTitle(slot),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (empty) "Edge slot ${index + 1} • tap to choose" else "Edge slot ${index + 1} • ${edgeSlotKind(slot)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!empty) {
                TextButton(onClick = onClear) { Text("Clear") }
            } else {
                Text(
                    "›",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
        }
    }
}

private fun edgeSlotKind(slot: Slot): String = when (slot.type) {
    "app" -> "app"
    "key" -> "system key"
    "screenshot", "select", "write", "note" -> "pen tool"
    "notes", "notesapp" -> "notes app"
    "menu" -> "menu action"
    "palm" -> "palm switch"
    "magnifier" -> "screen tool"
    "aircommand" -> "command hub"
    else -> "action"
}
