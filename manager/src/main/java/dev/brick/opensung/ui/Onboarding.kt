package dev.brick.opensung.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brick.opensung.R
import dev.brick.opensung.core.ButtonTheme
import dev.brick.opensung.core.MenuAnimation
import dev.brick.opensung.core.MenuLayout
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.Prefs
import dev.brick.opensung.core.ThemeMode
import kotlin.math.roundToInt

private const val STEP_COUNT = 6

/**
 * First-run guided setup wizard. Every page has a live preview and all choices write
 * straight into the app-private preferences, so by the time the user finishes, palm
 * rejection, the pen menu, Edge panel, colours, animations and theme are exactly how
 * they want them.
 */
@Composable
fun OnboardingScreen(
    prefs: Prefs,
    palmEnabled: Boolean,
    config: Map<String, String>,
    notesInstalled: Boolean,
    goodLockInstalled: Boolean,
    onPalmToggle: (Boolean) -> Unit,
    onUpdate: (Prefs) -> Unit,
    onConfig: (String, String) -> Unit,
    onDone: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var direction by rememberSaveable { mutableIntStateOf(1) }

    fun go(next: Int) {
        direction = if (next >= step) 1 else -1
        step = next.coerceIn(0, STEP_COUNT - 1)
    }

    BackHandler(enabled = step > 0) { go(step - 1) }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // --- top bar: progress + skip ------------------------------------
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Setup ${step + 1} of $STEP_COUNT",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDone) { Text("Skip") }
                }
                LinearProgressIndicator(
                    progress = { (step + 1f) / STEP_COUNT },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                )
            }

            // --- pages --------------------------------------------------------
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val dir = if (targetState >= initialState) direction else -direction
                    (slideInHorizontally(tween(320)) { it / 5 * dir } + fadeIn(tween(240))).togetherWith(
                        slideOutHorizontally(tween(220)) { -it / 6 * dir } + fadeOut(tween(150))
                    )
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "onboarding-page",
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (page) {
                        0 -> WelcomePage()
                        1 -> PalmPage(palmEnabled, config, onPalmToggle, onConfig)
                        2 -> PenMenuPage(prefs, onUpdate)
                        3 -> EdgePage(prefs, onUpdate)
                        4 -> AppearancePage(prefs, notesInstalled, goodLockInstalled, onUpdate)
                        else -> DonePage(prefs, goodLockInstalled)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }

            // --- bottom navigation --------------------------------------------
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 14.dp),
            ) {
                if (step > 0) {
                    TextButton(onClick = { go(step - 1) }) { Text("Back") }
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = {
                    if (step >= STEP_COUNT - 1) onDone() else go(step + 1)
                }) {
                    Text(if (step >= STEP_COUNT - 1) "Open Opensung Manager" else "Next")
                }
            }
        }
    }
}

// --- page 0: welcome -------------------------------------------------------------

