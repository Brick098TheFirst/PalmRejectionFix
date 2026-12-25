package dev.brick.opensung.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot

/**
 * The manager.
 *
 * Insets: the activity is edge-to-edge (targetSdk 35+ forces it), so every screen
 * here pads itself - Scaffold hands its inner padding to the list, the list adds
 * its own bottom padding, and no control is ever drawn under the navigation bar,
 * the gesture pill or the status bar. This is what most hand-rolled apps get
 * wrong, and it is why the buttons here sit inside the safe area rather than
 * behind it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerScreen(
    state: ManagerState,
    onTogglePalmRejection: (Boolean) -> Unit,
    onToggleIcon: (Boolean) -> Unit,
    onEdge: (Boolean) -> Unit,
    onPosition: (Float) -> Unit,
    onSlotClick: (Int) -> Unit,
    onClearSlot: (Int) -> Unit,
    onRefresh: () -> Unit,
    onRequestOverlay: () -> Unit,
    onStartService: () -> Unit,
    onOpenPointer: () -> Unit,
    onOpenButtons: () -> Unit,
    onOpenExceptions: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("opensung") })
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = inner.calculateTopPadding() + 8.dp,
                // the extra bottom space keeps the last control clear of the
                // gesture bar even when the list is scrolled to the end
                bottom = inner.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                StatusCard(state)
            }

            item {
                SectionCard(title = "Palm rejection") {
                    ToggleRow(
                        title = "Block fingers while the pen hovers",
                        subtitle = if (state.enabled) {
                            "On - touch is taken away from Android while the pen is in range"
                        } else {
                            "Off - the daemon is stopped, the pen menu still works"
                        },
                        checked = state.enabled,
                        onCheckedChange = onTogglePalmRejection,
                    )
                    if (!state.daemonRunning) {
                        Text(
                            text = "The daemon is not running. Check the Action button in Magisk, " +
                                "or the log below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            item {
                SectionCard(title = "Pen menu") {
                    ToggleRow(
                        title = "Show the pen icon",
                        subtitle = "Stays on screen while you use the pen and hides 10 seconds " +
                            "after the pen leaves the screen",
                        checked = state.prefs.iconEnabled,
                        onCheckedChange = onToggleIcon,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    ToggleRow(
                        title = "Put the icon on the left edge",
                        subtitle = if (state.prefs.leftEdge) {
                            "Left edge"
                        } else {
                            "Right edge (default)"
                        },
                        checked = state.prefs.leftEdge,
                        onCheckedChange = onEdge,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(
                        text = "Vertical position",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Slider(
                        value = state.prefs.verticalFraction,
                        onValueChange = onPosition,
                        valueRange = 0f..1f,
                    )
                    Text(
                        text = "${(state.prefs.verticalFraction * 100).toInt()} % down the screen",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(title = "Menu shortcuts") {
                    Text(
                        text = "Up to ${Prefs.SLOT_COUNT}. Tap a slot to choose an app or the " +
                            "screenshot action.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    state.prefs.slots.forEachIndexed { index, slot ->
                        SlotRow(
                            index = index,
                            slot = slot,
                            onClick = { onSlotClick(index) },
                            onClear = { onClearSlot(index) },
                        )
                    }
                }
            }

            item {
                SectionCard(title = "Pen tools") {
                    NavRow(
                        title = "Hover pointer",
                        subtitle = if (state.prefs.pointerEnabled) {
                            "On - ${state.prefs.pointerKind.title.lowercase()}, " +
                                "${state.prefs.pointerSizeDp} dp"
                        } else {
                            "Off - draw a cursor under the pen, or use your own image"
                        },
                        onClick = onOpenPointer,
                    )
                    NavRow(
                        title = "Pen button",
                        subtitle = if (state.prefs.penButtonCode == 0) {
                            "Ignored - calibrate it to map tap, double, triple and hold"
                        } else {
                            "Key 0x%x - %d of 4 gestures mapped".format(
                                state.prefs.penButtonCode,
                                state.prefs.penActions.size,
                            )
                        },
                        onClick = onOpenButtons,
                    )
                    NavRow(
                        title = "App exceptions",
                        subtitle = "${state.prefs.exemptPalm.size} app(s) keep finger input, " +
                            "${state.prefs.exemptButton.size} ignore the pen button",
                        onClick = onOpenExceptions,
                    )
                }
            }

            item {
                SectionCard(title = "Permissions and service") {
                    InfoRow(
                        label = "Draw over apps",
                        value = if (state.canDraw) "granted by the module" else "not granted",
                    )
                    InfoRow(
                        label = "Root",
                        value = when (state.rootState) {
                            RootState.Granted -> "granted"
                            RootState.Denied -> "refused - settings cannot be changed"
                            RootState.Unknown -> "not checked yet"
                        },
                    )
                    InfoRow(
                        label = "Hover service",
                        value = if (state.serviceRunning) "running" else "not running",
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!state.canDraw) {
                            // only reachable on a hand-installed APK: the module
                            // grants this through appops as root
                            FilledTonalButton(onClick = onRequestOverlay) {
                                Text("Grant overlay")
                            }
                        }
                        if (!state.serviceRunning) {
                            FilledTonalButton(onClick = onStartService) {
                                Text("Start service")
                            }
                        }
                        TextButton(onClick = onRefresh) { Text("Refresh") }
                    }
                }
            }

            if (state.status.isNotEmpty()) {
                item {
                    SectionCard(title = "Daemon status") {
                        state.status.entries.take(14).forEach { (key, value) ->
                            InfoRow(label = key.replace('_', ' '), value = value.ifBlank { "-" })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(state: ManagerState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = state.headline(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = state.detail(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("Open", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotRow(
    index: Int,
    slot: Slot,
    onClick: () -> Unit,
    onClear: () -> Unit,
) {
    val filled = slot.type.isNotEmpty()
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${index + 1}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(24.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = when (slot.type) {
                        "app" -> slot.label.ifBlank { slot.value }
                        "screenshot" -> "Screenshot"
                        else -> "Empty"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (slot.type == "app" && slot.value.isNotEmpty()) {
                    Text(
                        text = slot.value,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (filled) {
                TextButton(onClick = onClear) { Text("Clear") }
            } else {
                Spacer(Modifier.size(8.dp))
            }
        }
    }
}
