package com.gabriel.thordex.ocr

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Canal entre o serviço de captura e a interface. */
object OcrBus {
    val running = MutableStateFlow(false)
    /** true quando a captura de tela foi liberada de forma permanente (sem diálogo) */
    val permanent = MutableStateFlow(false)
    /** pausa manual (ex.: painel flutuante aberto ou usuário pausou) */
    val paused = MutableStateFlow(false)
    /** origem da última leitura: "screen" ou "camera" */
    val source = MutableStateFlow("screen")
    val status = MutableStateFlow("OCR off")
    private val _events = MutableStateFlow<OcrEvent?>(null)
    val events: StateFlow<OcrEvent?> = _events
    val lastText = MutableStateFlow("")

    /** Incrementa quando a Pokédex muda fora da tela do app (ex.: botão "Mark caught" da notificação). */
    val dexTick = MutableStateFlow(0)

    /** Publica um evento; retorna false se for repetição do anterior (mesmo Pokémon há pouco tempo). */
    fun emit(e: OcrEvent): Boolean {
        val prev = _events.value
        // evita repetir o mesmo Pokémon a cada quadro
        if (prev != null && prev.speciesId == e.speciesId && prev.kind == e.kind && e.timestamp - prev.timestamp < 15_000 && (e.level == null || e.level == prev.level)) return false
        _events.value = e
        return true
    }
}
