package com.continuara.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Calendar

/** Mantiene al día los números USA. Pregunta mes a mes, como mucho una vez al día, y guarda lo nuevo en el catálogo. */
class Updates(
    context: Context,
    private val catalog: Catalog,
    private val user: UserStore,
    private val wiki: Wiki,
    private val spacingMs: Long = 800,
    private val now: () -> Long = System::currentTimeMillis,
    private val weekly: CatalogUpdate? = null,
    private val changed: () -> Unit = {},
) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    var last by mutableLongStateOf(prefs.getLong("last", 0))
        private set
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    /** Cambia cada vez que entran números nuevos. */
    var revision by mutableIntStateOf(0)
        private set
    private val fresh get() = prefs.getString("catalog", "") != catalog.version

    /** Mes de portada [offset] meses después del actual, como AAAAMM. */
    fun month(offset: Int): Int = Calendar.getInstance().run {
        timeInMillis = now(); set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, offset)
        get(Calendar.YEAR) * 100 + get(Calendar.MONTH) + 1
    }

    suspend fun daily() { if (fresh || now() - last > 20 * 3_600_000L) sync() }

    suspend fun sync() {
        if (busy) return
        busy = true; failed = false
        // Lo semanal va aparte: si falla, los números USA entran igual, y al revés.
        val checked = try { weekly?.check(); true } catch (_: IOException) { false }
        try {
            // Con un catálogo recién instalado se repasa todo desde 2025; después basta con los meses vivos.
            val all = fresh
            val months = generateSequence(AHEAD) { it - 1 }.takeWhile { if (all) month(it) >= SINCE else it >= -2 }.map(::month).toList()
            for ((i, ym) in months.withIndex()) {
                if (i > 0) delay(spacingMs)
                user.renameRead(withContext(Dispatchers.IO) { catalog.add(wiki.month(ym)) })
                changed()
                revision++
            }
            last = now()
            prefs.edit().putLong("last", last).putString("catalog", catalog.version).apply()
            failed = !checked
        } catch (_: IOException) { failed = true } finally { busy = false }
    }

    companion object {
        /** La portada lleva una fecha unos dos meses posterior a la venta. */
        const val ON_SALE = 2
        const val AHEAD = 3
        const val SINCE = 202501
    }
}
