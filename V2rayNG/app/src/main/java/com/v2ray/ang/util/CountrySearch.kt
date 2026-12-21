package com.v2ray.ang.util

import com.v2ray.ang.service.RealPingRules
import java.util.Locale

/**
 * Maps search text to ISO 3166-1 alpha-2 codes, and checks whether a node name mentions one of those countries.
 * Accepted search text: the country name in English, Simplified or Traditional Chinese, the ISO code, or a
 * common alias such as UK for GB. Matching is case-insensitive and ignores surrounding and repeated spaces.
 */
object CountrySearch {

    /** Informal short codes used in node names (case-sensitive token in node names). */
    private val tokenAliases = mapOf("UK" to "GB")

    /** Common name variants that the platform's display names do not cover (e.g. CLDR "Hong Kong SAR China"). */
    private val nameAliases = listOf(
        "Hong Kong" to "HK", "香港" to "HK",
        "Taiwan" to "TW", "台湾" to "TW", "臺灣" to "TW",
        "Macau" to "MO", "Macao" to "MO", "澳门" to "MO", "澳門" to "MO",
        "USA" to "US", "America" to "US", "美國" to "US",
    )

    private val nameLocales = listOf(Locale.ENGLISH, Locale.SIMPLIFIED_CHINESE, Locale.TRADITIONAL_CHINESE)

    private val namesByCode: Map<String, Set<String>> by lazy {
        Locale.getISOCountries().associateWith { code ->
            namesFor(code) + nameAliases.filter { it.second == code }.map { it.first }
        }
    }

    private val codesByKey: Map<String, Set<String>> by lazy {
        val index = HashMap<String, MutableSet<String>>()
        fun add(key: String, code: String) {
            index.getOrPut(normalize(key)) { mutableSetOf() }.add(code)
        }
        namesByCode.forEach { (code, names) ->
            add(code, code)
            names.forEach { add(it, code) }
        }
        tokenAliases.forEach { (alias, code) -> add(alias, code) }
        index
    }

    private val tokenPatternByCode: Map<String, Regex> by lazy {
        namesByCode.keys.associateWith { code ->
            val tokens = (listOf(code) + tokenAliases.filterValues { it == code }.keys).joinToString("|")
            // Node names use upper-case codes ("GB-01", "UK London"); a lower-case "in" must not match India.
            Regex("(?<![A-Za-z])(?:$tokens)(?![A-Za-z])")
        }
    }

    /** Country codes that the search text refers to; empty when the text names no country. */
    fun codesFor(searchText: String): Set<String> {
        val key = normalize(searchText)
        if (key.isEmpty()) return emptySet()
        return codesByKey[key].orEmpty()
    }

    /**
     * True when a node name mentions one of [codes]: its flag emoji, its upper-case code or alias as a
     * separate token, or its country name (whole word for English, substring for Chinese).
     */
    fun remarksMentionCountry(remarks: String, codes: Set<String>): Boolean {
        if (remarks.isBlank() || codes.isEmpty()) return false
        return codes.any { code ->
            remarks.contains(RealPingRules.countryFlag(code)) ||
                tokenPatternByCode[code]?.containsMatchIn(remarks) == true ||
                namesByCode[code].orEmpty().any { name -> nameMentioned(remarks, name) }
        }
    }

    private fun nameMentioned(remarks: String, name: String): Boolean {
        return if (name.all { it.code < 128 }) {
            Regex("(?<![\\p{L}])${Regex.escape(name)}(?![\\p{L}])", RegexOption.IGNORE_CASE).containsMatchIn(remarks)
        } else {
            remarks.contains(name)
        }
    }

    private fun namesFor(code: String): Set<String> {
        val region = Locale.Builder().setRegion(code).build()
        return nameLocales.map { region.getDisplayCountry(it) }
            .filter { it.isNotBlank() && it != code }
            .toSet()
    }

    private fun normalize(text: String): String =
        text.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
}
