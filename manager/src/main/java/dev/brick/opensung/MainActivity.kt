package dev.brick.opensung

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import dev.brick.opensung.capture.CaptureWorkspace
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.Cursor
import dev.brick.opensung.core.Daemon
import dev.brick.opensung.core.Foreground
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.ModuleConfig
import dev.brick.opensung.core.OpensungNotes
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Root
import dev.brick.opensung.core.ScreenshotA11yService
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import dev.brick.opensung.overlay.HoverService
import dev.brick.opensung.ui.ActionPicker
import dev.brick.opensung.ui.AppPicker
import dev.brick.opensung.ui.DrawTestScreen
import dev.brick.opensung.ui.ExceptionsScreen
import dev.brick.opensung.ui.ManagerActions
import dev.brick.opensung.ui.ManagerScreen
import dev.brick.opensung.ui.ManagerState
import dev.brick.opensung.ui.OnboardingScreen
import dev.brick.opensung.ui.OpensungTheme
import dev.brick.opensung.ui.RootState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which dialog is open, if any. */
private sealed interface Screen {
    data object Exceptions : Screen
    data object DrawTest : Screen
    data class SlotPicker(val index: Int) : Screen
    data class SlotApp(val index: Int) : Screen
    data class EdgePicker(val index: Int) : Screen
    data class EdgeApp(val index: Int) : Screen
    data class ActionPickerFor(val gesture: Gesture) : Screen
    data class GestureApp(val gesture: Gesture) : Screen
    data class ExemptApp(val forButton: Boolean) : Screen
}

/**
 * The manager, and nothing else: every slow thing (root, files, package list) runs
 * off the main thread and lands back on it as state. Preferences and the onboarding
 * wizard never touch root; root is only used when the manager is open.
 */
