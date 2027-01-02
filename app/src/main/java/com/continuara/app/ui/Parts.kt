package com.continuara.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlinx.coroutines.launch
import androidx.compose.foundation.selection.toggleable
import com.continuara.app.R
import com.continuara.app.t
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemRole
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.continuara.app.Services
import com.continuara.app.data.Edition
import com.continuara.app.data.Period
import com.continuara.app.data.Issue
import com.continuara.app.data.Role
import com.continuara.app.data.ymText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val LocalServices = staticCompositionLocalOf<Services> { error("sin servicios") }

/** Navegación que las pantallas necesitan. */
class Nav(
    val event: (String) -> Unit = {},
    val issue: (String) -> Unit = {},
    val series: (String) -> Unit = {},
    val edition: (String) -> Unit = {},
    val news: () -> Unit = {},
    val author: (String) -> Unit = {},
    /** Lo publicado en un año o un mes. */
    val date: (Period) -> Unit = {},
    val scan: () -> Unit = {},
    /** Busca un código ya leído o escrito. */
    val code: (String) -> Unit = {},
    val back: () -> Unit = {},
)

/** Números USA incluidos en los tomos de tu colección. */
val LocalOwned = staticCompositionLocalOf { emptySet<String>() }

val LocalNav = staticCompositionLocalOf { Nav() }

/** Lee del catálogo fuera del hilo principal. Nulo mientras carga. */
@Composable
fun <T> load(vararg keys: Any?, block: (Services) -> T): T? {
    val services = LocalServices.current
    return produceState<T?>(null, *keys) { value = withContext(Dispatchers.IO) { block(services) } }.value
}

/** Como [load], pero recuerda lo leído para que al volver atrás la pantalla no se vacíe. */
@Composable
fun <T : Any> loadRecent(key: String, block: (Services) -> T?): T? {
    val services = LocalServices.current
    @Suppress("UNCHECKED_CAST")
    var value by remember(key) { mutableStateOf(services.recent[key] as T?) }
    LaunchedEffect(key) { if (value == null) value = withContext(Dispatchers.IO) { block(services) }?.also { services.recent.put(key, it) } }
    return value
}

/**
 * Portada del número: la USA de Universo Marvel, la de Comic Vine si hay clave o la de una edición española
 * (con el número USA encima, porque varias entregas pueden compartirla). Mientras tanto, una cubierta tipográfica.
 */
@Composable
fun Cover(issue: Issue?, width: Dp, modifier: Modifier = Modifier, label: String = "", onTint: Boolean = false) {
    val s = LocalServices.current
    var failed by remember(issue?.id) { mutableStateOf(emptySet<String>()) }
    val url = issue?.let(s.covers::sources)?.firstOrNull { it !in failed }
    if (issue != null && (issue.usaCover == null || url != issue.usaCover)) LaunchedEffect(issue.id, s.user.apiKey) { s.covers.want(issue) }
    val name = issue?.seriesTitle ?: label
    val density = LocalDensity.current
    val read = issue != null && s.user.read.containsKey(issue.id)
    ReadFrame(
        read, width, modifier.clearAndSetSemantics {
            contentDescription = t(R.string.cover_of, issue?.title ?: label)
            if (read) stateDescription = t(R.string.read)
        }, onTint,
    ) {
        Box(Modifier.fillMaxSize().background(paperInk(name)))
        // El rótulo es parte del dibujo: mide según la portada, no según la letra del sistema.
        fun size(part: Float) = with(density) { (width * part).toSp() }
        val pad = width * 0.09f
        Column(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.SpaceBetween) {
            Text(
                name.removePrefix("The "), Modifier.weight(1f, fill = false), color = Color.White, fontFamily = Condensed, fontWeight = FontWeight.SemiBold,
                fontSize = size(0.155f), lineHeight = size(0.165f), letterSpacing = 0.sp, maxLines = 5, overflow = TextOverflow.Ellipsis,
            )
            if (!issue?.number.isNullOrEmpty()) Text(
                issue!!.number, color = Color.White, fontFamily = Condensed, fontWeight = FontWeight.Bold,
                fontSize = size(0.38f), lineHeight = size(0.38f), letterSpacing = 0.sp, maxLines = 1,
            )
        }
        if (url != null) {
            var shown by remember(url) { mutableStateOf(false) }
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, onSuccess = { shown = true }, onError = { failed = failed + url })
            if (shown && url == issue?.spanishCover && issue.number.isNotEmpty()) Text(
                "#${issue.number}", Modifier.align(Alignment.BottomStart).background(Color.Black).padding(horizontal = width * 0.07f, vertical = width * 0.02f),
                color = Color.White, fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = size(0.2f), lineHeight = size(0.24f), letterSpacing = 0.sp, maxLines = 1,
            )
        }
    }
}

