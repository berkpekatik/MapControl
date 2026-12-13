package com.mapcontrol.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubContributorsTest {

    @Test
    fun parsesLoginAndContributionsInOrder() {
        val list = GithubContributors.parse(
            """[{"login":"berkpekatik","type":"User","contributions":120},{"login":"ali","type":"User","contributions":3}]"""
        )!!
        assertEquals(
            listOf(GithubContributors.Contributor("berkpekatik", 120), GithubContributors.Contributor("ali", 3)),
            list
        )
    }

    @Test
    fun dropsBotsByTypeAndBySuffix() {
        val list = GithubContributors.parse(
            """[{"login":"dependabot[bot]","type":"Bot","contributions":9},
               {"login":"renovate[bot]","type":"User","contributions":4},
               {"login":"ci-helper","type":"Bot","contributions":2},
               {"login":"ayse","type":"User","contributions":1}]"""
        )!!
        assertEquals(listOf("ayse"), list.map { it.login })
    }

    @Test
    fun skipsEntriesWithoutLoginAndToleratesMissingFields() {
        val list = GithubContributors.parse("""[{"contributions":5},{"login":"x"},"junk",null]""")!!
        assertEquals(listOf(GithubContributors.Contributor("x", 0)), list)
    }

    @Test
    fun invalidOrNonArrayJsonIsNull() {
        assertNull(GithubContributors.parse(null))
        assertNull(GithubContributors.parse(""))
        assertNull(GithubContributors.parse("not json"))
        assertNull(GithubContributors.parse("""{"message":"API rate limit exceeded"}"""))
    }

    @Test
    fun emptyArrayIsEmptyListNotNull() {
        assertTrue(GithubContributors.parse("[]")!!.isEmpty())
    }

    @Test
    fun freshnessWindowIs24Hours() {
        val now = 1_000_000_000_000L
        val h = 60L * 60 * 1000
        assertTrue(GithubContributors.isFresh(now - 23 * h, now))
        assertFalse(GithubContributors.isFresh(now - 24 * h, now))
        assertFalse(GithubContributors.isFresh(now - 48 * h, now))
    }

    @Test
    fun neverFetchedOrFutureTimestampIsStale() {
        val now = 1_000_000_000_000L
        assertFalse(GithubContributors.isFresh(0L, now))
        assertFalse(GithubContributors.isFresh(now + 1, now))
    }
}
