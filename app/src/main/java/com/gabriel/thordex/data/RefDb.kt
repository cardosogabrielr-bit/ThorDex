package com.gabriel.thordex.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Banco de referência (PokeAPI + builds da Smogon), somente leitura, embutido no APK.
 * Na primeira execução é copiado de assets/ para a pasta do app.
 */
class RefDb private constructor(private val db: SQLiteDatabase) {

    companion object {
        private const val ASSET = "pokedex.db"
        private const val FILE_NAME = "pokedex_v5.db" // trocar o nome ao atualizar o banco

        @Volatile private var instance: RefDb? = null

        fun get(context: Context): RefDb = instance ?: synchronized(this) {
            instance ?: open(context.applicationContext).also { instance = it }
        }

        private fun open(context: Context): RefDb {
            val file = File(context.filesDir, FILE_NAME)
            if (!file.exists()) {
                context.filesDir.listFiles()?.filter { it.name.startsWith("pokedex_v") }?.forEach { it.delete() }
                val tmp = File(context.filesDir, "$FILE_NAME.tmp")
                context.assets.open(ASSET).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                tmp.renameTo(file)
            }
            val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
            return RefDb(db)
        }
    }

    private inline fun <T> query(sql: String, vararg args: Any?, map: (Cursor) -> T): List<T> {
        val strArgs = args.map { it?.toString() }.toTypedArray()
        db.rawQuery(sql, strArgs).use { c ->
            val out = ArrayList<T>(c.count)
            while (c.moveToNext()) out.add(map(c))
            return out
        }
    }

    private fun Cursor.intOrNull(i: Int): Int? = if (isNull(i)) null else getInt(i)
    private fun Cursor.strOrNull(i: Int): String? = if (isNull(i)) null else getString(i)

    // ---------------------------------------------------------------- jogos
    private val excluded = listOf("japan", "isle-of-armor", "crown-tundra", "teal-mask", "indigo-disk", "colosseum", "xd", "mega-dimension")

    val versions: List<Version> by lazy {
        query(
            """SELECT v.id, v.identifier, vn.name, v.version_group_id, vg.generation_id, vg.identifier
               FROM versions v JOIN version_groups vg ON vg.id = v.version_group_id
               JOIN version_names vn ON vn.version_id = v.id
               ORDER BY vg.generation_id, v.id"""
        ) { Version(it.getInt(0), it.getString(1), it.getString(2), it.getInt(3), it.getInt(4), it.getString(5)) }
            .filter { v -> excluded.none { v.identifier.contains(it) } }
    }

    fun version(id: Int): Version = versions.firstOrNull { it.id == id } ?: versions.first { it.identifier == "firered" }

    // ---------------------------------------------------------------- Pokémon Champions
    /** Ligado quando o jogo selecionado é o Pokémon Champions (dados próprios: elenco, status, golpes). */
    @Volatile var championsMode: Boolean = false
        set(v) { if (field != v) { field = v; moveCache.clear() } }

    data class ChampForm(val id: Int, val name: String, val form: String, val mon: Mon)

    /** Formas do Champions de uma espécie (Base primeiro, depois Megas e outras). */
    fun champForms(speciesId: Int): List<ChampForm> = query(
        """SELECT id, name, form, type1, type2, abilities, hp, atk, def, spa, spd, spe FROM champ_pokemon
           WHERE species_id = ? ORDER BY CASE form WHEN 'Base' THEN 0 ELSE 1 END, id""", speciesId
    ) { c ->
        val abilities = c.strOrNull(5)?.split(" / ")?.map { it.lowercase().replace(' ', '-') } ?: emptyList()
        ChampForm(
            c.getInt(0), c.getString(1), c.getString(2),
            Mon(
                pokemonId = -c.getInt(0), speciesId = speciesId, name = c.getString(1),
                types = listOfNotNull(c.getString(3), c.strOrNull(4)),
                stats = mapOf(
                    "hp" to c.getInt(6), "attack" to c.getInt(7), "defense" to c.getInt(8),
                    "special-attack" to c.getInt(9), "special-defense" to c.getInt(10), "speed" to c.getInt(11),
                ),
                ability = abilities.singleOrNull(),
            )
        )
    }

    private val champSpecies: Set<Int> by lazy { query("SELECT DISTINCT species_id FROM champ_pokemon") { it.getInt(0) }.toSet() }

    /** Espécies que podem aparecer no jogo selecionado (para as buscas). */
    fun availableSpecies(version: Version): List<Pair<Int, String>> =
        if (version.versionGroup == "champions") speciesNames.filter { it.first in champSpecies }
        else speciesNames.filter { (speciesGeneration[it.first] ?: 99) <= version.generation }

