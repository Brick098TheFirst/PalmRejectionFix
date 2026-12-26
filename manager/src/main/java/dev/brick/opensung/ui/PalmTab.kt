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

/** One choice a config key can take: what it says, what it writes, what it means. */
data class ConfigOption(val title: String, val value: String, val detail: String)

/**
 * The palm rejection: what the daemon does while the pen is in range, and the few
 * things about it that are worth a switch.
 *
 * Every row here writes one key in `config.conf` and restarts the daemon, so what the
 * screen shows is what the daemon is running with - nothing is simulated in the app.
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
    Column(modifier.verticalScroll(rememberScrollState())) {
        SectionCard {
            ToggleRow(
                title = "Palm rejection",
                checked = state.enabled,
                onChange = onToggle,
                detail = state.palmSummary(),
            )
        }

        SectionCard(title = "Stuck?") {
            NavRow(
                title = "Finger input does not come back",
                detail = "Restarts the daemon, which lets go of the touchscreen. " +
                    "Use it when the hand stops working while the pen is away.",
                icon = painterResource(R.drawable.ic_restart),
                onClick = onFixFingers,
            )
        }

        SectionCard(title = "Pen") {
            ChipRow(
                options = PEN_TYPES.map { it.title },
                selectedIndex = PEN_TYPES.indexOfFirst { it.value == config["pen_type"] }
                    .coerceAtLeast(0),
                onSelect = { onConfig("pen_type", PEN_TYPES[it].value) },
            )
            Note(PEN_TYPES.firstOrNull { it.value == config["pen_type"] }?.detail ?: PEN_TYPES[0].detail)
        }

        SectionCard(title = "Blocking") {
            SectionTitle("Finger input returns")
            ChipRow(
                options = RELEASE.map { it.title },
                selectedIndex = RELEASE.indexOfFirst { it.value == config["release_ms"] }
                    .coerceAtLeast(0),
                onSelect = { onConfig("release_ms", RELEASE[it].value) },
                perRow = 4,
            )
            Note(
                RELEASE.firstOrNull { it.value == config["release_ms"] }?.detail
                    ?: RELEASE[2].detail
            )

            Spacer(Modifier.height(8.dp))
            ToggleRow(
                title = "Release when the screen is off",
                checked = config["watch_screen"] != "0",
                onChange = { on -> onConfig("watch_screen", if (on) "1" else "0") },
                detail = "So a pen resting on a sleeping tablet cannot eat the touch that " +
                    "wakes it. Turn this off only if the panel is reported lit while it is dark.",
            )
            ToggleRow(
                title = "Ignore a docked pen",
                checked = config["skip_while_docked"] != "0",
                onChange = { on -> onConfig("skip_while_docked", if (on) "1" else "0") },
                detail = "A Bluetooth pen reports charging while it is stuck to the back of " +
                    "the tablet; blocking then would be a ghost.",
            )
        }

        SectionCard(title = "Behaviour") {
            InfoRow(
                title = "Hover timeout",
                detail = state.status["hover_idle_ms"]?.let { "$it ms of silence before the pen counts as gone" }
                    ?: "read from the daemon",
            )
            InfoRow(
                title = "Last block",
                detail = state.status["not_blocking_because"]?.takeIf { it != "-" }
                    ?: "blocking normally",
            )
            InfoRow(
                title = "Fingers caught",
                detail = "${state.status["swallowed_touch_events"] ?: "0"} touch events blocked so far",
            )
        }

        SectionCard {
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
)
