package com.gabriel.thordex.logic

/** Perfil de regras do jogo. Montado pela geração; o jogador pode sobrescrever (ROM hacks). */
data class GameRules(
    val generation: Int,
    val splitByMoveType: Boolean,
    val unifiedSpecial: Boolean,
    val abilities: Boolean,
    val heldItems: Boolean,
    val natures: Boolean,
    val darkSteelTypes: Boolean,
    val fairyType: Boolean,
) {
    companion object {
        /** Chave, rótulo e valor padrão por geração — usado na tela Game. */
        val definitions: List<Triple<String, String, (Int) -> Boolean>> = listOf(
            Triple("split", "Split by move type") { g: Int -> g <= 3 },
            Triple("special", "Single Special stat") { g: Int -> g == 1 },
            Triple("abilities", "Abilities") { g: Int -> g >= 3 },
            Triple("items", "Held items") { g: Int -> g >= 2 },
            Triple("natures", "Natures") { g: Int -> g >= 3 },
            Triple("darksteel", "Dark & Steel types") { g: Int -> g >= 2 },
            Triple("fairy", "Fairy type") { g: Int -> g >= 6 },
        )

        fun forGeneration(gen: Int, overrides: Map<String, Boolean> = emptyMap()): GameRules {
            fun v(key: String) = overrides[key] ?: definitions.first { it.first == key }.third(gen)
            return GameRules(
                generation = gen,
                splitByMoveType = v("split"),
                unifiedSpecial = v("special"),
                abilities = v("abilities"),
                heldItems = v("items"),
                natures = v("natures"),
                darkSteelTypes = v("darksteel"),
                fairyType = v("fairy"),
            )
        }
    }
}
