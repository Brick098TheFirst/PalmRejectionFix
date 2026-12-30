package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.ButtonTheme
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot
import kotlin.math.roundToInt

/** The floating menu, its eight shortcuts, and the icon's appearance and position. */
@Composable
fun MenuTab(
    prefs: Prefs,
    onSlotClick: (Int) -> Unit,
    onClearSlot: (Int) -> Unit,
    onToggleIcon: (Boolean) -> Unit,
    onToggleIdleHide: (Boolean) -> Unit,
    onToggleAutoOpen: (Boolean) -> Unit,
    onToggleSnap: (Boolean) -> Unit,
    onPosition: (Float, Float) -> Unit,
    onLayout: (MenuLayout) -> Unit,
    onMenuText: (Boolean) -> Unit,
    onAnimation: (MenuAnimation) -> Unit,
    onLook: (MenuLook) -> Unit,
    onButtonTheme: (ButtonTheme) -> Unit,
    onIconGlow: (Boolean) -> Unit,
    onIconSize: (Float) -> Unit,
    onMenuHaptic: (Boolean) -> Unit,
    onCloseOutside: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    PageScroller(modifier) {
        // --- shortcuts -------------------------------------------------------
        SectionCard(title = "Menu shortcuts") {
            prefs.slots.forEachIndexed { index, slot ->
                SlotRow(
                    index = index,
                    slot = slot,
                    onClick = { onSlotClick(index) },
                    onClear = { onClearSlot(index) },
                )
            }
            Note(
                "Tap any shortcut to assign an S Pen tool, Air Command, Magnifier, an app or a key. " +
                    "Up to eight shortcuts fill every menu shape."
            )
        }

        // --- icon behaviour --------------------------------------------------
        SectionCard(title = "Floating S Pen button") {
            ToggleRow(
                title = "Show button",
                checked = prefs.iconEnabled,
                onChange = onToggleIcon,
                icon = painterResource(R.drawable.ic_pen),
                detail = "The floating pen button and its menu are available while this is on.",
            )
            ToggleRow(
                title = "Air-command style",
                checked = prefs.autoOpenMenu,
                onChange = onToggleAutoOpen,
                icon = painterResource(R.drawable.ic_aircommand),
                detail = "Open the menu automatically as soon as the S Pen enters hover range.",
            )
            ToggleRow(
                title = "Hide when idle",
                checked = prefs.iconIdleHide,
                onChange = onToggleIdleHide,
                icon = painterResource(R.drawable.ic_touch),
                detail = "Fade the button ten seconds after pen activity stops. Only a fresh pen hover brings it back.",
            )
            ToggleRow(
                title = "Snap to side",
                checked = prefs.iconSnapEdges,
                onChange = onToggleSnap,
                icon = painterResource(R.drawable.ic_stylus),
                detail = "Glide the dropped button to the nearer left/right edge. Off lets it rest anywhere.",
            )
            ToggleRow(
                title = "Pen haptics",
                checked = prefs.menuHaptic,
                onChange = onMenuHaptic,
                icon = painterResource(R.drawable.ic_touch),
                detail = "A light tick when the S Pen grabs the button or picks an entry.",
            )
            ToggleRow(
                title = "Outside tap closes menu",
                checked = prefs.menuCloseOutside,
                onChange = onCloseOutside,
                icon = painterResource(R.drawable.ic_apps),
                detail = "A pen touch outside the card closes it at once instead of keeping the popup alive.",
            )
            ToggleRow(
                title = "Halo glow",
                checked = prefs.iconGlow,
                onChange = onIconGlow,
                icon = painterResource(R.drawable.ic_pen),
                detail = "Show the accent halo on button themes that support it while the menu is open.",
            )
            Spacer(Modifier.height(4.dp))
            ValueSlider(
                label = "Button size",
                value = prefs.iconSizeDp,
                valueRange = 40f..64f,
                valueText = "${prefs.iconSizeDp.roundToInt()} dp",
                onChange = onIconSize,
            )
        }

        // --- position --------------------------------------------------------
        SectionCard(title = "Button position") {
            PositionSlider(
                label = "Across",
                value = prefs.xFraction,
                onChange = { onPosition(it, prefs.yFraction) },
            )
            PositionSlider(
                label = "Down",
                value = prefs.yFraction,
                onChange = { onPosition(prefs.xFraction, it) },
            )
            Note(
                "These sliders and dragging the button edit the same two values, so they can " +
                    "never disagree. You can drag the button directly over another app."
            )
        }

        // --- button themes ---------------------------------------------------
        SectionCard(title = "Button themes • ${ButtonTheme.entries.size}") {
            val themes = ButtonTheme.entries
            Column(Modifier.padding(horizontal = 14.dp)) {
                themes.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        row.forEachIndexed { colIndex, theme ->
                            val index = rowIndex * 2 + colIndex
                            ThemeTile(
                                title = theme.title,
                                detail = if (theme.halo) "Halo finish" else "Clean finish",
                                selected = theme == prefs.buttonTheme,
                                onClick = { onButtonTheme(themes[index]) },
                                modifier = Modifier.weight(1f),
                                leading = {
                                    ButtonThemeSwatch(
                                        theme = theme,
                                        size = 42,
                                        halo = prefs.iconGlow,
                                    )
                                },
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Note("16 finishes for the floating pen button. Halo themes also glow with the accent colour while the menu is open.")
        }

        // --- shape -----------------------------------------------------------
        SectionCard(title = "Menu shape • ${MenuLayout.entries.size}") {
            val layouts = MenuLayout.entries
            SelectableTileGrid(
                items = layouts.map { layout ->
                    Triple(layout.title, layoutDetail(layout), layout == prefs.menuLayout)
                },
                onSelect = { onLayout(layouts[it]) },
            )
            if (prefs.menuLayout.hasLabels) {
                Spacer(Modifier.height(6.dp))
                ToggleRow(
                    title = "Show names",
                    checked = prefs.menuText,
                    onChange = onMenuText,
                    detail = "Draw app and action names in ${prefs.menuLayout.title}: beside the icon or under it.",
                )
            }
            Spacer(Modifier.height(4.dp))
            Note("12 menu shapes: cards, grids, bubbles and pill rows. Ring, Fan and Arc use floating bubbles around the pen button; the rest slide out as a card.")
        }

        // --- colour themes ---------------------------------------------------
        SectionCard(title = "Colour themes • ${MenuLook.entries.size}") {
            val looks = MenuLook.entries
            Column(Modifier.padding(horizontal = 14.dp)) {
                looks.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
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
                                leading = { ColorThemeSwatch(look, size = 42) },
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Note("${MenuLook.entries.size} menu colour themes. The selected theme also tints the manager when “Use colour theme in app” is on in Setup.")
        }

        // --- animation -------------------------------------------------------
        SectionCard(title = "Entrance animations • ${MenuAnimation.entries.size}") {
            val animations = MenuAnimation.entries
            Column(Modifier.padding(horizontal = 14.dp)) {
                animations.chunked(2).forEachIndexed { rowIndex, row ->
                    Row(
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        row.forEachIndexed { colIndex, animation ->
                            val index = rowIndex * 2 + colIndex
                            SelectableTile(
                                title = animation.title,
                                detail = animationShort(animation),
                                selected = animation == prefs.menuAnimation,
                                onClick = { onAnimation(animations[index]) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Note(prefs.menuAnimation.detail)
        }
    }
}

@Composable
private fun SlotRow(index: Int, slot: Slot, onClick: () -> Unit, onClear: () -> Unit) {
    val empty = slot.type.isEmpty()
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (empty) {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 64.dp)
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(
                icon = painterResource(if (empty) R.drawable.ic_apps else actionIcon(slot)),
                container = if (empty) {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                tint = if (empty) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (empty) "Add shortcut" else actionTitle(slot),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (empty) {
                        "Shortcut ${index + 1} • tap to choose"
                    } else {
                        "Shortcut ${index + 1} • ${slotKind(slot)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!empty) {
                TextButton(onClick = onClear) { Text("Clear") }
            } else {
                Text(
                    text = "›",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun PositionSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    ValueSlider(
        label = label,
        value = value,
        valueRange = 0f..1f,
        valueText = "${(value * 100).roundToInt()}%",
        onChange = onChange,
    )
}

@Composable
private fun ValueSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = valueRange)
    }
}

private fun slotKind(slot: Slot): String = when (slot.type) {
    "app" -> "app"
    "key" -> "system key"
    "screenshot", "select", "write", "note" -> "pen tool"
    "notes" -> "notes app"
    "notesapp" -> "open notes app"
    "menu" -> "menu action"
    "palm" -> "palm switch"
    "magnifier" -> "screen tool"
    "aircommand" -> "command hub"
    else -> "action"
}

private fun layoutDetail(layout: MenuLayout): String = when (layout) {
    MenuLayout.LIST -> "Card with names"
    MenuLayout.RADIAL -> "Bubbles around the button"
    MenuLayout.GRID -> "Two-column icons"
    MenuLayout.STRIP -> "Single compact row"
    MenuLayout.FAN -> "Half-ring towards the middle"
    MenuLayout.CARDS -> "Two-column named tiles"
    MenuLayout.COLUMN -> "Vertical icon column"
    MenuLayout.HONEYCOMB -> "Staggered 3-2-3 grid"
    MenuLayout.COMPACT -> "Dense three-column grid"
    MenuLayout.DOCK -> "Wide four-column dock"
    MenuLayout.PILLS -> "Rounded named pill rows"
    MenuLayout.ARC -> "Rainbow arc over the button"
}

private fun animationShort(animation: MenuAnimation): String = when (animation) {
    MenuAnimation.SCALE -> "Spring from the button"
    MenuAnimation.FADE -> "Quiet staggered fade"
    MenuAnimation.SLIDE -> "Glide from the button"
    MenuAnimation.DROP -> "Settle from above"
    MenuAnimation.POP -> "Elastic punch-out"
    MenuAnimation.SPIN -> "Twirl into place"
    MenuAnimation.FLIP -> "Turn over on its axis"
    MenuAnimation.BOUNCE -> "Squash and rebound"
    MenuAnimation.ZOOM -> "Snap from larger"
    MenuAnimation.SPIRAL -> "Unwind with a swirl"
    MenuAnimation.SWING -> "Swing on a pivot"
    MenuAnimation.UNFOLD -> "Unroll sideways"
    MenuAnimation.MIST -> "Drift in softly"
    MenuAnimation.TYPEWRITER -> "One row at a time"
    MenuAnimation.CASCADE -> "Tumble down in turn"
    MenuAnimation.ORBIT -> "Circle into the ring"
    MenuAnimation.ELASTIC -> "Deep elastic rebound"
    MenuAnimation.FLY -> "Fly in from the side"
    MenuAnimation.JELLY -> "Wobble and settle"
    MenuAnimation.FOLD -> "Open like a card"
    MenuAnimation.SHATTER -> "Pop from all sides"
    MenuAnimation.RIPPLE -> "Slow watery ripple"
}
