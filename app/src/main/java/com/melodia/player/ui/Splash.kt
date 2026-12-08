package com.melodia.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.melodia.player.R
import kotlinx.coroutines.launch

private val IconBg = Color(0xFF0C101B)
private val Cream = Color(0xFFF5F1E8)

/** Layar pembuka 3 detik: logo muncul membal, kilau menyapu, garis kemajuan tipis. Menahan sentuhan ke layar di bawahnya. */
@Composable
fun SplashScreen() {
    val scale = remember { Animatable(0.55f) }
    val fade = remember { Animatable(0f) }
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        go = true
        launch { fade.animateTo(1f, tween(450)) }
        scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 140f))
    }
    val bar by animateFloatAsState(if (go) 1f else 0f, tween(2600, easing = LinearEasing), label = "bar")
    val inf = rememberInfiniteTransition(label = "splash")
    val sweep by inf.animateFloat(
        -0.3f, 1.3f, infiniteRepeatable(tween(1400, delayMillis = 500, easing = LinearEasing)), label = "sweep",
    )
    val glow by inf.animateFloat(0.9f, 1.1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "glow")

    Box(
        Modifier.fillMaxSize().background(IconBg).pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(320.dp)
                .graphicsLayer { scaleX = glow; scaleY = glow }
                .background(Brush.radialGradient(listOf(Cream.copy(alpha = 0.10f), Color.Transparent))),
        )
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.size(240.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    alpha = fade.value
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    val x = size.width * sweep
                    drawRect(
                        brush = Brush.linearGradient(
                            listOf(Color.Transparent, Color.White.copy(alpha = 0.9f), Color.Transparent),
                            start = Offset(x - size.width * 0.2f, 0f),
                            end = Offset(x + size.width * 0.2f, size.height * 0.3f),
                        ),
                        blendMode = BlendMode.SrcAtop,
                    )
                },
        )
        LinearProgressIndicator(
            progress = { bar },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp)
                .width(120.dp).height(3.dp),
            color = Cream,
            trackColor = Color.White.copy(alpha = 0.12f),
        )
    }
}