@Composable
private fun WelcomePage() {
    val transition = rememberInfiniteTransition(label = "welcome")
    val pulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(top = 18.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(168.dp)
                .graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                }
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.tertiaryContainer,
                        )
                    )
                ),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_pen),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(78.dp),
            )
        }
        Spacer(Modifier.height(26.dp))
        Text(
            "Welcome to Opensung",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Let’s set up palm rejection, your floating pen menu and the Edge panel exactly how you want them.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WelcomeChip(R.drawable.ic_palm, "Palm rejection")
            WelcomeChip(R.drawable.ic_apps, "Edge panel")
            WelcomeChip(R.drawable.ic_goodlock, "Good Lock")
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Every choice can be changed later in Opensung Manager.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WelcomeChip(icon: Int, label: String) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            IconBadge(
                icon = painterResource(icon),
                size = 40,
                container = MaterialTheme.colorScheme.primaryContainer,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

// --- page 1: palm rejection --------------------------------------------------------

@Composable
private fun PalmPage(
    palmEnabled: Boolean,
    config: Map<String, String>,
    onPalmToggle: (Boolean) -> Unit,
    onConfig: (String, String) -> Unit,
) {
    PageHeading(
        "Palm rejection",
        "Resting hands are ignored the moment the S Pen hovers — write comfortably.",
    )
    PalmPreview()
    Spacer(Modifier.height(14.dp))
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            ToggleRow(
                title = "Enable palm rejection",
                checked = palmEnabled,
                onChange = onPalmToggle,
                icon = painterResource(R.drawable.ic_palm),
                detail = "Blocks finger and palm touches while the S Pen hovers.",
            )
            Note("You can pause it any time in the Palm tab or from the Quick Settings tile.")
        }
    }
    Spacer(Modifier.height(14.dp))
    SectionTitle("Which S Pen do you use?")
    val penType = config["pen_type"] ?: "auto"
    val penIndex = PEN_TYPES.indexOfFirst { it.value == penType }.coerceAtLeast(0)
    SegmentedOptions(
        options = PEN_TYPES.map { it.title },
        selectedIndex = penIndex,
        onSelect = { onConfig("pen_type", PEN_TYPES[it].value) },
    )
    Spacer(Modifier.height(8.dp))
    Note(PEN_TYPES[penIndex].detail)
    Spacer(Modifier.height(10.dp))
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            IconBadge(icon = painterResource(R.drawable.ic_touch), size = 40)
            Spacer(Modifier.width(12.dp))
            Text(
                "Tip: the pen button can open the menu, take notes, go back and more — set that up on the next pages.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

@Composable
private fun PalmPreview() {
    val transition = rememberInfiniteTransition(label = "palm")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "pen-moving",
    )
    val blockedPulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "blocked",
    )
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().height(190.dp).padding(top = 4.dp),
    ) {
        Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.extraLarge)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Paper background.
                drawRect(Color(0xFFFAF8F2))
                // Ruled lines.
                var y = h * 0.28f
                while (y < h) {
                    drawLine(Color(0xFFE2E0D8), Offset(0f, y), Offset(w, y), 1.2f)
                    y += h * 0.17f
                }
                // Drawn ink stroke following the pen.
                val pathPoints = 24
                var prev = Offset(w * 0.12f, h * 0.62f)
                for (i in 1..pathPoints) {
                    val frac = i / pathPoints.toFloat()
                    if (frac > t) break
                    val x = w * (0.12f + 0.56f * frac)
                    val yy = h * (0.62f + 0.16f * kotlin.math.sin(frac * 5.2f))
                    drawLine(
                        Color(0xFF1E3A8A),
                        prev,
                        Offset(x, yy),
                        strokeWidth = 5f,
                        cap = StrokeCap.Round,
                    )
                    prev = Offset(x, yy)
                }
                // Blocked finger dots pulsing softly.
                val fx = w * 0.76f
                val fy = h * 0.54f
                drawCircle(Color(0xFFFFB4AB).copy(alpha = 0.28f + 0.28f * blockedPulse), 30.dp.toPx(), Offset(fx, fy))
                drawCircle(Color(0xFFD93025).copy(alpha = 0.9f), 13.dp.toPx(), Offset(fx, fy))
                drawLine(
                    Color(0xFFD93025),
                    Offset(fx - 17.dp.toPx(), fy - 17.dp.toPx()),
                    Offset(fx + 17.dp.toPx(), fy + 17.dp.toPx()),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    Color(0xFFD93025),
                    Offset(fx - 17.dp.toPx(), fy + 17.dp.toPx()),
                    Offset(fx + 17.dp.toPx(), fy - 17.dp.toPx()),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                // Moving pen nib.
                val px = w * (0.12f + 0.56f * t)
                val py = h * (0.62f + 0.16f * kotlin.math.sin(t * 5.2f))
                drawCircle(Color(0xFF283593).copy(alpha = 0.22f), 13.dp.toPx(), Offset(px, py))
                drawCircle(Color(0xFF1E3A8A), 5.dp.toPx(), Offset(px, py))
                // Labels.
                drawContext.canvas.nativeCanvas.apply {
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.rgb(46, 58, 86)
                        textSize = 12.sp.toPx()
                    }
                    drawText("S Pen draws", w * 0.06f, h * 0.16f, paint)
                    drawText("Fingers ignored", w * 0.62f, h * 0.16f, paint)
                }
            }
        }
    }
}

