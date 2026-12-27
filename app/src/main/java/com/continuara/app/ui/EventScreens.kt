package com.continuara.app.ui

import com.continuara.app.t
import com.continuara.app.tn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.continuara.app.R
import com.continuara.app.Services
import com.continuara.app.data.Issue
import com.continuara.app.data.Stage
import com.continuara.app.data.Reading
import com.continuara.app.data.Updates
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role as SemRole
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.continuara.app.data.Event
import com.continuara.app.data.Role
import com.continuara.app.data.Step
import com.continuara.app.data.ymText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

@Composable
fun Progress(steps: List<Step>, onTint: Boolean = false) {
    val read = LocalServices.current.user.read
    val all = steps.mapNotNull { it.issue }
    if (all.isEmpty()) return
    val done = all.count { read.containsKey(it.id) }
    LinearProgressIndicator(
        progress = { done / all.size.toFloat() }, modifier = Modifier.fillMaxWidth().height(8.dp),
        color = if (onTint) Color.White else MaterialTheme.colorScheme.primary,
        trackColor = if (onTint) Color.White.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainerHighest,
        gapSize = 0.dp, drawStopIndicator = {},
    )
    val mine = all.count { it.id in LocalOwned.current }
    Text(
        when (done) { 0 -> tn(R.plurals.comics, all.size); all.size -> t(R.string.read_whole); else -> t(R.string.n_of_m_all, done, all.size) } + if (mine == 0) "" else if (mine == all.size) ". " + t(R.string.own_all) else ". " + t(R.string.own_n, mine),
        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = if (onTint) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Una parada del hilo: el comienzo de una etapa o un evento. */
private sealed interface Stop {
    val year: Int
    /** Orden de su etapa: decide el color de la luz. */
    val light: Int
    data class Start(val stage: Stage, val events: List<Event>, override val light: Int) : Stop { override val year get() = events.first().year }
    /** [heading]: es el primero de su año dentro de la etapa. */
    data class Happens(val event: Event, val heading: Boolean, override val light: Int) : Stop { override val year get() = event.year }
}

private class Line(val events: List<Event>, val steps: Map<String, List<Step>>, val stops: List<Stop>)

private fun line(s: Services): Line {
    val events = s.catalog.events()
    val stages = s.catalog.stages()
    val stops = events.groupBy { e -> stages.last { it.ord <= e.ord } }.entries.flatMapIndexed { n, (stage, own) ->
        listOf(Stop.Start(stage, own, n)) + own.mapIndexed { i, e -> Stop.Happens(e, i == 0 || own[i - 1].year != e.year, n) }
    }
    return Line(events, s.catalog.allSteps().groupBy { it.eventId }, stops)
}

private fun List<Step>.main() = filter { it.role == Role.MAIN }.mapNotNull { it.issue }

/** Pantalla inicial: un hilo recorre todos los eventos, por etapas y años, y se entinta hasta donde vas. */
@Composable
fun TimelineScreen(padding: PaddingValues, search: () -> Unit) {
    val nav = LocalNav.current
    val s = LocalServices.current
    val read = s.user.read
    val line = loadRecent("eventos", ::line) ?: return
    val events = line.events
    val steps = line.steps
    val started = s.user.lastRead?.let { last ->
        val at = events.indexOfFirst { e -> steps[e.id].orEmpty().any { it.issue?.id == last } }
        if (at < 0) return@let null
        val mine = steps[events[at].id].orEmpty()
        val pos = mine.indexOfFirst { it.issue?.id == last }
        // Si lo último leído era un cruce, se propone el siguiente paso; si no, la siguiente entrega principal.
        val main = mine[pos].role == Role.MAIN
        fun Step.pending() = issue != null && !read.containsKey(issue.id)
        mine.drop(pos + 1).firstOrNull { it.pending() && (!main || it.role == Role.MAIN) }?.let { events[at] to it }
            // Evento terminado: sigue la línea.
            ?: events.drop(at + 1).firstNotNullOfOrNull { e -> steps[e.id].orEmpty().firstOrNull { it.role == Role.MAIN && it.pending() }?.let { e to it } }
    }
    val news = load(s.updates.revision) { sv ->
        val mine = sv.user.read.keys.map { it.substringBeforeLast('#') }.toSet()
        val now = sv.updates.month(Updates.ON_SALE)
        sv.catalog.news(now, now).sortedByDescending { it.seriesId in mine }
    }.orEmpty()
    val years = events.map { it.year }.distinct()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val head = 3 // título, tarjeta principal y tira de años
    val strip = with(LocalDensity.current) { stripHeight().roundToPx() }
    val year by remember(line) {
        derivedStateOf {
            val top = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index >= head && it.offset + it.size > strip * 2 }?.index ?: head
            if (top - head >= line.stops.size) null else line.stops[top - head].year
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()), list, contentPadding = PaddingValues(bottom = padding.calculateBottomPadding())) {
        item {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 16.dp)) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_logo), null, Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)))
                    Text(stringResource(R.string.app_name), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                    if (started != null) ScanIcon()
                }
                Text(t(R.string.timeline), Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall)
            }
        }
        item {
            Column {
                if (started != null) Continue(started.first, started.second) else AskSearch(search)
                if (news.isNotEmpty()) Link(t(R.string.news_us), nav.news)
            }
        }
        stickyHeader {
            YearStrip(if (news.isEmpty()) years else years + null, year) { y ->
                scope.launch { list.animateScrollToItem(head + if (y == null) line.stops.size else line.stops.indexOfFirst { it.year == y }, -strip) }
            }
        }
        itemsIndexed(line.stops, key = { _, stop -> when (stop) { is Stop.Start -> "etapa ${stop.stage.ord}"; is Stop.Happens -> stop.event.id } }) { i, stop ->
            val passed = started != null && events.first { it.id == started.first.id }.ord >= when (stop) { is Stop.Start -> stop.stage.ord; is Stop.Happens -> stop.event.ord }
            val lights = if (isDark()) DarkStages else LightStages
            val light = lights[stop.light % lights.size]
            when (stop) {
                is Stop.Start -> StageCard(stop, steps, if (i == 0) null else lights[(stop.light - 1) % lights.size], light, passed, list, "etapa ${stop.stage.ord}")
                is Stop.Happens -> Column {
                    StopCard(stop, steps[stop.event.id].orEmpty(), light, passed, list)
                    if (started?.first?.id == stop.event.id) Here(started.second, light, list, stop.event.id)
                }
            }
        }
        if (news.isNotEmpty()) item(key = "hoy") { Today(news, (if (isDark()) DarkStages else LightStages).let { it[line.stops.last().light % it.size] }, list) }
        item { Box(Modifier.height(24.dp)) }
    }
}

