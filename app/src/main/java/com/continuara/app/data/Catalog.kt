package com.continuara.app.data

import com.continuara.app.R
import com.continuara.app.Texts
import com.continuara.app.t
import kotlin.math.abs
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.text.Normalizer

/** Catálogo guardado en el móvil, que funciona sin conexión: el de la app o el semanal ([CatalogUpdate]). Solo [add] lo amplía, con los números USA nuevos. */
class Catalog(context: Context) {
    val store = CatalogStore(context)
    /** Identifica el catálogo en uso. */
    val build: CatalogStore.Build
    val version get() = build.version
    private val db: SQLiteDatabase

    init {
        val (build, file) = store.open()
        this.build = build
        db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        db.execSQL("CREATE TABLE IF NOT EXISTS wiki(issue_id TEXT PRIMARY KEY, page TEXT, added INT)")
    }

    private fun <T> list(sql: String, vararg args: String, map: (Cursor) -> T): List<T> =
        db.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(map(c)) } }

    private fun Cursor.issue(o: Int = 0) = Issue(
        getString(o), getString(o + 1), getString(o + 2), getInt(o + 3), getInt(o + 4), getString(o + 5), getInt(o + 6), getString(o + 7),
    )

    private fun Cursor.edition(o: Int = 0) = Edition(
        getString(o), getString(o + 1), getString(o + 2), getString(o + 3), getInt(o + 4) == 1,
        getString(o + 5), editionDate(getString(o + 6)), getString(o + 7), getString(o + 8),
    )

    private fun Cursor.event() = Event(
        getString(0), getString(if (Texts.english) 2 else 1), getString(2), getInt(3), getInt(4), getString(if (Texts.english) 9 else 5), getString(6), getString(7), getString(8),
    )

    private fun Cursor.step() = Step(
        getString(0), getInt(1), Role.of(getString(2)), getString(3), if (isNull(4)) null else issue(4),
    )

    fun events(): List<Event> = list("SELECT $EVENT FROM event ORDER BY ord") { it.event() }

    /** Columna en el idioma de la app. */
    private fun col(name: String) = if (Texts.english) "${name}_en" else name

    /** Etapas de la línea temporal, en orden. */
    fun stages(): List<Stage> = list("SELECT ${col("title")},${col("text")},pos FROM stage ORDER BY pos") { Stage(it.getString(0), it.getString(1), it.getInt(2)) }

    fun steps(eventId: String): List<Step> = list("$STEP WHERE x.event_id=? ORDER BY x.pos", eventId) { it.step() }

    fun allSteps(): List<Step> = list("$STEP ORDER BY x.event_id, x.pos") { it.step() }

    fun issue(id: String): Issue? = list("$ISSUE WHERE i.id=?", id) { it.issue() }.firstOrNull()

    fun synopsis(issueId: String): String? = list("SELECT ${col("text")} FROM synopsis WHERE issue_id=?", issueId) { it.getString(0) }.firstOrNull()

    fun issuesOfSeries(seriesId: String): List<Issue> =
        list("$ISSUE WHERE i.series_id=? ORDER BY i.pos, CAST(i.number AS REAL)", seriesId) { it.issue() }

    fun wikiPage(issueId: String): String? = list("SELECT page FROM wiki WHERE issue_id=?", issueId) { it.getString(0) }.firstOrNull()

    /** Números USA con fecha de portada entre [from] y [to], del mes más nuevo al más antiguo. */
    fun news(from: Int, to: Int): List<Issue> =
        list("$ISSUE JOIN wiki w ON w.issue_id=i.id WHERE i.ym BETWEEN CAST(? AS INT) AND CAST(? AS INT) ORDER BY i.ym DESC, s.key, CAST(i.number AS REAL)", "$from", "$to") { it.issue() }

    /**
     * Añade números USA. Si continúan una serie del catálogo entran en ella; si no, estrenan serie.
     * Devuelve, para los que tienen sitio en el catálogo, el id que tendrían por libre y el definitivo.
     */
    fun add(entries: List<Wiki.Entry>): Map<String, String> {
        val same = hashMapOf<String, String>()
        db.beginTransaction()
        try {
            for (e in entries) {
                val own = "w:${e.series}:${e.vol}"
                val number = number(e.number) ?: continue
                val home = if (series(own) != null) null else home(e, number)
                val id = home?.id ?: "$own#${e.number}"
                if (home != null) same["$own#${e.number}"] = id
                else {
                    db.execSQL("INSERT OR IGNORE INTO series VALUES(?,?,?,?,?)", arrayOf<Any>(own, e.series, key(e.series), e.vol, e.ym / 100))
                    db.execSQL("UPDATE series SET year=MIN(year,?) WHERE id=?", arrayOf<Any>(e.ym / 100, own))
                }
                if (home?.known != true) db.execSQL("INSERT OR REPLACE INTO issue VALUES(?,?,?,?,?,?)", arrayOf<Any>(id, home?.seriesId ?: own, e.number, e.ym, home?.pos ?: 0, e.image))
                db.execSQL("INSERT OR REPLACE INTO wiki VALUES(?,?,?)", arrayOf<Any>(id, e.page, if (home?.known == true) 0 else 1))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return same
    }

    /** [known]: el número ya venía con la app. */
    private data class Home(val seriesId: String, val id: String, val pos: Int, val known: Boolean)
    private data class Near(val id: String, val number: Double, val months: Int, val pos: Int, val added: Boolean)

    /** Serie del catálogo a la que pertenece: mismo título, y numeración y fechas que casan. El volumen no vale: cada fuente cuenta los suyos. */
    private fun home(e: Wiki.Entry, number: Double): Home? {
        val key = key(e.series).removePrefix("the ")
        val at = e.ym / 100 * 12 + e.ym % 100
        return list("SELECT id FROM series WHERE (key=? OR key=?) AND id NOT LIKE 'w:%'", key, "the $key") { it.getString(0) }.mapNotNull { sid ->
            val near = list("SELECT i.id,i.number,i.ym,i.pos,COALESCE(w.added,0) FROM issue i LEFT JOIN wiki w ON w.issue_id=i.id WHERE i.series_id=? AND i.ym>0", sid) { c ->
                number(c.getString(1))?.let { Near(c.getString(0), it, c.getInt(2) / 100 * 12 + c.getInt(2) % 100, c.getInt(3), c.getInt(4) == 1) }
            }.filterNotNull()
            near.firstOrNull { it.number == number && abs(it.months - at) <= 2 }?.let { return Home(sid, it.id, it.pos, !it.added) }
            val next = near.minByOrNull { abs(it.number - number) } ?: return@mapNotNull null
            val step = number - next.number
            val months = at - next.months
            val fits = step != 0.0 && step * months >= 0 && abs(months) <= 36 && abs(step) <= abs(months) * 2 + 3
            if (fits) Home(sid, "$sid#${e.number}", next.pos, false) to abs(months) else null
        }.minByOrNull { it.second }?.first
    }

    private fun number(s: String): Double? = Regex("-?\\d+(\\.\\d+)?").matchAt(s, 0)?.value?.toDoubleOrNull()

    fun series(id: String): Series? =
        list("$SERIES WHERE s.id=? GROUP BY s.id", id) { it.series() }.firstOrNull()

    private fun Cursor.series() = Series(getString(0), getString(1), getInt(2), getInt(3), getInt(4))

    fun memberships(issueId: String): List<Membership> {
        val ids = list("SELECT DISTINCT event_id FROM event_item WHERE issue_id=?", issueId) { it.getString(0) }
        return events().filter { it.id in ids }.map { event ->
            val steps = steps(event.id)
            val at = steps.indexOfFirst { it.issue?.id == issueId }
            Membership(event, steps[at], steps.getOrNull(at - 1), steps.getOrNull(at + 1), steps.size)
        }
    }

    /** Mes USA (AAAAMM) más antiguo de estos números. Si ninguno tiene fecha, vale la del vecino más cercano de su serie. */
    fun published(issues: List<Issue>): Int {
        issues.filter { it.ym > 0 }.minOfOrNull { it.ym }?.let { return it }
        val first = issues.firstOrNull() ?: return 0
        val series = issuesOfSeries(first.seriesId)
        val at = series.indexOfFirst { it.id == first.id }
        return series.withIndex().filter { it.value.ym > 0 }.minByOrNull { abs(it.index - at) }?.value?.ym ?: (first.seriesYear * 100)
    }

    /** Qué leer antes y después de un evento. */
    fun reading(eventId: String): Reading = Reading(needs(eventId), continues(setOf(eventId)), null, null)

    /**
     * Qué leer antes y después de estos números. Si son parte de un evento, manda lo que ese evento necesita;
     * si no, los eventos por los que ha pasado su serie y a los que llega.
     */
    fun reading(issues: List<Issue>): Reading {
        if (issues.isEmpty()) return Reading(emptyList(), emptyList(), null, null)
        val ids = issues.map { it.id }.toSet()
        val seriesId = issues.groupingBy { it.seriesId }.eachCount().maxBy { it.value }.key
        val series = issuesOfSeries(seriesId)
        val at = series.indices.filter { series[it].id in ids }
        val (first, last) = at.first() to at.last()

        val roles = ids.chunked(400).flatMap { part ->
            list("SELECT event_id,role FROM event_item WHERE issue_id IN (${part.joinToString(",") { "?" }})", *part.toTypedArray()) { it.getString(0) to Role.of(it.getString(1)) }
        }.groupBy({ it.first }, { it.second }).mapValues { it.value.min() }
        val own = roles.filterValues { it == Role.MAIN }.keys.ifEmpty { roles.filterValues { it == Role.TIE }.keys }
        val before = roles.filter { it.value == Role.POST && it.key !in own }.keys.map { related(it, true, t(R.string.why_tells_after)) } + own.flatMap(::needs)
        val after = roles.filter { it.value == Role.PRE && it.key !in own }.keys.map { related(it, true, t(R.string.why_sets_up)) } + continues(own)
        if (roles.isNotEmpty()) return tidy(before, after, ids, own, series.getOrNull(first - 1), series.getOrNull(last + 1))

        // Fuera de los eventos: los más cercanos por los que pasa la misma serie.
        val place = series.withIndex().associate { it.value.id to it.index }
        val hits = list("SELECT x.event_id,x.issue_id FROM event_item x JOIN issue i ON i.id=x.issue_id WHERE i.series_id=?", seriesId) { it.getString(0) to place.getValue(it.getString(1)) }
            .groupBy({ it.first }, { it.second })
        fun passes(e: String) = hits.getValue(e).let { p -> val a = series[p.min()].number; val b = series[p.max()].number; if (a == b) t(R.string.why_at, a) else t(R.string.why_between, a, b) }
        val past = hits.filterValues { it.max() < first && first - it.max() <= NEAR }.entries.sortedByDescending { it.value.max() }.take(2).map { related(it.key, false, passes(it.key)) }
        val coming = hits.filterValues { it.min() > last && it.min() - last <= NEAR }.entries.sortedBy { it.value.min() }.take(2).map { related(it.key, false, passes(it.key)) }
        val year = published(issues) / 100
        val leads = list("SELECT c.event_id,c.why,c.issue_id FROM context c JOIN issue i ON i.id=c.issue_id WHERE i.series_id=?", seriesId) { Triple(it.getString(0), it.getString(1), it.getString(2)) }
            .filter { place.getValue(it.third) <= last && last - place.getValue(it.third) <= NEAR }.map { related(it.first, false, t(R.string.why_leads)) }.filter { it.event!!.year >= year && it.key !in past.map(Related::key) }
        return tidy(past, coming + leads, ids, emptySet(), series.getOrNull(first - 1), series.getOrNull(last + 1))
    }

    private fun tidy(before: List<Related>, after: List<Related>, ids: Set<String>, own: Set<String>, previous: Issue?, following: Issue?): Reading {
        fun List<Related>.clean() = sortedByDescending { it.must }.distinctBy { it.key }.filter { it.event?.id !in own && it.issue?.id !in ids }
        val b = before.clean()
        return Reading(b, after.clean().filter { a -> b.none { it.key == a.key } }.sortedBy { it.event?.ord }.take(4), previous, following)
    }

    private fun related(eventId: String, must: Boolean, why: String) =
        Related(events().first { it.id == eventId }, null, must, why, steps(eventId).filter { it.role == Role.MAIN }.mapNotNull { it.issue })

    private fun needs(eventId: String): List<Related> =
        list("SELECT needs,issue_id,must,${col("why")} FROM context WHERE event_id=? ORDER BY must DESC,pos", eventId) { c -> listOf(c.getString(0), c.getString(1), c.getString(2), c.getString(3)) }.map { (event, issue, must, why) ->
            if (event != null) related(event, must == "1", why!!) else Related(null, issue(issue!!), must == "1", why!!, emptyList())
        }

    /** Eventos que parten de alguno de los dados. */
    private fun continues(eventIds: Set<String>): List<Related> = eventIds.flatMap { id ->
        list("SELECT event_id,must FROM context WHERE needs=?", id) { it.getString(0) to (it.getInt(1) == 1) }
    }.map { (id, must) -> related(id, must, events().first { it.id == id }.summary) }

    fun editionsOf(issueId: String): List<Edition> =
        list("SELECT DISTINCT $EDITION FROM edition e JOIN issue_edition x ON x.edition_id=e.id WHERE x.issue_id=? ORDER BY e.book DESC, e.sort DESC", issueId) { it.edition() }

    fun edition(id: String): Edition? =
        list("SELECT $EDITION FROM edition e WHERE e.id=?", id) { it.edition() }.firstOrNull()

    fun editions(ids: Collection<String>): List<Edition> = ids.chunked(400).flatMap { part ->
        list("SELECT $EDITION FROM edition e WHERE e.id IN (${part.joinToString(",") { "?" }}) ORDER BY e.line, e.sort", *part.toTypedArray()) { it.edition() }
    }

    fun contents(editionId: String): List<Issue> =
        list("$ISSUE JOIN issue_edition x ON x.issue_id=i.id WHERE x.edition_id=? GROUP BY i.id ORDER BY MIN(x.story), i.pos", editionId) { it.issue() }

    /** Números USA de cada una de las ediciones dadas. */
    fun issuesByEdition(editionIds: Collection<String>): Map<String, Set<String>> = editionIds.chunked(400).flatMap { part ->
        list("SELECT edition_id,issue_id FROM issue_edition WHERE edition_id IN (${part.joinToString(",") { "?" }})", *part.toTypedArray()) { it.getString(0) to it.getString(1) }
    }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }

    /** Ediciones con ese código de barras. Puede haber varias: la prensa comparte código en toda la serie. */
    fun editionsByCode(code: String): List<Edition> =
        list("SELECT $EDITION FROM isbn b JOIN edition e ON e.id=b.edition_id WHERE b.code=? ORDER BY e.line, e.sort", code) { it.edition() }

    /** Autores cuyo nombre contiene todas las palabras; primero los que se llaman justo así y los más prolíficos. */
    private fun authors(words: List<String>): List<Author> =
        if (words.isEmpty() || words.all { it.length < 3 }) emptyList() else list(
            "SELECT $AUTHOR FROM author a WHERE ${words.joinToString(" AND ") { "(' '||a.key) LIKE ?" }} ORDER BY (' '||a.key LIKE ?) DESC, a.writes+a.draws DESC LIMIT 8",
            *words.map { "% $it%" }.toTypedArray(), "% ${words.joinToString(" ")}",
        ) { it.author() }

    private fun Cursor.author() = Author(getString(0), getString(1), getInt(2), getInt(3))

    fun author(id: String): Author? = list("SELECT $AUTHOR FROM author a WHERE a.key=?", id) { it.author() }.firstOrNull()

    /** Los que más números firman en el catálogo. */
    fun topAuthors(): List<Author> = list("SELECT $AUTHOR FROM author a ORDER BY a.writes+a.draws DESC LIMIT 12") { it.author() }

    /** Guionistas y dibujantes de estos números, del que más firma al que menos. */
    fun credits(issueIds: Collection<String>): Pair<List<Author>, List<Author>> {
        val all = issueIds.chunked(400).flatMap { part ->
            list("SELECT $AUTHOR,c.role FROM credit c JOIN author a ON a.id=c.author_id WHERE c.issue_id IN (${part.joinToString(",") { "?" }})", *part.toTypedArray()) { it.author() to it.getInt(4) }
        }
        fun of(role: Int) = all.filter { it.second == role }.groupingBy { it.first }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return of(1) to of(2)
    }

    /** Series en las que firma, de la más nueva a la más antigua. [role]: 0 todo, 1 guion, 2 dibujo. */
    fun runs(author: String, role: Int): List<Run> = list(
        "SELECT s.id,s.title,s.vol,s.year,COUNT(DISTINCT i.id),MIN(NULLIF(i.ym,0)),MAX(i.ym) FROM credit c JOIN author a ON a.id=c.author_id JOIN issue i ON i.id=c.issue_id " +
            "JOIN series s ON s.id=i.series_id WHERE a.key=? AND (?='0' OR c.role=CAST(? AS INT)) GROUP BY s.id ORDER BY MAX(i.ym) DESC, s.key", author, "$role", "$role",
    ) { Run(it.series(), it.getInt(5), it.getInt(6)) }

    /** Tomos españoles en los que firma al menos la mitad de los números, del más nuevo al más antiguo. */
    fun signed(author: String, role: Int): List<Signed> = list(
        "WITH mine AS (SELECT DISTINCT c.issue_id AS id FROM credit c JOIN author a ON a.id=c.author_id WHERE a.key=? AND (?='0' OR c.role=CAST(? AS INT))), " +
            "hits AS (SELECT x.edition_id AS id, COUNT(DISTINCT x.issue_id) AS n FROM issue_edition x JOIN mine ON mine.id=x.issue_id GROUP BY x.edition_id) " +
            "SELECT $EDITION,hits.n,(SELECT COUNT(DISTINCT issue_id) FROM issue_edition WHERE edition_id=e.id) AS total FROM hits JOIN edition e ON e.id=hits.id WHERE e.book=1 AND hits.n*2>=total ORDER BY e.sort DESC",
        author, "$role", "$role",
    ) { Signed(it.edition(), it.getInt(9), it.getInt(10)) }

    /** Números USA con esa fecha de portada. */
    fun issuesIn(p: Period): List<Issue> = list("$ISSUE WHERE i.ym BETWEEN CAST(? AS INT) AND CAST(? AS INT) ORDER BY i.ym, s.key, i.pos", "${p.from}", "${p.to}") { it.issue() }

    /** Ediciones españolas publicadas entonces, con su mes. */
    fun editionsIn(p: Period): List<Pair<Int, Edition>> =
        list("SELECT $EDITION,e.sort/1000 FROM edition e WHERE e.sort BETWEEN CAST(? AS INT) AND CAST(? AS INT) ORDER BY e.sort/1000, e.book DESC, e.line, e.sort", "${p.from * 1000}", "${p.to * 1000 + 999}") { it.getInt(9) to it.edition() }

    /** Busca «civil war 3», «Civil War #3», «marvel saga 24», «hickman» o «vengadores mayo 2012». */
    fun search(text: String): Results {
        val dated = Period.find(text, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))
        val plain = plain(text)
        if (dated == null) return plain
        val (period, rest) = dated
        val words = rest.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return plain.copy(period = period)
        fun title(col: String) = words.joinToString(" AND ") { "(' '||$col) LIKE ?" }
        val args = words.map { "% $it%" }.toTypedArray()
        val range = arrayOf("${period.from}", "${period.to}")
        // El resto puede ser el título o el autor.
        val issues = list(
            "$ISSUE WHERE i.ym BETWEEN CAST(? AS INT) AND CAST(? AS INT) AND ((${title("s.key")}) OR i.id IN (SELECT c.issue_id FROM credit c JOIN author a ON a.id=c.author_id WHERE ${title("a.key")})) ORDER BY (s.key=?) DESC, i.ym, s.key, i.pos LIMIT 80",
            *range, *args, *args, rest,
        ) { it.issue() }
        val editions = list(
            "SELECT $EDITION FROM edition e WHERE e.sort BETWEEN CAST(? AS INT) AND CAST(? AS INT) AND ${title("e.key")} ORDER BY e.book DESC, e.sort LIMIT 60",
            "${period.from * 1000}", "${period.to * 1000 + 999}", *args,
        ) { it.edition() }
        return plain.copy(
            issues = (plain.issues + issues).distinctBy { it.id }, editions = (plain.editions + editions).distinctBy { it.id },
            authors = (plain.authors + authors(words)).distinct(), period = period,
        )
    }

    private fun plain(text: String): Results {
        val words = key(text).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return Results()
        val number = Regex("#\\s*([0-9.]+)").find(text)?.groupValues?.get(1)
            ?: words.last().takeIf { words.size > 1 && it.all(Char::isDigit) }
        val nameWords = if (number != null && words.last() == key(number)) words.dropLast(1) else words

        fun like(col: String, w: List<String>) = w.joinToString(" AND ") { "(' '||$col) LIKE ?" }
        fun args(w: List<String>) = w.map { "% $it%" }.toTypedArray()
        val whole = nameWords.joinToString(" ")

        val issues = if (number == null) emptyList() else list(
            "$ISSUE WHERE i.number=? AND ${like("s.key", nameWords)} ORDER BY (s.key=?) DESC, " +
                "EXISTS(SELECT 1 FROM event_item x WHERE x.issue_id=i.id AND x.role='main') DESC, length(s.key), s.year DESC LIMIT 40",
            number, *args(nameWords), whole,
        ) { it.issue() }
        val series = list(
            "$SERIES WHERE ${like("s.key", words)} GROUP BY s.id ORDER BY (s.key=?) DESC, length(s.key), s.year DESC LIMIT 40",
            *args(words), words.joinToString(" "),
        ) { it.series() }
        val editions = list(
            "SELECT $EDITION FROM edition e WHERE ${like("e.key", words)}" +
                (if (number != null) " ORDER BY (e.num=?) DESC, e.book DESC, length(e.key)" else " ORDER BY e.book DESC, e.line, e.sort") + " LIMIT 60",
            *args(words), *(if (number != null) arrayOf(number) else emptyArray()),
        ) { it.edition() }
        val events = events().filter { e -> words.all { w -> " ${key(e.title + " " + e.original)}".contains(" $w") } }
        return Results(events, issues, series, editions, authors(words))
    }

    data class Results(
        val events: List<Event> = emptyList(),
        val issues: List<Issue> = emptyList(),
        val series: List<Series> = emptyList(),
        val editions: List<Edition> = emptyList(),
        val authors: List<Author> = emptyList(),
        val period: Period? = null,
    ) {
        val isEmpty get() = authors.isEmpty() && period == null && events.isEmpty() && issues.isEmpty() && series.isEmpty() && editions.isEmpty()
    }

    companion object {
        /** Distancia, en números, a la que un evento todavía es contexto de la serie. */
        private const val NEAR = 36
        private const val EVENT = "id,title,original,year,ord,summary,source,prev,next,summary_en"
        private const val AUTHOR = "a.key,a.name,a.writes,a.draws"
        private const val EDITION = "e.id,e.name,e.title,e.line,e.book,e.publisher,e.date,e.url,e.cover"
        private const val COLS = "i.id,s.id,s.title,s.vol,s.year,i.number,i.ym,i.cover"
        private const val ISSUE = "SELECT $COLS FROM issue i JOIN series s ON s.id=i.series_id"
        private const val SERIES = "SELECT s.id,s.title,s.vol,s.year,COUNT(i.id) FROM series s JOIN issue i ON i.series_id=s.id"
        private const val STEP = "SELECT x.event_id,x.pos,x.role,x.label,$COLS FROM event_item x " +
            "LEFT JOIN issue i ON i.id=x.issue_id LEFT JOIN series s ON s.id=i.series_id"

        /** ISBN o código de barras escrito de cualquier forma, como 13 cifras; nulo si no lo es. Algunos tomos llevan otro, que no empieza por 97. */
        fun barcode(text: String): String? {
            val t = text.uppercase().removePrefix("ISBN").filter { it != '-' && !it.isWhitespace() && it != ':' }
            fun check(d: String) = (10 - d.mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum() % 10) % 10
            return when {
                Regex("\\d{13}").matches(t) -> t.takeIf { check(t.take(12)) == t.last() - '0' }
                Regex("\\d{9}[\\dX]").matches(t) -> {
                    val sum = t.mapIndexed { i, c -> (10 - i) * if (c == 'X') 10 else c - '0' }.sum()
                    if (sum % 11 == 0) "978${t.take(9)}".let { it + check(it) } else null
                }
                else -> null
            }
        }

        /** Debe coincidir con `key()` de tools/build_catalog.py. */
        fun key(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace("&", " and ").replace(Regex("['’.]"), "")
            .replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
