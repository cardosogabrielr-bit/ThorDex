package com.gabriel.thordex.logic

import com.gabriel.thordex.data.Mon
import com.gabriel.thordex.data.Move
import com.gabriel.thordex.data.RefDb
import com.gabriel.thordex.data.TeamMember
import com.gabriel.thordex.data.Version
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class Candidate(
    val member: TeamMember,
    val mon: Mon,
    val score: Double,
    val bestMove: String?,
    val hitsToKo: Int,
    val survivesHits: Int,
    val faster: Boolean,
    val enemyThreat: String?,
    val reasons: List<Pair<String, Boolean>>, // texto, positivo?
)

data class Recommendation(val enemy: Mon, val enemyLevel: Int, val enemyMoves: List<Move>, val ranking: List<Candidate>)

/** Porta de recommend.py: escolhe o melhor membro do time contra o inimigo. */
class Recommender(private val ref: RefDb) {

    private val fixedDamage = mapOf("Sonic Boom" to 20, "Dragon Rage" to 40)
    private val levelDamage = setOf("Night Shade", "Seismic Toss")
    private val skip = setOf("Future Sight", "Doom Desire")
    private val twoTurn = setOf("Fly", "Dig", "Dive", "Solar Beam", "Sky Attack", "Skull Bash", "Razor Wind", "Bounce", "Hyper Beam", "Giga Impact")
    private val abilityImmunity = mapOf(
        "levitate" to "ground", "flash-fire" to "fire", "volt-absorb" to "electric", "water-absorb" to "water",
        "lightning-rod" to "electric", "storm-drain" to "water", "motor-drive" to "electric", "sap-sipper" to "grass",
    )
    private val physicalTypesOld = setOf("normal", "fighting", "flying", "poison", "ground", "rock", "bug", "ghost", "steel")

    private fun stat(base: Int, level: Int) = (2 * base * level) / 100 + 5
    private fun hp(m: Mon, level: Int) = (2 * (m.stats["hp"] ?: 50) * level) / 100 + level + 10

    fun effectiveness(moveType: String, target: Mon, rules: GameRules): Double {
        val imm = abilityImmunity[target.ability]
        if (imm == moveType) {
            val lateImmunity = target.ability == "lightning-rod" || target.ability == "storm-drain"
            if (!(lateImmunity && rules.generation < 5)) return 0.0
        }
        return ref.effectiveness(moveType, target.types, rules.generation)
    }

    fun damage(attacker: Mon, atkLv: Int, mv: Move?, target: Mon, tgtLv: Int, rules: GameRules): Double {
        if (mv == null || mv.name in skip) return 0.0
        if (mv.name in fixedDamage || mv.name in levelDamage) {
            // Gen 1: Night Shade/Seismic Toss ignoram imunidade de tipo
            if (rules.generation > 1 && effectiveness(mv.type, target, rules) == 0.0) return 0.0
            return (fixedDamage[mv.name] ?: atkLv).toDouble()
        }
        val power = mv.power ?: return 0.0
        if (power <= 0) return 0.0
        val physical = if (rules.splitByMoveType) mv.type in physicalTypesOld else mv.damageClass == "physical"
        val spA = if (rules.unifiedSpecial) "special" else "special-attack"
        val spD = if (rules.unifiedSpecial) "special" else "special-defense"
        val a = stat(attacker.stats[if (physical) "attack" else spA] ?: attacker.stats["special-attack"] ?: 50, atkLv)
        val d = stat(target.stats[if (physical) "defense" else spD] ?: target.stats["special-defense"] ?: 50, tgtLv)
        val stab = if (mv.type in attacker.types) 1.5 else 1.0
        val base = ((2.0 * atkLv / 5 + 2) * power * a / max(d, 1)) / 50 + 2
        val dmg = base * stab * effectiveness(mv.type, target, rules)
        return if (mv.name in twoTurn) dmg / 2 else dmg
    }

    fun recommend(version: Version, rules: GameRules, enemySpeciesId: Int, enemyLevel: Int, team: List<TeamMember>): Recommendation {
        val gen = version.generation
        val enemy = ref.mon(enemySpeciesId, gen, rules.abilities)
        // Selvagem: os 4 últimos golpes por nível. Sem essa informação (ex.: Pokémon Champions, batalhas
        // contra jogadores), estima golpes de mesmo tipo (STAB) com poder 80 no melhor status de ataque.
        val enemyMoves = ref.wildMoves(enemy.pokemonId, enemyLevel, version.versionGroupId).ifEmpty {
            val physical = (enemy.stats["attack"] ?: 0) >= (enemy.stats["special-attack"] ?: 0)
            enemy.types.map { t -> Move(-1, "${t.replaceFirstChar { it.uppercase() }} attack (est.)", 80, t, if (physical) "physical" else "special") }
        }
        val enemyHp = hp(enemy, enemyLevel)

        val ranking = team.map { member ->
            val me = ref.mon(member.speciesId, gen, rules.abilities)
            val lv = member.level
            val moves = member.moves.mapNotNull { ref.move(it) }
            val best = moves.maxByOrNull { damage(me, lv, it, enemy, enemyLevel, rules) }
            val dealt = damage(me, lv, best, enemy, enemyLevel, rules)
            val hurting = enemyMoves.filter { damage(enemy, enemyLevel, it, me, lv, rules) > 0 }
            val threat = hurting.maxByOrNull { damage(enemy, enemyLevel, it, me, lv, rules) }
            val taken = if (threat != null) damage(enemy, enemyLevel, threat, me, lv, rules) else 0.0
            val myHp = hp(me, lv)
            val hitsToKo = if (dealt <= 0) 99 else max(1, ceil(enemyHp / dealt).toInt())
            val survives = min(10, max(1, ceil(myHp / max(taken, 1.0)).toInt()))
            val faster = stat(me.stats["speed"] ?: 50, lv) > stat(enemy.stats["speed"] ?: 50, enemyLevel)
            val score = if (hitsToKo >= 99) 0.0 else (survives + if (faster) 0.5 else 0.0) / hitsToKo

            val reasons = mutableListOf<Pair<String, Boolean>>()
            if (moves.isEmpty()) reasons += "Add moves in Team to evaluate" to false
            if (best != null && dealt > 0) {
                val e = effectiveness(best.type, enemy, rules)
                if (e > 1) reasons += "${best.name} ${fmt(e)}× super effective" to true
            }
            if (hitsToKo == 1) reasons += "likely one-hit KO" to true
            if (threat == null && enemyMoves.isNotEmpty()) reasons += "enemy's moves can't hurt it" to true
            if (threat != null) {
                val e = effectiveness(threat.type, me, rules)
                if (e > 1) reasons += "weak to ${threat.name} — survives ~$survives hits" to false
                else if (e < 1) reasons += "resists ${threat.name}" to true
            }
            if (faster) reasons += "moves first" to true

            Candidate(member, me, score, best?.name, hitsToKo, survives, faster, threat?.name, reasons)
        }.sortedByDescending { it.score }

        return Recommendation(enemy, enemyLevel, enemyMoves, ranking)
    }

    private fun fmt(d: Double) = if (d == d.toLong().toDouble()) d.toLong().toString() else d.toString()
}
