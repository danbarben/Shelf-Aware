package com.continuara.app.ui

import com.continuara.app.Texts
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import com.continuara.app.Languages
import com.continuara.app.t
import com.continuara.app.tn
import com.continuara.app.data.Edition
import com.continuara.app.data.Period
import com.continuara.app.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.SuggestionChip
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.continuara.app.data.Catalog
import com.continuara.app.data.CvError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LINES = listOf("Marvel Saga", "Marvel Premiere", "Marvel Omnibus", "Marvel Must-Have", "Marvel Deluxe", "Marvel Integral", "Marvel Héroes", "100% Marvel", "Biblioteca Marvel")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(padding: PaddingValues, initial: String = "") {
    val s = LocalServices.current
    val nav = LocalNav.current
    var text by rememberSaveable { mutableStateOf(initial) }
    var results by remember { mutableStateOf<Catalog.Results?>(null) }
    LaunchedEffect(text) {
        if (text.isBlank()) { results = null; return@LaunchedEffect }
        delay(200)
        results = withContext(Dispatchers.IO) { s.catalog.search(text) }
    }
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).consumeWindowInsets(padding).imePadding()) {
        Text(t(R.string.search), Modifier.padding(start = 16.dp, top = 24.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall)
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true,
            label = { Text(t(R.string.search_hint)) }, leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (text.isNotEmpty()) IconButton({ text = "" }) { Icon(Icons.Default.Clear, t(R.string.clear)) } else ScanIcon() },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )
        val code = Catalog.barcode(text)
        if (code != null) Button({ nav.code(code) }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Text(t(R.string.add_isbn)) }
        val r = results
        val top = load { it.catalog.topAuthors() }.orEmpty()
        if (r == null) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp + padding.calculateBottomPadding())) {
                item { Note(t(R.string.search_help)) }
                item { Heading(t(R.string.by_date)) }
                item { Link(t(R.string.pick_date)) { nav.date(Period(java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))) } }
                item { Heading(t(R.string.by_author)) }
                item { AuthorChips(top) }
                item { Heading(t(R.string.spanish_lines)) }
                item {
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LINES.forEach { SuggestionChip({ text = it }, { Text(it, style = MaterialTheme.typography.bodyLarge) }) }
                    }
                }
            }
        } else if (r.isEmpty) {
            if (code == null)
            Note(t(R.string.nothing_search, text))
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp + padding.calculateBottomPadding())) {
            r.period?.let { p -> item { TextRow(t(R.string.published_in, p.text), t(R.string.published_sub)) { nav.date(p) } } }
            if (r.authors.isNotEmpty()) {
                item { Heading(t(R.string.authors)) }
                items(r.authors, key = { "a" + it.id }) { TextRow(it.name, it.work()) { nav.author(it.id) } }
            }
            if (r.events.isNotEmpty()) {
                item { Heading(t(R.string.events)) }
                items(r.events, key = { "v" + it.id }) { TextRow(it.title, "${it.original}, ${it.year}") { nav.event(it.id) } }
            }
            if (r.issues.isNotEmpty()) {
                item { Heading(t(R.string.us_issues)) }
                items(r.issues, key = { "i" + it.id }) { IssueRow(it) }
            }
            if (r.editions.isNotEmpty()) {
                item { Heading(t(R.string.spanish_editions)) }
                items(r.editions, key = { "e" + it.id }) { EditionRow(it) }
            }
            if (r.series.isNotEmpty()) {
                item { Heading(t(R.string.us_series)) }
                items(r.series, key = { "s" + it.id }) { TextRow(it.label, tn(R.plurals.issues, it.issues)) { nav.series(it.id) } }
            }
        }
    }
}

/** Abre el lector de códigos de barras. */
@Composable
fun ScanIcon() {
    val nav = LocalNav.current
    IconButton(nav.scan) { Icon(painterResource(R.drawable.ic_scan), t(R.string.scan_code)) }
}

/** Código que no identifica un único tomo: se elige de los posibles o se busca, y la app lo recuerda. */
@Composable
fun CodeScreen(code: String, choose: (Edition) -> Unit) {
    val s = LocalServices.current
    var text by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Edition>?>(null) }
    val known = load(code) { it.catalog.editionsByCode(code) }
    LaunchedEffect(text) {
        if (text.isBlank()) { found = null; return@LaunchedEffect }
        delay(200)
        found = withContext(Dispatchers.IO) { s.catalog.search(text).editions }
    }
    Detail(t(R.string.which_volume)) { m ->
        if (known == null) return@Detail
        Column(m.fillMaxSize().imePadding()) {
            Note(
                if (known.isNotEmpty()) t(R.string.code_shared, code)
                else if (code.startsWith("97")) t(R.string.code_unknown, code)
                else t(R.string.code_other, code),
            )
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true,
                label = { Text(t(R.string.title_or_number)) }, leadingIcon = { Icon(Icons.Default.Search, null) },
            )
            val shown = found ?: known
            if (found?.isEmpty() == true) Note(t(R.string.nothing, text))
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(shown, key = { it.id }) { EditionRow(it, onClick = { choose(it) }) }
            }
        }
    }
}

