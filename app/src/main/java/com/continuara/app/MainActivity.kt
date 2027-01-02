package com.continuara.app

import android.content.Context
import androidx.compose.runtime.LaunchedEffect
import com.continuara.app.ui.NewsScreen
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.continuara.app.ui.LocalOwned
import com.continuara.app.ui.CodeScreen
import com.continuara.app.data.Edition
import com.continuara.app.data.Period
import com.continuara.app.ui.AuthorScreen
import com.continuara.app.ui.DateScreen
import com.continuara.app.data.Catalog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import com.continuara.app.ui.EaseOut
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.core.view.WindowCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.activity.compose.LocalActivity
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.continuara.app.ui.AppTheme
import com.continuara.app.ui.CollectionScreen
import com.continuara.app.ui.EditionScreen
import com.continuara.app.ui.EventScreen
import com.continuara.app.ui.IssueScreen
import com.continuara.app.ui.LocalNav
import com.continuara.app.ui.LocalServices
import com.continuara.app.ui.Nav
import com.continuara.app.ui.SearchScreen
import com.continuara.app.ui.SeriesScreen
import com.continuara.app.ui.SettingsScreen
import com.continuara.app.ui.TimelineScreen

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Languages.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val services = (application as App).services
        // Los textos del catálogo dependen del idioma: si cambia, se vuelven a leer.
        if (Texts.use(resources)) services.recent.evictAll()
        setContent {
            val dark = when (services.user.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            AppTheme(dark) { Root(services, dark) }
        }
    }
}

@Composable
fun Root(services: Services, dark: Boolean) {
    val controller = rememberNavController()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val (nav, choose) = remember(controller) {
        lateinit var scan: () -> Unit
        fun say(text: String, action: String? = null, run: () -> Unit = {}) {
            snackbar.currentSnackbarData?.dismiss()
            scope.launch { if (snackbar.showSnackbar(text, action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) run() }
        }
        fun add(edition: Edition, replace: Boolean) {
            val new = !services.user.owned.containsKey(edition.id)
            if (new) services.user.toggleOwned(edition.id)
            controller.navigate("edition/${Uri.encode(edition.id)}") { if (replace) popUpTo("code/{id}") { inclusive = true } }
            scope.launch(Dispatchers.Main) {
                val n = withContext(Dispatchers.IO) { services.catalog.contents(edition.id).size }
                say(
                    if (new) tn(R.plurals.added, n) else t(R.string.already_owned),
                    t(R.string.scan_another), scan,
                )
            }
        }
        fun code(raw: String) {
            snackbar.currentSnackbarData?.dismiss()
            val code = Catalog.barcode(raw)
            if (code == null) { say(t(R.string.bad_code)); return }
            scope.launch(Dispatchers.Main) {
                val found = withContext(Dispatchers.IO) {
                    services.user.editionOfCode(code)?.let(services.catalog::edition)?.let(::listOf) ?: services.catalog.editionsByCode(code)
                }
                found.singleOrNull()?.let { add(it, false) } ?: controller.navigate("code/$code")
            }
        }
        scan = {
            services.scanner.scan(context) { r ->
                r.onSuccess { it?.let(::code) }.onFailure { say(t(R.string.scan_failed)) }
            }
        }
        fun go(kind: String, id: String) = controller.navigate("$kind/${Uri.encode(id)}")
        Nav(
            event = { go("event", it) }, issue = { go("issue", it) }, series = { go("series", it) }, edition = { go("edition", it) },
            news = { controller.navigate("news") }, author = { go("author", it) }, date = { controller.navigate("date/${it.year * 100 + it.month}") }, scan = scan, code = ::code, back = { controller.popBackStack() },
        ) to { code: String, e: Edition ->
            // El 977 de la prensa vale para toda una serie: no identifica un tomo concreto.
            if (!code.startsWith("977")) services.user.saveCode(code, e.id)
            add(e, true)
        }
    }
    LaunchedEffect(Unit) { if ((context.applicationContext as App).autoUpdate) services.updates.daily() }
    val ownedIds = services.user.owned.keys.toSet()
    val ownedIssues by produceState(emptySet<String>(), ownedIds) { value = withContext(Dispatchers.IO) { services.catalog.issuesByEdition(ownedIds).values.flatten().toSet() } }
    fun NavBackStackEntry.id() = arguments!!.getString("id")!!
    CompositionLocalProvider(LocalServices provides services, LocalNav provides nav, LocalOwned provides ownedIssues) {
        Surface {
            // Las fichas llevan la cabecera teñida y oscura: los iconos del sistema van en blanco.
            val route = controller.currentBackStackEntryAsState().value?.destination?.route
            val window = LocalActivity.current?.window
            val view = LocalView.current
            SideEffect {
                window?.let {
                    val bars = WindowCompat.getInsetsController(it, view)
                    bars.isAppearanceLightStatusBars = !dark && route in setOf(null, "home", "series/{id}", "code/{id}", "news")
                    bars.isAppearanceLightNavigationBars = !dark
                }
            }
            NavHost(
                controller, "home",
                enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(320, easing = EaseOut)) { it / 10 } }, exitTransition = { fadeOut(tween(120)) },
                popEnterTransition = { fadeIn(tween(220)) }, popExitTransition = { fadeOut(tween(120)) + slideOutHorizontally(tween(200)) { it / 10 } },
            ) {
                composable("home") { Home() }
                composable("event/{id}") { EventScreen(it.id()) }
                composable("issue/{id}") { IssueScreen(it.id()) }
                composable("series/{id}") { SeriesScreen(it.id()) }
                composable("edition/{id}") { EditionScreen(it.id()) }
                composable("news") { NewsScreen() }
                composable("author/{id}") { AuthorScreen(it.id()) }
                composable("date/{id}") { e -> e.id().toInt().let { DateScreen(Period(it / 100, it % 100)) } }
                composable("code/{id}") { e -> val code = e.id(); CodeScreen(code) { choose(code, it) } }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { SnackbarHost(snackbar, Modifier.navigationBarsPadding().imePadding().padding(bottom = if (route == "home") 88.dp else 0.dp)) }
        }
    }
}

