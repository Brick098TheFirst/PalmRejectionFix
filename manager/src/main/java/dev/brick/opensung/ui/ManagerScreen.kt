package dev.brick.opensung.ui

import androidx.annotation.DrawableRes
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
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.R
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.ThemeMode

/** The four pages, in the order they appear in the navigation. */
private enum class Tab(
    val title: String,
    val label: String,
    @DrawableRes val icon: Int,
) {
    PALM("Palm rejection", "Palm", R.drawable.ic_palm),
    PEN("Pen", "Pen", R.drawable.ic_stylus),
    MENU("Menu", "Menu", R.drawable.ic_apps),
    SETTINGS("Settings", "Settings", R.drawable.ic_settings),
}

/**
 * Adaptive Material 3 shell.
 *
 * - Compact width: navigation bar at the bottom.
 * - Medium width: primary tabs under the top app bar.
 * - Large/tablet width: navigation rail, keeping the content column spacious and readable.
 *
 * All three share the same animated content and state. System warnings sit in one
 * consistent banner slot above the page, never as floating one-off cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerScreen(
    state: ManagerState,
    onTogglePalmRejection: (Boolean) -> Unit,
    onToggleIcon: (Boolean) -> Unit,
    onToggleIdleHide: (Boolean) -> Unit,
    onToggleAutoOpen: (Boolean) -> Unit,
    onToggleSnap: (Boolean) -> Unit,
    onPosition: (Float, Float) -> Unit,
    onLayout: (MenuLayout) -> Unit,
    onMenuText: (Boolean) -> Unit,
    onAnimation: (MenuAnimation) -> Unit,
    onLook: (MenuLook) -> Unit,
    onIconSize: (Float) -> Unit,
    onMenuHaptic: (Boolean) -> Unit,
    onCloseOutside: (Boolean) -> Unit,
    onQuickNoteInNotes: (Boolean) -> Unit,
    onSlotClick: (Int) -> Unit,
    onClearSlot: (Int) -> Unit,
    onRefresh: () -> Unit,
    onRequestOverlay: () -> Unit,
    onStartService: () -> Unit,
    onConfig: (String, String) -> Unit,
    onOpenExceptions: () -> Unit,
    onReset: () -> Unit,
    onEditGesture: (Gesture) -> Unit,
    onOpenDrawTest: () -> Unit,
    onFixFingers: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onShowTouches: (Boolean) -> Unit,
) {
    var index by rememberSaveable { mutableStateOf(0) }
    val selected = Tab.entries[index]

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val rail = maxWidth >= 840.dp
        val tabs = maxWidth >= 600.dp && !rail

        if (rail) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    header = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
                        ) {
                            IconBadge(
                                icon = painterResource(R.drawable.ic_pen),
                                size = 44,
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
                AppScaffold(
                    state = state,
                    index = index,
                    topBar = { AppTopBar(state, onRefresh) },
                    bottomBar = null,
                    modifier = Modifier.weight(1f),
                    onRequestOverlay = onRequestOverlay,
                    onStartService = onStartService,
                    onRefresh = onRefresh,
                ) { tab ->
                    when (tab) {
                        Tab.PALM -> PalmTab(
                            state = state,
                            onToggle = onTogglePalmRejection,
                            onConfig = onConfig,
                            onOpenExceptions = onOpenExceptions,
                            onReset = onReset,
                            onFixFingers = onFixFingers,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Tab.PEN -> PenTab(
                            prefs = state.prefs,
                            state = state,
                            onEditGesture = onEditGesture,
                            onOpenDrawTest = onOpenDrawTest,
                            onConfig = onConfig,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Tab.MENU -> MenuTab(
                            prefs = state.prefs,
                            onSlotClick = onSlotClick,
                            onClearSlot = onClearSlot,
                            onToggleIcon = onToggleIcon,
                            onToggleIdleHide = onToggleIdleHide,
                            onToggleAutoOpen = onToggleAutoOpen,
                            onToggleSnap = onToggleSnap,
                            onPosition = onPosition,
                            onLayout = onLayout,
                            onMenuText = onMenuText,
                            onAnimation = onAnimation,
                            onLook = onLook,
                            onIconSize = onIconSize,
                            onMenuHaptic = onMenuHaptic,
                            onCloseOutside = onCloseOutside,
                            modifier = Modifier.fillMaxSize(),
                        )

                        Tab.SETTINGS -> SettingsTab(
                            state = state,
                            onTheme = onTheme,
                            onShowTouches = onShowTouches,
                            onConfig = onConfig,
                            onQuickNoteInNotes = onQuickNoteInNotes,
                            onRefresh = onRefresh,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Column {
                        AppTopBar(state, onRefresh)
                        if (tabs) {
                            PrimaryTabRow(
                                selectedTabIndex = index,
                                containerColor = MaterialTheme.colorScheme.background,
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
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Tab.entries.forEachIndexed { i, tab ->
                                NavigationBarItem(
                                    selected = index == i,
                                    onClick = { index = i },
                                    icon = {
                                        Icon(painterResource(tab.icon), contentDescription = tab.title)
                                    },
                                    label = { Text(tab.label) },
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
                    WarningBanners(state, onRequestOverlay, onStartService, onRefresh)
                    PageHost(
                        tab = selected,
                        state = state,
                        onTogglePalmRejection = onTogglePalmRejection,
                        onToggleIcon = onToggleIcon,
                        onToggleIdleHide = onToggleIdleHide,
                        onToggleAutoOpen = onToggleAutoOpen,
                        onToggleSnap = onToggleSnap,
                        onPosition = onPosition,
                        onLayout = onLayout,
                        onMenuText = onMenuText,
                        onAnimation = onAnimation,
                        onLook = onLook,
                        onIconSize = onIconSize,
                        onMenuHaptic = onMenuHaptic,
                        onCloseOutside = onCloseOutside,
                        onQuickNoteInNotes = onQuickNoteInNotes,
                        onSlotClick = onSlotClick,
                        onClearSlot = onClearSlot,
                        onConfig = onConfig,
                        onOpenExceptions = onOpenExceptions,
                        onReset = onReset,
                        onEditGesture = onEditGesture,
                        onOpenDrawTest = onOpenDrawTest,
                        onFixFingers = onFixFingers,
                        onTheme = onTheme,
                        onShowTouches = onShowTouches,
                        onRefresh = onRefresh,
                    )
                }
            }
        }
    }
}

/** Shared scaffold body used inside the tablet navigation rail. */
@Composable
private fun AppScaffold(
    state: ManagerState,
    index: Int,
    topBar: @Composable () -> Unit,
    bottomBar: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    onRequestOverlay: () -> Unit,
    onStartService: () -> Unit,
    onRefresh: () -> Unit,
    content: @Composable (Tab) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = topBar,
        bottomBar = { bottomBar?.invoke() },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
        ) {
            WarningBanners(state, onRequestOverlay, onStartService, onRefresh)
            PageHost(
                tab = Tab.entries[index],
                state = state,
                content = content,
            )
        }
    }
}