// --- page 2: pen menu ---------------------------------------------------------------

@Composable
private fun PenMenuPage(prefs: Prefs, onUpdate: (Prefs) -> Unit) {
    val prefsState = prefs
    PageHeading(
        "Floating pen button & menu",
        "Choose the button finish, menu colours, shape and entrance animation. Tap any option to replay the preview.",
    )
    PenMenuPreview(prefsState)
    Spacer(Modifier.height(12.dp))
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            ToggleRow(
                title = "Show floating pen button",
                checked = prefs.iconEnabled,
                onChange = { onUpdate(prefs.copy(iconEnabled = it)) },
                icon = painterResource(R.drawable.ic_pen),
                detail = "A draggable pen disc; tap it with the S Pen to open the menu.",
            )
            ToggleRow(
                title = "Air-command style",
                checked = prefs.autoOpenMenu,
                onChange = { onUpdate(prefs.copy(autoOpenMenu = it)) },
                icon = painterResource(R.drawable.ic_aircommand),
                detail = "Open the menu automatically when the S Pen enters hover range.",
            )
        }
    }
    Spacer(Modifier.height(8.dp))

    SectionTitle("Button theme • ${prefs.buttonTheme.title}")
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
    ) {
        ButtonTheme.entries.forEach { theme ->
            val selected = theme == prefs.buttonTheme
            Surface(
                onClick = { onUpdate(prefs.copy(buttonTheme = theme)) },
                shape = MaterialTheme.shapes.large,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    ButtonThemeSwatch(theme = theme, size = 44, halo = prefs.iconGlow)
                    Spacer(Modifier.height(4.dp))
                    Text(theme.title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))

    SectionTitle("Colour theme • ${prefs.menuLook.title}")
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
    ) {
        MenuLook.entries.forEach { look ->
            val selected = look == prefs.menuLook
            Surface(
                onClick = { onUpdate(prefs.copy(menuLook = look)) },
                shape = MaterialTheme.shapes.large,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    ColorThemeSwatch(look, size = 40)
                    Spacer(Modifier.height(4.dp))
                    Text(look.title, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))

    SectionTitle("Menu shape • ${prefs.menuLayout.title}")
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
    ) {
        MenuLayout.entries.forEach { layout ->
            ChoiceChip(
                text = layout.title,
                selected = layout == prefs.menuLayout,
                onClick = { onUpdate(prefs.copy(menuLayout = layout)) },
            )
        }
    }
    Spacer(Modifier.height(8.dp))

    SectionTitle("Entrance animation • ${prefs.menuAnimation.title}")
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
    ) {
        MenuAnimation.entries.forEach { animation ->
            ChoiceChip(
                text = animation.title,
                selected = animation == prefs.menuAnimation,
                onClick = { onUpdate(prefs.copy(menuAnimation = animation)) },
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Note(prefs.menuAnimation.detail)

    Spacer(Modifier.height(8.dp))
    SectionTitle("Button size • ${prefs.iconSizeDp.roundToInt()} dp")
    Slider(
        value = prefs.iconSizeDp,
        onValueChange = { onUpdate(prefs.copy(iconSizeDp = it)) },
        valueRange = 40f..64f,
        modifier = Modifier.padding(horizontal = 18.dp),
    )
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            ToggleRow(
                title = "Pen haptics",
                checked = prefs.menuHaptic,
                onChange = { onUpdate(prefs.copy(menuHaptic = it)) },
                icon = painterResource(R.drawable.ic_touch),
                detail = "A light tick when the pen grabs the button or picks an entry.",
            )
        }
    }
}

@Composable
private fun PenMenuPreview(prefs: Prefs) {
    val look = prefs.menuLook
    val plate = Color(look.plate.toInt())
    val glyph = Color(look.glyph.toInt())
    val accent = Color(look.accent.toInt())
    val progress = remember { Animatable(1f) }
    val replayKey = listOf(prefs.menuAnimation, prefs.menuLayout, prefs.menuLook, prefs.buttonTheme)
    LaunchedEffect(replayKey) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = when (prefs.menuAnimation) {
                MenuAnimation.POP, MenuAnimation.ELASTIC, MenuAnimation.BOUNCE, MenuAnimation.JELLY,
                MenuAnimation.SCALE, MenuAnimation.DROP -> spring(dampingRatio = 0.46f, stiffness = 320f)
                else -> tween(
                    durationMillis = when (prefs.menuAnimation) {
                        MenuAnimation.FADE, MenuAnimation.MIST -> 260
                        MenuAnimation.RIPPLE -> 720
                        MenuAnimation.CASCADE, MenuAnimation.TYPEWRITER -> 620
                        else -> 430
                    },
                    easing = FastOutSlowInEasing,
                )
            },
        )
    }
    val p = progress.value

    // Start transforms by animation family.
    val anim = prefs.menuAnimation
    val startScale = when (anim) {
        MenuAnimation.POP, MenuAnimation.ELASTIC -> 0.25f
        MenuAnimation.SCALE, MenuAnimation.SPIN, MenuAnimation.SPIRAL, MenuAnimation.ORBIT,
        MenuAnimation.SHATTER, MenuAnimation.ZOOM, MenuAnimation.FLY, MenuAnimation.FOLD,
        MenuAnimation.UNFOLD, MenuAnimation.JELLY -> 0.55f
        MenuAnimation.SLIDE, MenuAnimation.BOUNCE -> 0.86f
        else -> 0.9f
    }
    val startAlpha = if (anim in setOf(MenuAnimation.FADE, MenuAnimation.MIST, MenuAnimation.TYPEWRITER)) 0f else 0.35f
    val startRot = when (anim) {
        MenuAnimation.SPIN, MenuAnimation.SPIRAL, MenuAnimation.ORBIT -> -95f
        MenuAnimation.SWING -> -18f
        MenuAnimation.SHATTER, MenuAnimation.JELLY -> 14f
        else -> 0f
    }
    val startRotY = if (anim == MenuAnimation.FLIP || anim == MenuAnimation.FOLD) 78f else 0f
    val startTransX = when (anim) {
        MenuAnimation.SLIDE, MenuAnimation.SWING, MenuAnimation.FLY -> -36f
        else -> 0f
    }
    val startTransY = when (anim) {
        MenuAnimation.DROP, MenuAnimation.BOUNCE, MenuAnimation.CASCADE -> -28f
        else -> 0f
    }

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().height(190.dp).padding(top = 4.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1F2954), Color(0xFF4B3A8C), Color(0xFF8A4C86))
                    )
                )
        ) {
            // Sample pen button.
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
                    .size(64.dp),
            ) {
                ButtonThemeSwatch(theme = prefs.buttonTheme, size = 64, halo = prefs.iconGlow)
            }

            // Sample menu in the chosen shape, animated with the chosen entrance.
            val modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 18.dp)
                .graphicsLayer {
                    alpha = startAlpha + (1f - startAlpha) * p
                    scaleX = startScale + (1f - startScale) * p
                    scaleY = startScale + (1f - startScale) * p
                    rotationZ = startRot * (1f - p)
                    rotationY = startRotY * (1f - p)
                    translationX = startTransX * (1f - p)
                    translationY = startTransY * (1f - p)
                }
            SampleMenu(prefs.menuLayout, plate, glyph, accent, modifier)
        }
    }
}

