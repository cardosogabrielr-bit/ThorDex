package com.gabriel.thordex

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gabriel.thordex.data.PlayerDb
import com.gabriel.thordex.data.RefDb
import com.gabriel.thordex.data.TeamMember
import com.gabriel.thordex.data.Version
import com.gabriel.thordex.logic.GameRules
import com.gabriel.thordex.logic.NameMatcher
import com.gabriel.thordex.logic.Recommender
import com.gabriel.thordex.ocr.OcrBus
import com.gabriel.thordex.ocr.OcrEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab(val label: String) { BATTLE("Battle"), TEAM("Team"), DEX("Pokédex"), GAME("Game"), ABOUT("About") }

data class Enemy(val speciesId: Int, val level: Int, val source: String)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    var ready by mutableStateOf(false)
        private set
    lateinit var ref: RefDb
        private set
    lateinit var player: PlayerDb
        private set
    lateinit var recommender: Recommender
        private set
    lateinit var matcher: NameMatcher
        private set

    var tab by mutableStateOf(Tab.BATTLE)
    var entrySpecies by mutableStateOf<Int?>(null)      // ficha aberta (sobre a aba atual)
    var version by mutableStateOf<Version?>(null)
        private set
    var overrides by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    var team by mutableStateOf<List<TeamMember>>(emptyList())
        private set
    var enemy by mutableStateOf<Enemy?>(null)
    var dexVersion by mutableIntStateOf(0)                // muda quando a Pokédex muda, para recarregar telas

    val rules: GameRules get() = GameRules.forGeneration(version?.generation ?: 3, overrides)

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ref = RefDb.get(app)
                player = PlayerDb.get(app)
                recommender = Recommender(ref)
                matcher = NameMatcher(ref.speciesNames)
                ref.versions // pré-carrega
                com.gabriel.thordex.data.Sprites.init(app)
            }
            selectVersion(player.currentVersionId)
            ready = true
            launch { OcrBus.dexTick.collect { dexVersion++ } }
            OcrBus.events.collect { e -> if (e != null) onOcr(e) }
        }
    }

    /** Câmera aberta (modo "Jogo na TV") */
    var cameraOpen by mutableStateOf(false)

    val isChampions: Boolean get() = version?.versionGroup == "champions"

    /** Nível padrão de um Pokémon novo: 50 no Champions (batalhas niveladas), senão a média do time. */
    fun defaultLevel(): Int = if (isChampions) 50 else team.map { it.level }.average().takeIf { !it.isNaN() }?.toInt() ?: 10

    fun selectVersion(id: Int) {
        val v = ref.version(id)
        ref.championsMode = v.versionGroup == "champions"
        version = v
        player.currentVersionId = v.id
        overrides = player.ruleOverrides(v.id)
        team = player.team(v.id)
        dexVersion++
    }

    fun setRule(key: String, value: Boolean?) {
        val v = version ?: return
        val m = overrides.toMutableMap()
        val default = GameRules.definitions.first { it.first == key }.third(v.generation)
        if (value == null || value == default) m.remove(key) else m[key] = value
        overrides = m
        player.setRuleOverrides(v.id, m)
    }

    fun resetRules() {
        val v = version ?: return
        overrides = emptyMap()
        player.setRuleOverrides(v.id, emptyMap())
    }

    // ---------------------------------------------------------------- time
    fun saveMember(m: TeamMember) {
        val v = version ?: return
        player.saveMember(v.id, m)
        team = player.team(v.id)
    }

    fun removeMember(slot: Int) {
        val v = version ?: return
        player.removeMember(v.id, slot)
        team = player.team(v.id)
    }

    // ---------------------------------------------------------------- Pokédex / OCR
    fun setEnemy(speciesId: Int, level: Int, source: String) {
        enemy = Enemy(speciesId, level.coerceIn(1, 100), source)
        val v = version ?: return
        player.markSeen(v.id, speciesId, source, level)
        dexVersion++
    }

    fun setCaught(speciesId: Int, caught: Boolean) {
        val v = version ?: return
        player.setCaught(v.id, speciesId, caught)
        dexVersion++
    }

    private fun onOcr(e: OcrEvent) {
        val v = version ?: return
        when (e.kind) {
            OcrEvent.Kind.CAUGHT -> { player.setCaught(v.id, e.speciesId, true, "screen_ocr"); dexVersion++ }
            else -> {
                val lv = e.level ?: enemy?.takeIf { it.speciesId == e.speciesId }?.level ?: guessLevel()
                enemy = Enemy(e.speciesId, lv, "Live OCR")
                player.markSeen(v.id, e.speciesId, "screen_ocr", e.level, e.raw)
                dexVersion++
                tab = Tab.BATTLE
                entrySpecies = null
            }
        }
    }

    /** Sem nível lido: usa a média do time como estimativa. */
    private fun guessLevel(): Int = defaultLevel()
}