@Composable
fun TextRow(title: String, sub: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Una opción entre varias, a lo ancho, para que quepa con cualquier tamaño de letra. */
@Composable
private fun Choice(options: List<String>, chosen: Int, choose: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        options.forEachIndexed { i, text ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(i == chosen, role = Role.RadioButton) { choose(i) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(i == chosen, null)
                Text(text, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

private fun ago(at: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, java.util.Locale.forLanguageTag(t(R.string.lang))).format(at)

@Composable
fun SettingsScreen(padding: PaddingValues) {
    val s = LocalServices.current
    val open = openUrl()
    val scope = rememberCoroutineScope()
    var key by rememberSaveable { mutableStateOf(s.user.apiKey) }
    var message by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp + padding.calculateBottomPadding())) {
            Text(t(R.string.settings), Modifier.padding(start = 16.dp, top = 24.dp).semantics { heading() }, style = MaterialTheme.typography.displaySmall)
            Heading(t(R.string.appearance))
            Choice(listOf(t(R.string.theme_system), t(R.string.theme_light), t(R.string.theme_dark)), s.user.theme) { s.user.updateTheme(it) }
            Heading(t(R.string.language))
            val context = LocalContext.current
            Choice(listOf(t(R.string.theme_system), "Español", "English"), Languages.TAGS.indexOf(Languages.current(context)).coerceAtLeast(0)) { Languages.choose(context, Languages.TAGS[it]) }
            Heading(t(R.string.updates))
            val u = s.updates
            Note(
                when {
                    u.busy -> t(R.string.updating)
                    u.failed -> t(R.string.update_failed)
                    u.last > 0 -> t(R.string.update_last, ago(u.last))
                    else -> t(R.string.update_auto)
                },
            )
            val day = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, java.util.Locale(if (Texts.english) "en" else "es")).format(java.util.Date(s.catalog.build.built * 60_000L))
            Note(if (s.weekly.waiting) t(R.string.update_waiting) else t(R.string.update_weekly, day), Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
            Button({ scope.launch { u.sync() } }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), enabled = !u.busy) { Text(t(R.string.update_now)) }
            Heading(t(R.string.covers))
            Note(t(R.string.covers_info))
            Heading(t(R.string.more_covers))
            Note(t(R.string.cv_info))
            Link(t(R.string.cv_open)) { open("https://comicvine.gamespot.com/api/") }
            OutlinedTextField(
                key, { key = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                singleLine = true, label = { Text(t(R.string.cv_key)) },
            )
            Button({
                busy = true
                scope.launch {
                    val clean = key.trim()
                    val error = if (clean.isEmpty()) null else s.covers.checkKey(clean)
                    // Sin red no se puede comprobar, pero la clave se conserva.
                    if (error == null || error.kind != CvError.Kind.KEY) { s.user.updateKey(clean); s.covers.keyChanged() }
                    message = when {
                        clean.isEmpty() -> t(R.string.cv_cleared)
                        error == null -> t(R.string.cv_saved)
                        error.kind == CvError.Kind.KEY -> t(R.string.cv_bad)
                        else -> t(R.string.cv_unchecked, error.message)
                    }
                    busy = false
                }
            }, Modifier.padding(horizontal = 16.dp), enabled = !busy) { Text(if (busy) t(R.string.cv_checking) else t(R.string.cv_save)) }
            if (message.isNotEmpty()) Note(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            s.covers.problem?.let { Note(t(R.string.cv_last, it.message)) }

            Heading(t(R.string.sources))
            Note(t(R.string.sources_info))
            Link("Marvel Database") { open("https://marvel.fandom.com/") }
            Link("Universo Marvel") { open("https://fichas.universomarvel.com/indicecorrespondenciasusa.html") }
            Link("Comic Book Treasury") { open("https://www.comicbooktreasury.com/") }
            Link("Comic Vine") { open("https://comicvine.gamespot.com/") }
            Note(t(R.string.disclaimer))
    }
}
