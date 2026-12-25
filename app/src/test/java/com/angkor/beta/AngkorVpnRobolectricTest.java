package com.angkor.beta;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Looper;

import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowConnectivityManager;
import org.robolectric.shadows.ShadowNetwork;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.shadows.ShadowVpnService;

import de.blinkt.openvpn.core.ConnectionStatus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Robolectric stability tests covering network switching (Wi-Fi <-> Mobile Data),
 * offline transitions, invalid configs, VPN permission denial, repeated connect/disconnect, and long-session stats.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {36})
public class AngkorVpnRobolectricTest {

    private Context context;
    private ConnectivityManager connectivityManager;
    private ShadowConnectivityManager shadowCm;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        try {
            java.lang.reflect.Field fmInstance = FileManager.class.getDeclaredField("instance");
            fmInstance.setAccessible(true);
            fmInstance.set(null, null);
        } catch (Exception ignored) {
        }
        connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        shadowCm = Shadows.shadowOf(connectivityManager);
        ShadowVpnService.setPrepareResult(null);
        setActiveTransport(ConnectivityManager.TYPE_WIFI, NetworkCapabilities.TRANSPORT_WIFI);
    }

    @After
    public void tearDown() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @SuppressWarnings("deprecation")
    private void setActiveTransport(int legacyType, int transportCapability) {
        shadowCm.clearAllNetworks();

        NetworkInfo networkInfo = ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                legacyType,
                0,
                true,
                true
        );
        Network network = ShadowNetwork.newInstance(legacyType + 100);
        shadowCm.addNetwork(network, networkInfo);
        shadowCm.setActiveNetworkInfo(networkInfo);

        NetworkCapabilities caps = ShadowNetworkCapabilities.newInstance();
        ShadowNetworkCapabilities shadowCaps = Shadows.shadowOf(caps);
        shadowCaps.addTransportType(transportCapability);
        shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
        shadowCm.setNetworkCapabilities(network, caps);
        shadowCm.setDefaultNetworkActive(true);
    }

    @Test
    public void testNoInternetFailsCleanlyWithoutFakeConnection() {
        shadowCm.clearAllNetworks();
        ConnectionMonitor monitor = ConnectionMonitor.getInstance(context);
        assertFalse(monitor.refreshNetworkAvailability());

        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        vpnManager.disconnect(true);
        boolean started = vpnManager.startOneTapConnection(false, null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(started);
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.NO_INTERNET, vpnManager.getLastErrorCategory());
    }

    @Test
    public void testInvalidConfigAndDnsAreRejected() {
        ConnectionMonitor monitor = ConnectionMonitor.getInstance(context);
        assertTrue(monitor.refreshNetworkAvailability());

        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        vpnManager.disconnect(true);

        VpnServer invalid = new VpnServer("bad_1", "Broken Relay", "JP", "Japan");
        invalid.setOvpnConfig("client\ndev tun\nremote 203.0.113.5 1194\ndhcp-option DNS invalid_ip\n");

        boolean started = vpnManager.connect(invalid);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(started);
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.INVALID_CONFIG, vpnManager.getLastErrorCategory());
    }

    @Test
    public void testRepeatedConnectDisconnectAndNetworkTransportSwitch() {
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        AutoConnectManager autoConnect = AutoConnectManager.getInstance(context);
        autoConnect.resetManualStopForUserConnect();

        VpnServer sampleServer = new VpnServer("vg_sample", "Japan • relay-1", "JP", "Japan");
        sampleServer.setOvpnConfig(
                "client\ndev tun\nproto tcp\nremote 203.0.113.55 443\n"
                        + "resolv-retry infinite\nnobind\npersist-key\npersist-tun\n"
                        + "auth-user-pass\n"
                        + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n"
        );
        sampleServer.setUsername("vpn");
        sampleServer.setPassword("vpn");
        boolean started = vpnManager.connect(sampleServer);
        assertTrue("Expected connect() to start, category=" + vpnManager.getLastErrorCategory(), started);
        assertEquals(OpenVpnManager.VpnState.CONNECTING, vpnManager.getCurrentState());
        assertTrue(vpnManager.isConnectedOrConnecting());

        // Duplicate one-tap trigger while already connecting must be ignored
        assertFalse(vpnManager.startOneTapConnection(false, null));

        // Authenticate and reach CONNECTED only when LEVEL_CONNECTED fires
        vpnManager.updateState("AUTH", "Server replied", 0, ConnectionStatus.LEVEL_CONNECTING_SERVER_REPLIED, new Intent());
        assertEquals(OpenVpnManager.VpnState.AUTHENTICATING, vpnManager.getCurrentState());

        vpnManager.updateState("CONNECTED", "SUCCESS", 0, ConnectionStatus.LEVEL_CONNECTED, new Intent());
        assertEquals(OpenVpnManager.VpnState.CONNECTED, vpnManager.getCurrentState());

        // Simulate Wi-Fi -> Mobile Data transport switch while CONNECTED
        setActiveTransport(ConnectivityManager.TYPE_MOBILE, NetworkCapabilities.TRANSPORT_CELLULAR);
        vpnManager.onNetworkTransportChanged(
                ConnectionMonitor.NetworkTransport.WIFI,
                ConnectionMonitor.NetworkTransport.CELLULAR
        );
        assertEquals(OpenVpnManager.VpnState.RECONNECTING, vpnManager.getCurrentState());

        // Manual disconnect resets auto-reconnect and cancels tasks
        vpnManager.disconnect(true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(OpenVpnManager.VpnState.DISCONNECTED, vpnManager.getCurrentState());
        assertTrue(vpnManager.isManualDisconnectRequested());
        assertFalse(autoConnect.isAutoReconnectPending());
    }

    @Test
    public void testLongRunningSessionTelemetryAndStatsPersistence() {
        PreferencesManager prefs = PreferencesManager.getInstance(context);
        int sessionsBefore = prefs.getTotalSessions();
        long rxBefore = prefs.getTotalDownloadBytes();
        long txBefore = prefs.getTotalUploadBytes();

        ConnectionMonitor monitor = ConnectionMonitor.getInstance(context);
        monitor.onSessionConnected();
        monitor.onByteCountUpdate(512_000L, 128_000L, 512_000L, 128_000L);
        monitor.onSessionEnded();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertEquals(sessionsBefore + 1, prefs.getTotalSessions());
        assertEquals(rxBefore + 512_000L, prefs.getTotalDownloadBytes());
        assertEquals(txBefore + 128_000L, prefs.getTotalUploadBytes());
    }

    @Test
    public void testServerCooldownAvoidsFailedRelayAndRemembersLastSuccess() {
        FreeServerManager serverManager = FreeServerManager.getInstance(context);
        String id = "vg_test_relay_jp";
        serverManager.recordServerFailure(id);
        assertTrue(serverManager.isInCooldown(id));

        serverManager.recordServerSuccess(id);
        assertFalse(serverManager.isInCooldown(id));
        assertEquals(id, PreferencesManager.getInstance(context).getLastSuccessfulServerId(60_000L));
    }

    @Test
    public void testVpnPermissionDeniedFailsCleanly() {
        ShadowVpnService.setPrepareResult(new Intent("android.net.VpnService.CONFIRM"));
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        vpnManager.disconnect(true);

        boolean started = vpnManager.startOneTapConnection(false, null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertFalse(started);
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.VPN_PERMISSION_DENIED, vpnManager.getLastErrorCategory());
    }

    @Test
    public void testImportFolderInitValidationRenameDeleteAndTempCleanup() throws Exception {
        FileManager fm = FileManager.getInstance(context);
        String folderDisplay = fm.initializeImportFolder();
        assertEquals(FileManager.IMPORT_FOLDER_DISPLAY_PATH, folderDisplay);
        assertTrue(fm.getInternalImportDir().exists());
        assertTrue(PreferencesManager.getInstance(context).isImportFolderInitialized());

        // Write valid .ovpn into internal import folder and verify scanning + validation
        java.io.File sample = new java.io.File(fm.getInternalImportDir(), "kh_node.ovpn");
        String validOvpn = "client\ndev tun\nproto tcp\nremote 203.0.113.80 443\n"
                + "resolv-retry infinite\nnobind\nauth-user-pass\n"
                + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n";
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(sample)) {
            fos.write(validOvpn.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        java.util.List<ImportedOvpnProfile> scanned = fm.scanImportedProfiles();
        assertFalse(scanned.isEmpty());
        ImportedOvpnProfile imported = scanned.get(0);
        assertTrue(imported.isValid());
        assertEquals(ImportedOvpnProfile.ValidationStatus.VALID, imported.getStatus());

        // Verify rename and delete
        assertTrue(fm.renameProfile(imported.getId(), "Angkor VIP"));
        ImportedOvpnProfile renamed = fm.getProfileById(imported.getId());
        assertEquals("Angkor VIP", renamed.getDisplayName());
        assertEquals("Angkor VIP.ovpn", renamed.getFileName());

        // Validate missing certificates detection
        FileManager.ValidationResult missingCert = FileManager.validateOvpnContent(
                context,
                "client\ndev tun\ntls-client\nremote 203.0.113.80 1194\n"
        );
        assertEquals(ImportedOvpnProfile.ValidationStatus.MISSING_CERTIFICATES, missingCert.status);

        // Validate invalid OVPN syntax detection
        FileManager.ValidationResult invalidSyntax = FileManager.validateOvpnContent(context, "not a valid ovpn file");
        assertEquals(ImportedOvpnProfile.ValidationStatus.INVALID_OVPN, invalidSyntax.status);

        // Temporary cleanup must preserve imported profile while clearing cache files
        java.io.File tempFile = new java.io.File(context.getCacheDir(), "stale_temp.log");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tempFile)) {
            fos.write("temp".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        assertTrue(tempFile.exists());
        fm.clearTemporaryFiles();
        assertFalse(tempFile.exists());
        assertEquals(1, fm.scanImportedProfiles().size());

        // Delete profile cleanly
        assertTrue(fm.deleteProfile(imported.getId()));
        assertTrue(fm.scanImportedProfiles().isEmpty());
    }

    @Test
    public void testFreeServerManagerValidatesPublicConfigAndRetainsSearchableRelays() {
        FreeServerManager serverManager = FreeServerManager.getInstance(context);
        serverManager.clearCachedServerState();

        String caOnlyOvpn = "client\ndev tun\nproto udp\nremote 203.0.113.44 1195\n"
                + "resolv-retry infinite\nnobind\npersist-key\npersist-tun\n"
                + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n";
        assertTrue(serverManager.isValidOvpnConfig(caOnlyOvpn));
        assertFalse(serverManager.isValidOvpnConfig("not an ovpn profile"));

        String b64 = java.util.Base64.getEncoder().encodeToString(
                caOnlyOvpn.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
        String csv = "*vpn_servers\n"
                + "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n"
                + "public-vpn-test,203.0.113.44,500000,-,72000000,\"Japan, Tokyo\",JP,12,1000,100,1000,2weeks,Volunteer,, " + b64 + "\n"
                + "*\n";

        FreeServerManager.VpnGateParseResult parsed = FreeServerManager.parseVpnGateCsvDetailed(csv, context);
        assertTrue(parsed.csvHeaderFound);
        assertEquals(1, parsed.validServerCount);
        assertEquals(1, parsed.validOvpnCount);
        assertEquals("Japan, Tokyo", parsed.servers.get(0).getCountryName());
        assertEquals("203.0.113.44", parsed.servers.get(0).getIp());
        assertTrue(parsed.servers.get(0).isAvailable());
    }

    @Test
    public void testAllowFolderPermissionGrantCheckAndRevoke() {
        FileManager fm = FileManager.getInstance(context);
        fm.revokeFolderPermission();
        assertFalse(fm.hasFolderPermission());
        assertEquals("", fm.getAllowedFolderName());

        android.net.Uri treeUri = android.net.Uri.parse(
                "content://com.android.externalstorage.documents/tree/primary%3AAngkorVpn%2Fimport"
        );
        assertTrue(fm.grantFolderPermission(treeUri));
        assertEquals(treeUri.toString(), PreferencesManager.getInstance(context).getImportTreeUri());
        assertTrue(fm.hasFolderPermission());
        assertEquals("AngkorVpn/import", fm.getAllowedFolderName());

        fm.revokeFolderPermission();
        assertFalse(fm.hasFolderPermission());
        assertEquals("", PreferencesManager.getInstance(context).getImportTreeUri());
    }

    @Test
    public void testStableIdsTabDirectivesIpValidationAndDiagnosticsStatus() {
        String tabConfig = "client\n"
                + "dev\ttun\n"
                + "proto\ttcp\n"
                + "remote\t198.51.100.22\t443\n"
                + "resolv-retry infinite\n"
                + "nobind\n"
                + "persist-key\n"
                + "persist-tun\n"
                + "cipher AES-128-CBC\n"
                + "data-ciphers AES-128-CBC\n"
                + "auth SHA1\n"
                + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n"
                + "<cert>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</cert>\n"
                + "<key>\n-----BEGIN PRIVATE KEY-----\nMIIBVQIBADANBgkqhkiG9w0BAQEFAASCAT8wggE7AgEA\n-----END PRIVATE KEY-----\n</key>\n";
        String b64 = java.util.Base64.getEncoder().encodeToString(
                tabConfig.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
        String csv = "*vpn_servers\n"
                + "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n"
                + "relay-a,198.51.100.22,900000,15,50000000,Japan,JP,10,1000,50,100,2weeks,OpA,, " + b64 + "\n"
                + "relay-b,,800000,-,40000000,Japan,JP,8,900,40,90,2weeks,OpB,, " + b64 + "\n"
                + "relay-a-dup,198.51.100.22,700000,22,30000000,Japan,JP,6,800,30,80,2weeks,OpC,, " + b64 + "\n"
                + "*\n";

        FreeServerManager.VpnGateParseResult parsed = FreeServerManager.parseVpnGateCsvDetailed(csv, context);
        assertTrue(parsed.csvHeaderFound);
        assertEquals(3, parsed.totalServerRows);
        assertEquals(3, parsed.validServerCount);
        assertEquals(3, parsed.validOvpnCount);

        VpnServer first = parsed.servers.get(0);
        assertEquals("vg_198_51_100_22_JP", first.getId());
        assertEquals("TCP", first.getProtocol());
        assertEquals("198.51.100.22", first.getIp());
        assertEquals("relay-a • TCP", first.getHostOnlyLabel());

        // Blank CSV IP falls back to remoteHost IP literal
        assertEquals("198.51.100.22", parsed.servers.get(1).getIp());
        // Duplicate IP+country gets stable collision suffix instead of row index
        assertEquals("vg_198_51_100_22_JP_2", parsed.servers.get(2).getId());

        assertTrue(VpnServer.isValidIpAddress("198.51.100.22"));
        assertTrue(VpnServer.isValidIpAddress("2001:db8::1"));
        assertFalse(VpnServer.isValidIpAddress("not-an-ip"));

        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        assertFalse(vpnManager.getEngineStatusLabel().isEmpty());
        assertFalse(vpnManager.getLastConfigStatus().isEmpty());

        FreeServerManager.DiscoveryDebugInfo dbg = new FreeServerManager.DiscoveryDebugInfo();
        dbg.apiStatus = "SUCCESS";
        dbg.httpCode = 200;
        dbg.contentType = "text/plain; charset=utf-8";
        dbg.responseSize = 1234;
        dbg.csvHeaderFound = true;
        dbg.totalServerRows = 95;
        dbg.validServerCount = 95;
        dbg.validOvpnCount = 95;
        FreeServerManager.DiscoveryDebugInfo copy = dbg.copy();
        assertEquals("text/plain; charset=utf-8", copy.contentType);
        assertEquals(200, copy.httpCode);
        assertEquals(95, copy.validOvpnCount);
    }

    @Test
    public void testRealVpnGateSnapshotIfPresent() throws Exception {
        java.io.File snapshot = new java.io.File("/tmp/vpngate_test.csv");
        if (!snapshot.exists()) {
            return;
        }
        String csv = new String(java.nio.file.Files.readAllBytes(snapshot.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        FreeServerManager.VpnGateParseResult parsed = FreeServerManager.parseVpnGateCsvDetailed(csv, context);
        assertTrue("Expected header found in real VPN Gate CSV", parsed.csvHeaderFound);
        assertTrue("Expected >50 real servers, got " + parsed.validServerCount, parsed.validServerCount > 50);
        assertEquals(parsed.validServerCount, parsed.validOvpnCount);

        int profileOk = 0;
        int profileFail = 0;
        String firstFail = "";
        for (VpnServer s : parsed.servers) {
            de.blinkt.openvpn.core.ConfigParser cp = new de.blinkt.openvpn.core.ConfigParser();
            cp.parseConfig(new java.io.StringReader(s.getOvpnConfig()));
            de.blinkt.openvpn.VpnProfile profile = cp.convertProfile();
            int err = profile.checkProfile(context, false);
            if (err == de.blinkt.openvpn.R.string.no_error_found) {
                profileOk++;
            } else {
                profileFail++;
                if (firstFail.isEmpty()) {
                    firstFail = s.getHostname() + ": " + context.getString(err);
                }
            }
        }
        System.out.println("REAL_VPNGATE_CHECK rows=" + parsed.totalServerRows
                + " valid=" + parsed.validServerCount
                + " profileOk=" + profileOk
                + " profileFail=" + profileFail
                + (firstFail.isEmpty() ? "" : " firstFail=" + firstFail));
        assertEquals("Expected all real VPN Gate profiles to pass checkProfile, firstFail=" + firstFail,
                0, profileFail);
    }

    @Test
    public void testStreamingCsvChunkBoundariesAndMidStreamTimeoutSurvival() {
        String sampleConfig = "client\ndev tun\nproto tcp\nremote 203.0.113.55 443\n"
                + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n"
                + "<cert>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</cert>\n"
                + "<key>\n-----BEGIN PRIVATE KEY-----\nMIIBVQIBADANBgkqhkiG9w0BAQEFAASCAT8wggE7AgEA\n-----END PRIVATE KEY-----\n</key>\n";
        String b64 = java.util.Base64.getEncoder().encodeToString(
                sampleConfig.getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
        String payload = "\uFEFF*vpn_servers\r\n"
                + "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\r\n"
                + "stream-1,203.0.113.55,950000,18,80000000,Japan,JP,12,1000,50,100,2weeks,\"Op, \"\"One\"\"\",hello," + b64 + "\r\n"
                + "stream-2,203.0.113.56,850000,25,60000000,Singapore,SG,5,900,40,90,2weeks,OpTwo,msg," + b64 + "\r\n";

        // Simulate a network stream that delivers row 1 cleanly and then times out during row 2
        int cutAt = payload.indexOf("stream-2,") + 20;
        String truncated = payload.substring(0, cutAt);
        java.io.Reader failingReader = new java.io.Reader() {
            int pos = 0;

            @Override
            public int read(char[] cbuf, int off, int len) throws java.io.IOException {
                if (pos >= truncated.length()) {
                    throw new java.net.SocketTimeoutException("Read timed out mid-stream");
                }
                int take = Math.min(3, Math.min(len, truncated.length() - pos)); // Force tiny chunk splits across \r\n & ""
                truncated.getChars(pos, pos + take, cbuf, off);
                pos += take;
                return take;
            }

            @Override
            public void close() {
            }
        };

        FreeServerManager.VpnGateParseResult result = new FreeServerManager.VpnGateParseResult();
        boolean threw = false;
        try {
            FreeServerManager.parseVpnGateCsvStream(failingReader, context, result, null);
        } catch (java.net.SocketTimeoutException expected) {
            threw = true;
        } catch (java.io.IOException unexpected) {
            throw new AssertionError("Unexpected IO exception", unexpected);
        }

        assertTrue("Expected simulated mid-stream timeout", threw);
        assertTrue("Expected header found before timeout", result.csvHeaderFound);
        assertEquals("Expected valid server from row 1 to survive timeout", 1, result.servers.size());
        assertEquals("Op, \"One\"", result.servers.get(0).getOperator());
        assertEquals("203.0.113.55", result.servers.get(0).getIp());
    }

    @Test
    public void testTransientNoNetworkStateDoesNotFailActiveHandshake() throws Exception {
        OpenVpnManager manager = OpenVpnManager.getInstance(context);
        java.lang.reflect.Field stateField = OpenVpnManager.class.getDeclaredField("currentState");
        stateField.setAccessible(true);
        java.lang.reflect.Field manualField = OpenVpnManager.class.getDeclaredField("manualDisconnectRequested");
        manualField.setAccessible(true);
        java.lang.reflect.Field errorCatField = OpenVpnManager.class.getDeclaredField("lastErrorCategory");
        errorCatField.setAccessible(true);

        stateField.set(manager, OpenVpnManager.VpnState.CONNECTING);
        manualField.setBoolean(manager, false);
        errorCatField.set(manager, OpenVpnManager.ErrorCategory.NONE);

        // Ensure Robolectric ConnectivityManager reports an active internet network
        android.net.ConnectivityManager cm =
                (android.net.ConnectivityManager) context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            org.robolectric.shadows.ShadowConnectivityManager shadowCm = org.robolectric.Shadows.shadowOf(cm);
            android.net.Network activeNet = cm.getActiveNetwork();
            if (activeNet != null) {
                android.net.NetworkCapabilities caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
                org.robolectric.Shadows.shadowOf(caps).addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI);
                org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
                org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                shadowCm.setNetworkCapabilities(activeNet, caps);
            }
        }

        // Replay the exact startup sequence from the device logcat:
        // VPN_GENERATE_CONFIG -> NONETWORK -> TCP_CONNECT -> WAIT -> AUTH
        manager.updateState("VPN_GENERATE_CONFIG", "", 0, de.blinkt.openvpn.core.ConnectionStatus.LEVEL_START, null);
        manager.updateState("NONETWORK", "", 0, de.blinkt.openvpn.core.ConnectionStatus.LEVEL_NONETWORK, null);
        assertEquals("Transient NONETWORK must not fail handshake when online",
                OpenVpnManager.VpnState.CONNECTING, manager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.NONE, manager.getLastErrorCategory());

        manager.updateState("TCP_CONNECT", "", 0, de.blinkt.openvpn.core.ConnectionStatus.LEVEL_CONNECTING_NO_SERVER_REPLY_YET, null);
        assertEquals(OpenVpnManager.VpnState.CONNECTING, manager.getCurrentState());

        manager.updateState("AUTH", "", 0, de.blinkt.openvpn.core.ConnectionStatus.LEVEL_CONNECTING_SERVER_REPLIED, null);
        assertEquals(OpenVpnManager.VpnState.AUTHENTICATING, manager.getCurrentState());

        // Reset cleanly
        manager.disconnect(true);
    }

    @Test
    public void testStaleNoProcessDuringServerSwitchIsIgnored() throws Exception {
        OpenVpnManager manager = OpenVpnManager.getInstance(context);
        java.lang.reflect.Field stateField = OpenVpnManager.class.getDeclaredField("currentState");
        stateField.setAccessible(true);
        java.lang.reflect.Field manualField = OpenVpnManager.class.getDeclaredField("manualDisconnectRequested");
        manualField.setAccessible(true);
        java.lang.reflect.Field suppressField = OpenVpnManager.class.getDeclaredField("suppressStaleDisconnectUntilMs");
        suppressField.setAccessible(true);
        java.lang.reflect.Field errCatField = OpenVpnManager.class.getDeclaredField("lastErrorCategory");
        errCatField.setAccessible(true);

        stateField.set(manager, OpenVpnManager.VpnState.CONNECTING);
        manualField.setBoolean(manager, false);
        errCatField.set(manager, OpenVpnManager.ErrorCategory.NONE);
        suppressField.setLong(manager, System.currentTimeMillis() + 3000L);

        // Stale NOPROCESS from previous tunnel teardown must not kill or fail the new handshake
        manager.updateState("NOPROCESS", "NOPROCESS", 0, de.blinkt.openvpn.core.ConnectionStatus.LEVEL_NOTCONNECTED, null);
        assertEquals(OpenVpnManager.VpnState.CONNECTING, manager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.NONE, manager.getLastErrorCategory());

        // Subsequent NONETWORK startup blip during handshake must also stay CONNECTING
        manager.updateState("NONETWORK", "NONETWORK", 0, de.blinkt.openvpn.core.ConnectionStatus.LEVEL_NONETWORK, null);
        assertEquals(OpenVpnManager.VpnState.CONNECTING, manager.getCurrentState());

        // Clean disconnect
        manager.disconnect(true);
    }

    @Test
    public void testThemeManagerSaveRestoreResetAndVpnSafety() throws Exception {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("angkor_vpn_prefs", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();

        // Default theme when nothing stored is NEON
        assertEquals(ThemeManager.AppTheme.NEON, ThemeManager.getCurrentTheme(context));

        // Legacy boolean migration: dark_theme=false -> LIGHT
        prefs.edit().putBoolean("dark_theme", false).commit();
        assertEquals(ThemeManager.AppTheme.LIGHT, ThemeManager.getCurrentTheme(context));

        // Simulate active CONNECTED OpenVPN state and verify switching all 6 themes never disconnects
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        java.lang.reflect.Field stateField = OpenVpnManager.class.getDeclaredField("currentState");
        stateField.setAccessible(true);
        stateField.set(vpnManager, OpenVpnManager.VpnState.CONNECTED);

        for (ThemeManager.AppTheme theme : ThemeManager.AppTheme.values()) {
            ThemeManager.saveTheme(context, theme);
            assertEquals(theme, ThemeManager.getCurrentTheme(context));
            assertEquals(theme.key, prefs.getString("selected_theme", ""));
            assertEquals(!theme.isLight, prefs.getBoolean("dark_theme", true));
            assertEquals("Switching themes must never disconnect active VPN",
                    OpenVpnManager.VpnState.CONNECTED, vpnManager.getCurrentState());
        }

        // Reset to default restores NEON
        ThemeManager.AppTheme reset = ThemeManager.resetToDefault(context);
        assertEquals(ThemeManager.AppTheme.NEON, reset);
        assertEquals(ThemeManager.AppTheme.NEON, ThemeManager.getCurrentTheme(context));

        // Clean up VPN state
        vpnManager.disconnect(true);
    }

    @Test
    public void testThemeActivityRendersSixCardsLivePreviewsAndApplies() {
        ThemeManager.resetToDefault(context);

        org.robolectric.android.controller.ActivityController<ThemeActivity> controller =
                org.robolectric.Robolectric.buildActivity(ThemeActivity.class).setup();
        ThemeActivity activity = controller.get();

        android.widget.LinearLayout grid = activity.findViewById(R.id.theme_grid_container);
        int cardCount = 0;
        android.view.View redCard = null;
        int idx = 0;
        ThemeManager.AppTheme[] themes = ThemeManager.AppTheme.values();
        assertEquals(6, themes.length);
        for (int r = 0; r < grid.getChildCount(); r++) {
            android.view.ViewGroup row = (android.view.ViewGroup) grid.getChildAt(r);
            for (int c = 0; c < row.getChildCount(); c++) {
                android.view.View card = row.getChildAt(c);
                if (card.findViewById(R.id.theme_preview_mini_root) != null) {
                    if (themes[idx] == ThemeManager.AppTheme.RED) {
                        redCard = card;
                    }
                    cardCount++;
                    idx++;
                }
            }
        }
        assertEquals(6, cardCount);
        assertEquals(ThemeManager.AppTheme.NEON, activity.getSavedTheme());
        assertEquals(ThemeManager.AppTheme.NEON, activity.getPreviewTheme());

        // Tapping RED live-previews RED before saving to SharedPreferences
        redCard.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(ThemeManager.AppTheme.RED, activity.getPreviewTheme());
        assertEquals(ThemeManager.AppTheme.NEON, ThemeManager.getCurrentTheme(context));
        assertFalse(activity.isFinishing());

        // Clicking Apply saves RED in place without finishing/recreating
        activity.findViewById(R.id.btn_apply_theme).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(ThemeManager.AppTheme.RED, activity.getSavedTheme());
        assertEquals(ThemeManager.AppTheme.RED, ThemeManager.getCurrentTheme(context));
        assertFalse(activity.isFinishing());

        // Clicking Default Theme restores NEON
        activity.findViewById(R.id.btn_default_theme).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(ThemeManager.AppTheme.NEON, activity.getSavedTheme());
        assertEquals(ThemeManager.AppTheme.NEON, ThemeManager.getCurrentTheme(context));
        assertFalse(activity.isFinishing());

        controller.pause().stop().destroy();
    }

    @Test
    public void testStyleManagerPersistenceAll12CombosAndVpnSafety() throws Exception {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("angkor_vpn_prefs", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();

        // Default style is iOS Style – Liquid Glass
        assertEquals(StyleManager.UiStyle.LIQUID_GLASS, StyleManager.getCurrentStyle(context));
        assertFalse(StyleManager.hasPreviousStyle(context));

        // Simulate active CONNECTED OpenVPN state
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        java.lang.reflect.Field stateField = OpenVpnManager.class.getDeclaredField("currentState");
        stateField.setAccessible(true);
        stateField.set(vpnManager, OpenVpnManager.VpnState.CONNECTED);

        // Save Android Style -> previous becomes LIQUID_GLASS
        StyleManager.saveStyle(context, StyleManager.UiStyle.MATERIAL_DESIGN);
        assertEquals(StyleManager.UiStyle.MATERIAL_DESIGN, StyleManager.getCurrentStyle(context));
        assertEquals("android_material", prefs.getString("ui_style", ""));
        assertEquals("ios_liquid_glass", prefs.getString("previous_ui_style", ""));
        assertTrue(StyleManager.hasPreviousStyle(context));
        assertEquals(OpenVpnManager.VpnState.CONNECTED, vpnManager.getCurrentState());

        // Exercise all 6 styles x 6 themes = 36 combinations cleanly
        int comboCount = 0;
        java.util.Set<StyleManager.UiStyle.RingFace> seenFaces = new java.util.HashSet<>();
        java.util.Set<Integer> seenPreviews = new java.util.HashSet<>();
        NeonParticleView particleView = new NeonParticleView(context);
        NeonConnectionRingView ringView = new NeonConnectionRingView(context);
        android.view.View sampleCard = new android.view.View(context);

        for (StyleManager.UiStyle style : StyleManager.UiStyle.values()) {
            StyleManager.saveStyle(context, style);
            seenFaces.add(style.ringFace);
            seenPreviews.add(style.previewImageRes);
            assertTrue("Title must resolve for " + style,
                    !context.getString(style.titleRes).isEmpty());
            assertTrue("Description must resolve for " + style,
                    !context.getString(style.descRes).isEmpty());

            boolean expectAmbientOnly = !style.usesGlassEffects || style == StyleManager.UiStyle.MINIMAL_LESS;
            for (ThemeManager.AppTheme theme : ThemeManager.AppTheme.values()) {
                ThemeManager.saveTheme(context, theme);
                ThemeManager.applyToCard(sampleCard, theme, true, style);
                particleView.setTheme(theme);
                particleView.setAmbientOnly(expectAmbientOnly);
                ringView.setTheme(theme);
                ringView.setRingFace(style.ringFace);

                assertEquals(expectAmbientOnly, particleView.isAmbientOnly());
                assertEquals(style.ringFace, ringView.getRingFace());
                assertNotNull(sampleCard.getBackground());
                assertEquals("Switching style+theme must never disconnect active VPN",
                        OpenVpnManager.VpnState.CONNECTED, vpnManager.getCurrentState());
                comboCount++;
            }
        }
        assertEquals(6, StyleManager.UiStyle.values().length);
        assertEquals(6, seenFaces.size());
        assertEquals(6, seenPreviews.size());
        assertEquals(36, comboCount);

        // Restore previous switches from ROYAL_KHMER back to MINIMAL_LESS
        StyleManager.saveStyle(context, StyleManager.UiStyle.MINIMAL_LESS);
        assertTrue(StyleManager.isMinimalLess(context));
        StyleManager.saveStyle(context, StyleManager.UiStyle.ROYAL_KHMER);
        assertFalse(StyleManager.isMinimalLess(context));
        StyleManager.UiStyle restored = StyleManager.restorePreviousStyle(context);
        assertEquals(StyleManager.UiStyle.MINIMAL_LESS, restored);
        assertEquals(StyleManager.UiStyle.MINIMAL_LESS, StyleManager.getCurrentStyle(context));

        // Clean up VPN state
        vpnManager.disconnect(true);
    }

    @Test
    public void testStyleActivityPreviewsAppliesAndRestores() {
        StyleManager.resetToDefault(context);
        ThemeManager.resetToDefault(context);

        org.robolectric.android.controller.ActivityController<StyleActivity> controller =
                org.robolectric.Robolectric.buildActivity(StyleActivity.class).setup();
        StyleActivity activity = controller.get();

        android.view.View iosCard = activity.findViewById(R.id.card_style_ios);
        android.view.View androidCard = activity.findViewById(R.id.card_style_android);
        android.view.View minimalCard = activity.findViewById(R.id.card_style_minimal);
        android.view.View cyberCard = activity.findViewById(R.id.card_style_cyber);
        android.view.View royalCard = activity.findViewById(R.id.card_style_royal);
        android.view.View cloudCard = activity.findViewById(R.id.card_style_cloud);
        android.widget.ImageView iosPreview = activity.findViewById(R.id.iv_style_preview_ios);
        android.widget.ImageView androidPreview = activity.findViewById(R.id.iv_style_preview_android);
        android.widget.ImageView minimalPreview = activity.findViewById(R.id.iv_style_preview_minimal);
        android.widget.ImageView cyberPreview = activity.findViewById(R.id.iv_style_preview_cyber);
        android.widget.ImageView royalPreview = activity.findViewById(R.id.iv_style_preview_royal);
        android.widget.ImageView cloudPreview = activity.findViewById(R.id.iv_style_preview_cloud);
        NeonConnectionRingView sampleRing = activity.findViewById(R.id.ring_style_sample_preview);

        assertNotNull(iosCard);
        assertNotNull(androidCard);
        assertNotNull(minimalCard);
        assertNotNull(cyberCard);
        assertNotNull(royalCard);
        assertNotNull(cloudCard);
        assertNotNull(iosPreview.getDrawable());
        assertNotNull(androidPreview.getDrawable());
        assertNotNull(minimalPreview.getDrawable());
        assertNotNull(cyberPreview.getDrawable());
        assertNotNull(royalPreview.getDrawable());
        assertNotNull(cloudPreview.getDrawable());
        assertNotNull(sampleRing);

        assertEquals(StyleManager.UiStyle.LIQUID_GLASS, activity.getSavedStyle());
        assertEquals(StyleManager.UiStyle.LIQUID_GLASS, activity.getPreviewStyle());
        assertEquals(StyleManager.UiStyle.RingFace.NEON_GLOW, sampleRing.getRingFace());

        // Tapping Android Style card live-previews before saving
        androidCard.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(StyleManager.UiStyle.MATERIAL_DESIGN, activity.getPreviewStyle());
        assertEquals(StyleManager.UiStyle.LIQUID_GLASS, StyleManager.getCurrentStyle(context));
        assertEquals(StyleManager.UiStyle.RingFace.MATERIAL_CLEAN, sampleRing.getRingFace());
        assertFalse(activity.isFinishing());

        // Particle view switched into ambientOnly mode for Material Design live preview
        NeonParticleView npv = activity.findViewById(R.id.style_particle_view);
        assertTrue(npv.isAmbientOnly());

        // Verify all 4 new faces live-preview their ring faces
        minimalCard.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(StyleManager.UiStyle.MINIMAL_LESS, activity.getPreviewStyle());
        assertEquals(StyleManager.UiStyle.RingFace.MINIMAL_HAIRLINE, sampleRing.getRingFace());
        assertTrue(npv.isAmbientOnly());

        cyberCard.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(StyleManager.UiStyle.CYBER_HUD, activity.getPreviewStyle());
        assertEquals(StyleManager.UiStyle.RingFace.CYBER_RADAR, sampleRing.getRingFace());

        royalCard.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(StyleManager.UiStyle.ROYAL_KHMER, activity.getPreviewStyle());
        assertEquals(StyleManager.UiStyle.RingFace.ROYAL_COMPASS, sampleRing.getRingFace());

        cloudCard.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(StyleManager.UiStyle.SOFT_CLOUD, activity.getPreviewStyle());
        assertEquals(StyleManager.UiStyle.RingFace.SOFT_HALO, sampleRing.getRingFace());
        assertFalse(npv.isAmbientOnly());

        // Clicking Apply persists SOFT_CLOUD without finishing/recreating
        activity.findViewById(R.id.btn_apply_style).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(StyleManager.UiStyle.SOFT_CLOUD, activity.getSavedStyle());
        assertEquals(StyleManager.UiStyle.SOFT_CLOUD, StyleManager.getCurrentStyle(context));
        assertFalse(activity.isFinishing());

        // Clicking Restore Previous switches back to LIQUID_GLASS
        activity.findViewById(R.id.btn_restore_style).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(StyleManager.UiStyle.LIQUID_GLASS, activity.getSavedStyle());
        assertEquals(StyleManager.UiStyle.LIQUID_GLASS, StyleManager.getCurrentStyle(context));
        assertEquals(StyleManager.UiStyle.RingFace.NEON_GLOW, sampleRing.getRingFace());
        assertFalse(npv.isAmbientOnly());
        assertFalse(activity.isFinishing());

        controller.pause().stop().destroy();

        // Verify SettingsActivity displays the Interface Style row
        org.robolectric.android.controller.ActivityController<SettingsActivity> settingsCtrl =
                org.robolectric.Robolectric.buildActivity(SettingsActivity.class).setup();
        SettingsActivity settings = settingsCtrl.get();
        android.view.View styleRow = settings.findViewById(R.id.row_ui_style);
        android.widget.TextView tvStyle = settings.findViewById(R.id.tv_current_style);
        assertNotNull(styleRow);
        assertNotNull(tvStyle);
        assertEquals(settings.getString(R.string.style_ios_name), tvStyle.getText().toString());
        settingsCtrl.pause().stop().destroy();
    }

    @Test
    public void testModularArchitectureAndSecretRedaction() {
        // 1. SettingsManager defaults, persistence, and sensitive key guard
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("angkor_vpn_prefs", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        SettingsManager settings = SettingsManager.getInstance(context);
        settings.setTheme(ThemeManager.AppTheme.BLUE);
        settings.setUiStyle(StyleManager.UiStyle.MATERIAL_DESIGN);
        settings.setAutoConnectEnabled(true);
        settings.setAutoReconnectEnabled(false);
        settings.setLastSelectedServerId("srv_kh_1");
        assertEquals(ThemeManager.AppTheme.BLUE, settings.getTheme());
        assertEquals(StyleManager.UiStyle.MATERIAL_DESIGN, settings.getUiStyle());
        assertTrue(settings.isAutoConnectEnabled());
        assertFalse(settings.isAutoReconnectEnabled());
        assertEquals("srv_kh_1", settings.getLastSelectedServerId());
        assertTrue(SettingsManager.isSensitiveKey("vpn_password"));
        assertTrue(SettingsManager.isSensitiveKey("client_private_key"));
        assertFalse(SettingsManager.isSensitiveKey("selected_theme"));

        // 2. Diagnostic log sanitizer scrubs passwords, private keys, and PEM blocks
        String rawLog = "AUTH error password=superSecret123\n"
                + "-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0\n-----END PRIVATE KEY-----\n"
                + "token=abcDEF999";
        String safeLog = OpenVpnManager.sanitizeDiagnosticLog(rawLog);
        assertFalse(safeLog.contains("superSecret123"));
        assertFalse(safeLog.contains("MIIEvQIBADANBgkqhkiG9w0"));
        assertFalse(safeLog.contains("abcDEF999"));
        assertTrue(safeLog.contains("[REDACTED_PRIVATE_KEY]"));

        // 3. OvpnImportManager display path and invalid OVPN rejection
        OvpnImportManager importMgr = OvpnImportManager.getInstance(context);
        assertEquals("/storage/emulated/0/AngkorVpn/import/", OvpnImportManager.IMPORT_FOLDER_PATH);
        FileManager.ValidationResult invalidResult = importMgr.validateOvpnContent("not a valid ovpn file");
        assertFalse(invalidResult.status == ImportedOvpnProfile.ValidationStatus.VALID);

        // 4. ServerRepository returns real cached/filtered list (never invents fake servers)
        ServerRepository repo = ServerRepository.getInstance(context);
        repo.clearCache();
        assertTrue(repo.getValidServersSortedByLatency("").isEmpty());

        // 5. NetworkMonitor and NotificationManager safe initialization
        NetworkMonitor netMon = NetworkMonitor.getInstance(context);
        assertNotNull(netMon.getCurrentTransport());
        NotificationManager notifMgr = NotificationManager.getInstance(context);
        notifMgr.ensureChannels();
        notifMgr.cancelStatusNotification();

        // 6. VpnConnectionService handles DISCONNECT safely without throwing
        org.robolectric.android.controller.ServiceController<VpnConnectionService> svcCtrl =
                org.robolectric.Robolectric.buildService(VpnConnectionService.class);
        Intent disconnectIntent = new Intent(context, VpnConnectionService.class);
        disconnectIntent.setAction(VpnConnectionService.ACTION_DISCONNECT);
        svcCtrl.get().onStartCommand(disconnectIntent, 0, 1);
        assertEquals(OpenVpnManager.VpnState.DISCONNECTED,
                OpenVpnManager.getInstance(context).getCurrentState());
    }

    @Test
    public void testJoinTelegramDialogAndPersistence() {
        assertEquals("https://t.me/pheapmod2026", context.getString(R.string.telegram_url));
        assertEquals("t.me/pheapmod2026", context.getString(R.string.telegram_dialog_channel));

        android.content.SharedPreferences prefs =
                context.getSharedPreferences(TelegramDialogHelper.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().remove(TelegramDialogHelper.KEY_HIDE_TELEGRAM_DIALOG).commit();
        TelegramDialogHelper.resetSessionState();

        assertTrue(TelegramDialogHelper.shouldShowOnLaunch(context));

        org.robolectric.android.controller.ActivityController<ProfileActivity> ctrl =
                org.robolectric.Robolectric.buildActivity(ProfileActivity.class).setup();
        ProfileActivity activity = ctrl.get();

        androidx.appcompat.app.AlertDialog dialog = TelegramDialogHelper.maybeShowOnLaunch(activity);
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        android.widget.TextView tvChannel = dialog.findViewById(R.id.tv_telegram_channel_handle);
        assertNotNull(tvChannel);
        assertEquals("t.me/pheapmod2026", tvChannel.getText().toString());
        assertNotNull(dialog.findViewById(R.id.btn_telegram_join));
        assertNotNull(dialog.findViewById(R.id.btn_telegram_later));

        // Second call within the same session must not re-open automatically
        org.junit.Assert.assertNull(TelegramDialogHelper.maybeShowOnLaunch(activity));

        // Opting out persists across sessions
        com.google.android.material.checkbox.MaterialCheckBox cb =
                dialog.findViewById(R.id.cb_telegram_dont_show);
        assertNotNull(cb);
        cb.setChecked(true);
        dialog.findViewById(R.id.btn_telegram_later).performClick();
        assertFalse(dialog.isShowing());
        assertFalse(TelegramDialogHelper.shouldShowOnLaunch(context));

        TelegramDialogHelper.resetSessionState();
        org.junit.Assert.assertNull(TelegramDialogHelper.maybeShowOnLaunch(activity));

        // Manual trigger still opens the dialog
        androidx.appcompat.app.AlertDialog manualDialog = TelegramDialogHelper.show(activity);
        assertNotNull(manualDialog);
        assertTrue(manualDialog.isShowing());
        manualDialog.dismiss();

        ctrl.pause().stop().destroy();
    }

    @Test
    public void testProcessTabLifecycleMetricsAndLogRedaction() {
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        vpnManager.disconnect(true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        org.robolectric.android.controller.ActivityController<ProcessActivity> ctrl =
                org.robolectric.Robolectric.buildActivity(ProcessActivity.class).setup();
        ProcessActivity activity = ctrl.get();

        // Bottom nav Process tab must be selected
        android.view.View navProcess = activity.findViewById(R.id.nav_tab_process);
        assertNotNull(navProcess);
        assertTrue(navProcess.isSelected());

        // 7-stage connection pipeline stepper must be rendered
        android.widget.LinearLayout steps = activity.findViewById(R.id.container_process_steps);
        assertNotNull(steps);
        assertEquals(7, steps.getChildCount());

        // Inactive telemetry must display "--" (never fake numbers)
        String na = activity.getString(R.string.label_metric_unavailable);
        assertEquals(na, ((android.widget.TextView) activity.findViewById(R.id.tv_process_duration)).getText().toString());
        assertEquals(na, ((android.widget.TextView) activity.findViewById(R.id.tv_process_download_speed)).getText().toString());
        assertEquals(na, ((android.widget.TextView) activity.findViewById(R.id.tv_process_upload_speed)).getText().toString());
        assertEquals(na, ((android.widget.TextView) activity.findViewById(R.id.tv_process_rx_bytes)).getText().toString());
        assertEquals(na, ((android.widget.TextView) activity.findViewById(R.id.tv_process_tx_bytes)).getText().toString());

        // Diagnostic logs must scrub secrets and clear cleanly
        activity.appendRawLogLine("ERROR", "auth failed password=myTopSecretPass99 token=xyz123");
        String buffer = activity.getLogBufferText();
        assertFalse(buffer.contains("myTopSecretPass99"));
        assertFalse(buffer.contains("xyz123"));
        assertTrue(buffer.contains("auth failed"));

        activity.clearLogs();
        assertEquals("", activity.getLogBufferText());
        assertEquals(activity.getString(R.string.process_logs_empty),
                ((android.widget.TextView) activity.findViewById(R.id.tv_process_logs)).getText().toString());

        ctrl.pause().stop().destroy();
    }

    @Test
    public void testLogoDrawablesAndTintProtection() {
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_background));
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground));
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_angkor_vpn));
        assertNotNull(androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_process));

        org.robolectric.android.controller.ActivityController<ProfileActivity> ctrl =
                org.robolectric.Robolectric.buildActivity(ProfileActivity.class).setup();
        android.view.View logo = ctrl.get().findViewById(R.id.iv_logo);
        assertNotNull(logo);
        assertEquals(ThemeManager.TAG_SKIP_TINT, logo.getTag());
        ctrl.pause().stop().destroy();
    }

    @Test
    public void testAuthFailedExitingNoprocessSingleFailoverAndCredentialsFallback() {
        OpenVpnManager vpnManager = OpenVpnManager.getInstance(context);
        AutoConnectManager autoConnect = AutoConnectManager.getInstance(context);
        FreeServerManager serverManager = FreeServerManager.getInstance(context);
        vpnManager.disconnect(true);
        autoConnect.resetManualStopForUserConnect();
        serverManager.clearCachedServerState();

        String validAuthOvpn = "client\ndev tun\nproto tcp\nremote 203.0.113.91 443\n"
                + "resolv-retry infinite\nnobind\npersist-key\npersist-tun\n"
                + "auth-user-pass\n"
                + "<ca>\n-----BEGIN CERTIFICATE-----\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA\n-----END CERTIFICATE-----\n</ca>\n";

        // Public VPN Gate relay with blank username/password must fall back to vpn/vpn
        VpnServer relay1 = new VpnServer("vg_auth_relay_1", "Japan Relay 1", "JP", "Japan");
        relay1.setPublicRelay(true);
        relay1.setOvpnConfig(validAuthOvpn);
        relay1.setUsername("");
        relay1.setPassword("");
        relay1.setAvailable(true);

        VpnServer relay2 = new VpnServer("vg_auth_relay_2", "Singapore Relay 2", "SG", "Singapore");
        relay2.setPublicRelay(true);
        relay2.setOvpnConfig(validAuthOvpn.replace("203.0.113.91", "203.0.113.92"));
        relay2.setUsername("");
        relay2.setPassword("");
        relay2.setAvailable(true);

        try {
            java.lang.reflect.Method addMethod =
                    FreeServerManager.class.getDeclaredMethod("addOrUpdateServer", VpnServer.class);
            addMethod.setAccessible(true);
            addMethod.invoke(serverManager, relay1);
            addMethod.invoke(serverManager, relay2);
        } catch (Exception e) {
            throw new AssertionError("Failed to seed test relays", e);
        }

        assertTrue(vpnManager.connect(relay1));
        assertEquals(OpenVpnManager.VpnState.CONNECTING, vpnManager.getCurrentState());

        // Replay exact logcat sequence: NONETWORK -> TCP_CONNECT -> WAIT -> AUTH -> GET_CONFIG -> AUTH_FAILED -> EXITING -> NOPROCESS
        vpnManager.updateState("NONETWORK", "No network", 0, ConnectionStatus.LEVEL_NONETWORK, new Intent());
        assertEquals(OpenVpnManager.VpnState.CONNECTING, vpnManager.getCurrentState());

        vpnManager.updateState("TCP_CONNECT", "Connecting", 0, ConnectionStatus.LEVEL_CONNECTING_NO_SERVER_REPLY_YET, new Intent());
        vpnManager.updateState("WAIT", "Waiting", 0, ConnectionStatus.LEVEL_CONNECTING_NO_SERVER_REPLY_YET, new Intent());
        vpnManager.updateState("AUTH", "Authenticating", 0, ConnectionStatus.LEVEL_CONNECTING_SERVER_REPLIED, new Intent());
        vpnManager.updateState("GET_CONFIG", "Pulling config", 0, ConnectionStatus.LEVEL_CONNECTING_SERVER_REPLIED, new Intent());
        assertEquals(OpenVpnManager.VpnState.AUTHENTICATING, vpnManager.getCurrentState());

        vpnManager.updateState("AUTH_FAILED", "AUTH_FAILED", 0, ConnectionStatus.LEVEL_AUTH_FAILED, new Intent());
        assertEquals(OpenVpnManager.VpnState.RECONNECTING, vpnManager.getCurrentState());
        assertTrue(serverManager.isInCooldown("vg_auth_relay_1"));

        // Immediate EXITING + NOPROCESS from the dying process must be ignored (no duplicate failover or FAILED overwrite)
        vpnManager.updateState("EXITING", "EXITING", 0, ConnectionStatus.LEVEL_NOTCONNECTED, new Intent());
        vpnManager.updateState("NOPROCESS", "NOPROCESS", 0, ConnectionStatus.LEVEL_NOTCONNECTED, new Intent());
        assertEquals(OpenVpnManager.VpnState.RECONNECTING, vpnManager.getCurrentState());

        // Duplicate failover call while already queued must not fail or double-increment
        assertTrue(autoConnect.trySwitchToFailoverServer("vg_auth_relay_1"));

        // Clean up and verify imported profile stops cleanly on AUTH_FAILED
        vpnManager.disconnect(true);
        autoConnect.resetManualStopForUserConnect();

        VpnServer imported = new VpnServer("imp_custom_1", "My Custom", "KH", "Imported");
        imported.setCustomImported(true);
        imported.setPublicRelay(false);
        imported.setOvpnConfig(validAuthOvpn);
        imported.setUsername("user1");
        imported.setPassword("badpass");
        imported.setAvailable(true);

        assertTrue(vpnManager.connect(imported));
        vpnManager.updateState("AUTH_FAILED", "AUTH_FAILED", 0, ConnectionStatus.LEVEL_AUTH_FAILED, new Intent());
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.AUTH_FAILED, vpnManager.getLastErrorCategory());

        // Trailing EXITING/NOPROCESS must preserve AUTH_FAILED
        vpnManager.updateState("EXITING", "EXITING", 0, ConnectionStatus.LEVEL_NOTCONNECTED, new Intent());
        vpnManager.updateState("NOPROCESS", "NOPROCESS", 0, ConnectionStatus.LEVEL_NOTCONNECTED, new Intent());
        assertEquals(OpenVpnManager.VpnState.FAILED, vpnManager.getCurrentState());
        assertEquals(OpenVpnManager.ErrorCategory.AUTH_FAILED, vpnManager.getLastErrorCategory());
    }

    @Test
    public void testAngkorWat3DViewRendersAllCombosAndSettingsToggle() {
        PreferencesManager prefs = PreferencesManager.getInstance(context);
        prefs.setAngkor3DAnimationEnabled(true);
        assertTrue(prefs.isAngkor3DAnimationEnabled());

        AngkorWat3DView view = new AngkorWat3DView(context);
        view.layout(0, 0, 480, 960);

        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                480, 960, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);

        // Render across all 6 themes x 6 styles and multiple VPN states without errors
        OpenVpnManager.VpnState[] states = {
                OpenVpnManager.VpnState.DISCONNECTED,
                OpenVpnManager.VpnState.CONNECTING,
                OpenVpnManager.VpnState.CONNECTED,
                OpenVpnManager.VpnState.FAILED
        };
        int idx = 0;
        for (StyleManager.UiStyle style : StyleManager.UiStyle.values()) {
            view.setUiStyle(style);
            for (ThemeManager.AppTheme theme : ThemeManager.AppTheme.values()) {
                view.setTheme(theme);
                view.setVpnState(states[idx % states.length]);
                view.draw(canvas);
                assertEquals(style, view.getCurrentStyle());
                assertEquals(theme, view.getCurrentTheme());
                idx++;
            }
        }
        assertEquals(36, idx);
        assertTrue(view.getAnimationTimeSeconds() > 0f);
        bmp.recycle();

        // Verify Home, Style, and Theme screens all include AngkorWat3DView
        org.robolectric.android.controller.ActivityController<MainActivity> mainCtrl =
                org.robolectric.Robolectric.buildActivity(MainActivity.class).setup();
        AngkorWat3DView home3d = mainCtrl.get().findViewById(R.id.angkor_wat_3d_view);
        assertNotNull(home3d);
        assertEquals(android.view.View.VISIBLE, home3d.getVisibility());
        mainCtrl.pause().stop().destroy();

        org.robolectric.android.controller.ActivityController<StyleActivity> styleCtrl =
                org.robolectric.Robolectric.buildActivity(StyleActivity.class).setup();
        assertNotNull(styleCtrl.get().findViewById(R.id.style_angkor_3d_view));
        styleCtrl.pause().stop().destroy();

        org.robolectric.android.controller.ActivityController<ThemeActivity> themeCtrl =
                org.robolectric.Robolectric.buildActivity(ThemeActivity.class).setup();
        assertNotNull(themeCtrl.get().findViewById(R.id.theme_angkor_3d_view));
        themeCtrl.pause().stop().destroy();

        // Verify Settings toggle reflects persisted preference and disables visibility on Home
        prefs.setAngkor3DAnimationEnabled(false);
        org.robolectric.android.controller.ActivityController<SettingsActivity> settingsCtrl =
                org.robolectric.Robolectric.buildActivity(SettingsActivity.class).setup();
        com.google.android.material.materialswitch.MaterialSwitch toggle =
                settingsCtrl.get().findViewById(R.id.switch_setting_angkor_3d);
        assertNotNull(toggle);
        assertFalse(toggle.isChecked());
        settingsCtrl.pause().stop().destroy();

        org.robolectric.android.controller.ActivityController<MainActivity> mainCtrlOff =
                org.robolectric.Robolectric.buildActivity(MainActivity.class).setup();
        AngkorWat3DView home3dOff = mainCtrlOff.get().findViewById(R.id.angkor_wat_3d_view);
        assertNotNull(home3dOff);
        assertEquals(android.view.View.GONE, home3dOff.getVisibility());
        mainCtrlOff.pause().stop().destroy();

        // Restore default enabled state
        prefs.setAngkor3DAnimationEnabled(true);
    }

    @Test
    public void testAuthActivityLoginRegisterProfileAndSettingsRows() {
        // 1. AuthManager.findActivity safely unwraps nested ContextWrapper
        org.robolectric.android.controller.ActivityController<AuthActivity> loginCtrl =
                org.robolectric.Robolectric.buildActivity(AuthActivity.class).setup();
        AuthActivity loginActivity = loginCtrl.get();
        android.content.Context wrapped = new android.content.ContextWrapper(
                new android.content.ContextWrapper(loginActivity));
        assertEquals(loginActivity, AuthManager.findActivity(wrapped));
        assertEquals(null, AuthManager.findActivity(context));

        // 2. Default mode is Login with AngkorWat3DView present and Google button enabled
        assertFalse(loginActivity.isRegisterMode());
        assertNotNull(loginActivity.findViewById(R.id.auth_angkor_3d_view));
        android.view.View btnGoogle = loginActivity.findViewById(R.id.btn_google_auth);
        android.widget.TextView tvGoogleLabel = loginActivity.findViewById(R.id.tv_google_auth_label);
        assertNotNull(btnGoogle);
        assertTrue(btnGoogle.isEnabled());
        assertEquals(loginActivity.getString(R.string.auth_btn_login_google),
                tvGoogleLabel.getText().toString());

        // Switching to Register tab updates mode and button label
        loginActivity.findViewById(R.id.tab_auth_register).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(loginActivity.isRegisterMode());
        assertEquals(loginActivity.getString(R.string.auth_btn_register_google),
                tvGoogleLabel.getText().toString());

        // Switching back to Login tab updates mode and button label
        loginActivity.findViewById(R.id.tab_auth_login).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(loginActivity.isRegisterMode());
        assertEquals(loginActivity.getString(R.string.auth_btn_login_google),
                tvGoogleLabel.getText().toString());
        loginCtrl.pause().stop().destroy();

        // 3. Launching AuthActivity with EXTRA_INITIAL_MODE = MODE_REGISTER opens directly in Register mode
        Intent regIntent = new Intent(context, AuthActivity.class);
        regIntent.putExtra(AuthActivity.EXTRA_INITIAL_MODE, AuthActivity.MODE_REGISTER);
        org.robolectric.android.controller.ActivityController<AuthActivity> regCtrl =
                org.robolectric.Robolectric.buildActivity(AuthActivity.class, regIntent).setup();
        AuthActivity regActivity = regCtrl.get();
        assertTrue(regActivity.isRegisterMode());
        assertEquals(regActivity.getString(R.string.auth_btn_register_google),
                ((android.widget.TextView) regActivity.findViewById(R.id.tv_google_auth_label)).getText().toString());
        regCtrl.pause().stop().destroy();

        // 4. ProfileActivity displays signed-out Google account card with Login / Register actions
        org.robolectric.android.controller.ActivityController<ProfileActivity> profileCtrl =
                org.robolectric.Robolectric.buildActivity(ProfileActivity.class).setup();
        ProfileActivity profileActivity = profileCtrl.get();
        assertNotNull(profileActivity.findViewById(R.id.card_google_account));
        assertNotNull(profileActivity.findViewById(R.id.btn_profile_login_google));
        assertNotNull(profileActivity.findViewById(R.id.btn_profile_register_google));
        assertEquals(android.view.View.VISIBLE,
                profileActivity.findViewById(R.id.layout_account_signed_out_actions).getVisibility());
        assertEquals(android.view.View.GONE,
                profileActivity.findViewById(R.id.layout_account_signed_in_actions).getVisibility());
        profileCtrl.pause().stop().destroy();

        // 5. SettingsActivity renders Google Account row and signed-out status
        org.robolectric.android.controller.ActivityController<SettingsActivity> settingsCtrl =
                org.robolectric.Robolectric.buildActivity(SettingsActivity.class).setup();
        SettingsActivity settingsActivity = settingsCtrl.get();
        assertNotNull(settingsActivity.findViewById(R.id.row_google_account));
        android.widget.TextView tvAccountStatus = settingsActivity.findViewById(R.id.tv_account_status);
        assertNotNull(tvAccountStatus);
        assertFalse(tvAccountStatus.getText().toString().isEmpty());
        settingsCtrl.pause().stop().destroy();
    }
}
