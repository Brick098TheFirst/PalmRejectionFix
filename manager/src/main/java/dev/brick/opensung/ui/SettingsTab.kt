package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.ThemeMode

/** Appearance, diagnostics, credits. */
@Composable
fun SettingsTab(
    state: ManagerState,
    onTheme: (ThemeMode) -> Unit,
    onShowTouches: (Boolean) -> Unit,
    onConfig: (String, String) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val logLevels = listOf("quiet", "info", "debug", "trace")
    Column(modifier.verticalScroll(rememberScrollState())) {
        SectionCard(title = "Appearance") {
            ChipRow(
                options = ThemeMode.entries.map { it.title },
                selectedIndex = ThemeMode.entries.indexOf(state.prefs.themeMode),
                onSelect = { onTheme(ThemeMode.entries[it]) },
            )
            ToggleRow(
                title = "Show touches",
                checked = state.showTouches,
                onChange = onShowTouches,
                detail = "The pen dot uses it. Finger dots are hidden by the overlay.",
            )
        }

        SectionCard(title = "Diagnostics") {
            SectionTitle("Daemon log")
            ChipRow(
                options = logLevels.map { it.replaceFirstChar(Char::uppercase) },
                selectedIndex = logLevels.indexOf(state.config["log_level"]).coerceAtLeast(1),
                onSelect = { onConfig("log_level", logLevels[it]) },
                perRow = 4,
            )
            Note(
                "Debug adds every device probe, trace every pen and finger event. The log " +
                    "is at /data/adb/opensung/opensungd.log and the Action button prints a report."
            )
        }

        SectionCard(title = "Screenshot") {
            StatusRow(
                "Screenshot action",
                if (state.screenshotService) {
                    "System screenshot (flash, thumbnail, editor)"
                } else {
                    "Root capture - the accessibility service is not connected"
                },
            )
            Note(
                "The menu's Screenshot entry and any pen-button screenshot use Android's " +
                    "own screenshot. It needs the Opensung accessibility service, which the " +
                    "module enables at install and at boot."
            )
        }

        SectionCard(title = "Status") {
            StatusRow("Palm rejection", state.palmSummary())
            StatusRow("Pen", "${state.status["pen_device"] ?: "-"} (${state.status["pen_driver"] ?: "-"})")
            StatusRow("Pen type", "${state.penClass()} (set to ${state.config["pen_type"] ?: "auto"})")
            StatusRow("Pen button", state.penButton())
            StatusRow(
                "Pen input files",
                if (state.penFiles > 0) "${state.penFiles} installed" else "missing - flash the module",
            )
            StatusRow("Root", state.rootState.name.lowercase())
            StatusRow("Overlay permission", if (state.canDraw) "granted" else "missing")
            StatusRow(
                "Pen cursor",
                when {
                    !state.cursorInstalled -> "no overlay installed - flash the module"
                    state.cursorVariant != null -> "${state.cursorVariant} overlay installed"
                    else -> "overlay installed"
                },
            )
            StatusRow("App", state.appVersion)
            NavRow(title = "Refresh", onClick = onRefresh)
        }

        SectionCard(title = "About") {
            Text(
                text = "Pen cursor: the two overlay APKs are Kruger0/SPenCursorOverlay " +
                    "(MIT), vendored unmodified - see vendor/spencursoroverlay in the source. " +
                    "The credits are theirs: the S Pen is declared a touchscreen in an input " +
                    "device file, and the framework's hover dot, tap dot and mouse arrow are " +
                    "replaced by their static resource overlays. Dark or light is chosen with " +
                    "the volume keys while the module installs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            Text(
                text = "Icons: Material Symbols (Apache 2.0). Built with an AI assistant; " +
                    "tested on a Galaxy Tab S7 FE running LineageOS.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            Text(
                text = "Source: github.com/Brick098TheFirst/PalmRejectionFix",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Column(Modifier.padding(horizontal = 14.dp, vertical = 5.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
