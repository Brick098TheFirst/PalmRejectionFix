package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Slot

/** What one pen-button gesture does. */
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
                .padding(horizontal = 12.dp)
        ) {
            NavRow(
                title = "Screenshot",
                detail = if (current.type == "screenshot") "Selected" else null,
                onClick = { onPick(Slot(type = "screenshot", label = "Screenshot")) },
            )
            NavRow(
                title = "Pen menu",
                detail = if (current.type == "menu") "Selected" else "Open or close the icon's menu",
                onClick = { onPick(Slot(type = "menu", label = "Pen menu")) },
            )
            NavRow(
                title = "Palm rejection",
                detail = if (current.type == "palm") "Selected" else "Turn the whole feature on or off",
                onClick = { onPick(Slot(type = "palm", label = "Palm rejection")) },
            )
            PenButton.KEYS.forEach { (key, title, _) ->
                NavRow(
                    title = title,
                    detail = if (current.type == "key" && current.value == key) "Selected" else null,
                    onClick = { onPick(Slot(type = "key", value = key, label = title)) },
                )
            }
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(onClick = onPickApp, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("Open an app")
            }
            Spacer(Modifier.height(6.dp))
            FilledTonalButton(
                onClick = { onPick(Slot()) },
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                Text("Nothing")
            }
        }
    }
}
