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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.DeXWallpaper

/**
 * Opensung DeX page: enter/exit desktop mode, see exactly which platform settings the
 * module changed, pick a wallpaper, and read every feature and keyboard shortcut.
 */
@Composable
fun DeXTab(
    state: ManagerState,
    onEnter: () -> Unit,
    onExit: () -> Unit,
    onOpen: () -> Unit,
    onWallpaper: (String) -> Unit,
    onResetLayout: () -> Unit,
    onFreeform: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = state.prefs
    val dex = state.dexStatus
    val wallpaper = DeXWallpaper.from(prefs.dexWallpaper)

    PageScroller(modifier) {
        // --- hero ------------------------------------------------------------
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                            icon = painterResource(R.drawable.ic_dex),
                            size = 58,
                            container = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.10f),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Opensung DeX",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                "A Windows-like desktop for Galaxy tablets — open source, Material 3, powered by the module.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusBadge(
                            text = if (dex.enabled) "DeX active" else "DeX off",
                            container = if (dex.enabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = if (dex.enabled) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        StatusBadge(
                            text = if (dex.taskbarHidden) "Android taskbar hidden" else "Taskbar visible",
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        StatusBadge(
                            text = dex.freeformSummary(),
                            container = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f),
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    if (dex.enabled) {
                        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ic_dex), contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Return to DeX desktop")
                        }
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ic_power), contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Exit DeX and restore Android")
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Exiting restores your original tablet taskbar, immersive policy, freeform settings and default home app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                        )
                    } else {
                        Button(onClick = onEnter, modifier = Modifier.fillMaxWidth()) {
                            Icon(painterResource(R.drawable.ic_dex), contentDescription = null, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Enter DeX desktop")
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Opensung saves your current settings, hides the Android tablet taskbar through the module's root grant, makes this the default home, starts the floating taskbar and opens the desktop.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                        )
                    }
                }
            }
        }

        // --- live status -----------------------------------------------------
        SectionCard(title = "Live status") {
            InfoRow("DeX mode", if (dex.enabled) "Active" else "Off")
            InfoRow("Android tablet taskbar", dex.taskbarSummary())
            InfoRow("Lineage enable_taskbar", dex.lineageTaskbar)
            InfoRow("AOSP system enable_taskbar", dex.enableTaskbar)
            InfoRow("Secure taskbar_enabled", dex.secureTaskbarEnabled)
            InfoRow("Taskbar apps in apps", dex.taskbarAppsInApp)
            InfoRow("Freeform windows", dex.freeformSummary())
            InfoRow("Immersive policy", dex.immersivePolicy)
            InfoRow(
                "Default home",
                if (dex.homeIsDex) "Opensung DeX" else dex.homeActivity.ifBlank { "—" },
            )
            InfoRow("Taskbar overlay", if (dex.overlayRunning || dex.enabled) "Running while DeX is active" else "Stopped")
            InfoRow("Saved restore file", if (dex.envSaved) "/data/adb/opensung/dex_env present" else "Nothing to restore")
        }

        // --- desktop features ------------------------------------------------
        SectionCard(title = "Desktop features") {
            DeXFeature(
                R.drawable.ic_apps,
                "Invisible desktop grid",
                "Apps snap to a Windows-style grid. Drag an icon to rearrange it, tap to open it in a window, or right-click / hold for actions.",
            )
            DeXFeature(
                R.drawable.ic_dex,
                "Windows-like taskbar",
                "Floats above freeform windows: Start button, Search pill, pinned and recent apps with active indicators, clock, Wi-Fi, battery, Back, Home, Recents and Exit DeX.",
            )
            DeXFeature(
                R.drawable.ic_search,
                "App drawer & search",
                "Tap Start or Search, or start typing on a hardware keyboard. Search filters as you type; Enter opens the highlighted app in a freeform window.",
            )
            DeXFeature(
                R.drawable.ic_keyboard,
                "Keyboard, mouse & S Pen",
                "Arrow keys select desktop icons, Enter opens, Delete removes, Menu or right-click opens app actions. Mouse, S Pen hover/click and touch all work; the S Pen side button acts as right-click.",
            )
            DeXFeature(
                R.drawable.ic_pin,
                "Pin, add and fullscreen",
                "Right-click or long-press any app to open in a window, open fullscreen, pin/unpin from the taskbar, add/remove from the desktop or open app info.",
            )
            DeXFeature(
                R.drawable.ic_wallpaper,
                "Material wallpapers",
                "Eight desktop wallpapers: Bloom, Midnight, Ocean, Sunset, Forest, Aurora, Graphite and Daylight. Change from here or right-click the desktop.",
            )
            Note(
                "DeX mode also registers a Quick Settings tile, adds an “Opensung DeX” action to the pen menu / pen gestures / Air Command, and shows the desktop as default home."
            )
        }

        // --- settings --------------------------------------------------------
        SectionCard(title = "DeX settings") {
            ToggleRow(
                title = "Freeform app windows",
                checked = prefs.dexFreeform,
                onChange = onFreeform,
                icon = painterResource(R.drawable.ic_dex),
                detail = "Launch apps with windowing mode 5 (freeform) so they can be moved and resized like desktop windows. Off opens apps fullscreen.",
            )
            NavRow(
                title = "Reset desktop & taskbar layout",
                detail = "Clears desktop icons and pinned taskbar apps; they are suggested again on the next DeX launch.",
                icon = painterResource(R.drawable.ic_restart),
                trailing = "Reset",
                onClick = onResetLayout,
            )
            Note(
                "The Android taskbar and immersive mode are always hidden while DeX is active, because the Opensung taskbar replaces them. Everything is restored on exit or from the taskbar power button."
            )
        }

        // --- wallpaper -------------------------------------------------------
        SectionCard(title = "Wallpaper · ${wallpaper.title}") {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                DeXWallpaper.entries.chunked(2).forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        row.forEach { item ->
                            val active = item == wallpaper
                            Surface(
                                onClick = { onWallpaper(item.key) },
                                shape = MaterialTheme.shapes.large,
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(10.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Brush.linearGradient(item.colors.map { Color(it) }))
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            item.title,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            item.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                        )
                                    }
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // --- shortcuts -------------------------------------------------------
        SectionCard(title = "Keyboard shortcuts") {
            DeXShortcut("Win + Enter", "Home / Opensung DeX desktop")
            DeXShortcut("Win + Backspace", "Back")
            DeXShortcut("Win + Tab  or  Alt + Tab", "Recent apps / switch windows")
            DeXShortcut("Win + D", "Show the DeX desktop")
            DeXShortcut("Win + E", "Open the app drawer")
            DeXShortcut("Win + /  or  F1", "Show the shortcut sheet")
            DeXShortcut("Win + N", "Notification shade")
            DeXShortcut("Win + L", "Lock the screen")
            DeXShortcut("Type on desktop", "Open search with that letter")
            Note(
                "While DeX is active, the module-enabled accessibility service requests key-event filtering and intercepts these combinations in any app. Nothing is read or stored."
            )
        }

        // --- how it works ----------------------------------------------------
        SectionCard(title = "How Opensung hides the Android taskbar") {
            Note(
                "On entry, Opensung saves the current values to /data/adb/opensung/dex_env and then applies these through the module's root shell:"
            )
            InfoRow(
                "LineageOS / AOSP Trebuchet",
                "content update --uri content://lineagesettings/system … enable_taskbar=0 (Lineage reads its own lineagesettings provider, not Android's system table).",
            )
            InfoRow("Pixel / Android 13+", "settings put secure taskbar_enabled 0 — turns off the system taskbar globally.")
            InfoRow("Taskbar app icons", "settings put global taskbar_show_apps_in_app 0 — removes the Android 13+ app-icon taskbar in apps.")
            InfoRow("System bars", "settings put global policy_control immersive.full=* — hides status and navigation bars while DeX is active.")
            InfoRow("Desktop windows", "settings put global enable_freeform_support 1 and force_resizable_activities 1 — enables resizable freeform windows.")
            InfoRow("Home", "cmd package set-home-activity Opensung DeX — pressing Home returns to the DeX desktop.")
            Note(
                "If a ROM does not support freeform, app launches fall back to fullscreen automatically. Exit DeX from the manager, the taskbar power button, the Quick Settings tile or the desktop right-click menu to restore every saved value and your original launcher."
            )
        }
    }
}

@Composable
private fun DeXFeature(icon: Int, title: String, detail: String) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp),
    ) {
        IconBadge(
            icon = painterResource(icon),
            size = 40,
            container = MaterialTheme.colorScheme.secondaryContainer,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

@Composable
private fun DeXShortcut(keys: String, action: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.width(190.dp),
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
        Text(
            action,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}
