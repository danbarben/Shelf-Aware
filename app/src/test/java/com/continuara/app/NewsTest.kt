package com.continuara.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.continuara.app.data.Catalog
import com.continuara.app.data.Synopsis
import com.continuara.app.data.SynopsisRepo
import com.continuara.app.data.Translator
import com.continuara.app.data.Updates
import com.continuara.app.data.UserStore
import com.continuara.app.data.Wiki
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder
import java.nio.charset.Charset
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class NewsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val catalog = Catalog(context)
    private val user = UserStore(context)
    private val server = MockWebServer()
    private val wikiPages = hashMapOf<String, String>()
    private val sitePages = hashMapOf<String, String>()
    private val months = hashMapOf<String, List<String>>()
    private var down = false
    private lateinit var wiki: Wiki
    private lateinit var repo: SynopsisRepo

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (down) return MockResponse().setResponseCode(503)
                if (request.path != "/api.php") return sitePages[request.path!!.substringAfterLast('/')]
                    ?.let { MockResponse().setBody(Buffer().writeString(it, Charset.forName("windows-1252"))) } ?: MockResponse().setResponseCode(404)
                val form = request.body.readUtf8().split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                val pages = JSONArray()
                form["titles"]?.split('|')?.forEach { t ->
                    val page = JSONObject().put("title", t)
                    wikiPages[t]?.let { page.put("revisions", JSONArray().put(JSONObject().put("slots", JSONObject().put("main", JSONObject().put("content", it))))) }
                    pages.put(page)
                }
                form["gcmtitle"]?.let { months[it] }?.forEach { t -> pages.put(JSONObject().put("title", t).put("thumbnail", JSONObject().put("source", "https://img/$t.jpg"))) }
                return MockResponse().setBody(JSONObject().put("query", JSONObject().put("pages", pages)).toString())
            }
        }
        server.start()
        wiki = Wiki(OkHttpClient(), server.url("/api.php"))
        repo = SynopsisRepo(catalog, user, OkHttpClient(), wiki, Translator { "ES:$it" }, server.url("/"))
    }

    @After fun stop() = server.shutdown()

    private fun find(id: String) = runBlocking { repo.get(catalog.issue(id)!!) }
    private fun text(id: String) = (find(id) as SynopsisRepo.Result.Found).synopsis
    private fun usaPage() = catalog.search("daredevil 228").issues.first { it.cover.startsWith("usa/") }

    @Test fun `todos los imprescindibles traen sinopsis propia`() {
        val main = catalog.allSteps().filter { it.role.db == "main" }.mapNotNull { it.issue?.id }.distinct()
        assertTrue(main.size > 250)
        assertEquals(emptyList<String>(), main.filter { catalog.synopsis(it) == null })
    }

    @Test fun `la sinopsis en español de la ficha manda y se guarda`() {
        val issue = usaPage()
        sitePages[issue.cover.removePrefix("usa/") + ".html"] =
            "<TH><SMALL><FONT>Sinopsis</FONT></SMALL></TH><TD>Matt Murdock está sin dinero &amp; paranoico, y no sabe por qué.<BR>Kingpin <A HREF='x'>sonríe</A>.</TD>Ediciones Españolas otra cosa"
        val s = text(issue.id)
        assertEquals(Synopsis.Kind.SITE, s.kind)
        assertEquals("Matt Murdock está sin dinero & paranoico, y no sabe por qué.\nKingpin sonríe.", s.text)
        down = true
        assertEquals(s, text(issue.id))
    }

    @Test fun `el texto ingles de la ficha se traduce`() {
        val issue = usaPage()
        sitePages[issue.cover.removePrefix("usa/") + ".html"] =
            "<font>Sinopsis</font><!-- TEXTO EN INGLÉS (Descripción de la web de Marvel)\n<LI> The man without fear has lost everything and the Kingpin is only getting started with him.\nFIN DE TEXTO EN INGLÉS -->"
        assertEquals(Synopsis("ES:The man without fear has lost everything and the Kingpin is only getting started with him.", Synopsis.Kind.PRESS, issue.page!!), text(issue.id))
    }

    @Test fun `sin red lo dice y no lo da por perdido`() {
        val id = usaPage().id
        down = true
        assertEquals(SynopsisRepo.Result.Offline, find(id))
        down = false
        assertEquals(SynopsisRepo.Result.None, find(id))
    }

    @Test fun `la wiki solo vale si la fecha cuadra`() {
        val issue = catalog.issue("siege11#1")!!
        val page = "{{Template\n| Month = March\n| Year = 2010\n| Solicit = [[Norman Osborn (Earth-616)|Osborn]] goes to {{a|[[Asgard]]}} and '''everything''' changes for all heroes forever.\n| Pages = 40\n}}"
        assertTrue(Wiki.matches(page, issue))
        assertFalse(Wiki.matches(page.replace("2010", "1965"), issue))
        assertEquals("Osborn goes to Asgard and everything changes for all heroes forever.", Wiki.field(page, "Solicit"))
    }

    @Test fun `los textos en mayusculas se calman`() {
        assertEquals("The clock strikes midnight. War is coming!", SynopsisRepo.calm("THE CLOCK STRIKES MIDNIGHT. WAR IS COMING!"))
        assertEquals("Spider-Man vuelve a NUEVA York.", SynopsisRepo.calm("Spider-Man vuelve a NUEVA York."))
    }

    @Test fun `el arranque corta en una frase`() {
        val s = Synopsis("Primera frase con bastante texto para pasar del mínimo. " + "Otra frase larga. ".repeat(30), Synopsis.Kind.PLOT)
        assertTrue(s.brief().length <= 240 && s.brief().endsWith("."))
        assertEquals(s.text, s.copy(kind = Synopsis.Kind.PRESS).brief())
    }

    @Test fun `llegan series nuevas y las que siguen se quedan en la suya`() = runBlocking {
        val last = catalog.search("daredevil").series.filter { it.title == "Daredevil" }.flatMap { catalog.issuesOfSeries(it.id) }
            .filter { it.ym > 0 && it.number.toIntOrNull() != null }.maxBy { it.ym }
        fun cat(ym: Int) = "Category:${ym / 100}, ${Wiki.MONTHS[ym % 100 - 1]} Cover Date"
        val clock = Calendar.getInstance().apply { clear(); set(last.ym / 100, last.ym % 100 - 1, 15) }.timeInMillis
        val u = Updates(context, catalog, user, wiki, 0, { clock })
        val next = "${last.number.toInt() + 1}"
        months[cat(u.month(1))] = listOf("Midnight X-Men Vol 1 2", "Daredevil Vol 77 $next", "Midnight X-Men TPB Vol 1 1", "Spider-Man Today Infinity Comic Vol 1 3")
        months[cat(u.month(0))] = listOf("Midnight X-Men Vol 1 1", "Daredevil Vol 77 ${last.number}")
        u.daily()
        assertFalse(u.failed)
        assertEquals(listOf("1", "2"), catalog.issuesOfSeries("w:Midnight X-Men:1").map { it.number })
        assertEquals("https://img/Midnight X-Men Vol 1 1.jpg", catalog.issue("w:Midnight X-Men:1#1")!!.usaCover)
        assertEquals(next, catalog.issuesOfSeries(last.seriesId).last().number)
        assertEquals(last, catalog.issue(last.id))
        assertNull(catalog.series("w:Daredevil:77"))
        assertNull(catalog.series("w:Midnight X-Men TPB:1"))
        assertTrue(catalog.search("midnight x-men 1").issues.any { it.id == "w:Midnight X-Men:1#1" })
        // En el mismo día no vuelve a preguntar, y repetirlo no duplica nada.
        val before = server.requestCount
        u.daily()
        assertEquals(before, server.requestCount)
        u.sync()
        assertEquals(2, catalog.issuesOfSeries("w:Midnight X-Men:1").size)
        // Su sinopsis sale de su propia página.
        wikiPages["Midnight X-Men Vol 1 1"] = "{{T\n| Solicit = The night has fallen over the mutants and nobody is safe from what is coming.\n}}"
        val s = (repo.get(catalog.issue("w:Midnight X-Men:1#1")!!) as SynopsisRepo.Result.Found).synopsis
        assertEquals("ES:The night has fallen over the mutants and nobody is safe from what is coming.", s.text)
        assertEquals("https://marvel.fandom.com/wiki/Midnight_X-Men_Vol_1_1", s.url)
        down = true
        u.sync()
        assertTrue(u.failed)
    }

    @Test fun `la marca de leido sigue al numero cuando entra en el catalogo`() {
        user.toggleRead("w:Midnight X-Men:1#1")
        user.renameRead(mapOf("w:Midnight X-Men:1#1" to "midxmen11#1"))
        assertTrue("midxmen11#1" in UserStore(context).read)
        assertFalse("w:Midnight X-Men:1#1" in user.read)
    }
}
