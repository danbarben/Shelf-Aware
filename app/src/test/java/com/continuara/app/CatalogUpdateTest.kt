package com.continuara.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.continuara.app.data.Catalog
import com.continuara.app.data.CatalogUpdate
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

/** El catálogo semanal: se descarga, se comprueba y se estrena al volver a abrir la app. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class CatalogUpdateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val files = hashMapOf<String, ByteArray>()
    private val asked = mutableListOf<String>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val name = request.path!!.removePrefix("/"); asked += name
                return files[name]?.let { MockResponse().setBody(Buffer().write(it)) } ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun update(c: Catalog) = CatalogUpdate(c.store, c.build, OkHttpClient(), server.url("/"))

    /** Publica el catálogo de la app con el evento Asedio cambiado de nombre. */
    private fun publish(version: String, built: Int, sql: String = "UPDATE event SET title='Asedio nuevo' WHERE title='Asedio'", sha: String? = null) {
        val f = File.createTempFile("cat", ".db")
        context.assets.open("catalog.db").use { i -> f.outputStream().use { i.copyTo(it) } }
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(sql) }
        val bytes = f.readBytes()
        val sum = sha ?: MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        files["catalogo-$version.db.gz"] = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(bytes) } }.toByteArray()
        files["catalogo-v1.json"] = """{"version":"$version","built":$built,"sha256":"$sum"}""".toByteArray()
    }

    private fun titles(c: Catalog) = c.events().map { it.title }

    @Test fun `se descarga una vez y se estrena al volver a abrir`() {
        val now = Catalog(context)
        val u = update(now)
        runBlocking { u.check() }; assertFalse("sin nada publicado no pasa nada", u.waiting)
        publish("aaaaaaaaaaaa", now.build.built + 10)
        runBlocking { u.check() }
        assertTrue(u.waiting); assertTrue("Asedio" in titles(now)); assertFalse("Asedio nuevo" in titles(now))
        asked.clear(); runBlocking { u.check() }
        assertEquals(listOf("catalogo-v1.json"), asked); assertTrue(u.waiting)

        val next = Catalog(context)
        assertEquals("aaaaaaaaaaaa", next.version); assertTrue("Asedio nuevo" in titles(next))
        assertFalse(update(next).waiting)
        asked.clear(); runBlocking { update(next).check() }; assertEquals(listOf("catalogo-v1.json"), asked)
        // Se sigue pudiendo ampliar con números USA y no quedan restos.
        next.add(emptyList())
        assertEquals(1, context.noBackupFilesDir.listFiles()!!.count { it.name.endsWith(".db") })
        assertTrue(context.noBackupFilesDir.listFiles()!!.none { it.name.startsWith("tmp-") })
    }

    @Test fun `un catalogo viejo, cortado o incompleto se descarta`() {
        val now = Catalog(context)
        val u = update(now)
        publish("bbbbbbbbbbbb", now.build.built - 10); runBlocking { u.check() }; assertFalse(u.waiting)
        publish("cccccccccccc", now.build.built + 10, sha = "0".repeat(64)); assertThrows(IOException::class.java) { runBlocking { u.check() } }
        publish("dddddddddddd", now.build.built + 10, sql = "DROP TABLE isbn"); assertThrows(IOException::class.java) { runBlocking { u.check() } }
        publish("eeeeeeeeeeee", now.build.built + 10); files["catalogo-eeeeeeeeeeee.db.gz"] = files.getValue("catalogo-eeeeeeeeeeee.db.gz").copyOf(5000)
        assertThrows(IOException::class.java) { runBlocking { u.check() } }
        publish("../../aaaaaa", now.build.built + 10); assertThrows(IOException::class.java) { runBlocking { u.check() } }
        assertFalse(u.waiting); assertEquals(now.version, Catalog(context).version)
    }

    @Test fun `si el descargado se pierde vuelve el de la app`() {
        val now = Catalog(context)
        publish("ffffffffffff", now.build.built + 10); runBlocking { update(now).check() }
        now.store.file("ffffffffffff").writeBytes(ByteArray(10_000))
        assertEquals(now.version, Catalog(context).version)
    }
}
