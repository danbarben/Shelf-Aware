package com.continuara.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Toda medida de la interfaz es múltiplo de 8. Solo quedan fuera los trazos (1 y 2) y el tope de la letra de las pestañas (13). */
class GridTest {
    @Test fun `las medidas siguen la reticula de 8`() {
        val out = File("src/main/java").walk().filter { it.extension == "kt" }.flatMap { f ->
            Regex("(?<![\\w.])(\\d+(?:\\.\\d+)?)\\.dp\\b").findAll(f.readText()).map { it.groupValues[1].toDouble() }
                .filter { it % 8 != 0.0 && it !in setOf(1.0, 2.0, 13.0) }.map { "${f.name}: $it" }
        }.toList()
        assertEquals(emptyList<String>(), out)
    }
}