@Composable
private fun SampleMenu(layout: MenuLayout, plate: Color, glyph: Color, accent: Color, modifier: Modifier = Modifier) {
    when (layout) {
        MenuLayout.RADIAL, MenuLayout.FAN -> {
            Box(modifier.size(126.dp), contentAlignment = Alignment.Center) {
                val radius = 44.dp
                val count = if (layout == MenuLayout.RADIAL) 6 else 5
                for (i in 0 until count) {
                    val angle = if (layout == MenuLayout.RADIAL) {
                        Math.toRadians((-90 + i * 360.0 / count))
                    } else {
                        Math.toRadians((-90 + 180.0 * i / (count - 1)))
                    }
                    val dx = (radius * kotlin.math.cos(angle).toFloat())
                    val dy = (radius * kotlin.math.sin(angle).toFloat())
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .graphicsLayer {
                                translationX = dx.toPx()
                                translationY = dy.toPx()
                            }
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(plate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(if (i == 0) accent else glyph))
                    }
                }
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(accent.copy(alpha = 0.32f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(glyph))
                }
            }
        }

        MenuLayout.GRID -> {
            Surface(shape = RoundedCornerShape(20.dp), color = plate, modifier = modifier) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(2) { i ->
                                Box(
                                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(glyph.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.size(14.dp).clip(CircleShape).background(if (i == 0) accent else glyph))
                                }
                            }
                        }
                    }
                }
            }
        }

        MenuLayout.STRIP -> {
            Surface(shape = RoundedCornerShape(22.dp), color = plate, modifier = modifier) {
                Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) { i ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(glyph.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(if (i == 0) accent else glyph))
                        }
                    }
                }
            }
        }

        else -> {
            Surface(shape = RoundedCornerShape(22.dp), color = plate, modifier = modifier) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) { i ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(26.dp).clip(CircleShape).background(glyph.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(if (i == 0) accent else glyph))
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                Modifier
                                    .width(if (i == 1) 62.dp else 80.dp)
                                    .height(9.dp)
                                    .clip(CircleShape)
                                    .background(glyph.copy(alpha = 0.72f))
                            )
                        }
                    }
                }
            }
        }
    }
}

