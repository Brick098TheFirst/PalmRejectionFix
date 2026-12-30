package dev.brick.opensung.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brick.opensung.R
import dev.brick.opensung.core.ButtonTheme
import dev.brick.opensung.core.EdgeShape
import dev.brick.opensung.core.EdgeTheme
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.Slot
import dev.brick.opensung.core.ThemeMode

/** Every callback the manager pages can raise, gathered so pages stay easy to wire. */
data class ManagerActions(
    val onTogglePalmRejection: (Boolean) -> Unit,
    val onToggleIcon: (Boolean) -> Unit,
    val onToggleIdleHide: (Boolean) -> Unit,
    val onToggleAutoOpen: (Boolean) -> Unit,
    val onToggleSnap: (Boolean) -> Unit,
    val onPosition: (Float, Float) -> Unit,
    val onLayout: (MenuLayout) -> Unit,
    val onMenuText: (Boolean) -> Unit,
    val onAnimation: (MenuAnimation) -> Unit,
    val onLook: (MenuLook) -> Unit,
    val onButtonTheme: (ButtonTheme) -> Unit,
    val onIconGlow: (Boolean) -> Unit,
    val onIconSize: (Float) -> Unit,
    val onMenuHaptic: (Boolean) -> Unit,
    val onCloseOutside: (Boolean) -> Unit,
    val onQuickNoteInNotes: (Boolean) -> Unit,
    val onAppColorTheme: (Boolean) -> Unit,
    val onSlotClick: (Int) -> Unit,
    val onClearSlot: (Int) -> Unit,
    val onRefresh: () -> Unit,
    val onRequestOverlay: () -> Unit,
    val onStartService: () -> Unit,
    val onConfig: (String, String) -> Unit,
    val onApplyConfig: (Map<String, String>) -> Unit,
    val onOpenExceptions: () -> Unit,
    val onReset: () -> Unit,
    val onEditGesture: (Gesture) -> Unit,
    val onOpenDrawTest: () -> Unit,
    val onFixFingers: () -> Unit,
    val onTheme: (ThemeMode) -> Unit,
    val onShowTouches: (Boolean) -> Unit,
    val onRunAction: (Slot) -> Unit,
    val onEdgeEnabled: (Boolean) -> Unit,
    val onEdgeSide: (String) -> Unit,
    val onEdgeY: (Float) -> Unit,
    val onEdgeHandleSize: (Float) -> Unit,
    val onEdgeHaptic: (Boolean) -> Unit,
    val onEdgeShape: (EdgeShape) -> Unit,
    val onEdgeTheme: (EdgeTheme) -> Unit,
    val onEdgeSlotClick: (Int) -> Unit,
    val onEdgeClear: (Int) -> Unit,
    val onEdgeReset: () -> Unit,
    val onOpenEdgePanel: () -> Unit,
    val onOpenNotes: () -> Unit,
    val onReplaySetup: () -> Unit,
)

/** The seven pages, in the order they appear in the navigation. */
private enum class Tab(
    val title: String,
    val label: String,
    @DrawableRes val icon: Int,
) {
    HOME("Dashboard", "Home", R.drawable.ic_pen),
    EDGE("Opensung Edge", "Edge", R.drawable.ic_apps),
    PALM("Palm rejection", "Palm", R.drawable.ic_palm),
    PEN("Pen button", "Pen", R.drawable.ic_stylus),
    FEATURES("S Pen features", "Tools", R.drawable.ic_aircommand),
    MENU("Pen menu", "Menu", R.drawable.ic_apps),
    ADVANCED("Advanced", "Advanced", R.drawable.ic_settings),
}

