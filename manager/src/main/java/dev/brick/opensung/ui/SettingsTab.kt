package dev.brick.opensung.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.ThemeMode

/** Appearance, capture service, diagnostics, live status and credits. */
@Composable
fun SettingsTab(
    state: ManagerState,
    onTheme: (ThemeMode) -> Unit,
    onShowTouches: (Boolean) -> Unit,
    onConfig: (String, String) -> Unit,
    onQuickNoteInNotes: (Boolean) -> Unit,
    onAppColorTheme: (Boolean) -> Unit,
    onGoodLock: () -> Unit,
    onReplaySetup: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val logLevels = listOf("quiet", "info", "debug", "trace")
    val themeModes = ThemeMode.entries
    val logIndex = logLevels.indexOf(state.config["log_level"]).coerceAtLeast(1)

    PageScroller(modifier) {
        // --- appearance ------------------------------------------------------
        SectionCard(title = "Appearance") {
            SectionTitle("Theme")
            SegmentedOptions(
                options = themeModes.map { it.title },
                selectedIndex = themeModes.indexOf(state.prefs.themeMode).coerceAtLeast(0),
                onSelect = { onTheme(themeModes[it]) },
            )
            Note("Follows the tablet or stays in one palette. Android 12+ uses Material You dynamic colour.")
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "Use colour theme in app",
                checked = state.prefs.appColorTheme,
                onChange = onAppColorTheme,
                icon = painterResource(R.drawable.ic_brush),
                detail = "Tint the whole manager from the menu colour theme (${state.prefs.menuLook.title}). Off uses your wallpaper colours.",
            )
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "Show touches",
                checked = state.showTouches,
                onChange = onShowTouches,
                icon = painterResource(R.drawable.ic_touch),
                detail = "The S Pen hover dot is gated on this. The cursor overlay hides the finger dot.",
            )
        }

        // --- notes integration ----------------------------------------------
        SectionCard(title = "Opensung Notes") {
            ToggleRow(
                title = "Quick Note opens Opensung Notes",
                checked = state.prefs.quickNoteInNotes,
                onChange = onQuickNoteInNotes,
                icon = painterResource(R.drawable.ic_pen),
                detail = "When the notes app is installed, Quick Note starts a fresh note there; otherwise the built-in pen page opens.",
            )
            InfoRow(
                "Notes app",
                if (state.notesInstalled) "Installed (${dev.brick.opensung.core.OpensungNotes.PACKAGE})"
                else "Not installed - built-in quick note is used",
            )
            Note(
                "Screen Write and the built-in Quick Note also have a Notes button that hands the " +
                    "finished page straight into Opensung Notes as a new note."
            )
        }

        // --- companions & setup ----------------------------------------------
        SectionCard(title = "Companions & setup") {
            NavRow(
                title = "Opensung Good Lock",
                detail = if (state.goodLockInstalled) {
                    "Installed — QuickStar, NavStar, MultiStar and Sound Assistant are ready."
                } else {
                    "Optional Samsung Good Lock-style suite. Install it, then tap to open (uses module root)."
                },
                icon = painterResource(R.drawable.ic_goodlock),
                trailing = if (state.goodLockInstalled) "Open" else "Not installed",
                onClick = onGoodLock,
            )
            NavRow(
                title = "Replay setup wizard",
                detail = "Walk through palm rejection, floating button, colours, animations and Edge panel again.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Start",
                onClick = onReplaySetup,
            )
        }

        // --- capture service -------------------------------------------------
        SectionCard(title = "Capture tools") {
            NavRow(
                title = if (state.screenshotService) "System capture connected" else "Root capture fallback",
                detail = if (state.screenshotService) {
                    "Smart Select and Screen Write use Android's frame capture; Screen Write saves into Pictures/Screenshots and Screenshot uses SystemUI."
                } else {
                    "The Opensung accessibility service is not connected yet. Captures still work through root screencap."
                },
                icon = painterResource(R.drawable.ic_screenshot),
                trailing = if (state.screenshotService) "Ready" else "Fallback",
                onClick = onRefresh,
            )
            Note(
                "No screen-recording prompt is needed: the module enables Opensung's own " +
                    "accessibility service at install and boot. It never reads window content."
            )
        }

        // --- diagnostics -----------------------------------------------------
        SectionCard(title = "Daemon log") {
            SegmentedOptions(
                options = logLevels.map { it.replaceFirstChar(Char::uppercase) },
                selectedIndex = logIndex,
                onSelect = { onConfig("log_level", logLevels[it]) },
            )
            Spacer(Modifier.height(6.dp))
            Note(
                when (logLevels[logIndex]) {
                    "quiet" -> "Only critical messages are written."
                    "info" -> "Devices, drivers and block/release decisions. The default."
                    "debug" -> "Every input-device probe and why it was classified that way."
                    else -> "Every pen and finger event. Use it briefly with the Action button for bug reports."
                }
            )
            Note("Log file: /data/adb/opensung/opensungd.log")
        }

        // --- status ----------------------------------------------------------
        SectionCard(title = "Status") {
            InfoRow("Palm rejection", state.palmSummary())
            InfoRow("Pen", "${state.status["pen_device"] ?: "-"} · ${state.status["pen_driver"] ?: "-"}")
            InfoRow("Pen type", "${state.penClass()} · set to ${state.config["pen_type"] ?: "auto"}")
            InfoRow("Pen driver", "${state.penDriver()} · ${state.penPath()}")
            InfoRow("Battery", state.batterySummary())
            InfoRow("Pen button", state.penButton())
            InfoRow(
                "Root",
                when (state.rootState) {
                    RootState.Granted -> "Granted through the shared root shell"
                    RootState.Denied -> "Not granted — Refresh asks the superuser manager once"
                    RootState.Unknown -> "Checking"
                },
            )
            InfoRow("Overlay permission", if (state.canDraw) "Granted" else "Missing")
            InfoRow(
                "Pen input files",
                if (state.penFiles > 0) "${state.penFiles} installed" else "Missing — flash the module",
            )
            InfoRow(
                "Pen cursor",
                when {
                    !state.cursorInstalled -> "No overlay — flash the module"
                    state.cursorVariant != null -> "${state.cursorVariant} overlay installed"
                    else -> "Overlay installed"
                },
            )
            InfoRow("App", state.appVersion)
            Spacer(Modifier.height(4.dp))
            NavRow(
                title = "Refresh status",
                detail = "Re-read daemon state. Also lets a denied root request try once more.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Refresh",
                onClick = onRefresh,
            )
        }

        // --- about -----------------------------------------------------------
        SectionCard(title = "Credits & source") {
            Text(
                text = "Opensung Manager restores Samsung-style palm rejection on custom " +
                    "ROMs and adds a complete S Pen toolkit: Smart Select, Screen Write, Quick " +
                    "Note, Air Command, Magnifier, pinned selections, button gestures, driver " +
                    "diagnostics, 16 button themes, 21 colour themes and 22 entrance animations. " +
                    "Opensung Edge adds an optional Samsung-style side panel with configurable shortcuts, " +
                    "and Opensung Good Lock is a companion customization suite for root tweaks. The " +
                    "first-run setup wizard configures everything with live previews.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            )
            Text(
                text = "Pen cursor overlays: Kruger0/SPenCursorOverlay (MIT), vendored " +
                    "unmodified. Icons: Material Symbols (Apache 2.0). Built with AI assistance; " +
                    "tested on a Galaxy Tab S7 FE running LineageOS.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            )
            Text(
                text = "github.com/Brick098TheFirst/PalmRejectionFix",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
        }
    }
}
