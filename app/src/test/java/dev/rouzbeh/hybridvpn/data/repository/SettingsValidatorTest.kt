package dev.rouzbeh.hybridvpn.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsValidatorTest {

    @Test
    fun `isValidIpv4 accepts strict IPv4 literals and rejects invalid inputs`() {
        assertTrue(SettingsValidator.isValidIpv4("8.8.8.8"))
        assertTrue(SettingsValidator.isValidIpv4("0.0.0.0"))
        assertTrue(SettingsValidator.isValidIpv4("255.255.255.255"))
        assertTrue(SettingsValidator.isValidIpv4("94.140.14.14"))

        assertFalse(SettingsValidator.isValidIpv4(""))
        assertFalse(SettingsValidator.isValidIpv4(" 8.8.8.8"))
        assertFalse(SettingsValidator.isValidIpv4("8.8.8.8:53"))
        assertFalse(SettingsValidator.isValidIpv4("8.8.8.8,1.1.1.1"))
        assertFalse(SettingsValidator.isValidIpv4("256.1.1.1"))
        assertFalse(SettingsValidator.isValidIpv4("08.8.8.8"))
        assertFalse(SettingsValidator.isValidIpv4("1.2.3"))
        assertFalse(SettingsValidator.isValidIpv4("1.2.3.4.5"))
        assertFalse(SettingsValidator.isValidIpv4("dns.google"))
    }

    @Test
    fun `isValidXrayDnsAddress accepts IPv4, localhost, tcp, https, and quic schemes`() {
        assertTrue(SettingsValidator.isValidXrayDnsAddress("8.8.8.8"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("localhost"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("LOCALHOST"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("tcp://1.1.1.1"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("tcp://1.1.1.1:5353"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("tcp+local://8.8.8.8"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("https://dns.google/dns-query"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("https+local://1.1.1.1/dns-query"))
        assertTrue(SettingsValidator.isValidXrayDnsAddress("quic://dns.adguard-dns.com:853"))

        assertFalse(SettingsValidator.isValidXrayDnsAddress(""))
        assertFalse(SettingsValidator.isValidXrayDnsAddress("tcp://dns.google"))
        assertFalse(SettingsValidator.isValidXrayDnsAddress("tcp://1.1.1.1/dns-query"))
        assertFalse(SettingsValidator.isValidXrayDnsAddress("tcp://1.1.1.1:70000"))
        assertFalse(SettingsValidator.isValidXrayDnsAddress("ftp://1.1.1.1"))
        assertFalse(SettingsValidator.isValidXrayDnsAddress("https://999.999.999.999/dns-query"))
        assertFalse(SettingsValidator.isValidXrayDnsAddress("8.8.8.8 1.1.1.1"))
    }

    @Test
    fun `isValidHttpUrl accepts http and https URLs and rejects invalid URLs`() {
        assertTrue(SettingsValidator.isValidHttpUrl("https://www.google.com/generate_204"))
        assertTrue(SettingsValidator.isValidHttpUrl("http://cp.cloudflare.com/generate_204"))
        assertTrue(SettingsValidator.isValidHttpUrl("http://1.1.1.1:8080/test"))

        assertFalse(SettingsValidator.isValidHttpUrl(""))
        assertFalse(SettingsValidator.isValidHttpUrl("ftp://example.com/file"))
        assertFalse(SettingsValidator.isValidHttpUrl("https://"))
        assertFalse(SettingsValidator.isValidHttpUrl("www.google.com/generate_204"))
        assertFalse(SettingsValidator.isValidHttpUrl("https://www.google.com/generate 204"))
        assertFalse(SettingsValidator.isValidHttpUrl("https://www.google.com/generate_204\n"))
    }

    @Test
    fun `sanitizeUserAgent strips CRLF and control characters and falls back when blank`() {
        assertEquals("HybridNest/1.3", SettingsValidator.sanitizeUserAgent("  HybridNest/1.3  "))
        assertEquals("EvilAgentX-Injected: 1", SettingsValidator.sanitizeUserAgent("EvilAgent\r\nX-Injected: 1\u0000"))
        assertEquals(SettingsValidator.DEFAULT_SUB_USER_AGENT, SettingsValidator.sanitizeUserAgent("   \r\n\t  "))
        assertEquals("", SettingsValidator.sanitizeUserAgent("   ", defaultValue = ""))
    }
}
