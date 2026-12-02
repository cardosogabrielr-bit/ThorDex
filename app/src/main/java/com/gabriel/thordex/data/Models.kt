package com.gabriel.thordex.data

data class Version(
    val id: Int,
    val identifier: String,
    val name: String,
    val versionGroupId: Int,
    val generation: Int,
    /** ex.: "firered-leafgreen" — usado para escolher os sprites do jogo */
    val versionGroup: String,
)

data class Mon(
    val pokemonId: Int,
    val speciesId: Int,
    val name: String,
    val types: List<String>,
    val stats: Map<String, Int>,
    /** Habilidade quando o Pokémon só pode ter uma (senão null: sem leitura de RAM não dá para saber). */
    val ability: String?,
)

data class Move(
    val id: Int,
    val name: String,
    val power: Int?,
    val type: String,
    val damageClass: String,
)

data class Spot(
    val location: String,
    val area: String,
    val method: String,
    val minLevel: Int,
    val maxLevel: Int,
    val chance: Int,
)

data class DexRow(val number: Int, val speciesId: Int, val name: String)

data class Build(
    val id: Int,
    val format: String,
    val setName: String,
    val item: String?,
    val nature: String?,
    /** Cada slot pode ter alternativas: [["Thunderbolt","Fire Punch"], ["Ice Punch"], ...] */
    val moves: List<List<String>>,
    val evs: Map<String, Int>,
)

data class LearnedMove(val name: String, val method: String, val level: Int?, val tm: Int?)

/** Como conseguir um golpe no jogo atual. null = não disponível. */
data class MoveSource(val method: String, val level: Int?, val tm: Int?) {
    fun label(): String = when (method) {
        "level-up" -> if ((level ?: 0) <= 1) "Level 1" else "Level $level"
        "machine" -> if (tm != null) (if (tm > 100) "HM ${tm - 100}" else "TM $tm") else "TM"
        "tutor" -> "Move tutor"
        "egg" -> "Egg move"
        else -> method.replaceFirstChar { it.uppercase() }
    }
}

data class TeamMember(
    val slot: Int,
    val speciesId: Int,
    val level: Int,
    val moves: List<String>,
    val buildId: Int?,
)
