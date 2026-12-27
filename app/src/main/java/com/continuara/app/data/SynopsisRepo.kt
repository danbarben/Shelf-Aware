package com.continuara.app.data

import com.continuara.app.Texts
import java.net.URLEncoder
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.Charset
import kotlin.coroutines.resume

/** [url]: página de la que sale el texto, para citarla y poder leerla entera. */
data class Synopsis(val text: String, val kind: Kind, val url: String = "") {
    /** PRESS: presentación de la editorial, sin destripes. PLOT y SITE cuentan la historia entera: solo se enseña el arranque. */
    enum class Kind(val spoilers: Boolean = false, val english: Boolean = false) {
        OWN, SITE(spoilers = true), PRESS, PLOT(spoilers = true), PRESS_EN(english = true), PLOT_EN(spoilers = true, english = true);

        fun translated() = when (this) { PRESS_EN -> PRESS; PLOT_EN -> PLOT; else -> this }
    }
    val spoilers get() = kind.spoilers

    /** El planteamiento: las primeras frases, sin pasar de [max] letras. */
    fun brief(max: Int = 240): String {
        if (!spoilers || text.length <= max) return text
        val flat = text.replace('\n', ' ')
        val end = Regex("[.!?…](?=\\s)").findAll(flat).map { it.range.last + 1 }.takeWhile { it <= max }.lastOrNull()
        return if (end != null && end >= 40) flat.take(end) else flat.take(max).substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"
    }
}

fun interface Translator { suspend fun toSpanish(text: String): String? }

/** Traduce en el propio móvil. El modelo (unos 30 MB) se descarga una sola vez y solo con wifi. */
object DeviceTranslator : Translator {
    private val client by lazy {
        Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.SPANISH).build())
    }

    override suspend fun toSpanish(text: String): String? = suspendCancellableCoroutine { c ->
        try {
            client.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build())
                .onSuccessTask { client.translate(text) }
                .addOnCompleteListener { if (c.isActive) c.resume(if (it.isSuccessful) it.result else null) }
        } catch (_: Exception) { if (c.isActive) c.resume(null) }
    }
}

/** Sinopsis de un número: la incluida en la app, la guardada en el móvil o la de su ficha. */
class SynopsisRepo(
    private val catalog: Catalog,
    private val user: UserStore,
    private val http: OkHttpClient,
    private val wiki: Wiki,
    var translator: Translator = DeviceTranslator,
    private val site: HttpUrl = "https://fichas.universomarvel.com/".toHttpUrl(),
) {
    sealed interface Result {
        data class Found(val synopsis: Synopsis) : Result
        data object None : Result
        data object Offline : Result
    }

    fun local(issue: Issue): Synopsis? = catalog.synopsis(issue.id)?.let { Synopsis(it, Synopsis.Kind.OWN, issue.page.orEmpty()) } ?: user.synopsis(slot(issue))

    /** Cada idioma guarda la suya. */
    private fun slot(issue: Issue) = if (Texts.english) "en:${issue.id}" else issue.id

    suspend fun get(issue: Issue): Result = withContext(Dispatchers.IO) {
        val saved = local(issue)
        if (saved != null && (!saved.kind.english || Texts.english)) return@withContext Result.Found(saved)
        val found = saved ?: try { search(issue) } catch (_: IOException) { return@withContext Result.Offline } ?: return@withContext Result.None
        val done = if (!found.kind.english || Texts.english) found
        else translator.toSpanish(found.text.take(LONGEST))?.let { found.copy(text = it, kind = found.kind.translated()) } ?: found
        user.saveSynopsis(slot(issue), done)
        Result.Found(done)
    }

    /** De mejor a peor: sinopsis en español, presentación de la editorial y, si no hay otra cosa, el argumento completo. */
    private fun search(issue: Issue): Synopsis? {
        var broken: IOException? = null
        val site = issue.page?.let { url -> try { parse(fetch(issue.cover), url) } catch (e: IOException) { broken = e; null } }
        if (site?.kind == Synopsis.Kind.SITE && !Texts.english) return site
        val exact = catalog.wikiPage(issue.id)
        val titles = exact?.let(::listOf) ?: Wiki.candidates(issue)
        val pages = try { wiki.pages(titles) } catch (e: IOException) { broken = e; emptyMap() }
        val hit = titles.firstOrNull { t -> pages[t]?.let { exact != null || Wiki.matches(it, issue) } == true }
        val text = hit?.let(pages::get).orEmpty()
        val url = hit?.let { "https://marvel.fandom.com/wiki/" + URLEncoder.encode(it.replace(' ', '_'), "UTF-8") }.orEmpty()
        val press = calm(Wiki.field(text, "Solicit"))
        if (press.length >= 60) return Synopsis(press, Synopsis.Kind.PRESS_EN, url)
        if (site != null && site.kind != Synopsis.Kind.SITE) return site
        val plot = Wiki.field(text, "Synopsis1")
        if (plot.length >= 60) return Synopsis(plot, Synopsis.Kind.PLOT_EN, url)
        if (site != null) return site
        broken?.let { throw it }
        return null
    }

    private fun fetch(ref: String): String =
        http.newCall(Request.Builder().url(site.newBuilder().addPathSegments("$ref.html").build()).build()).execute().use {
            if (it.code == 404) return ""
            if (!it.isSuccessful) throw IOException("${it.code}")
            it.body!!.bytes().toString(Charset.forName("windows-1252"))
        }

    companion object {
        private const val LONGEST = 3000
        private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
        private val SECTION = Regex("Sinopsis</(.*?)(?=Ediciones Españolas|Equipo Creativo|$)", RegexOption.DOT_MATCHES_ALL)
        private val ENGLISH = Regex("<!--\\s*TEXTO EN INGL.S \\(Descripci[^)]*\\)(.*?)FIN DE TEXTO", RegexOption.DOT_MATCHES_ALL)

        /** Lee una ficha USA. Prefiere la sinopsis en español y, si está vacía, la presentación en inglés de la editorial. */
        fun parse(page: String, url: String = ""): Synopsis? {
            val spanish = SECTION.findAll(page.replace(COMMENT, "")).map { plain("<" + it.groupValues[1]) }.filter { it.length >= 25 }.joinToString("\n")
            if (spanish.isNotEmpty()) return Synopsis(spanish, Synopsis.Kind.SITE, url)
            return ENGLISH.findAll(page).map { plain(it.groupValues[1]).lineSequence().filter { l -> l.length > 40 }.joinToString(" ") }
                .filter { it.length >= 60 }.minByOrNull { it.length }?.let { Synopsis(it, Synopsis.Kind.PRESS_EN, url) }
        }

        /** La editorial a veces grita: en mayúsculas se lee peor y se traduce mal. */
        fun calm(text: String): String {
            val letters = text.count { it.isLetter() }
            if (letters == 0 || text.count { it.isUpperCase() } < letters * 0.6) return text
            return Regex("(^|[.!?…]\\s+)(\\p{L})").replace(text.lowercase()) { it.groupValues[1] + it.groupValues[2].uppercase() }
        }

        private fun plain(html: String): String {
            val cut = html.replace(Regex("[\\r\\n\\t]+"), " ").replace(Regex("(?i)<br\\s*/?>|</p>|</tr>|</li>|<li>"), "\n").replace(Regex("<[^>]*>?"), "")
            return androidx.core.text.HtmlCompat.fromHtml(cut.replace("\n", "<br>"), androidx.core.text.HtmlCompat.FROM_HTML_MODE_LEGACY).toString().lines().map { it.replace(Regex("[ \\u00a0]+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        }
    }
}