/**
 * Adaptive Material 3 Expressive shell.
 *
 * - Compact width: navigation bar at the bottom.
 * - Medium width: scrollable primary tabs under the top app bar.
 * - Large/tablet width: navigation rail, keeping the content column spacious and readable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerScreen(
    state: ManagerState,
    actions: ManagerActions,
    initialTab: String? = null,
    onTabConsumed: (() -> Unit)? = null,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(initialTab) {
        when (initialTab) {
            "edge" -> index = Tab.EDGE.ordinal
            "advanced" -> index = Tab.ADVANCED.ordinal
            "menu" -> index = Tab.MENU.ordinal
        }
        if (initialTab != null) onTabConsumed?.invoke()
    }
    val selected = Tab.entries[index.coerceIn(0, Tab.entries.lastIndex)]

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rail = maxWidth >= 1000.dp
        val tabs = maxWidth >= 520.dp && !rail

        if (rail) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    header = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(top = 10.dp, bottom = 12.dp),
                        ) {
                            IconBadge(
                                icon = painterResource(R.drawable.ic_pen),
                                size = 48,
                                container = MaterialTheme.colorScheme.primaryContainer,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Opensung",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    },
                ) {
                    Tab.entries.forEachIndexed { i, tab ->
                        NavigationRailItem(
                            selected = index == i,
                            onClick = { index = i },
                            icon = {
                                Icon(painterResource(tab.icon), contentDescription = tab.title)
                            },
                            label = { Text(tab.label) },
                            alwaysShowLabel = true,
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        )
                    }
                }
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = { AppTopBar(state, actions.onRefresh) },
                ) { padding ->
                    Column(
                        Modifier
                            .padding(padding)
                            .consumeWindowInsets(padding)
                            .fillMaxSize()
                    ) {
                        WarningBanners(state, actions)
                        PageHost(tab = selected, state = state, actions = actions)
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column {
                        AppTopBar(state, actions.onRefresh)
                        if (tabs) {
                            ScrollableTabRow(
                                selectedTabIndex = index.coerceIn(0, Tab.entries.lastIndex),
                                containerColor = MaterialTheme.colorScheme.background,
                                edgePadding = 8.dp,
                            ) {
                                Tab.entries.forEachIndexed { i, tab ->
                                    Tab(
                                        selected = index == i,
                                        onClick = { index = i },
                                        icon = {
                                            Icon(painterResource(tab.icon), contentDescription = tab.title)
                                        },
                                        text = { Text(tab.label) },
                                    )
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    if (!tabs) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp,
                        ) {
                            Tab.entries.forEachIndexed { i, tab ->
                                NavigationBarItem(
                                    selected = index == i,
                                    onClick = { index = i },
                                    icon = {
                                        Icon(painterResource(tab.icon), contentDescription = tab.title)
                                    },
                                    label = {
                                        Text(tab.label, fontSize = 10.sp, maxLines = 1)
                                    },
                                    alwaysShowLabel = index == i,
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Column(
                    Modifier
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .fillMaxSize()
                ) {
                    WarningBanners(state, actions)
                    PageHost(tab = selected, state = state, actions = actions)
                }
            }
        }
    }
}

/** Simple wrapper that animates page switches; the heavy content is built by the caller. */
@Composable
private fun ColumnScope.PageHost(
    tab: Tab,
    state: ManagerState,
    actions: ManagerActions,
) {
    AnimatedContent(
        targetState = tab,
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            val distance = if (forward) 1 else -1
            (
                fadeIn(tween(240)) +
                    slideInHorizontally(tween(300)) { it / 10 * distance }
                ).togetherWith(
                fadeOut(tween(140)) +
                    slideOutHorizontally(tween(220)) { -it / 14 * distance }
            )
        },
        label = "page",
    ) { current ->
        TabPage(current, state, actions)
    }
}

