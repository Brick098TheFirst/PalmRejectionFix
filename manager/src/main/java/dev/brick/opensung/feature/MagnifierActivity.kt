package dev.brick.opensung.feature

import android.graphics.Bitmap
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.brick.opensung.core.Screenshot
import dev.brick.opensung.core.Store
import dev.brick.opensung.ui.OpensungTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * S Pen magnifier: captures the current screen once and lets the pen pan, pinch and
 * zoom into it (1x to 6x). The activity window is translucent while the frame is being
 * taken, so the capture really is the screen behind it rather than this page.
 */
class MagnifierActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val prefs = remember { Store.load(this) }
            OpensungTheme(
                mode = prefs.themeMode,
                palette = prefs.menuLook.takeIf { prefs.appColorTheme },
            ) {
                MagnifierScreen(
                    load = { withContext(Dispatchers.IO) { Screenshot.rootBitmap(applicationContext) } },
                    onClose = { finish() },
                )
            }
        }
    }
}

@Composable
private fun MagnifierScreen(load: suspend () -> Bitmap?, onClose: () -> Unit) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(true) }
    var scale by remember { mutableFloatStateOf(1.8f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformable = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 6f)
        offset += panChange
    }

    LaunchedEffect(Unit) {
        bitmap = load()
        loading = false
    }

    // While loading, draw nothing: the translucent window shows the app underneath.
    if (loading) return

    val shot = bitmap
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds(),
    ) {
        if (shot == null) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Could not capture the screen",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Root screencap is needed for the magnifier.",
                    color = Color.White.copy(alpha = 0.75f),
                )
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = onClose) { Text("Close") }
            }
            return@Box
        }

        Image(
            bitmap = shot.asImageBitmap(),
            contentDescription = "Magnified screen",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
                .transformable(transformable),
        )

        // Top bar.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xD214161C),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        "Magnifier",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "${"%.1f".format(scale)}×",
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClose) {
                Text("Close", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }

        // Zoom controls anchored at the bottom.
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = Color(0xDC14161C),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            scale = (scale - 0.5f).coerceIn(1f, 6f)
                            if (scale == 1f) offset = Offset.Zero
                        },
                    ) {
                        Text("−", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                    }
                    Slider(
                        value = scale,
                        onValueChange = {
                            scale = it
                            if (scale == 1f) offset = Offset.Zero
                        },
                        valueRange = 1f..6f,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { scale = (scale + 0.5f).coerceIn(1f, 6f) }) {
                        Text("+", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                    }
                    Spacer(Modifier.width(4.dp))
                    FilledTonalButton(
                        onClick = {
                            scale = 1.8f
                            offset = Offset.Zero
                        },
                    ) { Text("Reset") }
                }
                Text(
                    "Drag with the S Pen to pan • pinch to zoom",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f),
                    modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
                )
            }
        }
    }
}