    // ---------------------------------------------------------------- nomes
    /** (species_id, nome em inglês) para busca e OCR. */
    val speciesNames: List<Pair<Int, String>> by lazy {
        query("SELECT pokemon_species_id, name FROM pokemon_species_names ORDER BY pokemon_species_id") { it.getInt(0) to it.getString(1) }
    }

    private val nameById: Map<Int, String> by lazy { speciesNames.toMap() }
    fun speciesName(id: Int): String = nameById[id] ?: "#$id"

    fun defaultPokemonId(speciesId: Int): Int =
        query("SELECT id FROM pokemon WHERE species_id = ? AND is_default = 1", speciesId) { it.getInt(0) }.firstOrNull() ?: speciesId

    /** Geração em que cada espécie foi introduzida. */
    val speciesGeneration: Map<Int, Int> by lazy {
        query("SELECT id, generation_id FROM pokemon_species") { it.getInt(0) to it.getInt(1) }.toMap()
    }

    // ---------------------------------------------------------------- tipos
    private val typeIdByName: Map<String, Int> by lazy { query("SELECT id, identifier FROM types") { it.getString(1) to it.getInt(0) }.toMap() }
    private val typeGen: Map<String, Int> by lazy { query("SELECT identifier, generation_id FROM types WHERE id < 10000") { it.getString(0) to it.getInt(1) }.toMap() }
    private val efficacy: Map<Pair<Int, Int>, Int> by lazy {
        query("SELECT damage_type_id, target_type_id, damage_factor FROM type_efficacy") { (it.getInt(0) to it.getInt(1)) to it.getInt(2) }.toMap()
    }
    /** (atk, def) -> lista de (geração-limite, fator), ordenada pela geração */
    private val efficacyPast: Map<Pair<Int, Int>, List<Pair<Int, Int>>> by lazy {
        query("SELECT damage_type_id, target_type_id, generation_id, damage_factor FROM type_efficacy_past") {
            Triple(it.getInt(0) to it.getInt(1), it.getInt(2), it.getInt(3))
        }.groupBy({ it.first }, { it.second to it.third }).mapValues { (_, v) -> v.sortedBy { it.first } }
    }

    fun typesInGeneration(gen: Int): List<String> = typeGen.filter { it.value <= gen }.keys.sortedBy { typeIdByName[it] }

    /** Multiplicador de um tipo de ataque contra os tipos do alvo, com a tabela da geração. */
    fun effectiveness(atkType: String, defTypes: List<String>, gen: Int): Double {
        val a = typeIdByName[atkType] ?: return 1.0
        var m = 1.0
        for (t in defTypes) {
            val d = typeIdByName[t] ?: continue
            val past = efficacyPast[a to d]?.firstOrNull { it.first >= gen }
            val f = past?.second ?: efficacy[a to d] ?: 100
            m *= f / 100.0
        }
        return m
    }

    // ---------------------------------------------------------------- Pokémon
    fun mon(speciesId: Int, gen: Int, abilitiesOn: Boolean): Mon {
        if (championsMode) champForms(speciesId).firstOrNull()?.let { f ->
            return f.mon.copy(name = speciesName(speciesId), ability = if (abilitiesOn) f.mon.ability else null)
        }
        val pid = defaultPokemonId(speciesId)
        val types = pastList(
            "SELECT t.identifier FROM pokemon_types_past x JOIN types t ON t.id = x.type_id",
            pid, gen
        ).ifEmpty {
            query("SELECT t.identifier FROM pokemon_types x JOIN types t ON t.id = x.type_id WHERE x.pokemon_id = ? ORDER BY x.slot", pid) { it.getString(0) }
        }
        val abilities = pastList(
            "SELECT a.identifier FROM pokemon_abilities_past x JOIN abilities a ON a.id = x.ability_id",
            pid, gen
        ).ifEmpty {
            query("SELECT a.identifier FROM pokemon_abilities x JOIN abilities a ON a.id = x.ability_id WHERE x.pokemon_id = ? AND x.is_hidden = 0 ORDER BY x.slot", pid) { it.getString(0) }
        }
        val stats = query("SELECT s.identifier, x.base_stat FROM pokemon_stats x JOIN stats s ON s.id = x.stat_id WHERE x.pokemon_id = ?", pid) {
            it.getString(0) to it.getInt(1)
        }.toMap().toMutableMap()
        query(
            """SELECT s.identifier, x.base_stat FROM pokemon_stats_past x JOIN stats s ON s.id = x.stat_id
               WHERE x.pokemon_id = ? AND x.generation_id = (SELECT min(generation_id) FROM pokemon_stats_past p2
               WHERE p2.pokemon_id = x.pokemon_id AND p2.stat_id = x.stat_id AND p2.generation_id >= ?)""", pid, gen
        ) { it.getString(0) to it.getInt(1) }.forEach { (k, v) -> stats[k] = v }
        return Mon(
            pokemonId = pid, speciesId = speciesId, name = speciesName(speciesId), types = types, stats = stats,
            ability = if (abilitiesOn && abilities.size == 1) abilities[0] else null,
        )
    }