/** Comienzo de una etapa: el haz se concentra en un núcleo grande y cambia de color. Al lado, qué cuenta y cuánto llevas. */
@Composable
private fun StageCard(start: Stop.Start, steps: Map<String, List<Step>>, above: Color?, light: Color, lit: Boolean, list: LazyListState, key: Any) {
    val read = LocalServices.current.user.read
    val c = MaterialTheme.colorScheme
    val issues = start.events.flatMap { steps[it.id].orEmpty().main() }.map { it.id }.distinct()
    val done = start.events.count { e -> steps[e.id].orEmpty().main().let { m -> m.isNotEmpty() && m.all { read.containsKey(it.id) } } }
    val (from, to) = start.events.first().year to start.events.last().year
    val dark = isDark()
    val wake = rememberWake(list, key)
    val gap = if (above == null) 24.dp else 56.dp
    Column(
        Modifier.fillMaxWidth().drawBehind {
            val y = gap.toPx() + 40.dp.toPx()
            val power = if (lit) 1f else 0f
            // La primera etapa nace de la nada; las demás recogen la luz de la anterior.
            val seed = start.light * 5 + 2
            val drift = drift(wake.value)
            ray(0f, y, above ?: light.copy(alpha = 0f), light, power, seed, drift)
            ray(y, size.height, light, light, power, seed + 1, drift)
            pulse(y, wake.value, light, dark, seed)
            core(y, 8.dp.toPx(), light, flare(wake.value), seed = seed, drift = drift)
        }.padding(start = 64.dp, end = 16.dp, top = gap, bottom = 16.dp).semantics(mergeDescendants = true) {},
    ) {
        Text(if (from == to) "$from" else "$from – $to", style = MaterialTheme.typography.titleMedium, color = light)
        Text(start.stage.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        Text(start.stage.text, Modifier.padding(top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
        val part = issues.count { read.containsKey(it) } / issues.size.coerceAtLeast(1).toFloat()
        Box(Modifier.fillMaxWidth().height(16.dp).lightBar({ part }, light, c.outlineVariant, dark))
        Text(t(R.string.events_read, done, start.events.size), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
    }
}

/** Un evento cuelga del hilo con sus portadas. Pendiente, la luz de la línea se concentra en su núcleo; leído, se apaga. */
@Composable
private fun StopCard(stop: Stop.Happens, steps: List<Step>, light: Color, lit: Boolean, list: LazyListState) {
    val nav = LocalNav.current
    val read = LocalServices.current.user.read
    val owned = LocalOwned.current
    val c = MaterialTheme.colorScheme
    val dark = isDark()
    val event = stop.event
    val main = steps.main()
    val n = main.count { read.containsKey(it.id) }
    val done = main.isNotEmpty() && n == main.size
    val mine = steps.count { it.issue != null && it.issue.id in owned }
    val wake = rememberWake(list, event.id)
    val touch = remember { MutableInteractionSource() }
    val held by touch.collectIsPressedAsState()
    // Al tocarlo, el núcleo se enciende y las portadas ceden un poco.
    val pull by animateFloatAsState(if (held) 1f else 0f, tween(if (held) 120 else 320, easing = EaseOut), label = "tirón")
    val power = if (lit) 1f else 0f
    val seed = event.ord
    Column(Modifier.fillMaxWidth()) {
        if (stop.heading) Text("${event.year}", Modifier.fillMaxWidth().drawBehind { ray(0f, size.height, light, light, power, seed + 2, drift(wake.value)) }.padding(start = 64.dp, top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall)
        Box(
            Modifier.fillMaxWidth().clickable(touch, LocalIndication.current) { nav.event(event.id) }
                .drawBehind {
                    val y = 40.dp.toPx()
                    val drift = drift(wake.value) + pull
                    ray(0f, y, light, light, power, seed, drift)
                    ray(y, size.height, light, light, power, seed + 1, drift)
                    if (done) core(y, 8.dp.toPx() * 0.5f, light, alpha = 0.6f, seed = seed)
                    else {
                        pulse(y, wake.value, light, dark, seed)
                        core(y, 8.dp.toPx() * 0.65f, light, maxOf(flare(wake.value), pull), seed = seed, drift = drift)
                    }
                }.padding(top = 8.dp, bottom = 24.dp),
        ) {
            if (done) ReadKnot(light, Modifier.padding(start = 16.dp, top = 16.dp))
            Column(Modifier.padding(start = 64.dp, end = 16.dp)) {
                Panels(
                    poster(steps), 128.dp,
                    Modifier.graphicsLayer { val z = 1f - 0.025f * pull; scaleX = z; scaleY = z; transformOrigin = TransformOrigin(0f, 0.25f) }
                        .clip(RoundedCornerShape(8.dp)).faded(done).then(if (done) Modifier else Modifier.sheen { wake.value }),
                )
                Text(event.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge)
                if (event.original != event.title) Text(event.original, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                Text(
                    listOfNotNull(
                        when { done -> t(R.string.read); n > 0 -> t(R.string.n_essentials_of, n, main.size); else -> tn(R.plurals.essentials, main.size) },
                        when { mine == 0 -> null; mine == steps.count { it.issue != null } -> t(R.string.own_all); else -> t(R.string.own_n, mine) },
                    ).joinToString(". "),
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                )
            }
        }
    }
}

/** Parada leída: ya no queda luz, solo la marca. */
@Composable
private fun ReadKnot(color: Color, modifier: Modifier) = Box(modifier.size(32.dp), contentAlignment = Alignment.Center) {
    Box(Modifier.size(24.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.background)
    }
}

/** Tu sitio en la línea: hasta aquí llega la luz. */
@Composable
private fun Here(step: Step, light: Color, list: LazyListState, key: Any) {
    val nav = LocalNav.current
    val on = if (isDark()) Color(0xFF15171E) else Color.White
    val wake = rememberWake(list, key)
    Box(
        Modifier.fillMaxWidth().drawBehind {
            val y = size.height / 2
            val x = ThreadX.toPx()
            ray(0f, y, light, light, 1f, 3, drift(wake.value))
            ray(y, size.height, light, light, 0f, 4, drift(wake.value))
            // Onda que se abre una vez cuando llega el destello.
            val at = ((wake.value - 0.3f) / 0.4f).coerceIn(0f, 1f)
            if (at > 0f && at < 1f) drawCircle(light, 8.dp.toPx() + 24.dp.toPx() * at, Offset(x, y), 1f - at, Stroke(2.dp.toPx()))
            core(y, 8.dp.toPx(), light, flare(wake.value), seed = 3, drift = drift(wake.value))
        }.padding(bottom = 16.dp, top = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier.padding(start = 64.dp, end = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(light).clickable { nav.issue(step.issue!!.id) }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(t(R.string.you_are_here), style = MaterialTheme.typography.bodyMedium, color = on)
                Text(step.title, style = MaterialTheme.typography.titleLarge, color = on)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = on)
        }
    }
}

/** El hilo acaba en lo que está saliendo ahora en USA; primero, las series que ya lees. */
@Composable
private fun Today(issues: List<Issue>, light: Color, list: LazyListState) {
    val nav = LocalNav.current
    val dark = isDark()
    val wake = rememberWake(list, "hoy")
    // El hilo termina en esta parada.
    val end = Modifier.drawBehind {
        val y = 48.dp.toPx()
        ray(0f, y, light, light, 0f, 1, drift(wake.value))
        pulse(y, wake.value, light, dark, 1)
        core(y, 8.dp.toPx(), light, flare(wake.value), seed = 1, drift = drift(wake.value))
    }
    Column(end.fillMaxWidth().padding(top = 16.dp)) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Column(Modifier.padding(start = 64.dp, end = 16.dp)) {
                Text(t(R.string.today), Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                Text(t(R.string.today_text), style = MaterialTheme.typography.bodyLarge)
            }
        }
        LazyRow(
            Modifier.testTag("novedades"),
            contentPadding = PaddingValues(start = 64.dp, end = 16.dp, top = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) { items(issues, key = { it.id }) { NewsCover(it) { nav.issue(it.id) } } }
        Box(Modifier.padding(start = 48.dp)) { Link(t(R.string.see_all), nav.news) }
    }
}

/** La tira crece con la letra del sistema. */
@Composable
private fun stripHeight() = with(LocalDensity.current) { MaterialTheme.typography.titleLarge.lineHeight.toDp() + 32.dp }

/** Atajo a cualquier año; al final, lo que sale hoy (nulo). */
@Composable
private fun YearStrip(years: List<Int?>, current: Int?, go: (Int?) -> Unit) {
    val row = rememberLazyListState()
    val c = MaterialTheme.colorScheme
    LaunchedEffect(current) { row.animateScrollToItem((years.indexOf(current) - 1).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth().background(c.background).height(stripHeight()).selectableGroup(), row, contentPadding = PaddingValues(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        items(years) { y ->
            val on = y == current
            Box(
                Modifier.fillMaxHeight().widthIn(min = 56.dp).clip(RoundedCornerShape(8.dp)).selectable(on, role = SemRole.Tab) { go(y) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    y?.toString() ?: t(R.string.today), Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) c.primary else c.background).padding(8.dp),
                    color = if (on) c.onPrimary else c.onSurfaceVariant, style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** Lo siguiente que toca leer, con el color de su portada. */
@Composable
private fun Continue(event: Event, step: Step) {
    val nav = LocalNav.current
    val issue = step.issue ?: return
    val tint = coverTint(LocalServices.current.covers.sources(issue).firstOrNull(), issue.seriesTitle)
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tint)
            .drawBehind {
                // Luz detrás de la portada, del color de la portada. Se apaga antes de llegar al texto.
                val at = Offset(72.dp.toPx(), size.height / 2)
                val far = 160.dp.toPx()
                drawRect(Brush.radialGradient(listOf(lerp(tint, Color.White, 0.55f), Color.Transparent), at, far * 0.72f))
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.35f)), far, size.width))
            }.clickable { nav.issue(issue.id) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(issue, 112.dp)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(t(R.string.continue_here), style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(step.title, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (event.title != issue.seriesTitle) Text(event.title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
        }
    }
}

@Composable
private fun AskSearch(search: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
        Text(t(R.string.ask_comic), style = MaterialTheme.typography.bodyLarge)
        Row(
            Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(32.dp)).background(c.surfaceContainerHighest)
                .clickable(role = SemRole.Button, onClick = search).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Search, null)
            Text(t(R.string.ask_hint), Modifier.weight(1f).padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
            ScanIcon()
        }
    }
}

@Composable
fun EventCard(event: Event, steps: List<Step>) {
    val nav = LocalNav.current
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clickable { nav.event(event.id) }.padding(bottom = 24.dp)) {
            Panels(poster(steps), 176.dp)
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                Text(event.title, style = MaterialTheme.typography.headlineMedium)
                if (event.original != event.title) Text(event.original, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.height(8.dp))
                Progress(steps)
            }
        }
    }
}

@Composable
fun EventScreen(id: String) {
    val nav = LocalNav.current
    val open = openUrl()
    val s = LocalServices.current
    val read = s.user.read
    val data = loadRecent("evento/$id") { sv ->
        val events = sv.catalog.events()
        val event = events.first { it.id == id }
        EventData(event, sv.catalog.steps(id), events.find { it.id == event.prev }, events.find { it.id == event.next }, event.next?.let(sv.catalog::steps).orEmpty(), sv.catalog.reading(id))
    }
    var all by rememberSaveable { mutableStateOf(false) }
    val art = data?.let { poster(it.steps) }.orEmpty()
    val tint = coverTint(art.firstOrNull()?.let(s.covers::sources)?.firstOrNull(), data?.event?.title.orEmpty())
    val list = rememberLazyListState()
    Detail(if (list.pastHeader()) data?.event?.title.orEmpty() else "", tint) { m ->
        if (data == null) return@Detail
        val (event, steps, prev, next) = data
        val main = steps.filter { it.role == Role.MAIN }
        val shown = if (all) steps else main
        LazyColumn(m.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Column(Modifier.fillMaxWidth().background(tint)) {
                    Panels(art, 224.dp)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                        Text(event.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, color = Color.White)
                        Text(if (event.original == event.title) "${event.year}" else "${event.original}, ${event.year}", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                        Text(event.summary, Modifier.padding(top = 16.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyLarge, color = Color.White)
                        Progress(steps, onTint = true)
                        val pending = main.firstOrNull { it.issue != null && !read.containsKey(it.issue.id) }
                        val begun = steps.any { it.issue != null && read.containsKey(it.issue.id) }
                        if (pending != null) HeroButton(if (begun) t(R.string.continue_with, pending.title) else t(R.string.start_with, pending.title), Modifier.fillMaxWidth().padding(top = 16.dp)) { nav.issue(pending.issue!!.id) }
                        else if (main.isNotEmpty()) Text(t(R.string.essentials_done), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium, color = Color.White)
                    }
                }
            }
            item { ContextBefore(data.reading) }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Row(Modifier.padding(top = 16.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (prev != null) Neighbour(t(R.string.previous_event), prev, Modifier.weight(1f))
                        if (next != null) Neighbour(t(R.string.next_event), next, Modifier.weight(1f))
                    }
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp)) {
                        SegmentedButton(!all, { all = false }, SegmentedButtonDefaults.itemShape(0, 2), icon = {}) { Text(t(R.string.essential_n, main.size), maxLines = 1) }
                        SegmentedButton(all, { all = true }, SegmentedButtonDefaults.itemShape(1, 2), icon = {}) { Text(t(R.string.all_n, steps.size), maxLines = 1) }
                    }
                }
            }
            itemsIndexed(shown, key = { _, st -> st.pos }) { i, step -> StepRow(step, i == 0, i == shown.lastIndex, showRole = all) }
            item { ContextAfter(data.reading) }
            item { OfflineCovers(steps) }
            item { Link(t(R.string.order_source)) { open(event.source) } }
            if (next != null) {
                item { Heading(t(R.string.next_event)) }
                item { EventCard(next, data.nextSteps) }
            }
        }
    }
}

