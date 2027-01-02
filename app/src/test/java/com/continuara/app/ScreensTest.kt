package com.continuara.app


import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasScrollAction
import com.continuara.app.data.Scanner
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import com.continuara.app.data.Translator
import com.continuara.app.data.Wiki
import okhttp3.OkHttpClient
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.imageDecoderEnabled
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Recorre la app de verdad (actividad, navegación y catálogo real) y guarda capturas. */
@OptIn(ExperimentalTestApi::class, coil3.annotation.DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w393dp-h852dp-xhdpi", application = TestApp::class)
abstract class Screens {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    protected val real = System.getenv("PORTADAS") == "1"

    @Before fun images() {
        val context = ApplicationProvider.getApplicationContext<App>()
        val loader = context.newImageLoader(context).newBuilder().eventListenerFactory { if (!real) coil3.EventListener.NONE else object : coil3.EventListener() {
            override fun onError(request: coil3.request.ImageRequest, result: coil3.request.ErrorResult) = println("PORTADA ${request.data} ${result.throwable}")
            override fun onSuccess(request: coil3.request.ImageRequest, result: coil3.request.SuccessResult) = println("PORTADA OK ${request.data}")
        } }
        // Robolectric aborta si decodifica imágenes en un hilo secundario.
        SingletonImageLoader.setUnsafe((if (real) loader.imageDecoderEnabled(false).decoderCoroutineContext(Dispatchers.Main) else loader.networkCachePolicy(CachePolicy.DISABLED)).build())
    }

    protected fun shot(name: String) {
        // Con PORTADAS=1 espera a que lleguen las imágenes reales; sin red valen las cubiertas tipográficas.
        if (real) repeat(30) { Thread.sleep(100); rule.waitForIdle() }
        rule.onRoot().captureRoboImage("build/shots/$name.png")
        accessible(name)
    }
    /** Todo lo que se pulsa mide al menos 48 dp y dice qué es. Lo recortado por el borde de una lista no cuenta. */
    protected fun accessible(name: String) {
        val min = 48 * rule.density.density - 1
        for (n in rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
            val box = n.touchBoundsInRoot
            val words = n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + listOfNotNull(n.config.getOrNull(SemanticsProperties.EditableText)?.text)
            assertTrue("$name: control sin nombre en $box", words.any { it.isNotBlank() } || n.config.contains(SemanticsProperties.EditableText))
            val clipped = n.size.height > n.boundsInRoot.height + 1 || n.size.width > n.boundsInRoot.width + 1
            if (!clipped) assertTrue("$name: «$words» mide ${box.width} × ${box.height} px", box.width >= min && box.height >= min)
        }
    }

    protected fun wait(text: String) = rule.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)
    protected fun tap(text: String) = rule.onAllNodes(hasText(text)).onFirst().performClick()

    protected fun list() = rule.onAllNodes(hasScrollToNodeAction()).onFirst()
    /** Baja hasta un texto de la ficha. */
    protected fun see(text: String) = list().performScrollToNode(hasText(text, substring = true))
    protected fun top() = list().performScrollToIndex(0)
    protected fun back() { rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }

    protected fun journey(suffix: String) {
        wait("Vengadores Desunidos"); wait("¿Qué cómic tienes entre manos?"); shot("1-cronologia$suffix")
        list().performScrollToNode(hasText("Civil War")); shot("1b-cronologia$suffix")
        tap("Civil War"); wait("Empezar por Civil War #1"); shot("2-evento$suffix")
        see("Todo ("); rule.onNodeWithText("Todo (", substring = true).performClick(); rule.waitForIdle()
        list().performScrollToNode(hasText("Civil War #2")); shot("3-evento-todo$suffix")
        tap("Civil War #2"); wait("De qué va"); wait("El registro ya es ley."); wait("Marcar leído"); shot("4-comic$suffix"); see("Forma parte de Civil War"); top()
        tap("Marcar leído"); wait("Marcar como no leído"); shot("4c-leido$suffix")
        // Deslizar la portada lleva a la siguiente lectura del evento.
        rule.onNode(hasContentDescription("Portada de Civil War #2")).performTouchInput { swipeLeft() }; rule.waitForIdle()
        wait("The Amazing Spider-Man #533"); wait("De qué va"); shot("4d-deslizar$suffix"); see("Lectura 8 de 104"); top()
        rule.onNode(hasContentDescription("Portada de The Amazing Spider-Man #533") and hasAnyAncestor(hasScrollToIndexAction() and hasAnyAncestor(hasScrollToIndexAction()))).performTouchInput { swipeRight() }; rule.waitForIdle()
        wait("El registro ya es ley."); see("Lectura 7 de 104")
        list().performScrollToNode(hasText("Ver la serie completa", substring = true)); shot("5-comic-tomos$suffix")
        rule.onNodeWithText("Ver la serie completa", substring = true).performClick(); wait("1 de 7 leídos"); shot("4b-serie$suffix")
        back(); wait("Ver la serie completa")
        list().performScrollToNode(hasTestTag("estante"))
        rule.onNode(hasTestTag("estante")).performScrollToNode(hasText("Marvel Saga nº 27"))
        rule.onNode(hasContentDescription("Marvel Saga nº 27") and SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "no lo tienes")).performClick()
        tap("Marvel Saga nº 27"); wait("Quitar de mi colección"); shot("6-tomo$suffix"); see("Contiene en numeración USA")
        repeat(3) { back() }
        list().performScrollToNode(hasText("Línea temporal")); wait("Sigue por aquí"); wait("Civil War #3"); shot("7-sigue$suffix")
        rule.onAllNodes(hasText("2006") and hasClickAction()).onFirst().performClick(); rule.waitForIdle(); wait("Aniquilación"); shot("7b-ano$suffix")
        tap("Colección"); wait("1 edición con"); wait("1 de 8 leídos"); shot("8-coleccion$suffix")
        tap("Buscar"); wait("Colecciones españolas"); shot("9a-buscar$suffix")
        rule.onNode(hasSetTextAction()).performTextInput("house of m 3"); wait("Números USA"); shot("9-buscar$suffix")
        tap("Ajustes"); wait("Clave de Comic Vine"); shot("10-ajustes$suffix")
    }

    protected fun scanWith(code: String?) {
        ApplicationProvider.getApplicationContext<App>().services.scanner = Scanner { _, done -> done(if (code == null) Result.failure(IllegalStateException()) else Result.success(code)) }
        rule.onAllNodes(hasContentDescription("Escanear el código de un tomo")).onFirst().performClick()
    }
}

