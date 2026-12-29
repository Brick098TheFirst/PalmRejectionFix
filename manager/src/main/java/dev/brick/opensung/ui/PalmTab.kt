package dev.brick.opensung.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R

/** One choice a config key can take: what it says, what it writes, what it means. */
data class ConfigOption(val title: String, val value: String, val detail: String)

/**
 * The palm-rejection dashboard: live state first, then the few switches that change
 * daemon behaviour, with diagnostics and maintenance below.
 */
@Composable
fun PalmTab(
    state: ManagerState,
    onToggle: (Boolean) -> Unit,
    onConfig: (String, String) -> Unit,
    onOpenExceptions: () -> Unit,
    onReset: () -> Unit,
    onFixFingers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = state.config
    val blocking = state.status["state"] == "blocking"
    val penTypeIndex = PEN_TYPES.indexOfFirst { it.value == config["pen_type"] }.coerceAtLeast(0)
    val releaseIndex = RELEASE.indexOfFirst { it.value == config["release_ms"] }.coerceAtLeast(2)
    val staleIndex = STALE.indexOfFirst { it.value == config["stale_release_ms"] }.coerceAtLeast(0)

    PageScroller(modifier) {
        // --- hero status ----------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = if (state.enabled) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            border = BorderStroke(
                1.dp,
                if (state.enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(
                        icon = painterResource(R.drawable.ic_palm),
                        size = 48,
                        container = if (state.enabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        tint = if (state.enabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Palm rejection",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.enabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                        Text(
                            text = if (state.enabled) "Fingers are blocked while the S Pen hovers"
                            else "Disabled — fingers are never blocked",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.enabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Switch(checked = state.enabled, onCheckedChange = onToggle)
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(
                        text = if (blocking) "Blocking now" else "Idle",
                        container = if (blocking) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
                        },
                        content = if (blocking) {
                            MaterialTheme.colorScheme.onPrimary
                        } else if (state.enabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    StatusBadge(
                        text = state.penTypeSummary(),
                        container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                        content = if (state.enabled) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // --- live metrics ---------------------------------------------------
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            MetricCard(
                label = "Pen device",
                value = state.status["pen_device"] ?: "—",
                modifier = Modifier.weight(1f),
            )
            MetricCard(
                label = "Fingers caught",
                value = state.status["swallowed_touch_events"] ?: "0",
                modifier = Modifier.weight(1f),
            )
            MetricCard(
                label = "State",
                value = state.status["state"] ?: "idle",
                modifier = Modifier.weight(1f),
            )
        }

        // --- pen ------------------------------------------------------------
        SectionCard(title = "Pen") {
            SegmentedOptions(
                options = PEN_TYPES.map { it.title },
                selectedIndex = penTypeIndex,
                onSelect = { onConfig("pen_type", PEN_TYPES[it].value) },
            )
            Spacer(Modifier.height(6.dp))
            Note(PEN_TYPES[penTypeIndex].detail)
        }

        // --- blocking timings ----------------------------------------------
        SectionCard(title = "Blocking") {
            SectionTitle("Fingers return after")
            SegmentedOptions(
                options = RELEASE.map { it.title },
                selectedIndex = releaseIndex,
                onSelect = { onConfig("release_ms", RELEASE[it].value) },
            )
            Spacer(Modifier.height(6.dp))
            Note(RELEASE[releaseIndex].detail)
            Spacer(Modifier.height(10.dp))
            SectionTitle("Stuck-pen safety release")
            SegmentedOptions(
                options = STALE.map { it.title },
                selectedIndex = staleIndex,
                onSelect = { onConfig("stale_release_ms", STALE[it].value) },
            )
            Spacer(Modifier.height(6.dp))
            Note(STALE[staleIndex].detail)
            Spacer(Modifier.height(6.dp))
            ToggleRow(
                title = "Release when the screen is off",
                checked = config["watch_screen"] != "0",
                onChange = { on -> onConfig("watch_screen", if (on) "1" else "0") },
                detail = "Stops a pen resting on a sleeping tablet from eating the touch that wakes it.",
                icon = painterResource(R.drawable.ic_screenshot),
            )
            ToggleRow(
                title = "Ignore a docked pen",
                checked = config["skip_while_docked"] != "0",
                onChange = { on -> onConfig("skip_while_docked", if (on) "1" else "0") },
                detail = "A charging Bluetooth pen on the back of the tablet does not block.",
                icon = painterResource(R.drawable.ic_stylus),
            )
        }

        // --- live details ---------------------------------------------------
        SectionCard(title = "Live details") {
            InfoRow(
                title = "Hover timeout",
                detail = state.status["hover_idle_ms"]
                    ?.let { "$it ms of silence before the pen counts as gone" }
                    ?: "read from the daemon",
            )
            InfoRow(
                title = "Last decision",
                detail = state.status["not_blocking_because"]?.takeIf { it != "-" }
                    ?: "blocking normally",
            )
            InfoRow(
                title = "Pen button",
                detail = state.status["pen_button"] ?: "auto (no button seen yet)",
            )
        }

        // --- shortcuts ------------------------------------------------------
        SectionCard(title = "Apps & maintenance") {
            NavRow(
                title = "App exceptions",
                detail = "${state.prefs.exemptPalm.size} apps keep finger input",
                icon = painterResource(R.drawable.ic_apps),
                onClick = onOpenExceptions,
            )
            NavRow(
                title = "Reset to shipped defaults",
                detail = "Rewrites config.conf; your app exceptions are kept",
                icon = painterResource(R.drawable.ic_restart),
                onClick = onReset,
            )
        }

        SectionCard(title = "Stuck?") {
            NavRow(
                title = "Finger input does not come back",
                detail = "Restart the daemon, which releases the touchscreen. Use it only when the hand stops working with the pen away.",
                icon = painterResource(R.drawable.ic_restart),
                onClick = onFixFingers,
            )
        }
    }
}

/** What an S Pen is, in the three cases the daemon understands. */
internal val PEN_TYPES = listOf(
    ConfigOption(
        title = "Auto",
        value = "auto",
        detail = "Detected from the kernel: a pen that reports charging is a Bluetooth pen, " +
            "one that never does is a passive EMR pen.",
    ),
    ConfigOption(
        title = "No battery",
        value = "emr",
        detail = "The passive pen that comes with the tablet: no Bluetooth, no pairing, " +
            "blocked as soon as it hovers.",
    ),
    ConfigOption(
        title = "Bluetooth",
        value = "bt",
        detail = "S Pen Pro or the pen of a Note/S-series: it sleeps when docked, so the " +
            "release timings are longer to match.",
    ),
)

/** How long finger input stays blocked after the pen leaves hover range. */
internal val RELEASE = listOf(
    ConfigOption("Instant", "0", "Fingers work the moment the pen leaves - can flicker while drawing."),
    ConfigOption("Quick", "80", "80 ms: snappy, still tolerates a brief loss of hover."),
    ConfigOption("Balanced", "auto", "auto: 120 ms for a passive pen, 300 ms for a Bluetooth pen."),
    ConfigOption("Sticky", "300", "300 ms: safest while drawing, fingers wait a beat longer."),
    ConfigOption("Long", "600", "600 ms: keeps fingers out during brief pen lifts over the panel."),
)

/**
 * Safety release for a digitiser that loses the "pen left" report (or a pen whose
 * sensor holds BTN_TOOL_PEN). After this much total pen silence with no contact,
 * fingers are given back even if the tool bit still reads as set.
 */
internal val STALE = listOf(
    ConfigOption("Auto", "auto", "auto: 8 s for a passive pen, 12 s for a Bluetooth pen."),
    ConfigOption("5 s", "5000", "5 seconds: recovers stuck fingers fastest, may release a very still hover."),
    ConfigOption("15 s", "15000", "15 seconds: generous for slow writing, still self-heals."),
    ConfigOption("Off", "0", "Never release on silence alone - only when the driver reports the pen gone."),
)
