package com.continuara.app.ui

import com.continuara.app.R
import com.continuara.app.t
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.Canvas
import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.continuara.app.data.Event
import com.continuara.app.data.Issue
import com.continuara.app.data.Role
import com.continuara.app.data.Step
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val EaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

private val PaperInks = listOf(0xFF9E2A4B, 0xFF1F5E7A, 0xFF7A5A12, 0xFF3C4A7D, 0xFF2D6650, 0xFF6B3A78, 0xFF8A4322, 0xFF44505E).map { Color(it) }

/** Color de imprenta fijo para cada título, mientras no hay portada. */
fun paperInk(name: String) = PaperInks[Math.floorMod(name.hashCode() * -0x61c88647 ushr 16, PaperInks.size)]

/** Fondo oscuro del mismo tono: el texto blanco siempre supera el contraste 7:1. */
private fun ground(color: Color): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.RGBToHSV((color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt(), hsv)
    val s = hsv[1].let { if (it < 0.12f) it else it.coerceIn(0.5f, 0.82f) }
    // El ojo ve más claros el amarillo y el verde; se bajan un poco más.
    val v = if (hsv[0] in 40f..190f) 0.27f else 0.36f
    return Color.hsv(hsv[0], s, v)
}

/** Tono con más presencia en la imagen, sin contar blancos, negros ni grises. */
internal fun mainColor(b: Bitmap): Color? {
    val weight = FloatArray(12); val r = FloatArray(12); val g = FloatArray(12); val bl = FloatArray(12)
    val hsv = FloatArray(3)
    val sx = maxOf(1, b.width / 24); val sy = maxOf(1, b.height / 36)
    for (y in 0 until b.height step sy) for (x in 0 until b.width step sx) {
        val p = b.getPixel(x, y)
        android.graphics.Color.colorToHSV(p, hsv)
        if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue
        val i = (hsv[0] / 30f).toInt().coerceIn(0, 11)
        val w = hsv[1] * hsv[2]
        weight[i] += w
        r[i] += w * android.graphics.Color.red(p); g[i] += w * android.graphics.Color.green(p); bl[i] += w * android.graphics.Color.blue(p)
    }
    val i = weight.indices.maxBy { weight[it] }
    if (weight[i] < 4f) return null
    return Color(r[i] / weight[i] / 255f, g[i] / weight[i] / 255f, bl[i] / weight[i] / 255f)
}

private val tints = mutableStateMapOf<String, Color>()

/** Color de fondo sacado de la portada; cambia con suavidad al pasar de una a otra. */
@Composable
fun coverTint(url: String?, name: String): Color {
    val context = LocalContext.current
    LaunchedEffect(url) {
        if (url == null || url in tints) return@LaunchedEffect
        val r = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).size(96, 144).allowHardware(false).build())
        if (r is SuccessResult) withContext(Dispatchers.Default) { mainColor(r.image.toBitmap()) ?: Color(0xFF44505E) }.let { tints[url] = it }
    }
    val target = ground(tints[url] ?: paperInk(name))
    return animateColorAsState(target, tween(350, easing = EaseOut), label = "tinte").value
}

/** Números que mejor representan un evento: primero la serie principal, sin repetir portada. */
fun poster(steps: List<Step>): List<Issue> =
    (steps.filter { it.role == Role.MAIN } + steps.filter { it.role != Role.MAIN }).mapNotNull { it.issue }.distinctBy { it.cover }.take(4)

