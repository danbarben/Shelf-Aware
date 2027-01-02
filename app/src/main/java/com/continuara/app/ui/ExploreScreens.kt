package com.continuara.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.continuara.app.R
import com.continuara.app.data.Author
import com.continuara.app.data.Period
import com.continuara.app.data.ymText
import com.continuara.app.t
import com.continuara.app.tn
import java.util.Calendar

/** «Guion, 412 números. Dibujo, 3 números». */
@Composable
fun Author.work(): String = listOf(R.string.writer to writes, R.string.artist to draws).filter { it.second > 0 }
    .map { (what, n) -> t(what) + ": " + tn(R.plurals.issues, n) }.joinToString(". ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuthorChips(authors: List<Author>) {
    val nav = LocalNav.current
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        authors.forEach { a -> SuggestionChip({ nav.author(a.id) }, { Text(a.name, style = MaterialTheme.typography.bodyLarge) }) }
    }
}

/** Quién lo escribe y quién lo dibuja. Cada nombre lleva a su obra. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Credits(credits: Pair<List<Author>, List<Author>>) {
    val nav = LocalNav.current
    val (writers, artists) = credits
    if (writers.isEmpty() && artists.isEmpty()) return
    FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, people) in listOf(R.string.wrote to writers, R.string.drew to artists)) people.take(SHOWN).forEach { a ->
            SuggestionChip({ nav.author(a.id) }, { Text(t(label, a.name), style = MaterialTheme.typography.bodyLarge) })
        }
    }
}

private const val SHOWN = 3
private const val FIRST_BOOKS = 8

private fun years(from: Int, to: Int) = if (to <= 0) "" else if (from / 100 == to / 100 || from <= 0) "${to / 100}" else "${from / 100}-${to / 100}"

/** La obra de un autor: sus tomos en España y las series USA por las que ha pasado. */
@Composable
fun AuthorScreen(id: String) {
    val nav = LocalNav.current
    var role by rememberSaveable { mutableIntStateOf(0) }
    var all by rememberSaveable { mutableStateOf(false) }
    val author = loadRecent("autor/$id") { it.catalog.author(id) }
    val books = loadRecent("autor/$id/$role/tomos") { it.catalog.signed(id, role) }
    val runs = loadRecent("autor/$id/$role/series") { it.catalog.runs(id, role) }
    Detail("") { m ->
        if (author == null) return@Detail
        LazyColumn(m.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Text(author.name, Modifier.padding(horizontal = 16.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall) }
            item { Note(author.work(), Modifier.padding(top = 8.dp)) }
            if (author.writes > 0 && author.draws > 0) item {
                Row(Modifier.padding(start = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.everything, R.string.writer, R.string.artist).forEachIndexed { i, name -> FilterChip(role == i, { role = i }, { Text(t(name)) }, colors = strong()) }
                }
            }
            if (!books.isNullOrEmpty()) {
                item { Heading(t(R.string.collected_work)) }
                item { Note(t(R.string.signed_note)) }
                items(if (all) books else books.take(FIRST_BOOKS), key = { "t" + it.edition.id }) { EditionRow(it.edition) }
                if (!all && books.size > FIRST_BOOKS) item { Link(t(R.string.see_all_n, books.size)) { all = true } }
            }
            if (!runs.isNullOrEmpty()) {
                item { Heading(t(R.string.us_series)) }
                items(runs, key = { "s" + it.series.id }) { r ->
                    val n = tn(R.plurals.issues, r.series.issues)
                    val when_ = years(r.first, r.last)
                    TextRow(r.series.title, if (when_.isEmpty()) n else t(R.string.run_years, n, when_)) { nav.series(r.series.id) }
                }
            }
        }
    }
}

/** Todo lo que se publicó en un año o en un mes, en USA y en España. */
@Composable
fun DateScreen(start: Period) {
    var year by rememberSaveable { mutableIntStateOf(start.year) }
    var month by rememberSaveable { mutableIntStateOf(start.month) }
    var spain by rememberSaveable { mutableStateOf(false) }
    val last = Calendar.getInstance().get(Calendar.YEAR) + 1
    val period = Period(year, month)
    val issues = loadRecent("fecha/${period.from}/usa") { it.catalog.issuesIn(period) }
    val editions = loadRecent("fecha/${period.from}/esp") { it.catalog.editionsIn(period) }
    Detail(t(R.string.by_date)) { m ->
        Column(m.fillMaxSize()) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ year-- }, enabled = year > Period.FIRST) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, t(R.string.year_before)) }
                Menu("$year", true, (last downTo Period.FIRST).map { y -> "$y" to { year = y } })
                IconButton({ year++ }, enabled = year < last) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, t(R.string.year_after)) }
            }
            // El mes elegido, a la vista desde el principio.
            LazyRow(state = rememberLazyListState((start.month - 1).coerceAtLeast(0)), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(13) { i -> FilterChip(month == i, { month = i }, { Text(if (i == 0) t(R.string.whole_year) else ymText(year * 100 + i).substringBefore(' ')) }, colors = strong()) }
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!spain, { spain = false }, { Text(t(R.string.us_side, issues?.size ?: "…")) }, colors = strong())
                FilterChip(spain, { spain = true }, { Text(t(R.string.es_side, editions?.size ?: "…")) }, colors = strong())
            }
            if (issues == null || editions == null) return@Column
            if (if (spain) editions.isEmpty() else issues.isEmpty()) Note(t(R.string.nothing_then), Modifier.padding(top = 16.dp))
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                if (spain) editions.groupBy { it.first }.forEach { (ym, some) ->
                    item(key = "m$ym") { Heading(if (ym % 100 == 0) "$year" else ymText(ym)) }
                    items(some, key = { it.second.id }) { EditionRow(it.second) }
                } else issues.groupBy { it.ym }.forEach { (ym, some) ->
                    item(key = "m$ym") { Heading(ymText(ym)) }
                    items(some, key = { it.id }) { IssueRow(it) }
                }
            }
        }
    }
}
