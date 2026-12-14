package com.github.nothing3963.music.utils

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.github.nothing3963.music.db.MusicDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Full-app backup as a single ZIP:
 * - `manifest.json` (format/db versions, Room identity hash, timestamp)
 * - `prefs.json` (every DataStore preference with its type)
 * - `music.db` (the Room database file: songs, playlists, history, ...)
 *
 * Export closes the database before copying so the file content is
 * fully flushed, then reopens it. Import validates format/db version,
 * schema identity hash and the SQLite header before replacing anything.
 * Downloaded audio files themselves are not part of the backup.
 */
object BackupManager {
    const val FORMAT_VERSION = 1

    private const val MANIFEST_ENTRY = "manifest.json"
    private const val PREFS_ENTRY = "prefs.json"
    private const val DB_ENTRY = "music.db"

    data class ParsedPref(val type: String, val value: Any)

    suspend fun exportTo(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        // Ensure the database file exists before snapshotting.
        try {
            MusicDatabase.get(appCtx).openHelper.writableDatabase
        } catch (e: Exception) {
            // Read below will fail appropriately if the file is missing.
        }
        val prefsMap = appCtx.dataStore.data.first().asMap()
        val prefsJson = serializePrefs(prefsMap)
        MusicDatabase.closeAndReset()
        try {
            val dbFile = appCtx.getDatabasePath(MusicDatabase.DB_NAME)
            if (!dbFile.isFile) throw IOException("database file not found")
            val identityHash = readIdentityHash(dbFile)
            val out = appCtx.contentResolver.openOutputStream(uri) ?: throw IOException("cannot open output")
            ZipOutputStream(out).use { zip ->
                writeEntry(zip, MANIFEST_ENTRY, manifestJson(identityHash, prefsMap.size).toByteArray(Charsets.UTF_8))
                writeEntry(zip, PREFS_ENTRY, prefsJson.toByteArray(Charsets.UTF_8))
                zip.putNextEntry(ZipEntry(DB_ENTRY))
                dbFile.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        } finally {
            MusicDatabase.get(appCtx)
        }
    }

    /** Returns the number of restored preference entries. */
    suspend fun importFrom(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val tmpDir = File(appCtx.cacheDir, "backup-import").apply { mkdirs() }
        val tmpDb = File(tmpDir, "imported.db")
        var manifestJsonStr: String? = null
        var prefsJsonStr: String? = null
        var dbFound = false
        val input = appCtx.contentResolver.openInputStream(uri) ?: throw IOException("cannot open input")
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                when (entry.name.substringAfterLast('/')) {
                    MANIFEST_ENTRY -> manifestJsonStr = zip.readBytes().toString(Charsets.UTF_8)
                    PREFS_ENTRY -> prefsJsonStr = zip.readBytes().toString(Charsets.UTF_8)
                    DB_ENTRY -> {
                        tmpDb.outputStream().use { zip.copyTo(it) }
                        dbFound = true
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        if (!dbFound || !tmpDb.isFile || tmpDb.length() == 0L) throw IOException("backup database missing")
        val manifest = manifestJsonStr?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
            ?: throw IOException("backup manifest missing")
        val formatVersion = manifest["formatVersion"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        if (formatVersion != FORMAT_VERSION) throw IOException("unsupported backup format: $formatVersion")
        val dbVersion = manifest["dbVersion"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        if (dbVersion != MusicDatabase.DB_VERSION) throw IOException("backup database version mismatch: $dbVersion")
        if (!hasSqliteHeader(tmpDb)) throw IOException("backup database is not a SQLite file")

        val dbFile = appCtx.getDatabasePath(MusicDatabase.DB_NAME)
        try {
            MusicDatabase.get(appCtx).openHelper.writableDatabase
        } catch (e: Exception) {
            // Best effort; identity comparison below is skipped when unavailable.
        }
        val importedIdentity = manifest["identityHash"]?.jsonPrimitive?.contentOrNull
        val currentIdentity = readIdentityHash(dbFile)
        if (!importedIdentity.isNullOrBlank() && !currentIdentity.isNullOrBlank() && importedIdentity != currentIdentity) {
            throw IOException("backup database schema does not match this app version")
        }
        val prefsJson = prefsJsonStr ?: throw IOException("backup config missing")
        val parsed = parsePrefs(prefsJson)

        MusicDatabase.closeAndReset()
        try {
            listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { f ->
                if (f.exists()) f.delete()
            }
            tmpDb.copyTo(dbFile, overwrite = true)
            MusicDatabase.get(appCtx)
        } finally {
            MusicDatabase.get(appCtx)
            tmpDb.delete()
        }
        applyPrefs(appCtx, parsed)
        parsed.size
    }

    // ---------- prefs serialization ----------

    internal fun serializePrefs(prefs: Map<Preferences.Key<*>, Any?>): String {
        val root = buildJsonObject {
            for ((key, value) in prefs) {
                val entry = when (value) {
                    is Boolean -> buildJsonObject { put("t", "bool"); put("v", value) }
                    is Int -> buildJsonObject { put("t", "int"); put("v", value) }
                    is Long -> buildJsonObject { put("t", "long"); put("v", value) }
                    is Float -> buildJsonObject { put("t", "float"); put("v", value.toDouble()) }
                    is Double -> buildJsonObject { put("t", "double"); put("v", value) }
                    is String -> buildJsonObject { put("t", "string"); put("v", value) }
                    is Set<*> -> buildJsonObject {
                        put("t", "set")
                        put("v", kotlinx.serialization.json.JsonArray(
                            value.filterIsInstance<String>().sorted().map { kotlinx.serialization.json.JsonPrimitive(it) }
                        ))
                    }
                    else -> null
                } ?: continue
                put(key.name, entry)
            }
        }
        return root.toString()
    }

    internal fun parsePrefs(json: String): Map<String, ParsedPref> {
        val root = Json.parseToJsonElement(json).jsonObject
        val out = LinkedHashMap<String, ParsedPref>()
        for ((name, element) in root) {
            val obj = element as? JsonObject ?: continue
            val type = obj["t"]?.jsonPrimitive?.contentOrNull ?: continue
            val v = obj["v"] ?: continue
            val parsed = when (type) {
                "bool" -> v.jsonPrimitive.contentOrNull?.toBooleanStrictOrNull()?.let { ParsedPref(type, it) }
                "int" -> v.jsonPrimitive.contentOrNull?.toIntOrNull()?.let { ParsedPref(type, it) }
                "long" -> v.jsonPrimitive.contentOrNull?.toLongOrNull()?.let { ParsedPref(type, it) }
                "float", "double" -> v.jsonPrimitive.contentOrNull?.toDoubleOrNull()?.let { ParsedPref(type, it) }
                "string" -> v.jsonPrimitive.contentOrNull?.let { ParsedPref(type, it) }
                "set" -> runCatching { v.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet() }
                    .getOrNull()?.let { ParsedPref(type, it) }
                else -> null
            }
            if (parsed != null) out[name] = parsed
        }
        return out
    }

    private suspend fun applyPrefs(context: Context, parsed: Map<String, ParsedPref>) {
        context.dataStore.edit { prefs ->
            prefs.clear()
            for ((name, pref) in parsed) {
                when (pref.type) {
                    "bool" -> prefs[booleanPreferencesKey(name)] = pref.value as Boolean
                    "int" -> prefs[intPreferencesKey(name)] = pref.value as Int
                    "long" -> prefs[longPreferencesKey(name)] = pref.value as Long
                    "float" -> prefs[floatPreferencesKey(name)] = (pref.value as Double).toFloat()
                    "double" -> prefs[doublePreferencesKey(name)] = pref.value as Double
                    "string" -> prefs[stringPreferencesKey(name)] = pref.value as String
                    "set" -> {
                        @Suppress("UNCHECKED_CAST")
                        prefs[stringSetPreferencesKey(name)] = pref.value as Set<String>
                    }
                }
            }
        }
    }

    // ---------- helpers ----------

    private fun manifestJson(identityHash: String?, prefsCount: Int): String = buildJsonObject {
        put("app", "MyMusic")
        put("formatVersion", FORMAT_VERSION)
        put("dbVersion", MusicDatabase.DB_VERSION)
        put("identityHash", identityHash ?: "")
        put("exportedAt", Instant.now().toString())
        put("prefsCount", prefsCount)
        put("content", "config + songs/playlists database")
    }.toString()

    private fun writeEntry(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun readIdentityHash(dbFile: File?): String? {
        if (dbFile == null || !dbFile.isFile) return null
        return try {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT identity_hash FROM room_master_table LIMIT 1", null).use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun hasSqliteHeader(file: File): Boolean {
        return try {
            file.inputStream().use { ins ->
                val buf = ByteArray(16)
                var off = 0
                while (off < 16) {
                    val n = ins.read(buf, off, 16 - off)
                    if (n < 0) break
                    off += n
                }
                off == 16 && String(buf, Charsets.US_ASCII).startsWith("SQLite format 3")
            }
        } catch (e: Exception) {
            false
        }
    }
}
