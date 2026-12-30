package dev.brick.opensung.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brick.opensung.R
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Opensung Edge: Samsung-style optional Edge panel handle and shortcut panel. */
@Composable
fun EdgeTab(
    state: ManagerState,
    onToggleEnabled: (Boolean) -> Unit,
    onSide: (String) -> Unit,
    onY: (Float) -> Unit,
    onHandleSize: (Float) -> Unit,
    onHaptic: (Boolean) -> Unit,
    onEdgeSlotClick: (Int) -> Unit,
    onClearEdgeSlot: (Int) -> Unit,
    onResetSlots: () -> Unit,
    onLook: (MenuLook) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = state.prefs
    val filled = prefs.edgeSlots.count { it.type.isNotEmpty() }

    PageScroller(modifier) {
        // --- live preview ----------------------------------------------------
        SectionCard(title = "Preview") {
            EdgePreview(
                prefs = prefs,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .height(210.dp),
            )
            Spacer(Modifier.height(6.dp))
            Note(
                if (prefs.edgeEnabled) {
                    "The handle sits on the ${prefs.edgeSide} edge. Drag it up or down, or tap it to slide the panel in and out."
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
                detail = "Back to the default S Pen tools: Quick note, Smart select, Screen write and more.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Reset",
                onClick = onResetSlots,
            )
            Note(
                "Tap a shortcut to assign an app, a pen tool, Air Command, Magnifier, Opensung Notes, Good Lock or a system key. " +
                    "The Edge panel also has an “Apps” page with every installed app."
            )
        }

        // --- look ------------------------------------------------------------
        SectionCard(title = "Panel colours") {
            Text(
                "The handle and panel use the Menu colour theme: ${prefs.menuLook.title}. Tap a swatch to change it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
            val looks = MenuLook.entries
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                looks.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        row.forEachIndexed { colIndex, look ->
                            val index = rowIndex * 2 + colIndex
                            ThemeTile(
                                title = look.title,
                                detail = if (look.dark) "Dark palette" else "Light palette",
                                selected = look == prefs.menuLook,
                                onClick = { onLook(looks[index]) },
                                modifier = Modifier.weight(1f),
                                leading = { ColorThemeSwatch(look, size = 40) },
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun EdgePreview(prefs: Prefs, modifier: Modifier = Modifier) {
    val look = prefs.menuLook
    val plate = Color(look.plate.toInt())
    val glyph = Color(look.glyph.toInt())
    val accent = Color(look.accent.toInt())
    val right = prefs.edgeSide != "left"
    var open by remember(prefs.edgeSide, prefs.edgeEnabled) { mutableStateOf(true) }

    LaunchedEffect(prefs.edgeSide, prefs.edgeEnabled) {
        if (!prefs.edgeEnabled) return@LaunchedEffect
        while (true) {
            delay(1500)
            open = !open
            delay(1700)
        }
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp))) {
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
            // Faint desktop dots.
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
                    // Approximate vertical placement using fraction within the preview.
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(8.dp)
                            .padding(vertical = ((1f - prefs.edgeYFraction) * 40f).dp),
                    ) {
                        Box(
                            Modifier
                                .width(6.dp)
                                .height(handleH)
                                .clip(CircleShape)
                                .background(plate.copy(alpha = 0.85f))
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
                        color = plate,
                        shape = RoundedCornerShape(
                            topStart = if (right) 20.dp else 0.dp,
                            bottomStart = if (right) 20.dp else 0.dp,
                            topEnd = if (right) 0.dp else 20.dp,
                            bottomEnd = if (right) 0.dp else 20.dp,
                        ),
                        shadowElevation = 10.dp,
                        modifier = Modifier.width(150.dp).fillMaxHeight(),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Swipe, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edge", color = glyph, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                repeat(3) { i ->
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(glyph.copy(alpha = 0.12f))
                                    ) {
                                        Box(
                                            Modifier
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .background(if (i == 0) accent else glyph.copy(alpha = 0.6f))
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
    "notes" -> "notes app"
    "menu" -> "menu action"
    "palm" -> "palm switch"
    "magnifier" -> "screen tool"
    "aircommand" -> "command hub"
    "goodlock" -> "Good Lock"
    else -> "action"
}
