package com.gabriel.thordex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import com.gabriel.thordex.data.Spot
import com.gabriel.thordex.logic.Recommendation
import com.gabriel.thordex.ocr.OcrBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class BattleData(
    val rec: Recommendation,
    val weak: List<Pair<String, Double>>,
    val spots: List<Spot>,
    val seen: Boolean,
    val caught: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BattleScreen(vm: AppViewModel, onStartOcr: () -> Unit, onStopOcr: () -> Unit) {
    val version = vm.version ?: return
    val running by OcrBus.running.collectAsState()
    val status by OcrBus.status.collectAsState()
    val lastText by OcrBus.lastText.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val enemy = vm.enemy
    val rules = vm.rules

    val data by produceState<BattleData?>(null, enemy, vm.team, version, vm.overrides, vm.dexVersion) {
        value = if (enemy == null) null else withContext(Dispatchers.IO) {
            val rec = vm.recommender.recommend(version, rules, enemy.speciesId, enemy.level, vm.team)
            val weak = vm.ref.typesInGeneration(version.generation)
                .filter { rules.fairyType || it != "fairy" }
                .filter { rules.darkSteelTypes || (it != "dark" && it != "steel") }
                .map { it to vm.recommender.effectiveness(it, rec.enemy, rules) }
                .filter { it.second != 1.0 }
                .sortedByDescending { it.second }
            val dex = vm.player.dex(version.id)[enemy.speciesId]
            BattleData(rec, weak, vm.ref.spots(enemy.speciesId, version.id), dex?.first == true, dex?.second == true)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dot(if (running) C.cyan else C.muted)
            T("${version.name} · $status", 12.sp, C.muted, modifier = Modifier.weight(1f))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (running) Btn("Stop OCR") { onStopOcr() } else Btn("Start live OCR", primary = true) { onStartOcr() }
            Btn("TV camera") { vm.cameraOpen = true }
            Btn("Search") { picking = true }
        }

        val ctx = androidx.compose.ui.platform.LocalContext.current
        // aparelho com uma tela só (celular, Retroid, Odin…): sugere o painel flutuante
        val singleScreen = remember { ctx.getSystemService(android.hardware.display.DisplayManager::class.java).displays.size <= 1 }
        if (singleScreen && !vm.player.overlayEnabled) {
            Card(borderColor = C.cyan) {
                T("Single-screen device?", 15.sp, weight = FontWeight.Bold)
                T("Turn on the floating panel in the Game tab to see ThorDex on top of the game.", 12.sp, C.muted)
                Btn("Open Game settings") { vm.tab = Tab.GAME }
            }
        }
        if (enemy == null) {
            Card {
                T("No Pokémon yet", 18.sp, weight = FontWeight.Bold)
                T(if (singleScreen) "Start live OCR and enter a battle in your game, or search a Pokémon manually." else "Start live OCR and enter a battle on the top screen, or search a Pokémon manually.", 13.sp, C.muted)
                if (running && lastText.isNotBlank()) T("Reading: $lastText", 11.sp, C.muted)
            }
        } else {
            val d = data
            Card {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PokeSprite(enemy.speciesId, version.versionGroup, 64)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        T("#%03d · ${enemy.source}".format(enemy.speciesId), 11.sp, C.muted)
                        T(vm.ref.speciesName(enemy.speciesId), 24.sp, weight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { d?.rec?.enemy?.types?.forEach { TypePill(it) } }
                    }
                    Stepper(enemy.level, { vm.enemy = enemy.copy(level = it) })
                }
                val caught = d?.caught == true
                val statusText = if (caught) "Caught" else if (d?.seen == true) "Seen · not caught yet" else "New"
                if (LocalCompact.current) {
                    // celular na vertical: status numa linha, botões na outra
                    T(statusText, 12.sp, if (caught) C.cyan else C.yellow, FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Btn(if (caught) "Unmark caught" else "Mark caught") { vm.setCaught(enemy.speciesId, !caught) }
                        Btn("Entry") { vm.entrySpecies = enemy.speciesId }
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(statusText, 12.sp, if (caught) C.cyan else C.yellow, FontWeight.SemiBold, Modifier.weight(1f))
                    Btn(if (caught) "Unmark caught" else "Mark caught") { vm.setCaught(enemy.speciesId, !caught) }
                    Btn("Entry") { vm.entrySpecies = enemy.speciesId }
                }
            }

            if (d != null) {
                RecommendationCard(vm, d.rec)
                Card {
                    Label("Weak to / resists")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        d.weak.forEach { (t, m) ->
                            val txt = "${cap(t)} ${fmtMult(m)}×"
                            when {
                                m > 1 -> Pill(txt, C.orange)
                                m == 0.0 -> Pill(txt, C.line, C.text)
                                else -> Pill(txt, C.cyan)
                            }
                        }
                    }
                }
                Card {
                    Label("Where to find in ${version.name}")
                    if (d.spots.isEmpty()) T(if (vm.isChampions) "Pokémon Champions is a battle-only game: no wild encounters." else "Not found in the wild in this game (or no data).", 13.sp, C.muted)
                    d.spots.take(4).forEach { s ->
                        Row(Modifier.fillMaxWidth()) {
                            T("${s.location} · ${cap(s.method)}", 13.sp, modifier = Modifier.weight(1f))
                            T("Lv. ${s.minLevel}–${s.maxLevel} · ${s.chance}%", 13.sp, C.muted)
                        }
                    }
                }
            }
        }
    }

    if (picking) {
        val names = remember(version) { vm.ref.availableSpecies(version) }
        SpeciesPicker(names, "Enemy Pokémon", onDismiss = { picking = false }) { id ->
            picking = false
            vm.setEnemy(id, vm.enemy?.level ?: vm.defaultLevel(), "Manual")
            vm.tab = Tab.BATTLE
        }
    }
}

