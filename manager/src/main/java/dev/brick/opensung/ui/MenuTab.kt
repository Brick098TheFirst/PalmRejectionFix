package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot

/** The floating menu and the icon itself. */
@Composable
fun MenuTab(
    prefs: Prefs,
    onSlotClick: (Int) -> Unit,
    onClearSlot: (Int) -> Unit,
    onToggleIcon: (Boolean) -> Unit,
    onToggleIdleHide: (Boolean) -> Unit,
    onPosition: (Float, Float) -> Unit,
    onLayout: (MenuLayout) -> Unit,
    onMenuText: (Boolean) -> Unit,
    onAnimation: (MenuAnimation) -> Unit,
    onLook: (MenuLook) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        SectionCard(title = "Menu") {
            prefs.slots.forEachIndexed { index, slot ->
                NavRow(
                    title = slotTitle(slot),
                    detail = if (slot.type.isEmpty()) "Empty" else null,
                    icon = painterResource(R.drawable.ic_apps),
                    onClick = { if (slot.type.isEmpty()) onSlotClick(index) else onClearSlot(index) },
                )
            }
            Note(
                "Tap an empty entry to choose what it does - an app, or a system action " +
                    "like Screenshot. Tap a filled one to clear it."
            )
        }

        SectionCard(title = "Icon") {
            ToggleRow(
                title = "Show icon",
                checked = prefs.iconEnabled,
                onChange = onToggleIcon,
            )
            ToggleRow(
                title = "Hide when idle",
                checked = prefs.iconIdleHide,
                onChange = onToggleIdleHide,
                detail = "Off: the icon stays on screen, so a finger can use it too. On: it " +
                    "fades ten seconds after the pen stops, and only a pen brings it back.",
            )
            Note(
                "Drag the icon anywhere on screen and it stays there - these two sliders " +
                    "are the same position, for when you want it exact."
            )
            Text(
                text = "Across",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 14.dp, top = 12.dp),
            )
            Slider(
                value = prefs.xFraction,
                onValueChange = { onPosition(it, prefs.yFraction) },
                valueRange = 0f..1f,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
            Text(
                text = "Down",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 14.dp, top = 12.dp),
            )
            Slider(
                value = prefs.yFraction,
                onValueChange = { onPosition(prefs.xFraction, it) },
                valueRange = 0f..1f,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        }

        SectionCard(title = "Menu style") {
            SectionTitle("Shape")
            ChipRow(
                options = MenuLayout.entries.map { it.title },
                selectedIndex = MenuLayout.entries.indexOf(prefs.menuLayout).coerceAtLeast(0),
                onSelect = { onLayout(MenuLayout.entries[it]) },
                perRow = 4,
            )
            Note(
                when (prefs.menuLayout) {
                    MenuLayout.LIST ->
                        "A card beside the icon: the app's icon and its name, one per row."
                    MenuLayout.RADIAL ->
                        "A ring of entries around the icon, as many as you have slots - up to " +
                            "eight. Icons only, and the icon moves aside if the ring would run " +
                            "off the screen."
                    MenuLayout.GRID ->
                        "A two-column card of icons. No names, so it stays out of the way."
                    MenuLayout.STRIP ->
                        "One row of icons beside the icon. The smallest menu there is."
                }
            )
            if (prefs.menuLayout.hasLabels) {
                ToggleRow(
                    title = "Labels",
                    checked = prefs.menuText,
                    onChange = onMenuText,
                    detail = "Off: the app's icon alone, no name beside it.",
                )
            }

            SectionTitle("Look")
            ChipRow(
                options = MenuLook.entries.map { it.title },
                selectedIndex = MenuLook.entries.indexOf(prefs.menuLook).coerceAtLeast(0),
                onSelect = { onLook(MenuLook.entries[it]) },
                perRow = 3,
            )
            Note(
                when (prefs.menuLook) {
                    MenuLook.DARK -> "Dark plates with white icons. Reads over anything."
                    MenuLook.LIGHT -> "Light plates with dark icons, for a bright page."
                    MenuLook.GLASS -> "Half see-through dark plates. Prettiest over text."
                }
            )

            SectionTitle("Animation")
            ChipRow(
                options = MenuAnimation.entries.map { it.title },
                selectedIndex = MenuAnimation.entries.indexOf(prefs.menuAnimation).coerceAtLeast(0),
                onSelect = { onAnimation(MenuAnimation.entries[it]) },
                perRow = 4,
            )
            Note(prefs.menuAnimation.detail)
        }
    }
}

private fun slotTitle(slot: Slot): String = when (slot.type) {
    "app" -> slot.label.ifBlank { slot.value }
    "screenshot" -> "Screenshot"
    "key" -> dev.brick.opensung.core.PenButton.keyTitle(slot.value)
    "menu" -> "Pen menu"
    "palm" -> "Palm rejection"
    "" -> "Add"
    else -> slot.type
}
