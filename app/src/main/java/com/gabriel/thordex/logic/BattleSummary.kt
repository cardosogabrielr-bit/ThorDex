package com.gabriel.thordex.logic

import android.content.Context
import com.gabriel.thordex.data.PlayerDb
import com.gabriel.thordex.data.RefDb

/** Resumo da batalha atual em texto curto — usado na notificação (e reaproveitável em widgets). */
data class BattleSummary(
    val speciesId: Int,
    val versionGroup: String,
    val title: String,          // "Wild Magneton · Lv. 33"
    val headline: String,       // "Send Charizard · Flamethrower 2× · likely one-hit KO"
    val details: List<String>,  // linhas extras para a notificação expandida
) {
    companion object {
        fun build(context: Context, speciesId: Int, level: Int?, wild: Boolean): BattleSummary {
            val ref = RefDb.get(context)
            val player = PlayerDb.get(context)
            val version = ref.version(player.currentVersionId)
            ref.championsMode = version.versionGroup == "champions"
            val rules = GameRules.forGeneration(version.generation, player.ruleOverrides(version.id))
            val team = player.team(version.id)
            val lv = level ?: if (ref.championsMode) 50 else team.map { it.level }.average().takeIf { !it.isNaN() }?.toInt() ?: 10
            val recommender = Recommender(ref)
            val rec = recommender.recommend(version, rules, speciesId, lv, team)
            val enemy = rec.enemy
            fun cap(s: String) = s.split('-').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            fun mult(m: Double) = when (m) { 0.25 -> "¼"; 0.5 -> "½"; else -> if (m == m.toLong().toDouble()) m.toLong().toString() else m.toString() }

            val top = rec.ranking.firstOrNull()
            val headline = when {
                top == null -> "Add your team in ThorDex to get a recommendation"
                else -> "Send ${top.mon.name}" + (top.bestMove?.let { " · $it" } ?: "") +
                    top.reasons.firstOrNull { it.second && it.first.contains("×") }?.let { " ${it.first.substringAfter(top.bestMove ?: "").trim()}" }.orEmpty()
            }
            val weak = ref.typesInGeneration(version.generation)
                .filter { rules.fairyType || it != "fairy" }
                .map { it to recommender.effectiveness(it, enemy, rules) }
                .filter { it.second > 1.0 }
                .sortedByDescending { it.second }
            val dex = player.dex(version.id)[speciesId]
            val details = buildList {
                add(enemy.types.joinToString(" / ") { cap(it) } + " · " + when {
                    dex?.second == true -> "caught"
                    dex?.first == true -> "seen, not caught"
                    else -> "new"
                })
                if (top != null) add("${top.mon.name} (Lv. ${top.member.level}): " + top.reasons.joinToString(", ") { it.first })
                if (weak.isNotEmpty()) add("Weak to: " + weak.joinToString(" · ") { "${cap(it.first)} ${mult(it.second)}×" })
                val others = rec.ranking.drop(1).take(2).filter { it.bestMove != null && it.hitsToKo < 99 }
                if (others.isNotEmpty()) add("Also good: " + others.joinToString(" · ") { "${it.mon.name} (${it.bestMove})" })
                ref.spots(speciesId, version.id).firstOrNull()?.let { s -> add("Found at: ${s.location} · Lv. ${s.minLevel}–${s.maxLevel} · ${s.chance}%") }
            }
            return BattleSummary(
                speciesId = speciesId,
                versionGroup = version.versionGroup,
                title = (if (wild) "Wild " else "") + "${enemy.name} · Lv. $lv",
                headline = headline,
                details = details,
            )
        }
    }
}
