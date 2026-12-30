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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Slot

/**
 * The S Pen dashboard: live pen state in one expressive hero, the switches people
 * touch most, and every Air Command tool one tap away.
 */
@Composable
fun HomeTab(
    state: ManagerState,
    onTogglePalm: (Boolean) -> Unit,
    onToggleIcon: (Boolean) -> Unit,
    onToggleAutoOpen: (Boolean) -> Unit,
    onRunAction: (Slot) -> Unit,
    onOpenDrawTest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocking = state.status["state"] == "blocking"
    val prefs = state.prefs
    PageScroller(modifier) {
        // --- expressive hero ------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.tertiaryContainer,
                            )
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 20.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(
                            icon = painterResource(R.drawable.ic_stylus),
                            size = 58,
                            container = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Opensung Manager",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = if (state.enabled) {
                                    "Palm rejection, drivers, Air Command and the floating pen button"
                                } else {
                                    "Paused — fingers are never blocked"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusBadge(
                            text = if (blocking) "Blocking now" else if (state.daemonRunning) "Ready" else "Daemon off",
                            container = if (blocking) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = if (blocking) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        StatusBadge(
                            text = state.penTypeSummary(),
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        StatusBadge(
                            text = state.batterySummary(),
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        // --- live metrics ---------------------------------------------------
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            MetricCard(
                label = "Pen driver",
                value = state.penDriver(),
                modifier = Modifier.weight(1f),
            )
            MetricCard(
                label = "Fingers caught",
                value = state.status["swallowed_touch_events"] ?: "0",
                modifier = Modifier.weight(1f),
            )
            MetricCard(
                label = "Battery",
                value = state.batterySummary(),
                modifier = Modifier.weight(1f),
            )
        }

        // --- quick switches --------------------------------------------------
        SectionCard(title = "Quick switches") {
            ToggleRow(
                title = "Palm rejection",
                checked = state.enabled,
                onChange = onTogglePalm,
                icon = painterResource(R.drawable.ic_palm),
                detail = "Block finger input while the S Pen hovers.",
            )
            ToggleRow(
                title = "Floating S Pen button",
                checked = prefs.iconEnabled,
                onChange = onToggleIcon,
                icon = painterResource(R.drawable.ic_pen),
                detail = "${prefs.buttonTheme.title} finish · ${prefs.menuLayout.title} menu",
            )
            ToggleRow(
                title = "Air-command style menu",
                checked = prefs.autoOpenMenu,
                onChange = onToggleAutoOpen,
                icon = painterResource(R.drawable.ic_aircommand),
                detail = "Open the pen menu as soon as the pen enters hover range.",
            )
        }

        // --- quick actions ---------------------------------------------------
        SectionCard(title = "Air Command & tools") {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                val cols = if (maxWidth >= 680.dp) 4 else 2
                val items = listOf(
                    Triple("Smart Select", "Crop and pin", R.drawable.ic_screenshot) to Slot("select", label = "Smart select"),
                    Triple("Screen Write", "Annotate a shot", R.drawable.ic_touch) to Slot("write", label = "Screen write"),
                    Triple("Quick Note", "Write instantly", R.drawable.ic_pen) to Slot("note", label = "Quick note"),
                    Triple("Air Command", "All pen tools", R.drawable.ic_aircommand) to Slot("aircommand", label = "Air Command"),
                    Triple("Magnifier", "Zoom the screen", R.drawable.ic_magnifier) to Slot("magnifier", label = "Magnifier"),
                    Triple("Screenshot", "System capture", R.drawable.ic_screenshot) to Slot("screenshot", label = "Screenshot"),
                    Triple("Opensung Notes", "New blank note", R.drawable.ic_pen) to Slot("notes", label = "Opensung note"),
                    Triple("Good Lock", "Customize Android", R.drawable.ic_goodlock) to Slot("goodlock", label = "Opensung Good Lock"),
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items.chunked(cols).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { (meta, slot) ->
                                FeatureTile(
                                    title = meta.first,
                                    detail = meta.second,
                                    icon = painterResource(meta.third),
                                    onClick = { onRunAction(slot) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            Note("Every tile is also assignable to the floating menu or any pen-button gesture.")
        }

        // --- current look ----------------------------------------------------
        SectionCard(title = "Current look") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                ButtonThemeSwatch(theme = prefs.buttonTheme, size = 52, halo = prefs.iconGlow)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Button · ${prefs.buttonTheme.title}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Colour · ${prefs.menuLook.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Animation · ${prefs.menuAnimation.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ColorThemeSwatch(prefs.menuLook, size = 46)
            }
            NavRow(
                title = "Draw test",
                detail = "Prove palm rejection and S Pen pressure in twenty seconds.",
                icon = painterResource(R.drawable.ic_touch),
                trailing = "Open",
                onClick = onOpenDrawTest,
            )
        }
    }
}
