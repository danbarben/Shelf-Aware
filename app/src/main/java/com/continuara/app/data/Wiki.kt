package com.continuara.app.data

import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

/** Consulta la API pública de Marvel Database (textos CC BY-SA). Lanza [IOException] si no hay respuesta útil. */
class Wiki(private val http: OkHttpClient, private val api: HttpUrl = "https://marvel.fandom.com/api.php".toHttpUrl()) {

    /** Un número USA publicado o anunciado. [ym] es su fecha de portada. */
    data class Entry(val page: String, val series: String, val vol: Int, val number: String, val ym: Int, val image: String = "")

    private fun query(vararg params: Pair<String, String>): JSONObject {
        val form = FormBody.Builder().add("action", "query").add("format", "json").add("formatversion", "2")
        params.forEach { (k, v) -> form.add(k, v) }
        http.newCall(Request.Builder().url(api).post(form.build()).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Marvel Database respondió ${it.code}")
            try {
                val json = JSONObject(it.body!!.string())
                if (json.has("error")) throw IOException(json.getJSONObject("error").optString("info"))
                return json
            } catch (e: JSONException) { throw IOException(e) }
        }
    }

    /** Texto de cada página que exista, con el título pedido como clave. */
    fun pages(titles: List<String>): Map<String, String> {
        val q = query("prop" to "revisions", "rvprop" to "content", "rvslots" to "main", "redirects" to "1", "titles" to titles.joinToString("|")).optJSONObject("query") ?: return emptyMap()
        val moved = hashMapOf<String, String>()
        for (list in listOf("normalized", "redirects")) q.optJSONArray(list)?.let { a ->
            for (i in 0 until a.length()) moved[a.getJSONObject(i).getString("from")] = a.getJSONObject(i).getString("to")
        }
        val text = hashMapOf<String, String>()
        q.optJSONArray("pages")?.let { a ->
            for (i in 0 until a.length()) {
                val p = a.getJSONObject(i)
                p.optJSONArray("revisions")?.optJSONObject(0)?.optJSONObject("slots")?.optJSONObject("main")?.optString("content")?.let { text[p.getString("title")] = it }
            }
        }
        return buildMap {
            for (t in titles) {
                var to = t
                repeat(3) { to = moved[to] ?: to }
                text[to]?.let { put(t, it) }
            }
        }
    }

    /** Todos los números sueltos con esa fecha de portada; deja fuera recopilatorios, reediciones y cómics solo digitales. */
    fun month(ym: Int): List<Entry> {
        val found = linkedMapOf<String, Entry>()
        val images = hashMapOf<String, String>()
        var next = emptyMap<String, String>()
        for (round in 0 until 12) {
            val json = query(
                "generator" to "categorymembers", "gcmtitle" to "Category:${ym / 100}, ${MONTHS[ym % 100 - 1]} Cover Date", "gcmlimit" to "200", "gcmnamespace" to "0",
                "prop" to "pageimages", "piprop" to "thumbnail", "pithumbsize" to "400", "pilimit" to "50", *next.toList().toTypedArray(),
            )
            json.optJSONObject("query")?.optJSONArray("pages")?.let { a ->
                for (i in 0 until a.length()) {
                    val p = a.getJSONObject(i)
                    val title = p.getString("title")
                    p.optJSONObject("thumbnail")?.optString("source")?.takeIf { it.startsWith("https://") }?.let { images[title] = it }
                    if (title !in found) entry(title, ym)?.let { found[title] = it }
                }
            }
            val more = json.optJSONObject("continue") ?: break
            next = more.keys().asSequence().associateWith { more.getString(it) }
        }
        return found.values.map { it.copy(image = images[it.page].orEmpty()) }
    }

    companion object {
        val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        private val NAME = Regex("(.+) Vol (\\d+) (-?\\d\\S*[^\\s:])|(.+) Vol (\\d+) (\\d)")
        private val SKIP = Regex(
            "\\b(TPB|HC|GN|Omnibus|Infinity Comic|Facsimile|Magazine|Ashcan|Collection|Gallery Edition|Treasury|Art of|Poster|Sketchbook|Handbook|Previews|True Believers|Masterworks)\\b",
            RegexOption.IGNORE_CASE,
        )

        fun entry(page: String, ym: Int): Entry? {
            val g = NAME.matchEntire(page)?.groupValues ?: return null
            if (SKIP.containsMatchIn(page)) return null
            val (title, vol, number) = if (g[1].isNotEmpty()) g.subList(1, 4) else g.subList(4, 7)
            return Entry(page, title, vol.toInt(), number, ym)
        }

        /**
         * Páginas donde puede estar un número. Los volúmenes no siempre se cuentan igual en cada fuente,
         * así que se prueban varios y luego decide la fecha: ver [matches].
         */
        fun candidates(issue: Issue): List<String> {
            val title = issue.seriesTitle.replace(Regex("^(The|A) "), "").replace(Regex("(?<=[a-z]) The(?= )"), " the")
            val vol = issue.vol.coerceAtLeast(1)
            return (listOf(vol) + (vol + 1..vol + 4) + (vol - 1)).filter { it > 0 }.map { "$title Vol $it ${issue.number.ifEmpty { "1" }}" }
        }

        /** La fecha de la página debe cuadrar con la del número: así no se cuela la sinopsis de otra época. */
        fun matches(text: String, issue: Issue): Boolean {
            val year = field(text, "Year").toIntOrNull() ?: return false
            val month = MONTHS.indexOf(field(text, "Month"))
            if (issue.ym > 0) return abs(year * 12 + (if (month < 0) 5 else month) - (issue.ym / 100 * 12 + issue.ym % 100 - 1)) <= 3
            if (issue.seriesYear <= 0) return false
            return year >= issue.seriesYear - 1 && year <= issue.seriesYear + 2 + (issue.number.toDoubleOrNull() ?: 1.0) / 9
        }

        /** Un campo de la plantilla del número, sin marcas de wiki. */
        fun field(text: String, name: String): String {
            val raw = Regex("(?ms)^\\|\\s*$name\\s*=[ \\t]*(.*?)(?=^\\|\\s*[\\w\\-]+\\s*=|^\\}\\}|\\z)").find(text)?.groupValues?.get(1) ?: return ""
            return raw.replace(Regex("(?s)<ref[^>/]*/>|<ref.*?</ref>|<!--.*?-->|\\[\\[(?:File|Image):.*?\\]\\]"), "")
                .replace(Regex("\\{\\{[^{}|]*\\|((?:\\[\\[[^\\]]*\\]\\]|[^{}|])*)[^{}]*\\}\\}"), "$1")
                .replace(Regex("\\[\\[(?:[^\\]|]*\\|)?([^\\]]*)\\]\\]"), "$1")
                .replace(Regex("\\{\\{[^{}]*\\}\\}|<[^>]+>|'{2,}|={2,}[^=\\n]*={2,}|https?://\\S+"), "")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("•", " ")
                .replace(Regex("\\s+"), " ").trim()
        }
    }
}
