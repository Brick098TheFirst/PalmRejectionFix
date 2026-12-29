package dev.brick.opensung.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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

/**
 * S Pen driver centre: which kernel driver and event nodes were found, what the
 * digitiser can report, battery/dock state, ready-made tuning profiles and the advanced
 * timing controls that used to live only in config.conf.
 */
@Composable
fun DriversTab(
    state: ManagerState,
    onConfig: (String, String) -> Unit,
    onApplyConfig: (Map<String, String>) -> Unit,
    onReset: () -> Unit,
    onFixFingers: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = state.config
    val penTypeIndex = PEN_TYPES.indexOfFirst { it.value == config["pen_type"] }.coerceAtLeast(0)
    val hoverIdleIndex = HOVER_IDLE.indexOfFirst { it.value == config["hover_idle_ms"] }.coerceAtLeast(0)
    val buttonIndex = BUTTON_CODES.indexOfFirst { it.value == config["pen_button_code"] }.coerceAtLeast(0)

    PageScroller(modifier) {
        // --- hero ------------------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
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
                                MaterialTheme.colorScheme.secondaryContainer,
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 20.dp),
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(
                            icon = painterResource(R.drawable.ic_driver),
                            size = 54,
                            container = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.10f),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "S Pen drivers",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                "Kernel nodes, pen detection, pressure axes and tuning",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge(
                            text = state.penDriver(),
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        StatusBadge(
                            text = state.penTypeSummary(),
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        StatusBadge(
                            text = state.batterySummary(),
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }

        // --- profiles --------------------------------------------------------
        SectionCard(title = "Driver profiles") {
            NavRow(
                title = "Balanced",
                detail = "Shipped timings for passive EMR and Bluetooth pens, with swipes on.",
                icon = painterResource(R.drawable.ic_driver),
                trailing = "Apply",
                onClick = {
                    onApplyConfig(
                        mapOf(
                            "pen_type" to "auto",
                            "release_ms" to "auto",
                            "hover_idle_ms" to "auto",
                            "stale_release_ms" to "auto",
                            "pen_swipes" to "1",
                            "swipe_distance_pct" to "7",
                            "tap_ms" to "250",
                            "multi_gap_ms" to "350",
                            "hold_ms" to "600",
                            "watch_screen" to "1",
                            "skip_while_docked" to "1",
                        )
                    )
                },
            )
            NavRow(
                title = "Responsive",
                detail = "Faster finger return and earlier gesture triggers for snappy note-taking.",
                icon = painterResource(R.drawable.ic_touch),
                trailing = "Apply",
                onClick = {
                    onApplyConfig(
                        mapOf(
                            "release_ms" to "80",
                            "hover_idle_ms" to "400",
                            "stale_release_ms" to "5000",
                            "pen_swipes" to "1",
                            "swipe_distance_pct" to "4",
                            "tap_ms" to "180",
                            "multi_gap_ms" to "250",
                            "hold_ms" to "450",
                        )
                    )
                },
            )
            NavRow(
                title = "Drawing",
                detail = "Longer release, sticky hover and deliberate swipes for long writing sessions.",
                icon = painterResource(R.drawable.ic_stylus),
                trailing = "Apply",
                onClick = {
                    onApplyConfig(
                        mapOf(
                            "release_ms" to "300",
                            "hover_idle_ms" to "1500",
                            "stale_release_ms" to "15000",
                            "pen_swipes" to "1",
                            "swipe_distance_pct" to "12",
                            "tap_ms" to "400",
                            "multi_gap_ms" to "500",
                            "hold_ms" to "900",
                        )
                    )
                },
            )
            NavRow(
                title = "Palm rejection only",
                detail = "Turns pen-button swipes off so the module is pure palm rejection.",
                icon = painterResource(R.drawable.ic_palm),
                trailing = "Apply",
                onClick = { onApplyConfig(mapOf("pen_swipes" to "0", "pen_button_code" to "auto")) },
            )
            Note("A profile writes all of its keys in one pass and restarts the daemon once.")
        }

        // --- detection tuning ------------------------------------------------
        SectionCard(title = "Pen detection") {
            SectionTitle("Pen type")
            SegmentedOptions(
                options = PEN_TYPES.map { it.title },
                selectedIndex = penTypeIndex,
                onSelect = { onConfig("pen_type", PEN_TYPES[it].value) },
            )
            Spacer(Modifier.height(4.dp))
            Note(PEN_TYPES[penTypeIndex].detail)
            Spacer(Modifier.height(8.dp))
            SectionTitle("Hover silence timeout")
            SegmentedOptions(
                options = HOVER_IDLE.map { it.title },
                selectedIndex = hoverIdleIndex,
                onSelect = { onConfig("hover_idle_ms", HOVER_IDLE[it].value) },
            )
            Spacer(Modifier.height(4.dp))
            Note(HOVER_IDLE[hoverIdleIndex].detail)
            Spacer(Modifier.height(8.dp))
            SectionTitle("Pen button code")
            SegmentedOptions(
                options = BUTTON_CODES.map { it.title },
                selectedIndex = buttonIndex,
                onSelect = { onConfig("pen_button_code", BUTTON_CODES[it].value) },
            )
            Spacer(Modifier.height(4.dp))
            Note(BUTTON_CODES[buttonIndex].detail)
        }

        // --- live hardware ---------------------------------------------------
        SectionCard(title = "Detected hardware") {
            InfoRow("Pen node", state.status["pen_device"] ?: "—")
            InfoRow("Pen driver", state.penDriver())
            InfoRow("Pen path", state.penPath())
            InfoRow("Pen class", "${state.penClass()} · ${state.status["pen_class_reason"] ?: "auto"}")
            InfoRow(
                "Pressure axis",
                if (state.hasPressure()) {
                    state.pressureMax().let { max -> if (max > 0) "ABS_PRESSURE 0..$max" else "ABS_PRESSURE present" }
                } else "Not present",
            )
            InfoRow("Distance axis", state.distanceMax().let { if (it > 0) "ABS_DISTANCE 0..$it" else "Not reported" })
            InfoRow("Tilt axis", if (state.hasTilt()) "ABS_TILT_X / ABS_TILT_Y" else "Not present")
            InfoRow("Tool keys", if (state.status["pen_reports_tool_keys"] == "1") "BTN_TOOL_PEN / RUBBER reported" else "No proximity key; events only")
            InfoRow("Battery / dock", state.batterySummary())
        }

        // --- touch side ------------------------------------------------------
        SectionCard(title = "Touch devices & grabbing") {
            InfoRow("Touch nodes", "${state.status["touch_count"] ?: "0"} found")
            InfoRow("Touch devices", state.touchSummary())
            InfoRow("Combined nodes", state.status["combined_nodes"] ?: "0")
            InfoRow("Grab self-test", state.status["grab_selftest"] ?: "not run yet")
            InfoRow("Screen", if (state.status["screen_off"] == "1") "Off — not blocking" else "On")
            InfoRow("Not blocking because", state.status["not_blocking_because"] ?: "-")
            InfoRow("Last pen reason", state.status["pen_reason"] ?: "-")
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                MetricCard(
                    label = "Blocks",
                    value = state.status["blocks"] ?: "0",
                    modifier = Modifier.weight(1f),
                )
                MetricCard(
                    label = "Releases",
                    value = state.status["releases"] ?: "0",
                    modifier = Modifier.weight(1f),
                )
                MetricCard(
                    label = "Swallowed",
                    value = state.status["swallowed_touch_events"] ?: "0",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // --- maintenance -----------------------------------------------------
        SectionCard(title = "Daemon maintenance") {
            NavRow(
                title = "Restart palm rejection daemon",
                detail = "Releases the touchscreen if fingers stop working; reloads config.conf.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Restart",
                onClick = onFixFingers,
            )
            NavRow(
                title = "Refresh status",
                detail = "Re-read the daemon status file and config.conf.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Refresh",
                onClick = onRefresh,
            )
            NavRow(
                title = "Reset to shipped defaults",
                detail = "Rewrites config.conf; app exceptions and appearance are kept.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Reset",
                onClick = onReset,
            )
        }
    }
}

internal val HOVER_IDLE = listOf(
    ConfigOption("Auto", "auto", "Auto: 400 ms when the digitiser reports proximity, 1500 ms otherwise."),
    ConfigOption("400 ms", "400", "Fastest release after hover silence; best for pens with BTN_TOOL_PEN."),
    ConfigOption("800 ms", "800", "A middle ground for digitisers that go quiet while the pen is still."),
    ConfigOption("1500 ms", "1500", "Default for digitisers without a tool key; never drops a still hover."),
    ConfigOption("2500 ms", "2500", "Very sticky hover; good for slow drawing but fingers return later."),
)

internal val BUTTON_CODES = listOf(
    ConfigOption("Auto", "auto", "Detect the pen's side button from the keys it actually sends."),
    ConfigOption("Off", "off", "Ignore the side button entirely."),
    ConfigOption("STYLUS", "0x14b", "BTN_STYLUS (0x14b): the common S Pen side button."),
    ConfigOption("STYLUS2", "0x14c", "BTN_STYLUS2 (0x14c): second button on some pens."),
    ConfigOption("STYLUS3", "0x149", "BTN_STYLUS3 (0x149): third button on a few pens."),
)
