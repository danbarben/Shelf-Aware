package com.continuara.app.ui

import com.continuara.app.R
import com.continuara.app.Texts
import com.continuara.app.t
import com.continuara.app.tn
import com.continuara.app.data.Reading
import com.continuara.app.data.Updates
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import com.continuara.app.data.SynopsisRepo
import com.continuara.app.data.Synopsis
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch
import com.continuara.app.data.Author
import com.continuara.app.data.Edition
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.continuara.app.data.Issue
import com.continuara.app.data.Membership
import com.continuara.app.data.Role
import com.continuara.app.data.Step
import com.continuara.app.data.ymText

private class Sequence(val issues: List<Issue>, val start: Int)
private class IssueInfo(val credits: Pair<List<Author>, List<Author>>, val issue: Issue, val series: List<Issue>, val events: List<Membership>, val editions: List<Edition>, val reading: Reading)

/** Ficha de un número. Deslizando la portada se avanza por el orden del evento o, si no hay, por la serie. */
@Composable
fun IssueScreen(id: String) {
    val sequence = loadRecent("seq/$id") { s ->
        val issue = s.catalog.issue(id) ?: return@loadRecent null
        val event = s.catalog.memberships(id).firstOrNull()?.event
        val all = (if (event != null) s.catalog.steps(event.id).mapNotNull { it.issue } else s.catalog.issuesOfSeries(issue.seriesId)).distinctBy { it.id }
        Sequence(all, all.indexOfFirst { it.id == id }.coerceAtLeast(0))
    }
    if (sequence == null) Detail("") {} else IssuePager(sequence)
}

@Composable
private fun IssuePager(sequence: Sequence) {
    val nav = LocalNav.current
    val open = openUrl()
    val s = LocalServices.current
    val user = s.user
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(sequence.start) { sequence.issues.size }
    val issue = sequence.issues[pager.currentPage]
    val info = loadRecent("info/${issue.id}") { sv -> IssueInfo(sv.catalog.credits(listOf(issue.id)), issue, sv.catalog.issuesOfSeries(issue.seriesId), sv.catalog.memberships(issue.id), sv.catalog.editionsOf(issue.id), sv.catalog.reading(listOf(issue))) }
    val tint = coverTint(s.covers.sources(issue).firstOrNull(), issue.seriesTitle)
    val list = rememberLazyListState()
    Detail(if (list.pastHeader()) issue.title else "", tint) { m ->
        LazyColumn(m.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "portada") {
                Column(Modifier.fillMaxWidth().background(tint).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val width = 192.dp
                        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = (maxWidth - width) / 2), pageSpacing = 16.dp, beyondViewportPageCount = 1, key = { sequence.issues[it].id }) { page ->
                            val one = sequence.issues[page]
                            val current = page == pager.currentPage
                            Box(
                                Modifier.graphicsLayer {
                                    val off = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
                                    val scale = 1f - 0.16f * off
                                    scaleX = scale; scaleY = scale; alpha = 1f - 0.35f * off
                                }.then(
                                    if (current) Modifier
                                    else Modifier.clickable(onClickLabel = if (page < pager.currentPage) t(R.string.go_previous) else t(R.string.go_next)) { scope.launch { pager.animateScrollToPage(page) } },
                                ),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                Cover(one, width, Modifier.padding(vertical = 8.dp), onTint = true)
                            }
                        }
                    }
                    Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(issue.title, Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge, color = Color.White, textAlign = TextAlign.Center)
                        val vol = if (issue.vol > 0) t(R.string.volume_n, issue.vol) else ""
                        val date = if (issue.ym > 0) t(R.string.us_cover_date, ymText(issue.ym)) else if (issue.seriesYear > 0) t(R.string.series_of, issue.seriesYear) else ""
                        Text(listOf(vol, date).filter { it.isNotEmpty() }.joinToString(", "), Modifier, style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center)
                        info?.takeIf { it.issue.id == issue.id }?.editions?.firstOrNull { user.owned.containsKey(it.id) }?.let { mine ->
                            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OwnedTag()
                                Text(mine.name, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        val read = user.read.containsKey(issue.id)
                        HeroButton(if (read) t(R.string.mark_unread) else t(R.string.mark_read), Modifier.padding(top = 16.dp), quiet = read) {
                            if (!read) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            user.toggleRead(issue.id)
                        }
                    }
                }
            }
            // Al deslizar, la ficha anterior no se muestra bajo la portada nueva.
            if (info == null || info.issue.id != issue.id) return@LazyColumn
            item(key = "autores") { Credits(info.credits) }
            item(key = "sinopsis") { SynopsisBlock(issue) }
            if (issue.usaCover == null && !user.covers.containsKey(issue.id)) item { Note(t(R.string.spanish_cover), Modifier.padding(top = 8.dp)) }
            item(key = "contexto") { ContextBefore(info.reading) }
            items(info.events, key = { it.event.id }) { EventContext(it) }
            item(key = "despues") { ContextAfter(info.reading) }

            val (books, floppies) = info.editions.partition { it.book }
            item { Heading(when (books.size) { 0 -> t(R.string.not_collected); else -> tn(R.plurals.collected_in, books.size) }) }
            if (books.isNotEmpty()) item(key = "estante") { Shelf(books) }

            item { Heading(t(R.string.in_series)) }
            item {
                val at = info.series.indexOfFirst { it.id == issue.id }
                Column {
                    val before = info.series.getOrNull(at - 1)
                    val after = info.series.getOrNull(at + 1)
                    if (before == null && after == null && at >= 0) Note(t(R.string.only_issue))
                    before?.let { Direction(t(R.string.before), it) }
                    after?.let { Direction(t(R.string.after), it) }
                    Link(t(R.string.see_series, info.series.size)) { nav.series(issue.seriesId) }
                }
            }
            if (floppies.isNotEmpty()) {
                item { Heading(t(R.string.other_editions)) }
                items(floppies, key = { it.id }) { EditionRow(it) }
            }
            user.covers[issue.id]?.page?.takeIf { it.startsWith("http") }?.let { page ->
                item { Link(t(R.string.see_cv)) { open(page) } }
            }
        }
    }
}

