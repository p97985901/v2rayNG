package com.v2ray.ang.service

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Pure rules for the real-delay test: sample aggregation, exit validation, and country display. */
internal object RealPingRules {
    /** Number of end-to-end samples per node. Every sample must succeed for a node to be ranked. */
    const val SAMPLE_COUNT = 3

    /** Stored in `testDelayMillis` when a node failed for a non-timeout reason. */
    const val STATUS_FAILED = -1L

    /** Stored in `testDelayMillis` when a sample did not complete before the deadline. */
    const val STATUS_TIMEOUT = -2L

    private const val REGIONAL_INDICATOR_A = 0x1F1E6

    /** Median of the samples; for an even count, the mean of the two middle values. */
    fun median(samples: List<Long>): Long {
        require(samples.isNotEmpty()) { "median requires at least one sample" }
        val sorted = samples.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /** Returns an upper-case ISO 3166-1 alpha-2 code, or null when the value is not a real country code. */
    fun normalizeCountryCode(raw: String?): String? {
        val code = raw?.trim()?.uppercase() ?: return null
        if (code.length != 2 || !code.all { it in 'A'..'Z' }) return null
        if (code == "XX" || code == "ZZ") return null
        return code
    }

    /** Flag emoji built from the regional indicator symbols of a country code; empty when invalid. */
    fun countryFlag(countryCode: String?): String {
        val code = normalizeCountryCode(countryCode) ?: return ""
        return code.map { String(Character.toChars(REGIONAL_INDICATOR_A + (it - 'A'))) }.joinToString("")
    }

    /**
     * True only for a literal public unicast address. Rejects private, loopback, link-local,
     * CGNAT, multicast, reserved, documentation, and the 198.18.0.0/15 fake-IP/benchmark range.
     */
    fun isPublicExitIp(raw: String?): Boolean {
        val ip = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val address = parseLiteral(ip) ?: return false
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) {
            return false
        }
        val b = address.address.map { it.toInt() and 0xFF }
        return when (address) {
            is Inet4Address -> when {
                b[0] == 0 || b[0] >= 240 -> false
                b[0] == 100 && b[1] in 64..127 -> false
                b[0] == 198 && (b[1] == 18 || b[1] == 19) -> false
                b[0] == 192 && b[1] == 0 && (b[2] == 0 || b[2] == 2) -> false
                b[0] == 198 && b[1] == 51 && b[2] == 100 -> false
                b[0] == 203 && b[1] == 0 && b[2] == 113 -> false
                else -> true
            }
            is Inet6Address -> when {
                (b[0] and 0xFE) == 0xFC -> false
                b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0D && b[3] == 0xB8 -> false
                else -> true
            }
            else -> false
        }
    }

    /** Parses only literal addresses so that no DNS lookup can happen here. */
    private fun parseLiteral(ip: String): InetAddress? {
        val isIpv4 = ip.count { it == '.' } == 3 && ip.all { it.isDigit() || it == '.' }
        val isIpv6 = ip.contains(':') && ip.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        if (!isIpv4 && !isIpv6) return null
        return try {
            InetAddress.getByName(ip)
        } catch (_: Exception) {
            null
        }
    }
}