/** Las portadas de un evento como viñetas de una página: canto en diagonal y la primera más ancha. */
@Composable
fun Panels(issues: List<Issue>, height: Dp, modifier: Modifier = Modifier) {
    if (issues.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth().height(height).clearAndSetSemantics {}) {
        val slant = height * 0.16f
        val gutter = 8.dp
        val weights = issues.indices.map { if (it == 0) 1.45f else 1f }
        val unit = maxWidth / weights.sum()
        val density = LocalDensity.current
        issues.forEachIndexed { i, issue ->
            val left = unit * weights.take(i).sum()
            val first = i == 0
            val last = i == issues.lastIndex
            // Cada viñeta invade media diagonal a cada lado; la forma recorta el canto.
            val x = if (first) 0.dp else left - slant / 2 + gutter / 2
            val end = if (last) maxWidth else left + unit * weights[i] + slant / 2 - gutter / 2
            val cut = with(density) { slant.toPx() }
            val shape = remember(first, last, cut) {
                GenericShape { size, _ ->
                    moveTo(if (first) 0f else cut, 0f)
                    lineTo(size.width, 0f)
                    lineTo(if (last) size.width else size.width - cut, size.height)
                    lineTo(0f, size.height)
                    close()
                }
            }
            Box(Modifier.offset(x = x).width(end - x).fillMaxHeight().clip(shape).background(paperInk(issue.seriesTitle))) {
                val s = LocalServices.current
                var failed by remember(issue.id) { mutableStateOf(emptySet<String>()) }
                val url = s.covers.sources(issue).firstOrNull { it !in failed }
                Text(
                    issue.number, Modifier.align(Alignment.Center), color = Color.White, fontFamily = Condensed, fontWeight = FontWeight.Bold,
                    fontSize = with(density) { (height * 0.24f).toSp() }, letterSpacing = 0.sp, maxLines = 1,
                )
                if (url != null) AsyncImage(
                    url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.15f), onError = { failed = failed + url },
                )
            }
        }
    }
}

/** Sin color y a media tinta: así se ve lo ya leído. */
fun Modifier.faded(on: Boolean) = if (on) fadedBy { 1f } else this

private fun Modifier.fadedBy(amount: () -> Float) = drawWithContent {
    val at = amount()
    if (at == 0f) return@drawWithContent drawContent()
    val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1f - at) }); alpha = 1f - 0.5f * at }
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), paint)
    drawContent()
    drawContext.canvas.restore()
}

/**
 * Un cómic leído se apaga: la portada pierde el color y la rodea, a 2 dp, un marco fino con la pestaña «Leído».
 * El marco se dibuja por fuera, así que marcar un cómic no mueve nada de su sitio.
 */
@Composable
fun ReadFrame(read: Boolean, width: Dp, modifier: Modifier = Modifier, onTint: Boolean = false, cover: @Composable BoxScope.() -> Unit) {
    val at by animateFloatAsState(if (read) 1f else 0f, tween(320, easing = EaseOut), label = "leído")
    val ink = if (onTint) Color.White else LocalInks.current.main
    val on = if (onTint || ink.luminance() > 0.3f) Color(0xFF15171E) else Color.White
    Box(modifier.width(width).aspectRatio(2 / 3f)) {
        Box(
            Modifier.fillMaxSize().clipToBounds().fadedBy { at },
            content = cover,
        )
        if (at > 0f) {
            // Trazo de 2 dp separado 2 dp de la portada; llega desde fuera y encaja.
            Canvas(Modifier.fillMaxSize()) {
                val line = 2.dp.toPx()
                val out = 2.dp.toPx() + line / 2 + 8.dp.toPx() * (1f - at)
                drawRect(ink, Offset(-out, -out), Size(size.width + out * 2, size.height + out * 2), alpha = at, style = Stroke(line))
            }
            val tab = if (width >= 160.dp) 24.dp else 16.dp
            val type = with(LocalDensity.current) { (tab * 0.75f).toSp() }
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 2.dp * 2, y = 2.dp * -2).graphicsLayer { alpha = at }.height(tab).background(ink).padding(horizontal = if (width >= 96.dp) 8.dp else 2.dp * 2),
                contentAlignment = Alignment.Center,
            ) { Text(t(R.string.read), color = on, fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = type, lineHeight = type, letterSpacing = 0.sp, maxLines = 1, softWrap = false) }
        }
    }
}