/** Los tomos que incluyen el número, de frente, como en la tienda. */
@Composable
private fun Shelf(books: List<Edition>) {
    val nav = LocalNav.current
    val user = LocalServices.current.user
    LazyRow(Modifier.testTag("estante"), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        items(books, key = { it.id }) { e ->
            Column(Modifier.width(128.dp)) {
                Column(Modifier.clickable { nav.edition(e.id) }) {
                    EditionCover(e, 128.dp)
                    Text(e.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, minLines = 2, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (e.date.isNotEmpty()) Text(e.date, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OwnedToggle(e, user.owned.containsKey(e.id))
            }
        }
    }
}

@Composable
private fun EventContext(m: Membership) {
    val nav = LocalNav.current
    Column {
        Heading(t(R.string.part_of, m.event.title))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoleTag(m.step.role)
            Text(t(R.string.reading_n, m.step.pos, m.total), style = MaterialTheme.typography.labelMedium)
        }
        m.before?.let { Direction(t(R.string.read_before), it) }
        m.after?.let { Direction(t(R.string.read_after), it) }
        Link(t(R.string.see_order)) { nav.event(m.event.id) }
    }
}

@Composable
private fun Direction(label: String, step: Step) {
    if (step.issue != null) Direction(label, step.issue, step.role)
    else Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(null, 64.dp, label = step.label)
        Column(Modifier.padding(start = 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(step.label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun Direction(label: String, issue: Issue, role: Role? = null) {
    val nav = LocalNav.current
    Row(
        Modifier.fillMaxWidth().clickable { nav.issue(issue.id) }.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(issue, 64.dp)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(issue.title, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (role != null) RoleTag(role)
                if (issue.id in LocalOwned.current) OwnedTag()
            }
        }
        ReadToggle(issue)
    }
}

@Composable
fun SeriesScreen(id: String) {
    val nav = LocalNav.current
    val user = LocalServices.current.user
    val data = loadRecent("serie/$id") { s -> s.catalog.series(id) to s.catalog.issuesOfSeries(id) }
    Detail(data?.first?.label.orEmpty()) { m ->
        val issues = data?.second ?: return@Detail
        LazyVerticalGrid(
            GridCells.Adaptive(96.dp), m.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    t(R.string.n_of_m_series, issues.count { user.read.containsKey(it.id) }, issues.size) + "." + if (issues.any { it.seriesId.startsWith("w:") }) "" else " " + t(R.string.series_gaps),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(issues, key = { it.id }) { i ->
                Column(Modifier.clickable { nav.issue(i.id) }) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Cover(i, 96.dp)
                    }
                    Text(if (i.number.isEmpty()) t(R.string.one_shot) else "#${i.number}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                    Text(
                        ymText(i.ym),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
fun EditionScreen(id: String) {
    val open = openUrl()
    val user = LocalServices.current.user
    val data = loadRecent("tomo/$id") { s -> s.catalog.edition(id)?.let { e -> s.catalog.contents(id).let { Triple(e, it, s.catalog.reading(it)) } } }
    val credits = loadRecent("firmas/$id") { s -> s.catalog.credits(s.catalog.contents(id).map { it.id }) }
    val edition = data?.first
    val tint = coverTint(edition?.cover, edition?.line.orEmpty())
    val list = rememberLazyListState()
    Detail(if (list.pastHeader()) edition?.name.orEmpty() else "", tint) { m ->
        if (edition == null) return@Detail
        val issues = data.second
        LazyColumn(m.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.fillMaxWidth().background(tint).padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EditionCover(edition, 192.dp, Modifier.padding(vertical = 8.dp), read = issues.isNotEmpty() && issues.all { user.read.containsKey(it.id) }, onTint = true)
                    Text(
                        edition.title.ifEmpty { edition.name }, Modifier.padding(top = 16.dp).semantics { heading() }, color = Color.White, textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.headlineLarge, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(if (edition.title.isEmpty()) "" else edition.name, edition.publisher, edition.date).filter { it.isNotEmpty() }.joinToString(", "),
                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = Color.White, textAlign = TextAlign.Center,
                    )
                    val owned = user.owned.containsKey(id)
                    HeroButton(if (owned) t(R.string.remove_mine) else t(R.string.add_mine), Modifier.padding(top = 16.dp), quiet = owned) { user.toggleOwned(id) }
                    val left = issues.map { it.id }.filter { !user.read.containsKey(it) }
                    if (issues.isNotEmpty()) {
                        if (left.isEmpty()) Text(t(R.string.read_all) + ".", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyLarge, color = Color.White)
                        else HeroButton(t(R.string.mark_all), Modifier.padding(top = 8.dp), quiet = true) { user.readAll(left) }
                    }
                }
            }
            credits?.let { item(key = "autores") { Credits(it) } }
            if (issues.isNotEmpty()) item(key = "contexto") { ContextBefore(data.third, neighbours = true) }
            item { Heading(t(R.string.contains)) }
            items(issues, key = { it.id }) { IssueRow(it) }
            item(key = "despues") { ContextAfter(data.third, neighbours = true) }
            item { Note(t(R.string.contents_gaps)) }
            item { Link(if ("panini.es" in edition.url) t(R.string.at_panini) else t(R.string.at_um)) { open(edition.url) } }
        }
    }
}

/** De qué va el número, sin contar el final salvo que el lector lo pida. */
@Composable
private fun SynopsisBlock(issue: Issue) {
    val repo = LocalServices.current.synopses
    val open = openUrl()
    var retry by remember(issue.id) { mutableIntStateOf(0) }
    var all by rememberSaveable(issue.id) { mutableStateOf(false) }
    val result = produceState<SynopsisRepo.Result?>(null, issue.id, retry) { value = null; value = repo.get(issue) }.value
    Column(Modifier.fillMaxWidth()) {
        Heading(t(R.string.about))
        when (result) {
            null -> Note(t(R.string.syn_loading))
            SynopsisRepo.Result.None -> Note(t(R.string.syn_none))
            SynopsisRepo.Result.Offline -> { Note(t(R.string.syn_offline)); Link(t(R.string.retry)) { retry++ } }
            is SynopsisRepo.Result.Found -> {
                val s = result.synopsis
                val brief = remember(s) { s.brief() }
                Text(if (all) s.text else brief, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyLarge)
                if (brief.length < s.text.length) Link(if (all) t(R.string.syn_less) else t(R.string.syn_more)) { all = !all }
                when {
                    Texts.english -> if (s.kind == Synopsis.Kind.SITE) Note(t(R.string.syn_spanish), Modifier.padding(top = 8.dp))
                    s.kind.english -> Note(t(R.string.syn_english), Modifier.padding(top = 8.dp))
                    s.kind == Synopsis.Kind.PRESS || s.kind == Synopsis.Kind.PLOT -> Note(t(R.string.syn_auto), Modifier.padding(top = 8.dp))
                }
                if (s.url.isNotEmpty()) Link(if ("fandom" in s.url) t(R.string.syn_source) else t(R.string.at_um)) { open(s.url) }
            }
        }
    }
}

/** Lo último publicado en USA, por mes de portada. */
@Composable
fun NewsScreen() {
    val s = LocalServices.current
    val nav = LocalNav.current
    val months = load(s.updates.revision) { it.catalog.news(it.updates.month(-1), it.updates.month(Updates.AHEAD)).groupBy { i -> i.ym } }
    Detail(t(R.string.news_us)) { m ->
        LazyVerticalGrid(
            GridCells.Adaptive(96.dp), m.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(t(R.string.news_dates), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            months?.forEach { (ym, issues) ->
                item(key = "m$ym", span = { GridItemSpan(maxLineSpan) }) {
                    Text(if (ym > s.updates.month(Updates.ON_SALE)) t(R.string.news_soon, ymText(ym)) else t(R.string.news_month, ymText(ym)), Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                items(issues, key = { it.id }) { NewsCover(it) { nav.issue(it.id) } }
            }
        }
    }
}

@Composable
fun NewsCover(issue: Issue, open: () -> Unit) {
    Column(Modifier.width(96.dp).clickable(onClick = open)) {
        Cover(issue, 96.dp)
        Text(issue.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
