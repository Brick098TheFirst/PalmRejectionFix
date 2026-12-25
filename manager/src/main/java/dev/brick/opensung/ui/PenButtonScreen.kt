package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Slot

/**
 * Pen button: calibrate it once, then map tap / double / triple / hold.
 *
 * Calibration exists because the button is just an evdev key and the code is not
 * knowable in advance - the daemon listens for the actual press and reports it,
 * so nothing has to be typed in or guessed.
 */
@Composable
fun PenButtonScreen(
    prefs: Prefs,
    calibrating: Boolean,
    calibrateMessage: String?,
    onCalibrate: () -> Unit,
    onEditAction: (Gesture) -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenDialog(title = "Pen button", onDismiss = onDismiss) { modifier ->
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Button", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (prefs.penButtonCode == 0) {
                            "Ignored right now - calibrate to switch it back on"
                        } else {
                            "Key code 0x%x".format(prefs.penButtonCode)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (calibrateMessage != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = calibrateMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = onCalibrate, enabled = !calibrating) {
                            Text(if (calibrating) "Listening..." else "Calibrate")
                        }
                        if (calibrating) {
                            Spacer(Modifier.width(12.dp))
                            CircularProgressIndicator(Modifier.height(20.dp).width(20.dp))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Press Calibrate, hover the pen over the screen and press its " +
                            "side button. The app learns the key, so nothing is guessed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionTitle("What it does", "Tap a gesture to choose an action.")
            Gesture.entries.forEach { gesture ->
                ActionRow(
                    gesture = gesture,
                    action = prefs.action(gesture),
                    onClick = { onEditAction(gesture) },
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = "Apps you list under App exceptions can be excluded from the pen " +
                    "button separately from palm rejection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionRow(gesture: Gesture, action: Slot, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(gesture.title, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = actionTitle(action),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("Change", style = MaterialTheme.typography.labelLarge)
        }
    }
}

fun actionTitle(action: Slot): String = when (action.type) {
    "app" -> action.label.ifBlank { action.value }
    "screenshot" -> "Screenshot"
    "key" -> PenButton.keyTitle(action.value)
    else -> "Nothing"
}

/** What a gesture can be mapped to. */
@Composable
fun ActionPicker(
    gesture: Gesture,
    current: Slot,
    onPick: (Slot) -> Unit,
    onPickApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenDialog(title = gesture.title, onDismiss = onDismiss) { modifier ->
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            ChoiceRow(
                text = "Screenshot",
                selected = current.type == "screenshot",
                onClick = { onPick(Slot(type = "screenshot", label = "Screenshot")) },
            )
            PenButton.KEYS.forEach { (key, title, _) ->
                ChoiceRow(
                    text = title,
                    selected = current.type == "key" && current.value == key,
                    onClick = { onPick(Slot(type = "key", value = key, label = title)) },
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onPickApp) { Text("Open an app") }
                OutlinedButton(onClick = { onPick(Slot()) }) { Text("Nothing") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            if (selected) Text("Selected", style = MaterialTheme.typography.labelMedium)
        }
    }
}
