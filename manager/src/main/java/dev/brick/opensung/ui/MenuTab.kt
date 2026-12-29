package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
                "Tap any shortcut to assign an app or a pen tool. Clear removes it without " +
                    "closing the editor. Up to eight shortcuts fill every menu shape."
            )
        }

        // --- icon behaviour --------------------------------------------------
        SectionCard(title = "Floating icon") {
            ToggleRow(
                title = "Show icon",
                checked = prefs.iconEnabled,
                onChange = onToggleIcon,
                icon = painterResource(R.drawable.ic_pen),
                detail = "The pen disc and floating menu are available while this is on.",
            )
            ToggleRow(
                title = "Air-command style",
                checked = prefs.autoOpenMenu,
                onChange = onToggleAutoOpen,
                icon = painterResource(R.drawable.ic_apps),
                detail = "Open the menu automatically as soon as the S Pen enters hover range.",
            )
            ToggleRow(
                title = "Hide when idle",
                checked = prefs.iconIdleHide,
                onChange = onToggleIdleHide,
                icon = painterResource(R.drawable.ic_touch),
                detail = "Fade the icon ten seconds after pen activity stops. Only a fresh pen hover brings it back.",
            )
            ToggleRow(
                title = "Snap to side",
                checked = prefs.iconSnapEdges,
                onChange = onToggleSnap,
                icon = painterResource(R.drawable.ic_stylus),
                detail = "Glide the dropped icon to the nearer left/right edge. Off lets it rest anywhere.",
            )
            ToggleRow(
                title = "Pen haptics",
                checked = prefs.menuHaptic,
                onChange = onMenuHaptic,
                icon = painterResource(R.drawable.ic_touch),
                detail = "A light tick when the S Pen grabs the icon or picks an entry.",
            )
            ToggleRow(
                title = "Outside tap closes menu",
                checked = prefs.menuCloseOutside,
                onChange = onCloseOutside,
                icon = painterResource(R.drawable.ic_apps),
                detail = "A pen touch outside the card closes it at once instead of keeping the popup alive.",
            )
            Spacer(Modifier.height(4.dp))
            ValueSlider(
                label = "Icon size",
                value = prefs.iconSizeDp,
                valueRange = 40f..64f,
                valueText = "${prefs.iconSizeDp.roundToInt()} dp",
                onChange = onIconSize,
            )
        }

        // --- position --------------------------------------------------------
        SectionCard(title = "Icon position") {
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
                "These sliders and dragging the icon edit the same two values, so they can " +
                    "never disagree. You can also drag the icon directly over another app."
            )
        }

        // --- shape -----------------------------------------------------------
        SectionCard(title = "Menu shape") {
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
                    title = "Show labels",
                    checked = prefs.menuText,
                    onChange = onMenuText,
                    detail = "List only: draw the app name beside each icon.",
                )
            }
        }

        // --- look ------------------------------------------------------------
        SectionCard(title = "Look") {
            val looks = MenuLook.entries
            SegmentedOptions(
                options = looks.map { it.title },
                selectedIndex = looks.indexOf(prefs.menuLook).coerceAtLeast(0),
                onSelect = { onLook(looks[it]) },
            )
            Spacer(Modifier.height(6.dp))
            Note(lookDetail(prefs.menuLook))
        }

        // --- animation -------------------------------------------------------
        SectionCard(title = "Entrance animation") {
            val animations = MenuAnimation.entries
            SelectableTileGrid(
                items = animations.map { animation ->
                    Triple(animation.title, animationShort(animation), animation == prefs.menuAnimation)
                },
                onSelect = { onAnimation(animations[it]) },
            )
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
    "menu" -> "menu action"
    "palm" -> "palm switch"
    else -> "action"
}

private fun layoutDetail(layout: MenuLayout): String = when (layout) {
    MenuLayout.LIST -> "Card with names"
    MenuLayout.RADIAL -> "Bubbles around the icon"
    MenuLayout.GRID -> "Two-column icons"
    MenuLayout.STRIP -> "Single compact row"
    MenuLayout.FAN -> "Half-ring towards the middle"
}

private fun lookDetail(look: MenuLook): String = when (look) {
    MenuLook.DARK -> "Dark plates with white icons. Reads over anything."
    MenuLook.LIGHT -> "Light plates with dark icons, for a bright page."
    MenuLook.GLASS -> "Half see-through dark plates. Prettiest over text."
    MenuLook.AMOLED -> "Pure black plates with crisp white icons. Blends into dark apps."
    MenuLook.OCEAN -> "Deep blue plates with pale cyan icons."
    MenuLook.PAPER -> "Warm cream plates with dark brown icons. Easy on bright pages."
}

private fun animationShort(animation: MenuAnimation): String = when (animation) {
    MenuAnimation.SCALE -> "Spring from the icon"
    MenuAnimation.FADE -> "Quiet staggered fade"
    MenuAnimation.SLIDE -> "Glide from the icon"
    MenuAnimation.DROP -> "Settle from above"
    MenuAnimation.POP -> "Elastic punch-out"
    MenuAnimation.SPIN -> "Twirl into place"
    MenuAnimation.FLIP -> "Turn over on its axis"
}
