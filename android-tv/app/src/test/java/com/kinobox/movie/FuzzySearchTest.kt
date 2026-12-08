package com.kinobox.movie.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzySearchTest {

    private val catalog = listOf(
        SubjectItem(subjectId = "1", title = "Avatar", coverUrl = "", genre = "Action, Sci-Fi", releaseYear = "2009"),
        SubjectItem(subjectId = "2", title = "Inception", coverUrl = "", genre = "Sci-Fi, Thriller", releaseYear = "2010"),
        SubjectItem(subjectId = "3", title = "Stranger Things [Hindi]", coverUrl = "", subjectType = 2, genre = "Drama, Horror", releaseYear = "2016"),
        SubjectItem(subjectId = "4", title = "Spider-Man: No Way Home", coverUrl = "", genre = "Action, Adventure", releaseYear = "2021"),
        SubjectItem(subjectId = "5", title = "Jailer 2 [Hindi]", coverUrl = "", genre = "Action, Comedy", releaseYear = "2026")
    )

    @Test
    fun typoTolerantMatches_findExpectedTitles() {
        val avatar = FuzzySearch.filterAndRank(catalog, "avatr")
        assertEquals("Avatar", avatar.firstOrNull()?.title)

        val inception = FuzzySearch.filterAndRank(catalog, "incption")
        assertEquals("Inception", inception.firstOrNull()?.title)

        val stranger = FuzzySearch.filterAndRank(catalog, "strangr thngs")
        assertEquals("Stranger Things [Hindi]", stranger.firstOrNull()?.title)

        val jailer = FuzzySearch.filterAndRank(catalog, "jaler")
        assertEquals("Jailer 2 [Hindi]", jailer.firstOrNull()?.title)
    }

    @Test
    fun subsequenceMatch_findsSpiderMan() {
        val res = FuzzySearch.filterAndRank(catalog, "spdrmn")
        assertTrue(res.any { it.subjectId == "4" })
    }

    @Test
    fun exactAndPrefixMatches_outrankFuzzy() {
        val items = listOf(
            SubjectItem(subjectId = "10", title = "Avatars of War", coverUrl = ""),
            SubjectItem(subjectId = "11", title = "Avatar", coverUrl = "")
        )
        val res = FuzzySearch.filterAndRank(items, "avatar")
        assertEquals("Avatar", res.first().title)
    }

    @Test
    fun hyphenatedQuery_matchesSpacedAndCollapsedTitles() {
        val items = listOf(
            SubjectItem(subjectId = "20", title = "Hanuman Ansh [Hindi]", coverUrl = ""),
            SubjectItem(subjectId = "21", title = "Hanu Man [Hindi]", coverUrl = ""),
            SubjectItem(subjectId = "22", title = "Hanuman", coverUrl = "")
        )
        val res = FuzzySearch.filterAndRank(items, "hanu-man")
        assertEquals(3, res.size)
        assertTrue(res.take(2).any { it.subjectId == "21" })
        assertTrue(res.take(2).any { it.subjectId == "22" })
    }

    @Test
    fun extraFillerWords_andUnicodeDiacritics_stillMatch() {
        val items = listOf(
            SubjectItem(subjectId = "30", title = "Hanu Man", coverUrl = "", releaseYear = "2024"),
            SubjectItem(subjectId = "31", title = "Amélie", coverUrl = "", releaseYear = "2001"),
            SubjectItem(subjectId = "32", title = "Wrong Man", coverUrl = "", releaseYear = "2022")
        )
        val hanuman = FuzzySearch.filterAndRank(items, "hanu man 2024 movie")
        assertEquals("Hanu Man", hanuman.firstOrNull()?.title)

        val amelie = FuzzySearch.filterAndRank(items, "amelie")
        assertEquals("Amélie", amelie.firstOrNull()?.title)
    }

    @Test
    fun rankSearchCatalog_hidesUnplayableWhenPlayableExists_andPushesRelatedToBottom() {
        val mixed = listOf(
            SubjectItem(subjectId = "40", title = "Blue Box", coverUrl = "", releaseYear = "2026", hasResource = false),
            SubjectItem(subjectId = "41", title = "Blue Box [CAM]", coverUrl = "", releaseYear = "2024", hasResource = true),
            SubjectItem(subjectId = "42", title = "Blue Box S1-S2", coverUrl = "", releaseYear = "2024", hasResource = true),
            SubjectItem(subjectId = "43", title = "Lunch Box", coverUrl = "", releaseYear = "2004", hasResource = true, isRelatedSuggestion = true)
        )
        val ranked = FuzzySearch.rankSearchCatalog(mixed, "blue box")
        assertTrue(ranked.none { it.subjectId == "40" })
        assertEquals("Blue Box S1-S2", ranked.first().title)
        assertEquals("Lunch Box", ranked.last().title)

        val unplayableOnly = listOf(
            SubjectItem(subjectId = "50", title = "Blue Box", coverUrl = "", releaseYear = "2026", hasResource = false)
        )
        assertEquals(listOf("50"), FuzzySearch.rankSearchCatalog(unplayableOnly, "blue box").map { it.subjectId })
    }
}
