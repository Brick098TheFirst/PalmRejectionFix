package dev.brick.opensung.dex

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wallpaper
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.brick.opensung.MainActivity
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.DeXWallpaper
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Store
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Opensung DeX desktop: clean wallpaper, an invisible grid of apps, drag-to-move,
 * right-click/long-press actions, keyboard navigation, and a reliable Exit pill.
 */
class DeXHomeActivity : ComponentActivity() {

    private var showShortcuts by mutableStateOf(false)

    private val exitReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == DeXService.ACTION_DEX_EXIT) {
                finishAffinity()
                startSystemHome()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideSystemBars()
        showShortcuts = intent?.getBooleanExtra(EXTRA_SHOW_SHORTCUTS, false) == true
        ContextCompat.registerReceiver(
            this,
            exitReceiver,
            IntentFilter(DeXService.ACTION_DEX_EXIT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (DeXManager.sessionActive && Store.load(this).dexEnabled) DeXService.start(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (showShortcuts) showShortcuts = false
            }
        })
        setContent {
            val context = this
            var prefs by remember { mutableStateOf(Store.load(context)) }
            var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
            var ready by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()

            // A Home launch without an active DeX session (e.g. stale default home after a
            // reboot) must restore normal Android instead of showing the desktop.
            LaunchedEffect(Unit) {
                if (!DeXManager.sessionActive) {
                    withContext(Dispatchers.IO) { DeXManager.recoverStaleOnBoot(context) }
                    finishAffinity()
                    startSystemHome()
                }
            }
            LaunchedEffect(Unit) {
                while (true) {
                    val loaded = withContext(Dispatchers.IO) { runCatching { Apps.launchable(context) }.getOrDefault(emptyList()) }
                    if (loaded.isNotEmpty()) apps = loaded
                    ready = true
                    delay(6000)
                }
            }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(1000)
                    val fresh = Store.load(context)
                    if (fresh != prefs) prefs = fresh
                }
            }
            // Only the taskbar pins are suggested on first run; the desktop grid stays empty.
            LaunchedEffect(ready, prefs.dexLayoutReady, apps.size) {
                if (ready && !prefs.dexLayoutReady && apps.isNotEmpty()) {
                    val next = prefs.copy(
                        dexLayoutReady = true,
                        dexPinned = DeXManager.defaultPinned(apps),
                        dexGrid = emptyList(),
                    )
                    prefs = next
                    withContext(Dispatchers.IO) { Store.save(context, next) }
                }
            }
            // If DeX was exited from the manager, notification or shortcut, leave the desktop.
            LaunchedEffect(prefs.dexEnabled) {
                if (!prefs.dexEnabled) {
                    finishAffinity()
                    startSystemHome()
                }
            }
            fun update(transform: (Prefs) -> Prefs) {
                val next = transform(prefs)
                prefs = next
                scope.launch(Dispatchers.IO) { Store.save(context, next) }
            }
            fun launch(app: AppEntry, fullscreen: Boolean = false) {
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        DeXManager.launchApp(context, app.pkg, app.component, freeform = true, fullscreen = fullscreen)
                    }
                    if (!result.ok || result.message.isNotBlank()) {
                        Toast.makeText(context, result.message.ifBlank { "Could not open ${app.label}" }, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            fun exitDeX() {
                scope.launch {
                    withContext(Dispatchers.IO) { DeXManager.exitAndRestore(context) }
                    finishAffinity()
                    startSystemHome()
                }
            }

            OpensungTheme(
                mode = prefs.themeMode,
                palette = prefs.menuLook.takeIf { prefs.appColorTheme },
            ) {
                DeXDesktopScreen(
                    prefs = prefs,
                    apps = apps,
                    showShortcuts = showShortcuts,
                    onShortcuts = { showShortcuts = it },
                    onOpenDrawer = { DeXManager.openDrawer(context) },
                    onLaunch = { app, fullscreen -> launch(app, fullscreen) },
                    onGridChange = { grid -> update { it.copy(dexGrid = grid) } },
                    onPinnedChange = { pinned -> update { it.copy(dexPinned = pinned) } },
                    onWallpaper = { key -> update { it.copy(dexWallpaper = key) } },
                    onOpenManager = {
                        scope.launch {
                            withContext(Dispatchers.IO) { Store.save(context, prefs) }
                            startActivity(
                                Intent(context, MainActivity::class.java).addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                )
                            )
                        }
                    },
                    onExit = ::exitDeX,
                )
            }
        }
    }

    private fun startSystemHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homes = runCatching {
            packageManager.queryIntentActivities(homeIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrDefault(emptyList())
        val other = homes.firstOrNull { it.activityInfo?.packageName != packageName }
        val launch = Intent(homeIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (other != null) {
            launch.component = android.content.ComponentName(
                other.activityInfo.packageName,
                other.activityInfo.name,
            )
        }
        runCatching { startActivity(launch) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_SHOW_SHORTCUTS, false)) showShortcuts = true
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (DeXManager.sessionActive && Store.load(this).dexEnabled) DeXService.start(this)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(exitReceiver) }
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val key = event.keyCode
            if (key == KeyEvent.KEYCODE_F1 ||
                ((event.metaState and KeyEvent.META_META_ON) != 0 && key == KeyEvent.KEYCODE_SLASH)
            ) {
                showShortcuts = true
                return true
            }
            if (key == KeyEvent.KEYCODE_ESCAPE && showShortcuts) {
                showShortcuts = false
                return true
            }
            val ctrl = (event.metaState and KeyEvent.META_CTRL_ON) != 0
            val alt = (event.metaState and KeyEvent.META_ALT_ON) != 0
            val meta = (event.metaState and KeyEvent.META_META_ON) != 0
            if (!ctrl && !alt && !meta) {
                val ch = event.unicodeChar.toChar()
                if (ch.isLetterOrDigit()) {
                    DeXManager.openDrawer(this, ch.lowercaseChar().toString())
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val EXTRA_SHOW_SHORTCUTS = "show_shortcuts"
    }
}

@Composable
private fun DeXDesktopScreen(
    prefs: Prefs,
    apps: List<AppEntry>,
    showShortcuts: Boolean,
    onShortcuts: (Boolean) -> Unit,
    onOpenDrawer: () -> Unit,
    onLaunch: (AppEntry, Boolean) -> Unit,
    onGridChange: (List<String>) -> Unit,
    onPinnedChange: (List<String>) -> Unit,
    onWallpaper: (String) -> Unit,
    onOpenManager: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val wallpaper = DeXManager.wallpaper(prefs)
    val lightWallpaper = wallpaper == DeXWallpaper.DAYLIGHT
    val labelColor = if (lightWallpaper) Color(0xFF14171C) else Color.White
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    var selectedSlot by remember { mutableIntStateOf(-1) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    var showDesktopMenu by remember { mutableStateOf(false) }
    var showWallpapers by remember { mutableStateOf(false) }
    var draggingSlot by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(showShortcuts) {
        if (!showShortcuts) runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(Unit) {
        delay(250)
        runCatching { focusRequester.requestFocus() }
    }

    fun slotAt(index: Int): AppEntry? = byPkg[prefs.dexGrid.getOrNull(index).orEmpty()]

    fun moveSlot(from: Int, to: Int) {
        if (from !in prefs.dexGrid.indices || from == to) return
        val list = prefs.dexGrid.toMutableList()
        while (list.size <= to) list.add("")
        val item = list[from]
        val target = list[to]
        list[from] = target
        list[to] = item
        while (list.isNotEmpty() && list.last().isEmpty()) list.removeAt(list.lastIndex)
        selectedSlot = if (to < list.size && list[to] == item) to else -1
        onGridChange(list)
    }

    fun removeSlot(index: Int) {
        if (index !in prefs.dexGrid.indices) return
        val list = prefs.dexGrid.toMutableList()
        list[index] = ""
        while (list.isNotEmpty() && list.last().isEmpty()) list.removeAt(list.lastIndex)
        selectedSlot = -1
        onGridChange(list)
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val grid = prefs.dexGrid
                when (event.key) {
                    Key.DirectionRight -> {
                        if (grid.isNotEmpty()) {
                            val start = selectedSlot.coerceAtLeast(-1) + 1
                            selectedSlot = if (start < grid.size) start else 0
                        }
                        true
                    }
                    Key.DirectionLeft -> {
                        if (grid.isNotEmpty()) {
                            val start = if (selectedSlot <= 0) grid.lastIndex else selectedSlot - 1
                            selectedSlot = start
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (grid.isNotEmpty()) selectedSlot = ((selectedSlot.coerceAtLeast(0) + 4) % grid.size)
                        true
                    }
                    Key.DirectionUp -> {
                        if (grid.isNotEmpty()) selectedSlot = ((selectedSlot.coerceAtLeast(0) - 4 + grid.size) % grid.size)
                        true
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        slotAt(selectedSlot)?.let { onLaunch(it, false) }
                        true
                    }
                    Key.Delete -> {
                        if (selectedSlot in grid.indices) removeSlot(selectedSlot)
                        true
                    }
                    Key.Menu -> {
                        slotAt(selectedSlot)?.let { menuApp = it }
                        true
                    }
                    else -> false
                }
            },
    ) {
        DeXWallpaperBackground(wallpaper, Modifier.fillMaxSize())

        // Empty desktop: click clears menus, right-click / long-press opens desktop actions.
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = 76.dp)
                .dexClickable(
                    key = selectedSlot,
                    onClick = {
                        selectedSlot = -1
                        showDesktopMenu = false
                    },
                    onLongPress = { showDesktopMenu = true },
                    onSecondary = { showDesktopMenu = true },
                )
        )

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 78.dp)
        ) {
            val cellW = 96.dp
            val cellH = 104.dp
            val density = LocalDensity.current
            val cellWpx = with(density) { cellW.toPx() }
            val cellHpx = with(density) { cellH.toPx() }
            val cols = (maxWidth / cellW).toInt().coerceAtLeast(1)
            val rows = (maxHeight / cellH).toInt().coerceAtLeast(1)
            val slots = (cols * rows).coerceAtLeast(1)
            val grid = prefs.dexGrid.take(slots)

            grid.forEachIndexed { index, pkg ->
                if (pkg.isEmpty()) return@forEachIndexed
                val app = byPkg[pkg] ?: return@forEachIndexed
                val col = index % cols
                val row = index / cols
                val dragging = draggingSlot == index
                val selected = selectedSlot == index
                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier
                        .offset { IntOffset(col * cellW.roundToPx(), row * cellH.roundToPx()) }
                        .size(cellW, cellH)
                        .zIndex(if (dragging) 5f else 0f)
                        .graphicsLayer {
                            translationX = if (dragging) dragOffset.x else 0f
                            translationY = if (dragging) dragOffset.y else 0f
                            scaleX = if (dragging) 1.08f else 1f
                            scaleY = if (dragging) 1.08f else 1f
                            alpha = if (dragging) 0.92f else 1f
                        }
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) Color.White.copy(alpha = if (lightWallpaper) 0.22f else 0.14f)
                            else Color.Transparent
                        )
                        .dexIconGestures(
                            key = Triple(index, app.pkg, prefs.dexGrid),
                            onTap = {
                                selectedSlot = index
                                onLaunch(app, false)
                            },
                            onDragStart = {
                                selectedSlot = index
                                draggingSlot = index
                                dragOffset = Offset.Zero
                            },
                            onDrag = { dragOffset = it },
                            onDragEnd = { total ->
                                val targetCol = (col + (total.x / cellWpx).roundToInt()).coerceIn(0, cols - 1)
                                val targetRow = (row + (total.y / cellHpx).roundToInt()).coerceIn(0, rows - 1)
                                val target = targetRow * cols + targetCol
                                draggingSlot = -1
                                dragOffset = Offset.Zero
                                moveSlot(index, target)
                            },
                            onLongPress = {
                                selectedSlot = index
                                menuApp = app
                            },
                            onSecondary = {
                                selectedSlot = index
                                menuApp = app
                            },
                        ),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        DeXAppIcon(entry = app, size = 56.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = app.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = labelColor,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 14.sp,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }

        // Always-available Exit pill in the top-right corner.
        Surface(
            onClick = onExit,
            shape = CircleShape,
            color = Color.Black.copy(alpha = if (lightWallpaper) 0.08f else 0.26f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 14.dp, end = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Icon(
                    Icons.Rounded.PowerSettingsNew,
                    contentDescription = null,
                    tint = labelColor,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Exit DeX", style = MaterialTheme.typography.labelMedium, color = labelColor)
            }
        }

        if (showDesktopMenu) {
            DeXDesktopMenu(
                onDismiss = { showDesktopMenu = false },
                onOpenDrawer = { showDesktopMenu = false; onOpenDrawer() },
                onWallpapers = { showDesktopMenu = false; showWallpapers = true },
                onOpenManager = { showDesktopMenu = false; onOpenManager() },
                onExit = { showDesktopMenu = false; onExit() },
            )
        }

        menuApp?.let { app ->
            DeXAppMenu(
                app = app,
                pinned = app.pkg in prefs.dexPinned,
                onDesktop = app.pkg in prefs.dexGrid,
                onOpenWindow = {
                    menuApp = null
                    onLaunch(app, false)
                },
                onOpenFullscreen = {
                    menuApp = null
                    onLaunch(app, true)
                },
                onTogglePin = {
                    val next = if (app.pkg in prefs.dexPinned) prefs.dexPinned - app.pkg
                    else (prefs.dexPinned + app.pkg).distinct()
                    onPinnedChange(next)
                    menuApp = null
                },
                onToggleDesktop = {
                    val grid = prefs.dexGrid.toMutableList()
                    val existing = grid.indexOf(app.pkg)
                    if (existing >= 0) {
                        grid[existing] = ""
                        while (grid.isNotEmpty() && grid.last().isEmpty()) grid.removeAt(grid.lastIndex)
                    } else {
                        val empty = grid.indexOfFirst { it.isEmpty() }
                        if (empty >= 0) grid[empty] = app.pkg else grid.add(app.pkg)
                    }
                    onGridChange(grid)
                    menuApp = null
                },
                onAppInfo = {
                    menuApp = null
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${app.pkg}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                },
                onDismiss = { menuApp = null },
            )
        }

        if (showWallpapers) {
            DeXWallpaperDialog(
                current = wallpaper,
                onPick = { onWallpaper(it.key); showWallpapers = false },
                onDismiss = { showWallpapers = false },
            )
        }

        if (showShortcuts) {
            DeXShortcutsDialog(onDismiss = { onShortcuts(false) })
        }
    }
}

@Composable
private fun DeXDesktopMenu(
    onDismiss: () -> Unit,
    onOpenDrawer: () -> Unit,
    onWallpapers: () -> Unit,
    onOpenManager: () -> Unit,
    onExit: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 3.dp,
            modifier = Modifier.width(250.dp),
        ) {
            Column(Modifier.padding(8.dp)) {
                DesktopMenuRow(Icons.Rounded.DesktopWindows, "All apps", onOpenDrawer)
                DesktopMenuRow(Icons.Rounded.Wallpaper, "Wallpaper", onWallpapers)
                DesktopMenuRow(Icons.Rounded.Settings, "Opensung Manager", onOpenManager)
                DesktopMenuRow(Icons.Rounded.PowerSettingsNew, "Exit DeX", onExit, danger = true)
            }
        }
    }
}

@Composable
private fun DesktopMenuRow(icon: ImageVector, label: String, onClick: () -> Unit, danger: Boolean = false) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
        }
    }
}
