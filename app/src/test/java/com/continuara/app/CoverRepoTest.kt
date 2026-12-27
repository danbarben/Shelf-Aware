package com.continuara.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.continuara.app.data.Catalog
import com.continuara.app.data.ComicVine
import com.continuara.app.data.CoverRepo
import com.continuara.app.data.CvError
import com.continuara.app.data.UserStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CoverRepoTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val catalog = Catalog(context)
    private val user = UserStore(context)
    private val paths = mutableListOf<String>()
    private var issuesReply = ""

    private fun repo(): CoverRepo {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.path!!
                return MockResponse().setBody(if (request.path!!.startsWith("/api/issues")) issuesReply else SEARCH)
            }
        }
        user.updateKey("k")
        return CoverRepo(catalog, user, ComicVine(OkHttpClient(), server.url("/api/")), CoroutineScope(Dispatchers.IO), spacingMs = 0)
    }

    private fun waitFor(what: () -> Boolean) { val end = System.currentTimeMillis() + 5000; while (!what() && System.currentTimeMillis() < end) Thread.sleep(20) }

    @After fun close() = server.shutdown()

    @Test fun `elige el volumen de Marvel del ano correcto y guarda las portadas de toda la serie`() {
        issuesReply = ISSUES
        val issue = catalog.search("civil war 1").issues.first()
        val repo = repo()
        repo.want(issue)
        waitFor { user.covers.containsKey(issue.id) }
        assertEquals("https://img/1.jpg", user.covers[issue.id]?.url)
        assertTrue(user.covers.containsKey(catalog.search("civil war 2").issues.first().id))
        assertTrue(paths.last(), paths.last().contains("volume%3A200") || paths.last().contains("volume:200"))
        // Lo resuelto no se vuelve a pedir y sobrevive a reiniciar la app.
        val n = paths.size
        repo.want(issue); Thread.sleep(200)
        assertEquals(n, paths.size)
        assertTrue(UserStore(context).covers.containsKey(issue.id))
    }

    @Test fun `al llegar al limite se detiene y lo cuenta`() {
        issuesReply = """{"status_code":107,"error":"Rate limit"}"""
        val repo = repo()
        repo.want(catalog.search("civil war 1").issues.first())
        waitFor { repo.problem != null }
        assertEquals(CvError.Kind.LIMIT, repo.problem?.kind)
        val n = paths.size
        repo.want(catalog.search("house of m 1").issues.first()); Thread.sleep(200)
        assertEquals(n, paths.size)
    }

    @Test fun `rechaza una clave no valida`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("""{"error":"Invalid API Key","status_code":100,"results":[]}""")
        }
        val api = ComicVine(OkHttpClient(), server.url("/api/"))
        val kind = try { api.check("x"); null } catch (e: CvError) { e.kind }
        assertEquals(CvError.Kind.KEY, kind)
    }

    @Test fun `leidos y coleccion se guardan`() {
        user.toggleRead("a#1"); user.toggleOwned("t1"); user.toggleOwned("t2"); user.toggleOwned("t2")
        val again = UserStore(context)
        assertTrue(again.read.containsKey("a#1")); assertTrue(again.owned.containsKey("t1")); assertFalse(again.owned.containsKey("t2"))
    }

    private companion object {
        const val SEARCH = """{"status_code":1,"number_of_total_results":3,"results":[
            {"id":100,"name":"Civil War","start_year":"2015","publisher":{"name":"Marvel"},"count_of_issues":5},
            {"id":150,"name":"Civil War","start_year":"2006","publisher":{"name":"Panini Comics"},"count_of_issues":7},
            {"id":200,"name":"Civil War","start_year":"2006","publisher":{"name":"Marvel"},"count_of_issues":7}]}"""
        const val ISSUES = """{"status_code":1,"number_of_total_results":2,"results":[
            {"issue_number":"1","image":{"medium_url":"https://img/1.jpg"},"site_detail_url":"https://cv/1"},
            {"issue_number":"2","image":{"medium_url":"https://img/2.jpg"},"site_detail_url":"https://cv/2"}]}"""
    }
}