// --- page 3: Edge panel -------------------------------------------------------------

@Composable
private fun EdgePage(prefs: Prefs, onUpdate: (Prefs) -> Unit) {
    PageHeading(
        "Edge panel",
        "An optional Samsung-style handle at the side of the screen. Tap to slide out your shortcuts and all apps.",
    )
    EdgePreview(
        prefs = prefs,
        modifier = Modifier.fillMaxWidth().height(200.dp).padding(top = 4.dp),
    )
    Spacer(Modifier.height(12.dp))
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            ToggleRow(
                title = "Enable Edge panel",
                checked = prefs.edgeEnabled,
                onChange = { onUpdate(prefs.copy(edgeEnabled = it)) },
                icon = painterResource(R.drawable.ic_apps),
                detail = "Optional: turn it off any time in the Edge tab.",
            )
            if (prefs.edgeEnabled) {
                Spacer(Modifier.height(4.dp))
                SectionTitle("Side")
                SegmentedOptions(
                    options = listOf("Right", "Left"),
                    selectedIndex = if (prefs.edgeSide == "left") 1 else 0,
                    onSelect = { onUpdate(prefs.copy(edgeSide = if (it == 1) "left" else "right")) },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Vertical position • ${(prefs.edgeYFraction * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                Slider(
                    value = prefs.edgeYFraction,
                    onValueChange = { onUpdate(prefs.copy(edgeYFraction = it)) },
                    valueRange = 0.05f..0.95f,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                Text(
                    "Handle height • ${prefs.edgeHandleDp.roundToInt()} dp",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                Slider(
                    value = prefs.edgeHandleDp,
                    onValueChange = { onUpdate(prefs.copy(edgeHandleDp = it)) },
                    valueRange = 44f..84f,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                ToggleRow(
                    title = "Haptic tick",
                    checked = prefs.edgeHaptic,
                    onChange = { onUpdate(prefs.copy(edgeHaptic = it)) },
                    icon = painterResource(R.drawable.ic_touch),
                    detail = "A light vibration when grabbing the handle or opening the panel.",
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Note("The Edge panel shortcuts (default: Quick note, Smart select, Screen write, Screenshot, Opensung note, Air Command, Magnifier) can be edited in the Edge tab after setup.")
}

// --- page 4: appearance & integrations ---------------------------------------------

@Composable
private fun AppearancePage(
    prefs: Prefs,
    notesInstalled: Boolean,
    goodLockInstalled: Boolean,
    onUpdate: (Prefs) -> Unit,
) {
    PageHeading(
        "Appearance & companions",
        "Pick how Opensung Manager looks and which companion apps it works with.",
    )
    ThemePreviewCard(prefs)
    Spacer(Modifier.height(12.dp))
    SectionTitle("Theme mode")
    val modes = ThemeMode.entries
    SegmentedOptions(
        options = modes.map { it.title },
        selectedIndex = modes.indexOf(prefs.themeMode).coerceAtLeast(0),
        onSelect = { onUpdate(prefs.copy(themeMode = modes[it])) },
    )
    Spacer(Modifier.height(6.dp))
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            ToggleRow(
                title = "Use colour theme in app",
                checked = prefs.appColorTheme,
                onChange = { onUpdate(prefs.copy(appColorTheme = it)) },
                icon = painterResource(R.drawable.ic_brush),
                detail = "Tints the whole manager from ${prefs.menuLook.title}. Off uses your wallpaper colours.",
            )
            ToggleRow(
                title = "Quick Note opens Opensung Notes",
                checked = prefs.quickNoteInNotes && notesInstalled,
                onChange = { onUpdate(prefs.copy(quickNoteInNotes = it)) },
                icon = painterResource(R.drawable.ic_pen),
                detail = if (notesInstalled) "Opensung Notes is installed — hand off new notes straight to it."
                else "Opensung Notes is not installed; the built-in pen page is used.",
                enabled = notesInstalled,
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            IconBadge(
                icon = painterResource(R.drawable.ic_goodlock),
                size = 42,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Opensung Good Lock", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    if (goodLockInstalled) "Installed — QuickStar, NavStar, MultiStar and Sound Assistant are ready in their own app."
                    else "Optional companion app — install Opensung Good Lock from GitHub for Samsung-style root tweaks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(prefs: Prefs) {
    val look = prefs.menuLook
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().height(150.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(18.dp),
        ) {
            ButtonThemeSwatch(theme = prefs.buttonTheme, size = 58, halo = prefs.iconGlow)
            Column(Modifier.weight(1f)) {
                Surface(shape = MaterialTheme.shapes.large, color = Color(look.plate)) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text("Preview", color = Color(look.glyph), style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            repeat(4) { i ->
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (i == 0) Color(look.accent) else Color(look.glyph).copy(alpha = 0.4f))
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "${prefs.menuLook.title} • ${prefs.buttonTheme.title}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// --- page 5: done --------------------------------------------------------------------

@Composable
private fun DonePage(prefs: Prefs, goodLockInstalled: Boolean) {
    val scale = remember { Animatable(0.6f) }
    LaunchedEffect(Unit) {
        scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 260f))
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(top = 22.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(112.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
        ) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(56.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text("You’re all set", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Opensung is configured exactly how you chose. You can replay this setup any time from Settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(20.dp))
        SummaryRow("Floating button", if (prefs.iconEnabled) prefs.buttonTheme.title else "Off")
        SummaryRow("Menu", "${prefs.menuLook.title} • ${prefs.menuLayout.title} • ${prefs.menuAnimation.title}")
        SummaryRow("Edge panel", if (prefs.edgeEnabled) "On • ${prefs.edgeSide} edge" else "Off")
        SummaryRow("App theme", "${prefs.themeMode.title}${if (prefs.appColorTheme) " • colour theme" else ""}")
        SummaryRow("Good Lock", if (goodLockInstalled) "Installed" else "Not installed (optional)")
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PageHeading(title: String, subtitle: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 6.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(10.dp))
    }
}