/** Simple wrapper that animates page switches; the heavy content is built by the caller. */
@Composable
private fun ColumnScope.PageHost(
    tab: Tab,
    state: ManagerState,
    content: @Composable (Tab) -> Unit,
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
                fadeIn(tween(220)) +
                    slideInHorizontally(tween(260)) { it / 12 * distance }
                ).togetherWith(
                fadeOut(tween(130)) +
                    slideOutHorizontally(tween(200)) { -it / 16 * distance }
            )
        },
        label = "page",
    ) { current ->
        content(current)
    }
}

/**
 * Compact-width page host with all callbacks. Kept separate so the rail branch can pass
 * the same computed page to the shared scaffold without duplicating call sites.
 */
@Composable
private fun ColumnScope.PageHost(
    tab: Tab,
    state: ManagerState,
    onTogglePalmRejection: (Boolean) -> Unit,
    onToggleIcon: (Boolean) -> Unit,
    onToggleIdleHide: (Boolean) -> Unit,
    onToggleAutoOpen: (Boolean) -> Unit,
    onToggleSnap: (Boolean) -> Unit,
    onPosition: (Float, Float) -> Unit,
    onLayout: (MenuLayout) -> Unit,
    onMenuText: (Boolean) -> Unit,
    onAnimation: (MenuAnimation) -> Unit,
    onLook: (MenuLook) -> Unit,
    onIconSize: (Float) -> Unit,
    onMenuHaptic: (Boolean) -> Unit,
    onCloseOutside: (Boolean) -> Unit,
    onQuickNoteInNotes: (Boolean) -> Unit,
    onSlotClick: (Int) -> Unit,
    onClearSlot: (Int) -> Unit,
    onConfig: (String, String) -> Unit,
    onOpenExceptions: () -> Unit,
    onReset: () -> Unit,
    onEditGesture: (Gesture) -> Unit,
    onOpenDrawTest: () -> Unit,
    onFixFingers: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onShowTouches: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    PageHost(tab, state) { current ->
        when (current) {
            Tab.PALM -> PalmTab(
                state = state,
                onToggle = onTogglePalmRejection,
                onConfig = onConfig,
                onOpenExceptions = onOpenExceptions,
                onReset = onReset,
                onFixFingers = onFixFingers,
                modifier = Modifier.fillMaxSize(),
            )

            Tab.PEN -> PenTab(
                prefs = state.prefs,
                state = state,
                onEditGesture = onEditGesture,
                onOpenDrawTest = onOpenDrawTest,
                onConfig = onConfig,
                modifier = Modifier.fillMaxSize(),
            )

            Tab.MENU -> MenuTab(
                prefs = state.prefs,
                onSlotClick = onSlotClick,
                onClearSlot = onClearSlot,
                onToggleIcon = onToggleIcon,
                onToggleIdleHide = onToggleIdleHide,
                onToggleAutoOpen = onToggleAutoOpen,
                onToggleSnap = onToggleSnap,
                onPosition = onPosition,
                onLayout = onLayout,
                onMenuText = onMenuText,
                onAnimation = onAnimation,
                onLook = onLook,
                onIconSize = onIconSize,
                onMenuHaptic = onMenuHaptic,
                onCloseOutside = onCloseOutside,
                modifier = Modifier.fillMaxSize(),
            )

            Tab.SETTINGS -> SettingsTab(
                state = state,
                onTheme = onTheme,
                onShowTouches = onShowTouches,
                onConfig = onConfig,
                onQuickNoteInNotes = onQuickNoteInNotes,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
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
                    size = 34,
                    container = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Opensung",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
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
    onRequestOverlay: () -> Unit,
    onStartService: () -> Unit,
    onRefresh: () -> Unit,
) {
    when {
        !state.canDraw -> StatusBanner(
            title = "Overlay permission missing",
            detail = "Tap to grant it, then the pen icon and menu can appear",
            icon = painterResource(R.drawable.ic_pen),
            onClick = onRequestOverlay,
        )

        state.rootState == RootState.Denied -> StatusBanner(
            title = "Root access needed",
            detail = "Tap to ask the superuser manager once, then retry",
            icon = painterResource(R.drawable.ic_settings),
            onClick = onRefresh,
        )

        !state.serviceRunning -> StatusBanner(
            title = "Pen menu service is not running",
            detail = "Tap to start it; palm rejection still works without the icon",
            icon = painterResource(R.drawable.ic_stylus),
            accent = MaterialTheme.colorScheme.tertiaryContainer,
            onAccent = MaterialTheme.colorScheme.onTertiaryContainer,
            onClick = onStartService,
        )
    }
}
