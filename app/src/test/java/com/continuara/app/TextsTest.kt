package com.continuara.app

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.continuara.app.ui.DarkInks
import com.continuara.app.ui.DarkStages
import com.continuara.app.ui.LightStages
import com.continuara.app.ui.DarkScheme
import com.continuara.app.ui.Inks
import com.continuara.app.ui.LightInks
import com.continuara.app.ui.LightScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class TextsTest {
    private fun texts(dir: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$dir/strings.xml")).documentElement
        return listOf("string", "plurals").flatMap { tag ->
            val all = doc.getElementsByTagName(tag)
            (0 until all.length).map { all.item(it) }.filter { it.attributes.getNamedItem("translatable") == null }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent }
        }.toMap()
    }

    @Test fun `espanol e ingles tienen los mismos textos y los mismos huecos`() {
        val (es, en) = texts("values-es") to texts("values")
        assertEquals(es.keys, en.keys)
        fun holes(s: String) = Regex("%\\d").findAll(s).map { it.value }.toSet()
        for (k in es.keys) { assertEquals(k, holes(es.getValue(k)), holes(en.getValue(k))); assertTrue(k, en.getValue(k).isNotBlank()) }
    }

    private fun contrast(a: Color, b: Color): Float { val (x, y) = listOf(a.luminance(), b.luminance()).sortedDescending(); return (x + 0.05f) / (y + 0.05f) }

    @Test fun `los colores cumplen el contraste AA en claro y en oscuro`() {
        fun check(name: String, c: ColorScheme, i: Inks) {
            val on = if (i.main.luminance() > 0.3f) Color(0xFF15171E) else Color.White
            val text = listOf(c.onSurface to c.surface, c.onSurface to c.surfaceContainer, c.onSurfaceVariant to c.surface, c.onSurfaceVariant to c.surfaceContainer, c.onSurfaceVariant to c.surfaceContainerHighest,
                c.onPrimary to c.primary, i.main to c.surface, i.tie to c.surface, on to i.main, Color(0xFF15171E) to i.owned)
            text.forEachIndexed { n, (a, b) -> assertTrue("$name, texto $n: ${contrast(a, b)}", contrast(a, b) >= 4.5f) }
            // Trazos y controles: 3:1.
            for ((n, p) in listOf(c.outline to c.surface, i.main to c.surface, i.main to c.surfaceContainerHighest).withIndex()) assertTrue("$name, control $n: ${contrast(p.first, p.second)}", contrast(p.first, p.second) >= 3f)
        }
        check("claro", LightScheme, LightInks)
        check("oscuro", DarkScheme, DarkInks)
        // «Estás aquí» escribe sobre la luz de cada etapa, y esa luz dibuja el hilo sobre el fondo.
        for (c in LightStages) { assertTrue("$c", contrast(Color.White, c) >= 4.5f); assertTrue("$c", contrast(c, LightScheme.surface) >= 3f) }
        for (c in DarkStages) { assertTrue("$c", contrast(Color(0xFF15171E), c) >= 4.5f); assertTrue("$c", contrast(c, DarkScheme.surface) >= 3f) }
    }
}
