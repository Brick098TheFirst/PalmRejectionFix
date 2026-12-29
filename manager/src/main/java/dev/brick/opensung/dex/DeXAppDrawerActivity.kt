package dev.brick.opensung.dex

import android.content.Intent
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Store
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Windows-style All Apps panel: a narrow left panel above the taskbar, no auto keyboard. */
class DeXAppDrawerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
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
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recreate()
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

@Composable
private fun DeXAllAppsPanel(
    prefs: Prefs,
    initialQuery: String,
    onPrefsChange: (Prefs) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rootFocus = remember { FocusRequester() }

    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var query by remember { mutableStateOf(initialQuery) }
    var selected by remember { mutableIntStateOf(0) }
    var menuApp by remember { mutableStateOf<AppEntry?>(null) }
    var fieldFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { runCatching { Apps.launchable(context) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { rootFocus.requestFocus() }
    }

    val results = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) apps
        else apps.filter { it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true) }
    }
    LaunchedEffect(results) {
        if (selected >= results.size) selected = (results.size - 1).coerceAtLeast(0)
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

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))) {
        // Clicking outside the panel closes it; the panel itself sits above.
        Box(
            Modifier
                .fillMaxSize()
                .dexClickable(onClick = onClose)
        )

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 3.dp,
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 10.dp, top = 12.dp, bottom = 86.dp)
                .width(372.dp)
                .fillMaxHeight(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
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
                            Key.DirectionRight -> {
                                if (results.isNotEmpty()) selected = (selected + 1).coerceAtMost(results.lastIndex)
                                true
                            }
                            Key.DirectionLeft -> {
                                if (results.isNotEmpty()) selected = (selected - 1).coerceAtLeast(0)
                                true
                            }
                            Key.DirectionDown -> {
                                if (results.isNotEmpty()) selected = (selected + 4).coerceAtMost(results.lastIndex)
                                true
                            }
                            Key.DirectionUp -> {
                                if (results.isNotEmpty()) selected = (selected - 4).coerceAtLeast(0)
                                true
                            }
                            Key.Backspace -> {
                                if (query.isNotEmpty()) query = query.dropLast(1)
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
                // Search field: not focused automatically, so the keyboard never pops up on open.
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    "Search",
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
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                if (results.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "No apps found",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        contentPadding = PaddingValues(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(results, key = { _, app -> app.pkg }) { index, app ->
                            val active = index == selected
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .height(86.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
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
                                    .padding(horizontal = 2.dp),
                            ) {
                                DeXAppIcon(entry = app, size = 44.dp)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    app.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 12.sp,
                                )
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
                val grid = prefs.dexGrid.toMutableList()
                val existing = grid.indexOf(app.pkg)
                if (existing >= 0) {
                    grid[existing] = ""
                    while (grid.isNotEmpty() && grid.last().isEmpty()) grid.removeAt(grid.lastIndex)
                } else {
                    val empty = grid.indexOfFirst { it.isEmpty() }
                    if (empty >= 0) grid[empty] = app.pkg else grid.add(app.pkg)
                }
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
