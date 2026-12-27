package com.continuara.app.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Centro del hilo, medido desde el borde de la pantalla. */
val ThreadX = 32.dp

/** El punto más caliente de una luz: casi blanco sobre oscuro; sobre claro, donde el blanco no se ve, la propia tinta. */
private fun hot(ink: Color, dark: Boolean) = if (dark) lerp(ink, Color.White, 0.9f) else ink

/**
 * Cuánto se aparta el haz del centro a la altura [t] (de 0 a 1) de un tramo. En los dos extremos vale cero y llega recto,
 * así que los tramos de paradas distintas encajan sin que se note la costura.
 */
private fun DrawScope.sway(t: Float, length: Float, seed: Int, drift: Float, strand: Int = 0): Float {
    val hold = sin(PI.toFloat() * t).let { it * it }
    val reach = minOf(length * 0.045f, 8.dp.toPx() * 0.7f) * if (strand == 0) 1f else -0.8f
    val turns = (length / 144.dp.toPx()).coerceIn(0.6f, 2.5f)
    val a = seed * 1.7f + strand * 0.9f + drift
    return hold * reach * (0.7f * sin(TAU * turns * t + a) + 0.45f * sin(TAU * turns * 1.9f * t + a * 1.6f + 1f))
}

private const val TAU = 2 * PI.toFloat()

/**
 * El haz: dos hebras de luz que ondulan y se cruzan dentro de un halo irregular. Es la línea entera; cada parada dibuja su tramo.
 * [power] es cuánta luz lleva: toda hasta donde has leído y un resto tenue por delante. [seed] hace distinto cada tramo y
 * [drift] lo mece mientras la parada despierta.
 */
fun DrawScope.ray(top: Float, bottom: Float, from: Color, to: Color, power: Float, seed: Int = 0, drift: Float = 0f) {
    val length = bottom - top
    if (length <= 0f) return
    val x = ThreadX.toPx()
    val dp = 1.dp.toPx()
    val steps = (length / 2.dp.toPx()).toInt().coerceIn(8, 160)
    // Cada hebra es una cinta: su grosor también crece y mengua.
    fun ribbon(strand: Int, width: (Float) -> Float) = Path().apply {
        for (i in 0..steps) { val t = i / steps.toFloat(); val at = x + sway(t, length, seed, drift, strand) - width(t) / 2; if (i == 0) moveTo(at, top) else lineTo(at, top + length * t) }
        for (i in steps downTo 0) { val t = i / steps.toFloat(); lineTo(x + sway(t, length, seed, drift, strand) + width(t) / 2, top + length * t) }
        close()
    }
    val calm = (length / 144.dp.toPx()).coerceAtMost(1f) // en un tramo corto el grosor apenas cambia
    fun swell(t: Float) = 1f + 0.45f * calm * sin(PI.toFloat() * t).let { it * it } * sin(TAU * 1.3f * t + seed * 2.3f + drift)
    val brush = Brush.verticalGradient(listOf(from, to), top, bottom)
    // El halo se construye por capas de más ancha a más fina: así cae con suavidad y admite el cambio de color entre etapas.
    for (n in LAYERS downTo 1) {
        val w = 24.dp.toPx() * (n / LAYERS.toFloat()).let { it * it } * (0.5f + 0.5f * power) + dp
        drawPath(ribbon(0) { w * swell(it) }, brush, (0.35f + 0.65f * power) * 0.042f)
    }
    drawPath(ribbon(1) { dp * 0.8f }, brush, 0.25f + 0.3f * power)
    drawPath(ribbon(0) { dp * (1f + 0.5f * power) * swell(it) }, brush, 0.45f + 0.55f * power)
}

private const val LAYERS = 14

