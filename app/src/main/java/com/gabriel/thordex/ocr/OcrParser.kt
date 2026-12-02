package com.gabriel.thordex.ocr

import com.gabriel.thordex.logic.NameMatcher

/** Uma linha de texto reconhecida, com a posição vertical relativa (0 = topo da tela, 1 = base). */
data class OcrLine(val text: String, val centerY: Float, val centerX: Float)

data class OcrEvent(
    val speciesId: Int,
    val level: Int?,
    val kind: Kind,
    val raw: String,
    val timestamp: Long = System.currentTimeMillis(),
) {
    enum class Kind { WILD_APPEARED, TRAINER_SENT, ENEMY_HUD, CAUGHT }
}

/**
 * Interpreta o texto da tela de batalha.
 * 1) Frases da caixa de texto: "Wild X appeared!", "sent out X", "Gotcha! X was caught!".
 * 2) HUD do inimigo: nome + "Lv" na metade de cima da tela (nos jogos clássicos o HUD do inimigo fica no topo).
 */
class OcrParser(private val matcher: NameMatcher) {

    private val wild = Regex("""WI[LI]D\s+([A-Z♀♂.'\- ]{3,14}?)\s+APP""")
    private val sent = Regex("""SENT\s+OUT\s+([A-Z♀♂.'\- ]{3,14})""")
    private val caught = Regex("""(?:GOTCHA!?\s*)?([A-Z♀♂.'\- ]{3,14}?)\s+WAS\s+CAUGHT""")
    private val levelRx = Regex("""(?:LV|LY|:L|L)\s*[.:]?\s*(\d{1,3})""")

    fun parse(lines: List<OcrLine>): OcrEvent? {
        val all = lines.joinToString(" ") { it.text }.uppercase().replace("\n", " ")

        caught.find(all)?.let { m -> species(m.groupValues[1])?.let { return OcrEvent(it, null, OcrEvent.Kind.CAUGHT, all) } }
        wild.find(all)?.let { m -> species(m.groupValues[1])?.let { return OcrEvent(it, hudLevel(lines, it), OcrEvent.Kind.WILD_APPEARED, all) } }
        sent.find(all)?.let { m -> species(m.groupValues[1])?.let { return OcrEvent(it, hudLevel(lines, it), OcrEvent.Kind.TRAINER_SENT, all) } }

        // HUD do inimigo: linha na metade de cima com nome de Pokémon
        for (line in lines.filter { it.centerY < 0.5f }.sortedBy { it.centerY }) {
            val up = line.text.uppercase()
            for (word in up.split(Regex("""[\s:/]+"""))) {
                val clean = word.replace(Regex("""(LV|:L)\d+$"""), "")
                val sp = matcher.match(clean) ?: continue
                if (sp.second > 1) continue
                val lv = levelRx.find(up.substringAfter(word.take(3), up))?.groupValues?.get(1)?.toIntOrNull()
                    ?: nearbyLevel(lines, line)
                return OcrEvent(sp.first, lv?.takeIf { it in 1..100 }, OcrEvent.Kind.ENEMY_HUD, up)
            }
        }
        return null
    }

    private fun species(text: String): Int? {
        val t = text.trim()
        matcher.match(t)?.let { return it.first }
        // às vezes o OCR junta/separa palavras: tenta cada palavra
        return t.split(" ").firstNotNullOfOrNull { matcher.match(it)?.first }
    }

    private fun hudLevel(lines: List<OcrLine>, speciesId: Int): Int? =
        lines.filter { it.centerY < 0.5f }.firstNotNullOfOrNull { l ->
            levelRx.find(l.text.uppercase())?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..100 }
        }

    private fun nearbyLevel(lines: List<OcrLine>, line: OcrLine): Int? =
        lines.filter { kotlin.math.abs(it.centerY - line.centerY) < 0.06f }
            .firstNotNullOfOrNull { levelRx.find(it.text.uppercase())?.groupValues?.get(1)?.toIntOrNull() }
}
