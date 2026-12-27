package com.continuara.app.ui

import com.continuara.app.t
import com.continuara.app.tn
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.luminance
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
    data class Start(val stage: Stage, val events: List<Event>) : Stop { override val year get() = events.first().year }
    /** [heading]: es el primero de su año dentro de la etapa. */
    data class Happens(val event: Event, val heading: Boolean) : Stop { override val year get() = event.year }
}

private class Line(val events: List<Event>, val steps: Map<String, List<Step>>, val stops: List<Stop>)

private fun line(s: Services): Line {
    val events = s.catalog.events()
    val stages = s.catalog.stages()
    val stops = events.groupBy { e -> stages.last { it.ord <= e.ord } }.flatMap { (stage, own) ->
        listOf(Stop.Start(stage, own)) + own.mapIndexed { i, e -> Stop.Happens(e, i == 0 || own[i - 1].year != e.year) }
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
            val ink = if (passed) LocalInks.current.main else LocalInks.current.rail
            when (stop) {
                is Stop.Start -> StageCard(stop, steps, if (i == 0) Color.Transparent else ink, ink)
                is Stop.Happens -> Column {
                    StopCard(stop, steps[stop.event.id].orEmpty(), ink)
                    if (started?.first?.id == stop.event.id) Here(started.second)
                }
            }
        }
        if (news.isNotEmpty()) item(key = "hoy") { Today(news) }
        item { Box(Modifier.height(24.dp)) }
    }
}

/** El hilo, por detrás de cada parada. Es continuo porque cada una dibuja su tramo. */
private fun Modifier.thread(top: Color, bottom: Color = top) = drawBehind {
    val w = 8.dp.toPx()
    val x = 32.dp.toPx() - w / 2
    drawRect(top, Offset(x, 0f), Size(w, size.height / 2))
    drawRect(bottom, Offset(x, size.height / 2), Size(w, size.height / 2))
}

/** Comienzo de una etapa: qué cuenta y cuánto llevas. */
@Composable
private fun StageCard(start: Stop.Start, steps: Map<String, List<Step>>, above: Color, below: Color) {
    val read = LocalServices.current.user.read
    val c = MaterialTheme.colorScheme
    val issues = start.events.flatMap { steps[it.id].orEmpty().main() }.map { it.id }.distinct()
    val done = start.events.count { e -> steps[e.id].orEmpty().main().let { m -> m.isNotEmpty() && m.all { read.containsKey(it.id) } } }
    val (from, to) = start.events.first().year to start.events.last().year
    Column(
        Modifier.thread(above, below).padding(horizontal = 16.dp, vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainer)
            .semantics(mergeDescendants = true) {}.padding(16.dp),
    ) {
        Text(if (from == to) "$from" else "$from – $to", style = MaterialTheme.typography.titleMedium, color = c.onSurfaceVariant)
        Text(start.stage.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(start.stage.text, Modifier.padding(top = 8.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyLarge)
        LinearProgressIndicator(
            progress = { issues.count { read.containsKey(it) } / issues.size.coerceAtLeast(1).toFloat() }, modifier = Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {},
            color = LocalInks.current.main, trackColor = c.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {},
        )
        Text(t(R.string.events_read, done, start.events.size), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
    }
}

/** Un evento cuelga del hilo con sus portadas. Leído, se apaga y su parada se rellena. */
@Composable
private fun StopCard(stop: Stop.Happens, steps: List<Step>, ink: Color) {
    val nav = LocalNav.current
    val read = LocalServices.current.user.read
    val owned = LocalOwned.current
    val c = MaterialTheme.colorScheme
    val event = stop.event
    val main = steps.main()
    val n = main.count { read.containsKey(it.id) }
    val done = main.isNotEmpty() && n == main.size
    val mine = steps.count { it.issue != null && it.issue.id in owned }
    Column(Modifier.thread(ink).fillMaxWidth()) {
        if (stop.heading) Text("${event.year}", Modifier.padding(start = 64.dp, top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall)
        Box(Modifier.fillMaxWidth().clickable { nav.event(event.id) }.padding(top = 8.dp, bottom = 16.dp)) {
            // El ramal une la parada con sus portadas.
            Box(Modifier.padding(start = 32.dp, top = 8.dp).size(32.dp), contentAlignment = Alignment.Center) { Box(Modifier.fillMaxWidth().height(8.dp).background(if (done) LocalInks.current.main else ink)) }
            Knot(if (done || ink == LocalInks.current.main) LocalInks.current.main else c.outline, done, Modifier.padding(start = 16.dp, top = 8.dp))
            Column(Modifier.padding(start = 64.dp, end = 16.dp)) {
                Panels(poster(steps), 128.dp, Modifier.faded(done))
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

/** Parada del hilo: hueca si está pendiente y con una marca si está leída. */
@Composable
private fun Knot(color: Color, done: Boolean, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Box(modifier.size(32.dp).clip(CircleShape).background(c.background).padding(2.dp).border(2.dp * 2, color, CircleShape).background(if (done) color else c.background, CircleShape), contentAlignment = Alignment.Center) {
        if (done) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = c.background)
    }
}

/** Tu sitio en la línea: hasta aquí llega la tinta. */
@Composable
private fun Here(step: Step) {
    val nav = LocalNav.current
    val ink = LocalInks.current
    val on = if (ink.main.luminance() > 0.3f) Color(0xFF15171E) else Color.White
    Box(Modifier.thread(ink.main, ink.rail).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.padding(start = 16.dp).size(32.dp).clip(CircleShape).background(ink.main).padding(8.dp).background(on, CircleShape))
        Row(
            Modifier.padding(start = 64.dp, end = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(ink.main).clickable { nav.issue(step.issue!!.id) }.padding(16.dp),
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
private fun Today(issues: List<Issue>) {
    val nav = LocalNav.current
    val rail = LocalInks.current.rail
    // El hilo termina en esta parada.
    val end = Modifier.drawBehind { drawRect(rail, Offset(32.dp.toPx() - 8.dp.toPx() / 2, 0f), Size(8.dp.toPx(), 40.dp.toPx())) }
    Column(end.fillMaxWidth().padding(top = 16.dp)) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Knot(MaterialTheme.colorScheme.outline, false, Modifier.padding(start = 16.dp, top = 8.dp))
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
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tint).clickable { nav.issue(issue.id) }.padding(16.dp),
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
    val rail = if (read) color else ink.rail
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(enabled = step.issue != null) { nav.issue(step.issue!!.id) }.padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(48.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxHeight()) {
                Box(Modifier.width(2.dp).weight(1f).background(if (first) c.background else rail))
                Box(Modifier.width(2.dp).weight(1f).background(if (last) c.background else rail))
            }
            Box(Modifier.size(if (main) 24.dp else 16.dp).clip(CircleShape).background(color).padding(2.dp).clip(CircleShape).background(if (read) color else c.background))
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