/** Contorno de gota viva: un círculo que nunca llega a serlo. */
private fun blob(c: Offset, r: Float, seed: Int, drift: Float) = Path().apply {
    val n = 40
    for (i in 0 until n) {
        val a = TAU * i / n
        val d = r * (1f + 0.09f * sin(2 * a + seed + drift) + 0.06f * sin(3 * a - seed * 1.3f + drift * 1.4f))
        val p = Offset(c.x + d * cos(a), c.y + d * 1.12f * sin(a))
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
    close()
}

/**
 * El núcleo: el punto donde el mismo haz se concentra. El halo se abre alrededor y el filamento engorda hasta fundirse con él,
 * de modo que línea y parada son una sola luz. [r] es el radio; [flare] de 0 a 1, el destello.
 */
fun DrawScope.core(y: Float, r: Float, ink: Color, flare: Float = 0f, alpha: Float = 1f, seed: Int = 0, drift: Float = 0f) {
    val x = ThreadX.toPx()
    val c = Offset(x, y)
    fun light(a: Float) = ink.copy(alpha = a * alpha)
    // Tres nubes de luz desplazadas entre sí, estiradas a lo largo de la línea: el halo no es un óvalo perfecto.
    for (n in 0..2) {
        val a = seed * 1.9f + n * 2.1f + drift * 0.6f
        val glow = r * (3.8f - 0.5f * n + 1.5f * flare)
        withTransform({ translate(x + r * 0.7f * sin(a), y + r * 1.5f * cos(a)); scale(1f, 1.9f, Offset.Zero) }) {
            drawCircle(Brush.radialGradient(0f to light(0.24f), 0.35f to light(0.12f), 0.65f to light(0.035f), 1f to Color.Transparent, center = Offset.Zero, radius = glow), glow, Offset.Zero)
        }
    }
    // El filamento se ensancha hacia el núcleo, un poco más por un lado que por el otro.
    val reach = r * (6f + 3f * flare)
    val half = 1.dp.toPx() * 0.5f
    val lean = r * 0.18f * sin(seed * 2.7f + drift)
    val drop = Path().apply {
        moveTo(x - half, y - reach)
        cubicTo(x - half + lean, y - reach * 0.4f, x - r * 0.5f, y - r * 1.7f, x - r * 0.7f, y)
        cubicTo(x - r * 0.5f, y + r * 1.7f, x - half - lean, y + reach * 0.4f, x - half, y + reach)
        lineTo(x + half, y + reach)
        cubicTo(x + half - lean, y + reach * 0.4f, x + r * 0.5f, y + r * 1.7f, x + r * 0.7f, y)
        cubicTo(x + r * 0.5f, y - r * 1.7f, x + half + lean, y - reach * 0.4f, x + half, y - reach)
        close()
    }
    drawPath(drop, Brush.verticalGradient(0f to light(0f), 0.3f to light(0.5f), 0.5f to light(1f), 0.7f to light(0.5f), 1f to light(0f), startY = y - reach, endY = y + reach))
    val size = r * (1f + 0.25f * flare)
    drawPath(blob(c, size, seed, drift), ink, alpha)
    // El centro es luz pura en los dos temas; sobre claro, la tinta de alrededor le da el contraste.
    val inner = size * 0.85f
    val heart = Offset(x + size * 0.1f * sin(seed + drift), y - size * 0.08f)
    drawCircle(Brush.radialGradient(0f to Color.White, 0.4f to Color.White, 1f to Color.White.copy(alpha = 0f), center = heart, radius = inner), inner, heart, alpha)
}

@Composable
fun isDark() = LocalInks.current.main.luminance() > 0.3f

/**
 * Despertar de una parada: de 0 a 1 en cuatro segundos, cada vez que entra en pantalla, y luego reposo.
 * Nada se mueve solo más de cinco segundos (WCAG 2.2.2) y, con las animaciones del móvil quitadas, aparece ya en reposo.
 */
@Composable
fun rememberWake(list: LazyListState, key: Any): State<Float> {
    val seen by remember(list, key) {
        derivedStateOf { list.layoutInfo.run { visibleItemsInfo.any { it.key == key && it.offset + it.size * 0.4f < viewportEndOffset * 0.92f } } }
    }
    val wake = remember { Animatable(if (moves()) 0f else 1f) }
    LaunchedEffect(seen) {
        if (!moves()) wake.snapTo(1f)
        else if (seen) { wake.snapTo(0f); wake.animateTo(1f, tween(WAKE, easing = LinearEasing)) }
    }
    return wake.asState()
}

private const val WAKE = 4000

/** Falso si la persona ha quitado las animaciones en los ajustes de Android. */
fun moves() = ValueAnimator.areAnimatorsEnabled()

/** La luz cae en el primer cuarto del despertar. */
fun fall(wake: Float) = (wake / 0.28f).coerceIn(0f, 1f).let { it * it }

/** Vaivén del haz mientras la parada despierta: se mece y se va parando. */
fun drift(wake: Float) = (1f - wake).let { -4f * it * it }

/** Destello: sube cuando la luz llega y se apaga despacio. */
fun flare(wake: Float) = when {
    wake < 0.24f || wake >= 1f -> 0f
    wake < 0.32f -> (wake - 0.24f) / 0.08f
    else -> (1f - (wake - 0.32f) / 0.5f).coerceAtLeast(0f).let { it * it }
}

/** Un pulso de luz que baja por la línea hasta el núcleo, en [core]: cabeza brillante y cola que se pierde. */
fun DrawScope.pulse(core: Float, wake: Float, ink: Color, dark: Boolean, seed: Int = 0) {
    val at = fall(wake)
    if (at <= 0f || at >= 1f) return
    val tail = 96.dp.toPx()
    val y = core * at
    val hot = hot(ink, dark)
    fun on(h: Float) = ThreadX.toPx() + sway((h / core).coerceIn(0f, 1f), core, seed, drift(wake))
    // La cola sigue las curvas del haz y adelgaza hasta perderse.
    val n = 24
    val from = (y - tail).coerceAtLeast(0f)
    for (i in 0 until n) {
        val a = from + (y - from) * i / n
        val b = from + (y - from) * (i + 1) / n
        val k = (i + 1f) / n
        drawLine(lerp(ink, hot, k), Offset(on(a), a), Offset(on(b), b), 2.dp.toPx() * k, StrokeCap.Round, alpha = k * k)
    }
    val r = 16.dp.toPx()
    val c = Offset(on(y), y)
    drawCircle(Brush.radialGradient(0f to hot, 0.16f to hot.copy(alpha = 0.7f), 0.4f to ink.copy(alpha = 0.3f), 1f to Color.Transparent, center = c, radius = r), r, c)
}

/** Reflejo que cruza las portadas pendientes cuando la luz llega a su parada. */
fun Modifier.sheen(wake: () -> Float) = graphicsLayer { compositingStrategy = if (wake() < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
    drawContent()
    val at = ((wake() - 0.26f) / 0.3f)
    if (at <= 0f || at >= 1f) return@drawWithContent
    val w = size.width * 0.35f
    val x = -w + (size.width + w * 2) * at
    drawRect(
        Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.5f * sin(at * PI.toFloat())), Color.Transparent), Offset(x - w / 2, 0f), Offset(x + w / 2, size.height * 0.16f)),
        blendMode = BlendMode.SrcAtop, // solo sobre las viñetas, no en los huecos
    )
}

/** Barra de avance como un hilo de luz: la punta brilla donde te has quedado. */
fun Modifier.lightBar(progress: () -> Float, ink: Color, track: Color, dark: Boolean) = drawBehind {
    val y = size.height / 2
    val w = 2.dp.toPx()
    drawRect(track, Offset(0f, y - w / 2), Size(size.width, w))
    val x = size.width * progress()
    if (x <= 0f) return@drawBehind
    drawRect(Brush.horizontalGradient(listOf(ink.copy(alpha = 0.5f), ink), 0f, x), Offset(0f, y - w / 2), Size(x, w))
    val r = 8.dp.toPx()
    drawCircle(Brush.radialGradient(0f to hot(ink, dark), 0.25f to ink, 1f to Color.Transparent, center = Offset(x, y), radius = r), r, Offset(x, y))
}
