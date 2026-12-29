package dev.brick.opensung

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dev.brick.opensung.core.AppEntry
import dev.brick.opensung.core.Apps
import dev.brick.opensung.core.Cursor
import dev.brick.opensung.core.Daemon
import dev.brick.opensung.core.DeXManager
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.ModuleConfig
import dev.brick.opensung.core.PenButton
import dev.brick.opensung.core.OpensungNotes
import dev.brick.opensung.capture.CaptureWorkspace
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.Root
import dev.brick.opensung.core.ScreenshotA11yService
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.Store
import dev.brick.opensung.dex.DeXService
import dev.brick.opensung.overlay.HoverService
import dev.brick.opensung.ui.ActionPicker
import dev.brick.opensung.ui.AppPicker
import dev.brick.opensung.ui.DrawTestScreen
import dev.brick.opensung.ui.ExceptionsScreen
import dev.brick.opensung.ui.ManagerActions
import dev.brick.opensung.ui.ManagerScreen
import dev.brick.opensung.ui.ManagerState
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
    data class ActionPickerFor(val gesture: Gesture) : Screen
    data class GestureApp(val gesture: Gesture) : Screen
    data class ExemptApp(val forButton: Boolean) : Screen
}

/**
 * The manager, and nothing else: every slow thing (root, files, package list) runs
 * off the main thread and lands back on it as state.
 */
class MainActivity : ComponentActivity() {

