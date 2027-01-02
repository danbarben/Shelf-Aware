package com.continuara.app

import androidx.test.core.app.ApplicationProvider
import com.continuara.app.data.Catalog
import com.continuara.app.data.Period
import com.continuara.app.data.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CatalogTest {
    private val catalog = Catalog(ApplicationProvider.getApplicationContext())

    private fun find(text: String) = catalog.search(text).issues.first()

    @Test fun `un ISBN lleva a su tomo y a todos sus numeros`() {
        assertEquals("9788410518834", Catalog.barcode("ISBN 978-84-1051-883-4"))
        assertEquals("9780306406157", Catalog.barcode("0-306-40615-2"))
        assertEquals(null, Catalog.barcode("9788410518835")); assertEquals(null, Catalog.barcode("civil war 3"))
        val tomo = catalog.editionsByCode("9788410518834").single()
        assertEquals("Invasión Secreta", tomo.title)
        val numbers = catalog.issuesByEdition(listOf(tomo.id)).getValue(tomo.id)
        val main = catalog.steps("invasion-secreta").filter { it.role == Role.MAIN }
        assertEquals(8, main.size)
        assertTrue(main.all { it.issue!!.id in numbers })
    }

    @Test fun `los tomos de material clasico y los omnibus tienen su codigo`() {
        for ((code, id) in listOf("9791370133634" to "messp138", "9791370420291" to "momni4fjhp11")) assertEquals(id, catalog.editionsByCode(code).single().id)
        val hickman = catalog.contents("momni4fjhp11").map { it.title }
        assertEquals(30, hickman.size); assertTrue(hickman.containsAll(listOf("Fantastic Four #570", "Fantastic Four #588", "FF #5")))
        assertTrue(catalog.search("omnibus 4 fantasticos hickman").editions.any { it.id == "momni4fjhp11" })
        assertTrue(catalog.editionsByCode("9788410513846").single().title == "Civil War")
    }

    @Test fun `las fechas se entienden escritas de muchas formas`() {
        fun find(t: String) = Period.find(t, 2027)
        assertEquals(Period(2006) to "", find("2006"))
        for (t in listOf("julio 2006", "Julio de 2006", "jul 2006", "July 2006", "07/2006", "7-2006")) assertEquals(t, Period(2006, 7) to "", find(t))
        assertEquals(Period(2012, 5) to "vengadores", find("vengadores mayo de 2012"))
        assertEquals(Period(2012) to "jonathan hickman", find("Jonathan Hickman 2012"))
        for (t in listOf("civil war 3", "spider-man 2099", "1602", "x #2012", "")) assertEquals(t, null, find(t))
    }

    @Test fun `se busca por autor`() {
        val hickman = catalog.search("hickman").authors.first()
        assertEquals("Jonathan Hickman", hickman.name); assertTrue(hickman.writes > 200)
        assertEquals(hickman, catalog.search("Jonathan HICKMAN").authors.first()); assertEquals(hickman, catalog.author(hickman.id))
        assertTrue(catalog.runs(hickman.id, 1).any { it.series.title == "Secret Wars" && it.first / 100 == 2015 })
        assertTrue(catalog.signed(hickman.id, 1).map { it.edition.id }.containsAll(listOf("momni4fjhp11", "svejh001", "msp1088")))
        val (writers, artists) = catalog.credits(listOf(find("civil war 1").id))
        assertEquals(listOf("Mark Millar"), writers.map { it.name }); assertEquals(listOf("Steve McNiven"), artists.map { it.name })
        assertTrue(catalog.search("civil war 1").authors.isEmpty())
        // Otra serie con el mismo título y numeración no presta sus autores.
        for (n in catalog.issuesOfSeries("navg1001")) catalog.credits(listOf(n.id)).first.let { w -> assertTrue("${n.title} $w", w.isEmpty() || w.any { it.name == "Jonathan Hickman" }) }
    }

    @Test fun `se busca por fecha`() {
        val july = catalog.issuesIn(Period(2006, 7))
        assertTrue("${july.size}", july.size > 50 && july.all { it.ym == 200607 } && july.any { it.title == "Civil War #1" })
        assertTrue(catalog.issuesIn(Period(2006)).containsAll(july))
        val spain = catalog.editionsIn(Period(2025, 4))
        assertTrue(spain.any { it.second.title == "Invasión Secreta" } && spain.all { it.first == 202504 })
        val found = catalog.search("invasion secreta abril 2025")
        assertEquals(Period(2025, 4), found.period); assertTrue(found.editions.isNotEmpty())
        assertTrue(catalog.search("civil war julio 2006").issues.any { it.title == "Civil War #1" })
        assertTrue(catalog.search("hickman 2015").issues.any { it.title == "Secret Wars #1" })
        assertEquals(0, catalog.issuesIn(Period(2006)).count { it.ym % 100 !in 1..12 })
    }

    @Test fun `el contexto dice que leer antes y despues`() {
        fun before(r: com.continuara.app.data.Reading, must: Boolean) = r.before.filter { it.must == must }.map { it.key }
        val asedio = catalog.reading(listOf(find("siege 1")))
        assertEquals(listOf("invasion-secreta", "civil-war"), before(asedio, true))
        assertEquals(listOf("desunidos", "darkav1001#1"), before(asedio, false))
        assertTrue(asedio.after.any { it.key == "miedo-encarnado" })
        // El tomo de Hickman abre su serie y lleva a Infinito y a Secret Wars.
        val hickman = catalog.reading(catalog.contents("svejh002"))
        assertEquals(emptyList<String>(), hickman.before.map { it.key })
        assertEquals(null, hickman.previous); assertEquals("7", hickman.following!!.number)
        assertEquals(listOf("infinito", "secret-wars"), hickman.after.map { it.key })
        // Fuera de los eventos, los que ya ha vivido la serie.
        val later = catalog.issuesOfSeries("navg1001").first { it.number == "13" }
        assertEquals("infinito", catalog.reading(listOf(later)).before.first().key)
        // Todo evento remite a otros anteriores y nunca a sí mismo.
        for (e in catalog.events()) catalog.reading(e.id).let { r ->
            assertTrue(e.id, r.before.all { it.event == null || it.event!!.ord < e.ord }); assertTrue(e.id, r.after.all { it.event!!.ord > e.ord })
        }
        // Tras la primera entrega principal ya no hay preludios.
        for ((e, steps) in catalog.allSteps().groupBy { it.eventId }) assertTrue(e, steps.dropWhile { it.role != Role.MAIN }.none { it.role == Role.PRE })
    }

    @Test fun `un tomo sin fechas se situa por sus vecinos`() {
        assertEquals(2010, catalog.published(catalog.contents("msp1096")) / 100)
    }

    @Test fun `los tomos recientes de Hickman se reconocen`() {
        for ((code, numbers) in listOf("9791370580797" to (1..6), "9791370580803" to (1..6), "9791370581688" to (7..11))) {
            val tomo = catalog.editionsByCode(Catalog.barcode(code)!!).single()
            assertEquals(numbers.map { "$it" }, catalog.contents(tomo.id).map { it.number }.sortedBy { it.toInt() })
        }
        assertTrue(catalog.contents("svejh002").all { it.seriesTitle == "New Avengers" })
        assertTrue(catalog.search("vengadores hickman 2").editions.any { it.id == "svejh002" })
    }

    @Test fun `todos los pasos enlazados tienen portada sin clave`() {
        val issues = catalog.allSteps().mapNotNull { it.issue }
        assertTrue(issues.isNotEmpty() && issues.all { it.usaCover != null || it.spanishCover != null })
        assertEquals("https://fichas.universomarvel.com/usa/portadas/civilwar12.jpg", catalog.search("civil war 2").issues.first().usaCover)
    }

    @Test fun `Civil War 1 esta en su evento, tiene vecinos y tomos espanoles`() {
        val issue = find("civil war 1")
        assertEquals("Civil War #1", issue.title)
        assertEquals(2006, issue.seriesYear)
        val m = catalog.memberships(issue.id).single { it.event.id == "civil-war" }
        assertEquals(Role.MAIN, m.step.role)
        assertNotNull(m.after)
        val names = catalog.editionsOf(issue.id).filter { it.book }.map { it.name }
        assertTrue(names.toString(), names.any { it.startsWith("Marvel Must-Have") })
        assertTrue(names.toString(), names.any { it.startsWith("Marvel Deluxe") })
    }

    @Test fun `un tomo espanol lista su contenido USA`() {
        val saga = catalog.search("marvel saga 27").editions.first()
        assertEquals("Marvel Saga nº 27", saga.name)
        assertTrue(catalog.contents(saga.id).any { it.title == "Civil War #2" })
    }

    @Test fun `la busqueda ignora acentos, almohadilla y mayusculas`() {
        assertEquals(find("Civil War #3").id, find("CIVIL WAR 3").id)
        assertTrue(catalog.search("dinastia de m").events.any { it.id == "dinastia-m" })
        assertTrue(catalog.search("zzzz").isEmpty)
        assertTrue(catalog.search("%_'\"").isEmpty)
    }

    @Test fun `todos los eventos tienen lecturas principales y orden continuo`() {
        val events = catalog.events()
        assertTrue(events.size >= 38)
        for (e in events) {
            val steps = catalog.steps(e.id)
            assertTrue(e.id, steps.count { it.role == Role.MAIN } in 4..25)
            assertEquals(e.id, (1..steps.size).toList(), steps.map { it.pos })
            assertEquals(e.id, steps.size, steps.map { it.issue?.id ?: it.label }.toSet().size)
        }
    }

    @Test fun `un comic fuera de eventos no se atribuye a ninguno`() {
        assertTrue(catalog.memberships(catalog.search("ultimate spider-man 5").issues.first { it.seriesYear == 2000 }.id).isEmpty())
    }
}