fun fmtMult(m: Double): String = when (m) {
    0.25 -> "¼"; 0.5 -> "½"; else -> if (m == m.toLong().toDouble()) m.toLong().toString() else m.toString()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecommendationCard(vm: AppViewModel, rec: Recommendation) {
    Card(borderColor = C.yellow) {
        Label("Recommended Pokémon", C.yellow)
        if (rec.ranking.isEmpty()) {
            T("Add your team in the Team tab to get a recommendation.", 13.sp, C.muted)
            Btn("Open Team", primary = true) { vm.tab = Tab.TEAM }
            return@Card
        }
        val top = rec.ranking.first()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PokeSprite(top.mon.speciesId, vm.version?.versionGroup, 52)
            Column(Modifier.weight(1f)) {
                T("Send ${top.mon.name}", 20.sp, weight = FontWeight.Bold)
                T("Lv. ${top.member.level}" + (top.bestMove?.let { " · use $it" } ?: ""), 12.sp, C.muted)
            }
            T("%.1f".format(top.score), 20.sp, C.yellow, FontWeight.Bold)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            top.reasons.forEach { (t, good) -> Pill(t, if (good) C.cyan else C.orange, size = 11.sp) }
        }
        if (rec.enemyMoves.isNotEmpty()) T("Enemy moves (predicted): " + rec.enemyMoves.joinToString(" · ") { it.name }, 11.sp, C.muted)
        if (rec.ranking.size > 1) {
            Label("Other options")
            rec.ranking.drop(1).forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(c.mon.name, 13.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(0.35f))
                    val line = when {
                        c.bestMove == null -> "no moves set"
                        c.hitsToKo >= 99 -> "can't damage it"
                        else -> "${c.bestMove} · KO in ${c.hitsToKo}"
                    }
                    T(line, 12.sp, C.muted, modifier = Modifier.weight(0.5f))
                    T("%.2f".format(c.score), 12.sp, C.muted)
                }
            }
        }
    }
}
