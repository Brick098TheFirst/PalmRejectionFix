package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Slot

/**
 * What one pen-button gesture does, in two groups that say what they are: system actions
 * this app performs itself, and apps it launches.
 *
 * The split exists because "screenshot" was hiding in a flat list next to apps and keys -
 * it is neither, and nobody looking for it knew where it had gone.
 */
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
            SectionTitle("System actions")
            NavRow(
                title = "Screenshot",
                detail = if (current.type == "screenshot") {
                    "Selected - Android's own screenshot"
                } else {
                    "Android's screenshot: flash, thumbnail, editor"
                },
                icon = painterResource(R.drawable.ic_screenshot),
                onClick = { onPick(Slot(type = "screenshot", label = "Screenshot")) },
            )
            NavRow(
                title = "Pen menu",
                detail = if (current.type == "menu") "Selected" else "Open or close the icon's menu",
                icon = painterResource(R.drawable.ic_apps),
                onClick = { onPick(Slot(type = "menu", label = "Pen menu")) },
            )
            NavRow(
                title = "Palm rejection",
                detail = if (current.type == "palm") "Selected" else "Turn the whole feature on or off",
                icon = painterResource(R.drawable.ic_palm),
                onClick = { onPick(Slot(type = "palm", label = "Palm rejection")) },
            )
            PenButton.KEYS.forEach { (key, title, _) ->
                NavRow(
                    title = title,
                    detail = if (current.type == "key" && current.value == key) "Selected" else null,
                    icon = painterResource(R.drawable.ic_keyboard),
                    onClick = { onPick(Slot(type = "key", value = key, label = title)) },
                )
            }

            SectionTitle("Apps")
            NavRow(
                title = "Choose an app",
                detail = if (current.type == "app") {
                    "Selected: ${current.label.ifBlank { current.value }}"
                } else {
                    "Launch something from the menu"
                },
                icon = painterResource(R.drawable.ic_apps),
                onClick = onPickApp,
            )
            NavRow(
                title = "Nothing",
                detail = if (current.type.isEmpty()) "Selected" else "Leave this gesture unused",
                onClick = { onPick(Slot()) },
            )
        }
    }
}
