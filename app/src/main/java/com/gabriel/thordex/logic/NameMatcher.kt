package com.gabriel.thordex.logic

/** Encontra a espécie a partir de texto lido pelo OCR, tolerando erros (l/I, 0/O...). */
class NameMatcher(names: List<Pair<Int, String>>) {

    private val entries: List<Pair<Int, String>> = names.map { (id, n) -> id to norm(n) }.filter { it.second.length >= 3 }
    private val exact: Map<String, Int> = entries.associate { it.second to it.first }

    companion object {
        fun norm(s: String): String = s.uppercase()
            .replace("♀", "F").replace("♂", "M")
            .replace('0', 'O').replace('1', 'I').replace('5', 'S').replace('L', 'I') // confusões comuns do OCR
            .filter { it in 'A'..'Z' }
    }

    /** Melhor espécie para uma palavra (ou duas juntas). Retorna (species_id, distância). */
    fun match(token: String): Pair<Int, Int>? {
        val n = norm(token)
        if (n.length < 3) return null
        exact[n]?.let { return it to 0 }
        val maxDist = when {
            n.length <= 4 -> 0
            n.length <= 7 -> 1
            else -> 2
        }
        if (maxDist == 0) return null
        var best: Pair<Int, Int>? = null
        for ((id, name) in entries) {
            if (kotlin.math.abs(name.length - n.length) > maxDist) continue
            val d = levenshtein(n, name, maxDist)
            if (d <= maxDist && (best == null || d < best.second)) best = id to d
        }
        return best
    }

    private fun levenshtein(a: String, b: String, limit: Int): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > limit) return limit + 1
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}
