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
 * Interpreta o texto da tela de batalha e separa o lado do ADVERSÁRIO do seu.
 *
 * Ordem de confiança:
 * 1) Captura: "Gotcha! X was caught!"
 * 2) Frases que dizem o lado: "Wild X appeared!", "The opposing X…", "Foe X…", "The foe's X…"
 * 3) "… sent out X!" — só se X não for conhecido como seu
 * 4) HUD do adversário: nome na metade de cima COM o nível ao lado ("Lv5", ":L5", "L50").
 *    Linhas do histórico (log do Showdown, caixas de texto) não têm nível, então não entram.
 *
 * Seus Pokémon são aprendidos pelas frases "Go! X", "Come back, X", "You sent out X" e por
 * "X used …" sem "opposing/foe/wild" quando a tela usa esses prefixos. Ficam guardados por 5 min.
 */
class OcrParser(private val matcher: NameMatcher) {

    private val name = """([A-Z♀♂.'\- ]{3,14}?)"""
    private val wild = Regex("""WI[LI]D\s+$name\s+APP""")
    private val sent = Regex("""SENT\s+OUT\s+$name\s*[!.]?\s*$""")
    private val caught = Regex("""(?:GOTCHA!?\s*)?$name\s+WAS\s+CAUGHT""")
    private val enemyPrefix = Regex("""(?:THE\s+)?(?:OPPOSING|FOE'?S?|WILD)\s+$name(?=\s+(?:USED|LOST|IS|WAS|FAINTED|APPEARED|FELL|TOOK|HAD|RESTORED|USE|'S|!|\.|,)|$|!)""")
    private val ownGo = Regex("""(?:^|\s)GO[!,]?\s+$name\s*!?\s*$""")
    private val ownBack = Regex("""COME\s+BACK,?\s+$name\s*!?\s*$""")
    private val ownSent = Regex("""YOU\s+SENT\s+OUT\s+$name\s*!?\s*$""")
    private val usedLine = Regex("""^(?:THE\s+)?$name\s+USED\s""")
    private val levelRx = Regex("""(?:LV|LY|:L|\bL)\s*[.:]?\s*(\d{1,3})\b""")

    /** species_id -> último momento em que foi visto do SEU lado */
    private val own = HashMap<Int, Long>()
    private fun isOwn(id: Int) = (own[id] ?: 0L) > System.currentTimeMillis() - 5 * 60_000
    private fun markOwn(id: Int?) { if (id != null) own[id] = System.currentTimeMillis() }

    fun parse(lines: List<OcrLine>): OcrEvent? {
        val ups = lines.map { it.text.uppercase().replace("\n", " ").trim() }
        val all = ups.joinToString(" ")

        // ---- aprende quais são os SEUS Pokémon
        ups.forEach { l ->
            (ownGo.find(l) ?: ownBack.find(l) ?: ownSent.find(l))?.let { markOwn(species(it.groupValues[1])) }
        }
        val usesSidePrefix = all.contains("OPPOSING") || Regex("""\bFOE""").containsMatchIn(all)
        if (usesSidePrefix) ups.forEach { l ->
            if (!l.contains("OPPOSING") && !l.contains("FOE") && !l.contains("WILD")) usedLine.find(l)?.let { markOwn(species(it.groupValues[1])) }
        }

        // ---- 1) captura
        caught.find(all)?.let { m -> species(m.groupValues[1])?.let { return OcrEvent(it, null, OcrEvent.Kind.CAUGHT, all) } }

        // ---- 2) frases com o lado explícito (a mais recente = mais abaixo na tela)
        val sided = lines.indices.sortedByDescending { lines[it].centerY }.firstNotNullOfOrNull { i ->
            val l = ups[i]
            wild.find(l)?.let { m -> species(m.groupValues[1])?.let { it to OcrEvent.Kind.WILD_APPEARED } }
                ?: enemyPrefix.find(l)?.let { m ->
                    species(m.groupValues[1])?.takeIf { !isOwn(it) }?.let { it to if (l.contains("WILD")) OcrEvent.Kind.WILD_APPEARED else OcrEvent.Kind.TRAINER_SENT }
                }
        } ?: wild.find(all)?.let { m -> species(m.groupValues[1])?.let { it to OcrEvent.Kind.WILD_APPEARED } }
        if (sided != null) return OcrEvent(sided.first, hudLevel(lines, ups, sided.first), sided.second, all)

        // ---- 3) "sent out X" que não seja seu
        lines.indices.sortedBy { lines[it].centerY }.mapNotNull { i -> sent.find(ups[i])?.let { species(it.groupValues[1]) } }.lastOrNull { !isOwn(it) }?.let {
            return OcrEvent(it, hudLevel(lines, ups, it), OcrEvent.Kind.TRAINER_SENT, all)
        }

        // ---- 4) HUD do adversário: metade de cima, com nível na mesma linha ou logo ao lado
        for (i in lines.indices.filter { lines[it].centerY < 0.5f }.sortedBy { lines[it].centerY }) {
            val up = ups[i]
            for (word in up.split(Regex("""[\s:/]+"""))) {
                val clean = word.replace(Regex("""(LV|:L|L)\d+$"""), "")
                val sp = matcher.match(clean) ?: continue
                if (sp.second > 1 || isOwn(sp.first)) continue
                val lv = levelRx.find(up.substringAfter(word.take(3), up))?.groupValues?.get(1)?.toIntOrNull()
                    ?: nearbyLevel(lines, ups, lines[i])
                    ?: continue // sem nível perto: provavelmente texto do histórico, não o HUD
                return OcrEvent(sp.first, lv.takeIf { it in 1..100 }, OcrEvent.Kind.ENEMY_HUD, up)
            }
        }
        return null
    }

    private fun species(text: String): Int? {
        val t = text.trim().trimEnd('!', '.', ',')
        matcher.match(t)?.let { return it.first }
        // às vezes o OCR junta/separa palavras: tenta cada palavra
        return t.split(" ").firstNotNullOfOrNull { matcher.match(it)?.first }
    }

    /** Nível do HUD do adversário: linha na metade de cima que tenha o nome dele, senão qualquer nível no topo. */
    private fun hudLevel(lines: List<OcrLine>, ups: List<String>, speciesId: Int): Int? {
        val top = lines.indices.filter { lines[it].centerY < 0.5f }
        val withName = top.firstOrNull { i -> ups[i].split(Regex("""[\s:/]+""")).any { w -> matcher.match(w.replace(Regex("""(LV|:L|L)\d+$"""), ""))?.first == speciesId } }
        val candidates = listOfNotNull(withName) + top
        return candidates.firstNotNullOfOrNull { i -> levelRx.find(ups[i])?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..100 } }
    }

    private fun nearbyLevel(lines: List<OcrLine>, ups: List<String>, line: OcrLine): Int? =
        lines.indices.filter { kotlin.math.abs(lines[it].centerY - line.centerY) < 0.06f && kotlin.math.abs(lines[it].centerX - line.centerX) < 0.25f }
            .firstNotNullOfOrNull { levelRx.find(ups[it])?.groupValues?.get(1)?.toIntOrNull() }
}
