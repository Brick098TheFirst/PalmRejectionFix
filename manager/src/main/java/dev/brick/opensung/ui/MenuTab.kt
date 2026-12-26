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
    onEdge: (Boolean) -> Unit,
    onPosition: (Float) -> Unit,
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
            Note("Tap an empty slot to choose an app. Tap a filled one to clear it.")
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
            Text(
                text = "Edge",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 14.dp, top = 6.dp),
            )
            ChipRow(
                options = listOf("Left", "Right"),
                selectedIndex = if (prefs.leftEdge) 0 else 1,
                onSelect = { onEdge(it == 0) },
                perRow = 2,
            )
            Text(
                text = "Position",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 14.dp, top = 12.dp),
            )
            Slider(
                value = prefs.verticalFraction,
                onValueChange = onPosition,
                valueRange = 0f..1f,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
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
