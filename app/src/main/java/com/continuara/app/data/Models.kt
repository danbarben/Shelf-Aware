package com.continuara.app.data

import com.continuara.app.Texts
data class Series(val id: String, val title: String, val vol: Int, val year: Int, val issues: Int = 0) {
    val label get() = if (year > 0) "$title ($year)" else title
}

data class Issue(
    val id: String,
    val seriesId: String,
    val seriesTitle: String,
    val vol: Int,
    val seriesYear: Int,
    val number: String,
    /** Fecha de portada USA como AAAAMM, o 0 si no se conoce. */
    val ym: Int,
    /** «usa/ficha», «esp/ficha», una dirección completa si llegó por la red, o vacío: ver [coverUrl]. */
    val cover: String = "",
) {
    /** Portada USA original en Universo Marvel. */
    val usaCover get() = cover.takeIf { it.startsWith("https://") } ?: cover.takeIf { it.startsWith("usa/") }?.let(::coverUrl)
    /** Ficha del número en Universo Marvel. */
    val page get() = cover.takeIf { it.startsWith("usa/") }?.let { "https://fichas.universomarvel.com/$it.html" }
    /** Portada de una edición española que contiene el número, cuando no hay ficha USA. */
    val spanishCover get() = cover.takeIf { it.startsWith("esp/") }?.let(::coverUrl)
    val title get() = if (number.isEmpty()) seriesTitle else "$seriesTitle #$number"
}

enum class Role(val db: String) {
    MAIN("main"), TIE("tie"), PRE("pre"), POST("post");
    companion object { fun of(s: String) = entries.first { it.db == s } }
}

data class Event(
    val id: String,
    val title: String,
    val original: String,
    val year: Int,
    val ord: Int,
    val summary: String,
    val source: String,
    val prev: String?,
    val next: String?,
)

/** Una etapa de la línea temporal: empieza en el evento de orden [ord] y llega hasta la siguiente. */
data class Stage(val title: String, val text: String, val ord: Int)

/** Un paso del orden de lectura. [issue] es nulo si no hay ficha española enlazable. */
data class Step(val eventId: String, val pos: Int, val role: Role, val label: String, val issue: Issue?) {
    val title get() = issue?.title ?: label
}

data class Edition(
    val id: String,
    val name: String,
    val title: String,
    val line: String,
    val book: Boolean,
    val publisher: String,
    val date: String,
    val url: String,
    private val coverRef: String,
) {
    val cover get() = coverUrl(coverRef)
}

/** Guionista o dibujante. [id] es su nombre normalizado: no cambia de un catálogo a otro. */
data class Author(val id: String, val name: String, val writes: Int, val draws: Int)

/** Lo que ha firmado un autor dentro de una serie. */
data class Run(val series: Series, val first: Int, val last: Int)

/** Un tomo y cuántos de sus números firma el autor. */
data class Signed(val edition: Edition, val count: Int, val total: Int)

/** Un año entero o, si [month] no es 0, uno de sus meses. */
data class Period(val year: Int, val month: Int = 0) {
    val from get() = year * 100 + month.coerceAtLeast(0)
    val to get() = if (month == 0) year * 100 + 12 else from
    val text get() = if (month == 0) "$year" else ymText(from)

    companion object {
        /** Primer cómic de Marvel. */
        const val FIRST = 1939
        private val NAMES = listOf(
            "ene enero jan january", "feb febrero february", "mar marzo march", "abr abril apr april", "may mayo", "jun junio june",
            "jul julio july", "ago agosto aug august", "sep sept septiembre september", "oct octubre october", "nov noviembre november", "dic diciembre dec december",
        ).map { it.split(' ') }

        /** Separa la fecha de lo demás: «vengadores mayo de 2012», «05/2012» o «2012». */
        fun find(text: String, thisYear: Int): Pair<Period, String>? {
            Regex("(?<![\\d/-])(\\d{1,2})[/-](\\d{4})(?![\\d/-])").find(text)?.let { m ->
                val (month, year) = m.destructured.let { (a, b) -> a.toInt() to b.toInt() }
                if (month in 1..12 && year in FIRST..thisYear + 1) return Period(year, month) to Catalog.key(text.removeRange(m.range))
            }
            if (Regex("#\\s*\\d").containsMatchIn(text)) return null
            val words = Catalog.key(text).split(' ').toMutableList()
            val at = words.indexOfLast { it.length == 4 && (it.toIntOrNull() ?: 0) in FIRST..thisYear + 1 }
            if (at < 0) return null
            val year = words.removeAt(at).toInt()
            var before = at - 1
            if (words.getOrNull(before) in setOf("de", "del", "of")) before--
            val month = NAMES.indexOfFirst { words.getOrNull(before) in it } + 1
            if (month > 0) repeat(at - before) { words.removeAt(before) }
            return Period(year, month) to words.joinToString(" ")
        }
    }
}

/** Algo que conviene leer antes o después: un evento entero o la serie que empieza en [issue]. */
data class Related(val event: Event?, val issue: Issue?, val must: Boolean, val why: String, val main: List<Issue>) {
    val key get() = event?.id ?: issue!!.id
    val title get() = event?.title ?: issue!!.let { if (it.number.isEmpty()) it.title else "${it.title} (${it.seriesYear})" }
    /** Lo que hay que haber leído para darlo por sabido. */
    val issues get() = if (event != null) main else listOf(issue!!)
}

/** Lugar de un cómic o tomo en la historia. [previous] y [following] son los números contiguos de su serie. */
data class Reading(val before: List<Related>, val after: List<Related>, val previous: Issue?, val following: Issue?)

data class Membership(val event: Event, val step: Step, val before: Step?, val after: Step?, val total: Int)

private fun coverUrl(ref: String) = "https://fichas.universomarvel.com/${ref.replace("/", "/portadas/")}.jpg"

private val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
private val MONTHS_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
fun ymText(ym: Int): String = if (ym <= 0) "" else "${(if (Texts.english) MONTHS_EN else MONTHS)[(ym % 100 - 1).coerceIn(0, 11)]} ${ym / 100}"

private val SPANISH = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
/** Las fechas de las ediciones vienen escritas en español: «noviembre 2007». */
fun editionDate(date: String): String {
    val at = if (Texts.english) SPANISH.indexOf(date.substringBefore(' ').lowercase()) else -1
    return if (at < 0) date else "${MONTHS_EN[at]} ${date.substringAfter(' ')}"
}
