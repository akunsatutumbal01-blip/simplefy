package com.melodia.player.ui

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val Accent = Color(0xFF2EE59D)
val Bg = Color(0xFF0A0A0D)
val Surface1 = Color(0xFF141418)
val Surface2 = Color(0xFF1E1E24)
val TextHi = Color(0xFFF5F5F7)
val TextLo = Color(0xFFA0A0AB)
val Good = Accent
val Warn = Color(0xFFFFB74D)
val Bad = Color(0xFFFF6B6B)

private val Neutral = Color(0xFF2A2A34)

/** Garis tepi kaca: terang di sudut kiri-atas, memudar ke kanan-bawah. */
val GlassBorder = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.03f)))

private val typo = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, letterSpacing = (-0.8).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp, letterSpacing = (-0.2).sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp),
)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF04210F),
    secondary = Accent,
    background = Bg,
    onBackground = TextHi,
    surface = Surface1,
    onSurface = TextHi,
    surfaceVariant = Surface2,
    onSurfaceVariant = TextLo,
    surfaceContainer = Surface1,
    surfaceContainerHigh = Surface2,
    surfaceContainerHighest = Surface2,
    outline = Color(0xFF3A3A44),
    outlineVariant = Color(0xFF2A2A32),
    error = Bad,
)

@Composable
fun MelodiaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typo, content = content)
}

/** Permukaan kaca: isi putih transparan + garis tepi gradasi. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(20.dp), fill: Float = 0.07f): Modifier =
    this.clip(shape).background(Color.White.copy(alpha = fill)).border(1.dp, GlassBorder, shape)

/** Latar aplikasi: gelap dengan semburat warna sampul lagu yang sedang diputar. */
@Composable
fun AppBackground(tint: Color, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val t by animateColorAsState(tint, tween(700), label = "tint")
    Box(
        modifier.fillMaxSize().background(Bg).drawBehind {
            drawRect(Brush.verticalGradient(listOf(t.copy(alpha = 0.40f), Color.Transparent), endY = size.height * 0.55f))
        },
        content = content,
    )
}

/** Warna dominan sampul (rata-rata piksel yang disaturasi), dipakai sebagai warna aksen dinamis. */
@Composable
fun rememberArtColor(model: Any?): Color {
    val ctx = LocalContext.current
    val color by produceState(initialValue = Neutral, model) {
        value = if (model == null) Neutral else withContext(Dispatchers.IO) { artColor(ctx, model) } ?: Neutral
    }
    return color
}

private suspend fun artColor(ctx: Context, model: Any): Color? {
    return try {
        val res = ctx.imageLoader.execute(
            ImageRequest.Builder(ctx).data(model).size(32).allowHardware(false).build(),
        )
        val bmp = (res as? SuccessResult)?.drawable?.toBitmap() ?: return null
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        for (y in 0 until bmp.height step 2) {
            for (x in 0 until bmp.width step 2) {
                val p = bmp.getPixel(x, y)
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
                n++
            }
        }
        if (n == 0) return null
        val avg = android.graphics.Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(avg, hsv)
        hsv[1] = (hsv[1] * 1.15f).coerceIn(0.25f, 0.85f)
        hsv[2] = hsv[2].coerceIn(0.35f, 0.75f)
        Color(android.graphics.Color.HSVToColor(hsv))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
