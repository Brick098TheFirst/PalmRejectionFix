package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.Prefs

/**
 * The pen: what the side button does.
 *
 * The cursor is not here: it is a static framework overlay, chosen with the volume
 * keys while the module flashes, and a static overlay cannot be swapped without a
 * reboot - so a setting for it would be a lie.
 */
@Composable
fun PenTab(
    prefs: Prefs,
    state: ManagerState,
    onEditGesture: (Gesture) -> Unit,
    onOpenDrawTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        SectionCard(title = "Pen button") {
            NavRow(
                title = "Button",
                detail = state.penButton(),
                icon = painterResource(R.drawable.ic_touch),
                onClick = {},
            )
            Spacer(Modifier.height(4.dp))
            Gesture.entries.forEach { gesture ->
                NavRow(
                    title = gesture.title,
                    detail = actionTitle(prefs.action(gesture)),
                    onClick = { onEditGesture(gesture) },
                )
            }
        }

        SectionCard(title = "Test") {
            NavRow(
                title = "Draw test",
                detail = "Pen draws, a finger must not - counts anything that leaks through",
                icon = painterResource(R.drawable.ic_touch),
                onClick = onOpenDrawTest,
            )
        }
    }
}

fun actionTitle(action: dev.brick.opensung.core.Slot): String = when (action.type) {
    "app" -> action.label.ifBlank { action.value }
    "screenshot" -> "Screenshot"
    "key" -> dev.brick.opensung.core.PenButton.keyTitle(action.value)
    "menu" -> "Pen menu"
    "palm" -> "Palm rejection"
    else -> "Nothing"
}