    private var state by mutableStateOf(ManagerState())
    private var apps by mutableStateOf<List<AppEntry>>(emptyList())
    private var screen by mutableStateOf<Screen?>(null)
    private var dexBusy by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // No permission dialogs: the module installs this app with -g and grants
        // SYSTEM_ALERT_WINDOW / START_FOREGROUND / GET_USAGE_STATS through appops as
        // root. The overlay button only exists for an APK sideloaded by hand.
        setContent {
            OpensungTheme(
                mode = state.prefs.themeMode,
                palette = state.prefs.menuLook.takeIf { state.prefs.appColorTheme },
            ) {
                ManagerScreen(
                    state = state,
                    dexBusy = dexBusy,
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
                        onDeXEnter = ::enterDeX,
                        onDeXExit = ::exitDeX,
                        onDeXOpen = ::openDeX,
                        onDeXWallpaper = { key ->
                            savePrefs(state.prefs.copy(dexWallpaper = key))
                            if (state.prefs.dexEnabled) {
                                lifecycleScope.launch(Dispatchers.IO) {
                                    DeXManager.syncSystemWallpaper(this@MainActivity, key, backupFirst = false)
                                }
                            }
                        },
                        onDeXResetLayout = {
                            savePrefs(state.prefs.copy(dexLayoutReady = false, dexGrid = emptyList(), dexPinned = emptyList()))
                        },
                        onDeXFreeform = { on ->
                            val next = state.prefs.copy(dexFreeform = on)
                            savePrefs(next)
                            if (next.dexEnabled) {
                                lifecycleScope.launch {
                                    withContext(Dispatchers.IO) { DeXManager.applyEnvironment(this@MainActivity, next) }
                                    refresh()
                                }
                            }
                        },
                        onDeXRepair = ::repairDeX,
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

                    null -> Unit
                }
            }
        }
        runInitialRepair()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun runInitialRepair() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { DeXManager.ensureV5Repair(this@MainActivity) }
            refresh()
        }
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

    /**
     * "The hand stopped working": the daemon may still be holding the touchscreen. Killing
     * it closes the grabbed device - the kernel releases the grab - and the Action script
     * starts it again. Root work, so off the main thread; the toast is the receipt.
     */
    private fun fixFingers() {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Daemon.restart() }
            Toast.makeText(
                this@MainActivity,
                if (ok) "Palm rejection restarted - fingers should work" else
                    "Could not restart the daemon - see Settings -> Status",
                Toast.LENGTH_LONG,
            ).show()
            refresh()
        }
    }

    /** Re-read everything; root is a cached shell, so this is cheap. */
    private fun refresh() {
        lifecycleScope.launch {
            val fresh = withContext(Dispatchers.IO) {
                Store.invalidate()
                val prefs = Store.load(this@MainActivity)
                val cursor = Cursor.snapshot()
                ManagerState(
                    enabled = ModuleConfig.enabled(),
                    prefs = prefs,
                    status = ModuleConfig.status(),
                    config = ModuleConfig.values(),
                    daemonRunning = ModuleConfig.daemonRunning(),
                    canDraw = HoverService.canDraw(this@MainActivity),
                    rootState = if (Root.available()) RootState.Granted else RootState.Denied,
                    serviceRunning = HoverService.isRunning,
                    cursorVariant = cursor.variant,
                    cursorInstalled = cursor.installed,
                    showTouches = cursor.showTouches,
                    penFiles = cursor.penFiles,
                    appVersion = BuildConfig.VERSION_NAME,
                    screenshotService = screenshotService(),
                    notesInstalled = OpensungNotes.isInstalled(this@MainActivity),
                    dexStatus = DeXManager.status(prefs),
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

    // --- Opensung DeX ----------------------------------------------------------

    private fun enterDeX() {
        if (dexBusy != null) return
        dexBusy = "Starting Opensung DeX…"
        lifecycleScope.launch {
            try {
                val ok = withContext(Dispatchers.IO) {
                    val prefs = Store.load(this@MainActivity).copy(dexEnabled = true)
                    DeXManager.enter(this@MainActivity, prefs)
                }
                if (!ok) {
                    toast("Could not enter Opensung DeX")
                } else {
                    DeXService.start(this@MainActivity)
                    DeXManager.openHome(this@MainActivity)
                }
                refresh()
            } finally {
                dexBusy = null
            }
        }
    }

    private fun exitDeX() {
        if (dexBusy != null) return
        dexBusy = "Exiting Opensung DeX…"
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { DeXManager.exitAndRestore(this@MainActivity) }
                refresh()
            } finally {
                dexBusy = null
            }
        }
    }

    private fun openDeX() {
        if (state.prefs.dexEnabled && DeXManager.sessionActive) {
            DeXManager.openHome(this)
            refresh()
            return
        }
        if (dexBusy != null) return
        dexBusy = "Opening Opensung DeX…"
        lifecycleScope.launch {
            try {
                val prefs = state.prefs.copy(dexEnabled = true)
                val ok = withContext(Dispatchers.IO) {
                    if (DeXManager.sessionActive) {
                        Store.save(this@MainActivity, prefs)
                        true
                    } else if (state.prefs.dexEnabled) {
                        DeXManager.applyEnvironment(this@MainActivity, prefs)
                    } else {
                        DeXManager.enter(this@MainActivity, prefs)
                    }
                }
                if (ok) {
                    DeXService.start(this@MainActivity)
                    DeXManager.openHome(this@MainActivity)
                } else {
                    toast("Could not open Opensung DeX")
                }
                refresh()
            } finally {
                dexBusy = null
            }
        }
    }

    private fun repairDeX() {
        if (dexBusy != null) return
        dexBusy = "Repairing Android taskbar…"
        lifecycleScope.launch {
            try {
                val ok = withContext(Dispatchers.IO) { DeXManager.repairSystem(this@MainActivity, markUpgrade = true) }
                toast(if (ok) "Android taskbar and launcher repaired" else "Repair finished with warnings")
                refresh()
            } finally {
                dexBusy = null
            }
        }
    }

    /** Run an Air Command tool from the Home or Features tiles. */
    private fun runAction(slot: Slot) {
        when (slot.type) {
            "select", "write", "note", "notes" -> CaptureWorkspace.launch(this, slot)
            "menu" -> HoverService.toggleMenuFrom(this)
            "dex" -> enterDeX()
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
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { Store.save(this@MainActivity, prefs) }
            HoverService.reload(this@MainActivity)
        }
    }

    private fun openPicker(index: Int) {
        screen = Screen.SlotPicker(index)
        loadApps()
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

    /** Put any action - a system one or an app - into a menu slot. */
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
