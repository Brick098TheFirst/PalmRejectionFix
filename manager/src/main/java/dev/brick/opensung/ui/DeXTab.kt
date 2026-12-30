package dev.brick.opensung.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import dev.brick.opensung.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.DeXWallpaper

/** Opensung DeX: enter or exit desktop mode, pick a wallpaper and see live status. */
@Composable
fun DeXTab(
    state: ManagerState,
    onEnter: () -> Unit,
    onExit: () -> Unit,
    onOpen: () -> Unit,
    onWallpaper: (String) -> Unit,
    onResetLayout: () -> Unit,
    onFreeform: (Boolean) -> Unit,
    onRepair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = state.prefs
    val dex = state.dexStatus
    val wallpaper = DeXWallpaper.from(prefs.dexWallpaper)

    PageScroller(modifier) {
        // --- title + actions -------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.DesktopWindows,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Opensung DeX",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    StatusBadge(
                        text = if (dex.enabled) "Active" else "Off",
                        container = if (dex.enabled) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        content = if (dex.enabled) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(14.dp))
                if (dex.enabled) {
                    Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.DesktopWindows, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open desktop")
                    }
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Exit DeX")
                    }
                } else {
                    Button(onClick = onEnter, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.DesktopWindows, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Enter DeX desktop")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (dex.enabled) "Exit restores the Android taskbar and navigation bars; it never changes your default home or Android wallpaper."
                    else "Uses root to hide the taskbar and enable freeform windows. Your default home and Android wallpaper are never changed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // --- status ----------------------------------------------------------
        SectionCard(title = "Status") {
            InfoRow("DeX mode", if (dex.enabled) "Active" else "Off")
            InfoRow("Android taskbar", dex.taskbarSummary())
            InfoRow("Lineage enable_taskbar", dex.lineageTaskbar)
            InfoRow("Freeform windows", if (dex.freeformEnabled && dex.resizableForced) "Enabled" else "Not applied")
            InfoRow("Home", if (dex.homeIsDex) "Opensung DeX" else dex.homeActivity.ifBlank { "—" })
            InfoRow("Taskbar overlay", if (dex.overlayRunning || dex.enabled) "Running" else "Stopped")
        }

        // --- options ---------------------------------------------------------
        SectionCard(title = "Options") {
            ToggleRow(
                title = "Freeform windows",
                checked = prefs.dexFreeform,
                onChange = onFreeform,
                detail = "Open apps in resizable desktop windows; off opens them fullscreen.",
            )
            NavRow(
                title = "Reset desktop & taskbar",
                detail = "Clears desktop icons and pinned apps.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Reset",
                onClick = onResetLayout,
            )
            NavRow(
                title = "Repair Android taskbar & launcher",
                detail = "Restores the Android taskbar, clears DeX immersive mode and repairs a legacy DeX home.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Repair",
                onClick = onRepair,
            )
        }

        // --- wallpaper -------------------------------------------------------
        SectionCard(title = "Wallpaper") {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                DeXWallpaper.entries.chunked(4).forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        row.forEach { item ->
                            val active = item == wallpaper
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onWallpaper(item.key) }
                                    .padding(4.dp),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Brush.linearGradient(item.colors.map { Color(it) }))
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- shortcuts -------------------------------------------------------
        SectionCard(title = "Shortcuts") {
            DexShortcutRow("Win + Enter", "Home")
            DexShortcutRow("Win + Backspace", "Back")
            DexShortcutRow("Win + Tab / Alt + Tab", "Recent apps")
            DexShortcutRow("Win + D", "Desktop")
            DexShortcutRow("Win + E", "All apps")
            DexShortcutRow("Win + / or F1", "Shortcut sheet")
            DexShortcutRow("Win + L", "Lock screen")
            DexShortcutRow("Win + Shift + Q", "Exit DeX")
        }
    }
}

@Composable
private fun DexShortcutRow(keys: String, action: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.width(180.dp),
        ) {
            Text(
                keys,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(action, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