@Composable
fun EditionCover(edition: Edition, width: Dp, modifier: Modifier = Modifier, read: Boolean = false, onTint: Boolean = false) {
    ReadFrame(read, width, modifier.clearAndSetSemantics {}, onTint) {
        Box(Modifier.fillMaxSize().background(paperInk(edition.line)))
        val size = with(LocalDensity.current) { (width * 0.14f).toSp() }
        Text(
            edition.name, Modifier.padding(width * 0.09f), color = Color.White, fontFamily = Condensed, fontWeight = FontWeight.SemiBold,
            fontSize = size, lineHeight = size * 1.08f, letterSpacing = 0.sp, maxLines = 6, overflow = TextOverflow.Ellipsis,
        )
        AsyncImage(edition.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun Tag(text: String, color: Color) = Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)

/** El amarillo significa «está en tu estantería». */
@Composable
fun OwnedTag() = Text(
    t(R.string.you_have_it), Modifier.clip(RoundedCornerShape(8.dp)).background(LocalInks.current.owned).padding(horizontal = 8.dp),
    color = Color(0xFF15171E), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
)

@Composable
fun RoleTag(role: Role) = when (role) {
    Role.MAIN -> Tag(t(R.string.essential), LocalInks.current.main)
    Role.TIE -> Tag(t(R.string.optional), LocalInks.current.tie)
    Role.PRE -> Tag(t(R.string.prelude), MaterialTheme.colorScheme.onSurfaceVariant)
    Role.POST -> Tag(t(R.string.epilogue), MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ReadToggle(issue: Issue, modifier: Modifier = Modifier) {
    val user = LocalServices.current.user
    val haptic = LocalHapticFeedback.current
    val read = user.read.containsKey(issue.id)
    val fill by animateFloatAsState(if (read) 1f else 0f, tween(200, easing = EaseOut), label = "leído")
    val ink = LocalInks.current.main
    val scope = rememberCoroutineScope()
    // Pendiente: una luz da una vuelta al anillo al aparecer. Al marcarlo, la luz sale en una onda.
    val orbit = remember { Animatable(0f) }
    val wave = remember { Animatable(1f) }
    LaunchedEffect(Unit) { orbit.animateTo(1f, tween(1600, easing = EaseOut)) }
    val comet = remember(ink) { Brush.sweepGradient(0f to Color.Transparent, 0.6f to Color.Transparent, 1f to ink, center = Offset.Zero) }
    Box(
        modifier.size(48.dp).drawBehind {
            if (wave.value < 1f) drawCircle(ink, 8.dp.toPx() + 16.dp.toPx() * wave.value, alpha = 1f - wave.value, style = Stroke(2.dp.toPx() * (1f - wave.value) + 1f))
        }.clip(CircleShape)
            .toggleable(read, role = SemRole.Checkbox) {
                if (!read) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (moves()) scope.launch { wave.snapTo(0f); wave.animateTo(1f, tween(480, easing = EaseOut)) }
                }
                user.toggleRead(issue.id)
            }
            .semantics { contentDescription = issue.title; stateDescription = if (read) t(R.string.state_read) else t(R.string.state_unread) },
        contentAlignment = Alignment.Center,
    ) {
        val c = MaterialTheme.colorScheme
        Box(
            Modifier.size(24.dp).border(2.dp, if (read) c.primary else c.outline, CircleShape).drawBehind {
                if (!read && orbit.value < 1f) withTransform({ translate(size.width / 2, size.height / 2); rotate(720f * orbit.value - 90f, Offset.Zero) }) {
                    drawCircle(comet, size.width / 2, Offset.Zero, 1f - orbit.value * orbit.value, Stroke(2.dp.toPx() * 2))
                }
            },
            contentAlignment = Alignment.Center) {
            if (fill > 0f) Box(Modifier.size(24.dp).graphicsLayer { scaleX = fill; scaleY = fill }.clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = c.onPrimary)
            }
        }
    }
}

@Composable
fun IssueRow(issue: Issue, detail: String = ymText(issue.ym), modifier: Modifier = Modifier) {
    val nav = LocalNav.current
    Row(
        modifier.fillMaxWidth().clickable { nav.issue(issue.id) }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(issue, 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(issue.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf("vol. ${issue.vol}".takeIf { issue.vol > 0 }, detail.takeIf { it.isNotEmpty() }).filterNotNull().joinToString(", "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (issue.id in LocalOwned.current) OwnedTag()
        }
        ReadToggle(issue)
    }
}

@Composable
fun EditionRow(edition: Edition, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val user = LocalServices.current.user
    val nav = LocalNav.current
    val owned = user.owned.containsKey(edition.id)
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clickable { onClick?.invoke() ?: nav.edition(edition.id) }.heightIn(min = 64.dp).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditionCover(edition, 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(edition.name, style = MaterialTheme.typography.titleMedium)
            val sub = listOf(edition.title, listOf(edition.publisher, edition.date).filter { it.isNotEmpty() }.joinToString(", ")).filter { it.isNotEmpty() }
            sub.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
        }
        if (onClick == null) OwnedToggle(edition, owned)
    }
}

@Composable
fun OwnedToggle(edition: Edition, owned: Boolean) {
    val user = LocalServices.current.user
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .toggleable(owned, role = SemRole.Checkbox) { user.toggleOwned(edition.id) }
            .semantics { contentDescription = edition.name; stateDescription = if (owned) t(R.string.state_owned) else t(R.string.state_not_owned) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (owned) t(R.string.owned) else t(R.string.add),
            Modifier.clip(RoundedCornerShape(16.dp)).background(if (owned) LocalInks.current.owned else c.surfaceContainerHighest)
                .padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics {},
            color = if (owned) Color(0xFF15171E) else c.onSurface, style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleLarge,
)

@Composable
fun Link(text: String, onClick: () -> Unit) = TextButton(onClick, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
    Text(text, textDecoration = TextDecoration.Underline)
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Verdadero cuando la cabecera con el título ya ha salido de la pantalla. */
@Composable
fun LazyListState.pastHeader(): Boolean = remember(this) { derivedStateOf { firstVisibleItemIndex > 0 } }.value

/** Pantalla de detalle. Con [tint], la barra y la cabecera comparten el color de la portada. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Detail(title: String, tint: Color? = null, content: @Composable (Modifier) -> Unit) {
    val nav = LocalNav.current
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(nav.back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t(R.string.back)) } },
            colors = if (tint == null) TopAppBarDefaults.topAppBarColors() else TopAppBarDefaults.topAppBarColors(
                containerColor = tint, scrolledContainerColor = tint, titleContentColor = Color.White, navigationIconContentColor = Color.White,
            ),
        )
    }) { content(Modifier.padding(it)) }
}

/** Botón principal sobre una cabecera teñida. */
@Composable
fun HeroButton(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, onClick: () -> Unit) {
    if (quiet) OutlinedButton(onClick, modifier.heightIn(min = 48.dp), border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text(text) }
    else Button(onClick, modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF15171E))) { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun openUrl(): (String) -> Unit {
    val context = LocalContext.current
    return { url ->
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
    }
}
