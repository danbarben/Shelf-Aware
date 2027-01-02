package com.continuara.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.source
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Qué catálogo toca abrir: el que viaja con la app o uno descargado más nuevo. */
class CatalogStore(private val context: Context) {
    /** [built]: cuándo se construyó, en minutos desde 1970. */
    data class Build(val version: String, val built: Int)

    private val prefs = context.getSharedPreferences("catalogo", Context.MODE_PRIVATE)
    val dir: File = context.noBackupFilesDir
    val bundled = context.assets.open("catalog.version").bufferedReader().use { it.readLines() }.let { Build(it[0].trim(), it.getOrNull(1)?.trim()?.toIntOrNull() ?: 0) }
    fun file(version: String) = File(dir, "catalog-$version.db")

    /** El descargado, si está entero y es más nuevo que el de la app. */
    fun downloaded(): Build? = prefs.getString("version", null)?.let { Build(it, prefs.getInt("built", 0)) }
        ?.takeIf { it.built > bundled.built && it.version != bundled.version && file(it.version).exists() }

    /** Prepara el archivo que se va a usar y borra los demás. */
    fun open(): Pair<Build, File> {
        val build = downloaded()?.takeIf { usable(file(it.version), deep = false) } ?: bundled
        val file = file(build.version)
        dir.listFiles { f -> f.name.startsWith("catalog-") && !f.name.startsWith(file.name) }?.forEach { it.delete() }
        if (!file.exists()) {
            val tmp = File(dir, "tmp-catalog")
            context.assets.open("catalog.db").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            check(tmp.renameTo(file)) { "No se pudo preparar el catálogo" }
        }
        return build to file
    }

    /** Deja un catálogo ya comprobado listo para el próximo arranque. */
    fun keep(build: Build, from: File) {
        if (!from.renameTo(file(build.version))) throw IOException("No se pudo guardar el catálogo")
        prefs.edit().putString("version", build.version).putInt("built", build.built).commit()
    }

    /** Con todo lo que esta versión de la app sabe leer y, si [deep], revisado de arriba abajo: tarda, así que solo al descargarlo. */
    fun usable(file: File, deep: Boolean = true): Boolean = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS) { throw SQLiteException("dañado") }.use { db ->
            (!deep || db.rawQuery("PRAGMA quick_check(1)", null).use { it.moveToFirst() && it.getString(0) == "ok" }) &&
                NEEDS.all { (table, columns) -> db.rawQuery("SELECT $columns FROM $table LIMIT 1", null).use { it.moveToFirst() } }
        }
    } catch (_: SQLiteException) { false }

    private companion object {
        val NEEDS = mapOf(
            "series" to "id,title,key,vol,year", "issue" to "id,series_id,number,ym,pos,cover", "edition" to "id,name,title,line,book,publisher,date,url,num,key,sort,cover",
            "issue_edition" to "issue_id,edition_id,story", "isbn" to "code,edition_id", "event" to "id,title,original,year,ord,summary,source,prev,next,summary_en",
            "event_item" to "event_id,pos,issue_id,label,role", "stage" to "pos,title,title_en,text,text_en", "context" to "event_id,pos,must,needs,issue_id,why,why_en", "synopsis" to "issue_id,text,text_en",
            "author" to "id,key,name,writes,draws", "credit" to "issue_id,author_id,role",
        )
    }
}

/**
 * Catálogo semanal: tomos españoles, eventos y lecturas. Lo publica la tarea `catalogo.yml` del repositorio.
 * Aquí solo se descarga; se estrena al volver a abrir la app, para no cambiar nada mientras se lee.
 */
class CatalogUpdate(
    private val store: CatalogStore,
    private val current: CatalogStore.Build,
    private val http: OkHttpClient,
    private val base: HttpUrl = "https://github.com/danbarben/Shelf-Aware/releases/download/catalogo/".toHttpUrl(),
) {
    /** Hay uno nuevo guardado a la espera del próximo arranque. */
    var waiting by mutableStateOf(store.downloaded().let { it != null && it.built > current.built && it.version != current.version })
        private set

    /** Lanza [IOException] si no hay red o si lo descargado no es de fiar; el catálogo en uso no se toca. */
    suspend fun check() {
        waiting = withContext(Dispatchers.IO) { fetch() }
    }

    private fun fetch(): Boolean {
        val card = body("catalogo-v$SCHEMA.json") { it.source().buffer().run { request(LIMIT_CARD); buffer.readUtf8() } } ?: return waiting
        val (build, sha) = try {
            JSONObject(card).run { CatalogStore.Build(getString("version"), getInt("built")) to getString("sha256") }
        } catch (e: JSONException) { throw IOException(e) }
        if (!Regex("[0-9a-f]{12}").matches(build.version)) throw IOException("Versión errónea")
        val best = store.downloaded()?.takeIf { it.built > current.built } ?: current
        if (build.version == best.version || build.built <= best.built) return best.version != current.version

        val tmp = File(store.dir, "tmp-download")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            body("catalogo-${build.version}.db.gz") { raw ->
                tmp.outputStream().use { out ->
                    val input = GZIPInputStream(raw)
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > LIMIT) throw IOException("Catálogo demasiado grande")
                        digest.update(buffer, 0, n); out.write(buffer, 0, n)
                    }
                }
            } ?: return waiting
            if (digest.digest().joinToString("") { "%02x".format(it) } != sha) throw IOException("El catálogo no ha llegado entero")
            if (!store.usable(tmp)) throw IOException("Catálogo no válido")
            store.keep(build, tmp)
            return true
        } finally { tmp.delete(); File(tmp.path + "-journal").delete() }
    }

    /** Nulo si aún no se ha publicado nada con ese nombre. */
    private fun <T> body(name: String, use: (InputStream) -> T): T? =
        http.newCall(Request.Builder().url(base.resolve(name)!!).build()).execute().use { r ->
            if (r.code == 404) null else if (!r.isSuccessful) throw IOException("HTTP ${r.code}") else use(r.body!!.byteStream())
        }

    private companion object {
        /** Sube cuando cambian las tablas: así una app antigua nunca recibe un catálogo que no entiende. */
        const val SCHEMA = 1
        const val LIMIT = 80_000_000L
        const val LIMIT_CARD = 4_000L
    }
}
