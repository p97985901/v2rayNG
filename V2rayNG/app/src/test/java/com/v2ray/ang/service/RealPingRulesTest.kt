package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RealPingRulesTest {

    @Test
    fun medianOfThreeSamplesIsTheMiddleValue() {
        assertEquals(150L, RealPingRules.median(listOf(150L, 120L, 900L)))
        assertEquals(150L, RealPingRules.median(listOf(900L, 120L, 150L)))
    }

    @Test
    fun medianOfEvenCountIsMeanOfMiddleValues() {
        assertEquals(15L, RealPingRules.median(listOf(10L, 20L)))
        assertEquals(7L, RealPingRules.median(listOf(4L, 9L, 6L, 8L)))
    }

    @Test
    fun medianRejectsEmptySamples() {
        assertThrows(IllegalArgumentException::class.java) { RealPingRules.median(emptyList()) }
    }

    @Test
    fun countryCodeIsNormalizedAndInvalidValuesAreRejected() {
        assertEquals("GB", RealPingRules.normalizeCountryCode(" gb "))
        assertNull(RealPingRules.normalizeCountryCode(null))
        assertNull(RealPingRules.normalizeCountryCode(""))
        assertNull(RealPingRules.normalizeCountryCode("X1"))
        assertNull(RealPingRules.normalizeCountryCode("GBR"))
        assertNull(RealPingRules.normalizeCountryCode("XX"))
        assertNull(RealPingRules.normalizeCountryCode("ZZ"))
    }

    @Test
    fun flagIsBuiltFromRegionalIndicatorsOfTheCountryCode() {
        // U+1F1EC U+1F1E7 = regional indicator G + B
        assertEquals("\uD83C\uDDEC\uD83C\uDDE7", RealPingRules.countryFlag("GB"))
        assertEquals("\uD83C\uDDFA\uD83C\uDDF8", RealPingRules.countryFlag("us"))
        assertEquals("", RealPingRules.countryFlag(null))
        assertEquals("", RealPingRules.countryFlag("XX"))
    }

    @Test
    fun publicUnicastAddressesAreAcceptedAsExitIps() {
        assertTrue(RealPingRules.isPublicExitIp("8.8.8.8"))
        assertTrue(RealPingRules.isPublicExitIp("172.32.0.1"))
        assertTrue(RealPingRules.isPublicExitIp("2606:4700::1111"))
        assertTrue(RealPingRules.isPublicExitIp("2001:4860:4860::8888"))
    }

    @Test
    fun fakeIpBenchmarkAndPrivateAddressesAreRejected() {
        val rejected = listOf(
            "198.18.0.5",      // fake-ip pool
            "198.19.255.255",  // fake-ip pool upper end
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.255",
            "192.168.1.1",
            "100.64.0.1",      // CGNAT
            "127.0.0.1",
            "169.254.1.1",
            "0.0.0.0",
            "224.0.0.1",
            "240.0.0.1",
            "fc00::1",         // ULA (fake-ip v6 pools live here)
            "fd12::1",
            "fe80::1",
            "::1",
            "::",
            "2001:db8::1",
            "ff02::1",
        )
        rejected.forEach { assertFalse(RealPingRules.isPublicExitIp(it), it) }
    }

    @Test
    fun nonLiteralOrEmptyValuesAreNeverExitIps() {
        assertFalse(RealPingRules.isPublicExitIp(null))
        assertFalse(RealPingRules.isPublicExitIp(""))
        assertFalse(RealPingRules.isPublicExitIp("example.com"))
        assertFalse(RealPingRules.isPublicExitIp("dead"))
        assertFalse(RealPingRules.isPublicExitIp("1.2.3"))
        assertFalse(RealPingRules.isPublicExitIp("999.1.1.1"))
    }
}