/** Repartidas en varias clases para que Gradle las ejecute a la vez. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w393dp-h852dp-xhdpi", application = TestApp::class)
class ScreensTest : Screens() {
    @Test fun claro() = journey("")

    /** Ajustes: el tema cambia al momento y se recuerda. */
    @Test fun temaOscuro() {
        wait("¿Qué cómic tienes entre manos?"); tap("Ajustes"); wait("Aspecto"); tap("Oscuro"); rule.waitForIdle(); shot("16-ajustes-tema")
        val user = ApplicationProvider.getApplicationContext<App>().services.user
        assertEquals(2, user.theme)
        tap("Línea"); wait("Línea temporal"); list().performScrollToNode(hasText("Civil War")); shot("16b-linea-oscura")
        for ((i, etapa) in listOf("La Edad Heroica", "La era de Krakoa", "El ascenso de Muerte").withIndex()) { list().performScrollToNode(hasText(etapa)); list().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.35f) }; rule.waitForIdle(); shot("16c-etapa$i") }
    }

    /** Con FOTOGRAMAS=1 guarda el movimiento de la línea; siempre comprueba que a los cinco segundos todo está quieto. */
    @Test @Config(qualifiers = "es-w393dp-h852dp-night-xhdpi") fun movimiento() {
        val s = ApplicationProvider.getApplicationContext<App>().services
        rule.runOnUiThread { s.user.toggleRead("civilwar11#1") }
        wait("Sigue por aquí"); list().performScrollToNode(hasText("Aniquilación")); shot("19-quieto")
        rule.mainClock.autoAdvance = false
        list().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.45f, durationMillis = 300) }
        val film = System.getenv("FOTOGRAMAS") == "1"
        repeat(if (film) 125 else 5) { i ->
            rule.mainClock.advanceTimeBy(if (film) 40 else 1000)
            if (film) rule.onRoot().captureRoboImage("build/shots/film/%03d.png".format(i))
        }
        rule.onRoot().captureRoboImage("build/shots/19b-fin.png"); rule.mainClock.advanceTimeBy(1000); rule.onRoot().captureRoboImage("build/shots/19c-fin.png")
        assertTrue("Algo sigue moviéndose solo pasados cinco segundos", java.io.File("build/shots/19b-fin.png").readBytes().contentEquals(java.io.File("build/shots/19c-fin.png").readBytes()))
        rule.mainClock.autoAdvance = true
        // Marcar un cómic: su núcleo destella y se apaga.
        tap("Civil War"); wait("Seguir por Civil War #2"); list().performScrollToNode(hasText("Civil War #3")); rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNode(hasContentDescription("Civil War #2") and SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)).performClick()
        repeat(if (film) 25 else 1) { i ->
            rule.mainClock.advanceTimeBy(40)
            if (film) rule.onRoot().captureRoboImage("build/shots/film/%03d.png".format(125 + i))
        }
        rule.mainClock.autoAdvance = true; rule.waitForIdle(); assertTrue(s.user.read.containsKey("civilwar11#2")); shot("19d-marcado")
    }

    @Test @Config(qualifiers = "en-w393dp-h852dp-xhdpi") fun ingles() {
        wait("What comic are you holding?"); wait("From Disassembled to Siege"); shot("17-en-timeline")
        list().performScrollToNode(hasText("Siege")); tap("Siege"); wait("Do I need to read anything first?"); wait("Norman Osborn sends his Avengers"); shot("17b-en-event")
        list().performScrollToNode(hasText("Siege #1")); tap("Siege #1"); wait("A trick by Loki"); shot("17c-en-comic"); see("volumes"); shot("17d-en-volumes")
        back(); back(); tap("Collection"); wait("My collection"); tap("Search"); wait("Spanish collections"); tap("Settings"); wait("Appearance"); shot("17e-en-settings")
    }
}

