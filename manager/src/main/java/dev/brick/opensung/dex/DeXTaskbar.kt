package dev.brick.opensung.dex

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brick.opensung.R
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Foreground
import dev.brick.opensung.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class TrayState(
    val clock: String = "--:--",
    val date: String = "",
    val battery: Int = -1,
    val charging: Boolean = false,
    val wifi: Boolean = false,
)

private fun readTray(context: Context): TrayState {
    val now = Date()
    val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
    val date = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(now)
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
    return TrayState(clock, date, battery, charging, wifi)
}

/**
 * The Windows/DeX-style taskbar overlay: Start/apps button, Search pill, pinned and recent
 * apps, clock, battery, Wi-Fi, navigation buttons and the Exit DeX power button.
 */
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
    val scope = rememberCoroutineScope()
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
        for (pkg in prefs.dexPinned) byPkg[pkg]?.let { if (it.pkg !in out.map { e -> e.pkg }) out.add(it) }
        for (pkg in recent) {
            byPkg[pkg]?.let { if (it.pkg !in out.map { e -> e.pkg }) out.add(it) }
        }
        out.take(12)
    }

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.93f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            tonalElevation = 4.dp,
            shadowElevation = 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
            ) {
                // Start / app drawer button
                Surface(
                    onClick = onOpenDrawer,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painterResource(R.drawable.ic_apps),
                            contentDescription = "Open app drawer",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))

                // Search pill
                Surface(
                    onClick = onOpenDrawer,
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .widthIn(min = 112.dp, max = 240.dp)
                        .height(40.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_search),
                            contentDescription = "Search apps",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "Search apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))

                // Pinned + recent apps
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                                .size(width = 44.dp, height = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onLaunch(app) },
                        ) {
                            DeXAppIcon(
                                entry = app,
                                size = 34.dp,
                                modifier = Modifier.align(Alignment.Center),
                            )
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

                // System tray
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            tray.clock,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            tray.date,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (tray.wifi) {
                        Icon(
                            painterResource(R.drawable.ic_wifi),
                            contentDescription = "Wi-Fi connected",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    if (tray.battery >= 0) {
                        Icon(
                            painterResource(R.drawable.ic_battery),
                            contentDescription = "Battery ${tray.battery}%",
                            tint = if (tray.charging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            "${tray.battery}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))

                // Navigation controls
                TrayButton(R.drawable.ic_back, "Back", onBack)
                TrayButton(R.drawable.ic_home, "Home", onHome)
                TrayButton(R.drawable.ic_recents, "Recent apps", onRecents)
                TrayButton(R.drawable.ic_power, "Exit Opensung DeX", onExit, tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun TrayButton(icon: Int, description: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.Transparent,
        modifier = Modifier.size(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(icon),
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}
