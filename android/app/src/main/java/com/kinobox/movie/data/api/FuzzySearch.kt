package com.kinobox.movie.data.api

import kotlin.math.min

/**
 * Pure Kotlin typo-tolerant fuzzy matcher for <50ms instant local search
 * and offline/typo fallback.
 */
object FuzzySearch {

    fun filterAndRank(pool: List<SubjectItem>, query: String): List<SubjectItem> {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return pool

        return pool.mapNotNull { item ->
            val score = scoreItem(item, tokens, query.trim().lowercase())
            if (score > 0) item to score else null
        }
            .sortedWith(compareByDescending<Pair<SubjectItem, Int>> { it.second }.thenBy { it.first.title })
            .map { it.first }
    }

    fun scoreItem(item: SubjectItem, tokens: List<String>, rawLowerQuery: String): Int {
        val titleLower = item.title.lowercase()
        val haystackWords = tokenize("$titleLower ${item.genre.lowercase()} ${item.releaseYear}")
        if (haystackWords.isEmpty()) return 0

        var total = 0
        if (titleLower == rawLowerQuery) total += 200
        else if (titleLower.startsWith(rawLowerQuery)) total += 120
        else if (titleLower.contains(rawLowerQuery)) total += 80

        val compactTitle = titleLower.replace(Regex("[^a-z0-9]"), "")
        val compactQuery = rawLowerQuery.replace(Regex("[^a-z0-9]"), "")
        if (compactQuery.length >= 3) {
            when {
                compactTitle == compactQuery -> total += 180
                compactTitle.startsWith(compactQuery) -> total += 130
                compactTitle.contains(compactQuery) -> total += 95
            }
        }

        for (token in tokens) {
            var bestTokenScore = 0
            for (word in haystackWords) {
                val s = when {
                    word == token -> 60
                    word.startsWith(token) -> 45
                    word.contains(token) -> 35
                    else -> {
                        val maxDist = when {
                            token.length >= 6 -> 2
                            token.length >= 3 -> 1
                            else -> 0
                        }
                        if (maxDist > 0 && kotlin.math.abs(word.length - token.length) <= maxDist) {
                            val d = levenshtein(token, word, maxDist)
                            if (d <= maxDist) 30 - d * 10 else 0
                        } else if (token.length >= 4 && isSubsequence(token, word)) {
                            18
                        } else {
                            0
                        }
                    }
                }
                if (s > bestTokenScore) bestTokenScore = s
            }
            // Also check subsequence across full title (e.g. "spdrmn" -> "spider-man")
            if (bestTokenScore == 0 && token.length >= 4 && isSubsequence(token, titleLower.replace(" ", ""))) {
                bestTokenScore = 15
            }
            if (bestTokenScore == 0) return 0
            total += bestTokenScore
        }
        return total
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var i = 0
        var j = 0
        while (i < needle.length && j < haystack.length) {
            if (needle[i] == haystack[j]) i++
            j++
        }
        return i == needle.length
    }

    fun levenshtein(a: String, b: String, maxLimit: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        if (kotlin.math.abs(a.length - b.length) > maxLimit) return maxLimit + 1

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > maxLimit) return maxLimit + 1
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
