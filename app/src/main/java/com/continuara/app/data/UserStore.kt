package com.continuara.app.data

import androidx.compose.runtime.mutableIntStateOf
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Lo que el lector marca: leídos, colección y clave de Comic Vine. Vive en el móvil. */
class UserStore(context: Context) {
    private val helper = object : SQLiteOpenHelper(context, "user.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE mark(kind TEXT, id TEXT, at INTEGER, PRIMARY KEY(kind,id))")
            db.execSQL("CREATE TABLE cover(issue_id TEXT PRIMARY KEY, url TEXT, page TEXT)")
            db.execSQL(CODE)
            db.execSQL(SYNOPSIS)
            db.execSQL("CREATE TABLE volume(series_id TEXT PRIMARY KEY, cv_id INTEGER, at INTEGER)")
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
            if (old < 2) db.execSQL(CODE)
            if (old < 3) db.execSQL(SYNOPSIS)
        }
    }
    private val db get() = helper.writableDatabase
    private val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    val read = mutableStateMapOf<String, Unit>()
    val owned = mutableStateMapOf<String, Unit>()
    val covers = mutableStateMapOf<String, CoverRef>()

    /** Último cómic marcado como leído. */
    var lastRead by mutableStateOf<String?>(null)
        private set

    var apiKey by mutableStateOf(prefs.getString("cv_key", "").orEmpty())
        private set

    data class CoverRef(val url: String, val page: String)

    init {
        db.rawQuery("SELECT kind,id FROM mark", null).use { c ->
            while (c.moveToNext()) (if (c.getString(0) == "read") read else owned)[c.getString(1)] = Unit
        }
        findLastRead()
        db.rawQuery("SELECT issue_id,url,page FROM cover", null).use { c ->
            while (c.moveToNext()) covers[c.getString(0)] = CoverRef(c.getString(1), c.getString(2))
        }
    }

    /** 0: como el móvil, 1: claro, 2: oscuro. */
    var theme by mutableIntStateOf(prefs.getInt("theme", 0))
        private set

    fun updateTheme(value: Int) {
        theme = value
        prefs.edit().putInt("theme", value).apply()
    }

    fun updateKey(value: String) {
        apiKey = value.trim()
        prefs.edit().putString("cv_key", apiKey).apply()
        db.delete("volume", "cv_id=0", null)
    }

    fun toggleRead(id: String) {
        toggle("read", read, id)
        findLastRead()
    }

    private fun findLastRead() {
        lastRead = db.rawQuery("SELECT id FROM mark WHERE kind='read' ORDER BY at DESC, rowid DESC LIMIT 1", null).use { if (it.moveToFirst()) it.getString(0) else null }
    }

    fun toggleOwned(id: String) = toggle("owned", owned, id)

    private fun toggle(kind: String, map: MutableMap<String, Unit>, id: String) {
        if (map.remove(id) != null) {
            db.delete("mark", "kind=? AND id=?", arrayOf(kind, id))
        } else {
            map[id] = Unit
            db.insertWithOnConflict("mark", null, ContentValues().apply {
                put("kind", kind); put("id", id); put("at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    /** Marca como leídos varios números, en orden, sin tocar los que ya lo estaban. */
    fun readAll(ids: List<String>) {
        ids.filter { it !in read }.forEach { toggle("read", read, it) }
        findLastRead()
    }

    /** Un número llegado por la red puede entrar después en el catálogo con otro id: su marca lo sigue. */
    fun renameRead(ids: Map<String, String>) {
        val moved = ids.filterKeys { it in read }
        for ((old, new) in moved) {
            db.execSQL("UPDATE OR REPLACE mark SET id=? WHERE kind='read' AND id=?", arrayOf(new, old))
            read.remove(old); read[new] = Unit
        }
        if (moved.isNotEmpty()) findLastRead()
    }

    /** Código de barras que el lector ha asociado a un tomo que venía sin él. */
    fun editionOfCode(code: String): String? =
        db.rawQuery("SELECT edition_id FROM code WHERE code=?", arrayOf(code)).use { if (it.moveToFirst()) it.getString(0) else null }

    fun saveCode(code: String, editionId: String) {
        db.insertWithOnConflict("code", null, ContentValues().apply { put("code", code); put("edition_id", editionId) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Volumen de Comic Vine ya resuelto: nulo si nunca se buscó, 0 si se buscó y no apareció. */
    fun volume(seriesId: String): Pair<Long, Long>? =
        db.rawQuery("SELECT cv_id,at FROM volume WHERE series_id=?", arrayOf(seriesId)).use {
            if (it.moveToFirst()) it.getLong(0) to it.getLong(1) else null
        }

    fun saveVolume(seriesId: String, cvId: Long) {
        db.insertWithOnConflict("volume", null, ContentValues().apply {
            put("series_id", seriesId); put("cv_id", cvId); put("at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun saveCovers(found: Map<String, CoverRef>) {
        db.beginTransaction()
        try {
            for ((id, ref) in found) db.insertWithOnConflict("cover", null, ContentValues().apply {
                put("issue_id", id); put("url", ref.url); put("page", ref.page)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        covers.putAll(found)
    }

    fun synopsis(issueId: String): Synopsis? =
        db.rawQuery("SELECT text,kind,url FROM synopsis WHERE issue_id=?", arrayOf(issueId)).use {
            if (it.moveToFirst()) Synopsis(it.getString(0), Synopsis.Kind.valueOf(it.getString(1)), it.getString(2)) else null
        }

    fun saveSynopsis(issueId: String, s: Synopsis) {
        db.insertWithOnConflict("synopsis", null, ContentValues().apply { put("issue_id", issueId); put("text", s.text); put("kind", s.kind.name); put("url", s.url) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private companion object {
        const val CODE = "CREATE TABLE code(code TEXT PRIMARY KEY, edition_id TEXT)"
        const val SYNOPSIS = "CREATE TABLE synopsis(issue_id TEXT PRIMARY KEY, text TEXT, kind TEXT, url TEXT)"
    }
}
