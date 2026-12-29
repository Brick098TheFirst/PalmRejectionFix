package dev.brick.opensung.dex

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Foreground
import dev.brick.opensung.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class TrayState(
    val clock: String = "--:--",
    val battery: Int = -1,
    val charging: Boolean = false,
    val wifi: Boolean = false,
)

private fun readTray(context: Context): TrayState {
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    var battery = -1
    var charging = false
    runCatching {
        val intent: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (intent != null) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) battery = (level * 100 / scale).coerceIn(0, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        }
    }
    var wifi = false
    runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }
    return TrayState(clock, battery, charging, wifi)
}

/** The floating DeX taskbar: Start, Search, pinned/recent apps, tray, navigation and Exit. */
@Composable
fun DeXTaskbar(
    prefs: Prefs,
    onOpenDrawer: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onHome: () -> Unit,
    onBack: () -> Unit,
    onRecents: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var tray by remember { mutableStateOf(TrayState()) }
    var foreground by remember { mutableStateOf("") }
    var recent by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        while (true) {
            apps = withContext(Dispatchers.IO) { runCatching { Apps.launchable(context) }.getOrDefault(emptyList()) }
            delay(4000)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            tray = withContext(Dispatchers.IO) { readTray(context) }
            delay(10_000)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            foreground = withContext(Dispatchers.IO) { runCatching { Foreground.current(context) }.getOrNull().orEmpty() }
            recent = DeXManager.recentSnapshot()
            delay(1500)
        }
    }

    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    val items = remember(apps, prefs.dexPinned, recent) {
        val out = ArrayList<AppEntry>()
        val seen = HashSet<String>()
        for (pkg in prefs.dexPinned) byPkg[pkg]?.let { if (seen.add(it.pkg)) out.add(it) }
        for (pkg in recent) byPkg[pkg]?.let { if (seen.add(it.pkg)) out.add(it) }
        out.take(12)
    }

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
            ) {
                Surface(
                    onClick = onOpenDrawer,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Apps,
                            contentDescription = "All apps",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))

                Spacer(Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .horizontalScroll(rememberScrollState()),
                ) {
                    items.forEach { app ->
                        val active = foreground == app.pkg
                        Box(
                            contentAlignment = Alignment.BottomCenter,
                            modifier = Modifier
                                .size(width = 42.dp, height = 46.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .clickable { onLaunch(app) },
                        ) {
                            DeXAppIcon(entry = app, size = 32.dp, modifier = Modifier.align(Alignment.Center))
                            if (active) {
                                Box(
                                    Modifier
                                        .padding(bottom = 2.dp)
                                        .size(width = 16.dp, height = 3.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 2.dp),
                ) {
                    Text(
                        tray.clock,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    if (tray.wifi) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.Rounded.Wifi,
                            contentDescription = "Wi-Fi",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    if (tray.battery >= 0) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            if (tray.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull,
                            contentDescription = "Battery ${tray.battery}%",
                            tint = if (tray.charging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            "${tray.battery}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))

                TrayIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
                TrayIcon(Icons.Rounded.Home, "Home", onHome)
                TrayIcon(Icons.Rounded.ViewAgenda, "Recent apps", onRecents)
                Spacer(Modifier.width(4.dp))

                Surface(
                    onClick = onExit,
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.height(36.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    ) {
                        Icon(
                            Icons.Rounded.PowerSettingsNew,
                            contentDescription = "Exit DeX",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "Exit",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrayIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        modifier = Modifier.size(36.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = description,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}