/** Repartidas en varias clases para que Gradle las ejecute a la vez. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w393dp-h852dp-xhdpi", application = TestApp::class)
class ScreensSmallTest : Screens() {
    /** Hasta Android 12 la app guarda el idioma y se reinicia sola; desde el 13 lo guarda el sistema. */
    @Test @Config(sdk = [32]) fun idiomaAntiguo() {
        wait("¿Qué cómic tienes entre manos?"); tap("Ajustes"); wait("Idioma"); tap("English"); wait("Appearance"); wait("Settings")
        tap("Timeline"); wait("From Disassembled to Siege"); wait("What comic are you holding?")
        tap("Settings"); tap("Español"); wait("Aspecto"); tap("Línea"); wait("De Desunidos a Asedio")
    }

    @Test fun idiomaNuevo() {
        wait("¿Qué cómic tienes entre manos?"); tap("Ajustes"); wait("Idioma"); tap("English"); rule.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<App>()
        assertEquals("en", Languages.current(context)); Languages.choose(context, ""); assertEquals("", Languages.current(context))
    }

    @Test @Config(qualifiers = "es-w360dp-h740dp-night-xhdpi", fontScale = 1.3f) fun oscuroPequenoYLetraGrande() = journey("-oscuro")

    /** Letra al doble de tamaño, el máximo de Android. */
    @Test @Config(qualifiers = "es-w360dp-h740dp-xhdpi", fontScale = 2f) fun letraDoble() {
        val s = ApplicationProvider.getApplicationContext<App>().services
        rule.runOnUiThread { s.user.toggleRead("civilwar11#1") }
        wait("Sigue por aquí"); shot("18-doble"); list().performScrollToNode(hasText("Estás aquí")); shot("18b-doble")
        tap("Civil War"); wait("Seguir por Civil War #2"); shot("18c-doble"); back()
        tap("Ajustes"); wait("Aspecto"); shot("18d-doble"); tap("Colección"); wait("Mi colección"); shot("18e-doble")
    }
}

