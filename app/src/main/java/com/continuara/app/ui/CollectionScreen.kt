package com.continuara.app.ui

import com.continuara.app.t
import com.continuara.app.tn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.continuara.app.R
import com.continuara.app.data.Catalog
import com.continuara.app.data.Edition
import com.continuara.app.data.Issue

private enum class Stage { NEW, HALF, DONE;
    val label get() = when (this) { NEW -> t(R.string.stage_new); HALF -> t(R.string.stage_half); DONE -> t(R.string.stage_done) }
}

/** [ym]: cuándo salió en USA lo primero que incluye; ordena la estantería por la cronología Marvel. */
private class Tome(val edition: Edition, val issues: List<Issue>, val ym: Int) {
    val words = Catalog.key("${edition.name} ${edition.title} ${issues.map { it.seriesTitle }.distinct().joinToString(" ")}")
}

@Composable
fun CollectionScreen(padding: PaddingValues, search: () -> Unit) {
    val user = LocalServices.current.user
    val ids = user.owned.keys.toSet()
    val nav = LocalNav.current
    val tomes = load(ids) { s -> s.catalog.editions(ids).map { e -> s.catalog.contents(e.id).let { Tome(e, it, s.catalog.published(it)) } } }
    var text by rememberSaveable { mutableStateOf("") }
    var line by rememberSaveable { mutableStateOf<String?>(null) }
    var progress by rememberSaveable { mutableStateOf<Stage?>(null) }
    var byDate by rememberSaveable { mutableStateOf(false) }

    fun Tome.read() = issues.count { user.read.containsKey(it.id) }
    fun Tome.progress() = when (read()) { 0 -> Stage.NEW; issues.size -> Stage.DONE; else -> Stage.HALF }
    val all = tomes.orEmpty()
    // Si se quita el último tomo de la colección elegida, el filtro deja de tener sentido.
    val chosen = line?.takeIf { l -> all.any { it.edition.line == l } }
    val words = Catalog.key(text).split(' ').filter { it.isNotEmpty() }
    val found = all.filter { t -> (chosen == null || t.edition.line == chosen) && words.all { " ${t.words}".contains(" $it") } }
    val shown = found.filter { progress == null || it.progress() == progress }
    val filtered = chosen != null || words.isNotEmpty() || progress != null
    val clear = { text = ""; line = null; progress = null }
    val grid = rememberLazyGridState()
    // Al cambiar de filtro se vuelve al principio de los resultados.
    var last by remember { mutableStateOf(listOf(chosen, progress, byDate)) }
    LaunchedEffect(chosen, progress, byDate) {
        val now = listOf(chosen, progress, byDate)
        if (now != last) { last = now; if (grid.firstVisibleItemIndex > 1) grid.scrollToItem(1) }
    }

    val chips = rememberScrollState()
    val filters = @Composable {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).horizontalScroll(chips),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (filtered) IconButton(clear) { Icon(Icons.Default.Clear, t(R.string.clear_filters)) }
            Menu(chosen ?: t(R.string.tab_collection), chosen != null, listOf<Pair<String, () -> Unit>>(t(R.string.all_collections) to { line = null }) +
                all.groupBy { it.edition.line }.map { (l, t) -> "$l (${t.size})" to { line = l } })
            Stage.entries.forEach { p ->
                FilterChip(progress == p, { progress = if (progress == p) null else p }, { Text("${p.label} (${found.count { it.progress() == p }})") }, colors = strong())
            }
            Menu(if (byDate) t(R.string.order_timeline) else t(R.string.order_collection), false, listOf(t(R.string.by_collection) to { byDate = false }, t(R.string.by_timeline) to { byDate = true }))
        }
    }
    // Al bajar, los filtros se quedan arriba.
    val pinned by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 } }

    Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()).padding(horizontal = 16.dp)) {
        LazyVerticalGrid(
            GridCells.Adaptive(96.dp), Modifier.fillMaxSize(), grid,
            contentPadding = PaddingValues(bottom = 24.dp + padding.calculateBottomPadding()),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "cabecera", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(top = 24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t(R.string.my_collection), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.displaySmall)
                        if (ids.isNotEmpty()) ScanIcon()
                    }
                    Text(
                        if (ids.isEmpty()) t(R.string.collection_empty)
                        else if (tomes == null) ""
                        else all.flatMap { it.issues }.map { it.id }.toSet().let { issues ->
                            tn(R.plurals.editions_with, ids.size, issues.size, issues.count { !user.read.containsKey(it) })
                        },
                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (ids.isEmpty()) FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(nav.scan) { Icon(painterResource(R.drawable.ic_scan), null, Modifier.padding(end = 8.dp)); Text(t(R.string.scan_volume)) }
                        OutlinedButton(search) { Text(t(R.string.search)) }
                    }
                    if (all.isNotEmpty()) OutlinedTextField(
                        text, { text = it }, Modifier.fillMaxWidth().padding(top = 16.dp), singleLine = true,
                        label = { Text(t(R.string.title_or_series), maxLines = 1) }, leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = { if (text.isNotEmpty()) IconButton({ text = "" }) { Icon(Icons.Default.Clear, t(R.string.clear)) } },
                    )
                }
            }
            if (all.isEmpty()) return@LazyVerticalGrid
            item(key = "filtros", span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.heightIn(min = 48.dp)) { if (!pinned) filters() } }
            if (shown.isEmpty()) item(key = "nada", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(t(R.string.no_match_mine), style = MaterialTheme.typography.bodyLarge)
                    OutlinedButton(clear, Modifier.padding(top = 8.dp)) { Text(t(R.string.clear_filters)) }
                }
            }
            val groups = if (byDate) mapOf(t(R.string.oldest_first) to shown.sortedBy { it.ym }) else shown.groupBy { it.edition.line }
            groups.forEach { (name, group) ->
                item(key = "g$name", span = { GridItemSpan(maxLineSpan) }) {
                    if (byDate) Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Text("$name (${group.size})", Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                items(group, key = { it.edition.id }) { t ->
                    val e = t.edition
                    val done = t.read()
                    Column(Modifier.clickable { nav.edition(e.id) }) {
                        EditionCover(e, 96.dp, read = t.issues.isNotEmpty() && done == t.issues.size)
                        Text((if (byDate) e.name else e.name.removePrefix(name).trim(' ', ':')).ifEmpty { e.name }, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (byDate && t.ym > 0) Text("USA, ${t.ym / 100}", style = MaterialTheme.typography.bodyMedium)
                        if (e.title.isNotEmpty()) Text(e.title, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        if (t.issues.isNotEmpty()) Text(if (done == t.issues.size) t(R.string.read) else t(R.string.n_of_m_read, done, t.issues.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (pinned && all.isNotEmpty()) filters()
    }
}

/** El filtro activo se ve de un vistazo, igual que la pestaña elegida. */
@Composable
private fun strong() = MaterialTheme.colorScheme.let {
    FilterChipDefaults.filterChipColors(selectedContainerColor = it.primary, selectedLabelColor = it.onPrimary, selectedTrailingIconColor = it.onPrimary)
}

@Composable
private fun Menu(label: String, on: Boolean, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(on, { open = true }, { Text(label) }, trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }, colors = strong())
        DropdownMenu(open, { open = false }) {
            options.forEach { (name, choose) -> DropdownMenuItem({ Text(name) }, { choose(); open = false }) }
        }
    }
}