    private fun pastList(select: String, pid: Int, gen: Int): List<String> = query(
        """$select WHERE x.pokemon_id = ? AND x.generation_id = (SELECT min(generation_id) FROM ${select.substringAfter("FROM ").substringBefore(" x ")}
           WHERE pokemon_id = ? AND generation_id >= ?) ORDER BY x.slot""", pid, pid, gen
    ) { it.getString(0) }

    // ---------------------------------------------------------------- golpes
    private val moveCache = HashMap<String, Move?>()

    fun move(name: String): Move? = moveCache.getOrPut(name.lowercase()) {
        if (championsMode) {
            query("SELECT name, power, type, category FROM champ_moves WHERE name = ? COLLATE NOCASE", name) {
                Move(-1, it.getString(0), it.intOrNull(1), it.getString(2), it.getString(3))
            }.firstOrNull()?.let { return@getOrPut it }
        }
        val clean = if (name.startsWith("Hidden Power ")) "Hidden Power" else name
        query(
            """SELECT m.id, mn.name, m.power, t.identifier, dc.identifier FROM move_names mn JOIN moves m ON m.id = mn.move_id
               JOIN types t ON t.id = m.type_id JOIN move_damage_classes dc ON dc.id = m.damage_class_id
               WHERE mn.name = ? COLLATE NOCASE""", clean
        ) { Move(it.getInt(0), it.getString(1), it.intOrNull(2), it.getString(3), it.getString(4)) }.firstOrNull()
            ?.let { mv ->
                // Hidden Power <Tipo>: usa o tipo indicado, poder 70 (média dos jogos antigos)
                if (name.startsWith("Hidden Power ")) mv.copy(name = name, type = name.removePrefix("Hidden Power ").lowercase(), power = 70) else mv
            }
    }

    /** Golpes que um Pokémon selvagem conhece: os 4 últimos aprendidos por nível até o nível atual. */
    fun wildMoves(pokemonId: Int, level: Int, versionGroupId: Int): List<Move> = if (championsMode) emptyList() else query(
        """SELECT mn.name, max(pm.level) AS lv FROM pokemon_moves pm
           JOIN move_names mn ON mn.move_id = pm.move_id
           WHERE pm.pokemon_id = ? AND pm.version_group_id = ? AND pm.pokemon_move_method_id = 1 AND pm.level <= ?
           GROUP BY pm.move_id ORDER BY lv DESC, pm.move_id DESC LIMIT 4""", pokemonId, versionGroupId, level
    ) { it.getString(0) }.mapNotNull { move(it) }

    /** Todos os golpes que a espécie pode aprender no jogo. */
    fun learnset(speciesId: Int, versionGroupId: Int): List<LearnedMove> = if (championsMode) {
        val base = champForms(speciesId).firstOrNull()?.id
        if (base == null) emptyList() else query(
            """SELECT l.move_name FROM champ_learnset l LEFT JOIN champ_moves m ON m.name = l.move_name
               WHERE l.champ_id = ? AND coalesce(m.in_champions, 1) = 1 ORDER BY l.move_name""", base
        ) { LearnedMove(it.getString(0), "champions", null, null) }
    } else query(
        """SELECT mn.name, mm.identifier, pm.level, mc.machine_number FROM pokemon_moves pm
           JOIN move_names mn ON mn.move_id = pm.move_id
           JOIN pokemon_move_methods mm ON mm.id = pm.pokemon_move_method_id
           LEFT JOIN machines mc ON mc.move_id = pm.move_id AND mc.version_group_id = pm.version_group_id
           WHERE pm.pokemon_id = ? AND pm.version_group_id = ?
           ORDER BY CASE mm.identifier WHEN 'level-up' THEN 0 WHEN 'machine' THEN 1 WHEN 'tutor' THEN 2 ELSE 3 END, pm.level, mn.name""",
        defaultPokemonId(speciesId), versionGroupId
    ) { LearnedMove(it.getString(0), it.getString(1), it.intOrNull(2), it.intOrNull(3)) }
        .distinctBy { it.name + it.method }

