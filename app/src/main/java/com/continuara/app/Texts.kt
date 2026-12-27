package com.continuara.app

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale

/** Textos en el idioma de la app, también para la capa de datos. La actividad los renueva cada vez que se crea. */
object Texts {
    private var res: Resources? = null
    var english = false
        private set

    /** Verdadero si el idioma ha cambiado. */
    fun use(resources: Resources): Boolean {
        val before = english
        res = resources
        english = resources.getString(R.string.lang) == "en"
        return before != english
    }

    fun get(id: Int, args: Array<out Any?>) = res?.let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }.orEmpty()
    fun plural(id: Int, count: Int, args: Array<out Any?>) = res?.getQuantityString(id, count, count, *args).orEmpty()
}

fun t(@StringRes id: Int, vararg args: Any?): String = Texts.get(id, args)
fun tn(@PluralsRes id: Int, count: Int, vararg args: Any?): String = Texts.plural(id, count, args)

/** Idioma propio de la app. Desde Android 13 lo guarda el sistema y también se cambia en sus ajustes. */
object Languages {
    /** Vacío: el del móvil. */
    val TAGS = listOf("", "es", "en")

    private fun prefs(context: Context) = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    fun current(context: Context): String =
        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else it[0].language }
        else prefs(context).getString("language", "").orEmpty()

    fun choose(context: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        else {
            prefs(context).edit().putString("language", tag).apply()
            (context as? Activity)?.recreate()
        }
    }

    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = current(base).ifEmpty { return base }
        return base.createConfigurationContext(Configuration(base.resources.configuration).apply { setLocales(LocaleList(Locale.forLanguageTag(tag))) })
    }
}
