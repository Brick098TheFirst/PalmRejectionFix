package dev.brick.opensung.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.Slot

/**
 * The Samsung-style S Pen feature hub: every tool in one place, the pen-button map,
 * and the integrations that make captures and notes work together.
 */
@Composable
fun FeaturesTab(
    state: ManagerState,
    onRunAction: (Slot) -> Unit,
    onOpenDrawTest: () -> Unit,
    onEditGesture: (Gesture) -> Unit,
    onQuickNoteInNotes: (Boolean) -> Unit,
    onToggleAutoOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = state.prefs
    val features = listOf(
        Triple("Smart Select", "Crop, copy, save or pin an area to the screen", R.drawable.ic_screenshot) to Slot("select", label = "Smart select"),
        Triple("Screen Write", "Pen, highlighter, eraser and pressure-aware ink", R.drawable.ic_touch) to Slot("write", label = "Screen write"),
        Triple("Quick Note", "A new page in seconds, with Opensung Notes hand-off", R.drawable.ic_pen) to Slot("note", label = "Quick note"),
        Triple("Air Command", "The large command hub for every pen tool", R.drawable.ic_aircommand) to Slot("aircommand", label = "Air Command"),
        Triple("Magnifier", "Capture and zoom into the screen from 1x to 6x", R.drawable.ic_magnifier) to Slot("magnifier", label = "Magnifier"),
        Triple("Screenshot", "Android's own screenshot with thumbnail", R.drawable.ic_screenshot) to Slot("screenshot", label = "Screenshot"),
        Triple("Opensung Notes", "Open a blank note in the notes companion", R.drawable.ic_pen) to Slot("notes", label = "Opensung note"),
        Triple("Opensung Good Lock", "Samsung Good Lock-style root customization suite", R.drawable.ic_goodlock) to Slot("goodlock", label = "Opensung Good Lock"),
    )

    PageScroller(modifier) {
        // --- hero ------------------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.tertiaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.tertiaryContainer,
                                MaterialTheme.colorScheme.primaryContainer,
                            )
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 20.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(
                            icon = painterResource(R.drawable.ic_aircommand),
                            size = 54,
                            container = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.10f),
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "S Pen features",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                "Samsung-style commands, rebuilt for any Galaxy tablet and any pen.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge(
                            text = "Air Command",
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        StatusBadge(
                            text = if (state.screenshotService) "Capture ready" else "Root capture",
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        // --- feature launcher ------------------------------------------------
        SectionCard(title = "Launch a feature") {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                val cols = if (maxWidth >= 680.dp) 4 else 2
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    features.chunked(cols).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { (meta, slot) ->
                                FeatureTile(
                                    title = meta.first,
                                    detail = meta.second,
                                    icon = painterResource(meta.third),
                                    onClick = { onRunAction(slot) },
                                    modifier = Modifier.weight(1f),
                                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                                )
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            NavRow(
                title = "Draw test",
                detail = "Pen strokes, pressure, tilt and any finger leaks while the pen hovers.",
                icon = painterResource(R.drawable.ic_touch),
                trailing = "Open",
                onClick = onOpenDrawTest,
            )
            Note(
                "Smart Select and Screen Write also have a Pin button: the crop floats above other " +
                    "apps until the pen drags it away or its × is tapped."
            )
        }

        // --- button and gesture map -----------------------------------------
        SectionCard(title = "Pen button map") {
            Gesture.entries.forEach { gesture ->
                val action = prefs.action(gesture)
                NavRow(
                    title = gesture.title,
                    detail = actionTitle(action),
                    icon = painterResource(actionIcon(action)),
                    trailing = if (action.type.isEmpty()) "Assign" else "Edit",
                    onClick = { onEditGesture(gesture) },
                )
            }
            Note("Two taps, three taps, hold and four button-plus-motion swipes all work with a passive EMR pen.")
        }

        // --- integrations and behaviour -------------------------------------
        SectionCard(title = "Feature behaviour") {
            ToggleRow(
                title = "Quick Note opens Opensung Notes",
                checked = prefs.quickNoteInNotes,
                onChange = onQuickNoteInNotes,
                icon = painterResource(R.drawable.ic_pen),
                detail = "When installed, Quick Note creates a fresh .xnote instead of the built-in page.",
            )
            ToggleRow(
                title = "Air-command style menu",
                checked = prefs.autoOpenMenu,
                onChange = onToggleAutoOpen,
                icon = painterResource(R.drawable.ic_aircommand),
                detail = "Show the floating menu immediately when the S Pen enters hover range.",
            )
            InfoRow("Opensung Notes", if (state.notesInstalled) "Installed — note hand-off ready" else "Not installed — built-in page used")
            InfoRow("Opensung Good Lock", if (state.goodLockInstalled) "Installed — root customization suite ready" else "Not installed — get it from GitHub")
            InfoRow("Edge panel", if (prefs.edgeEnabled) "Shown on the ${prefs.edgeSide} edge" else "Off")
            InfoRow("Screen capture", if (state.screenshotService) "Accessibility frame capture connected" else "Root screencap fallback")
            InfoRow("Floating pen button", if (prefs.iconEnabled) "On · ${prefs.buttonTheme.title}" else "Hidden")
        }

        // --- S Pen hardware features ----------------------------------------
        SectionCard(title = "Pen capabilities") {
            InfoRow("Device", state.status["pen_device"] ?: "Waiting for the pen")
            InfoRow("Driver", "${state.penDriver()} · ${state.penPath()}")
            InfoRow("Pressure", if (state.hasPressure()) {
                state.pressureMax().let { if (it > 0) "Supported · max $it" else "Supported" }
            } else "Not reported")
            InfoRow("Tilt", if (state.hasTilt()) "Supported (ABS_TILT_X/Y)" else "Not reported by this digitiser")
            InfoRow("Side button", state.penButton())
            InfoRow("Battery", state.batterySummary())
        }
    }
}
