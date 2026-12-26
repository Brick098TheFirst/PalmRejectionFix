package dev.brick.opensung.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import dev.brick.opensung.R
import dev.brick.opensung.core.Gesture
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.ThemeMode

/** The four pages, in the order they appear at the bottom. */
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
 * The manager: four icon-only destinations and nothing else. Anything that needs
 * its own space (app picker, exceptions, gesture actions) opens as a full-screen
 * dialog, so no control is ever squeezed under a system bar.
 */
@Composable
fun ManagerScreen(
    state: ManagerState,
    onTogglePalmRejection: (Boolean) -> Unit,
    onToggleIcon: (Boolean) -> Unit,
    onToggleIdleHide: (Boolean) -> Unit,
    onPosition: (Float, Float) -> Unit,
    onLayout: (MenuLayout) -> Unit,
    onMenuText: (Boolean) -> Unit,
    onAnimation: (MenuAnimation) -> Unit,
    onLook: (MenuLook) -> Unit,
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

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { i, tab ->
                    NavigationBarItem(
                        selected = index == i,
                        onClick = { index = i },
                        icon = {
                            Icon(
                                painter = painterResource(tab.icon),
                                contentDescription = tab.title,
                            )
                        },
                        // a label as well as an icon: the bar stays readable even if
                        // a glyph ever fails to draw, and M3 asks for labels at four
                        // destinations
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!state.canDraw) {
                SectionCard {
                    NavRow(
                        title = "Overlay permission missing",
                        detail = "Tap to grant it",
                        onClick = onRequestOverlay,
                    )
                }
            } else if (!state.serviceRunning) {
                SectionCard {
                    NavRow(title = "Icon not running", onClick = onStartService)
                }
            }
            AnimatedContent(
                targetState = Tab.entries[index],
                modifier = Modifier.fillMaxWidth().weight(1f),
                transitionSpec = {
                    (fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 14 })
                        .togetherWith(fadeOut(tween(120)))
                },
                label = "tab",
            ) { tab ->
                when (tab) {
                    Tab.PALM -> PalmTab(
                        state = state,
                        onToggle = onTogglePalmRejection,
                        onConfig = onConfig,
                        onOpenExceptions = onOpenExceptions,
                        onReset = onReset,
                        onFixFingers = onFixFingers,
                    )

                    Tab.PEN -> PenTab(
                        prefs = state.prefs,
                        state = state,
                        onEditGesture = onEditGesture,
                        onOpenDrawTest = onOpenDrawTest,
                    )

                    Tab.MENU -> MenuTab(
                        prefs = state.prefs,
                        onSlotClick = onSlotClick,
                        onClearSlot = onClearSlot,
                        onToggleIcon = onToggleIcon,
                        onToggleIdleHide = onToggleIdleHide,
                        onPosition = onPosition,
                        onLayout = onLayout,
                        onMenuText = onMenuText,
                        onAnimation = onAnimation,
                        onLook = onLook,
                    )

                    Tab.SETTINGS -> SettingsTab(
                        state = state,
                        onTheme = onTheme,
                        onShowTouches = onShowTouches,
                        onConfig = onConfig,
                        onRefresh = onRefresh,
                    )
                }
            }
        }
    }
}