private data class EventData(val event: Event, val steps: List<Step>, val prev: Event?, val next: Event?, val nextSteps: List<Step>, val reading: Reading)

@Composable
private fun Neighbour(label: String, event: Event, modifier: Modifier) {
    val nav = LocalNav.current
    Column(modifier.clip(RoundedCornerShape(8.dp)).clickable { nav.event(event.id) }.heightIn(min = 48.dp).padding(vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(event.title, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun StepRow(step: Step, first: Boolean, last: Boolean, showRole: Boolean) {
    val nav = LocalNav.current
    val ink = LocalInks.current
    val c = MaterialTheme.colorScheme
    val main = step.role == Role.MAIN
    val read = step.issue != null && LocalServices.current.user.read.containsKey(step.issue.id)
    val color = when (step.role) { Role.MAIN -> ink.main; Role.TIE -> ink.tie; else -> c.outline }
    // El hilo de lectura se entinta por donde ya has pasado.
    val rail = if (read) color else c.outline
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(enabled = step.issue != null) { nav.issue(step.issue!!.id) }.padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(48.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxHeight().requiredWidth(ThreadX * 2)) {
                val power = if (read) 1f else 0f
                if (!first) ray(0f, center.y, rail, rail, power, step.pos)
                if (!last) ray(center.y, size.height, rail, rail, power, step.pos + 1)
            }
            if (main) {
                // Lo imprescindible por leer es un núcleo de luz; al marcarlo destella y queda un punto quieto.
                val off by animateFloatAsState(if (read) 1f else 0f, tween(640, easing = LinearEasing), label = "apagado")
                Canvas(Modifier.fillMaxHeight().requiredWidth(ThreadX * 2)) {
                    if (off < 1f) core(center.y, 8.dp.toPx() * 0.75f, color, sin(off * PI.toFloat()), 1f - off * off, step.pos, off * 4f)
                    if (off > 0f) drawCircle(color, 8.dp.toPx() * 0.75f, center, off)
                }
            } else Box(Modifier.size(16.dp).clip(CircleShape).background(color).padding(2.dp).clip(CircleShape).background(if (read) color else c.background))
        }
        Cover(step.issue, if (main) 96.dp else 56.dp, Modifier.padding(vertical = if (main) 8.dp else 8.dp), label = step.label)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(step.title, style = if (main) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showRole) RoleTag(step.role)
                if (step.issue?.id in LocalOwned.current) OwnedTag()
            }
            val date = step.issue?.let { ymText(it.ym) } ?: t(R.string.no_record)
            if (date.isNotEmpty()) Text(date, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        if (step.issue != null) ReadToggle(step.issue)
    }
}

/** Descarga todas las portadas del evento para consultarlas sin conexión. */
@Composable
private fun OfflineCovers(steps: List<Step>) {
    val s = LocalServices.current
    val context = LocalContext.current
    var running by remember { mutableStateOf(false) }
    var saved by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    val issues = steps.mapNotNull { it.issue }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        saved = 0
        val loader = SingletonImageLoader.get(context)
        for (part in issues.chunked(4)) {
            saved += part.map { i ->
                async {
                    s.covers.sources(i).any { url ->
                        loader.execute(ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).build()) is SuccessResult
                    }
                }
            }.awaitAll().count { it }
        }
        done = true
        running = false
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
        OutlinedButton({ done = false; running = true }, enabled = !running) { Text(if (running) t(R.string.saving_covers) else t(R.string.save_covers)) }
        if (running || done) Text(
            if (done) t(R.string.saved_covers, saved, issues.size) else t(R.string.saved_n, saved, issues.size),
            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
        )
    }
}
