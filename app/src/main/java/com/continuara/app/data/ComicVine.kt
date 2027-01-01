package com.continuara.app.data

import com.continuara.app.R
import com.continuara.app.t
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

class CvError(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { KEY, LIMIT, NETWORK }
}

/** Cliente mínimo de https://comicvine.gamespot.com/api (uso no comercial, 200 peticiones/hora y recurso). */
class ComicVine(private val http: OkHttpClient, private val base: HttpUrl = "https://comicvine.gamespot.com/api/".toHttpUrl()) {

    data class CvIssue(val number: String, val image: String, val page: String)
    private data class Volume(val id: Long, val name: String, val year: Int, val publisher: String, val count: Int)

    private fun get(key: String, path: String, vararg params: Pair<String, String>): JSONObject {
        val url = base.newBuilder().addPathSegments(path).apply {
            addQueryParameter("api_key", key)
            addQueryParameter("format", "json")
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder().url(url).header("User-Agent", "ShelfAware/1.8.1 (Android)").build()
        try {
            http.newCall(request).execute().use { r ->
                if (r.code == 401) throw CvError(CvError.Kind.KEY, t(R.string.cv_unknown))
                if (r.code == 420 || r.code == 429) throw CvError(CvError.Kind.LIMIT, t(R.string.cv_limit))
                if (!r.isSuccessful) throw CvError(CvError.Kind.NETWORK, t(R.string.cv_answered, r.code))
                val json = JSONObject(r.body!!.string())
                when (json.optInt("status_code")) {
                    1 -> return json
                    100 -> throw CvError(CvError.Kind.KEY, t(R.string.cv_unknown))
                    107 -> throw CvError(CvError.Kind.LIMIT, t(R.string.cv_limit))
                    else -> throw CvError(CvError.Kind.NETWORK, json.optString("error"))
                }
            }
        } catch (e: IOException) {
            throw CvError(CvError.Kind.NETWORK, t(R.string.cv_offline))
        } catch (e: org.json.JSONException) {
            throw CvError(CvError.Kind.NETWORK, t(R.string.cv_odd))
        }
    }

    fun check(key: String) { get(key, "publisher/4010-31/", "field_list" to "id") }

    /** Devuelve el id del volumen que mejor encaja, o 0 si ninguno es fiable. */
    fun findVolume(key: String, title: String, year: Int, beforeCall: () -> Unit): Long {
        beforeCall()
        val byText = volumes(get(key, "search/", "resources" to "volume", "query" to title, "limit" to "50", "field_list" to VOLUME))
        best(byText, title, year)?.let { return it }
        // Los nombres muy comunes («Thor») necesitan el listado filtrado.
        val name = title.replace(Regex("[,:|]"), " ").replace(Regex("\\s+"), " ").trim()
        for (page in 0 until 3) {
            beforeCall()
            val json = get(key, "volumes/", "filter" to "name:$name", "limit" to "100", "offset" to "${page * 100}", "field_list" to VOLUME)
            best(volumes(json), title, year)?.let { return it }
            if ((page + 1) * 100 >= json.optInt("number_of_total_results")) break
        }
        return 0
    }

    private fun volumes(json: JSONObject): List<Volume> {
        val a = json.optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).map(a::getJSONObject).map {
            Volume(
                it.getLong("id"), it.optString("name"), it.optString("start_year").take(4).toIntOrNull() ?: 0,
                it.optJSONObject("publisher")?.optString("name").orEmpty(), it.optInt("count_of_issues"),
            )
        }
    }

    private fun best(all: List<Volume>, title: String, year: Int): Long? = all
        .filter { same(it.name) == same(title) && it.publisher.contains("Marvel", true) && (year == 0 || abs(it.year - year) <= 1) }
        .minWithOrNull(compareBy({ abs(it.year - year) }, { -it.count }))?.id

    private fun same(s: String) = Catalog.key(s).removePrefix("the ").replace(" ", "")

    fun issues(key: String, volume: Long, beforeCall: () -> Unit): List<CvIssue> {
        val out = mutableListOf<CvIssue>()
        while (true) {
            beforeCall()
            val json = get(
                key, "issues/", "filter" to "volume:$volume", "limit" to "100", "offset" to "${out.size}",
                "sort" to "cover_date:asc", "field_list" to "id,issue_number,image,site_detail_url",
            )
            val a = json.optJSONArray("results") ?: break
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                val image = it.optJSONObject("image")
                out += CvIssue(
                    it.optString("issue_number"),
                    image?.optString("medium_url").orEmpty(),
                    it.optString("site_detail_url"),
                )
            }
            if (a.length() == 0 || out.size >= json.optInt("number_of_total_results")) break
        }
        return out
    }

    private companion object { const val VOLUME = "id,name,start_year,publisher,count_of_issues" }
}
