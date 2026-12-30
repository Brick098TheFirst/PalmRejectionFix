package dev.brick.opensung.dex

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent as AndroidKeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.ContextCompat
import dev.brick.opensung.MainActivity
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.DeXGrid
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Store
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Windows-style All Apps panel: a narrow left panel above the taskbar with a search
 * field, an alphabetical app list and an A–Z jump index. The search field is not
 * auto-focused, so the keyboard only opens when the user taps it; hardware keyboards
 * can type into the panel immediately.
 */
class DeXAppDrawerActivity : ComponentActivity() {

    private val exitReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == DeXService.ACTION_DEX_EXIT) finishAffinity()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        ContextCompat.registerReceiver(
            this,
            exitReceiver,
            IntentFilter(DeXService.ACTION_DEX_EXIT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val initialQuery = intent?.getStringExtra(EXTRA_QUERY).orEmpty()
        setContent {
            val context = this
            var prefs by remember { mutableStateOf(Store.load(context)) }
            OpensungTheme(
                mode = prefs.themeMode,
                palette = prefs.menuLook.takeIf { prefs.appColorTheme },
            ) {
                DeXAllAppsPanel(
                    prefs = prefs,
                    initialQuery = initialQuery,
                    onPrefsChange = { next ->
                        prefs = next
                        Thread { Store.save(context, next) }.start()
                    },
                    onOpenManager = {
                        startActivity(
                            Intent(context, MainActivity::class.java).addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            )
                        )
                        finish()
                    },
                    onExitDeX = {
                        finish()
                        DeXManager.startExitFlow(context)
                    },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(exitReceiver) }
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: AndroidKeyEvent): Boolean {
        if (event.action == AndroidKeyEvent.ACTION_DOWN && event.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE) {
            finish()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val EXTRA_QUERY = "query"
    }
}

private sealed interface AppListRow {
    data class Header(val letter: String) : AppListRow
    data class App(val entry: AppEntry) : AppListRow
}

@Composable
private fun DeXAllAppsPanel(
    prefs: Prefs,
    initialQuery: String,
    onPrefsChange: (Prefs) -> Unit,
    onOpenManager: () -> Unit,
    onExitDeX: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val rootFocus = remember { FocusRequester() }
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val panelWidth = minOf(438, (screenWidthDp * 0.92f).toInt()).coerceAtLeast(300).dp

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var query by remember { mutableStateOf(initialQuery) }
    var selected by remember { mutableIntStateOf(0) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    var fieldFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { runCatching { Apps.launchable(context) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { rootFocus.requestFocus() }
    }

    val results = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) apps
        else apps.filter { it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true) }
    }
    val rows = remember(results) {
        val out = ArrayList<AppListRow>()
        var last = ""
        for (app in results) {
            val ch = app.label.firstOrNull()?.uppercaseChar()
            val letter = if (ch != null && ch in 'A'..'Z') ch.toString() else "#"
            if (letter != last) {
                out.add(AppListRow.Header(letter))
                last = letter
            }
            out.add(AppListRow.App(app))
        }
        out
    }
    val letterIndex = remember(rows) {
        val map = LinkedHashMap<String, Int>()
        rows.forEachIndexed { index, row -> if (row is AppListRow.Header) map[row.letter] = index }
        map
    }
    val indexByPkg = remember(results) {
        results.withIndex().associate { (index, app) -> app.pkg to index }
    }
    LaunchedEffect(results) {
        if (selected >= results.size) selected = (results.size - 1).coerceAtLeast(0)
    }
    LaunchedEffect(selected, results) {
        val pkg = results.getOrNull(selected)?.pkg ?: return@LaunchedEffect
        val rowIndex = rows.indexOfFirst { it is AppListRow.App && it.entry.pkg == pkg }
        if (rowIndex >= 0) runCatching { listState.animateScrollToItem(rowIndex) }
    }

    fun launch(app: AppEntry, fullscreen: Boolean = false) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                DeXManager.launchApp(context, app.pkg, app.component, freeform = true, fullscreen = fullscreen)
            }
            if (!result.ok || result.message.isNotBlank()) {
                Toast.makeText(context, result.message.ifBlank { "Could not open ${app.label}" }, Toast.LENGTH_SHORT).show()
            }
            if (result.ok) onClose()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f))) {
        // Clicking outside the panel closes it.
        Box(
            Modifier
                .fillMaxSize()
                .dexClickable(key = "scrim", onClick = onClose)
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 8.dp, top = 10.dp, bottom = 86.dp)
                .width(panelWidth)
                .fillMaxHeight(),
        ) {
            Row(Modifier.fillMaxSize()) {
                // Windows Start-style rail: Settings and Power (Exit DeX).
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(46.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(vertical = 10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.Apps,
                                contentDescription = "All apps",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Spacer(Modifier.weight(1f))
                    RailButton(Icons.Rounded.Settings, "Opensung Manager", onOpenManager)
                    Spacer(Modifier.height(8.dp))
                    RailButton(
                        Icons.Rounded.PowerSettingsNew,
                        "Exit Opensung DeX",
                        onExitDeX,
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = 12.dp, top = 12.dp, end = 6.dp, bottom = 8.dp)
                        .focusRequester(rootFocus)
                        .focusable()
                        .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        if (fieldFocused) {
                            if (event.key == Key.Escape) {
                                onClose()
                                return@onPreviewKeyEvent true
                            }
                            return@onPreviewKeyEvent false
                        }
                        when (event.key) {
                            Key.Escape -> {
                                onClose()
                                true
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                results.getOrNull(selected)?.let { launch(it) }
                                true
                            }
                            Key.DirectionDown, Key.DirectionRight -> {
                                if (results.isNotEmpty()) selected = (selected + 1).coerceAtMost(results.lastIndex)
                                true
                            }
                            Key.DirectionUp, Key.DirectionLeft -> {
                                if (results.isNotEmpty()) selected = (selected - 1).coerceAtLeast(0)
                                true
                            }
                            Key.Backspace -> {
                                if (query.isNotEmpty()) {
                                    query = query.dropLast(1)
                                    selected = 0
                                }
                                true
                            }
                            else -> {
                                val cp = event.utf16CodePoint
                                if (cp in 32..126 && query.length < 40) {
                                    val ch = cp.toChar()
                                    if (ch.isLetterOrDigit() || ch == ' ') {
                                        query += ch
                                        selected = 0
                                        true
                                    } else false
                                } else false
                            }
                        }
                    }
            ) {
                // Search field — never auto-focused, so no keyboard pops up on open.
                Surface(
                    shape = RoundedCornerShape(21.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    "Search apps",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = {
                                    query = it
                                    selected = 0
                                },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    results.getOrNull(selected)?.let { launch(it) }
                                }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { fieldFocused = it.isFocused },
                            )
                        }
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                if (results.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "No apps found",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Row(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(bottom = 8.dp),
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            items(
                                items = rows,
                                key = { row ->
                                    when (row) {
                                        is AppListRow.Header -> "h:${row.letter}"
                                        is AppListRow.App -> "a:${row.entry.pkg}"
                                    }
                                },
                            ) { row ->
                                when (row) {
                                    is AppListRow.Header -> {
                                        Text(
                                            row.letter,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 3.dp),
                                        )
                                    }

                                    is AppListRow.App -> {
                                        val app = row.entry
                                        val index = indexByPkg[app.pkg] ?: 0
                                        val active = index == selected
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(end = 4.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                                    else Color.Transparent
                                                )
                                                .dexClickable(
                                                    key = "${app.pkg}:$index:$query",
                                                    onClick = {
                                                        selected = index
                                                        launch(app)
                                                    },
                                                    onLongPress = {
                                                        selected = index
                                                        menuApp = app
                                                    },
                                                    onSecondary = {
                                                        selected = index
                                                        menuApp = app
                                                    },
                                                )
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                        ) {
                                            DeXAppIcon(entry = app, size = 30.dp)
                                            Spacer(Modifier.width(12.dp))
                                            Text(
                                                app.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Windows-style A–Z jump index.
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Top,
                            modifier = Modifier
                                .width(22.dp)
                                .fillMaxHeight()
                                .padding(top = 4.dp),
                        ) {
                            letterIndex.keys.forEach { letter ->
                                Text(
                                    letter,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .dexClickable(
                                            key = "idx:$letter:$query",
                                            onClick = {
                                                scope.launch {
                                                    letterIndex[letter]?.let { listState.animateScrollToItem(it) }
                                                }
                                            },
                                        )
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }

    menuApp?.let { app ->
        DeXAppMenu(
            app = app,
            pinned = app.pkg in prefs.dexPinned,
            onDesktop = app.pkg in prefs.dexGrid,
            onOpenWindow = {
                menuApp = null
                launch(app, false)
            },
            onOpenFullscreen = {
                menuApp = null
                launch(app, true)
            },
            onTogglePin = {
                val next = if (app.pkg in prefs.dexPinned) prefs.dexPinned - app.pkg
                else (prefs.dexPinned + app.pkg).distinct()
                onPrefsChange(prefs.copy(dexPinned = next))
                menuApp = null
            },
            onToggleDesktop = {
                val grid = if (app.pkg in prefs.dexGrid) DeXGrid.remove(prefs.dexGrid, app.pkg)
                else DeXGrid.add(prefs.dexGrid, app.pkg)
                onPrefsChange(prefs.copy(dexGrid = grid))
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
}

@Composable
private fun RailButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        modifier = Modifier.size(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
        }
    }
}
