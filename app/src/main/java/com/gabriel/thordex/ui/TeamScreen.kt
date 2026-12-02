package com.gabriel.thordex.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gabriel.thordex.AppViewModel
import com.gabriel.thordex.data.Build
import com.gabriel.thordex.data.LearnedMove
import com.gabriel.thordex.data.TeamMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeamScreen(vm: AppViewModel) {
    val version = vm.version ?: return
    var pickingSlot by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<TeamMember?>(null) }
    val rules = vm.rules

    val weaknesses by produceState<List<Pair<String, Int>>>(emptyList(), vm.team, version, vm.overrides) {
        value = withContext(Dispatchers.IO) {
            val mons = vm.team.map { vm.ref.mon(it.speciesId, version.generation, rules.abilities) }
            vm.ref.typesInGeneration(version.generation)
                .filter { rules.fairyType || it != "fairy" }
                .mapNotNull { t ->
                    val weak = mons.count { vm.recommender.effectiveness(t, it, rules) > 1 }
                    val resist = mons.count { vm.recommender.effectiveness(t, it, rules) < 1 }
                    if (weak >= 2 && weak > resist) t to weak else null
                }.sortedByDescending { it.second }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("My team", 22.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            T("${version.name} · ${vm.team.size}/6", 12.sp, C.muted)
        }
        for (slot in 1..6) {
            val m = vm.team.firstOrNull { it.slot == slot }
            if (m == null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .border(BorderStroke(2.dp, C.line), RoundedCornerShape(14.dp))
                        .clickable { pickingSlot = slot }
                        .padding(14.dp)
                ) { T("+ Add Pokémon (slot $slot)", 14.sp, C.cyan, FontWeight.SemiBold) }
            } else {
                MemberRow(vm, m) { editing = m }
            }
        }
        Card {
            Label("Team weaknesses")
            if (vm.team.size < 2) T("Add at least 2 Pokémon.", 13.sp, C.muted)
            else if (weaknesses.isEmpty()) T("No shared weakness. Nice coverage!", 13.sp, C.cyan)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                weaknesses.forEach { (t, n) -> Pill("${cap(t)} ×$n", C.orange) }
            }
        }
    }

    pickingSlot?.let { slot ->
        val names = remember(version) { vm.ref.speciesNames.filter { (vm.ref.speciesGeneration[it.first] ?: 99) <= version.generation } }
        SpeciesPicker(names, "Add to slot $slot", onDismiss = { pickingSlot = null }) { id ->
            pickingSlot = null
            val lv = vm.team.map { it.level }.average().takeIf { !it.isNaN() }?.toInt() ?: 5
            val m = TeamMember(slot, id, lv, emptyList(), null)
            vm.saveMember(m)
            editing = m
        }
    }
    editing?.let { m -> MemberEditor(vm, m, onClose = { editing = null }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberRow(vm: AppViewModel, m: TeamMember, onClick: () -> Unit) {
    val version = vm.version ?: return
    val mon = remember(m.speciesId, version) { vm.ref.mon(m.speciesId, version.generation, vm.rules.abilities) }
    Row(
        Modifier
            .fillMaxWidth()
            .background(C.card, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PokeSprite(m.speciesId, version.versionGroup, 52)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                T(mon.name, 16.sp, weight = FontWeight.Bold)
                T("Lv. ${m.level}", 12.sp, C.muted)
                mon.types.forEach { TypePill(it) }
            }
            T(if (m.moves.isEmpty()) "Tap to set moves" else m.moves.joinToString(" · "), 12.sp, if (m.moves.isEmpty()) C.yellow else C.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberEditor(vm: AppViewModel, initial: TeamMember, onClose: () -> Unit) {
    val version = vm.version ?: return
    var m by remember { mutableStateOf(initial) }
    var pickMoveSlot by remember { mutableStateOf<Int?>(null) }
    val learnset by produceState<List<LearnedMove>>(emptyList(), m.speciesId, version) {
        value = withContext(Dispatchers.IO) { vm.ref.learnset(m.speciesId, version.versionGroupId) }
    }
    val builds by produceState<List<Build>>(emptyList(), m.speciesId, version) {
        value = withContext(Dispatchers.IO) { vm.ref.builds(m.speciesId, version.generation) }
    }
    fun save(n: TeamMember) { m = n; vm.saveMember(n) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(C.bg)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(vm.ref.speciesName(m.speciesId), 22.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { T("Done", color = C.cyan, weight = FontWeight.Bold) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stepper(m.level, { save(m.copy(level = it)) })
                Btn("Entry") { onClose(); vm.entrySpecies = m.speciesId }
                Btn("Remove", color = C.orange, primary = true) { vm.removeMember(m.slot); onClose() }
            }
            Card {
                Label("Moves")
                for (i in 0 until 4) {
                    val name = m.moves.getOrNull(i)
                    val src = name?.let { n -> learnset.firstOrNull { it.name.equals(n, true) || (n.startsWith("Hidden Power") && it.name == "Hidden Power") } }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(C.chip, RoundedCornerShape(10.dp))
                            .clickable { pickMoveSlot = i }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        T("${i + 1}", 12.sp, C.muted, modifier = Modifier.padding(end = 10.dp))
                        T(name ?: "Choose move", 14.sp, if (name == null) C.cyan else C.text, FontWeight.SemiBold, Modifier.weight(1f))
                        if (name != null) T(src?.let { sourceLabel(it) } ?: "Not in ${version.name}", 11.sp, if (src != null) C.cyan else C.orange)
                    }
                }
            }
            Card {
                Label("Builds (Smogon · Gen ${version.generation})")
                if (builds.isEmpty()) T("No builds for this Pokémon in this generation.", 13.sp, C.muted)
                builds.take(8).forEach { b ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(if (b.id == m.buildId) C.line else C.chip, RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T("${b.setName} · ${b.format.uppercase()}", 14.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Btn("Use", primary = true) { save(applyBuild(m, b, learnset)) }
                        }
                        T(b.moves.joinToString(" · ") { it.joinToString(" / ") }, 12.sp, C.muted)
                        val extra = listOfNotNull(b.item?.let { "Item: $it" }, b.nature?.let { "Nature: $it" },
                            b.evs.takeIf { it.isNotEmpty() }?.entries?.joinToString(" / ", prefix = "EVs: ") { "${it.value} ${it.key}" })
                        if (extra.isNotEmpty()) T(extra.joinToString(" · "), 11.sp, C.muted)
                    }
                }
            }
        }
    }

    pickMoveSlot?.let { slot ->
        MovePicker(learnset, onDismiss = { pickMoveSlot = null }) { mv ->
            val list = m.moves.toMutableList()
            while (list.size <= slot) list.add("")
            list[slot] = mv
            save(m.copy(moves = list.filter { it.isNotBlank() }.distinct(), buildId = null))
            pickMoveSlot = null
        }
    }
}

/** Aplica uma build: em cada slot, pega a primeira opção que dá para aprender neste jogo. */
private fun applyBuild(m: TeamMember, b: Build, learnset: List<LearnedMove>): TeamMember {
    val learnable = learnset.map { it.name.lowercase() }.toSet()
    val moves = b.moves.map { opts ->
        opts.firstOrNull { o -> o.lowercase() in learnable || (o.startsWith("Hidden Power") && "hidden power" in learnable) } ?: opts.first()
    }.distinct()
    return m.copy(moves = moves, buildId = b.id)
}

fun sourceLabel(l: LearnedMove): String = when (l.method) {
    "level-up" -> if ((l.level ?: 0) <= 1) "Level 1" else "Level ${l.level}"
    "machine" -> l.tm?.let { if (it > 100) "HM ${it - 100}" else "TM $it" } ?: "TM"
    "tutor" -> "Tutor"
    "egg" -> "Egg"
    else -> cap(l.method)
}

@Composable
private fun MovePicker(learnset: List<LearnedMove>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(C.bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("Choose a move", 18.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { T("Close", color = C.cyan) }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(learnset.distinctBy { it.name }) { l ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(C.card, RoundedCornerShape(10.dp))
                            .clickable { onPick(l.name) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        T(l.name, 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        T(sourceLabel(l), 12.sp, C.muted)
                    }
                }
            }
        }
    }
}