    fun moveSource(speciesId: Int, versionGroupId: Int, moveName: String): MoveSource? {
        val clean = if (moveName.startsWith("Hidden Power ")) "Hidden Power" else moveName
        return learnset(speciesId, versionGroupId).filter { it.name.equals(clean, ignoreCase = true) }
            .minByOrNull { if (it.method == "level-up") 0 else if (it.method == "machine") 1 else 2 }
            ?.let { MoveSource(it.method, it.level, it.tm) }
    }

    // ---------------------------------------------------------------- locais
    fun spots(speciesId: Int, versionId: Int): List<Spot> = if (championsMode) emptyList() else query(
        """SELECT ln.name, coalesce(ap.name, ''), em.identifier, min(e.min_level), max(e.max_level), sum(es.rarity)
           FROM encounters e
           JOIN pokemon p ON p.id = e.pokemon_id AND p.species_id = ?
           JOIN encounter_slots es ON es.id = e.encounter_slot_id
           JOIN encounter_methods em ON em.id = es.encounter_method_id
           JOIN location_areas la ON la.id = e.location_area_id
           JOIN location_names ln ON ln.location_id = la.location_id
           LEFT JOIN location_area_prose ap ON ap.location_area_id = la.id
           WHERE e.version_id = ?
           GROUP BY la.id, em.id ORDER BY sum(es.rarity) DESC, min(e.min_level)""", speciesId, versionId
    ) { Spot(it.getString(0), it.getString(1), it.getString(2), it.getInt(3), it.getInt(4), it.getInt(5)) }

    // ---------------------------------------------------------------- Pokédex regional
    fun regionalDex(versionGroupId: Int): List<DexRow> {
        if (championsMode) return champSpecies.sorted().map { DexRow(it, it, speciesName(it)) }
        val dexId = query(
            """SELECT min(pvg.pokedex_id) FROM pokedex_version_groups pvg JOIN pokedexes px ON px.id = pvg.pokedex_id
               WHERE pvg.version_group_id = ? AND px.is_main_series = 1""", versionGroupId
        ) { it.intOrNull(0) }.firstOrNull() ?: 1
        return query("SELECT pokedex_number, species_id FROM pokemon_dex_numbers WHERE pokedex_id = ? ORDER BY pokedex_number", dexId) {
            DexRow(it.getInt(0), it.getInt(1), speciesName(it.getInt(1)))
        }
    }

    // ---------------------------------------------------------------- builds (Smogon)
    /** Builds da Smogon; no Champions usa os sets próprios do jogo (gravados como geração 100). */
    fun builds(speciesId: Int, generation: Int): List<Build> = buildsRaw(speciesId, if (championsMode) 100 else generation)

    private fun buildsRaw(speciesId: Int, generation: Int): List<Build> = query(
        """SELECT id, format, set_name, item, nature, moves_json, evs_json FROM build
           WHERE species_id = ? AND generation = ?
           ORDER BY CASE format WHEN 'ou' THEN 0 WHEN 'ubers' THEN 1 WHEN 'uu' THEN 2 ELSE 3 END, set_name""", speciesId, generation
    ) { c ->
        Build(
            id = c.getInt(0), format = c.getString(1), setName = c.getString(2),
            item = firstString(c.strOrNull(3)), nature = firstString(c.strOrNull(4)),
            moves = parseMoves(c.getString(5)), evs = parseEvs(c.strOrNull(6)),
        )
    }

    fun build(id: Int): Build? = query("SELECT species_id, generation FROM build WHERE id = ?", id) { it.getInt(0) to it.getInt(1) }
        .firstOrNull()?.let { (sp, gen) -> buildsRaw(sp, gen).firstOrNull { it.id == id } }

    private fun firstString(json: String?): String? {
        if (json == null || json == "null") return null
        return when (val v = JSONArray("[$json]").get(0)) {
            is JSONArray -> if (v.length() > 0) v.get(0).toString() else null
            JSONObject.NULL -> null
            else -> v.toString()
        }
    }

    private fun parseMoves(json: String): List<List<String>> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            when (val v = arr.get(i)) {
                is JSONArray -> (0 until v.length()).map { v.getString(it) }
                else -> listOf(v.toString())
            }
        }
    }

    private fun parseEvs(json: String?): Map<String, Int> {
        if (json == null || json == "null") return emptyMap()
        val v = JSONArray("[$json]").get(0)
        val o = when (v) {
            is JSONObject -> v
            is JSONArray -> if (v.length() > 0) v.getJSONObject(0) else return emptyMap()
            else -> return emptyMap()
        }
        return o.keys().asSequence().associateWith { o.getInt(it) }
    }
}
