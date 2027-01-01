package com.continuara.app

import com.continuara.app.data.Wiki
import com.continuara.app.data.Updates
import com.continuara.app.data.SynopsisRepo
import com.continuara.app.data.Scanner
import com.continuara.app.data.PlayScanner
import android.util.LruCache
import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.continuara.app.data.Catalog
import com.continuara.app.data.CatalogUpdate
import com.continuara.app.data.ComicVine
import com.continuara.app.data.CoverRepo
import com.continuara.app.data.UserStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class Services(context: Context) {
    val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", "ShelfAware/1.8.1 (Android)").build()) }.build()
    val catalog = Catalog(context)
    val user = UserStore(context)
    private val wiki = Wiki(http)
    val synopses = SynopsisRepo(catalog, user, http, wiki)
    var scanner: Scanner = PlayScanner
    /** Lecturas recientes del catálogo: al volver a una pantalla, su contenido y su posición están ahí. */
    val recent = LruCache<String, Any>(60)
    val weekly = CatalogUpdate(catalog.store, catalog.build, http)
    val updates = Updates(context, catalog, user, wiki, weekly = weekly) { recent.evictAll() }
    val covers = CoverRepo(catalog, user, ComicVine(http), CoroutineScope(SupervisorJob() + Dispatchers.IO))
}

open class App : Application(), SingletonImageLoader.Factory {
    /** Las pruebas lo apagan para no salir a la red. */
    open val autoUpdate get() = true
    val services by lazy { Services(this) }

    override fun onCreate() {
        super.onCreate()
        Texts.use(resources)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { services.http })) }
        // En filesDir y no en caché: Android no borra las portadas guardadas para leer sin conexión.
        .diskCache { DiskCache.Builder().directory(noBackupFilesDir.resolve("covers")).maxSizeBytes(1_000_000_000).build() }
        .build()
}