class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TAB = "tab"
    }

    private var state by mutableStateOf(ManagerState())
    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var screen by mutableStateOf<Screen?>(null)
    private var requestedTab by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedTab = intent?.getStringExtra(EXTRA_TAB)
        setContent {
            OpensungTheme(
                mode = state.prefs.themeMode,
                palette = state.prefs.menuLook.takeIf { state.prefs.appColorTheme },
            ) {
                if (!state.loaded) {
                    StartupLoading()
                } else if (!state.prefs.onboarded) {
                    OnboardingScreen(
                        prefs = state.prefs,
                        palmEnabled = state.enabled,
                        config = state.config,
                        notesInstalled = state.notesInstalled,
                        notesVersion = state.notesVersion,
                        onPalmToggle = ::setPalmRejection,
                        onUpdate = { savePrefs(it) },
                        onConfig = ::setConfig,
                        onOpenNotes = ::openNotes,
                        onOpenEdgePanel = ::openEdgePanel,
                        onDone = { savePrefs(state.prefs.copy(onboarded = true)) },
                    )
                } else {
                    ManagerScreen(
                        state = state,
                        initialTab = requestedTab,
                        onTabConsumed = { requestedTab = null },
                        actions = ManagerActions(
                            onTogglePalmRejection = ::setPalmRejection,
                            onToggleIcon = { on -> savePrefs(state.prefs.copy(iconEnabled = on)) },
                            onToggleIdleHide = { on -> savePrefs(state.prefs.copy(iconIdleHide = on)) },
                            onToggleAutoOpen = { on -> savePrefs(state.prefs.copy(autoOpenMenu = on)) },
                            onToggleSnap = { on -> savePrefs(state.prefs.copy(iconSnapEdges = on)) },
                            onPosition = { x, y ->
                                savePrefs(state.prefs.copy(xFraction = x, yFraction = y))
                            },
                            onLayout = { layout -> savePrefs(state.prefs.copy(menuLayout = layout)) },
                            onMenuText = { on -> savePrefs(state.prefs.copy(menuText = on)) },
                            onAnimation = { animation -> savePrefs(state.prefs.copy(menuAnimation = animation)) },
                            onLook = { look -> savePrefs(state.prefs.copy(menuLook = look)) },
                            onButtonTheme = { theme -> savePrefs(state.prefs.copy(buttonTheme = theme)) },
                            onIconGlow = { on -> savePrefs(state.prefs.copy(iconGlow = on)) },
                            onIconSize = { size -> savePrefs(state.prefs.copy(iconSizeDp = size)) },
                            onMenuHaptic = { on -> savePrefs(state.prefs.copy(menuHaptic = on)) },
                            onCloseOutside = { on -> savePrefs(state.prefs.copy(menuCloseOutside = on)) },
                            onQuickNoteInNotes = { on -> savePrefs(state.prefs.copy(quickNoteInNotes = on)) },
                            onAppColorTheme = { on -> savePrefs(state.prefs.copy(appColorTheme = on)) },
                            onSlotClick = ::openPicker,
                            onClearSlot = ::clearSlot,
                            onRefresh = { Root.retry(); refresh() },
                            onRequestOverlay = ::requestOverlay,
                            onStartService = { startHoverService() },
                            onConfig = ::setConfig,
                            onApplyConfig = ::applyConfig,
                            onOpenExceptions = { screen = Screen.Exceptions },
                            onReset = ::resetConfig,
                            onEditGesture = { gesture -> screen = Screen.ActionPickerFor(gesture) },
                            onOpenDrawTest = { screen = Screen.DrawTest },
                            onFixFingers = ::fixFingers,
                            onTheme = { mode -> savePrefs(state.prefs.copy(themeMode = mode)) },
                            onShowTouches = ::setShowTouches,
                            onRunAction = ::runAction,
                            onEdgeEnabled = { on -> savePrefs(state.prefs.copy(edgeEnabled = on)) },
                            onEdgeSide = { side -> savePrefs(state.prefs.copy(edgeSide = side)) },
                            onEdgeY = { y -> savePrefs(state.prefs.copy(edgeYFraction = y.coerceIn(0.05f, 0.95f))) },
                            onEdgeHandleSize = { dp -> savePrefs(state.prefs.copy(edgeHandleDp = dp.coerceIn(44f, 84f))) },
                            onEdgeHaptic = { on -> savePrefs(state.prefs.copy(edgeHaptic = on)) },
                            onEdgeShape = { shape -> savePrefs(state.prefs.copy(edgeShape = shape)) },
                            onEdgeTheme = { theme -> savePrefs(state.prefs.copy(edgeTheme = theme)) },
                            onEdgeSlotClick = ::openEdgePicker,
                            onEdgeClear = ::clearEdgeSlot,
                            onEdgeReset = { savePrefs(state.prefs.copy(edgeSlots = Prefs.defaultEdgeSlots())) },
                            onOpenEdgePanel = ::openEdgePanel,
                            onOpenNotes = ::openNotes,
                            onReplaySetup = { savePrefs(state.prefs.copy(onboarded = false)) },
                        ),
                    )

                    when (val current = screen) {
                        Screen.Exceptions -> ExceptionsScreen(
                            prefs = state.prefs,
                            onChange = { savePrefs(it) },
                            onAdd = { forButton -> screen = Screen.ExemptApp(forButton) },
                            onDismiss = { screen = null },
                        )

                        Screen.DrawTest -> DrawTestScreen(onBack = { screen = null })

                        is Screen.ActionPickerFor -> ActionPicker(
                            title = current.gesture.title,
                            current = state.prefs.action(current.gesture),
                            onPick = { slot ->
                                setPenAction(current.gesture, slot)
                                screen = null
                            },
                            onPickApp = { screen = Screen.GestureApp(current.gesture) },
                            onDismiss = { screen = null },
                        )

                        is Screen.GestureApp -> AppPicker(
                            apps = apps,
                            onPick = { entry ->
                                setPenAction(
                                    current.gesture,
                                    Slot(type = "app", value = entry.pkg, label = entry.label),
                                )
                                screen = null
                            },
                            onDismiss = { screen = null },
                        )

                        is Screen.ExemptApp -> AppPicker(
                            apps = apps,
                            onPick = { entry ->
                                addExempt(entry.pkg, current.forButton)
                                screen = Screen.Exceptions
                            },
                            onDismiss = { screen = Screen.Exceptions },
                        )

                        is Screen.SlotPicker -> ActionPicker(
                            title = "Menu entry ${current.index + 1}",
                            current = state.prefs.slots.getOrNull(current.index) ?: Slot(),
                            onPick = { slot ->
                                assignSlot(current.index, slot)
                                screen = null
                            },
                            onPickApp = { screen = Screen.SlotApp(current.index) },
                            onDismiss = { screen = null },
                        )

                        is Screen.SlotApp -> AppPicker(
                            apps = apps,
                            onPick = { entry ->
                                assignApp(current.index, entry)
                                screen = null
                            },
                            onDismiss = { screen = Screen.SlotPicker(current.index) },
                        )

                        is Screen.EdgePicker -> ActionPicker(
                            title = "Edge shortcut ${current.index + 1}",
                            current = state.prefs.edgeSlots.getOrNull(current.index) ?: Slot(),
                            onPick = { slot ->
                                assignEdgeSlot(current.index, slot)
                                screen = null
                            },
                            onPickApp = { screen = Screen.EdgeApp(current.index) },
                            onDismiss = { screen = null },
                        )

                        is Screen.EdgeApp -> AppPicker(
                            apps = apps,
                            onPick = { entry ->
                                assignEdgeApp(current.index, entry)
                                screen = null
                            },
                            onDismiss = { screen = Screen.EdgePicker(current.index) },
                        )

                        null -> Unit
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedTab = intent.getStringExtra(EXTRA_TAB)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // --- state ----------------------------------------------------------------

    /**
     * The screenshot action needs the Opensung accessibility service connected; the module
     * enables it at install and at boot, and this closes the gap for a hand-installed APK
     * or after the user cleared accessibility settings.
     */
    private fun screenshotService(): Boolean {
        if (ScreenshotA11yService.connected) return true
        ScreenshotA11yService.enable(cacheDir)
        return ScreenshotA11yService.connected
    }

    private fun fixFingers() {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Daemon.restart() }
            Toast.makeText(
                this@MainActivity,
                if (ok) "Palm rejection restarted - fingers should work" else
                    "Could not restart the daemon - see Advanced -> Setup -> Status",
                Toast.LENGTH_LONG,
            ).show()
            refresh()
        }
    }

    /** Re-read everything; root is only used while this foreground screen is open. */
    private fun refresh() {
        lifecycleScope.launch {
            val fresh = withContext(Dispatchers.IO) {
                Store.invalidate()
                val prefs = Store.load(this@MainActivity)
                val rootGranted = Root.available()
                val cursor = if (rootGranted) Cursor.snapshot() else Cursor.Snapshot()
                if (rootGranted) Foreground.sync(this@MainActivity, prefs, allowRoot = true)
                ManagerState(
                    enabled = if (rootGranted) ModuleConfig.enabled() else true,
                    prefs = prefs,
                    status = if (rootGranted) ModuleConfig.status() else emptyMap(),
                    config = if (rootGranted) ModuleConfig.values() else emptyMap(),
                    daemonRunning = if (rootGranted) ModuleConfig.daemonRunning() else false,
                    canDraw = HoverService.canDraw(this@MainActivity),
                    rootState = if (rootGranted) RootState.Granted else RootState.Denied,
                    serviceRunning = HoverService.isRunning,
                    cursorVariant = cursor.variant,
                    cursorInstalled = cursor.installed,
                    showTouches = cursor.showTouches,
                    penFiles = cursor.penFiles,
                    appVersion = BuildConfig.VERSION_NAME,
                    screenshotService = if (rootGranted) screenshotService() else ScreenshotA11yService.connected,
                    notesInstalled = OpensungNotes.isInstalled(this@MainActivity),
                    notesVersion = OpensungNotes.versionName(this@MainActivity),
                    loaded = true,
                )
            }
            state = fresh
        }
    }

    private fun setPalmRejection(on: Boolean) {
        state = state.copy(enabled = on) // instant feedback, corrected by refresh()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { ModuleConfig.setEnabled(on, cacheDir) }
            if (!ok) state = state.copy(enabled = !on)
            refresh()
        }
    }

    /** One key in config.conf, applied by restarting the daemon through action.sh. */
    private fun setConfig(key: String, value: String) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                ModuleConfig.setValue(key, value, cacheDir)
            }
            if (!ok) toast("Could not write config.conf")
            refresh()
        }
    }

    /** Apply a whole profile in one config write and one daemon restart. */
    private fun applyConfig(values: Map<String, String>) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                ModuleConfig.setValues(values, cacheDir)
            }
            if (!ok) toast("Could not write config.conf")
            refresh()
        }
    }

    /** Run an Air Command / Home / Features / Edge tool. */
    private fun runAction(slot: Slot) {
        when (slot.type) {
            "select", "write", "note", "notes", "notesapp" -> CaptureWorkspace.launch(this, slot)
            "menu" -> HoverService.toggleMenuFrom(this)
            "app", "magnifier", "aircommand" -> {
                val message = PenButton.performSlot(this, slot)
                if (message != null) toast(message)
            }

            else -> lifecycleScope.launch {
                val message = withContext(Dispatchers.IO) {
                    PenButton.performSlot(this@MainActivity, slot)
                }
                if (message != null) toast(message)
                refresh()
            }
        }
    }

    private fun resetConfig() {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { ModuleConfig.reset(cacheDir) }
            if (!ok) toast("Could not reset config.conf")
            refresh()
        }
    }

    private fun savePrefs(prefs: Prefs) {
        state = state.copy(prefs = prefs)
        // Local preferences only: no root shell, and apply() makes the write cheap
        // enough to stay synchronous so rapid slider drags can never land out of order.
        Store.save(this@MainActivity, prefs)
        HoverService.reload(this@MainActivity)
    }

    private fun openPicker(index: Int) {
        screen = Screen.SlotPicker(index)
        loadApps()
    }

    private fun openEdgePicker(index: Int) {
        screen = Screen.EdgePicker(index)
        loadApps()
    }

    /** Show the real Edge panel overlay from the manager's Edge tab. */
    private fun openEdgePanel() {
        if (!HoverService.canDraw(this)) {
            requestOverlay()
            return
        }
        if (!state.prefs.edgeEnabled) {
            savePrefs(state.prefs.copy(edgeEnabled = true))
        }
        HoverService.openEdge(this)
    }

    /** Open opensung Notes; if it is not installed, open its release page instead. */
    private fun openNotes() {
        if (OpensungNotes.openApp(this)) return
        val opened = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OpensungNotes.RELEASES_URL)))
        }.isSuccess
        if (!opened) toast("Opensung Notes is not installed")
    }

    private fun loadApps() {
        lifecycleScope.launch {
            apps = withContext(Dispatchers.IO) { Apps.launchable(this@MainActivity) }
        }
    }

    private fun assignApp(index: Int, entry: AppEntry) {
        val slots = state.prefs.slots.toMutableList()
        while (slots.size < Prefs.SLOT_COUNT) slots.add(Slot())
        slots[index] = Slot(type = "app", value = entry.pkg, label = entry.label)
        savePrefs(state.prefs.copy(slots = slots.toList()))
    }

    private fun assignSlot(index: Int, slot: Slot) {
        val slots = state.prefs.slots.toMutableList()
        while (slots.size < Prefs.SLOT_COUNT) slots.add(Slot())
        slots[index] = slot
        savePrefs(state.prefs.copy(slots = slots.toList()))
    }

    private fun clearSlot(index: Int) {
        val slots = state.prefs.slots.toMutableList()
        if (index in slots.indices) slots[index] = Slot()
        savePrefs(state.prefs.copy(slots = slots.toList()))
    }

    private fun assignEdgeApp(index: Int, entry: AppEntry) {
        assignEdgeSlot(index, Slot(type = "app", value = entry.pkg, label = entry.label))
    }

    private fun assignEdgeSlot(index: Int, slot: Slot) {
        val slots = state.prefs.edgeSlots.toMutableList()
        while (slots.size < Prefs.EDGE_SLOT_COUNT) slots.add(Slot())
        if (index in slots.indices) slots[index] = slot
        savePrefs(state.prefs.copy(edgeSlots = slots.take(Prefs.EDGE_SLOT_COUNT)))
    }

    private fun clearEdgeSlot(index: Int) {
        val slots = state.prefs.edgeSlots.toMutableList()
        if (index in slots.indices) slots[index] = Slot()
        savePrefs(state.prefs.copy(edgeSlots = slots.take(Prefs.EDGE_SLOT_COUNT)))
    }

    private fun setPenAction(gesture: Gesture, slot: Slot) {
        val actions = HashMap(state.prefs.penActions)
        if (slot.type.isEmpty()) actions.remove(gesture.key) else actions[gesture.key] = slot
        savePrefs(state.prefs.copy(penActions = actions))
    }

    private fun addExempt(pkg: String, forButton: Boolean) {
        val prefs = state.prefs
        savePrefs(
            if (forButton) {
                prefs.copy(exemptButton = (prefs.exemptButton + pkg).distinct())
            } else {
                prefs.copy(exemptPalm = (prefs.exemptPalm + pkg).distinct())
            }
        )
    }

    // --- appearance ----------------------------------------------------------

    private fun setShowTouches(on: Boolean) {
        state = state.copy(showTouches = on)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { Cursor.setShowTouches(on) }
            refresh()
        }
    }

    // --- permissions and service ----------------------------------------------

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun requestOverlay() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun startHoverService() {
        if (!HoverService.canDraw(this)) {
            requestOverlay()
            return
        }
        HoverService.start(this)
    }
}

@androidx.compose.runtime.Composable
private fun StartupLoading() {
    Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            CircularProgressIndicator()
        }
    }
}
