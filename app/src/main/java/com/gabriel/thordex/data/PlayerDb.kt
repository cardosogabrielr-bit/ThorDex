package com.gabriel.thordex.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/** Progresso do jogador: Pokédex por jogo, time, avistamentos e configurações. Um save por jogo nesta versão. */
class PlayerDb private constructor(context: Context) : SQLiteOpenHelper(context, "player.db", null, 1) {

    companion object {
        @Volatile private var instance: PlayerDb? = null
        fun get(context: Context): PlayerDb = instance ?: synchronized(this) {
            instance ?: PlayerDb(context.applicationContext).also { instance = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE dex_entry (
                 version_id INTEGER NOT NULL, species_id INTEGER NOT NULL,
                 seen INTEGER NOT NULL DEFAULT 0, caught INTEGER NOT NULL DEFAULT 0,
                 updated_at TEXT NOT NULL DEFAULT (datetime('now')),
                 PRIMARY KEY (version_id, species_id))"""
        )
        db.execSQL(
            """CREATE TABLE team_member (
                 version_id INTEGER NOT NULL, slot INTEGER NOT NULL CHECK (slot BETWEEN 1 AND 6),
                 species_id INTEGER NOT NULL, level INTEGER NOT NULL DEFAULT 5,
                 moves TEXT NOT NULL DEFAULT '', build_id INTEGER,
                 PRIMARY KEY (version_id, slot))"""
        )
        db.execSQL(
            """CREATE TABLE sighting (
                 id INTEGER PRIMARY KEY, version_id INTEGER NOT NULL, species_id INTEGER NOT NULL,
                 event TEXT NOT NULL, source TEXT NOT NULL, level INTEGER, raw_text TEXT,
                 created_at TEXT NOT NULL DEFAULT (datetime('now')))"""
        )
        db.execSQL("CREATE TABLE setting (key TEXT PRIMARY KEY, value TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    // ---------------------------------------------------------------- configurações
    fun getSetting(key: String): String? =
        readableDatabase.rawQuery("SELECT value FROM setting WHERE key = ?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }

    fun setSetting(key: String, value: String?) {
        if (value == null) writableDatabase.delete("setting", "key = ?", arrayOf(key))
        else writableDatabase.insertWithOnConflict("setting", null, ContentValues().apply { put("key", key); put("value", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    var currentVersionId: Int
        get() = getSetting("version_id")?.toIntOrNull() ?: 10 // FireRed
        set(v) = setSetting("version_id", v.toString())

    /** Iniciar o OCR ao abrir o app (só funciona sem diálogo quando a permissão é permanente). */
    var autoOcr: Boolean
        get() = getSetting("auto_ocr") != "0"
        set(v) = setSetting("auto_ocr", if (v) "1" else "0")

    /** Ritmo do OCR: "fast", "balanced" (padrão) ou "eco". */
    var ocrMode: String
        get() = getSetting("ocr_mode") ?: "balanced"
        set(v) = setSetting("ocr_mode", v)

    /** Mostrar o Pokémon atual na notificação do OCR. */
    var notifyCurrent: Boolean
        get() = getSetting("notify_current") != "0"
        set(v) = setSetting("notify_current", if (v) "1" else "0")

    /** Aviso no topo da tela (heads-up) quando aparece um Pokémon novo. */
    var popupNew: Boolean
        get() = getSetting("popup_new") != "0"
        set(v) = setSetting("popup_new", if (v) "1" else "0")

    /** Painel flutuante (modo tela única). */
    var overlayEnabled: Boolean
        get() = getSetting("overlay") == "1"
        set(v) = setSetting("overlay", if (v) "1" else "0")

    fun ruleOverrides(versionId: Int): Map<String, Boolean> {
        val json = getSetting("rules_$versionId") ?: return emptyMap()
        val o = JSONObject(json)
        return o.keys().asSequence().associateWith { o.getBoolean(it) }
    }

    fun setRuleOverrides(versionId: Int, overrides: Map<String, Boolean>) =
        setSetting("rules_$versionId", if (overrides.isEmpty()) null else JSONObject(overrides as Map<*, *>).toString())

    // ---------------------------------------------------------------- Pokédex
    /** species_id -> (visto, capturado) */
    fun dex(versionId: Int): Map<Int, Pair<Boolean, Boolean>> =
        readableDatabase.rawQuery("SELECT species_id, seen, caught FROM dex_entry WHERE version_id = ?", arrayOf(versionId.toString())).use { c ->
            buildMap { while (c.moveToNext()) put(c.getInt(0), (c.getInt(1) == 1) to (c.getInt(2) == 1)) }
        }

    fun markSeen(versionId: Int, speciesId: Int, source: String, level: Int? = null, raw: String? = null) {
        // sem UPSERT (ON CONFLICT … DO UPDATE exige SQLite 3.24, ausente em Androids antigos)
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO dex_entry (version_id, species_id, seen) VALUES (?, ?, 1)", arrayOf(versionId, speciesId))
        db.execSQL("UPDATE dex_entry SET seen = 1, updated_at = datetime('now') WHERE version_id = ? AND species_id = ?", arrayOf(versionId, speciesId))
        log(versionId, speciesId, "seen", source, level, raw)
    }

    fun setCaught(versionId: Int, speciesId: Int, caught: Boolean, source: String = "manual") {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO dex_entry (version_id, species_id, seen, caught) VALUES (?, ?, 1, 0)", arrayOf(versionId, speciesId))
        db.execSQL("UPDATE dex_entry SET seen = 1, caught = ?, updated_at = datetime('now') WHERE version_id = ? AND species_id = ?",
            arrayOf(if (caught) 1 else 0, versionId, speciesId))
        if (caught) log(versionId, speciesId, "caught", source, null, null)
    }

    private fun log(versionId: Int, speciesId: Int, event: String, source: String, level: Int?, raw: String?) {
        writableDatabase.insert("sighting", null, ContentValues().apply {
            put("version_id", versionId); put("species_id", speciesId); put("event", event); put("source", source)
            if (level != null) put("level", level)
            if (raw != null) put("raw_text", raw.take(500))
        })
    }

    // ---------------------------------------------------------------- time
    fun team(versionId: Int): List<TeamMember> =
        readableDatabase.rawQuery("SELECT slot, species_id, level, moves, build_id FROM team_member WHERE version_id = ? ORDER BY slot", arrayOf(versionId.toString())).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    TeamMember(
                        slot = c.getInt(0), speciesId = c.getInt(1), level = c.getInt(2),
                        moves = c.getString(3).split("|").filter { it.isNotBlank() },
                        buildId = if (c.isNull(4)) null else c.getInt(4),
                    )
                )
            }
        }

    fun saveMember(versionId: Int, m: TeamMember) {
        writableDatabase.insertWithOnConflict("team_member", null, ContentValues().apply {
            put("version_id", versionId); put("slot", m.slot); put("species_id", m.speciesId); put("level", m.level)
            put("moves", m.moves.take(4).joinToString("|"))
            if (m.buildId != null) put("build_id", m.buildId) else putNull("build_id")
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeMember(versionId: Int, slot: Int) {
        writableDatabase.delete("team_member", "version_id = ? AND slot = ?", arrayOf(versionId.toString(), slot.toString()))
    }
}
