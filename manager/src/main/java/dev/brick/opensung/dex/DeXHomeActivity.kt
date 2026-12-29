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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.foundation.focusable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
import dev.brick.opensung.R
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
 * Opensung DeX home: a Windows-like desktop with an invisible icon grid, right-click
 * menus, drag-to-arrange, keyboard navigation and type-to-search. It is the HOME
 * activity while DeX mode is active; the floating taskbar comes from [DeXService].
 */
class DeXHomeActivity : ComponentActivity() {

    private var showShortcuts by mutableStateOf(false)

    private val exitReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == DeXService.ACTION_DEX_EXIT) finishAffinity()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()
        showShortcuts = intent?.getBooleanExtra(EXTRA_SHOW_SHORTCUTS, false) == true
        ContextCompat.registerReceiver(
            this,
            exitReceiver,
            IntentFilter(DeXService.ACTION_DEX_EXIT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        DeXService.start(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Back on the desktop does nothing, like DeX / Windows; the taskbar owns navigation.
                if (showShortcuts) showShortcuts = false
            }
        })
        setContent {
            val context = this
            var prefs by remember { mutableStateOf(Store.load(context)) }
            var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
            var ready by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()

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
                    delay(1200)
                    val fresh = Store.load(context)
                    if (fresh != prefs) prefs = fresh
                }
            }
            // First run: seed a sensible desktop and taskbar without asking.
            LaunchedEffect(ready, prefs.dexLayoutReady, apps.size) {
                if (ready && !prefs.dexLayoutReady && apps.isNotEmpty()) {
                    val next = prefs.copy(
                        dexLayoutReady = true,
                        dexDesktop = DeXManager.defaultDesktop(apps),
                        dexPinned = DeXManager.defaultPinned(apps),
                    )
                    prefs = next
                    withContext(Dispatchers.IO) { Store.save(context, next) }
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
                    if (result.message.isNotBlank() || !result.ok) {
                        Toast.makeText(context, result.message.ifBlank { "Could not open ${app.label}" }, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            fun updateDesktop(list: List<String>) = update { it.copy(dexDesktop = list) }
            fun updatePinned(list: List<String>) = update { it.copy(dexPinned = list) }
            fun exitDeX() {
                scope.launch {
                    withContext(Dispatchers.IO) { DeXManager.exitAndRestore(context) }
                    finishAffinity()
                }
            }

            OpensungTheme(
                mode = prefs.themeMode,
                palette = prefs.menuLook.takeIf { prefs.appColorTheme },
            ) {
                DeXDesktopScreen(
                    prefs = prefs,
                    apps = apps,
                    ready = ready,
                    showShortcuts = showShortcuts,
                    onShortcuts = { showShortcuts = it },
                    onOpenDrawer = { DeXManager.openDrawer(context) },
                    onLaunch = { app, fullscreen -> launch(app, fullscreen) },
                    onDesktopChange = ::updateDesktop,
                    onPinnedChange = ::updatePinned,
                    onWallpaper = { key -> update { it.copy(dexWallpaper = key) } },
                    onOpenManager = {
                        startActivity(
                            Intent(context, MainActivity::class.java).addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            )
                        )
                    },
                    onExit = ::exitDeX,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_SHOW_SHORTCUTS, false)) showShortcuts = true
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (Store.load(this).dexEnabled) DeXService.start(this)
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
            // Type-to-search on the desktop, like Windows: letters/numbers open the drawer.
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
    ready: Boolean,
    showShortcuts: Boolean,
    onShortcuts: (Boolean) -> Unit,
    onOpenDrawer: () -> Unit,
    onLaunch: (AppEntry, Boolean) -> Unit,
    onDesktopChange: (List<String>) -> Unit,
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
    val desktopApps = remember(prefs.dexDesktop, apps) {
        prefs.dexDesktop.mapNotNull { byPkg[it] }
    }
    var selected by remember { mutableIntStateOf(-1) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    var menuIndex by remember { mutableIntStateOf(-1) }
    var showDesktopMenu by remember { mutableStateOf(false) }
    var showWallpapers by remember { mutableStateOf(false) }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(showShortcuts) {
        if (!showShortcuts) runCatching { focusRequester.requestFocus() }
    }
    LaunchedEffect(Unit) {
        delay(350)
        runCatching { focusRequester.requestFocus() }
    }

    fun moveDesktop(from: Int, to: Int) {
        val list = prefs.dexDesktop.toMutableList()
        if (from !in list.indices) return
        val item = list.removeAt(from)
        val target = to.coerceIn(0, list.size)
        list.add(target, item)
        onDesktopChange(list)
        selected = target
    }

    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        if (desktopApps.isNotEmpty()) selected = (if (selected <= 0) desktopApps.size - 1 else selected - 1)
                        true
                    }
                    Key.DirectionRight -> {
                        if (desktopApps.isNotEmpty()) selected = (if (selected < 0 || selected >= desktopApps.lastIndex) 0 else selected + 1)
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (desktopApps.isNotEmpty()) selected = if (selected < 0) 0 else (selected + 4) % desktopApps.size
                        true
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        desktopApps.getOrNull(selected)?.let { onLaunch(it, false) }
                        true
                    }
                    Key.Delete, Key.Backspace -> {
                        desktopApps.getOrNull(selected)?.let { app ->
                            onDesktopChange(prefs.dexDesktop.filter { it != app.pkg })
                            selected = -1
                        }
                        true
                    }
                    Key.Menu -> {
                        desktopApps.getOrNull(selected)?.let { app ->
                            menuApp = app
                            menuIndex = selected
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        DeXWallpaperBackground(wallpaper, Modifier.fillMaxSize())

        // Background layer: right-click / long-press for desktop options, tap to clear menus.
        Box(
            Modifier
                .fillMaxSize()
                .onSecondaryClick {
                    if (!showShortcuts) showDesktopMenu = true
                }
                .combinedClickable(
                    onClick = { showDesktopMenu = false },
                    onLongClick = { showDesktopMenu = true },
                )
        )

        Column(Modifier.fillMaxSize().padding(top = 10.dp, start = 12.dp, end = 12.dp, bottom = 84.dp)) {
            // Thin status row.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .padding(horizontal = 6.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = if (lightWallpaper) 0.08f else 0.24f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_dex),
                            contentDescription = null,
                            tint = labelColor,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Opensung DeX",
                            style = MaterialTheme.typography.labelLarge,
                            color = labelColor,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = { onOpenDrawer() },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = if (lightWallpaper) 0.08f else 0.24f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_search),
                            contentDescription = null,
                            tint = labelColor,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Search apps",
                            style = MaterialTheme.typography.labelMedium,
                            color = labelColor,
                        )
                    }
                }
            }

            // Desktop icon grid surface.
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 10.dp)
            ) {
                val cellW = 108.dp
                val cellH = 118.dp
                val cols = (maxWidth / cellW).toInt().coerceAtLeast(1)
                val rows = (maxHeight / cellH).toInt().coerceAtLeast(1)
                val slots = (cols * rows).coerceAtLeast(1)
                val shown = desktopApps.take(slots)

                if (!ready && desktopApps.isEmpty()) {
                    Text(
                        "Preparing your desktop…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = labelColor.copy(alpha = 0.75f),
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else if (desktopApps.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(30.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 26.dp, vertical = 22.dp),
                        ) {
                            Text(
                                "An empty desktop, ready for your apps",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Open the app drawer, right-click (or hold) an app and choose “Add to desktop”.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(14.dp))
                            Button(onClick = onOpenDrawer) { Text("Open app drawer") }
                        }
                    }
                }

                shown.forEachIndexed { index, app ->
                    val col = index % cols
                    val row = index / cols
                    val dragging = draggingIndex == index
                    val isSelected = selected == index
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
                                alpha = if (dragging) 0.9f else 1f
                            }
                            .pointerInput(app.pkg, prefs.dexDesktop) {
                                detectDragGestures(
                                    onDragStart = {
                                        draggingIndex = index
                                        dragOffset = Offset.Zero
                                        selected = index
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount
                                    },
                                    onDragEnd = {
                                        val targetCol = (col + (dragOffset.x / cellW.toPx()).roundToInt()).coerceIn(0, cols - 1)
                                        val targetRow = (row + (dragOffset.y / cellH.toPx()).roundToInt()).coerceIn(0, rows - 1)
                                        val target = (targetRow * cols + targetCol).coerceIn(0, (prefs.dexDesktop.size - 1).coerceAtLeast(0))
                                        draggingIndex = -1
                                        dragOffset = Offset.Zero
                                        if (target != index) moveDesktop(index, target)
                                    },
                                    onDragCancel = {
                                        draggingIndex = -1
                                        dragOffset = Offset.Zero
                                    },
                                )
                            }
                            .combinedClickable(
                                onClick = {
                                    selected = index
                                    onLaunch(app, false)
                                },
                                onLongClick = {
                                    selected = index
                                    menuApp = app
                                    menuIndex = index
                                },
                            )
                            .onSecondaryClick {
                                selected = index
                                menuApp = app
                                menuIndex = index
                            },
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(
                                    if (isSelected) Color.White.copy(alpha = if (lightWallpaper) 0.35f else 0.18f)
                                    else Color.Transparent
                                )
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(Color.Black.copy(alpha = 0.10f)),
                            ) {
                                DeXAppIcon(entry = app, size = 52.dp)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = labelColor,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = if (lightWallpaper) 0.25f else 0.30f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }

        // Desktop context menu
        if (showDesktopMenu) {
            DeXDesktopMenu(
                onDismiss = { showDesktopMenu = false },
                onOpenDrawer = { showDesktopMenu = false; onOpenDrawer() },
                onWallpapers = { showDesktopMenu = false; showWallpapers = true },
                onOpenManager = { showDesktopMenu = false; onOpenManager() },
                onExit = { showDesktopMenu = false; onExit() },
            )
        }

        // App context menu
        menuApp?.let { app ->
            DeXAppMenu(
                app = app,
                pinned = app.pkg in prefs.dexPinned,
                onDesktop = app.pkg in prefs.dexDesktop,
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
                    val next = if (app.pkg in prefs.dexDesktop) prefs.dexDesktop - app.pkg
                    else (prefs.dexDesktop + app.pkg).distinct()
                    onDesktopChange(next)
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
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 6.dp,
            modifier = Modifier.width(300.dp),
        ) {
            Column(Modifier.padding(10.dp)) {
                Text(
                    "Desktop",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
                DeXMenuItem(R.drawable.ic_apps, "Open app drawer", onOpenDrawer)
                DeXMenuItem(R.drawable.ic_wallpaper, "Change wallpaper", onWallpapers)
                DeXMenuItem(R.drawable.ic_settings, "Open Opensung Manager", onOpenManager)
                DeXMenuItem(R.drawable.ic_power, "Exit Opensung DeX", onExit, danger = true)
            }
        }
    }
}

@Composable
private fun DeXMenuItem(icon: Int, title: String, onClick: () -> Unit, danger: Boolean = false) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, color = tint)
        }
    }
}
