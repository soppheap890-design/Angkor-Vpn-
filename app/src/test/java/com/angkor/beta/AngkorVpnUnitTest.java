package com.angkor.beta;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AngkorVpnUnitTest {

    @Test
    public void testOvpnDirectiveParsing() {
        VpnServer server = new VpnServer("kh_01", "ANGKOR KHMER 01", "KH", "Phnom Penh");
        server.setOvpnConfig("client\ndev tun\nproto udp\nremote vpn.example.net 1194\nauth-user-pass\n");
        assertTrue(server.hasConfig());
        assertEquals("vpn.example.net", server.getRemoteHost());
        assertEquals(1194, server.getRemotePort());
        assertTrue(server.isRequiresAuth());
    }

    @Test
    public void testMissingConfigServerIsNotReady() {
        VpnServer server = new VpnServer("sg_01", "ANGKOR SINGAPORE 01", "SG", "Singapore");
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
    public void testEngineErrorClassification() {
        assertEquals(
                OpenVpnManager.ErrorCategory.AUTH_FAILED,
                OpenVpnManager.classifyEngineError("AUTH: Received control message: AUTH_FAILED")
        );
        assertEquals(
                OpenVpnManager.ErrorCategory.CONNECTION_TIMEOUT,
                OpenVpnManager.classifyEngineError("TLS Error: TLS handshake failed (timeout)")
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
                OpenVpnManager.ErrorCategory.SERVER_UNAVAILABLE,
                OpenVpnManager.classifyEngineError("TCP: connect to gateway failed: Connection refused")
        );
    }
}
