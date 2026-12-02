package com.gabriel.thordex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gabriel.thordex.AppViewModel
import com.gabriel.thordex.Tab
import com.gabriel.thordex.data.Build
import com.gabriel.thordex.data.LearnedMove
import com.gabriel.thordex.data.Mon
import com.gabriel.thordex.data.Spot
import com.gabriel.thordex.data.TeamMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class EntryData(val mon: Mon, val weak: List<Pair<String, Double>>, val spots: List<Spot>, val learnset: List<LearnedMove>, val builds: List<Build>)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntryScreen(vm: AppViewModel, speciesId: Int) {
    val version = vm.version ?: return
    val rules = vm.rules
    var tab by remember(speciesId) { mutableStateOf(0) }
    var buildIdx by remember(speciesId) { mutableStateOf(0) }
    val d by produceState<EntryData?>(null, speciesId, version, vm.overrides) {
        value = withContext(Dispatchers.IO) {
            val mon = vm.ref.mon(speciesId, version.generation, rules.abilities)
            val weak = vm.ref.typesInGeneration(version.generation)
                .filter { rules.fairyType || it != "fairy" }
                .map { it to vm.recommender.effectiveness(it, mon, rules) }.filter { it.second != 1.0 }.sortedByDescending { it.second }
            EntryData(mon, weak, vm.ref.spots(speciesId, version.id), vm.ref.learnset(speciesId, version.versionGroupId), vm.ref.builds(speciesId, version.generation))
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(C.bg)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("← Back") { vm.entrySpecies = null }
            T("#%03d · ${version.name}".format(speciesId), 12.sp, C.muted, modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PokeSprite(speciesId, version.versionGroup, 80)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T(vm.ref.speciesName(speciesId), 26.sp, weight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { d?.mon?.types?.forEach { TypePill(it) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Btn("Set as enemy", primary = true) {
                vm.setEnemy(speciesId, vm.enemy?.level ?: 10, "Manual"); vm.entrySpecies = null; vm.tab = Tab.BATTLE
            }
            val free = (1..6).firstOrNull { s -> vm.team.none { it.slot == s } }
            if (free != null) Btn("Add to team") {
                vm.saveMember(TeamMember(free, speciesId, vm.team.map { it.level }.average().takeIf { !it.isNaN() }?.toInt() ?: 5, emptyList(), null))
                vm.entrySpecies = null; vm.tab = Tab.TEAM
            }
        }
        Row(Modifier.fillMaxWidth().background(C.card, RoundedCornerShape(12.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Data", "Moves", "Builds").forEachIndexed { i, l -> Btn(l, primary = tab == i, color = C.text, modifier = Modifier.weight(1f)) { tab = i } }
        }
        val data = d ?: return@Column
        when (tab) {
            0 -> {
                Card {
                    Label("Base stats (Gen ${version.generation})")
                    val order = if (rules.unifiedSpecial) listOf("hp", "attack", "defense", "special", "speed")
                    else listOf("hp", "attack", "defense", "special-attack", "special-defense", "speed")
                    order.forEach { k ->
                        val v = data.mon.stats[k] ?: return@forEach
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T(statLabel(k), 12.sp, C.muted, modifier = Modifier.width(64.dp))
                            T("$v", 13.sp, weight = FontWeight.Bold, modifier = Modifier.width(36.dp))
                            Box(Modifier.weight(1f).height(8.dp).background(C.chip, RoundedCornerShape(4.dp))) {
                                Box(Modifier.fillMaxWidth((v / 200f).coerceIn(0.02f, 1f)).height(8.dp).background(if (v >= 100) C.cyan else C.yellow, RoundedCornerShape(4.dp)))
                            }
                        }
                    }
                    data.mon.ability?.let { T("Ability: ${cap(it)}", 12.sp, C.muted) }
                }
                Card {
                    Label("Weak to / resists")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        data.weak.forEach { (t, m) -> Pill("${cap(t)} ${fmtMult(m)}×", if (m > 1) C.orange else if (m == 0.0) C.line else C.cyan, if (m == 0.0) C.text else C.dark) }
                    }
                }
                Card {
                    Label("Where to find")
                    if (data.spots.isEmpty()) T("Not found in the wild in this game (evolve, trade or event).", 13.sp, C.muted)
                    data.spots.forEach { s ->
                        Row(Modifier.fillMaxWidth()) {
                            T("${s.location}${if (s.area.isNotBlank() && s.area != s.location) " (${s.area})" else ""} · ${cap(s.method)}", 13.sp, modifier = Modifier.weight(1f))
                            T("Lv. ${s.minLevel}–${s.maxLevel} · ${s.chance}%", 12.sp, C.muted)
                        }
                    }
                }
            }
            1 -> Card {
                Label("Moves in ${version.name}")
                if (data.learnset.isEmpty()) T("Not available in this game.", 13.sp, C.muted)
                data.learnset.forEach { l ->
                    Row(Modifier.fillMaxWidth()) {
                        T(l.name, 13.sp, modifier = Modifier.weight(1f))
                        T(sourceLabel(l), 12.sp, C.muted)
                    }
                }
            }
            else -> Card {
                Label("Builds (Smogon · Gen ${version.generation} · offline)")
                if (data.builds.isEmpty()) {
                    T("No builds for this Pokémon in this generation.", 13.sp, C.muted)
                    return@Card
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    data.builds.take(10).forEachIndexed { i, b -> Btn("${b.setName} (${b.format})", primary = i == buildIdx) { buildIdx = i } }
                }
                val b = data.builds[buildIdx.coerceIn(0, data.builds.size - 1)]
                Label("Moves · how to get them in ${version.name}")
                b.moves.forEachIndexed { i, opts ->
                    opts.forEach { mvName ->
                        val clean = if (mvName.startsWith("Hidden Power")) "Hidden Power" else mvName
                        val src = data.learnset.firstOrNull { it.name.equals(clean, true) }
                        Row(Modifier.fillMaxWidth()) {
                            T("${i + 1}  $mvName", 13.sp, modifier = Modifier.weight(1f))
                            T(src?.let { sourceLabel(it) } ?: "Not in ${version.name}", 12.sp, if (src != null) C.cyan else C.orange, FontWeight.SemiBold)
                        }
                    }
                }
                b.item?.let { T("Item: $it", 13.sp) }
                b.nature?.let { T("Nature: $it", 13.sp) }
                if (b.evs.isNotEmpty()) T("EVs: " + b.evs.entries.joinToString(" / ") { "${it.value} ${statLabel(it.key)}" }, 13.sp)
            }
        }
    }
}

private fun statLabel(k: String) = when (k) {
    "hp" -> "HP"; "attack", "atk" -> "Atk"; "defense", "def" -> "Def"; "special-attack", "spa" -> "Sp. Atk"
    "special-defense", "spd" -> "Sp. Def"; "speed", "spe" -> "Speed"; "special" -> "Special"; else -> k
}