@Composable
private fun TabPage(tab: Tab, state: ManagerState, actions: ManagerActions) {
    when (tab) {
        Tab.HOME -> HomeTab(
            state = state,
            onTogglePalm = actions.onTogglePalmRejection,
            onToggleIcon = actions.onToggleIcon,
            onToggleAutoOpen = actions.onToggleAutoOpen,
            onRunAction = actions.onRunAction,
            onOpenDrawTest = actions.onOpenDrawTest,
            modifier = Modifier.fillMaxSize(),
        )

        Tab.EDGE -> EdgeTab(
            state = state,
            onToggleEnabled = actions.onEdgeEnabled,
            onSide = actions.onEdgeSide,
            onY = actions.onEdgeY,
            onHandleSize = actions.onEdgeHandleSize,
            onHaptic = actions.onEdgeHaptic,
            onShape = actions.onEdgeShape,
            onEdgeTheme = actions.onEdgeTheme,
            onOpenPanel = actions.onOpenEdgePanel,
            onEdgeSlotClick = actions.onEdgeSlotClick,
            onClearEdgeSlot = actions.onEdgeClear,
            onResetSlots = actions.onEdgeReset,
            modifier = Modifier.fillMaxSize(),
        )

        Tab.PALM -> PalmTab(
            state = state,
            onToggle = actions.onTogglePalmRejection,
            onConfig = actions.onConfig,
            onOpenExceptions = actions.onOpenExceptions,
            onReset = actions.onReset,
            onFixFingers = actions.onFixFingers,
            modifier = Modifier.fillMaxSize(),
        )

        Tab.PEN -> PenTab(
            prefs = state.prefs,
            state = state,
            onEditGesture = actions.onEditGesture,
            onOpenDrawTest = actions.onOpenDrawTest,
            onConfig = actions.onConfig,
            modifier = Modifier.fillMaxSize(),
        )

        Tab.FEATURES -> FeaturesTab(
            state = state,
            onRunAction = actions.onRunAction,
            onOpenDrawTest = actions.onOpenDrawTest,
            onEditGesture = actions.onEditGesture,
            onQuickNoteInNotes = actions.onQuickNoteInNotes,
            onToggleAutoOpen = actions.onToggleAutoOpen,
            modifier = Modifier.fillMaxSize(),
        )

        Tab.MENU -> MenuTab(
            prefs = state.prefs,
            onSlotClick = actions.onSlotClick,
            onClearSlot = actions.onClearSlot,
            onToggleIcon = actions.onToggleIcon,
            onToggleIdleHide = actions.onToggleIdleHide,
            onToggleAutoOpen = actions.onToggleAutoOpen,
            onToggleSnap = actions.onToggleSnap,
            onPosition = actions.onPosition,
            onLayout = actions.onLayout,
            onMenuText = actions.onMenuText,
            onAnimation = actions.onAnimation,
            onLook = actions.onLook,
            onButtonTheme = actions.onButtonTheme,
            onIconGlow = actions.onIconGlow,
            onIconSize = actions.onIconSize,
            onMenuHaptic = actions.onMenuHaptic,
            onCloseOutside = actions.onCloseOutside,
            modifier = Modifier.fillMaxSize(),
        )

        Tab.ADVANCED -> AdvancedTab(
            state = state,
            onConfig = actions.onConfig,
            onApplyConfig = actions.onApplyConfig,
            onReset = actions.onReset,
            onFixFingers = actions.onFixFingers,
            onRefresh = actions.onRefresh,
            onTheme = actions.onTheme,
            onShowTouches = actions.onShowTouches,
            onQuickNoteInNotes = actions.onQuickNoteInNotes,
            onAppColorTheme = actions.onAppColorTheme,
            onOpenNotes = actions.onOpenNotes,
            onReplaySetup = actions.onReplaySetup,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppTopBar(state: ManagerState, onRefresh: () -> Unit) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(
                    icon = painterResource(R.drawable.ic_pen),
                    size = 36,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Opensung",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = state.palmSummary(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        },
        actions = {
            StatusBadge(
                text = when {
                    !state.serviceRunning -> "Icon off"
                    !state.enabled -> "Paused"
                    state.daemonRunning -> "Active"
                    else -> "Daemon off"
                },
                container = when {
                    !state.enabled -> MaterialTheme.colorScheme.surfaceContainerHighest
                    state.daemonRunning && state.serviceRunning -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.errorContainer
                },
                content = when {
                    !state.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    state.daemonRunning && state.serviceRunning -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onErrorContainer
                },
                modifier = Modifier.padding(end = 4.dp),
            )
            IconButton(onClick = onRefresh) {
                Icon(
                    painter = painterResource(R.drawable.ic_restart),
                    contentDescription = "Refresh status",
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    )
}

@Composable
private fun WarningBanners(
    state: ManagerState,
    actions: ManagerActions,
) {
    when {
        !state.canDraw -> StatusBanner(
            title = "Overlay permission missing",
            detail = "Tap to grant it, then the pen button and menu can appear",
            icon = painterResource(R.drawable.ic_pen),
            onClick = actions.onRequestOverlay,
        )

        state.rootState == RootState.Denied -> StatusBanner(
            title = "Root access needed",
            detail = "Tap to ask the superuser manager once, then retry",
            icon = painterResource(R.drawable.ic_settings),
            onClick = actions.onRefresh,
        )

        !state.serviceRunning -> StatusBanner(
            title = "Pen menu service is not running",
            detail = "Tap to start it; palm rejection still works without the button",
            icon = painterResource(R.drawable.ic_stylus),
            accent = MaterialTheme.colorScheme.tertiaryContainer,
            onAccent = MaterialTheme.colorScheme.onTertiaryContainer,
            onClick = actions.onStartService,
        )
    }
}
