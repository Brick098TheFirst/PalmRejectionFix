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
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Slot

/**
 * One choice for a menu shortcut or a pen gesture. Choices are grouped by intent - S Pen
 * tools, screen tools, system actions, keys, apps - and the current choice is highlighted.
 */
@Composable
fun ActionPicker(
    title: String,
    current: Slot,
    onPick: (Slot) -> Unit,
    onPickApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenDialog(title = title, onDismiss = onDismiss) { modifier ->
        Column(
            modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            SectionCard(title = "S Pen capture tools") {
                NavRow(
                    title = "Smart select",
                    detail = "Capture an area with rectangle, oval or lasso — copy, save, share or pin it.",
                    icon = painterResource(R.drawable.ic_screenshot),
                    selected = current.type == "select",
                    onClick = { onPick(Slot(type = "select", label = "Smart select")) },
                )
                NavRow(
                    title = "Screen write",
                    detail = "Annotate a screenshot with pressure-aware pen, highlighter, eraser and eyedropper.",
                    icon = painterResource(R.drawable.ic_touch),
                    selected = current.type == "write",
                    onClick = { onPick(Slot(type = "write", label = "Screen write")) },
                )
                NavRow(
                    title = "Quick note",
                    detail = "Opens a fresh note in Opensung Notes when installed, otherwise a built-in pen page.",
                    icon = painterResource(R.drawable.ic_pen),
                    selected = current.type == "note",
                    onClick = { onPick(Slot(type = "note", label = "Quick note")) },
                )
            }

            SectionCard(title = "Air Command hub") {
                NavRow(
                    title = "Air Command",
                    detail = "Open the full-screen S Pen command centre with every tool one tap away.",
                    icon = painterResource(R.drawable.ic_aircommand),
                    selected = current.type == "aircommand",
                    onClick = { onPick(Slot(type = "aircommand", label = "Air Command")) },
                )
                NavRow(
                    title = "Magnifier",
                    detail = "Capture the screen and zoom into it with the S Pen, 1x to 6x.",
                    icon = painterResource(R.drawable.ic_magnifier),
                    selected = current.type == "magnifier",
                    onClick = { onPick(Slot(type = "magnifier", label = "Magnifier")) },
                )
                NavRow(
                    title = "Opensung Good Lock",
                    detail = "Open the Samsung Good Lock-style customization suite (QuickStar, NavStar, MultiStar, Sound Assistant).",
                    icon = painterResource(R.drawable.ic_goodlock),
                    selected = current.type == "goodlock",
                    onClick = { onPick(Slot(type = "goodlock", label = "Opensung Good Lock")) },
                )
            }

            SectionCard(title = "Opensung Notes") {
                NavRow(
                    title = "New note in Opensung Notes",
                    detail = "Open a blank note straight in the companion notes app, without the capture page.",
                    icon = painterResource(R.drawable.ic_pen),
                    selected = current.type == "notes",
                    onClick = { onPick(Slot(type = "notes", label = "Opensung note")) },
                )
            }

            SectionCard(title = "System actions") {
                NavRow(
                    title = "Screenshot",
                    detail = "Android's own screenshot: flash, thumbnail and editor.",
                    icon = painterResource(R.drawable.ic_screenshot),
                    selected = current.type == "screenshot",
                    onClick = { onPick(Slot(type = "screenshot", label = "Screenshot")) },
                )
                NavRow(
                    title = "Pen menu",
                    detail = "Open or close the floating button's menu.",
                    icon = painterResource(R.drawable.ic_apps),
                    selected = current.type == "menu",
                    onClick = { onPick(Slot(type = "menu", label = "Pen menu")) },
                )
                NavRow(
                    title = "Palm rejection",
                    detail = "Flip the master switch without opening the app.",
                    icon = painterResource(R.drawable.ic_palm),
                    selected = current.type == "palm",
                    onClick = { onPick(Slot(type = "palm", label = "Palm rejection")) },
                )
            }

            SectionCard(title = "Key actions") {
                PenButton.KEYS.forEach { (key, title, _) ->
                    NavRow(
                        title = title,
                        icon = painterResource(R.drawable.ic_keyboard),
                        selected = current.type == "key" && current.value == key,
                        onClick = { onPick(Slot(type = "key", value = key, label = title)) },
                    )
                }
            }

            SectionCard(title = "Apps") {
                NavRow(
                    title = "Choose an app",
                    detail = if (current.type == "app") {
                        "Selected: ${current.label.ifBlank { current.value }}"
                    } else {
                        "Launch an installed app."
                    },
                    icon = painterResource(R.drawable.ic_apps),
                    selected = current.type == "app",
                    onClick = onPickApp,
                )
            }

            SectionCard(title = "None") {
                NavRow(
                    title = "Nothing",
                    detail = "Leave this shortcut or gesture unassigned.",
                    icon = painterResource(R.drawable.ic_restart),
                    selected = current.type.isEmpty(),
                    onClick = { onPick(Slot()) },
                )
            }
        }
    }
}