/** Repartidas en varias clases para que Gradle las ejecute a la vez. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w393dp-h852dp-xhdpi", application = TestApp::class)
class ScreensFlowsTest : Screens() {
    @Test fun escanear() {
        wait("¿Qué cómic tienes entre manos?")
        scanWith(null); wait("No se puede abrir el escáner")
        scanWith("9788410518834"); wait("Invasión Secreta"); wait("En tu colección, con sus 9 cómics."); wait("¿Tengo que leer algo antes?"); shot("11-escaneado")
        tap("Marcar todo como leído"); wait("Lo has leído entero.")
        // Terminado un evento, la línea propone el siguiente.
        back(); wait("Sigue por aquí"); wait("War of Kings #1")
        list().performScrollToNode(hasText("Estás aquí")); shot("11a-estas-aqui")
        list().performScrollToNode(hasText("Invasión Secreta")); wait("Tienes"); shot("11b-cronologia-tuyos")
        list().performScrollToNode(hasText("Línea temporal"))
        scanWith("9791370580803"); wait("Los Vengadores de Jonathan Hickman nº 2"); wait("En tu colección, con sus 6 cómics."); shot("11c-hickman"); back()
        // Un código que no está en el catálogo se asocia una vez y queda aprendido.
        scanWith("9780306406157"); wait("no está en el catálogo")
        rule.onNode(hasSetTextAction()).performTextInput("marvel saga 27"); wait("Marvel Saga nº 27"); shot("12-codigo")
        tap("Marvel Saga nº 27"); wait("El Asombroso Spiderman nº 11: Civil War"); wait("En tu colección, con sus 8 cómics.")
        back(); wait("Sigue por aquí")
        // Una etiqueta con otro código no se rechaza: también se aprende.
        scanWith("8432715000006"); wait("no es un ISBN"); back(); wait("Sigue por aquí")
        scanWith("9780306406157"); wait("El Asombroso Spiderman nº 11: Civil War"); wait("Ya lo tenías")
    }

    @Test fun coleccionYContexto() {
        wait("¿Qué cómic tienes entre manos?")
        val s = ApplicationProvider.getApplicationContext<App>().services
        rule.runOnUiThread { (listOf("svejh001", "svejh002", "svejh003", "mndp103", "mndp109", "mndp112", "msp1088", "msp1092", "msp1096", "msp1099", "mpremp1181") + s.catalog.editionsByCode("9788410518834").map { it.id }).forEach(s.user::toggleOwned)
            s.user.readAll(s.catalog.contents("svejh001").map { it.id }); s.user.readAll(s.catalog.contents("msp1088").map { it.id }) }
        tap("Colección"); wait("12 ediciones con"); wait("Sin empezar ("); shot("14-coleccion")
        rule.onNodeWithText("Leídos (", substring = true).performScrollTo().performClick(); rule.waitForIdle(); rule.onNodeWithText("Leídos (2)").assertExists(); shot("14b-leidos")
        rule.onNodeWithText("Leídos (", substring = true).performClick()
        rule.onNode(hasSetTextAction()).performTextInput("hickman 2"); rule.waitForIdle(); wait("Los Vengadores de Jonathan Hickman (1)"); shot("14c-filtro")
        rule.onNode(hasContentDescription("Borrar")).performClick()
        list().performScrollToNode(hasText("Marvel Saga (4)")); rule.waitForIdle(); shot("14d-abajo")
        rule.onNodeWithText("Sin empezar (", substring = true).assertExists()
        rule.onNodeWithText("Orden: colección").performScrollTo().performClick(); tap("Por cronología Marvel"); wait("Orden: cronología"); shot("14e-cronologia")
        rule.onNodeWithText("Orden: cronología").performClick(); tap("Por colección")
        rule.onAllNodes(hasText("Colección") and hasAnyAncestor(hasScrollAction())).onFirst().performScrollTo().performClick(); rule.onNode(hasText("Marvel Now! Deluxe (3)") and hasClickAction()).performClick(); rule.waitForIdle(); rule.onNodeWithText("Marvel Saga (4)").assertDoesNotExist(); shot("14f-coleccion"); rule.onNode(hasContentDescription("Quitar filtros")).performScrollTo().performClick(); wait("Los Vengadores de Jonathan Hickman (3)")
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.onNode(hasSetTextAction()).performTextInput("hickman 2"); rule.waitForIdle(); tap("nº 2"); wait("Quitar de mi colección")
        see("Secret Wars"); shot("15-contexto-tomo"); back()
        rule.waitUntilAtLeastOneExists(hasContentDescription("Borrar"), 10_000); rule.onNode(hasContentDescription("Borrar")).performClick()
        tap("Buscar"); rule.onNode(hasSetTextAction()).performTextInput("siege 1"); wait("Siege #1"); tap("Siege #1"); wait("De qué va")
        see("Sí: Invasión Secreta y Civil War."); rule.waitForIdle(); shot("15b-asedio"); see("Vengadores Desunidos"); shot("15c-asedio")
    }

    @Test fun autoresYFechas() {
        wait("¿Qué cómic tienes entre manos?")
        tap("Buscar"); wait("Por fecha"); wait("Por autor"); shot("18-buscar")
        rule.onNode(hasSetTextAction()).performTextInput("hickman"); wait("Autores"); shot("18b-autores")
        tap("Jonathan Hickman"); wait("Sus tomos en España"); shot("18c-autor"); back()
        rule.onNode(hasSetTextAction()).performTextClearance(); rule.onNode(hasSetTextAction()).performTextInput("julio 2006")
        wait("Publicado en jul 2006"); tap("Publicado en jul 2006"); rule.waitUntil(10_000) { rule.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().size >= 2 }; shot("18d-fecha")
        rule.onNodeWithText("España (", substring = true).performClick(); rule.waitForIdle(); shot("18e-fecha-espana")
        rule.onNodeWithText("USA (", substring = true).performClick(); rule.waitForIdle(); rule.onAllNodes(hasScrollToNodeAction()).onLast().performScrollToNode(hasText("Civil War #1")); tap("Civil War #1"); wait("Guion: Mark Millar"); wait("Dibujo: Steve McNiven"); shot("18f-firmas")
    }

    @Test fun novedades() {
        wait("¿Qué cómic tienes entre manos?")
        val s = ApplicationProvider.getApplicationContext<App>().services
        val ym = s.updates.month(2)
        s.synopses.translator = Translator { null }
        s.catalog.add(if (real) (2 downTo 0).flatMap { Wiki(s.http).month(s.updates.month(it)) } else listOf("1", "2").map { Wiki.Entry("Midnight X-Men Vol 1 $it", "Midnight X-Men", 1, it, ym) })
        rule.activityRule.scenario.recreate(); wait("Novedades USA"); list().performScrollToNode(hasText("Ver todas")); list().performTouchInput { swipeUp() }; rule.waitForIdle(); shot("13-novedades")
        rule.onNodeWithText("Ver todas").performClick(); wait("Portada de"); shot("13b-novedades-todas"); back()
        tap("Buscar"); rule.onNode(hasSetTextAction()).performTextInput("midnight x-men 1"); wait("Midnight X-Men #1")
        tap("Midnight X-Men #1"); wait("De qué va"); wait("Marcar leído")
        if (real) wait("Marvel Database")
        shot("13c-midnight")
    }
}