@Composable
private fun Home() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val holder = rememberSaveableStateHolder()
    val haze = rememberHazeState()
    Scaffold(bottomBar = { GlassBar(haze, tab) { tab = it } }) { padding ->
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            holder.SaveableStateProvider(tab) {
                when (tab) { 0 -> TimelineScreen(padding) { tab = 1 }; 1 -> SearchScreen(padding); 2 -> CollectionScreen(padding) { tab = 1 }; else -> SettingsScreen(padding) }
            }
        }
    }
}

/**
 * Barra de cristal: lo de detrás se ve desenfocado, y el tinte basta para que iconos y rótulos
 * superen 4,5:1 sobre cualquier portada, blanca o negra. Sin desenfoque (antes de Android 12) es casi opaca.
 */
@Composable
private fun GlassBar(haze: HazeState, tab: Int, select: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(32.dp)
    val glass = c.surfaceContainer
    Row(
        Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).shadow(8.dp, shape, clip = false).clip(shape)
            .hazeEffect(haze, HazeStyle(backgroundColor = c.background, tint = HazeTint(glass.copy(alpha = 0.7f)), blurRadius = 24.dp, noiseFactor = 0f, fallbackTint = HazeTint(glass.copy(alpha = 0.95f))))
            .border(1.dp, c.onSurface.copy(alpha = 0.14f), shape).fillMaxWidth().padding(8.dp).selectableGroup(),
    ) {
        GlassTab(t(R.string.tab_line), painterResource(R.drawable.ic_timeline), tab == 0) { select(0) }
        GlassTab(t(R.string.search), rememberVectorPainter(Icons.Default.Search), tab == 1) { select(1) }
        GlassTab(t(R.string.tab_collection), painterResource(R.drawable.ic_shelf), tab == 2) { select(2) }
        GlassTab(t(R.string.settings), rememberVectorPainter(Icons.Default.Settings), tab == 3) { select(3) }
    }
}

/** Icono y rótulo forman una sola pieza: comparten fondo, color y transición. */
@Composable
private fun RowScope.GlassTab(text: String, icon: Painter, on: Boolean, select: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val at by animateFloatAsState(if (on) 1f else 0f, tween(200, easing = EaseOut), label = "pestaña")
    val ink = lerp(c.onSurface, c.onPrimary, at)
    Column(
        Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(24.dp)).background(c.primary.copy(alpha = at)).selectable(on, role = Role.Tab, onClick = select),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = ink)
        // Cabe en una línea también con la letra del sistema ampliada.
        val size = with(LocalDensity.current) { minOf(12.sp.toDp(), 13.dp).toSp() }
        Text(text, color = ink, fontSize = size, lineHeight = with(LocalDensity.current) { 16.dp.toSp() }, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, softWrap = false)
    }
}
