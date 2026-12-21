package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CountrySearchTest {

    @Test
    fun chineseEnglishAndCodeSearchResolveToTheSameCountry() {
        assertEquals(setOf("GB"), CountrySearch.codesFor("英国"))
        assertEquals(setOf("GB"), CountrySearch.codesFor("United Kingdom"))
        assertEquals(setOf("GB"), CountrySearch.codesFor("united  kingdom"))
        assertEquals(setOf("GB"), CountrySearch.codesFor("gb"))
        assertEquals(setOf("GB"), CountrySearch.codesFor("UK"))
        assertEquals(setOf("US"), CountrySearch.codesFor("US"))
        assertEquals(setOf("HK"), CountrySearch.codesFor("香港"))
        assertEquals(setOf("HK"), CountrySearch.codesFor("Hong Kong"))
    }

    @Test
    fun unknownOrBlankSearchTextNamesNoCountry() {
        assertTrue(CountrySearch.codesFor("").isEmpty())
        assertTrue(CountrySearch.codesFor("   ").isEmpty())
        assertTrue(CountrySearch.codesFor("vmess").isEmpty())
        assertTrue(CountrySearch.codesFor("英").isEmpty())
    }

    @Test
    fun nodeNameMentionsItsCountryByFlagCodeOrName() {
        val gb = setOf("GB")
        assertTrue(CountrySearch.remarksMentionCountry("\uD83C\uDDEC\uD83C\uDDE7 01", gb))
        assertTrue(CountrySearch.remarksMentionCountry("GB-01", gb))
        assertTrue(CountrySearch.remarksMentionCountry("UK London 02", gb))
        assertTrue(CountrySearch.remarksMentionCountry("英国 01", gb))
        assertTrue(CountrySearch.remarksMentionCountry("United Kingdom node", gb))
        assertTrue(CountrySearch.remarksMentionCountry("香港01", setOf("HK")))
        assertTrue(CountrySearch.remarksMentionCountry("Hong Kong 02", setOf("HK")))
    }

    @Test
    fun nodeNameDoesNotMatchUnrelatedWordsOrPrefixes() {
        assertFalse(CountrySearch.remarksMentionCountry("Node in Tokyo", setOf("IN")))
        assertFalse(CountrySearch.remarksMentionCountry("bus line 1", setOf("US")))
        assertFalse(CountrySearch.remarksMentionCountry("Nigeria-1", setOf("NE")))
        assertFalse(CountrySearch.remarksMentionCountry("", setOf("GB")))
        assertFalse(CountrySearch.remarksMentionCountry("GB-01", emptySet()))
    }
}
