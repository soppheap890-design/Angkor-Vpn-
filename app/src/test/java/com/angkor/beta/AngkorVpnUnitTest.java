package com.angkor.beta;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AngkorVpnUnitTest {

    @Test
    public void testOvpnTransportDnsAndTlsParsing() {
        VpnServer tcpServer = new VpnServer("vg_01", "Japan • public-vpn-101", "JP", "Japan");
        tcpServer.setOvpnConfig(
                "client\ndev tun\nproto tcp-client\nremote vpn.example.net 443\n"
                        + "dhcp-option DNS 1.1.1.1\nauth-user-pass\n<ca>\nCERT\n</ca>\n"
        );
        assertTrue(tcpServer.hasConfig());
        assertTrue(tcpServer.isTcpTransport());
        assertEquals("TCP", tcpServer.getProtocol());
        assertTrue(tcpServer.hasValidDnsDirectives());
        assertTrue(tcpServer.hasTlsDirectives());
        assertEquals("vpn.example.net", tcpServer.getRemoteHost());
        assertEquals(443, tcpServer.getRemotePort());
        assertTrue(tcpServer.isRequiresAuth());

        VpnServer badDnsServer = new VpnServer("bad_dns", "Bad DNS", "US", "United States");
        badDnsServer.setOvpnConfig("client\ndev tun\nremote 198.51.100.5 1194\ndhcp-option DNS 999.999.1.1\n");
        assertFalse(badDnsServer.hasValidDnsDirectives());
        assertFalse(badDnsServer.hasConfig());

        VpnServer missingCaTlsServer = new VpnServer("bad_tls", "Bad TLS", "US", "United States");
        missingCaTlsServer.setOvpnConfig("client\ndev tun\ntls-client\nremote 198.51.100.6 1194\n");
        assertFalse(missingCaTlsServer.hasTlsDirectives());
    }

    @Test
    public void testExponentialRetryBackoff() {
        assertEquals(3000L, AutoConnectManager.computeBackoffDelayMs(0));
        assertEquals(6000L, AutoConnectManager.computeBackoffDelayMs(1));
        assertEquals(12000L, AutoConnectManager.computeBackoffDelayMs(2));
        assertEquals(24000L, AutoConnectManager.computeBackoffDelayMs(3));
        assertEquals(30000L, AutoConnectManager.computeBackoffDelayMs(4));
        assertEquals(30000L, AutoConnectManager.computeBackoffDelayMs(8));
    }

    @Test
    public void testMissingConfigServerIsNotReady() {
        VpnServer server = new VpnServer("sg_01", "Singapore • sg-relay", "SG", "Singapore");
        assertFalse(server.hasConfig());
        assertFalse(server.isAvailable());
    }

    @Test
    public void testTelemetryFormatting() {
        assertEquals("0.0 KB/s", ConnectionMonitor.formatSpeed(0));
        assertEquals("1.5 KB/s", ConnectionMonitor.formatSpeed(1536));
        assertEquals("01:01:05", ConnectionMonitor.formatDuration(3665));
        assertEquals("2.0 MB", ConnectionMonitor.formatBytes(2L * 1024L * 1024L));
    }

    @Test
    public void testSpeedMbpsFormatting() {
        assertEquals("-- Mbps", VpnServer.formatSpeedMbps(0L));
        assertEquals("500 Kbps", VpnServer.formatSpeedMbps(500_000L));
        assertEquals("85.4 Mbps", VpnServer.formatSpeedMbps(85_400_000L));
    }

    @Test
    public void testVpnGateCsvParsingAndFiltering() {
        String validOvpn = "client\ndev tun\nproto tcp\nremote 203.0.113.10 443\nauth-user-pass\n";
        String validB64 = Base64.getEncoder().encodeToString(validOvpn.getBytes(StandardCharsets.UTF_8));
        String udpOvpn = "client\ndev tun\nproto udp\nremote 198.51.100.77 1194\nauth-user-pass\n<ca>\nCERT\n</ca>\n";
        String udpB64 = Base64.getEncoder().encodeToString(udpOvpn.getBytes(StandardCharsets.UTF_8));
        String noRemoteOvpn = "client\ndev tun\n";
        String noRemoteB64 = Base64.getEncoder().encodeToString(noRemoteOvpn.getBytes(StandardCharsets.UTF_8));

        String csv = "*vpn_servers\n"
                + "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n"
                + "public-vpn-bad,203.0.113.20,999999,15,50000000,Japan,JP,10,1000,50,10000,2weeks,Vol,,\n"
                + "public-vpn-noremote,203.0.113.30,888888,20,40000000,Japan,JP,10,1000,50,10000,2weeks,Vol,," + noRemoteB64 + "\n"
                + "public-vpn-jp,203.0.113.10,1500000,28,85400000,Japan,JP,120,360000,5000,900000,2weeks,TsukubaRelay,, " + validB64 + "\n"
                + "public-vpn-kr,198.51.100.77,1200000,-,42000000,\"Korea, Republic of\",KR,85,120000,3000,500000,2weeks,\"Seoul, Academic\",Hello," + udpB64 + "\n"
                + "*\n";

        FreeServerManager.VpnGateParseResult parsed = FreeServerManager.parseVpnGateCsvDetailed(csv, null);
        assertTrue(parsed.csvHeaderFound);
        assertEquals(4, parsed.totalServerRows);
        assertEquals(2, parsed.validServerCount);
        assertEquals(2, parsed.validOvpnCount);

        List<VpnServer> relays = parsed.servers;
        assertEquals(2, relays.size());

        VpnServer relay = relays.get(0);
        assertEquals("JP", relay.getCountryCode());
        assertEquals("Japan", relay.getCountryName());
        assertEquals("public-vpn-jp", relay.getHostname());
        assertEquals("203.0.113.10", relay.getIp());
        assertEquals("203.0.113.10", relay.getRemoteHost());
        assertEquals(443, relay.getRemotePort());
        assertEquals("TCP", relay.getProtocol());
        assertEquals(28, relay.getLatencyMs());
        assertEquals(85_400_000L, relay.getReportedSpeedBps());
        assertTrue(relay.isPublicRelay());
        assertTrue(relay.isRequiresAuth());
        assertTrue(relay.isAvailable());
        assertEquals("vpn", relay.getUsername());
        assertEquals("vpn", relay.getPassword());

        // Quoted comma fields + missing ping ('-') must still be parsed and retained
        VpnServer krRelay = relays.get(1);
        assertEquals("KR", krRelay.getCountryCode());
        assertEquals("Korea, Republic of", krRelay.getCountryName());
        assertEquals("198.51.100.77", krRelay.getIp());
        assertEquals(-1, krRelay.getLatencyMs());
        assertEquals("UDP", krRelay.getProtocol());
        assertTrue(krRelay.isAvailable());
        assertTrue(krRelay.getDisplayHostname().contains("198.51.100.77"));
    }

    @Test
    public void testHeaderColumnMatchingWithReorderedColumnsAndMalformedCsv() {
        String validOvpn = "client\ndev tun\nproto udp\nremote 203.0.113.99 1194\n";
        String validB64 = Base64.getEncoder().encodeToString(validOvpn.getBytes(StandardCharsets.UTF_8));

        String reorderedCsv = "*vpn_servers\r\n"
                + "#OpenVPN_ConfigData_Base64,CountryLong,CountryShort,IP,HostName,Ping,Speed,Score\r\n"
                + validB64 + ",\"Singapore, Central\",SG,203.0.113.99,sg-node-1,0,65000000,9001\r\n"
                + "*\r\n";

        FreeServerManager.VpnGateParseResult parsed = FreeServerManager.parseVpnGateCsvDetailed(reorderedCsv, null);
        assertTrue(parsed.csvHeaderFound);
        assertEquals(1, parsed.totalServerRows);
        assertEquals(1, parsed.validServerCount);
        assertEquals(1, parsed.validOvpnCount);

        VpnServer sg = parsed.servers.get(0);
        assertEquals("Singapore, Central", sg.getCountryName());
        assertEquals("SG", sg.getCountryCode());
        assertEquals("203.0.113.99", sg.getIp());
        assertEquals("sg-node-1", sg.getHostname());
        assertEquals(-1, sg.getLatencyMs());
        assertEquals(65_000_000L, sg.getReportedSpeedBps());

        // Missing header yields csvHeaderFound == false and non-empty parserError
        FreeServerManager.VpnGateParseResult malformed = FreeServerManager.parseVpnGateCsvDetailed("*vpn_servers\n*\n", null);
        assertFalse(malformed.csvHeaderFound);
        assertEquals(0, malformed.validServerCount);
        assertFalse(malformed.parserError.isEmpty());
    }

    @Test
    public void testLanguageResolution() {
        assertEquals("km", LanguageManager.resolveLocaleTag("km"));
        assertEquals("km", LanguageManager.resolveLocaleTag("km_KH"));
        assertEquals("vi", LanguageManager.resolveLocaleTag("vi"));
        assertEquals("vi", LanguageManager.resolveLocaleTag("vi-VN"));
        assertEquals("en", LanguageManager.resolveLocaleTag("en"));
        assertEquals("en", LanguageManager.resolveLocaleTag("fr"));
        assertEquals("en", LanguageManager.resolveLocaleTag(null));
        assertEquals("en", LanguageManager.resolveLocaleTag(""));
    }

    @Test
    public void testEngineErrorClassification() {
        assertEquals(
                OpenVpnManager.ErrorCategory.AUTH_FAILED,
                OpenVpnManager.classifyEngineError("AUTH: Received control message: AUTH_FAILED")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.TLS_HANDSHAKE_FAILED,
                OpenVpnManager.classifyEngineError("TLS Error: TLS handshake failed")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.SERVER_TIMEOUT,
                OpenVpnManager.classifyEngineError("Server poll timeout; operation timed out")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.INVALID_CONFIG,
                OpenVpnManager.classifyEngineError("Options error: Unrecognized option or missing parameter")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.NO_INTERNET,
                OpenVpnManager.classifyEngineError("write UDP: Network is unreachable")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.SERVICE_INIT_FAILED,
                OpenVpnManager.classifyEngineError("ERROR: Cannot open TUN/TAP dev /dev/tun")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.EXEC_FALLBACK_REQUIRED,
                OpenVpnManager.classifyEngineError("Cannot run program libovpnexec.so: error=13, Permission denied")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.NO_AVAILABLE_SERVER,
                OpenVpnManager.classifyEngineError("TCP: connect to gateway failed: Connection refused")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.MISSING_CERTIFICATES,
                OpenVpnManager.classifyEngineError("Options error: Cannot load certificate file client.crt")
        );
    }

    @Test
    public void testOvpnExtensionAndBaseNameHelpers() {
        assertTrue(FileManager.hasOvpnExtension("cambodia_gaming.ovpn"));
        assertTrue(FileManager.hasOvpnExtension("OFFICE.OVPN"));
        assertFalse(FileManager.hasOvpnExtension("notes.txt"));
        assertFalse(FileManager.hasOvpnExtension(null));
        assertEquals("cambodia_gaming", FileManager.stripOvpnExtension("cambodia_gaming.ovpn"));
    }
}
